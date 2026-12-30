package app.adbphon

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import java.io.OutputStream
import kotlin.concurrent.thread

/**
 * Сеанс терминала для «Ещё → Консоль» (7.0, по образцу консоли Pulsar): одна живая оболочка, которая помнит каталог,
 * переменные и историю, пока открыто приложение. Способ выбирается сам, как работают остальные команды программы:
 *  - "root"   этот телефон с root (процесс su);
 *  - "adb"    настоящая связь ADB (этот телефон по Wi-Fi/USB или другое устройство по сети): оболочка с терминалом, работают Ctrl+C и Tab;
 *  - "helper" «помощник без отладки» (сервер программы, shell): команды идут по одной, каталог помнится, Ctrl+C и Tab недоступны.
 * Полноэкранные программы (vi, top без -n 1) не поддерживаются: терминал построчный.
 */
object Term {
    /** Видимый вывод (последние ~30 тысяч знаков); обновляется не чаще десяти раз в секунду. */
    val text = mutableStateOf("")
    val running = mutableStateOf(false)
    /** Чем идёт сеанс: "root", "adb", "helper" или "" (нет сеанса). */
    val mode = mutableStateOf("")

    private const val MAX = 30_000
    private val sb = StringBuilder()
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var dirty = false
    private var proc: Process? = null
    private var rootOut: OutputStream? = null
    private var adbSession: Adb.ShellSession? = null
    @Volatile private var gen = 0
    private var helperCwd = "/sdcard"
    @Volatile private var helperBusy = false

    // 10.0: сеанс больше не кончается молча. Причина конца в журнал, при обрыве самостоятельное переподключение
    // с возвратом в текущую папку; «[сеанс завершён]» только после exit или Ctrl+D (TermLogic).
    /** Текущая папка сеанса (по приглашению оболочки, маркеру root или помощнику). */
    @Volatile private var lastCwd = ""
    @Volatile private var exitAt = 0L
    @Volatile private var eofAt = 0L
    @Volatile private var lastCmd = ""
    private val attempts = ArrayList<Long>()
    /** Связь с оболочкой прервалась и сама не вернулась: в окне кнопка «Переподключить». */
    val lost = mutableStateOf(false)

    private val promptMark = Regex("@@TVOPS@@([^\n]*)\n")
    private const val PS_ECHO = "echo \"@@TVOPS@@\$(pwd)\"\n"
    /** Приглашение как у adb shell: «a14xm:/sdcard $ » (у root «#»). */
    private fun prompt(cwd: String): String = android.os.Build.DEVICE + ":" + cwd + (if (mode.value == "root") " # " else " $ ")

    private val ansi = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]|\u001B\\][^\u0007]*\u0007|\u001B[()][A-Za-z0-9]")

    /** Какой способ нужен сейчас, либо "" - команд выполнять нечем. */
    fun wanted(): String = when {
        Adb.isRoot -> "root"
        Adb.hasLink -> "adb"
        Adb.currentHost.isEmpty() && AdbServer.up -> "helper"
        else -> ""
    }

    private val flush = Runnable {
        dirty = false
        synchronized(sb) { text.value = sb.toString() }
    }

    private fun append(s: String) {
        var clean = ansi.replace(s, "").replace("\r\n", "\n").replace("\r", "")
        // 9.0: root-оболочка без терминала приглашения не печатает: после каждой команды она выводит маркер с текущим каталогом, здесь он превращается в строку-приглашение
        if (mode.value == "root") clean = promptMark.replace(clean) { m -> val d = m.groupValues[1].trim().ifEmpty { "/" }; lastCwd = d; prompt(d) }
        if (clean.isEmpty()) return
        synchronized(sb) {
            sb.append(clean)
            if (sb.length > MAX) { val cut = sb.length - MAX; sb.delete(0, cut); markPos = (markPos - cut).coerceAtLeast(0) }
            if (mode.value == "adb") TermLogic.cwdFromText(sb.substring((sb.length - 400).coerceAtLeast(0)))?.let { lastCwd = it }
        }
        if (!dirty) { dirty = true; ui.postDelayed(flush, 100) }
    }

    /** Служебная строка в окне терминала (не от оболочки). */
    private fun note(s: String) = append("\n[$s]\n")

    fun clear() {
        synchronized(sb) { sb.setLength(0) }; ui.post(flush)
        // как в обычном терминале: после очистки сразу новое приглашение
        if (running.value) when (mode.value) { "helper" -> append(prompt(helperCwd)); "root" -> write(PS_ECHO.toByteArray()); else -> write("\n".toByteArray()) }
    }

    /** Запустить сеанс, если он не идёт или идёт не тем способом, который нужен сейчас. */
    fun ensure(ctx: Context) {
        val w = wanted()
        if (running.value && mode.value == w) return
        // смена способа (например, помощник -> ADB, когда появилась связь ADB): папка сохраняется, причина в журнал
        if (running.value) { AppLog.i("Term", "консоль: способ ${mode.value} -> $w, папка $lastCwd"); stop(quiet = true) }
        if (w.isEmpty()) { running.value = false; mode.value = ""; return }
        start(ctx, w, lastCwd.ifEmpty { null })
    }

    /** «Перезапустить»: новый сеанс с начала (папка по умолчанию). */
    fun restart(ctx: Context) { stop(quiet = true); lastCwd = ""; lost.value = false; synchronized(attempts) { attempts.clear() }; ensure(ctx) }

    /** «Переподключить» и самостоятельное переподключение: новый сеанс тем способом, что доступен сейчас, в прежней папке. */
    fun reconnect(ctx: Context) {
        lost.value = false
        val w = wanted()
        if (w.isEmpty()) { lost.value = true; note(ctx.getString(R.string.tc_no_access)); AppLog.i("Term", "консоль: переподключение невозможно, нет root, ADB и помощника"); return }
        if (running.value) stop(quiet = true)
        AppLog.i("Term", "консоль: переподключение способом $w, папка $lastCwd")
        start(ctx, w, lastCwd.ifEmpty { null }, again = true)
    }

    /** Сеанс закончился: решение (TermLogic) и запись причины в журнал. [opened]: сеанс успел открыться. */
    private fun ended(ctx: Context, my: Int, m: String, opened: Boolean, detail: String) {
        if (gen != my) return
        running.value = false
        val now = System.currentTimeMillis()
        val end = TermLogic.endReason(exitAt, eofAt, now, opened, m, Adb.hasLink)
        val w = wanted()
        val n = synchronized(attempts) { attempts.removeAll { now - it > TermLogic.WINDOW_MS }; TermLogic.recent(attempts, now) }
        val d = TermLogic.decide(end, n, w.isNotEmpty())
        AppLog.i("Term", "консоль: сеанс $m закончился: $end ($detail); связь ADB=${Adb.hasLink}, root=${Adb.isRoot}, помощник=${AdbServer.up}, доступно=${w.ifEmpty { "нет" }}; папка $lastCwd; последняя команда «${lastCmd.take(60)}»; переподключений за минуту $n; " +
            if (d.reconnect) "переподключение через ${d.delayMs} мс" else if (d.showEnded) "конец по команде" else "ждём кнопку «Переподключить»")
        when {
            d.showEnded -> note(ctx.getString(R.string.tc_ended))
            d.reconnect -> {
                note(ctx.getString(R.string.cld_tc_lost_auto))
                synchronized(attempts) { attempts += now }
                ui.postDelayed({ if (gen == my && !running.value) reconnect(ctx) }, d.delayMs)
            }
            else -> { lost.value = true; note(ctx.getString(R.string.cld_tc_lost)) }
        }
    }

    private fun start(ctx: Context, w: String, cwd: String? = null, again: Boolean = false) {
        val my = ++gen
        running.value = true; mode.value = w; lost.value = false
        exitAt = 0L; eofAt = 0L
        if (again) note(ctx.getString(R.string.cld_tc_back) + (if (cwd != null) ": $cwd" else ""))
        when (w) {
            "root" -> {
                thread(isDaemon = true) {
                    runCatching {
                        val p = Runtime.getRuntime().exec(arrayOf("su"))
                        if (gen != my) { p.destroy(); return@thread }
                        proc = p; rootOut = p.outputStream
                        fun pump(s: java.io.InputStream) = thread(isDaemon = true) {
                            val r = java.io.InputStreamReader(s, Charsets.UTF_8); val cb = CharArray(2048)
                            while (gen == my) { val n = runCatching { r.read(cb) }.getOrDefault(-1); if (n < 0) break; append(String(cb, 0, n)) }
                        }
                        pump(p.inputStream); pump(p.errorStream)
                        // первое приглашение; после переподключения сначала возврат в прежнюю папку (root без терминала: команда не печатается)
                        runCatching { p.outputStream.write(((if (cwd != null) TermLogic.cdCmd(cwd) + " 2>/dev/null\n" else "") + PS_ECHO).toByteArray()); p.outputStream.flush() }
                        p.waitFor()
                    }.onFailure { e -> AppLog.w("Term", "консоль: su не запустился: ${e.message}") }
                    ended(ctx, my, "root", proc != null, "su: код " + runCatching { proc?.exitValue() }.getOrNull())
                }
            }
            "helper" -> {
                helperCwd = cwd ?: "/sdcard"; helperBusy = false; lastCwd = helperCwd
                append(prompt(helperCwd))
            }
            else -> {
                // открытие потока ADB - сетевая операция: только не в главном потоке
                thread(isDaemon = true) {
                    val s = Adb.openShell({ if (gen == my) append(it) }, { ended(ctx, my, "adb", true, "поток оболочки ADB закрыт") })
                    if (gen != my) { s?.close(); return@thread }
                    adbSession = s
                    if (s == null) ended(ctx, my, "adb", false, "поток оболочки ADB не открылся")
                    else if (cwd != null && cwd != "/") write((TermLogic.cdCmd(cwd) + "\n").toByteArray())
                }
            }
        }
    }

    fun stop(quiet: Boolean = false) {
        gen++
        runCatching { adbSession?.close() }; adbSession = null
        runCatching { proc?.destroy() }; proc = null; rootOut = null
        running.value = false
        if (!quiet) append("\n")
    }

    /** Запись в оболочку - тоже сетевая операция (ADB) или канал процесса: только в фоновом потоке. */
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r).apply { isDaemon = true } }
    private fun write(b: ByteArray) {
        writer.execute {
            runCatching {
                if (mode.value == "root") { rootOut?.write(b); rootOut?.flush() } else adbSession?.write(b)
            }
        }
    }

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** Построчный режим «помощник»: каталог помнится (cd в начале, pwd в конце), вывод приходит целиком после команды. */
    private fun helperRun(line: String) {
        if (helperBusy) { append("[busy]\n"); return }
        helperBusy = true
        val my = gen
        val cwd = helperCwd
        thread(isDaemon = true) {
            val mark = "@@TVOCWD@@"
            val out = runCatching { AdbServer.run("cd " + q(cwd) + " 2>/dev/null\n" + line + "\necho; echo " + mark + "\"\$(pwd)\"", null, 0, 120_000L) }
                .getOrElse { "[" + (it.message ?: it.javaClass.simpleName) + "]" }
            if (gen == my) {
                val i = out.lastIndexOf(mark)
                var shown = out
                if (i >= 0) {
                    helperCwd = out.substring(i + mark.length).trim().ifEmpty { cwd }; lastCwd = helperCwd
                    shown = out.substring(0, i).trimEnd('\n', ' ')
                }
                append((if (shown.isEmpty()) "" else shown + "\n") + prompt(helperCwd))
            }
            helperBusy = false
        }
    }

    /** Отправить введённую строку. На root и в режиме помощника ввод не печатается оболочкой - показываем его здесь; у ADB-терминала оболочка печатает его сама. */
    fun sendLine(typed: String) {
        if (!running.value) return
        val line = TermLogic.stripAdb(typed)
        lastCmd = line.trim()
        if (TermLogic.isExitCmd(line)) exitAt = System.currentTimeMillis()
        // приглашение уже на экране; у root и помощника набранную строку добавляем сами (у adb shell её печатает оболочка)
        if (mode.value == "root" || mode.value == "helper") append(line + "\n")
        synchronized(sb) { markPos = sb.length }          // с этого места начинается вывод последней команды
        if (mode.value == "helper") helperRun(line) else if (mode.value == "root") write((line + "\n" + PS_ECHO).toByteArray()) else write((line + "\n").toByteArray())
    }

    /** Начало вывода последней введённой команды в буфере. */
    @Volatile private var markPos = 0

    /**
     * Вывод последней команды без самой команды и без приглашения оболочки. У ADB-терминала оболочка сама печатает
     * введённую строку (первая строка) и новое приглашение (последняя, без перевода строки) - обе отбрасываются.
     */
    fun lastOutput(): String {
        var s = synchronized(sb) { sb.substring(markPos.coerceIn(0, sb.length)) }
        if (mode.value == "adb") {
            val nl = s.indexOf('\n')
            s = if (nl >= 0) s.substring(nl + 1) else ""
            val last = s.lastIndexOf('\n')
            s = if (last >= 0) s.substring(0, last + 1) else if (s.isNotEmpty() && !s.endsWith("\n")) "" else s
        }
        if (mode.value != "adb") { val tail = s.substringAfterLast('\n'); if (tail.endsWith("$ ") || tail.endsWith("# ")) s = s.dropLast(tail.length) }
        return s.trim('\n', '\r', ' ')
    }

    /** Служебная клавиша: Tab, Esc, Ctrl+D и т. п. (в виде байта). В режиме помощника недоступна. */
    fun sendKey(code: Int) { if (running.value && mode.value != "helper") { if (code == 4) eofAt = System.currentTimeMillis(); write(byteArrayOf(code.toByte())) } }

    /**
     * Ctrl+C. У ADB-терминала это настоящее прерывание; у root-оболочки терминала нет, поэтому прерывание
     * сделано перезапуском сеанса (каталог и переменные сбрасываются). В режиме помощника команду не прервать.
     */
    fun interrupt(ctx: Context) {
        when (mode.value) {
            "root" -> { stop(quiet = true); append("^C\n"); ensure(ctx) }
            "helper" -> append("^C (" + ctx.getString(R.string.tc_helper_nointr) + ")\n")
            else -> sendKey(3)
        }
    }

    // ---- настройки окна терминала (как у Pulsar: размер шрифта и два цвета) ----
    const val BG_DEFAULT = 0xFF1B3F72.toInt()
    const val FG_DEFAULT = 0xFFFFFFFF.toInt()
    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("adbphon", Context.MODE_PRIVATE)
    fun bg(ctx: Context): Int = if (bgSystem(ctx)) SystemAccent.argb(ctx) else p(ctx).getInt("term_bg", BG_DEFAULT)
    fun fg(ctx: Context): Int = if (fgSystem(ctx)) SystemAccent.argb(ctx) else p(ctx).getInt("term_fg", FG_DEFAULT)
    /** 31.0: выбран «цвет системы» (акцент телефона, Android 12 и новее): значение берётся заново при каждом показе. */
    fun bgSystem(ctx: Context): Boolean = SystemAccent.available && p(ctx).getBoolean("term_bg_sys", false)
    fun fgSystem(ctx: Context): Boolean = SystemAccent.available && p(ctx).getBoolean("term_fg_sys", false)
    fun fontSp(ctx: Context): Int = p(ctx).getInt("term_fs", 13)
    fun setBg(ctx: Context, v: Int) { p(ctx).edit().putInt("term_bg", v).putBoolean("term_bg_sys", false).apply() }
    fun setFg(ctx: Context, v: Int) { p(ctx).edit().putInt("term_fg", v).putBoolean("term_fg_sys", false).apply() }
    fun setBgSystem(ctx: Context) { p(ctx).edit().putBoolean("term_bg_sys", true).apply() }
    fun setFgSystem(ctx: Context) { p(ctx).edit().putBoolean("term_fg_sys", true).apply() }
    fun setFontSp(ctx: Context, v: Int) { p(ctx).edit().putInt("term_fs", v).apply() }
}
