package com.example.domain.editor

class UndoRedoManager(
    private val maxHistoryEntries: Int = 50,
    private val maxTotalCharsBudget: Int = 4_000_000
) {
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()
    private var currentText: String = ""
    private var totalStoredChars: Long = 0L

    fun reset(initialText: String) {
        undoStack.clear()
        redoStack.clear()
        currentText = initialText
        totalStoredChars = 0L
    }

    fun recordChange(newText: String) {
        if (newText.length == currentText.length && newText == currentText) return

        // Always allow at least 2 recent undo snapshots even for multi-megabyte documents,
        // while trimming older snapshots if total buffered characters exceed budget.
        undoStack.addLast(currentText)
        totalStoredChars += currentText.length

        while (undoStack.size > maxHistoryEntries ||
            (undoStack.size > 2 && totalStoredChars > maxTotalCharsBudget)
        ) {
            val evicted = undoStack.removeFirst()
            totalStoredChars -= evicted.length
        }

        currentText = newText
        for (entry in redoStack) {
            totalStoredChars -= entry.length
        }
        redoStack.clear()
    }

    fun canUndo(): Boolean = undoStack.isNotEmpty()

    fun canRedo(): Boolean = redoStack.isNotEmpty()

    fun undo(): String? {
        if (undoStack.isEmpty()) return null
        redoStack.addLast(currentText)
        totalStoredChars += currentText.length
        val prev = undoStack.removeLast()
        totalStoredChars -= prev.length
        currentText = prev
        return currentText
    }

    fun redo(): String? {
        if (redoStack.isEmpty()) return null
        undoStack.addLast(currentText)
        totalStoredChars += currentText.length
        val next = redoStack.removeLast()
        totalStoredChars -= next.length
        currentText = next
        return currentText
    }
}
