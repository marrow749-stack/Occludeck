package com.occludeck.domain.model

data class SelectedImageInfo(
    val uriString: String,
    val fileName: String,
    val width: Int,
    val height: Int,
    val mimeType: String?
)
