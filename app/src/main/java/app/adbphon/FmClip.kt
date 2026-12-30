package app.adbphon

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 45.0: общий буфер обмена файлов («Копировать в буфер» / «Вырезать в буфер» / «Вставить из буфера»).
 * В отличие от кнопок «Копия» и «Перенос» (они работают между двумя панелями), буфер помнит выбранное и позволяет вставить в любую папку любой панели,
 * в том числе после перехода в другие папки. Сами файлы в буфер не копируются: запоминаются источник, папка и имена; вставка идёт обычным заданием
 * (с окном подтверждения, заменами и полоской хода). После вставки с вырезанием буфер очищается.
 */
object FmClip {
    private var pane: FmPane? = null
    var names by mutableStateOf<List<String>>(emptyList()); private set
    var cut by mutableStateOf(false); private set
    val has: Boolean get() = names.isNotEmpty()

    fun put(p: FmPane, list: List<String>, cutIt: Boolean) {
        if (list.isEmpty()) return
        pane = FmPane(9, p.path).also { it.src = p.src; it.smb = p.smb; it.net = p.net; it.auto = p.auto; it.items = p.items }
        names = list; cut = cutIt
        Fm.say(Fm.str(R.string.x45_clip_taken, list.size))
        Fm.unmark(p, list)
    }

    fun clear() { pane = null; names = emptyList(); cut = false }

    /** Вставка в папку [dir] панели [dst] (по умолчанию её текущая папка). */
    fun paste(dst: FmPane, dir: String = dst.path) {
        val s = pane ?: run { Fm.say(Fm.str(R.string.x45_clip_empty)); return }
        val list = names
        if (list.isEmpty()) { Fm.say(Fm.str(R.string.x45_clip_empty)); return }
        val target = if (dir == dst.path) dst else FmPane(9, dir).also { it.src = dst.src; it.smb = dst.smb; it.net = dst.net; it.auto = dst.auto }
        // вырезать и вставить в ту же папку нечего: файлы и так там
        if (cut && s.src == target.src && s.path.trimEnd('/') == target.path.trimEnd('/')) { Fm.say(Fm.str(R.string.x45_clip_same)); return }
        val bytes = list.sumOf { n -> s.items.firstOrNull { it.name == n }?.takeIf { !it.isDir }?.size ?: 0L }
        val wasCut = cut
        Fm.askTransfer(wasCut, Fm.pathLabel(s, s.src, s.path), Fm.pathLabel(target, target.src, target.path), list, bytes, target, s) { mv, pol ->
            Fm.copyMove(mv, s, target, list, policy = pol)
            if (wasCut) clear()
        }
    }
}
