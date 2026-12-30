package app.adbphon

import android.content.Context
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

/**
 * 45.0 (слово владельца 25.12.2026, пункты по сверке настроек и твиков X-plore): общие настройки новых возможностей «Файлов».
 * Хранятся в тех же настройках «fm», что и прочие настройки файлового менеджера. Читаются лениво при первом обращении.
 */
object X45 {
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("fm", Context.MODE_PRIVATE)

    /** Панели: 0 авто (решает программа по размеру экрана), 1 одна, 2 две. Отдельно для портрета и ландшафта. */
    var layoutP by mutableIntStateOf(0); private set
    var layoutL by mutableIntStateOf(0); private set
    /** Сетка: 0 выключена, 1 только в папках с медиа, 2 везде. */
    var gridMode by mutableIntStateOf(1); private set
    /** Кнопка меню (три точки) у каждой строки. */
    var rowBtn by mutableStateOf(false); private set
    /** Сведения о медиа во второй строке. */
    var mediaInfo by mutableStateOf(false); private set
    /** Root только на чтение: запись через root и ADB в ограниченные папки закрыта. */
    @Volatile var rootRo = false; private set
    /** Сигнал по окончании операции: 0 нет, 1 вибрация, 2 звук, 3 оба. */
    var opDone by mutableIntStateOf(0); private set
    private var loaded = false

    fun ensure(ctx: Context) {
        if (loaded) return
        loaded = true
        val p = sp(ctx)
        layoutP = p.getInt("x45_lay_p", 0).coerceIn(0, 2)
        layoutL = p.getInt("x45_lay_l", 0).coerceIn(0, 2)
        gridMode = p.getInt("x45_grid", 1).coerceIn(0, 2)
        rowBtn = p.getBoolean("x45_rowbtn", false)
        mediaInfo = p.getBoolean("x45_media", false)
        rootRo = p.getBoolean("x45_root_ro", false)
        opDone = p.getInt("x45_done", 0).coerceIn(0, 3)
    }

    fun setLayoutP(ctx: Context, v: Int) { layoutP = v; sp(ctx).edit().putInt("x45_lay_p", v).apply() }
    fun setLayoutL(ctx: Context, v: Int) { layoutL = v; sp(ctx).edit().putInt("x45_lay_l", v).apply() }
    fun setGrid(ctx: Context, v: Int) { gridMode = v; sp(ctx).edit().putInt("x45_grid", v).apply() }
    fun setRowBtn(ctx: Context, v: Boolean) { rowBtn = v; sp(ctx).edit().putBoolean("x45_rowbtn", v).apply() }
    fun setMediaInfo(ctx: Context, v: Boolean) { mediaInfo = v; sp(ctx).edit().putBoolean("x45_media", v).apply() }
    fun setRootRo(ctx: Context, v: Boolean) { rootRo = v; sp(ctx).edit().putBoolean("x45_root_ro", v).apply() }
    fun setOpDone(ctx: Context, v: Int) { opDone = v; sp(ctx).edit().putInt("x45_done", v).apply() }

    /** Сигнал по окончании долгой операции (копирование, перенос, удаление): вибрация и/или звук уведомления по настройке. */
    fun fireDone(ctx: Context) {
        val m = opDone
        if (m == 0) return
        val app = ctx.applicationContext
        if (m and 1 != 0) runCatching {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            else @Suppress("DEPRECATION") (app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
            if (v != null && v.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 120, 90, 120), -1))
                else @Suppress("DEPRECATION") v.vibrate(longArrayOf(0, 120, 90, 120), -1)
            }
        }
        if (m and 2 != 0) runCatching {
            val u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            RingtoneManager.getRingtone(app, u)?.play()
        }
    }
}

// ---------------- пункты настроек 45.0 ----------------

/** «Пароль программы» (группа «Система»): выключен, отпечаток или код телефона; плюс «спрашивать снова». */
@Composable
fun AppLockSetting() {
    val ctx = LocalContext.current
    val act = ctx.lockActivity()
    AppLock.lctx = ctx
    HintTitle(stringResource(R.string.x45_set_lock), stringResource(R.string.x45_set_lock_hint))
    EqChoices(listOf(
        EqChoice(stringResource(R.string.x45_lock_off), AppLock.mode == AppLock.OFF) { if (act != null) AppLock.choose(act, AppLock.OFF) },
        EqChoice(stringResource(R.string.x45_lock_bio), AppLock.mode == AppLock.BIO) { if (act != null) AppLock.choose(act, AppLock.BIO) },
        EqChoice(stringResource(R.string.x45_lock_code), AppLock.mode == AppLock.CODE) { if (act != null) AppLock.choose(act, AppLock.CODE) },
    ), perRow = 2)
    if (AppLock.mode != AppLock.OFF) {
        if (!AppLock.secure(ctx)) androidx.compose.material3.Text(stringResource(R.string.x45_lock_warn), fontSize = 12.sp(), color = androidx.compose.material3.MaterialTheme.colorScheme.error)
        androidx.compose.material3.Text(stringResource(R.string.x45_lock_again), fontSize = 13.sp())
        EqChoices(listOf(
            EqChoice(stringResource(R.string.x45_lock_d0), AppLock.delayIdx == 0) { AppLock.setDelay(ctx, 0) },
            EqChoice(stringResource(R.string.x45_lock_d1), AppLock.delayIdx == 1) { AppLock.setDelay(ctx, 1) },
            EqChoice(stringResource(R.string.x45_lock_d2), AppLock.delayIdx == 2) { AppLock.setDelay(ctx, 2) },
            EqChoice(stringResource(R.string.x45_lock_d3), AppLock.delayIdx == 3) { AppLock.setDelay(ctx, 3) },
        ), perRow = 2)
    }
}

private fun Int.sp() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp)

@Composable
fun OpDoneSetting() {
    val ctx = LocalContext.current; X45.ensure(ctx)
    HintTitle(stringResource(R.string.x45_set_done), stringResource(R.string.x45_set_done_hint))
    EqChoices(listOf(
        EqChoice(stringResource(R.string.x45_done_off), X45.opDone == 0) { X45.setOpDone(ctx, 0) },
        EqChoice(stringResource(R.string.x45_done_vib), X45.opDone == 1) { X45.setOpDone(ctx, 1); X45.fireDone(ctx) },
        EqChoice(stringResource(R.string.x45_done_snd), X45.opDone == 2) { X45.setOpDone(ctx, 2); X45.fireDone(ctx) },
        EqChoice(stringResource(R.string.x45_done_both), X45.opDone == 3) { X45.setOpDone(ctx, 3); X45.fireDone(ctx) },
    ), perRow = 2)
}

@Composable
fun MediaInfoSetting() {
    val ctx = LocalContext.current; X45.ensure(ctx)
    SettingSwitch(X45.mediaInfo, { X45.setMediaInfo(ctx, it); runCatching { FmRootCfg.refreshAll(ctx) } }, stringResource(R.string.x45_set_media), stringResource(R.string.x45_set_media_hint))
}

@Composable
fun RowBtnSetting() {
    val ctx = LocalContext.current; X45.ensure(ctx)
    SettingSwitch(X45.rowBtn, { X45.setRowBtn(ctx, it) }, stringResource(R.string.x45_set_rowbtn), stringResource(R.string.x45_set_rowbtn_hint))
}

@Composable
fun GridModeSetting() {
    val ctx = LocalContext.current; X45.ensure(ctx)
    HintTitle(stringResource(R.string.x45_set_grid), stringResource(R.string.x45_set_grid_hint))
    EqChoices(listOf(
        EqChoice(stringResource(R.string.x45_grid_off), X45.gridMode == 0) { X45.setGrid(ctx, 0) },
        EqChoice(stringResource(R.string.x45_grid_media), X45.gridMode == 1) { X45.setGrid(ctx, 1) },
        EqChoice(stringResource(R.string.x45_grid_all), X45.gridMode == 2) { X45.setGrid(ctx, 2) },
    ), perRow = 2)
}

@Composable
fun PanesLayoutSetting() {
    val ctx = LocalContext.current; X45.ensure(ctx)
    HintTitle(stringResource(R.string.x45_set_layout), stringResource(R.string.x45_set_layout_hint))
    androidx.compose.material3.Text(stringResource(R.string.x45_lay_p), fontSize = 13.sp())
    EqChoices(listOf(
        EqChoice(stringResource(R.string.x45_lay_auto), X45.layoutP == 0) { X45.setLayoutP(ctx, 0) },
        EqChoice(stringResource(R.string.x45_lay_one), X45.layoutP == 1) { X45.setLayoutP(ctx, 1) },
        EqChoice(stringResource(R.string.x45_lay_two), X45.layoutP == 2) { X45.setLayoutP(ctx, 2) },
    ), perRow = 3)
    androidx.compose.material3.Text(stringResource(R.string.x45_lay_l), fontSize = 13.sp())
    EqChoices(listOf(
        EqChoice(stringResource(R.string.x45_lay_auto), X45.layoutL == 0) { X45.setLayoutL(ctx, 0) },
        EqChoice(stringResource(R.string.x45_lay_one), X45.layoutL == 1) { X45.setLayoutL(ctx, 1) },
        EqChoice(stringResource(R.string.x45_lay_two), X45.layoutL == 2) { X45.setLayoutL(ctx, 2) },
    ), perRow = 3)
}

@Composable
fun RootModeSetting() {
    val ctx = LocalContext.current; X45.ensure(ctx)
    HintTitle(stringResource(R.string.x45_set_root), stringResource(R.string.x45_set_root_hint))
    EqChoices(listOf(
        EqChoice(stringResource(R.string.x45_root_rw), !X45.rootRo) { X45.setRootRo(ctx, false) },
        EqChoice(stringResource(R.string.x45_root_ro), X45.rootRo) { X45.setRootRo(ctx, true) },
    ), perRow = 2)
}
