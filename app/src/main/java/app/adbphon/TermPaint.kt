package app.adbphon

/**
 * 42.0: что подсвечивать в окне «Консоль». Чистая логика без Android, проверяется тестом TermPaintTest.
 * Приглашение оболочки приглушается, введённая команда выделяется, в выводе отмечаются числа, «null», строки об ошибках
 * и служебные строки в квадратных скобках.
 */
object TermPaint {
    enum class Kind { PROMPT, CMD, NUMBER, NULL, ERROR, NOTE }

    data class Span(val start: Int, val end: Int, val kind: Kind)

    /** «RE6079L1:/sdcard $ », с кодом возврата «255|…» и с «#» у root. Группа 1: приглашение, группа 2: команда. */
    private val prompt = Regex("^((?:\\d+\\|)?[A-Za-z0-9_.@-]+:/[^\\n]*? [$#] )(.*)$")
    /** Отдельные числа (и версии вида 1.7.1, проценты), но не цифры внутри имён: x86, mp4, com.app2. */
    private val number = Regex("(?<![A-Za-z0-9_.])\\d+(?:[.,:]\\d+)*%?(?![A-Za-z0-9_])")
    private val nul = Regex("(?<![A-Za-z0-9_.])null(?![A-Za-z0-9_.])")
    private val error = Regex("(?i)(: not found|inaccessible or not found|permission denied|no such file or directory|^error\\b|^Error:|\\bException\\b|^Failure\\b|operation not permitted|^Killed\\b|read-only file system)")

    fun spans(text: String): List<Span> {
        val out = ArrayList<Span>()
        var from = 0
        while (from <= text.length) {
            var to = text.indexOf('\n', from)
            if (to < 0) to = text.length
            if (to > from) line(text.substring(from, to), from, out)
            from = to + 1
        }
        return out
    }

    private fun line(s: String, at: Int, out: MutableList<Span>) {
        val p = prompt.find(s)
        if (p != null) {
            val head = p.groupValues[1].length
            out.add(Span(at, at + head, Kind.PROMPT))
            if (head < s.length) out.add(Span(at + head, at + s.length, Kind.CMD))
            return
        }
        if (s.startsWith('[') && s.endsWith(']')) { out.add(Span(at, at + s.length, Kind.NOTE)); return }
        // очень длинные строки (двоичный мусор, минифицированный файл) не разбираются
        if (s.length > 2000) return
        if (error.containsMatchIn(s)) { out.add(Span(at, at + s.length, Kind.ERROR)); return }
        for (m in number.findAll(s)) out.add(Span(at + m.range.first, at + m.range.last + 1, Kind.NUMBER))
        for (m in nul.findAll(s)) out.add(Span(at + m.range.first, at + m.range.last + 1, Kind.NULL))
    }
}
