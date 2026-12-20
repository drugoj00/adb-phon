package app.adbphon

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * 20.11.2026: настройки «Файлов»:
 * значок приложения у .apk, цвет стрелок у папок, компактные отступы дерева, режим боковой панели кнопок и масштаб её кнопок.
 */

@Composable
fun FilesApkIconSetting() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    SettingSwitch(UiPrefs.apkIcons, { UiPrefs.setApkIcons(ctx, it) }, stringResource(R.string.set_apk_icon), stringResource(R.string.set_apk_icon_hint))
}

@Composable
fun FilesCompactTreeSetting() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    SettingSwitch(UiPrefs.compactTree, { UiPrefs.setCompactTree(ctx, it) }, stringResource(R.string.set_compact_tree), stringResource(R.string.set_compact_tree_hint))
}

/** Палитра для своего цвета: белый, серо-голубой, настоящий чёрный (000000, код 111, 212121 дважды) и цвета папок. */
val ARROW_PALETTE: List<Color> = listOf(Color(0xFFFFFFFF), Color(0xFFB0BEC5), Color(0xFF000000)) + FOLDER_COLORS.take(12).map { it.second }

@Composable
fun FilesArrowColorSetting() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var dlg by remember { mutableStateOf(false) }
    HintTitle(stringResource(R.string.set_arrow_color), stringResource(R.string.set_arrow_color_hint))
    EqChoices(listOf(
        EqChoice(stringResource(R.string.arrow_auto), UiPrefs.arrowMode == 0) { UiPrefs.setArrowMode(ctx, 0) },
        EqChoice(stringResource(R.string.arrow_accent), UiPrefs.arrowMode == 1) { UiPrefs.setArrowMode(ctx, 1) },
        EqChoice(stringResource(R.string.arrow_blue), UiPrefs.arrowMode == 2) { UiPrefs.setArrowMode(ctx, 2) },
        EqChoice(stringResource(R.string.arrow_custom), UiPrefs.arrowMode == 3) { dlg = true },
    ), perRow = 2)
    if (dlg) PaletteDialog(stringResource(R.string.arrow_custom_title), UiPrefs.arrowCustom.takeIf { UiPrefs.arrowMode == 3 }, { UiPrefs.setArrowCustom(ctx, it) }, { dlg = false },
        sysSelected = UiPrefs.arrowMode == 3 && UiPrefs.arrowSys, onSystem = { UiPrefs.setArrowSystem(ctx) })
}

@Composable
private fun PaletteDialog(title: String, current: Int?, onPick: (Int) -> Unit, onClose: () -> Unit, sysSelected: Boolean = false, onSystem: (() -> Unit)? = null) {
    LAlertDialog(
        onDismissRequest = onClose,
        title = { Text(title, fontSize = 16.sp) },
        text = {
            Column(Modifier.barScroll(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // 31.0: цвет акцента системы (Android 12 и новее)
                if (SystemAccent.available && onSystem != null) {
                    val sc = SystemAccent.main
                    Box(Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(10.dp)).background(sc)
                        .border(if (sysSelected) 3.dp else 1.dp, if (sysSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                        .clickable { onSystem(); onClose() }, contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.sys_color), color = if (sc.luminance() > 0.5f) Color.Black else Color.White, fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
                    }
                }
                ARROW_PALETTE.chunked(5).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        row.forEach { c ->
                            val sel = current == c.toArgb()
                            Box(Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(c)
                                .border(if (sel) 3.dp else 1.dp, if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                                .clickable { onPick(c.toArgb()); onClose() })
                        }
                        repeat(5 - row.size) { Box(Modifier.size(46.dp)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.btn_close)) } },
    )
}

/** 43.0 (владелец 20.12.2026): названия файлов и папок в списках: перенос (по умолчанию) или бегущая строка. */
@Composable
fun FilesNameRunSetting() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    HintTitle(stringResource(R.string.set_name_run), stringResource(R.string.set_name_run_hint))
    EqChoices(listOf(
        EqChoice(stringResource(R.string.name_run_wrap), !UiPrefs.nameRun) { UiPrefs.setNameRun(ctx, false) },
        EqChoice(stringResource(R.string.name_run_marquee), UiPrefs.nameRun) { UiPrefs.setNameRun(ctx, true) },
    ), perRow = 2)
}

/** 26.11.2026 (слово владелицы): цвет закрашенного квадратика отметки. У родительской папки всегда оранжевый. */
@Composable
fun FilesCheckColorSetting() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var dlg by remember { mutableStateOf(false) }
    HintTitle(stringResource(R.string.set_check_color), stringResource(R.string.set_check_color_hint))
    EqChoices(listOf(
        EqChoice(stringResource(R.string.check_theme), UiPrefs.checkMode == 0) { UiPrefs.setCheckTheme(ctx) },
        EqChoice(stringResource(R.string.arrow_custom), UiPrefs.checkMode == 1) { dlg = true },
    ), perRow = 2)
    // 03.12.2026: вид отметки файла: метка (размер), фон и цвет текста отмеченной строки
    var dlgBg by remember { mutableStateOf(false) }
    var dlgTx by remember { mutableStateOf(false) }
    Text(stringResource(R.string.mark_size_title), fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, fontSize = 14.sp, modifier = Modifier.fillMaxWidth())
    EqChoices(listOf(
        EqChoice(stringResource(R.string.mark_big), UiPrefs.markSize == 0) { UiPrefs.setMarkSize(ctx, 0) },
        EqChoice(stringResource(R.string.mark_small), UiPrefs.markSize == 1) { UiPrefs.setMarkSize(ctx, 1) },
        EqChoice(stringResource(R.string.mark_none), UiPrefs.markSize == 2) { UiPrefs.setMarkSize(ctx, 2) },
    ), perRow = 3)
    Text(stringResource(R.string.sel_bg_title), fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, fontSize = 14.sp, modifier = Modifier.fillMaxWidth())
    EqChoices(listOf(
        EqChoice(stringResource(R.string.check_theme), UiPrefs.selBgMode == 0) { UiPrefs.setSelBgTheme(ctx) },
        EqChoice(stringResource(R.string.arrow_custom), UiPrefs.selBgMode == 1) { dlgBg = true },
    ), perRow = 2)
    Text(stringResource(R.string.sel_text_title), fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, fontSize = 14.sp, modifier = Modifier.fillMaxWidth())
    EqChoices(listOf(
        EqChoice(stringResource(R.string.sel_text_normal), UiPrefs.selTextMode == 0) { UiPrefs.setSelTextTheme(ctx) },
        EqChoice(stringResource(R.string.arrow_custom), UiPrefs.selTextMode == 1) { dlgTx = true },
    ), perRow = 2)
    if (dlgBg) PaletteDialog(stringResource(R.string.sel_bg_title), UiPrefs.selBg.takeIf { UiPrefs.selBgMode == 1 }, { UiPrefs.setSelBg(ctx, it) }, { dlgBg = false },
        sysSelected = UiPrefs.selBgMode == 1 && UiPrefs.selBgSys, onSystem = { UiPrefs.setSelBgSystem(ctx) })
    if (dlgTx) PaletteDialog(stringResource(R.string.sel_text_title), UiPrefs.selText.takeIf { UiPrefs.selTextMode == 1 }, { UiPrefs.setSelText(ctx, it) }, { dlgTx = false },
        sysSelected = UiPrefs.selTextMode == 1 && UiPrefs.selTextSys, onSystem = { UiPrefs.setSelTextSystem(ctx) })
    // 27.11.2026: образец без подписей принимали за кнопки, поэтому у каждого квадратика своя подпись
    Text(stringResource(R.string.check_ex_title), fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, fontSize = 14.sp, modifier = Modifier.fillMaxWidth())
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CheckSample(R.string.check_ex_on) { SelBox(true) }
        CheckSample(R.string.check_ex_parent) { SelBox(true, parent = true) }
        CheckSample(R.string.check_ex_partial) { SelBox(false, partial = true) }
        CheckSample(R.string.check_ex_off) { SelBox(false) }
    }
    if (dlg) PaletteDialog(stringResource(R.string.set_check_color), UiPrefs.checkCustom.takeIf { UiPrefs.checkMode == 1 }, { UiPrefs.setCheckCustom(ctx, it) }, { dlg = false },
        sysSelected = UiPrefs.checkMode == 1 && UiPrefs.checkSys, onSystem = { UiPrefs.setCheckSystem(ctx) })
}

/** Строка образца: квадратик и что он значит. Не нажимается. */
@Composable
private fun CheckSample(text: Int, box: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        box()
        Text(stringResource(text), fontSize = 14.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
fun SideModeSetting() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    HintTitle(stringResource(R.string.set_side_mode), stringResource(R.string.set_side_mode_hint))
    Text(stringResource(R.string.set_side_scale), fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, fontSize = 14.sp, modifier = Modifier.fillMaxWidth())
    EqChoices(listOf(
        EqChoice(stringResource(R.string.side_scale_auto), UiPrefs.sideScale == 0) { UiPrefs.setSideScale(ctx, 0) },
        EqChoice("+15%", UiPrefs.sideScale == 1) { UiPrefs.setSideScale(ctx, 1) },
        EqChoice("+30%", UiPrefs.sideScale == 2) { UiPrefs.setSideScale(ctx, 2) },
    ), perRow = 3)
}
