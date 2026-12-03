package com.occludeck.data.storage

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import com.occludeck.data.export.AnkiExportHelper
import com.occludeck.data.image.ImageProcessor
import com.occludeck.domain.model.ColorCardMetadata
import com.occludeck.domain.model.MaskColor
import com.occludeck.domain.model.OccluDeckProject
import com.occludeck.domain.model.OcclusionMask
import com.occludeck.domain.model.SelectedImageInfo
import com.occludeck.geometry.Rect2D
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Local JSON-backed repository storing each project and its untouched original image
 * inside app-private storage (filesDir/projects/<projectId>/).
 */
class LocalProjectRepository(
    context: Context,
    private val imageProcessor: ImageProcessor
) {
    private val appContext = context.applicationContext
    private val projectsRootDir = File(appContext.filesDir, "projects")
    private val projectPrefs = appContext.getSharedPreferences(PROJECT_PREFS_NAME, Context.MODE_PRIVATE)
    private val autoNameLock = Any()

    suspend fun loadAllProjects(): List<OccluDeckProject> = withContext(Dispatchers.IO) {
        if (!projectsRootDir.exists()) return@withContext emptyList()
        val dirs = projectsRootDir.listFiles { file -> file.isDirectory } ?: return@withContext emptyList()
        dirs.mapNotNull { dir ->
            val jsonFile = File(dir, PROJECT_FILE_NAME)
            if (jsonFile.exists()) {
                runCatching { parseProject(jsonFile.readText(Charsets.UTF_8)) }.getOrNull()
            } else {
                null
            }
        }.sortedByDescending { it.updatedAtEpochMs }
    }

    suspend fun loadProject(projectId: String): OccluDeckProject? = withContext(Dispatchers.IO) {
        val jsonFile = File(projectDir(projectId), PROJECT_FILE_NAME)
        if (!jsonFile.exists()) return@withContext null
        runCatching { parseProject(jsonFile.readText(Charsets.UTF_8)) }.getOrNull()
    }

    suspend fun createProjectFromSelection(
        selectedImage: SelectedImageInfo,
        titleOverride: String? = null
    ): OccluDeckProject = withContext(Dispatchers.IO) {
        val projectId = UUID.randomUUID().toString()
        val dir = projectDir(projectId)
        val copied = imageProcessor.copyOriginalImageToProjectDir(
            uri = Uri.parse(selectedImage.uriString),
            projectDir = dir,
            originalFileName = selectedImage.fileName
        )

        val now = System.currentTimeMillis()
        val defaultTitle = titleOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: allocateNextAutoOcclusionTitle()

        val project = OccluDeckProject(
            id = projectId,
            title = defaultTitle,
            imageFileName = selectedImage.fileName,
            localImagePath = copied.localImagePath,
            originalWidth = copied.width,
            originalHeight = copied.height,
            masks = emptyList(),
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            sourceType = OccluDeckProject.SOURCE_GALLERY,
            lastPushedAtEpochMs = null,
            untouchedImagePath = copied.localImagePath,
            untouchedWidth = copied.width,
            untouchedHeight = copied.height,
            appliedCropRect = null
        )
        writeProjectAtomically(project)
        project
    }

    suspend fun createProjectFromImageFile(
        sourceImageFile: File,
        title: String,
        imageFileName: String,
        masks: List<OcclusionMask>,
        sourceType: String = OccluDeckProject.SOURCE_OVERLAY,
        lastPushedAtEpochMs: Long? = null,
        untouchedSourceFile: File? = null,
        appliedCropRect: Rect2D? = null,
        frontQuestion: String = "",
        extraContent: String = "",
        extraImagePaths: List<String> = emptyList(),
        colorCardMetadata: Map<MaskColor, ColorCardMetadata> = emptyMap(),
        tags: List<String> = emptyList()
    ): OccluDeckProject = withContext(Dispatchers.IO) {
        val projectId = UUID.randomUUID().toString()
        val dir = projectDir(projectId)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val ext = sourceImageFile.extension.lowercase().ifBlank { "png" }
        val targetFile = File(dir, "source_image.$ext")
        sourceImageFile.copyTo(targetFile, overwrite = true)

        val dims = imageProcessor.readLocalImageDimensions(targetFile.absolutePath)
            ?: error("Unable to read saved image dimensions.")

        var persistedUntouchedPath = targetFile.absolutePath
        var persistedUntouchedW = dims.width
        var persistedUntouchedH = dims.height
        if (untouchedSourceFile != null &&
            untouchedSourceFile.exists() &&
            untouchedSourceFile.absolutePath != sourceImageFile.absolutePath
        ) {
            val untouchedExt = untouchedSourceFile.extension.lowercase().ifBlank { "png" }
            val untouchedTarget = File(dir, "source_untouched.$untouchedExt")
            untouchedSourceFile.copyTo(untouchedTarget, overwrite = true)
            val untouchedDims = imageProcessor.readLocalImageDimensions(untouchedTarget.absolutePath)
            if (untouchedDims != null) {
                persistedUntouchedPath = untouchedTarget.absolutePath
                persistedUntouchedW = untouchedDims.width
                persistedUntouchedH = untouchedDims.height
            }
        }

        val now = System.currentTimeMillis()
        val cleanTitle = title.trim().ifEmpty { allocateNextAutoOcclusionTitle() }

        val project = OccluDeckProject(
            id = projectId,
            title = cleanTitle,
            imageFileName = imageFileName,
            localImagePath = targetFile.absolutePath,
            originalWidth = dims.width,
            originalHeight = dims.height,
            masks = masks,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            sourceType = sourceType,
            lastPushedAtEpochMs = lastPushedAtEpochMs,
            untouchedImagePath = persistedUntouchedPath,
            untouchedWidth = persistedUntouchedW,
            untouchedHeight = persistedUntouchedH,
            appliedCropRect = appliedCropRect,
            frontQuestion = frontQuestion,
            extraContent = extraContent,
            extraImagePaths = extraImagePaths,
            colorCardMetadata = colorCardMetadata.filterValues { it.hasAnyMetadata },
            tags = tags
        )
        writeProjectAtomically(project)
        project
    }

    suspend fun copyExtraImageToProject(projectId: String, uri: Uri): String = withContext(Dispatchers.IO) {
        val extraDir = File(projectDir(projectId), EXTRA_IMAGES_DIR)
        if (!extraDir.exists()) {
            extraDir.mkdirs()
        }
        val mime = appContext.contentResolver.getType(uri)
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.lowercase()
            ?.takeIf { it in setOf("png", "jpg", "jpeg", "webp") }
            ?: "jpg"
        val target = File(extraDir, "extra_${UUID.randomUUID().toString().take(8)}.$ext")
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output, bufferSize = 16 * 1024)
            }
        } ?: error("Unable to read selected extra image.")
        target.absolutePath
    }

    suspend fun deleteExtraImageFile(path: String): Unit = withContext(Dispatchers.IO) {
        val file = File(path)
        if (file.exists() && file.parentFile?.name == EXTRA_IMAGES_DIR) {
            runCatching { file.delete() }
        }
    }

    suspend fun saveProject(project: OccluDeckProject): OccluDeckProject = withContext(Dispatchers.IO) {
        val updated = project.copy(updatedAtEpochMs = System.currentTimeMillis())
        writeProjectAtomically(updated)
        updated
    }

    suspend fun deleteProject(projectId: String): Unit = withContext(Dispatchers.IO) {
        val dir = projectDir(projectId)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    private fun writeProjectAtomically(project: OccluDeckProject) {
        val dir = projectDir(project.id)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val target = File(dir, PROJECT_FILE_NAME)
        val temp = File(dir, "$PROJECT_FILE_NAME.tmp")
        val serialized = serializeProject(project).toString(2)
        temp.writeText(serialized, Charsets.UTF_8)
        if (target.exists()) {
            target.delete()
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }

    private fun projectDir(projectId: String): File = File(projectsRootDir, projectId)

    fun peekNextAutoOcclusionTitle(): String = synchronized(autoNameLock) {
        val lastNumber = projectPrefs.getInt(KEY_LAST_AUTO_OCCLUSION_NUMBER, 0)
        val nextNum = AnkiExportHelper.computeNextAutoOcclusionNumber(
            existingTitles = readExistingTitlesSync(),
            lastPersistedNumber = lastNumber
        )
        AnkiExportHelper.formatAutoOcclusionTitle(nextNum)
    }

    suspend fun nextAutoOcclusionTitle(): String = withContext(Dispatchers.IO) {
        allocateNextAutoOcclusionTitle()
    }

    private fun allocateNextAutoOcclusionTitle(): String = synchronized(autoNameLock) {
        val lastNumber = projectPrefs.getInt(KEY_LAST_AUTO_OCCLUSION_NUMBER, 0)
        val nextNum = AnkiExportHelper.computeNextAutoOcclusionNumber(
            existingTitles = readExistingTitlesSync(),
            lastPersistedNumber = lastNumber
        )
        projectPrefs.edit().putInt(KEY_LAST_AUTO_OCCLUSION_NUMBER, nextNum).apply()
        AnkiExportHelper.formatAutoOcclusionTitle(nextNum)
    }

    private fun readExistingTitlesSync(): List<String> {
        if (!projectsRootDir.exists()) return emptyList()
        val dirs = projectsRootDir.listFiles { file -> file.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val jsonFile = File(dir, PROJECT_FILE_NAME)
            if (jsonFile.exists()) {
                runCatching {
                    JSONObject(jsonFile.readText(Charsets.UTF_8)).optString("title")
                }.getOrNull()
            } else {
                null
            }
        }
    }

    private fun serializeProject(project: OccluDeckProject): JSONObject {
        val masksArray = JSONArray()
        for (mask in project.masks) {
            masksArray.put(
                JSONObject().apply {
                    put("id", mask.id)
                    put("left", mask.left.toDouble())
                    put("top", mask.top.toDouble())
                    put("right", mask.right.toDouble())
                    put("bottom", mask.bottom.toDouble())
                    put("color", mask.color.name)
                }
            )
        }
        return JSONObject().apply {
            put("id", project.id)
            put("title", project.title)
            put("imageFileName", project.imageFileName)
            put("localImagePath", project.localImagePath)
            put("originalWidth", project.originalWidth)
            put("originalHeight", project.originalHeight)
            put("masks", masksArray)
            put("createdAtEpochMs", project.createdAtEpochMs)
            put("updatedAtEpochMs", project.updatedAtEpochMs)
            put("sourceType", project.sourceType)
            if (project.lastPushedAtEpochMs != null) {
                put("lastPushedAtEpochMs", project.lastPushedAtEpochMs)
            }
            if (!project.untouchedImagePath.isNullOrBlank()) {
                put("untouchedImagePath", project.untouchedImagePath)
                put("untouchedWidth", project.effectiveUntouchedWidth)
                put("untouchedHeight", project.effectiveUntouchedHeight)
            }
            val crop = project.appliedCropRect
            if (crop != null) {
                put(
                    "appliedCropRect",
                    JSONObject().apply {
                        put("left", crop.left.toDouble())
                        put("top", crop.top.toDouble())
                        put("right", crop.right.toDouble())
                        put("bottom", crop.bottom.toDouble())
                    }
                )
            }
            if (project.frontQuestion.isNotEmpty()) {
                put("frontQuestion", project.frontQuestion)
            }
            if (project.extraContent.isNotEmpty()) {
                put("extraContent", project.extraContent)
            }
            if (project.extraImagePaths.isNotEmpty()) {
                put("extraImagePaths", JSONArray(project.extraImagePaths))
            }
            val nonEmptyColorMeta = project.colorCardMetadata.filterValues { it.hasAnyMetadata }
            if (nonEmptyColorMeta.isNotEmpty()) {
                val colorMetaJson = JSONObject()
                for ((color, meta) in nonEmptyColorMeta) {
                    colorMetaJson.put(
                        color.name,
                        JSONObject().apply {
                            if (meta.frontQuestion.isNotEmpty()) {
                                put("frontQuestion", meta.frontQuestion)
                            }
                            if (meta.extraContent.isNotEmpty()) {
                                put("extraContent", meta.extraContent)
                            }
                            if (meta.extraImagePaths.isNotEmpty()) {
                                put("extraImagePaths", JSONArray(meta.extraImagePaths))
                            }
                        }
                    )
                }
                put("colorCardMetadata", colorMetaJson)
            }
            if (project.tags.isNotEmpty()) {
                put("tags", JSONArray(project.tags))
            }
        }
    }

    private fun parseProject(rawJson: String): OccluDeckProject {
        val json = JSONObject(rawJson)
        val masksArray = json.optJSONArray("masks") ?: JSONArray()
        val masks = buildList(masksArray.length()) {
            for (i in 0 until masksArray.length()) {
                val obj = masksArray.getJSONObject(i)
                add(
                    OcclusionMask(
                        id = obj.getString("id"),
                        left = obj.getDouble("left").toFloat(),
                        top = obj.getDouble("top").toFloat(),
                        right = obj.getDouble("right").toFloat(),
                        bottom = obj.getDouble("bottom").toFloat(),
                        color = MaskColor.fromNameOrDefault(obj.optString("color"))
                    )
                )
            }
        }
        val pushedAt = if (json.has("lastPushedAtEpochMs") && !json.isNull("lastPushedAtEpochMs")) {
            json.optLong("lastPushedAtEpochMs", -1L).takeIf { it > 0L }
        } else {
            null
        }
        val origW = json.getInt("originalWidth")
        val origH = json.getInt("originalHeight")
        val localPath = json.getString("localImagePath")
        val untouchedPath = json.optString("untouchedImagePath").takeIf { it.isNotBlank() } ?: localPath
        val untouchedW = json.optInt("untouchedWidth", origW).takeIf { it > 0 } ?: origW
        val untouchedH = json.optInt("untouchedHeight", origH).takeIf { it > 0 } ?: origH
        val cropJson = json.optJSONObject("appliedCropRect")
        val appliedCrop = if (cropJson != null) {
            Rect2D(
                left = cropJson.getDouble("left").toFloat(),
                top = cropJson.getDouble("top").toFloat(),
                right = cropJson.getDouble("right").toFloat(),
                bottom = cropJson.getDouble("bottom").toFloat()
            )
        } else {
            null
        }
        val extraImagesJson = json.optJSONArray("extraImagePaths")
        val extraImagePaths = if (extraImagesJson != null) {
            buildList(extraImagesJson.length()) {
                for (i in 0 until extraImagesJson.length()) {
                    val p = extraImagesJson.optString(i)
                    if (p.isNotBlank()) add(p)
                }
            }
        } else {
            emptyList()
        }
        val tagsJson = json.optJSONArray("tags")
        val tags = if (tagsJson != null) {
            buildList(tagsJson.length()) {
                for (i in 0 until tagsJson.length()) {
                    val t = tagsJson.optString(i)
                    if (t.isNotBlank()) add(t)
                }
            }
        } else {
            emptyList()
        }
        val colorMetaObj = json.optJSONObject("colorCardMetadata")
        val colorCardMetadata = if (colorMetaObj != null) {
            buildMap<MaskColor, ColorCardMetadata> {
                val keys = colorMetaObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val color = MaskColor.entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
                        ?: continue
                    val entry = colorMetaObj.optJSONObject(key) ?: continue
                    val colorExtraImagesJson = entry.optJSONArray("extraImagePaths")
                    val colorExtraPaths = if (colorExtraImagesJson != null) {
                        buildList(colorExtraImagesJson.length()) {
                            for (i in 0 until colorExtraImagesJson.length()) {
                                val p = colorExtraImagesJson.optString(i)
                                if (p.isNotBlank()) add(p)
                            }
                        }
                    } else {
                        emptyList()
                    }
                    val meta = ColorCardMetadata(
                        frontQuestion = entry.optString("frontQuestion", ""),
                        extraContent = entry.optString("extraContent", ""),
                        extraImagePaths = colorExtraPaths
                    )
                    if (meta.hasAnyMetadata) {
                        put(color, meta)
                    }
                }
            }
        } else {
            emptyMap()
        }
        return OccluDeckProject(
            id = json.getString("id"),
            title = json.getString("title"),
            imageFileName = json.getString("imageFileName"),
            localImagePath = localPath,
            originalWidth = origW,
            originalHeight = origH,
            masks = masks,
            createdAtEpochMs = json.getLong("createdAtEpochMs"),
            updatedAtEpochMs = json.getLong("updatedAtEpochMs"),
            sourceType = json.optString("sourceType", OccluDeckProject.SOURCE_GALLERY),
            lastPushedAtEpochMs = pushedAt,
            untouchedImagePath = untouchedPath,
            untouchedWidth = untouchedW,
            untouchedHeight = untouchedH,
            appliedCropRect = appliedCrop,
            frontQuestion = json.optString("frontQuestion", ""),
            extraContent = json.optString("extraContent", ""),
            extraImagePaths = extraImagePaths,
            colorCardMetadata = colorCardMetadata,
            tags = tags
        )
    }

    companion object {
        private const val PROJECT_FILE_NAME = "project.json"
        private const val EXTRA_IMAGES_DIR = "extra_images"
        private const val PROJECT_PREFS_NAME = "occludeck_project_prefs"
        private const val KEY_LAST_AUTO_OCCLUSION_NUMBER = "last_auto_occlusion_number"
    }
}
