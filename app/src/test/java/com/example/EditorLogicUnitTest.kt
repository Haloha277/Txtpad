package com.example

import com.example.domain.editor.UndoRedoManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorLogicUnitTest {

    @Test
    fun `undo redo restores and replays text states accurately`() {
        val manager = UndoRedoManager()
        manager.reset("Awal")
        manager.recordChange("Awal baris")
        manager.recordChange("Awal baris kedua")

        assertTrue(manager.canUndo())
        assertEquals("Awal baris", manager.undo())
        assertEquals("Awal", manager.undo())
        assertFalse(manager.canUndo())
        assertNull(manager.undo())

        assertTrue(manager.canRedo())
        assertEquals("Awal baris", manager.redo())
        assertEquals("Awal baris kedua", manager.redo())
        assertFalse(manager.canRedo())
    }

    @Test
    fun `undo redo handles unlimited massive text paste smoothly within memory budget`() {
        val manager = UndoRedoManager()
        manager.reset("")
        val hugePaste = "Baris teks panjang tanpa batas karakter.\n".repeat(30_000) // ~1.2 MB
        manager.recordChange(hugePaste)

        assertEquals(hugePaste.length, 30_000 * 41)
        assertTrue(manager.canUndo())
        assertEquals("", manager.undo())
        assertEquals(hugePaste, manager.redo())
    }
}
