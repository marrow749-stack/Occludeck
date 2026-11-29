package com.occludeck.domain.model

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
    val lastPushedAtEpochMs: Long? = null
) {
    val isPendingAnkiPush: Boolean
        get() = masks.isNotEmpty() && lastPushedAtEpochMs == null

    val cardCount: Int
        get() = masks.groupIntoColorCards().size

    companion object {
        const val SOURCE_GALLERY = "gallery"
        const val SOURCE_OVERLAY = "overlay"
    }
}
