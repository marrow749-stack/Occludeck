package com.occludeck.data.export

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextUtils
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.occludeck.data.image.ImageProcessor
import com.occludeck.domain.model.OccluDeckProject
import com.occludeck.domain.model.groupIntoColorCards
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed interface AnkiExportResult {
    data class Success(
        val pushedCards: Int,
        val deckName: String,
        val folderDisplayPath: String
    ) : AnkiExportResult

    data object PermissionRequired : AnkiExportResult

    data class AnkiDroidNotInstalled(
        val savedCards: Int,
        val folderDisplayPath: String
    ) : AnkiExportResult

    data class Failure(
        val message: String,
        val folderDisplayPath: String? = null
    ) : AnkiExportResult
}

/**
 * Renders occlusion Question/Answer card pairs grouped by mask color into the "Occluder Droid"
 * folder and pushes flashcards directly into AnkiDroid's "Occluder Droid" deck via FlashCardsContract.
 */
class AnkiDroidExporter(
    private val context: Context,
    private val imageProcessor: ImageProcessor
) {

    fun hasAnkiPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            ANKI_PERMISSION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isAnkiDroidAvailable(): Boolean {
        return resolveAnkiProviderPackage() != null
    }

    suspend fun exportProjectToAnkiDroid(project: OccluDeckProject): AnkiExportResult =
        withContext(Dispatchers.IO) {
            val cardGroups = project.masks.groupIntoColorCards()
            if (cardGroups.isEmpty()) {
                return@withContext AnkiExportResult.Failure("Create at least one mask before pushing cards.")
            }

            val providerPkg = resolveAnkiProviderPackage()
            if (providerPkg != null && !hasAnkiPermission()) {
                return@withContext AnkiExportResult.PermissionRequired
            }

            val safeProjectSlug = sanitizeFileSegment(project.title).ifEmpty { "diagram" }
            val exportCacheDir = File(context.cacheDir, "anki_export/${project.id}")
            if (exportCacheDir.exists()) {
                exportCacheDir.deleteRecursively()
            }
            exportCacheDir.mkdirs()

            val renderedPairs = mutableListOf<Pair<File, File>>()
            try {
                cardGroups.forEachIndexed { index, group ->
                    val filePrefix = "occ_${safeProjectSlug}_${project.id.take(8)}_c${index + 1}_${group.color.name.lowercase()}_${System.currentTimeMillis()}"
                    val pair = imageProcessor.renderOcclusionCardPair(
                        sourceImagePath = project.localImagePath,
                        originalWidth = project.originalWidth,
                        originalHeight = project.originalHeight,
                        masks = project.masks,
                        targetColor = group.color,
                        outputDir = exportCacheDir,
                        filePrefix = filePrefix
                    )
                    renderedPairs.add(pair)
                }

                // Always save the generated cards into the dedicated "Occluder Droid" device folder
                val folderPath = saveCardsToOccluderDroidFolder(
                    projectTitle = safeProjectSlug,
                    pairs = renderedPairs
                )

                if (providerPkg == null) {
                    return@withContext AnkiExportResult.AnkiDroidNotInstalled(
                        savedCards = renderedPairs.size,
                        folderDisplayPath = folderPath
                    )
                }

                // Push into AnkiDroid deck "Occluder Droid"
                val deckId = findOrCreateDeckId(ANKI_DECK_NAME)
                val modelId = findOrCreateModelId(deckId)
                val encodedTitle = TextUtils.htmlEncode(project.title.ifBlank { "Occlusion Card" })
                val total = renderedPairs.size

                renderedPairs.forEachIndexed { index, (qFile, aFile) ->
                    val group = cardGroups[index]
                    val qMediaName = uploadMediaToAnkiDroid(qFile, providerPkg)
                    val aMediaName = uploadMediaToAnkiDroid(aFile, providerPkg)

                    val frontHtml =
                        "<div style=\"text-align:center;\"><div><b>$encodedTitle</b> &bull; Card ${index + 1} of $total (${group.color.displayName})</div><br><img src=\"$qMediaName\"></div>"
                    val backHtml =
                        "<div style=\"text-align:center;\"><div><b>$encodedTitle</b> &bull; Card ${index + 1} of $total (${group.color.displayName})</div><br><img src=\"$aMediaName\"></div>"

                    insertNoteIntoDeck(
                        modelId = modelId,
                        deckId = deckId,
                        frontHtml = frontHtml,
                        backHtml = backHtml,
                        tags = "occludeck occluder_droid"
                    )
                }

                AnkiExportResult.Success(
                    pushedCards = total,
                    deckName = ANKI_DECK_NAME,
                    folderDisplayPath = folderPath
                )
            } catch (sec: SecurityException) {
                AnkiExportResult.Failure(
                    message = "AnkiDroid database access denied. Open AnkiDroid > Settings > Advanced and enable third-party API / database access.",
                    folderDisplayPath = "Documents/$ANKI_DECK_NAME/$safeProjectSlug"
                )
            } catch (t: Throwable) {
                AnkiExportResult.Failure(
                    message = t.message ?: "Failed to push cards to AnkiDroid.",
                    folderDisplayPath = "Documents/$ANKI_DECK_NAME/$safeProjectSlug"
                )
            } finally {
                exportCacheDir.deleteRecursively()
            }
        }

    private fun resolveAnkiProviderPackage(): String? {
        val providerInfo = context.packageManager.resolveContentProvider(ANKI_AUTHORITY, 0)
        return providerInfo?.packageName
    }

    private fun findOrCreateDeckId(deckName: String): Long {
        val resolver = context.contentResolver
        resolver.query(
            DECKS_URI,
            arrayOf("deck_id", "deck_name"),
            null,
            null,
            null
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex("deck_id")
            val nameIdx = cursor.getColumnIndex("deck_name")
            if (idIdx >= 0 && nameIdx >= 0) {
                while (cursor.moveToNext()) {
                    val existingName = cursor.getString(nameIdx)
                    if (existingName != null && existingName.equals(deckName, ignoreCase = true)) {
                        return cursor.getLong(idIdx)
                    }
                }
            }
        }

        val values = ContentValues().apply {
            put("deck_name", deckName)
        }
        val insertedUri = resolver.insert(DECKS_URI, values)
            ?: error("Could not create '$deckName' deck in AnkiDroid.")
        return ContentUris.parseId(insertedUri)
    }

    private fun findOrCreateModelId(defaultDeckId: Long): Long {
        val resolver = context.contentResolver
        var existingCustomId: Long? = null
        var fallbackBasicId: Long? = null
        var anyTwoFieldId: Long? = null

        resolver.query(
            MODELS_URI,
            arrayOf("_id", "name", "field_names", "num_cards"),
            null,
            null,
            null
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex("_id")
            val nameIdx = cursor.getColumnIndex("name")
            val fieldsIdx = cursor.getColumnIndex("field_names")
            val numCardsIdx = cursor.getColumnIndex("num_cards")

            while (cursor.moveToNext()) {
                if (idIdx < 0) continue
                val id = cursor.getLong(idIdx)
                val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                val fields = if (fieldsIdx >= 0) cursor.getString(fieldsIdx).orEmpty() else ""
                val fieldCount = fields.split(FIELD_SEPARATOR).count { it.isNotEmpty() }
                val numCards = if (numCardsIdx >= 0) cursor.getInt(numCardsIdx) else 1

                if (name.equals(MODEL_NAME, ignoreCase = true) && fieldCount >= 2) {
                    existingCustomId = id
                    break
                }
                if (name.equals("Basic", ignoreCase = true) && fieldCount >= 2) {
                    fallbackBasicId = id
                }
                if (anyTwoFieldId == null && fieldCount >= 2 && numCards == 1) {
                    anyTwoFieldId = id
                }
            }
        }

        val targetModelId = existingCustomId ?: runCatching {
            val values = ContentValues().apply {
                put("name", MODEL_NAME)
                put("field_names", "Front${FIELD_SEPARATOR}Back")
                put("num_cards", 1)
                put(
                    "css",
                    ".card { font-family: sans-serif; font-size: 16px; text-align: center; color: #0f172a; background-color: #ffffff; } img { max-width: 100%; height: auto; border-radius: 6px; }"
                )
                put("deck_id", defaultDeckId)
                put("sort_field_index", 0)
            }
            resolver.insert(MODELS_URI, values)?.let { ContentUris.parseId(it) }
        }.getOrNull()

        if (targetModelId != null) {
            // Explicitly configure template 0 so Answer shows ONLY {{Back}} (never {{FrontSide}} above it)
            runCatching {
                val templateUri = Uri.withAppendedPath(MODELS_URI, "$targetModelId/templates/0")
                val templateValues = ContentValues().apply {
                    put("name", "Occlusion Card")
                    put("question_format", "{{Front}}")
                    put("answer_format", "{{Back}}")
                }
                resolver.update(templateUri, templateValues, null, null)
            }
            return targetModelId
        }

        return fallbackBasicId
            ?: anyTwoFieldId
            ?: error("No compatible Basic note type found in AnkiDroid.")
    }

    private fun uploadMediaToAnkiDroid(file: File, providerPackage: String): String {
        val resolver = context.contentResolver
        val fileUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        context.grantUriPermission(providerPackage, fileUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            val values = ContentValues().apply {
                put("file_uri", fileUri.toString())
                put("preferred_name", file.nameWithoutExtension)
            }
            val resultUri = resolver.insert(MEDIA_URI, values)
                ?: error("AnkiDroid rejected media upload for ${file.name}.")
            resultUri.lastPathSegment ?: file.name
        } finally {
            runCatching {
                context.revokeUriPermission(fileUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    private fun insertNoteIntoDeck(
        modelId: Long,
        deckId: Long,
        frontHtml: String,
        backHtml: String,
        tags: String
    ) {
        val resolver = context.contentResolver
        val noteValues = ContentValues().apply {
            put("mid", modelId)
            put("flds", "$frontHtml$FIELD_SEPARATOR$backHtml")
            put("tags", tags)
        }
        val noteUri = resolver.insert(NOTES_URI, noteValues)
            ?: error("Failed to insert occlusion note into AnkiDroid.")

        val cardsUri = Uri.withAppendedPath(noteUri, "cards")
        val cardOrds = mutableListOf<Int>()
        resolver.query(cardsUri, arrayOf("card_ord"), null, null, null)?.use { cursor ->
            val ordIdx = cursor.getColumnIndex("card_ord")
            while (cursor.moveToNext()) {
                if (ordIdx >= 0) {
                    cardOrds.add(cursor.getInt(ordIdx))
                }
            }
        }

        if (cardOrds.isEmpty()) {
            cardOrds.add(0)
        }
        for (ord in cardOrds) {
            val singleCardUri = Uri.withAppendedPath(cardsUri, ord.toString())
            val updateValues = ContentValues().apply {
                put("deck_id", deckId)
            }
            resolver.update(singleCardUri, updateValues, null, null)
        }
    }

    private fun saveCardsToOccluderDroidFolder(
        projectTitle: String,
        pairs: List<Pair<File, File>>
    ): String {
        val docsRelative = "${Environment.DIRECTORY_DOCUMENTS}/$ANKI_DECK_NAME/$projectTitle"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val docsCollection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val savedToDocs = runCatching {
                pairs.forEachIndexed { index, (qFile, aFile) ->
                    val qOk = writeFileToMediaStore(
                        resolver,
                        docsCollection,
                        docsRelative,
                        "card_${index + 1}_question.png",
                        qFile
                    )
                    val aOk = writeFileToMediaStore(
                        resolver,
                        docsCollection,
                        docsRelative,
                        "card_${index + 1}_answer.png",
                        aFile
                    )
                    if (!qOk || !aOk) error("MediaStore Documents insert returned null")
                }
            }.isSuccess

            if (savedToDocs) {
                return "Documents/$ANKI_DECK_NAME/$projectTitle"
            }

            val picturesRelative = "${Environment.DIRECTORY_PICTURES}/$ANKI_DECK_NAME/$projectTitle"
            val imagesCollection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val savedToPictures = runCatching {
                pairs.forEachIndexed { index, (qFile, aFile) ->
                    val qOk = writeFileToMediaStore(
                        resolver,
                        imagesCollection,
                        picturesRelative,
                        "card_${index + 1}_question.png",
                        qFile
                    )
                    val aOk = writeFileToMediaStore(
                        resolver,
                        imagesCollection,
                        picturesRelative,
                        "card_${index + 1}_answer.png",
                        aFile
                    )
                    if (!qOk || !aOk) error("MediaStore Pictures insert returned null")
                }
            }.isSuccess

            if (savedToPictures) {
                return "Pictures/$ANKI_DECK_NAME/$projectTitle"
            }

            val fallbackBase = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
            val fallbackDir = File(fallbackBase, "$ANKI_DECK_NAME/$projectTitle")
            if (!fallbackDir.exists()) fallbackDir.mkdirs()
            pairs.forEachIndexed { index, (qFile, aFile) ->
                qFile.copyTo(File(fallbackDir, "card_${index + 1}_question.png"), overwrite = true)
                aFile.copyTo(File(fallbackDir, "card_${index + 1}_answer.png"), overwrite = true)
            }
            return fallbackDir.absolutePath
        } else {
            @Suppress("DEPRECATION")
            val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            val targetDir = File(docsDir, "$ANKI_DECK_NAME/$projectTitle")
            if (!targetDir.exists()) {
                targetDir.mkdirs()
            }
            pairs.forEachIndexed { index, (qFile, aFile) ->
                qFile.copyTo(File(targetDir, "card_${index + 1}_question.png"), overwrite = true)
                aFile.copyTo(File(targetDir, "card_${index + 1}_answer.png"), overwrite = true)
            }
            return "Documents/$ANKI_DECK_NAME/$projectTitle"
        }
    }

    private fun writeFileToMediaStore(
        resolver: android.content.ContentResolver,
        collection: Uri,
        relativePath: String,
        displayName: String,
        sourceFile: File
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val itemUri = resolver.insert(collection, values) ?: return false
        return try {
            resolver.openOutputStream(itemUri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: error("Failed to open MediaStore output stream.")
            val done = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, done, null, null)
            true
        } catch (_: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            false
        }
    }

    private fun sanitizeFileSegment(raw: String): String {
        return raw.trim()
            .replace(Regex("[^a-zA-Z0-9._-]+"), "_")
            .trim('_')
            .take(40)
    }

    companion object {
        const val ANKI_PERMISSION = "com.ichi2.anki.permission.READ_WRITE_DATABASE"
        const val ANKI_AUTHORITY = "com.ichi2.anki.flashcards"
        const val ANKI_DECK_NAME = "Occluder Droid"
        private const val MODEL_NAME = "OccluDeck Occlusion"
        private const val FIELD_SEPARATOR = "\u001f"

        private val DECKS_URI: Uri = Uri.parse("content://$ANKI_AUTHORITY/decks")
        private val MODELS_URI: Uri = Uri.parse("content://$ANKI_AUTHORITY/models")
        private val NOTES_URI: Uri = Uri.parse("content://$ANKI_AUTHORITY/notes")
        private val MEDIA_URI: Uri = Uri.parse("content://$ANKI_AUTHORITY/media")
    }
}
