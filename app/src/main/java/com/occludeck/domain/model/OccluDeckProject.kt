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
    val updatedAtEpochMs: Long
)
