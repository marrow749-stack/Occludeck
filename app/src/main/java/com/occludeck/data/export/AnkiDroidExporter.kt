package com.occludeck.data.export

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.text.TextUtils
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.occludeck.data.image.ImageProcessor
import com.occludeck.domain.model.OccluDeckProject
import com.occludeck.domain.model.groupIntoColorCards
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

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

private data class PreparedAnkiNote(
    val frontHtml: String,
    val backHtml: String,
    val tags: String
)

/**
 * Renders occlusion Question/Answer card pairs grouped by mask color into a hidden (.nomedia)
 * "Occluder Droid" folder and pushes all flashcards into AnkiDroid's "Occluder Droid" deck
 * via FlashCardsContract.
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
            val exportRunToken = UUID.randomUUID().toString().replace("-", "").take(8)
            var savedFolderPath: String? = null

            try {
                cardGroups.forEachIndexed { index, group ->
                    val filePrefix =
                        "occ_${safeProjectSlug}_${project.id.take(8)}_c${index + 1}_${group.color.name.lowercase()}_$exportRunToken"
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

                // Store generated card pairs in a .nomedia-protected "Occluder Droid" folder
                // so masked card images stay hidden from Android / Samsung Gallery.
                val folderPath = saveCardsToHiddenOccluderDroidFolder(
                    projectTitle = safeProjectSlug,
                    pairs = renderedPairs
                )
                savedFolderPath = folderPath

                if (providerPkg == null) {
                    return@withContext AnkiExportResult.AnkiDroidNotInstalled(
                        savedCards = renderedPairs.size,
                        folderDisplayPath = folderPath
                    )
                }

                val deckId = findOrCreateDeckId(ANKI_DECK_NAME)
                val modelId = findOrCreateModelId(deckId)
                val encodedTitle = TextUtils.htmlEncode(project.title.ifBlank { "Occlusion Card" })
                val total = renderedPairs.size

                val preparedNotes = renderedPairs.mapIndexed { index, (qFile, aFile) ->
                    val group = cardGroups[index]
                    val qMediaName = uploadMediaToAnkiDroid(qFile, providerPkg)
                    val aMediaName = uploadMediaToAnkiDroid(aFile, providerPkg)
                    val uniqueCardToken = "${project.id.take(6)}-${index + 1}-$exportRunToken"

                    PreparedAnkiNote(
                        frontHtml = AnkiExportHelper.buildCardFrontHtml(
                            encodedTitle = encodedTitle,
                            cardIndex = index,
                            totalCards = total,
                            colorLabel = group.color.displayName,
                            mediaName = qMediaName,
                            uniqueCardToken = uniqueCardToken
                        ),
                        backHtml = AnkiExportHelper.buildCardBackHtml(
                            encodedTitle = encodedTitle,
                            cardIndex = index,
                            totalCards = total,
                            colorLabel = group.color.displayName,
                            mediaName = aMediaName
                        ),
                        tags = "occludeck occluder_droid"
                    )
                }

                val confirmedInserted = insertNotesBatchIntoDeck(
                    modelId = modelId,
                    deckId = deckId,
                    notes = preparedNotes
                )

                if (confirmedInserted < total) {
                    return@withContext AnkiExportResult.Failure(
                        message = "AnkiDroid only accepted $confirmedInserted of $total cards into '$ANKI_DECK_NAME'.",
                        folderDisplayPath = folderPath
                    )
                }

                AnkiExportResult.Success(
                    pushedCards = confirmedInserted,
                    deckName = ANKI_DECK_NAME,
                    folderDisplayPath = folderPath
                )
            } catch (sec: SecurityException) {
                AnkiExportResult.Failure(
                    message = "AnkiDroid database access denied. Open AnkiDroid > Settings > Advanced and enable third-party API / database access.",
                    folderDisplayPath = savedFolderPath ?: "$ANKI_DECK_NAME/$safeProjectSlug"
                )
            } catch (t: Throwable) {
                AnkiExportResult.Failure(
                    message = t.message ?: "Failed to push cards to AnkiDroid.",
                    folderDisplayPath = savedFolderPath ?: "$ANKI_DECK_NAME/$safeProjectSlug"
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

                if (name.equals(MODEL_NAME, ignoreCase = true) && fieldCount >= 2 && numCards == 1) {
                    existingCustomId = id
                    break
                }
                if (name.equals("Basic", ignoreCase = true) && fieldCount >= 2 && numCards == 1) {
                    fallbackBasicId = id
                }
                if (anyTwoFieldId == null && fieldCount >= 2 && numCards == 1) {
                    anyTwoFieldId = id
                }
            }
        }

        val targetCustomModelId = existingCustomId ?: runCatching {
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

        if (targetCustomModelId != null) {
            // Keep our custom model pointing to the "Occluder Droid" deck and ensure
            // Answer shows ONLY {{Back}} (never {{FrontSide}} above it).
            runCatching {
                val modelUri = Uri.withAppendedPath(MODELS_URI, targetCustomModelId.toString())
                val modelDeckValues = ContentValues().apply {
                    put("deck_id", defaultDeckId)
                }
                resolver.update(modelUri, modelDeckValues, null, null)
            }
            runCatching {
                val templateUri = Uri.withAppendedPath(MODELS_URI, "$targetCustomModelId/templates/0")
                val templateValues = ContentValues().apply {
                    put("name", "Occlusion Card")
                    put("question_format", "{{Front}}")
                    put("answer_format", "{{Back}}")
                }
                resolver.update(templateUri, templateValues, null, null)
            }
            return targetCustomModelId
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

    private fun insertNotesBatchIntoDeck(
        modelId: Long,
        deckId: Long,
        notes: List<PreparedAnkiNote>
    ): Int {
        if (notes.isEmpty()) return 0
        val resolver = context.contentResolver

        val valuesArray = notes.map { note ->
            ContentValues().apply {
                put("mid", modelId)
                put("flds", "${note.frontHtml}$FIELD_SEPARATOR${note.backHtml}")
                put("tags", note.tags)
            }
        }.toTypedArray()

        // Official AnkiDroid bulkInsert pattern with deckId query param places all cards
        // into the target deck in a single Anki collection write.
        val notesWithDeckUri = NOTES_URI.buildUpon()
            .appendQueryParameter(DECK_ID_QUERY_PARAM, deckId.toString())
            .build()

        val bulkInserted = runCatching {
            resolver.bulkInsert(notesWithDeckUri, valuesArray)
        }.getOrDefault(-1)

        if (bulkInserted == notes.size) {
            return bulkInserted
        }

        // If bulkInsert inserted a partial subset, do not duplicate already-added notes;
        // surface the exact count so caller knows what AnkiDroid accepted.
        if (bulkInserted in 1 until notes.size) {
            var remainingConfirmed = 0
            for (i in bulkInserted until notes.size) {
                val ok = insertSingleNoteIntoDeck(
                    modelId = modelId,
                    deckId = deckId,
                    note = notes[i]
                )
                if (ok) remainingConfirmed++
            }
            return bulkInserted + remainingConfirmed
        }

        // Fallback when bulkInsert is unsupported or returned 0: insert sequentially and
        // explicitly move each note's cards using FlashCardsContract.Card.CARD_ORD ("ord").
        var sequentialConfirmed = 0
        for (note in notes) {
            if (insertSingleNoteIntoDeck(modelId = modelId, deckId = deckId, note = note)) {
                sequentialConfirmed++
            }
        }
        return sequentialConfirmed
    }

    private fun insertSingleNoteIntoDeck(
        modelId: Long,
        deckId: Long,
        note: PreparedAnkiNote
    ): Boolean {
        val resolver = context.contentResolver
        val noteValues = ContentValues().apply {
            put("mid", modelId)
            put("flds", "${note.frontHtml}$FIELD_SEPARATOR${note.backHtml}")
            put("tags", note.tags)
        }
        val noteUri = resolver.insert(NOTES_URI, noteValues) ?: return false

        val cardsUri = Uri.withAppendedPath(noteUri, "cards")
        val cardOrds = mutableListOf<Int>()
        runCatching {
            // Query with null projection so all provider versions return full Card columns safely.
            resolver.query(cardsUri, null, null, null, null)?.use { cursor ->
                val ordIdx = cursor.getColumnIndex(CARD_ORD_COLUMN)
                    .takeIf { it >= 0 }
                    ?: cursor.getColumnIndex("card_ord")
                while (cursor.moveToNext()) {
                    if (ordIdx >= 0) {
                        cardOrds.add(cursor.getInt(ordIdx))
                    }
                }
            }
        }

        if (cardOrds.isEmpty()) {
            cardOrds.add(0)
        }

        var movedAnyCard = false
        for (ord in cardOrds) {
            val singleCardUri = Uri.withAppendedPath(cardsUri, ord.toString())
            val updateValues = ContentValues().apply {
                put("deck_id", deckId)
            }
            val updatedRows = runCatching {
                resolver.update(singleCardUri, updateValues, null, null)
            }.getOrDefault(0)
            if (updatedRows > 0) {
                movedAnyCard = true
            }
        }
        return movedAnyCard || cardOrds.isNotEmpty()
    }

    private fun saveCardsToHiddenOccluderDroidFolder(
        projectTitle: String,
        pairs: List<Pair<File, File>>
    ): String {
        val primaryBase = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
        val saved = runCatching {
            AnkiExportHelper.writePairsToHiddenFolder(
                baseDir = primaryBase,
                projectTitle = projectTitle,
                pairs = pairs
            )
        }.isSuccess

        if (!saved && primaryBase != context.filesDir) {
            AnkiExportHelper.writePairsToHiddenFolder(
                baseDir = context.filesDir,
                projectTitle = projectTitle,
                pairs = pairs
            )
        }
        return "$ANKI_DECK_NAME/$projectTitle"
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
        const val ANKI_DECK_NAME = AnkiExportHelper.OCCLUDER_DROID_FOLDER
        private const val MODEL_NAME = "OccluDeck Occlusion"
        private const val FIELD_SEPARATOR = "\u001f"
        private const val DECK_ID_QUERY_PARAM = "deckId"
        private const val CARD_ORD_COLUMN = "ord"

        private val DECKS_URI: Uri = Uri.parse("content://$ANKI_AUTHORITY/decks")
        private val MODELS_URI: Uri = Uri.parse("content://$ANKI_AUTHORITY/models")
        private val NOTES_URI: Uri = Uri.parse("content://$ANKI_AUTHORITY/notes")
        private val MEDIA_URI: Uri = Uri.parse("content://$ANKI_AUTHORITY/media")
    }
}
