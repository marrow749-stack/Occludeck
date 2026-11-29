package com.occludeck.domain.model

/**
 * Rectangular occlusion mask stored in original image pixel coordinates.
 * Guarantees invariant: 0 <= left < right <= originalWidth and 0 <= top < bottom <= originalHeight.
 */
data class OcclusionMask(
    val id: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val color: MaskColor = MaskColor.COBALT
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
}

/**
 * One occlusion flashcard created by grouping all masks that share the same [color].
 */
data class OcclusionCardGroup(
    val color: MaskColor,
    val masks: List<OcclusionMask>
)

fun List<OcclusionMask>.groupIntoColorCards(): List<OcclusionCardGroup> {
    if (isEmpty()) return emptyList()
    val grouped = LinkedHashMap<MaskColor, MutableList<OcclusionMask>>()
    for (mask in this) {
        grouped.getOrPut(mask.color) { mutableListOf() }.add(mask)
    }
    return grouped.entries.map { (color, groupMasks) ->
        OcclusionCardGroup(color = color, masks = groupMasks)
    }
}
