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
