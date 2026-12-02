package app.adbphon

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * 01.12.2026 (4PDA wad72, пост 146275841): свой шрифт из файла для списков «Файлов» и приложений.
 * Программа хранит свою копию (filesDir/fonts), поэтому исходный файл можно удалить. Битый файл не принимается.
 * Защита от падения: пока новый шрифт не проработал несколько секунд, стоит отметка «не проверен»; если программа
 * при ней закрылась, при следующем запуске шрифт выключается.
 */
object CustomFont {
    private const val DIR = "fonts"
    private const val FILE = "custom.ttf"
    private const val KEY_NAME = "font_name"
    private const val KEY_UNPROVEN = "font_unproven"
    // 02.12.2026 (4PDA wad72: шрифт 9,1 МБ не принимался): лимит 32 МБ. Файл копируется потоком по 64 КБ в фоне, не целиком в памяти.
    // В копию настроек шрифт входит только до 3 МБ (AppBackup.MAX_MEDIA_FILE: копия собирается в памяти), больший не входит и называется в списке «не вошло».
    private const val MAX_BYTES = 32L * 1024 * 1024
    const val HEAVY_BYTES = 8L * 1024 * 1024
    val EXTENSIONS = setOf("ttf", "otf", "ttc")

    var typeface: Typeface? = null
        private set
    var family by mutableStateOf<FontFamily?>(null)
        private set
    var familyBold by mutableStateOf<FontFamily?>(null)
        private set
    var name by mutableStateOf<String?>(null)
        private set
    /** Растёт при каждой смене шрифта: списки перерисовываются. */
    var rev by mutableIntStateOf(0)
        private set

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("fm", Context.MODE_PRIVATE)
    private fun file(ctx: Context) = File(File(ctx.applicationContext.filesDir, DIR), FILE)

    fun init(ctx: Context) {
        val p = sp(ctx)
        val f = file(ctx)
        if (!f.isFile) { clear(); return }
        if (p.getBoolean(KEY_UNPROVEN, false)) {
            // прошлый запуск с этим шрифтом не дожил до проверки: возвращаем прежний
            f.delete(); p.edit().remove(KEY_NAME).remove(KEY_UNPROVEN).apply(); clear(); return
        }
        val ok = runCatching { check(f); use(f, p.getString(KEY_NAME, null) ?: FILE) }.isSuccess
        if (!ok) { clear() }
    }

    private fun clear() {
        typeface = null; family = null; familyBold = null; name = null; rev++
    }

    private fun use(f: File, shown: String) {
        val tf = Typeface.createFromFile(f)
        require(tf != null && tf != Typeface.DEFAULT) { "typeface" }
        // отрисовать пробную строку: негодные таблицы шрифта проявляются здесь, а не посреди списка
        val bmp = Bitmap.createBitmap(320, 48, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { typeface = tf; textSize = 24f }
        Canvas(bmp).drawText("Aa Бб Її Єє 0123.apk", 0f, 32f, paint)
        require(paint.measureText("Aa Бб 0123") > 0f) { "empty" }
        bmp.recycle()
        val bold = Typeface.create(tf, Typeface.BOLD)
        typeface = tf; family = FontFamily(tf); familyBold = FontFamily(bold); name = shown; rev++
    }

    /** Разбор оглавления файла шрифта: заголовок, таблицы в пределах файла, обязательные таблицы на месте. Иначе исключение. */
    fun check(f: File) {
        val len = f.length()
        require(len in 64..MAX_BYTES) { "size" }
        RandomAccessFile(f, "r").use { r ->
            var base = 0L
            var tag = r.readInt()
            if (tag == 0x74746366) {   // 'ttcf': набор шрифтов, берётся первый
                r.readInt(); require(r.readInt() >= 1) { "ttc" }
                base = r.readInt().toLong() and 0xffffffffL
                require(base in 12 until len - 12) { "ttc offset" }
                r.seek(base); tag = r.readInt()
            }
            require(tag == 0x00010000 || tag == 0x4F54544F || tag == 0x74727565) { "magic" }
            val n = r.readUnsignedShort()
            require(n in 4..200 && base + 12 + 16L * n <= len) { "tables" }
            r.skipBytes(6)
            val seen = HashSet<String>()
            repeat(n) {
                val t = ByteArray(4).also { r.readFully(it) }
                r.readInt()
                val off = r.readInt().toLong() and 0xffffffffL
                val size = r.readInt().toLong() and 0xffffffffL
                require(off + size <= len) { "table out of file" }
                if (size > 0) seen.add(String(t, Charsets.US_ASCII))
            }
            require(listOf("cmap", "head", "hhea", "hmtx", "maxp").all { it in seen }) { "required tables" }
            require(("glyf" in seen && "loca" in seen) || "CFF " in seen || "CFF2" in seen || "CBDT" in seen || "sbix" in seen) { "glyphs" }
        }
    }

    /** Результат приёма файла: 0 принят, 1 не шрифт, 2 больше лимита. */
    const val OK = 0
    const val BAD = 1
    const val BIG = 2

    /** Скопировать поток во временный файл и проверить (вызывать в фоне). Возвращает код результата; временный файл остаётся только при OK. */
    private fun stage(ctx: Context, input: InputStream): Int {
        val dir = File(ctx.applicationContext.filesDir, DIR).apply { mkdirs() }
        val tmp = File(dir, "new.tmp")
        try {
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BYTES) { tmp.delete(); AppLog.i("Font", "шрифт больше лимита"); return BIG }
                    out.write(buf, 0, n)
                }
            }
            check(tmp)
        } catch (e: Exception) {
            tmp.delete(); AppLog.i("Font", "шрифт не принят: " + e.message); return BAD
        }
        return OK
    }

    /** Применить подготовленный файл (главный поток: меняет состояние интерфейса). Возвращает false и возвращает прежний шрифт при неудаче. */
    private fun apply(ctx: Context, shown: String): Boolean {
        val dir = File(ctx.applicationContext.filesDir, DIR)
        val tmp = File(dir, "new.tmp")
        val f = file(ctx)
        val old = File(dir, "old.tmp")
        old.delete()
        if (f.isFile) f.renameTo(old)
        if (!tmp.renameTo(f)) { old.renameTo(f); return false }
        val p = sp(ctx)
        p.edit().putString(KEY_NAME, shown).putBoolean(KEY_UNPROVEN, true).commit()
        val ok = runCatching { use(f, shown) }.isSuccess
        if (!ok) {
            f.delete()
            if (old.isFile) old.renameTo(f)
            p.edit().remove(KEY_UNPROVEN).commit()
            init(ctx)
            return false
        }
        old.delete()
        Handler(Looper.getMainLooper()).postDelayed({ p.edit().putBoolean(KEY_UNPROVEN, false).apply() }, 4000)
        return true
    }

    /** Принять новый файл из потока (вызывать в корутине, не на главном потоке запись и проверка идут в фоне). Возвращает false и ничего не меняет, если это не годный шрифт или он слишком большой. */
    suspend fun install(ctx: Context, input: InputStream, shown: String): Boolean = installResult(ctx, input, shown) == OK

    /** То же, но с кодом результата: сообщение «больше 32 МБ» отличается от «это не шрифт». */
    suspend fun installResult(ctx: Context, input: InputStream, shown: String): Int {
        val code = withContext(Dispatchers.IO) { stage(ctx, input) }
        if (code != OK) return code
        return if (withContext(Dispatchers.Main) { apply(ctx, shown) }) OK else BAD
    }

    /** Сообщение пользователю о результате (три языка); для больших шрифтов добавляет предупреждение. */
    fun message(ctx: Context, code: Int, shown: String): String = when (code) {
        OK -> ctx.getString(R.string.font_done, shown) + sizeNote(ctx)
        BIG -> ctx.getString(R.string.font_big)
        else -> ctx.getString(R.string.font_bad)
    }

    private fun sizeNote(ctx: Context): String {
        val len = file(ctx).length()
        return if (len > HEAVY_BYTES) "\n" + ctx.getString(R.string.font_heavy, (len / 1048576).toString()) else ""
    }

    /** Вернуть прежний шрифт (обычный или узкий, как было выбрано). */
    fun remove(ctx: Context) {
        file(ctx).delete()
        sp(ctx).edit().remove(KEY_NAME).remove(KEY_UNPROVEN).apply()
        clear()
    }

    /** Из меню файла в «Файлах»: годится для приставок, где нет системного окна выбора файла. */
    fun installFromPath(path: String) {
        val ctx = Fm.sctx
        Fm.scope.launch {
            val shown = path.substringAfterLast('/')
            val code = runCatching { File(path).inputStream().use { stream -> installResult(ctx, stream, shown) } }.getOrDefault(BAD)
            Fm.say(message(ctx, code, shown))
        }
    }

    fun displayName(ctx: Context, uri: Uri): String = runCatching {
        ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: FILE
}

/** Пункт настроек «Файлы»: свой шрифт. */
@Composable
fun CustomFontSetting() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val shown = CustomFont.displayName(ctx, uri)
            val code = runCatching { ctx.contentResolver.openInputStream(uri)?.use { s -> CustomFont.installResult(ctx.applicationContext, s, shown) } }.getOrNull() ?: 1
            Toast.makeText(ctx, CustomFont.message(ctx, code, shown), Toast.LENGTH_LONG).show()
        }
    }
    Collapsible(stringResource(R.string.set_list_font) + ": " + (CustomFont.name ?: stringResource(R.string.font_none))) {
        androidx.compose.material3.Text(stringResource(R.string.set_list_font_hint), fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp))
        val pickLabel = stringResource(R.string.font_pick)
        val removeLabel = stringResource(R.string.font_remove)
        EqButtons(listOfNotNull(
            EqBtn(pickLabel) { runCatching { pick.launch(arrayOf("*/*")) }.onFailure { Toast.makeText(ctx, ctx.getString(R.string.font_no_picker), Toast.LENGTH_LONG).show() } },
            if (CustomFont.name != null) EqBtn(removeLabel) { CustomFont.remove(ctx.applicationContext) } else null,
        ))
    }
}
