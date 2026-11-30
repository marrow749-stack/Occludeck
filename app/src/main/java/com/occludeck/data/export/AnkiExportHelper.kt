package com.occludeck.data.export

import java.io.File

/**
 * Pure-JVM storage and HTML formatting helpers for Occluder Droid exports.
 */
object AnkiExportHelper {

    const val OCCLUDER_DROID_FOLDER = "Occluder Droid"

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

    fun buildCardFrontHtml(
        encodedTitle: String,
        cardIndex: Int,
        totalCards: Int,
        colorLabel: String,
        mediaName: String,
        uniqueCardToken: String
    ): String {
        return buildString {
            append("<div style=\"text-align:center;\">")
            append("<div><b>").append(encodedTitle).append("</b> &bull; Card ")
                .append(cardIndex + 1).append(" of ").append(totalCards)
                .append(" (").append(colorLabel).append(")</div>")
            append("<br><img src=\"").append(mediaName).append("\">")
            append("<div style=\"margin-top:6px;font-size:10px;color:#94a3b8;\">")
                .append(uniqueCardToken)
                .append("</div>")
            append("</div>")
        }
    }

    fun buildCardBackHtml(
        encodedTitle: String,
        cardIndex: Int,
        totalCards: Int,
        colorLabel: String,
        mediaName: String
    ): String {
        return buildString {
            append("<div style=\"text-align:center;\">")
            append("<div><b>").append(encodedTitle).append("</b> &bull; Card ")
                .append(cardIndex + 1).append(" of ").append(totalCards)
                .append(" (").append(colorLabel).append(")</div>")
            append("<br><img src=\"").append(mediaName).append("\">")
            append("</div>")
        }
    }
}
