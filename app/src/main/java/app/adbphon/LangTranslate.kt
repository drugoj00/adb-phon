package app.adbphon

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 30.0: автоперевод строк программы по сети для «Своего языка». Работает в своём потоке (закрытие окна не мешает), после каждой пачки
 * сохраняет результат на диск: остановка, лимит сервиса или обрыв связи ничего не теряют, при следующем запуске переводятся только недостающие.
 * Ключи сервисов вводит сам пользователь, хранятся в настройках приложения и никуда, кроме выбранного сервиса, не уходят.
 */
object LangTranslate {
    const val MYMEMORY = "mymemory"
    const val LIBRE = "libre"
    const val DEEPL = "deepl"
    const val GOOGLE = "google"

    var running by mutableStateOf(false); private set
    var done by mutableStateOf(0); private set
    var total by mutableStateOf(0); private set
    /** Итог последнего запуска: "" пока идёт, "ok", "limit", "err:текст". */
    var result by mutableStateOf(""); private set
    @Volatile private var cancel = false

    fun stop() { cancel = true }

    private class LimitReached : Exception()

    /** Токены вместо подстановок (%s, %1$d): сервис их не трогает и не переставляет. */
    private fun protect(s: String): Pair<String, List<String>> {
        val keep = ArrayList<String>()
        val out = Regex("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?[a-zA-Z]").replace(s) { m -> keep.add(m.value); "{" + keep.size + "}" }
        return out to keep
    }

    private fun restore(s: String, keep: List<String>): String? {
        var r = s
        for ((i, k) in keep.withIndex()) {
            val tok = "{" + (i + 1) + "}"
            if (!r.contains(tok)) return null
            r = r.replace(tok, k)
        }
        return r
    }

    fun start(c: Context, code: String, name: String, engine: String) {
        if (running) return
        val app = c.applicationContext
        running = true; cancel = false; done = 0; total = 0; result = ""
        Thread {
            val have = HashMap<String, String>()
            try {
                val en = LangPack.english(app)
                have.putAll(LangPack.saved(app))
                val todo = en.keys.filter { !have.containsKey(it) && en[it]!!.any { ch -> ch.isLetter() } }
                total = todo.size
                val key = LangPack.pref(app, "key_$engine")
                val url = LangPack.pref(app, "url_$engine")
                val batch = if (engine == MYMEMORY) 1 else 30
                var i = 0
                var lastSave = System.currentTimeMillis()
                while (i < todo.size && !cancel) {
                    val part = todo.subList(i, minOf(i + batch, todo.size))
                    val prot = part.map { protect(en[it]!!) }
                    val outs = translate(engine, code, prot.map { it.first }, key, url)
                    for ((j, k) in part.withIndex()) {
                        val t = outs.getOrNull(j) ?: continue
                        val back = restore(t, prot[j].second) ?: continue
                        if (back.isNotBlank()) have[k] = back
                    }
                    i += part.size
                    done = i
                    if (System.currentTimeMillis() - lastSave > 4000) { LangPack.save(app, code, name, have); lastSave = System.currentTimeMillis() }
                }
                LangPack.save(app, code, name, have)
                result = "ok"
            } catch (e: LimitReached) {
                runCatching { LangPack.save(app, code, name, have) }
                result = "limit"
            } catch (e: Exception) {
                runCatching { LangPack.save(app, code, name, have) }
                result = "err:" + (e.message ?: e.javaClass.simpleName)
            } finally {
                running = false
            }
        }.also { it.isDaemon = true }.start()
    }

    // ------------------------------------------------------------------ движки

    private fun translate(engine: String, to: String, texts: List<String>, key: String, url: String): List<String?> = when (engine) {
        MYMEMORY -> listOf(myMemory(to, texts[0]))
        LIBRE -> libre(to, texts, key, url)
        DEEPL -> deepl(to, texts, key)
        GOOGLE -> google(to, texts, key)
        else -> throw IllegalArgumentException("engine")
    }

    private fun http(method: String, u: String, body: ByteArray? = null, ctype: String? = null, auth: String? = null): String {
        val cn = URL(u).openConnection() as HttpURLConnection
        try {
            cn.requestMethod = method
            cn.connectTimeout = 15000; cn.readTimeout = 40000
            cn.setRequestProperty("User-Agent", "ADB-phon")
            if (auth != null) cn.setRequestProperty("Authorization", auth)
            if (body != null) { cn.doOutput = true; if (ctype != null) cn.setRequestProperty("Content-Type", ctype); cn.outputStream.use { it.write(body) } }
            val code = cn.responseCode
            if (code == 429 || code == 456) throw LimitReached()
            val stream = if (code in 200..299) cn.inputStream else cn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                if (code == 403 && text.contains("quota", true)) throw LimitReached()
                throw RuntimeException("HTTP $code")
            }
            return text
        } finally { cn.disconnect() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun myMemory(to: String, text: String): String? {
        if (text.toByteArray(Charsets.UTF_8).size > 480) return null
        val r = JSONObject(http("GET", "https://api.mymemory.translated.net/get?q=${enc(text)}&langpair=en|${enc(to)}"))
        val st = r.opt("responseStatus")?.toString()?.toIntOrNull() ?: 200
        val out = r.optJSONObject("responseData")?.optString("translatedText").orEmpty()
        if (st == 429 || out.contains("MYMEMORY WARNING", true) || out.contains("QUERY LENGTH LIMIT", true)) throw LimitReached()
        if (st != 200) throw RuntimeException("MyMemory $st")
        return out.ifBlank { null }
    }

    private fun libre(to: String, texts: List<String>, key: String, base: String): List<String?> {
        val j = JSONObject().put("q", JSONArray(texts)).put("source", "en").put("target", to).put("format", "text")
        if (key.isNotBlank()) j.put("api_key", key)
        val r = JSONObject(http("POST", base.trimEnd('/') + "/translate", j.toString().toByteArray(Charsets.UTF_8), "application/json"))
        val a = r.optJSONArray("translatedText") ?: return listOf(r.optString("translatedText").ifBlank { null })
        return List(a.length()) { a.optString(it).ifBlank { null } }
    }

    private fun deepl(to: String, texts: List<String>, key: String): List<String?> {
        val host = if (key.endsWith(":fx")) "api-free.deepl.com" else "api.deepl.com"
        val j = JSONObject().put("text", JSONArray(texts)).put("source_lang", "EN").put("target_lang", to.uppercase())
        val r = JSONObject(http("POST", "https://$host/v2/translate", j.toString().toByteArray(Charsets.UTF_8), "application/json", "DeepL-Auth-Key $key"))
        val a = r.getJSONArray("translations")
        return List(a.length()) { a.getJSONObject(it).optString("text").ifBlank { null } }
    }

    private fun google(to: String, texts: List<String>, key: String): List<String?> {
        val j = JSONObject().put("q", JSONArray(texts)).put("source", "en").put("target", to).put("format", "text")
        val r = JSONObject(http("POST", "https://translation.googleapis.com/language/translate/v2?key=${enc(key)}", j.toString().toByteArray(Charsets.UTF_8), "application/json"))
        val a = r.getJSONObject("data").getJSONArray("translations")
        return List(a.length()) { a.getJSONObject(it).optString("translatedText").ifBlank { null } }
    }
}
