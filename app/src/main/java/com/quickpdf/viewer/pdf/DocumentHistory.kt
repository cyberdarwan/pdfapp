package com.quickpdf.viewer.pdf

import com.quickpdf.viewer.model.PageEntry

/**
 * Lightweight immutable-snapshot undo/redo stack for all document edits
 * (strokes, highlights, text, signatures, erasures, page rotations, reordering, deletions).
 */
class DocumentHistory(private val maxEntries: Int = 40) {

    private val undoStack = ArrayDeque<List<PageEntry>>()
    private val redoStack = ArrayDeque<List<PageEntry>>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    var hasUnsavedChanges: Boolean = false
        private set

    private var savedVersion: Int = 0
    private var currentVersion: Int = 0

    fun recordBeforeChange(currentState: List<PageEntry>) {
        undoStack.addLast(currentState)
        if (undoStack.size > maxEntries) {
            undoStack.removeFirst()
        }
        redoStack.clear()
        if (currentVersion < savedVersion) {
            savedVersion = -1
        }
        currentVersion++
        hasUnsavedChanges = currentVersion != savedVersion
    }

    fun undo(currentState: List<PageEntry>): List<PageEntry>? {
        if (undoStack.isEmpty()) return null
        val previous = undoStack.removeLast()
        redoStack.addLast(currentState)
        currentVersion--
        hasUnsavedChanges = currentVersion != savedVersion
        return previous
    }

    fun redo(currentState: List<PageEntry>): List<PageEntry>? {
        if (redoStack.isEmpty()) return null
        val next = redoStack.removeLast()
        undoStack.addLast(currentState)
        currentVersion++
        hasUnsavedChanges = currentVersion != savedVersion
        return next
    }

    fun markSaved() {
        savedVersion = currentVersion
        hasUnsavedChanges = false
    }

    fun reset() {
        undoStack.clear()
        redoStack.clear()
        savedVersion = 0
        currentVersion = 0
        hasUnsavedChanges = false
    }
}
