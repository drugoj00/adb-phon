package app.adbphon

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

/**
 * 45.0 (слово владельца 25.12.2026): «Пароль программы» как у X-plore. Программа открывается по отпечатку (или другому биометрическому способу телефона)
 * либо по коду телефона (PIN, рисунок, пароль) через СИСТЕМНОЕ окно. Своего кода программа не хранит и не сравнивает: ничего секретного в её файлах нет,
 * сбрасывать нечего (снимается блокировка экрана телефона - пункт сам перестаёт запирать, чтобы не оставить без доступа).
 * Закрывает главное окно программы; окна из уведомлений и других программ (например диалог установки) этим пунктом не запираются.
 */
object AppLock {
    const val OFF = 0
    const val BIO = 1
    const val CODE = 2
    const val REQ = 4517
    /** Через сколько после ухода из программы спрашивать снова: сразу, 1, 5, 15 минут. */
    val delays = longArrayOf(0L, 60_000L, 300_000L, 900_000L)

    var mode by mutableIntStateOf(OFF); private set
    var delayIdx by mutableIntStateOf(1); private set
    var locked by mutableStateOf(false)
    var msg by mutableStateOf<String?>(null)
    /** Растёт, когда нужно показать системное окно ещё раз. */
    var askTick by mutableIntStateOf(0)
    /** Системное окно сейчас открыто: уход в него не считается уходом из программы. */
    @Volatile var busy = false
    private var leftAt = 0L
    private var started = false
    private var verifyPrev: Int? = null
    private var cancel: android.os.CancellationSignal? = null
    /** Контекст интерфейса на выбранном в настройках языке (Activity сама язык программы не знает): строки системного окна и подсказок берутся из него. */
    @Volatile var lctx: Context? = null
    private fun str(act: Activity, id: Int): String = (lctx ?: act).getString(id)

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("adbphon", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        mode = sp(ctx).getInt("applock_mode", OFF).coerceIn(0, 2)
        delayIdx = sp(ctx).getInt("applock_delay", 1).coerceIn(0, delays.size - 1)
    }

    fun secure(ctx: Context): Boolean =
        runCatching { (ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure }.getOrDefault(false)

    /** Замок действует: выбран и у телефона есть блокировка экрана. */
    fun active(ctx: Context): Boolean = mode != OFF && secure(ctx)

    /** Первое создание окна после запуска процесса: сразу запираем. Поворот экрана и пересоздание окна замок не закрывают. */
    fun onCreate(ctx: Context) {
        load(ctx)
        if (!started) { started = true; if (active(ctx)) locked = true }
    }

    fun onLeave() { if (!busy && !locked) leftAt = SystemClock.elapsedRealtime() }

    fun onReturn(ctx: Context) {
        if (!active(ctx)) { locked = false; leftAt = 0L; return }
        if (!locked && !busy && leftAt != 0L && SystemClock.elapsedRealtime() - leftAt >= delays[delayIdx]) locked = true
        leftAt = 0L
    }

    private fun saveMode(ctx: Context, m: Int) { mode = m; sp(ctx).edit().putInt("applock_mode", m).apply() }
    fun setDelay(ctx: Context, i: Int) { delayIdx = i.coerceIn(0, delays.size - 1); sp(ctx).edit().putInt("applock_delay", delayIdx).apply() }

    /**
     * Выбор способа в настройках. Включение сначала проверяется живьём (системное окно): не вышло - прежнее значение остаётся,
     * чтобы случайно не запереть программу способом, который у телефона не работает.
     */
    fun choose(act: Activity, m: Int) {
        if (m == OFF) { saveMode(act, OFF); locked = false; cancel?.cancel(); return }
        if (!secure(act)) { Toast.makeText(act, str(act, R.string.x45_lock_nosec), Toast.LENGTH_LONG).show(); return }
        verifyPrev = mode
        saveMode(act, m)
        locked = true
        ask(act)
    }

    private fun done(act: Activity, ok: Boolean, err: String?) {
        busy = false
        if (ok) { locked = false; leftAt = 0L; msg = null; verifyPrev = null; return }
        msg = err ?: str(act, R.string.x45_lock_fail)
        val prev = verifyPrev
        if (prev != null) { verifyPrev = null; saveMode(act, prev); locked = false; Toast.makeText(act, msg, Toast.LENGTH_SHORT).show() }
    }

    fun onResult(act: Activity, ok: Boolean) = done(act, ok, null)

    /** Открывает системное окно подтверждения. */
    @Suppress("DEPRECATION")
    fun ask(act: Activity) {
        if (!locked || busy) return
        if (!secure(act)) { locked = false; return }
        val title = str(act, R.string.x45_lock_title)
        val sub = str(act, R.string.x45_lock_sub)
        busy = true; msg = null
        fun viaCode() {
            val it = runCatching { (act.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).createConfirmDeviceCredentialIntent(title, sub) }.getOrNull()
            if (it == null) { done(act, true, null); return }
            runCatching { act.startActivityForResult(it, REQ) }.onFailure { done(act, false, it.message) }
        }
        val useBio = (mode == BIO && Build.VERSION.SDK_INT >= 28) || (mode == CODE && Build.VERSION.SDK_INT >= 30)
        if (!useBio) { viaCode(); return }
        runCatching {
            val b = android.hardware.biometrics.BiometricPrompt.Builder(act).setTitle(title).setSubtitle(sub)
            val auth = android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
            when {
                Build.VERSION.SDK_INT >= 30 -> b.setAllowedAuthenticators((if (mode == BIO) android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK else 0) or auth)
                Build.VERSION.SDK_INT == 29 -> b.setDeviceCredentialAllowed(true)
                else -> b.setNegativeButton(str(act, R.string.x45_lock_code), act.mainExecutor) { _, _ -> viaCode() }
            }
            val cs = android.os.CancellationSignal(); cancel = cs
            b.build().authenticate(cs, act.mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { done(act, true, null) }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    // нет сканера или отпечатки не добавлены: запасной путь через код телефона
                    if (errorCode == 1 || errorCode == 11 || errorCode == 12) { viaCode(); return }
                    if (errorCode == 10 || errorCode == 5) { done(act, false, null); return }   // отмена пользователем или системой
                    done(act, false, errString?.toString())
                }
            })
        }.onFailure { viaCode() }
    }
}

internal fun Context.lockActivity(): Activity? { var c: Context? = this; while (c is android.content.ContextWrapper) { if (c is Activity) return c; c = c.baseContext }; return null }

/** Окно блокировки: отдельное окно поверх всего (в том числе поверх диалогов), закрыть его назад нельзя. */
@Composable
fun AppLockHost() {
    if (!AppLock.locked) return
    val lc = LocalContext.current
    val act = lc.lockActivity() ?: return
    AppLock.lctx = lc
    LaunchedEffect(AppLock.askTick) { delay(250); AppLock.ask(act) }
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Filled.Lock, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.x45_lock_title), fontSize = 20.sp, textAlign = TextAlign.Center)
                AppLock.msg?.let { Spacer(Modifier.height(8.dp)); Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
                Spacer(Modifier.height(20.dp))
                Button({ AppLock.askTick++ }) { Text(stringResource(R.string.x45_lock_open)) }
                TextButton({ act.finishAffinity() }) { Text(stringResource(R.string.x45_lock_exit)) }
            }
        }
    }
}
