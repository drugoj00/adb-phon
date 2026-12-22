package app.adbphon

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 44.0: окно «Свой язык» (как в «Меню приложений» 30.0): код и название, автоперевод по сети, файл для перевода и загрузка готового файла. */
@Composable
internal fun LangDialog(vm: MainViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf(LangPack.pref(ctx, "code", LangPack.saved(ctx).let { LangPack.code })) }
    var name by remember { mutableStateOf(LangPack.pref(ctx, "name", LangPack.name)) }
    var engine by remember { mutableStateOf(LangPack.pref(ctx, "engine", LangTranslate.MYMEMORY)) }
    var key by remember { mutableStateOf(LangPack.pref(ctx, "key_$engine")) }
    var url by remember { mutableStateOf(LangPack.pref(ctx, "url_${LangTranslate.LIBRE}", "https://libretranslate.com")) }
    var have by remember { mutableStateOf(LangPack.count()) }
    val allCount = remember { LangPack.english(ctx).size }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    fun cleanCode() = code.trim().lowercase().replace('_', '-')

    val saveFile = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { to ->
        if (to != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    LangPack.setPref(ctx, "code", cleanCode()); LangPack.setPref(ctx, "name", name.trim())
                    ctx.contentResolver.openOutputStream(to, "wt")!!.use { it.write(LangPack.exportJson(ctx, cleanCode(), name.trim()).toByteArray(Charsets.UTF_8)) }
                }.isSuccess
            }
            toast(if (ok) ctx.getString(R.string.lc_saved) else ctx.getString(R.string.lc_bad_file))
        }
    }
    val openFile = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { from ->
        if (from != null) scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val text = ctx.contentResolver.openInputStream(from)!!.use { it.readBytes() }.toString(Charsets.UTF_8)
                    val imp = LangPack.parse(ctx, text)
                    val merged = HashMap(LangPack.saved(ctx)); merged.putAll(imp.strings)
                    val c = if (imp.code != "xx") imp.code else cleanCode().ifBlank { "xx" }
                    val n = imp.name.ifBlank { name.trim() }
                    LangPack.save(ctx, c, n, merged)
                    Triple(imp, c, n)
                }.getOrNull()
            }
            if (r == null) toast(ctx.getString(R.string.lc_bad_file))
            else {
                code = r.second; name = r.third; have = LangPack.count()
                toast(ctx.getString(R.string.lc_imported, r.first.strings.size, r.first.skipped))
            }
        }
    }

    fun start() {
        val c = cleanCode()
        if (c.isBlank()) { toast(ctx.getString(R.string.lc_need_code)); return }
        if ((engine == LangTranslate.DEEPL || engine == LangTranslate.GOOGLE) && key.isBlank()) { toast(ctx.getString(R.string.lc_need_key)); return }
        if (engine == LangTranslate.LIBRE && url.isBlank()) { toast(ctx.getString(R.string.lc_need_url)); return }
        LangPack.setPref(ctx, "code", c); LangPack.setPref(ctx, "name", name.trim()); LangPack.setPref(ctx, "engine", engine)
        LangPack.setPref(ctx, "key_$engine", key.trim()); LangPack.setPref(ctx, "url_${LangTranslate.LIBRE}", url.trim())
        LangTranslate.start(ctx, c, name.trim().ifBlank { c }, engine)
    }

    // после окончания автоперевода обновляем счётчик
    val busy = LangTranslate.running
    LaunchedEffect(busy, LangTranslate.done) { have = LangPack.count() }
    // автоперевод закончился целиком: язык включается сам, файл не нужен
    var sawBusy by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) sawBusy = true
        else if (sawBusy && LangTranslate.result == "ok" && LangPack.count() > 0 && vm.lang != LangPack.CUSTOM) {
            vm.changeLang(LangPack.CUSTOM); onClose()
        }
    }

    LAlertDialog(
        onDismissRequest = onClose, wide = true, ime = true,
        title = { Text(stringResource(R.string.lc_title)) },
        text = {
            Column(Modifier.barScroll(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.lc_hint), fontSize = 12.sp)
                Text(stringResource(R.string.lc_code), fontSize = 12.sp)
                OutlinedTextField(code, { code = it; LangPack.setPref(ctx, "code", cleanCode()) }, Modifier.fillMaxWidth(), singleLine = true)
                Text(stringResource(R.string.lc_name), fontSize = 12.sp)
                OutlinedTextField(name, { name = it; LangPack.setPref(ctx, "name", it.trim()) }, Modifier.fillMaxWidth(), singleLine = true)
                Text(stringResource(R.string.lc_have, have, allCount), fontSize = 13.sp)

                Text(stringResource(R.string.lc_auto), fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                Text(stringResource(R.string.lc_auto_h), fontSize = 12.sp)
                Text(stringResource(R.string.lc_engine), fontSize = 13.sp)
                EqChoices(
                    listOf(
                        LangTranslate.MYMEMORY to R.string.lc_eng_mm, LangTranslate.LIBRE to R.string.lc_eng_libre,
                        LangTranslate.DEEPL to R.string.lc_eng_deepl, LangTranslate.GOOGLE to R.string.lc_eng_google,
                    ).map { (id, res) -> EqChoice(stringResource(res), engine == id) { engine = id; key = LangPack.pref(ctx, "key_$id") } },
                    perRow = 1,
                )
                if (engine == LangTranslate.LIBRE) {
                    Text(stringResource(R.string.lc_url), fontSize = 12.sp)
                    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true)
                }
                if (engine != LangTranslate.MYMEMORY) {
                    Text(stringResource(R.string.lc_key), fontSize = 12.sp)
                    OutlinedTextField(key, { key = it; LangPack.setPref(ctx, "key_$engine", it.trim()) }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation())
                    Text(stringResource(R.string.lc_key_h), fontSize = 11.sp)
                }
                EqButtons(listOf(
                    if (busy) EqBtn(stringResource(R.string.lc_stop)) { LangTranslate.stop() } else EqBtn(stringResource(R.string.lc_start)) { start() },
                ))
                if (busy) Text(stringResource(R.string.lc_progress, LangTranslate.done, LangTranslate.total), fontSize = 13.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.primary)
                else {
                    val r = LangTranslate.result
                    val msg = when {
                        r == "ok" -> stringResource(R.string.lc_done, have)
                        r == "limit" -> stringResource(R.string.lc_limit)
                        r.startsWith("err:") -> stringResource(R.string.lc_err, r.removePrefix("err:"))
                        else -> ""
                    }
                    if (msg.isNotEmpty()) Text(msg, fontSize = 13.sp)
                }

                Text(stringResource(R.string.lc_manual), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                EqButtons(listOf(
                    EqBtn(stringResource(R.string.lc_export)) { saveFile.launch("adbphon-lang-${cleanCode().ifBlank { "xx" }}.json") },
                    EqBtn(stringResource(R.string.lc_import)) { openFile.launch(arrayOf("*/*")) },
                ), perRow = 1)
                Text(stringResource(R.string.lc_export_h) + " " + stringResource(R.string.lc_import_h), fontSize = 11.sp)
                EqButtons(listOf(
                    EqBtn(stringResource(R.string.lc_use)) {
                        if (LangPack.count() == 0) toast(ctx.getString(R.string.lc_have, 0, allCount))
                        else { vm.changeLang(LangPack.CUSTOM); onClose() }
                    },
                    EqBtn(stringResource(R.string.lc_remove)) {
                        LangTranslate.stop(); LangPack.clear(ctx); have = 0
                        if (vm.lang == LangPack.CUSTOM) vm.changeLang("auto")
                    },
                ))
            }
        },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.btn_close)) } },
    )
}
