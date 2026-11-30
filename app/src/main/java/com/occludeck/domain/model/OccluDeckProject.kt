package com.occludeck.domain.model

import com.occludeck.geometry.Rect2D

data class OccluDeckProject(
    val id: String,
    val title: String,
    val imageFileName: String,
    val localImagePath: String,
    val originalWidth: Int,
    val originalHeight: Int,
    val masks: List<OcclusionMask>,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val sourceType: String = SOURCE_GALLERY,
    val lastPushedAtEpochMs: Long? = null,
    val untouchedImagePath: String? = null,
    val untouchedWidth: Int = originalWidth,
    val untouchedHeight: Int = originalHeight,
    val appliedCropRect: Rect2D? = null,
    val frontQuestion: String = "",
    val extraContent: String = "",
    val extraImagePaths: List<String> = emptyList(),
    val tags: List<String> = emptyList()
) {
    val isPendingAnkiPush: Boolean
        get() = masks.isNotEmpty() && lastPushedAtEpochMs == null

    val cardCount: Int
        get() = masks.groupIntoColorCards().size

    val hasExtraContent: Boolean
        get() = extraContent.isNotBlank() || extraImagePaths.isNotEmpty()

    val hasFrontOrExtraMetadata: Boolean
        get() = frontQuestion.isNotBlank() || hasExtraContent

    val effectiveUntouchedImagePath: String
        get() = untouchedImagePath?.takeIf { it.isNotBlank() } ?: localImagePath

    val effectiveUntouchedWidth: Int
        get() = if (untouchedWidth > 0) untouchedWidth else originalWidth

    val effectiveUntouchedHeight: Int
        get() = if (untouchedHeight > 0) untouchedHeight else originalHeight

    companion object {
        const val SOURCE_GALLERY = "gallery"
        const val SOURCE_OVERLAY = "overlay"
    }
}
