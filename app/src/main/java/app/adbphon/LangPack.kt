package app.adbphon

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 30.0: «Свой язык». Пользователь делает язык сам: переводит файл со строками программы (экспорт и импорт) или запускает автоперевод по сети.
 * Готовый перевод лежит в filesDir/lang_custom.json: {"code":"de","name":"Deutsch","strings":{"имя_строки":"текст", ...}}.
 * Строки без перевода остаются английскими. Подмена идёт на уровне Resources окна (getText), поэтому работает во всех экранах без правки каждой строки.
 */
object LangPack {
    /** Значение настройки языка, когда выбран свой язык. */
    const val CUSTOM = "custom"
    private const val PREFS = "adbphon_lang"

    /** Растёт при каждой смене перевода: окна по нему пересобирают контекст со строками. */
    var rev by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    @Volatile private var strings: Map<String, String> = emptyMap()
    @Volatile var code: String = ""
        private set
    @Volatile var name: String = ""
        private set

    fun count(): Int = strings.size

    private fun file(c: Context) = File(c.applicationContext.filesDir, "lang_custom.json")

    fun has(c: Context): Boolean = file(c).isFile

    /** Язык для дат, дней недели и погоды при выбранном своём языке. */
    fun locale(): Locale = Locale.forLanguageTag(code.ifBlank { "en" }.replace('_', '-'))

    /** Читает готовый перевод с диска (быстро, вызывать при создании окна). */
    fun load(c: Context) {
        val f = file(c)
        if (!f.isFile) { strings = emptyMap(); code = ""; name = ""; return }
        runCatching {
            val j = JSONObject(f.readText(Charsets.UTF_8))
            val s = j.getJSONObject("strings")
            val m = HashMap<String, String>(s.length() * 2)
            for (k in s.keys()) m[k] = s.getString(k)
            strings = m; code = j.optString("code"); name = j.optString("name")
        }.onFailure { strings = emptyMap(); code = ""; name = "" }
    }

    /** Название языка для списка выбора («Свой язык», если перевода ещё нет). */
    fun title(c: Context): String = if (has(c) && name.isNotBlank()) name else if (has(c) && code.isNotBlank()) code else c.getString(R.string.lang_custom)

    fun save(c: Context, code: String, name: String, map: Map<String, String>) {
        val j = JSONObject()
        j.put("code", code); j.put("name", name)
        val s = JSONObject()
        for ((k, v) in map.toSortedMap()) s.put(k, v)
        j.put("strings", s)
        val f = file(c)
        val tmp = File(f.parentFile, "lang_custom.tmp")
        tmp.writeText(j.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        load(c); rev++
    }

    fun clear(c: Context) { file(c).delete(); strings = emptyMap(); code = ""; name = ""; rev++ }

    fun saved(c: Context): Map<String, String> { load(c); return strings }

    // ------------------------------------------------------------------ строки программы

    // имена строк самой программы: без строк библиотек (меню, диалоги, Material), их переводит система
    private val libPrefix = Regex("^(abc_|m3c_|mtrl_|material_|common_google|common_open|common_signin|status_bar_notification|call_notification|fallback_menu|search_menu|searchview|androidx_|exo_|copy_toast|summary_collapsed|v7_|expand_button|character_counter|clear_text|error_icon|icon_content|item_view_role|password_toggle|path_password|dropdown_menu|tooltip_|range_slider|default_popup|state_|template_percent|close_drawer|close_sheet|bottomsheet|side_sheet|default_error|navigation_menu|not_set\$|app_name\$)")

    private val ids: Map<String, Int> by lazy {
        val m = LinkedHashMap<String, Int>()
        for (f in R.string::class.java.fields) {
            if (f.type != Int::class.javaPrimitiveType || libPrefix.containsMatchIn(f.name)) continue
            m[f.name] = runCatching { f.getInt(null) }.getOrDefault(0)
        }
        m
    }

    /** Все строки программы по-английски (основа для перевода): имя -> текст. */
    fun english(c: Context): Map<String, String> {
        val conf = Configuration(c.applicationContext.resources.configuration)
        conf.setLocale(Locale.ENGLISH)
        val res = c.applicationContext.createConfigurationContext(conf).resources
        val out = LinkedHashMap<String, String>()
        for ((k, id) in ids) { if (id != 0) runCatching { out[k] = res.getString(id) }.onSuccess { } }
        return out.toSortedMap()
    }

    /** Файл для переводчика: код языка, название и английские строки. */
    fun exportJson(c: Context, useCode: String = "", useName: String = ""): String {
        val j = JSONObject()
        j.put("code", useCode.ifBlank { code.ifBlank { "xx" } }); j.put("name", useName.ifBlank { name.ifBlank { "My language" } })
        j.put("note", "Translate the values in \"strings\" and import the file back. Keep %s, %d, %1\$s and \\n unchanged. Lines left in English stay in English.")
        val s = JSONObject()
        val have = strings
        for ((k, v) in english(c)) s.put(k, have[k] ?: v)
        j.put("strings", s)
        return j.toString(2)
    }

    /** Спецификаторы формата (%s, %1$d и т.п.) строки: по ним проверяем, что перевод не сломал подстановку. */
    private val fmt = Regex("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?[a-zA-Z]")
    fun specs(s: String): List<String> = fmt.findAll(s).map { it.value }.sorted().toList()

    class Imported(val code: String, val name: String, val strings: Map<String, String>, val skipped: Int)

    /** Разбор файла перевода. Годятся обёртка {"code","name","strings"} и простой объект имя -> текст. Строки со сломанными подстановками пропускаются. */
    fun parse(c: Context, text: String): Imported {
        val root = JSONObject(text.trim().removePrefix("\uFEFF"))
        val src = if (root.has("strings") && root.optJSONObject("strings") != null) root.getJSONObject("strings") else root
        val en = english(c)
        val out = HashMap<String, String>()
        var skipped = 0
        for (k in src.keys()) {
            val orig = en[k] ?: continue
            val v = src.optString(k, "")
            if (v.isBlank() || v == orig) continue
            if (specs(v) != specs(orig)) { skipped++; continue }
            out[k] = v
        }
        return Imported(root.optString("code").ifBlank { "xx" }, root.optString("name"), out, skipped)
    }

    // ------------------------------------------------------------------ подмена строк в окне

    private val names = ConcurrentHashMap<Int, String>()
    private const val NONE = "\u0000"

    private fun keyOf(r: Resources, id: Int): String? {
        val k = names.getOrPut(id) {
            runCatching { if (r.getResourceTypeName(id) == "string") r.getResourceEntryName(id) else NONE }.getOrDefault(NONE)
        }
        return if (k === NONE || k == NONE) null else k
    }

    private class PackResources(private val b: Resources) : Resources(b.assets, b.displayMetrics, b.configuration) {
        override fun getText(id: Int): CharSequence {
            val m = strings
            if (m.isNotEmpty()) { val k = keyOf(b, id); if (k != null) m[k]?.let { return it } }
            return super.getText(id)
        }
        override fun getText(id: Int, def: CharSequence?): CharSequence? {
            val m = strings
            if (m.isNotEmpty()) { val k = keyOf(b, id); if (k != null) m[k]?.let { return it } }
            return super.getText(id, def)
        }
        override fun getString(id: Int, vararg formatArgs: Any?): String =
            try { super.getString(id, *formatArgs) } catch (e: java.util.IllegalFormatException) { b.getString(id, *formatArgs) }
    }

    /** Окно со своим языком: ресурсы английские, нужные строки подменяются переводом. */
    fun wrap(base: Context): Context {
        if (strings.isEmpty()) load(base)
        val conf = Configuration(base.resources.configuration)
        conf.setLocale(Locale.ENGLISH)
        val inner = base.createConfigurationContext(conf)
        val res = PackResources(inner.resources)
        // 44.0: оборачиваем исходный контекст (Activity остаётся в цепочке: иначе Compose не находит ActivityResultRegistryOwner и приложение падает при старте)
        return object : ContextWrapper(base) { override fun getResources(): Resources = res }
    }

    // ------------------------------------------------------------------ настройки автоперевода

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun pref(c: Context, k: String, d: String = ""): String = sp(c).getString(k, d) ?: d
    fun setPref(c: Context, k: String, v: String) { sp(c).edit().putString(k, v).apply() }
}
