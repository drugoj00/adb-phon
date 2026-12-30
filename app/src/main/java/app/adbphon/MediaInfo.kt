package app.adbphon

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * 45.0: сведения о медиа во второй строке файла (настройка «Сведения о медиа в строке»): фото - размер кадра в пикселях;
 * видео - размер кадра, частота кадров, длительность; музыка - исполнитель, альбом, длительность. Читается в фоне по 2 файла за раз,
 * результат запоминается по пути, размеру и дате файла (изменённый файл читается заново). Только файлы этого устройства.
 */
object MediaInfo {
    private val cache = object : java.util.LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>?) = size > 4000
    }
    private val sem = Semaphore(2)

    fun key(path: String, f: FmItem) = path + "|" + f.size + "|" + f.date

    /** Нужны ли сведения для файла такого вида. */
    fun wants(f: FmItem): Boolean = !f.isDir && when (fileCat(f.ext)) { FCat.PHOTO, FCat.VIDEO, FCat.AUDIO -> true; else -> false }

    /** Уже прочитанное: null, если ещё не читалось; пустая строка, если у файла нечего показать. */
    fun peek(k: String): String? = synchronized(cache) { cache[k] }

    private fun dur(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0); val h = s / 3600; val m = (s % 3600) / 60; val ss = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, ss) else "%d:%02d".format(m, ss)
    }

    /** Читает сведения (медленно, в фоне) и запоминает; возвращает строку или пустую. */
    suspend fun load(ctx: Context, path: String, f: FmItem, k: String): String {
        peek(k)?.let { return it }
        val r = sem.withPermit {
            withContext(Dispatchers.IO) { runCatching { read(ctx, path, f) }.getOrDefault("") }
        }
        synchronized(cache) { cache[k] = r }
        return r
    }

    private fun read(ctx: Context, path: String, f: FmItem): String {
        if (!java.io.File(path).isFile) return ""
        return when (fileCat(f.ext)) {
            FCat.PHOTO -> {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, o)
                if (o.outWidth > 0 && o.outHeight > 0) "${o.outWidth}x${o.outHeight}" else ""
            }
            FCat.VIDEO -> {
                var w = 0; var h = 0; var fps = 0; var us = 0L
                val ex = MediaExtractor()
                try {
                    ex.setDataSource(path)
                    for (i in 0 until ex.trackCount) {
                        val fm = ex.getTrackFormat(i)
                        if ((fm.getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/")) {
                            w = if (fm.containsKey(MediaFormat.KEY_WIDTH)) fm.getInteger(MediaFormat.KEY_WIDTH) else 0
                            h = if (fm.containsKey(MediaFormat.KEY_HEIGHT)) fm.getInteger(MediaFormat.KEY_HEIGHT) else 0
                            if (fm.containsKey(MediaFormat.KEY_FRAME_RATE)) fps = runCatching { fm.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrElse { runCatching { fm.getFloat(MediaFormat.KEY_FRAME_RATE).toInt() }.getOrDefault(0) }
                            if (fm.containsKey(MediaFormat.KEY_DURATION)) us = fm.getLong(MediaFormat.KEY_DURATION)
                            break
                        }
                    }
                } finally { runCatching { ex.release() } }
                if (w == 0 || h == 0 || us == 0L) {
                    val r = MediaMetadataRetriever()
                    try {
                        r.setDataSource(path)
                        if (w == 0) w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                        if (h == 0) h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                        if (us == 0L) us = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000
                        if (fps == 0 && android.os.Build.VERSION.SDK_INT >= 23) fps = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()?.toInt() ?: 0
                    } finally { runCatching { r.release() } }
                }
                listOfNotNull(
                    if (w > 0 && h > 0) "${w}x$h" else null,
                    if (fps > 0) ctx.getString(R.string.x45_mi_fps, fps.toString()) else null,
                    if (us > 0) dur(us / 1000) else null,
                ).joinToString(SUB_SEP)
            }
            FCat.AUDIO -> {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(path)
                    val artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim().orEmpty()
                    val album = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty()
                    val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    listOfNotNull(
                        listOf(artist, album).filter { it.isNotEmpty() }.joinToString(" - ").ifEmpty { null },
                        if (ms > 0) dur(ms) else null,
                    ).joinToString(SUB_SEP)
                } finally { runCatching { r.release() } }
            }
            else -> ""
        }
    }
}
