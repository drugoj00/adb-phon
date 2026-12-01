package app.adbphon

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.provider.Settings
import android.view.OrientationEventListener
import android.view.Surface
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 26.11.2026 (4PDA wad72, пост 146220268): в режиме «Во весь экран» при выключенном автоповороте система не показывает свою кнопку поворота
 * (кнопки навигации спрятаны). Программа показывает свою: телефон повернули, в углу появляется кнопка; нажатие поворачивает экран.
 * Режим выключен или автоповорот включён: поворот снова как в системе.
 */
@Composable
fun FullRotateButton(full: Boolean) {
    val ctx = LocalContext.current
    val act = remember(ctx) { generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull() } ?: return
    var offer by remember { mutableStateOf<Int?>(null) }   // предлагаемый поворот (Surface.ROTATION_*)
    DisposableEffect(full) {
        if (!full) {
            release(act)
            offer = null
            onDispose { }
        } else {
            var candidate = -1
            var since = 0L
            val listener = object : OrientationEventListener(act) {
                override fun onOrientationChanged(angle: Int) {
                    if (angle == ORIENTATION_UNKNOWN) return
                    // 0: естественное положение; датчик считает по часовой стрелке, а поворот экрана против
                    val rot = when (angle) { in 335..359, in 0..25 -> Surface.ROTATION_0; in 65..115 -> Surface.ROTATION_270; in 245..295 -> Surface.ROTATION_90; else -> -1 }
                    if (rot < 0) return
                    val now = android.os.SystemClock.uptimeMillis()
                    if (rot != candidate) { candidate = rot; since = now; return }
                    if (now - since < 400) return
                    if (autoRotate(act)) { release(act); offer = null; return }
                    @Suppress("DEPRECATION")
                    val shown = act.windowManager.defaultDisplay.rotation
                    offer = if (rot != shown) rot else null
                }
            }
            if (listener.canDetectOrientation()) listener.enable()
            onDispose { listener.disable() }
        }
    }
    val rot = offer ?: return
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    // пока кнопка выбрана пультом или клавиатурой, она не исчезает; фокус ушёл: отсчёт 7 секунд заново
    LaunchedEffect(rot, focused) { if (!focused) { delay(7000); offer = null } }
    // 27.11.2026 (4PDA wad72, пост 146236023): значок цвета стрелки кнопки смены панелей.
    // 01.12.2026 (пользователь: «а нельзя сделать эту кнопку с прозрачным фоном?», затем «кнопку без рамки сделай»):
    // ни заливки, ни окантовки, остаётся один значок; список под кнопкой виден. Чтобы значок читался поверх текста,
    // под ним лежит узкая обводка цвета фона. Толстая рамка появляется только при фокусе пультом или клавиатурой.
    val cs = MaterialTheme.colorScheme
    val bg = cs.background
    val dark = (0.2126f * bg.red + 0.7152f * bg.green + 0.0722f * bg.blue) < 0.5f
    val purple = if (dark) Color(0xFFC4B5FD) else Color(0xFF6D28D9)
    val shape = RoundedCornerShape(12.dp)
    val desc = stringResource(R.string.fs_rotate)
    // 01.12.2026: «ОК» пульта и Enter не нажимали кнопку. Она была во всплывающем окне (Popup без фокуса ввода): клавиши шли в окно программы,
    // а рамка фокуса на кнопке была ложной (такое окно само выделяет свой единственный элемент при первом нажатии клавиши).
    // Теперь кнопка в окне программы: фокус один и настоящий. Пустая площадь Box касания не забирает.
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
        val halo = bg.copy(alpha = .85f)
        Box(
            // ни фона, ни рамки, но нажимается вся площадь 56 dp
            Modifier.padding(start = 16.dp, bottom = 80.dp).size(56.dp).clip(shape)
                // только при фокусе пультом или клавиатурой; первая рамка рисуется поверх обводки цвета фона
                .then(if (focused) Modifier.border(3.dp, purple, shape).border(5.dp, halo, shape) else Modifier)
                // indication = null: ни при касании, ни в покое квадрат кнопки не подсвечивается
                .clickable(interactionSource = src, indication = null, onClickLabel = desc) {
                    act.requestedOrientation = orientationFor(act, rot); offer = null
                }
                .semantics { contentDescription = desc },
            contentAlignment = Alignment.Center,
        ) {
            // обводка значка: тот же значок цвета фона, сдвинутый на 1,5 dp в восемь сторон
            for ((dx, dy) in listOf(-1 to -1, 0 to -1, 1 to -1, -1 to 0, 1 to 0, -1 to 1, 0 to 1, 1 to 1)) {
                Icon(Icons.Filled.ScreenRotation, null, Modifier.offset((dx * 1.5f).dp, (dy * 1.5f).dp).size(30.dp), tint = halo)
            }
            Icon(Icons.Filled.ScreenRotation, null, Modifier.size(30.dp), tint = purple)
        }
    }
}

private fun autoRotate(ctx: Context) = Settings.System.getInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 1

/** Вернуть поворот системе (как объявлено у окна: fullUser). */
private fun release(act: Activity) {
    if (act.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_FULL_USER && act.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
        act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    }
}

private fun orientationFor(act: Activity, rot: Int): Int {
    @Suppress("DEPRECATION")
    val shown = act.windowManager.defaultDisplay.rotation
    val land = act.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val flat = shown == Surface.ROTATION_0 || shown == Surface.ROTATION_180
    val naturalLandscape = flat == land   // у части планшетов естественное положение альбомное
    return if (!naturalLandscape) when (rot) {
        Surface.ROTATION_90 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        Surface.ROTATION_270 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    } else when (rot) {
        Surface.ROTATION_90 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
        Surface.ROTATION_270 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        else -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    }
}
