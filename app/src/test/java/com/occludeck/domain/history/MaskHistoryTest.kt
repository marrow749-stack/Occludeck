package com.occludeck.domain.history

import com.occludeck.domain.model.MaskColor
import com.occludeck.domain.model.OcclusionMask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MaskHistoryTest {

    @Test
    fun `commit undo redo maintains accurate snapshots and clears redo on new edit`() {
        val m1 = OcclusionMask("1", 10f, 10f, 100f, 100f, MaskColor.COBALT)
        val m2 = OcclusionMask("2", 150f, 150f, 250f, 250f, MaskColor.CORAL)
        val m3 = OcclusionMask("3", 300f, 300f, 400f, 400f, MaskColor.TEAL)

        var state = MaskHistoryState()
        assertFalse(state.canUndo)
        assertFalse(state.canRedo)

        state = state.commit(listOf(m1))
        state = state.commit(listOf(m1, m2))
        assertEquals(2, state.current.size)
        assertTrue(state.canUndo)
        assertFalse(state.canRedo)

        state = state.undo()
        assertEquals(listOf(m1), state.current)
        assertTrue(state.canUndo)
        assertTrue(state.canRedo)

        state = state.redo()
        assertEquals(listOf(m1, m2), state.current)
        assertFalse(state.canRedo)

        state = state.undo()
        state = state.commit(listOf(m1, m3))
        assertEquals(listOf(m1, m3), state.current)
        assertFalse(state.canRedo)
    }
}
