package app.adbphon

import android.content.Context
import android.os.Build
import androidx.compose.ui.graphics.Color

/**
 * 31.0 (4PDA, пост 146362139; слово владелицы «делай»): цвет акцента системы (цвет из обоев телефона, Android 12 и новее) как ещё один
 * вариант везде, где выбирается свой цвет. Берётся системный цвет system_accent1; на Android 11 и старше такого цвета нет и пункт не показывается.
 * Выбранный «цвет системы» запоминается пометкой и при каждом запуске берётся заново, поэтому следует за сменой обоев.
 */
object SystemAccent {
    val available: Boolean get() = Build.VERSION.SDK_INT >= 31
    private var c300 = 0xFF5C8DF0.toInt()
    private var c500 = 0xFF1E4FC2.toInt()
    private var c600 = 0xFF1E4FC2.toInt()

    fun init(ctx: Context) {
        if (Build.VERSION.SDK_INT < 31) return
        runCatching {
            val c = ctx.applicationContext
            c300 = c.getColor(android.R.color.system_accent1_300)
            c500 = c.getColor(android.R.color.system_accent1_500)
            c600 = c.getColor(android.R.color.system_accent1_600)
        }
    }

    /** Основной цвет акцента (ARGB). */
    fun argb(ctx: Context): Int { init(ctx); return c500 }
    val main: Color get() = Color(c500)
    /** Верх и низ градиента значка папки. */
    val folder: Pair<Color, Color> get() = Color(c300) to Color(c600)
}
