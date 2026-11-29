package app.adbphon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaneMarksTest {
    @Test fun marksOfOnePaneDoNotSwitchTheOther() {
        val owner = mapOf("L|/sdcard/Download" to 0)
        assertTrue(PaneMarks.picking(listOf("L|/sdcard/Download"), owner, 0))
        assertFalse(PaneMarks.picking(listOf("L|/sdcard/Download"), owner, 1))
    }

    @Test fun eachPaneKnowsItsOwnMarks() {
        val owner = mapOf("a" to 0, "b" to 1)
        assertTrue(PaneMarks.picking(listOf("a", "b"), owner, 0))
        assertTrue(PaneMarks.picking(listOf("a", "b"), owner, 1))
        assertFalse(PaneMarks.picking(listOf("a"), owner, 1))
    }

    @Test fun nothingMarkedMeansUsualTap() {
        assertFalse(PaneMarks.picking(emptyList(), mapOf("a" to 0), 0))
    }
}
