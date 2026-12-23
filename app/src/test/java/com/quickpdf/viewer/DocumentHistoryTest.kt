package com.quickpdf.viewer

import com.quickpdf.viewer.model.PageEntry
import com.quickpdf.viewer.pdf.DocumentHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentHistoryTest {

    private fun state(vararg ids: Long): List<PageEntry> =
        ids.map { PageEntry(id = it, originalIndex = it.toInt(), originalWidth = 600, originalHeight = 800) }

    @Test
    fun undoRedoAndDirtyTracking() {
        val history = DocumentHistory()
        var cur = state(1, 2)
        assertFalse(history.hasUnsavedChanges)
        assertFalse(history.canUndo)
        assertNull(history.undo(cur))

        history.recordBeforeChange(cur)
        cur = state(1, 2, 3)
        assertTrue(history.hasUnsavedChanges)
        assertTrue(history.canUndo)

        history.markSaved()
        assertFalse(history.hasUnsavedChanges)

        cur = history.undo(cur)!!
        assertEquals(2, cur.size)
        assertTrue(history.hasUnsavedChanges)
        assertTrue(history.canRedo)

        cur = history.redo(cur)!!
        assertEquals(3, cur.size)
        assertFalse(history.hasUnsavedChanges)
    }

    @Test
    fun branchingAfterUndoInvalidatesSavedState() {
        val history = DocumentHistory()
        var cur = state(1)

        history.recordBeforeChange(cur)
        cur = state(1, 2)
        history.markSaved()
        assertFalse(history.hasUnsavedChanges)

        cur = history.undo(cur)!!
        // Make a DIFFERENT edit at the same version depth
        history.recordBeforeChange(cur)
        cur = state(1, 99)
        assertTrue("Branching edit must remain unsaved", history.hasUnsavedChanges)
        assertFalse(history.canRedo)
    }

    @Test
    fun respectsMaxHistoryLimit() {
        val history = DocumentHistory(maxEntries = 3)
        var cur = state(0)
        for (i in 1..10) {
            history.recordBeforeChange(cur)
            cur = state(i.toLong())
        }
        var undoCount = 0
        while (history.canUndo) {
            cur = history.undo(cur)!!
            undoCount++
        }
        assertEquals(3, undoCount)
    }
}
