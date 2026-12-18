package app.adbphon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TermPaintTest {
    private fun marked(text: String, kind: TermPaint.Kind) = TermPaint.spans(text).filter { it.kind == kind }.map { text.substring(it.start, it.end) }

    @Test fun promptAndCommand() {
        val t = "255|RE6079L1:/ $ cmd notification list\n0|com.vk.vkvideo|24|null|10588\n"
        assertEquals(listOf("255|RE6079L1:/ $ "), marked(t, TermPaint.Kind.PROMPT))
        assertEquals(listOf("cmd notification list"), marked(t, TermPaint.Kind.CMD))
        assertEquals(listOf("0", "24", "10588"), marked(t, TermPaint.Kind.NUMBER))
        assertEquals(listOf("null"), marked(t, TermPaint.Kind.NULL))
    }

    @Test fun rootPromptWithoutCommand() {
        val t = "a14xm:/sdcard/Download # "
        assertEquals(listOf(t), marked(t, TermPaint.Kind.PROMPT))
        assertTrue(marked(t, TermPaint.Kind.CMD).isEmpty())
    }

    @Test fun digitsInsideNamesStayPlain() {
        val t = "com.android.x86 mp4 app2.apk 1.7.1 39% 11:39:10 arm64-v8a"
        assertEquals(listOf("1.7.1", "39%", "11:39:10"), marked(t, TermPaint.Kind.NUMBER))
    }

    @Test fun errorsAndNotes() {
        val t = "sh: notification: inaccessible or not found\ncat: /x: Permission denied\n[session ended]\nError: unknown command"
        assertEquals(3, marked(t, TermPaint.Kind.ERROR).size)
        assertEquals(listOf("[session ended]"), marked(t, TermPaint.Kind.NOTE))
    }

    @Test fun emptyText() {
        assertTrue(TermPaint.spans("").isEmpty())
        assertTrue(TermPaint.spans("\n\n").isEmpty())
    }
}
