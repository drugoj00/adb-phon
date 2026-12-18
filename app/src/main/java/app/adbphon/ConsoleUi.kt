package app.adbphon

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Palette
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import app.adbphon.FloorText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

/** «Мои команды»: сохранённые команды с именем (prefs «adbphon», ключ my_cmds, входят в резервную копию настроек). */
object MyCmds {
    class Item(val name: String, val cmd: String)
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("adbphon", Context.MODE_PRIVATE)
    fun load(ctx: Context): List<Item> = runCatching {
        val a = JSONArray(sp(ctx).getString("my_cmds", "[]"))
        (0 until a.length()).map { val o = a.getJSONObject(it); Item(o.optString("n"), o.optString("c")) }.filter { it.name.isNotBlank() && it.cmd.isNotBlank() }
    }.getOrDefault(emptyList())
    fun save(ctx: Context, list: List<Item>) {
        val a = JSONArray(); list.forEach { a.put(JSONObject().put("n", it.name).put("c", it.cmd)) }
        sp(ctx).edit().putString("my_cmds", a.toString()).apply()
    }
}


/** Поле и кнопка: в одну строку, на узком экране (меньше 400 dp) поле на всю ширину, кнопка под ним. */
@Composable
private fun FieldBtnRow(field: @Composable (Modifier) -> Unit, btn: @Composable () -> Unit) {
    if (LocalConfiguration.current.screenWidthDp < 400) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) { field(Modifier.fillMaxWidth()); btn() }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { field(Modifier.weight(1f)); btn() }
    }
}

/**
 * «Ещё → Консоль» (7.0, в точности по образцу консоли Pulsar): окно терминала с живым сеансом (root, ADB или помощник),
 * строка ввода с кнопкой «Выполнить», история (↑ ↓ и список), клавиши Ctrl+C, Ctrl+D, Ctrl+Z, Tab, Esc, быстрые символы,
 * копирование всего вывода и последнего вывода, вставка, очистка, перезапуск сеанса, выделение слова долгим нажатием,
 * сохранение удачной команды («Мои команды»: запуск одним нажатием). Размер шрифта и цвета окна - в «Настройках».
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsolePage() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("adbphon", Context.MODE_PRIVATE) }
    val clip = LocalClipboardManager.current
    val wide = LocalConfiguration.current.screenWidthDp >= 700
    var input by remember { mutableStateOf("") }
    var hist by remember { mutableStateOf((prefs.getString("console_hist", "") ?: "").split('\u0001').filter { it.isNotBlank() }) }
    var histPos by remember { mutableStateOf(-1) }
    // 42.0: размер шрифта меняется прямо у окна, подсветка, перенос строк и окно на весь экран
    var fontSp by remember { mutableStateOf(Term.fontSp(ctx)) }
    var wrap by remember { mutableStateOf(prefs.getBoolean("term_wrap", true)) }
    var paint by remember { mutableStateOf(prefs.getBoolean("term_hl", true)) }
    var full by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val hscroll = rememberScrollState()
    var saveName by remember { mutableStateOf("") }
    var savedNote by remember { mutableStateOf("") }
    var mine by remember { mutableStateOf(MyCmds.load(ctx)) }
    val text by Term.text
    val running by Term.running
    val mode by Term.mode
    val scroll = rememberScrollState()
    val fgC = Color(Term.fg(ctx)); val bgC = Color(Term.bg(ctx))
    var selA by remember { mutableStateOf(-1) }
    var selB by remember { mutableStateOf(-1) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var copiedNote by remember { mutableStateOf("") }
    // 9.0: печатать и вставлять можно прямо в окне терминала: нажатие на окно даёт фокус скрытому полю, набранное видно после приглашения оболочки
    val typeFocus = remember { FocusRequester() }
    var tfv by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }   // курсор скрытого поля всегда в конце после вставки, истории и кнопок символов
    // курсор: мигает, когда терминал ждёт ввода; при вводе горит ровно (после каждого нажатия ~0,6 с); пока команда выполняется, курсора нет
    val idle = running && (text.endsWith("$ ") || text.endsWith("# "))
    var solid by remember { mutableStateOf(false) }
    var blinkOn by remember { mutableStateOf(true) }
    LaunchedEffect(input) { if (input.isNotEmpty()) { solid = true; kotlinx.coroutines.delay(600); solid = false } }
    LaunchedEffect(idle) { blinkOn = true; while (idle) { kotlinx.coroutines.delay(530); blinkOn = !blinkOn } }
    LaunchedEffect(input) { if (tfv.text != input) tfv = androidx.compose.ui.text.input.TextFieldValue(input, androidx.compose.ui.text.TextRange(input.length)) }
    var typing by remember { mutableStateOf(false) }
    val kbc = LocalSoftwareKeyboardController.current
    LaunchedEffect(text.length) { if (selA >= text.length) { selA = -1; selB = -1 } }
    LaunchedEffect(Unit) { Term.ensure(ctx) }
    LaunchedEffect(text, input) { kotlinx.coroutines.delay(30); scroll.scrollTo(scroll.maxValue) }
    // 9.0: вставленный многострочный текст не запускается сам: он виден в строке ввода, а по Enter спрашивается подтверждение «Выполнить N строк?»
    var pendingRun by remember { mutableStateOf(false) }
    fun doSend() {
        val c = input.trim()
        if (c.isNotEmpty()) {
            hist = (listOf(c) + hist.filter { it != c }).take(30)
            prefs.edit().putString("console_hist", hist.joinToString("\u0001")).apply()
        }
        Term.sendLine(input)
        input = ""; histPos = -1
    }
    fun send() {
        val n = input.split('\n').count { it.isNotBlank() }
        if (n > 1) pendingRun = true else doSend()
    }
    fun histMove(d: Int) {
        if (hist.isEmpty()) return
        histPos = (histPos + d).coerceIn(-1, hist.size - 1)
        input = if (histPos < 0) "" else hist[histPos]
    }
    fun addTxt(s: String) { input += s.replace("\r\n", "\n").replace('\r', '\n').trimEnd('\n') }
    val toSave = input.ifBlank { hist.firstOrNull().orEmpty() }
    if (pendingRun) {
        val n = input.split('\n').count { it.isNotBlank() }
        LAlertDialog(
            onDismissRequest = { pendingRun = false },
            title = { Text(stringResource(R.string.tc_runml_n, n)) },
            text = { Text(input.take(400), fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
            confirmButton = { TextButton({ pendingRun = false; doSend() }) { Text(stringResource(R.string.tc_runml_go)) } },
            dismissButton = { TextButton({ pendingRun = false }) { Text(stringResource(R.string.tc_runml_cancel)) } },
        )
    }
    // в режиме без переноса окно само едет вбок за курсором, а после вывода возвращается к началу строк
    LaunchedEffect(input, text, wrap) {
        if (wrap) return@LaunchedEffect
        kotlinx.coroutines.delay(60)
        val l = layout
        if (input.isEmpty() || l == null) hscroll.scrollTo(0)
        else {
            val x = l.getCursorRect((text.length + input.length).coerceAtMost(l.layoutInput.text.length)).left.toInt()
            val view = hscroll.viewportSize
            if (view > 0) hscroll.scrollTo((x - view + 80).coerceIn(0, hscroll.maxValue))
        }
    }
    fun setSize(v: Int) {
        fontSp = v.coerceIn(NumberSliderRules.TERM_FONT.min, NumberSliderRules.TERM_FONT.max)
        Term.setFontSp(ctx, fontSp)
    }
    @Composable
    fun ViewButtons() {
            OutlinedButton(onClick = { full = !full }) { Text(stringResource(if (full) R.string.tc_full_close else R.string.tc_full)) }
            OutlinedButton(enabled = fontSp > NumberSliderRules.TERM_FONT.min, onClick = { setSize(fontSp - 1) }) { Text("A-") }
            OutlinedButton(enabled = fontSp < NumberSliderRules.TERM_FONT.max, onClick = { setSize(fontSp + 1) }) { Text("A+") }
            androidx.compose.material3.FilterChip(selected = paint, onClick = { paint = !paint; prefs.edit().putBoolean("term_hl", paint).apply() }, label = { Text(stringResource(R.string.tc_paint)) })
            androidx.compose.material3.FilterChip(selected = wrap, onClick = { wrap = !wrap; prefs.edit().putBoolean("term_wrap", wrap).apply() }, label = { Text(stringResource(R.string.tc_wrap)) })
    }
    // на весь экран кнопки идут одной строкой с прокруткой вбок, чтобы не отнимать высоту у вывода
    @Composable
    fun ViewRow() {
        if (full) { val st = rememberScrollState(); Row(Modifier.fillMaxWidth().mouseScrollX(st).horizontalScroll(st), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) { ViewButtons() } }
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { ViewButtons() }
    }
    @Composable
    fun TermWindow(modifier: Modifier) {
        // окно вывода: фон и текст по настройкам, контур цвета темы; выделение своё: фон выделения = цвет текста, текст в нём = цвет фона
        val shape = RoundedCornerShape(6.dp)
        Box(modifier) {
            Box(Modifier.fillMaxSize().background(bgC, shape)
                .border(2.dp, MaterialTheme.colorScheme.onSurface, shape).clip(shape)
                .pointerInput(Unit) { detectTapGestures(onTap = { selA = -1; selB = -1; runCatching { typeFocus.requestFocus() }; kbc?.show() }) }
                .verticalScrollbar(scroll).verticalScroll(scroll)
                // без переноса окно тянется вбок в любом месте, а не только по самим строкам
                .then(if (wrap) Modifier else Modifier.mouseScrollX(hscroll, plainWheel = false, holdSelects = true).horizontalScroll(hscroll)).padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 40.dp)) {   // справа место под значок «Вставить»
                val light = bgC.luminance() > 0.6f
                val curColor = if (light) Color(0xFF0F766E) else Color(0xFF5EEAD4)   // бирюзовый акцент интерфейса, виден на светлом и тёмном фоне
                val curShown = idle && (solid || blinkOn)
                val marks = remember(text, paint) { if (paint) TermPaint.spans(text) else emptyList() }
                val styled = remember(marks, text, selA, selB, fgC, bgC, input, idle, curShown) {
                    buildAnnotatedString {
                        append(text)
                        append(input)
                        for (m in marks) addStyle(
                            when (m.kind) {
                                TermPaint.Kind.PROMPT, TermPaint.Kind.NOTE, TermPaint.Kind.NULL -> SpanStyle(color = fgC.copy(alpha = .6f))
                                TermPaint.Kind.CMD -> SpanStyle(color = if (light) Color(0xFF0369A1) else Color(0xFF38D9FF), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                TermPaint.Kind.NUMBER -> SpanStyle(color = if (light) Color(0xFF9A3412) else Color(0xFFFFD166))
                                TermPaint.Kind.ERROR -> SpanStyle(color = if (light) Color(0xFFB91C1C) else Color(0xFFFF8A80))
                            }, m.start, m.end,
                        )
                        // набираемая команда выделена так же, как отправленная
                        if (paint && input.isNotEmpty()) addStyle(SpanStyle(color = if (light) Color(0xFF0369A1) else Color(0xFF38D9FF), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), text.length, text.length + input.length)
                        if (idle) { val st = length; append("█"); addStyle(SpanStyle(color = if (curShown) curColor else Color.Transparent), st, length) }
                        if (selA >= 0 && selB > selA) addStyle(SpanStyle(color = bgC, background = fgC), selA.coerceAtMost(text.length), selB.coerceAtMost(text.length))
                    }
                }
                Text(styled, color = fgC, fontFamily = FontFamily.Monospace, fontSize = fontSp.sp, lineHeight = (fontSp + 4).sp, softWrap = wrap,
                    onTextLayout = { layout = it },
                    modifier = Modifier
                        .pointerInput(Unit) {
                            var aS = 0; var aE = 0
                            detectDragGesturesAfterLongPress(
                                onDragStart = { pos -> layout?.let { l -> val o = l.getOffsetForPosition(pos); val w = l.getWordBoundary(o); aS = w.start; aE = w.end; selA = aS; selB = aE } },
                                onDrag = { change, _ -> change.consume(); layout?.let { l -> val o = l.getOffsetForPosition(change.position); selA = minOf(aS, o); selB = maxOf(aE, o) } },
                                onDragEnd = {}, onDragCancel = {}
                            )
                        })
            }
            BasicTextField(value = tfv, onValueChange = { tfv = it; input = it.text; histPos = -1 }, singleLine = true,
                modifier = Modifier.size(1.dp).graphicsLayer { alpha = 0f }.focusRequester(typeFocus).onFocusChanged { typing = it.isFocused }
                    .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { send(); true } else false },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send, autoCorrect = false), keyboardActions = KeyboardActions(onSend = { send() }))
            // значок «Вставить» в углу окна (справа от текста: строки кончаются раньше значка)
            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.ContentPaste, stringResource(R.string.tc_paste), tint = bgC,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(28.dp).background(fgC.copy(alpha = .8f), RoundedCornerShape(6.dp)).clickable { clip.getText()?.text?.let { addTxt(it) }; runCatching { typeFocus.requestFocus() }; kbc?.show() }.padding(4.dp))
        }
    }
    if (full) LDialog({ full = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ViewRow()
                TermWindow(Modifier.fillMaxWidth().weight(1f))
                val keys = rememberScrollState()
                Row(Modifier.fillMaxWidth().mouseScrollX(keys).horizontalScroll(keys), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (selA >= 0 && selB > selA) Button(onClick = { clip.setText(AnnotatedString(text.substring(selA.coerceAtMost(text.length), selB.coerceAtMost(text.length)))); selA = -1; selB = -1 }) { Text(stringResource(R.string.tc_copy_sel)) }
                    OutlinedButton(enabled = running, onClick = { Term.interrupt(ctx) }) { Text("Ctrl+C") }
                    OutlinedButton(enabled = running, onClick = { Term.sendKey(9) }) { Text("Tab") }
                    OutlinedButton(onClick = { histMove(1) }) { Text("↑") }
                    OutlinedButton(onClick = { histMove(-1) }) { Text("↓") }
                    for (k in listOf("/", "|", "~", "-", ">", "<", "&", "$", "\"", "'", "*", ";", "\\", "#")) OutlinedButton(onClick = { addTxt(k) }) { Text(k) }
                    OutlinedButton(onClick = { val o = Term.lastOutput(); if (o.isNotEmpty()) clip.setText(AnnotatedString(o)) }) { Text(stringResource(R.string.tc_copy_last)) }
                    OutlinedButton(onClick = { Term.clear() }) { Text(stringResource(R.string.tc_clear)) }
                    if (!running) Button(onClick = { Term.reconnect(ctx) }) { Text(stringResource(R.string.cld_tc_reconnect)) }
                }
            }
        }
    }
    TabColumn("tab.console", Modifier.fillMaxSize(), 12.dp, Arrangement.spacedBy(8.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HintTitle(stringResource(if (!running) R.string.sub_console else when (mode) { "root" -> R.string.sub_console_root; "helper" -> R.string.sub_console_helper; else -> R.string.sub_console_adb }), stringResource(when {
                    !running && Term.wanted().isEmpty() -> R.string.tc_no_access
                    !running -> R.string.tc_stopped
                    mode == "root" -> R.string.tc_via_root
                    mode == "helper" -> R.string.tc_via_helper
                    else -> R.string.tc_via_adb
                }) + "\n\n" + stringResource(R.string.tc_select_hint) + "\n\n" + stringResource(R.string.tc_type_hint), titleStyle = MaterialTheme.typography.titleSmall, hintStyle = MaterialTheme.typography.labelMedium)
                if (!full) ViewRow()
                if (!full) TermWindow(Modifier.fillMaxWidth().height(if (wide) 420.dp else 300.dp))
                if (selA >= 0 && selB > selA) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = { val part = text.substring(selA.coerceAtMost(text.length), selB.coerceAtMost(text.length)); clip.setText(AnnotatedString(part)); copiedNote = ctx.getString(R.string.tc_copied_pv, part.take(40)); selA = -1; selB = -1 }) { Text(stringResource(R.string.tc_copy_sel)) }
                    OutlinedButton(onClick = { selA = -1; selB = -1 }) { Text(stringResource(R.string.tc_unsel)) }
                }
                if (copiedNote.isNotEmpty()) Text(copiedNote, style = MaterialTheme.typography.labelMedium)
                // 9.0: строки «Команда» с кнопкой «Выполнить» больше нет: команда печатается прямо в окне вывода (нажатие на окно), Enter выполняет
                // 10.0: сеанс не идёт (обрыв связи или exit): переподключение в ту же папку
                if (!running) Button(onClick = { Term.reconnect(ctx) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.cld_tc_reconnect)) }
                // управляющие клавиши
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(enabled = running, onClick = { Term.interrupt(ctx) }) { Text("Ctrl+C") }
                    OutlinedButton(enabled = running, onClick = { Term.sendKey(4) }) { Text("Ctrl+D") }
                    OutlinedButton(enabled = running, onClick = { Term.sendKey(26) }) { Text("Ctrl+Z") }
                    OutlinedButton(enabled = running, onClick = { Term.sendKey(9) }) { Text("Tab") }
                    OutlinedButton(enabled = running, onClick = { Term.sendKey(27) }) { Text("Esc") }
                    OutlinedButton(onClick = { histMove(1) }) { Text("↑") }
                    OutlinedButton(onClick = { histMove(-1) }) { Text("↓") }
                }
                // символы, которых не хватает на экранной клавиатуре
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (s in listOf("/", "|", "~", "-", ">", "<", "&", "$", "\"", "'", "*", ";", "\\", "#")) {
                        OutlinedButton(onClick = { addTxt(s) }) { Text(s) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(onClick = { clip.setText(AnnotatedString(text)); copiedNote = ctx.getString(R.string.tc_copied_pv, text.trim().take(40)) }) { Text(stringResource(R.string.tc_copy)) }
                    OutlinedButton(onClick = { val o = Term.lastOutput(); if (o.isNotEmpty()) { clip.setText(AnnotatedString(o)); copiedNote = ctx.getString(R.string.tc_copied_pv, o.take(40)) } else copiedNote = ctx.getString(R.string.tc_nothing) }) { Text(stringResource(R.string.tc_copy_last)) }
                    OutlinedButton(onClick = { Term.clear() }) { Text(stringResource(R.string.tc_clear)) }
                    OutlinedButton(onClick = { Term.restart(ctx) }) { Text(stringResource(R.string.tc_restart)) }
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HintTitle(stringResource(R.string.tc_save_title), stringResource(R.string.tc_save_hint), titleStyle = MaterialTheme.typography.titleSmall, hintStyle = MaterialTheme.typography.bodySmall)
                if (toSave.isNotBlank()) Text(toSave, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                FieldBtnRow(field = { fm ->
                    OutlinedTextField(value = saveName, onValueChange = { saveName = it }, label = { Text(stringResource(R.string.tc_my_name)) }, singleLine = true, modifier = fm)
                }) {
                    OutlinedButton(enabled = saveName.isNotBlank() && toSave.isNotBlank(), onClick = {
                        mine = mine.filter { it.name != saveName.trim() } + MyCmds.Item(saveName.trim(), toSave.trim()); MyCmds.save(ctx, mine)
                        savedNote = ctx.getString(R.string.tc_saved, saveName.trim()); saveName = ""
                    }) { Text(stringResource(R.string.tc_save)) }
                }
                if (savedNote.isNotEmpty()) Text(savedNote, style = MaterialTheme.typography.bodySmall)
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.tc_my_title), style = MaterialTheme.typography.titleSmall)
                for (m in mine) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.name, style = MaterialTheme.typography.bodyMedium)
                        Text(m.cmd, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), maxLines = 2)
                    }
                    Button(enabled = running, onClick = { Term.sendLine(m.cmd) }) { Text("▶") }
                    OutlinedButton(onClick = { input = m.cmd }) { Text("✎") }
                    OutlinedButton(onClick = { mine = mine.filter { it.name != m.name }; MyCmds.save(ctx, mine) }) { Text("✕") }
                }
            }
        }
        if (hist.isNotEmpty()) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(stringResource(R.string.tc_hist), style = MaterialTheme.typography.titleSmall)
                for (h in hist.take(12)) Text(h, Modifier.fillMaxWidth().clickable { input = h }.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), maxLines = 2)
            }
        }
    }
}

/** «Окно терминала» в «Настройках» (как у Pulsar): размер шрифта, цвет окна и цвет текста (готовые цвета и свой HEX), предпросмотр и сброс. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TermSettings() {
    val ctx = LocalContext.current
    var bg by remember { mutableStateOf(Term.bg(ctx)) }
    var fg by remember { mutableStateOf(Term.fg(ctx)) }
    var bgSys by remember { mutableStateOf(Term.bgSystem(ctx)) }
    var fgSys by remember { mutableStateOf(Term.fgSystem(ctx)) }
    var fs by remember { mutableStateOf(Term.fontSp(ctx).toFloat()) }
    val bgs = listOf(0xFF1B3F72, 0xFF0B2545, 0xFF10151A, 0xFF000000, 0xFF14532D, 0xFF3B0764, 0xFF475569, 0xFFF8FAFC)
    val fgs = listOf(0xFFFFFFFF, 0xFFEAF2FF, 0xFFFDE68A, 0xFF86EFAC, 0xFF67E8F9, 0xFFFDBA74, 0xFFCBD5E1, 0xFF0F172A)
    @Composable
    fun swatches(list: List<Long>, cur: Int, sysSel: Boolean, onSys: () -> Unit, set: (Int) -> Unit) {
        // 9.0: кружки цветов в одну строку (своего цвета HEX больше нет)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            // 31.0: первый кружок со значком палитры: цвет акцента телефона (Android 12 и новее)
            if (SystemAccent.available) {
                val sc = SystemAccent.main
                Box(Modifier.size(30.dp).clip(CircleShape).background(sc)
                    .border(if (sysSel) 3.dp else 1.dp, if (sysSel) MaterialTheme.colorScheme.onSurface else Color.Gray, CircleShape)
                    .clickable { onSys() }, contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Palette, stringResource(R.string.sys_color), Modifier.size(18.dp), tint = if (sc.luminance() > 0.5f) Color.Black else Color.White)
                }
            }
            for (c in list) {
                val ci = c.toInt()
                Box(Modifier.size(30.dp).clip(CircleShape).background(Color(ci))
                    .border(if (cur == ci && !sysSel) 3.dp else 1.dp, if (cur == ci && !sysSel) MaterialTheme.colorScheme.onSurface else Color.Gray, CircleShape)
                    .clickable { set(ci) })
            }
        }
    }
    Text(stringResource(R.string.tc_set_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
    val shape = RoundedCornerShape(6.dp)
    Box(Modifier.fillMaxWidth().background(Color(bg), shape).border(2.dp, MaterialTheme.colorScheme.onSurface, shape).padding(10.dp)) {
        Text("a14xm:/sdcard \$ ls -l\ntotal 0\ndrwxrwx--x 2 root sdcard_rw DCIM", color = Color(fg), fontFamily = FontFamily.Monospace, fontSize = fs.toInt().sp)
    }
    Text(stringResource(R.string.tc_set_size), Modifier.padding(top = 8.dp))
    // 10.0 (num): число справа от ползунка, нажатие открывает ввод своего значения
    NumberSlider(fs, { fs = it }, NumberSliderRules.TERM_FONT, stringResource(R.string.tc_set_size), steps = 14, onValueChangeFinished = { Term.setFontSp(ctx, kotlin.math.round(fs).toInt()) })
    Text(stringResource(R.string.tc_set_bg), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
    swatches(bgs, bg, bgSys, { bgSys = true; bg = SystemAccent.argb(ctx); Term.setBgSystem(ctx) }) { bgSys = false; bg = it; Term.setBg(ctx, it) }
    Text(stringResource(R.string.tc_set_fg), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
    swatches(fgs, fg, fgSys, { fgSys = true; fg = SystemAccent.argb(ctx); Term.setFgSystem(ctx) }) { fgSys = false; fg = it; Term.setFg(ctx, it) }
    OutlinedButton(onClick = { bgSys = false; fgSys = false; bg = Term.BG_DEFAULT; fg = Term.FG_DEFAULT; fs = 13f; Term.setBg(ctx, bg); Term.setFg(ctx, fg); Term.setFontSp(ctx, 13) }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.tc_set_reset)) }
}
