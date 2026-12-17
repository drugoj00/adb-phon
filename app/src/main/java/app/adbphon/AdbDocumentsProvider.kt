package app.adbphon

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException

/**
 * 40.0: ADB-phon как источник файлов для других программ. Он появляется в боковом меню системного окна выбора файла и папки
 * («Открыть», «Получить файл», выбор папки) отдельными разделами: память телефона и карта памяти. В отличие от системного
 * хранилища, здесь можно выбрать папку «Загрузки» целиком и корень памяти. Только чтение; доступ к файлам берётся из
 * «Доступа ко всем файлам», который ADB-phon уже просит для своих «Файлов».
 */
class AdbDocumentsProvider : DocumentsProvider() {
    private val rootCols = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY, Root.COLUMN_FLAGS, Root.COLUMN_ICON)
    private val docCols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS, Document.COLUMN_SIZE)

    override fun onCreate() = true

    /** Корни: память телефона и каждая карта памяти (корень тома берётся из папок программы на этом томе). */
    private fun roots(): List<File> {
        val ctx = context ?: return emptyList()
        val list = ArrayList<File>()
        list += Environment.getExternalStorageDirectory()
        runCatching {
            for (f in ctx.getExternalFilesDirs(null).orEmpty()) {
                if (f == null) continue
                val k = f.path.indexOf("/Android/")
                if (k > 0 && !f.path.startsWith("/storage/emulated") && !f.path.startsWith("/sdcard")) {
                    val root = File(f.path.substring(0, k))
                    if (list.none { it.path == root.path }) list += root
                }
            }
        }
        return list
    }

    /** Файл по идентификатору; всё, что вне корней (в том числе через «..»), отклоняется. */
    private fun fileOf(id: String): File {
        val f = File(id)
        val canon = runCatching { f.canonicalPath }.getOrDefault(f.path)
        val ok = roots().any { r -> val rc = runCatching { r.canonicalPath }.getOrDefault(r.path); canon == rc || canon.startsWith("$rc/") }
        if (!ok) throw FileNotFoundException(id)
        return f
    }

    private fun mime(f: File): String {
        if (f.isDirectory) return Document.MIME_TYPE_DIR
        val ext = f.name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    private fun addRow(c: MatrixCursor, f: File) {
        c.newRow()
            .add(Document.COLUMN_DOCUMENT_ID, f.path)
            .add(Document.COLUMN_MIME_TYPE, mime(f))
            .add(Document.COLUMN_DISPLAY_NAME, f.name.ifEmpty { f.path })
            .add(Document.COLUMN_LAST_MODIFIED, f.lastModified())
            .add(Document.COLUMN_FLAGS, 0)
            .add(Document.COLUMN_SIZE, if (f.isFile) f.length() else null)
    }

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: rootCols)
        val ctx = context ?: return c
        for ((i, f) in roots().withIndex()) {
            c.newRow()
                .add(Root.COLUMN_ROOT_ID, f.path)
                .add(Root.COLUMN_DOCUMENT_ID, f.path)
                .add(Root.COLUMN_TITLE, "ADB-phon")
                .add(Root.COLUMN_SUMMARY, ctx.getString(if (i == 0) R.string.docs_phone else R.string.docs_card))
                .add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY or Root.FLAG_SUPPORTS_IS_CHILD)
                .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
        }
        return c
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: docCols)
        addRow(c, fileOf(documentId))
        return c
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(projection ?: docCols)
        val dir = fileOf(parentDocumentId)
        dir.listFiles().orEmpty().sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })).forEach { addRow(c, it) }
        return c
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        val p = runCatching { File(parentDocumentId).canonicalPath }.getOrNull() ?: return false
        val d = runCatching { File(documentId).canonicalPath }.getOrNull() ?: return false
        return d == p || d.startsWith("$p/")
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("read only")
        val f = fileOf(documentId)
        if (!f.isFile) throw FileNotFoundException(documentId)
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }
}
