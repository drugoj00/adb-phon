package app.adbphon

import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * 31.0 (4PDA, пост 146362139; слово владелицы «делай»): цвет акцента системы (цвет из обоев телефона, Android 12 и новее) как ещё один
 * вариант везде, где выбирается свой цвет. Берётся системный цвет system_accent1; на Android 11 и старше такого цвета нет и пункт не показывается.
 * Выбранный «цвет системы» запоминается пометкой и при каждом запуске берётся заново, поэтому следует за сменой обоев.
 */
object SystemAccent {
    val available: Boolean get() = Build.VERSION.SDK_INT >= 31
    // 31.0 (исправление, 4PDA wad72, личное сообщение 05.12.2026): значения хранятся как состояние Compose и перечитываются при возврате в программу
    // и при смене настроек системы: раньше они читались один раз при запуске, и после смены палитры Android или обоев фон выделения,
    // стрелки и отметки оставались старыми, пока процесс не убит (а кнопки меняли цвет сразу)
    private var c200 by mutableIntStateOf(0xFFB9C3FF.toInt())
    private var c300 by mutableIntStateOf(0xFF5C8DF0.toInt())
    private var c500 by mutableIntStateOf(0xFF1E4FC2.toInt())
    private var c600 by mutableIntStateOf(0xFF1E4FC2.toInt())

    /** Перечитывает системные цвета; true, если они изменились. Цвета берутся из переданного контекста (у окна он видит актуальную палитру). */
    fun init(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return false
        var changed = false
        runCatching {
            val n200 = ctx.getColor(android.R.color.system_accent1_200)
            val n300 = ctx.getColor(android.R.color.system_accent1_300)
            val n500 = ctx.getColor(android.R.color.system_accent1_500)
            val n600 = ctx.getColor(android.R.color.system_accent1_600)
            changed = n200 != c200 || n300 != c300 || n500 != c500 || n600 != c600
            c200 = n200; c300 = n300; c500 = n500; c600 = n600
        }
        return changed
    }

    /** Основной цвет акцента (ARGB). */
    fun argb(ctx: Context): Int { init(ctx); return c500 }
    val main: Color get() = Color(c500)
    /**
     * 31.0 (перевыпуск 2, 4PDA wad72): цвет фона выделения строки при «Цвет системы». Тот же тон, что у кнопок программы в динамической схеме
     * (светлый 200 в тёмной теме, тёмный 600 в светлой), а не средний 500: средний под полупрозрачной заливкой темнел и выглядел чужим синим.
     */
    fun selection(darkTheme: Boolean): Int = if (darkTheme) c200 else c600
    /** Верх и низ градиента значка папки. */
    val folder: Pair<Color, Color> get() = Color(c300) to Color(c600)
}
