package com.occludeck.data.export

import java.io.File

/**
 * Pure-JVM storage and HTML formatting helpers for Occluder Droid exports.
 */
object AnkiExportHelper {

    const val OCCLUDER_DROID_FOLDER = "Occluder Droid"
    const val OCCLUDECK_PARENT_DECK = "OccluDeck"
    private val AUTO_OCCLUSION_REGEX = Regex("^occlusion\\s+(\\d+)$", RegexOption.IGNORE_CASE)

    fun sanitizeSubdeckName(projectTitle: String): String {
        var cleaned = projectTitle
            .replace("\r", " ")
            .replace("\n", " ")
            .trim()
        if (cleaned.startsWith("$OCCLUDECK_PARENT_DECK::", ignoreCase = true)) {
            cleaned = cleaned.substring(OCCLUDECK_PARENT_DECK.length + 2).trim()
        }
        cleaned = cleaned
            .replace("::", " - ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned
    }

    fun buildProjectDeckName(
        projectTitle: String,
        parentDeckName: String = OCCLUDECK_PARENT_DECK
    ): String {
        val subdeck = sanitizeSubdeckName(projectTitle).ifEmpty { formatAutoOcclusionTitle(1) }
        return "$parentDeckName::$subdeck"
    }

    fun extractOcclusionIndex(title: String): Int? {
        val match = AUTO_OCCLUSION_REGEX.matchEntire(title.trim()) ?: return null
        return match.groupValues.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
    }

    fun computeNextAutoOcclusionNumber(
        existingTitles: Iterable<String>,
        lastPersistedNumber: Int = 0
    ): Int {
        val maxExisting = existingTitles.mapNotNull(::extractOcclusionIndex).maxOrNull() ?: 0
        return maxOf(lastPersistedNumber.coerceAtLeast(0), maxExisting) + 1
    }

    fun formatAutoOcclusionTitle(number: Int): String = "occlusion ${number.coerceAtLeast(1)}"

    fun writePairsToHiddenFolder(
        baseDir: File,
        projectTitle: String,
        pairs: List<Pair<File, File>>
    ): File {
        val rootFolder = File(baseDir, OCCLUDER_DROID_FOLDER)
        if (!rootFolder.exists()) {
            rootFolder.mkdirs()
        }
        ensureNoMediaFile(rootFolder)

        val projectFolder = File(rootFolder, projectTitle)
        if (!projectFolder.exists()) {
            projectFolder.mkdirs()
        }
        ensureNoMediaFile(projectFolder)

        // Replace stale PNG exports for this project cleanly
        projectFolder.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".png", ignoreCase = true) }
            ?.forEach { it.delete() }

        pairs.forEachIndexed { index, (qFile, aFile) ->
            qFile.copyTo(File(projectFolder, "card_${index + 1}_question.png"), overwrite = true)
            aFile.copyTo(File(projectFolder, "card_${index + 1}_answer.png"), overwrite = true)
        }
        return projectFolder
    }

    fun ensureNoMediaFile(dir: File) {
        val noMedia = File(dir, ".nomedia")
        if (!noMedia.exists()) {
            runCatching { noMedia.createNewFile() }
        }
    }

    private val HTML_TAG_REGEX = Regex("<[a-zA-Z!/][^>]*>")

    fun formatOptionalTextOrHtml(raw: String): String {
        val trimmed = raw.replace("\r\n", "\n").trim()
        if (trimmed.isEmpty()) return ""
        if (HTML_TAG_REGEX.containsMatchIn(trimmed)) {
            return trimmed
        }
        return trimmed
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\n", "<br>")
    }

    fun buildCardFrontHtml(
        mediaName: String,
        frontQuestion: String = ""
    ): String {
        val formattedQuestion = formatOptionalTextOrHtml(frontQuestion)
        return if (formattedQuestion.isEmpty()) {
            "<img src=\"$mediaName\">"
        } else {
            "<div>$formattedQuestion</div><br><img src=\"$mediaName\">"
        }
    }

    fun buildCardBackHtml(mediaName: String): String {
        return "<img src=\"$mediaName\">"
    }

    fun buildCardExtraHtml(
        extraContent: String = "",
        extraMediaNames: List<String> = emptyList()
    ): String {
        val formattedText = formatOptionalTextOrHtml(extraContent)
        val imageTags = extraMediaNames
            .filter { it.isNotBlank() }
            .map { "<img src=\"$it\">" }
        if (formattedText.isEmpty() && imageTags.isEmpty()) {
            return ""
        }
        return buildList {
            if (formattedText.isNotEmpty()) add(formattedText)
            if (imageTags.isNotEmpty()) add(imageTags.joinToString("<br>"))
        }.joinToString("<br><br>")
    }

    fun parseTagsInput(rawInput: String): List<String> {
        return rawInput
            .split(Regex("[\\s,]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun formatAnkiTags(tags: List<String>): String {
        if (tags.isEmpty()) return ""
        return tags
            .map { it.trim().replace(Regex("\\s+"), "_") }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" ")
    }

    fun buildFieldsPayload(
        frontHtml: String,
        backHtml: String,
        extraHtml: String,
        modelFieldCount: Int,
        fieldSeparator: String = "\u001f"
    ): String {
        if (modelFieldCount >= 3) {
            val fields = MutableList(modelFieldCount) { "" }
            fields[0] = frontHtml
            fields[1] = backHtml
            fields[2] = extraHtml
            return fields.joinToString(fieldSeparator)
        }
        val combinedBack = if (extraHtml.isNotEmpty()) {
            "$backHtml<br><br>$extraHtml"
        } else {
            backHtml
        }
        return "$frontHtml$fieldSeparator$combinedBack"
    }
}
