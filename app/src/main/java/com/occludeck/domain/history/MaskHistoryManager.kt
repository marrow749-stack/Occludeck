package com.occludeck.domain.history

import com.occludeck.domain.model.OcclusionMask

/**
 * Pure immutable undo/redo state container for mask lists.
 */
data class MaskHistoryState(
    val current: List<OcclusionMask> = emptyList(),
    val undoStack: List<List<OcclusionMask>> = emptyList(),
    val redoStack: List<List<OcclusionMask>> = emptyList()
) {
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun commit(nextMasks: List<OcclusionMask>, maxHistory: Int = DEFAULT_MAX_HISTORY): MaskHistoryState {
        if (nextMasks == current) return this
        val updatedUndo = (undoStack + listOf(current)).takeLast(maxHistory)
        return MaskHistoryState(
            current = nextMasks,
            undoStack = updatedUndo,
            redoStack = emptyList()
        )
    }

    fun undo(): MaskHistoryState {
        if (undoStack.isEmpty()) return this
        val previous = undoStack.last()
        return MaskHistoryState(
            current = previous,
            undoStack = undoStack.dropLast(1),
            redoStack = redoStack + listOf(current)
        )
    }

    fun redo(): MaskHistoryState {
        if (redoStack.isEmpty()) return this
        val next = redoStack.last()
        return MaskHistoryState(
            current = next,
            undoStack = undoStack + listOf(current),
            redoStack = redoStack.dropLast(1)
        )
    }

    companion object {
        const val DEFAULT_MAX_HISTORY = 50
    }
}
