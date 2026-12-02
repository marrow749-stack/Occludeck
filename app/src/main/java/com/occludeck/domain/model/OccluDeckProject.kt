package com.occludeck.domain.model

import com.occludeck.geometry.Rect2D

/**
 * Optional Front question and Extra notes/images scoped to a single [MaskColor] card group.
 */
data class ColorCardMetadata(
    val frontQuestion: String = "",
    val extraContent: String = "",
    val extraImagePaths: List<String> = emptyList()
) {
    val hasExtraContent: Boolean
        get() = extraContent.isNotBlank() || extraImagePaths.isNotEmpty()

    val hasAnyMetadata: Boolean
        get() = frontQuestion.isNotBlank() || hasExtraContent

    val isEmpty: Boolean
        get() = !hasAnyMetadata
}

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
    val colorCardMetadata: Map<MaskColor, ColorCardMetadata> = emptyMap(),
    val tags: List<String> = emptyList()
) {
    val isPendingAnkiPush: Boolean
        get() = masks.isNotEmpty() && lastPushedAtEpochMs == null

    val cardCount: Int
        get() = masks.groupIntoColorCards().size

    val hasExtraContent: Boolean
        get() = extraContent.isNotBlank() || extraImagePaths.isNotEmpty()

    val hasDefaultFrontOrExtra: Boolean
        get() = frontQuestion.isNotBlank() || hasExtraContent

    val hasFrontOrExtraMetadata: Boolean
        get() = hasDefaultFrontOrExtra || colorCardMetadata.values.any { it.hasAnyMetadata }

    fun hasCustomMetadataForColor(color: MaskColor): Boolean {
        return colorCardMetadata[color]?.hasAnyMetadata == true
    }

    /**
     * Resolves the Front question and Extra content/images for a specific color card.
     * Color-specific overrides take precedence over project-level defaults; if neither
     * is set, returns empty metadata so cards export as pure image occlusion.
     */
    fun resolveMetadataForColor(color: MaskColor): ColorCardMetadata {
        val colorOverride = colorCardMetadata[color]
        if (colorOverride != null && colorOverride.hasAnyMetadata) {
            return colorOverride
        }
        return ColorCardMetadata(
            frontQuestion = frontQuestion,
            extraContent = extraContent,
            extraImagePaths = extraImagePaths
        )
    }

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
