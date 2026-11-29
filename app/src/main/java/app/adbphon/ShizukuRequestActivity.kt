package app.adbphon

import android.content.pm.ApplicationInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import app.adbphon.FloorText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants.REQUEST_PERMISSION_REPLY_ALLOWED
import rikka.shizuku.ShizukuApiConstants.REQUEST_PERMISSION_REPLY_IS_ONETIME
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Окно «Приложение просит права shell»: сервер Shizuku запускает его по действию app.adbphon.intent.action.REQUEST_PERMISSION. */
class ShizukuRequestActivity : ComponentActivity() {

    private fun reply(uid: Int, pid: Int, code: Int, allowed: Boolean, onetime: Boolean) {
        val data = Bundle().apply { putBoolean(REQUEST_PERMISSION_REPLY_ALLOWED, allowed); putBoolean(REQUEST_PERMISSION_REPLY_IS_ONETIME, onetime) }
        runCatching { Shizuku.dispatchPermissionConfirmationResult(uid, pid, code, data) }.onFailure { AppLog.e("ADBphon", "shizuku result", it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ShizukuHost.init()
        val uid = intent.getIntExtra("uid", -1)
        val pid = intent.getIntExtra("pid", -1)
        val code = intent.getIntExtra("requestCode", -1)
        @Suppress("DEPRECATION") val ai = intent.getParcelableExtra<ApplicationInfo>("applicationInfo")
        if (uid == -1 || pid == -1 || ai == null) { finish(); return }
        // binder сервера мог ещё не дойти до нашего процесса
        if (!Shizuku.pingBinder()) {
            val latch = CountDownLatch(1)
            val l = Shizuku.OnBinderReceivedListener { latch.countDown() }
            Shizuku.addBinderReceivedListenerSticky(l)
            latch.await(5, TimeUnit.SECONDS)
            Shizuku.removeBinderReceivedListener(l)
        }
        val label = runCatching { ai.loadLabel(packageManager).toString() }.getOrDefault(ai.packageName)
        val icon: ImageBitmap? = runCatching { ai.loadIcon(packageManager).toBitmap(144, 144).asImageBitmap() }.getOrNull()
        AppColors.load(applicationContext)
        val prefs = applicationContext.getSharedPreferences("adbphon", MODE_PRIVATE)
        val lang = prefs.getString("lang", "auto") ?: "auto"
        val theme = prefs.getString("theme", "auto") ?: "auto"
        // «Назад» окно не закрывает: программе нужен явный ответ (как и в прежнем окне)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() {} })
        setFinishOnTouchOutside(false)
        fun answer(allowed: Boolean, onetime: Boolean) { reply(uid, pid, code, allowed, onetime); finish() }
        setContent {
            val dark = when (theme) { "dark" -> true; "light" -> false; else -> androidx.compose.foundation.isSystemInDarkTheme() }
            val ui = remember(lang) { Lang.wrap(this@ShizukuRequestActivity, lang) }
            CompositionLocalProvider(LocalContext provides ui, LocalLangCode provides lang) {
                MaterialTheme(colorScheme = AppColors.scheme(dark, this@ShizukuRequestActivity)) {
                    TvFontScope(true) { RequestCard(label, ai.packageName, icon, ::answer) }
                }
            }
        }
    }
}

@Composable
private fun RequestCard(label: String, pkg: String, icon: ImageBitmap?, answer: (allowed: Boolean, onetime: Boolean) -> Unit) {
    val first = remember { FocusRequester() }
    // пульт: начальная подсветка на «Только сейчас», чтобы случайное «ОК» не выдало права навсегда
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f)).padding(16.dp), contentAlignment = Alignment.Center) {
        Surface(Modifier.widthIn(max = 440.dp).fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 6.dp) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (icon != null) Image(icon, null, Modifier.size(56.dp))
                Text(label, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(pkg, fontSize = 12.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f))
                Text(stringResource(R.string.shz_req_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.shz_req_text, label), fontSize = 14.sp, textAlign = TextAlign.Center)
                Choice(stringResource(R.string.shz_req_allow), filled = true, Modifier) { answer(true, false) }
                Choice(stringResource(R.string.shz_req_once), filled = false, Modifier.focusRequester(first)) { answer(true, true) }
                Choice(stringResource(R.string.shz_req_deny), filled = false, Modifier) { answer(false, true) }
            }
        }
    }
}

/** Кнопка во всю ширину с заметной рамкой, когда на ней курсор пульта. */
@Composable
private fun Choice(title: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val ring = if (focused) MaterialTheme.colorScheme.onSurface else Color.Transparent
    val box = Modifier.fillMaxWidth().border(2.5.dp, ring, AppUi.BTN_SHAPE).padding(3.dp)
    Box(box) {
        val m = modifier.fillMaxWidth().heightIn(min = 46.dp).onFocusChanged { focused = it.isFocused }
        if (filled) Button(onClick, m) { Text(title, fontSize = 15.sp) }
        else OutlinedButton(onClick, m, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) { Text(title, fontSize = 15.sp) }
    }
}
