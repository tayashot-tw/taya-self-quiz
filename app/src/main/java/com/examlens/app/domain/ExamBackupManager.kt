package com.examlens.app.domain

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.examlens.app.data.model.ExamSourceType
import com.examlens.app.data.model.QuestionDraft
import com.examlens.app.data.model.QuestionType
import com.examlens.app.data.model.WrongRecordEntity
import com.examlens.app.data.repository.ExamRepository
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupExportSummary(
    val file: File,
    val examCount: Int,
    val questionCount: Int,
    val imageCount: Int,
    val wrongRecordCount: Int
)

data class BackupImportSummary(
    val examCount: Int,
    val questionCount: Int,
    val imageCount: Int,
    val wrongRecordCount: Int
)

/**
 * Memory-safe, lossless full backup exporter & importer for TayaSelfQuiz.
 *
 * - Exports a streaming `.zip` archive (`backup.json` + deduplicated `images/...jpg`) containing all
 *   exams, questions, wrong-book records, `sourceRawText`, and ALL original / cropped question images.
 * - Imports BOTH `.zip` archives (Android full backups) AND `.json` backups (PWA web backups,
 *   including base64 `sourceImages` DataURLs converted cleanly back into local JPEG files).
 */
class ExamBackupManager(
    private val context: Context,
    private val repository: ExamRepository,
    private val gson: Gson = Gson()
) {

    suspend fun exportFullBackupZip(
        selectedExamIds: Set<Long>? = null,
        includeWrongRecords: Boolean = true
    ): BackupExportSummary = withContext(Dispatchers.IO) {
        val allExams = repository.getAllExams()
        val exams = if (selectedExamIds != null) {
            allExams.filter { it.id in selectedExamIds }
        } else {
            allExams
        }
        val examIdSet = exams.map { it.id }.toSet()
        val questions = repository.getAllQuestions().filter { it.examId in examIdSet }
        val wrongRecords = if (includeWrongRecords) repository.getAllWrongRecords() else emptyList()

        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val dateTag = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
        val fileName = if (exams.size == 1 && !includeWrongRecords) {
            val safeTitle = exams.first().title
                .replace(Regex("""[\\/:*?"<>|\s]+"""), "_")
                .trim('_')
                .take(28)
                .ifBlank { "題庫" }
            "${safeTitle}_備份_${dateTag}.zip"
        } else {
            "SelfQuiz_Backup_${dateTag}.zip"
        }
        val outFile = File(exportsDir, fileName)

        // Deduplicate all referenced source image files across questions & wrong records
        val pathToEntryName = linkedMapOf<String, String>()
        var cropCounter = 0
        var pageCounter = 0

        fun registerImagePaths(paths: List<String>): List<String> {
            val entries = mutableListOf<String>()
            for (rawPath in paths) {
                if (rawPath.isBlank()) continue
                val existingEntry = pathToEntryName[rawPath]
                if (existingEntry != null) {
                    entries.add(existingEntry)
                    continue
                }
                val file = File(rawPath)
                if (!file.exists() || !file.isFile || file.length() <= 0L) continue
                val ext = file.extension.lowercase().takeIf { it in setOf("jpg", "jpeg", "png", "webp") } ?: "jpg"
                val entryName = if (QuestionCropper.isCroppedFile(rawPath)) {
                    cropCounter++
                    "images/${QuestionCropper.CROP_FILE_PREFIX}${cropCounter}.$ext"
                } else {
                    pageCounter++
                    "images/page_${pageCounter}.$ext"
                }
                pathToEntryName[rawPath] = entryName
                entries.add(entryName)
            }
            return entries
        }

        val root = JsonObject().apply {
            addProperty("app", "TayaSelfQuiz")
            addProperty("format", "zip_v1")
            addProperty("version", "1.8.1")
            addProperty("includesImages", true)
            addProperty("exportedAt", System.currentTimeMillis())

            val examArr = JsonArray()
            exams.forEach { ex ->
                examArr.add(JsonObject().apply {
                    addProperty("id", ex.id)
                    addProperty("title", ex.title)
                    addProperty("subject", ex.subject)
                    addProperty("sourceType", ex.sourceType.name)
                    addProperty("createdAt", ex.createdAt)
                    addProperty("timeLimitMinutes", ex.timeLimitMinutes)
                })
            }
            add("exams", examArr)

            val qArr = JsonArray()
            questions.sortedWith(compareBy({ it.examId }, { it.orderIndex }, { it.id })).forEach { q ->
                val imgEntries = registerImagePaths(repository.decodeList(q.sourceImagePathsJson))
                qArr.add(JsonObject().apply {
                    addProperty("examId", q.examId)
                    addProperty("orderIndex", q.orderIndex)
                    q.originKey?.let { addProperty("originKey", it) }
                    q.optionOrder?.let { addProperty("optionOrder", it) }
                    addProperty("type", q.type.name)
                    addProperty("prompt", q.prompt)
                    add("options", gson.toJsonTree(repository.decodeList(q.optionsJson)))
                    addProperty("correctAnswer", q.correctAnswer)
                    add("keywords", gson.toJsonTree(repository.decodeList(q.keywordsJson)))
                    addProperty("explanation", q.explanation)
                    add("sourceImageEntries", gson.toJsonTree(imgEntries))
                    if (q.sourceRawText.isNotBlank()) {
                        addProperty("sourceRawText", q.sourceRawText)
                    }
                })
            }
            add("questions", qArr)

            val wrongArr = JsonArray()
            wrongRecords.forEach { wr ->
                val imgEntries = registerImagePaths(repository.decodeList(wr.sourceImagePathsJson))
                wrongArr.add(JsonObject().apply {
                    addProperty("fingerprint", wr.fingerprint)
                    addProperty("questionType", wr.questionType.name)
                    addProperty("prompt", wr.prompt)
                    add("options", gson.toJsonTree(repository.decodeList(wr.optionsJson)))
                    addProperty("correctAnswer", wr.correctAnswer)
                    add("keywords", gson.toJsonTree(repository.decodeList(wr.keywordsJson)))
                    addProperty("explanation", wr.explanation)
                    addProperty("lastUserAnswer", wr.lastUserAnswer)
                    addProperty("sourceExamTitle", wr.sourceExamTitle)
                    addProperty("wrongCount", wr.wrongCount)
                    addProperty("lastWrongAt", wr.lastWrongAt)
                    addProperty("mastered", wr.mastered)
                    add("sourceImageEntries", gson.toJsonTree(imgEntries))
                    if (wr.sourceRawText.isNotBlank()) {
                        addProperty("sourceRawText", wr.sourceRawText)
                    }
                })
            }
            add("wrongRecords", wrongArr)
            addProperty("imageCount", pathToEntryName.size)
        }

        val jsonBytes = gson.toJson(root).toByteArray(Charsets.UTF_8)
        val buffer = ByteArray(16 * 1024)

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zos ->
            // 1. Write backup.json
            zos.putNextEntry(ZipEntry("backup.json"))
            zos.write(jsonBytes)
            zos.closeEntry()

            // 2. Stream every deduplicated original/cropped image file directly into zip
            for ((localPath, entryName) in pathToEntryName) {
                val srcFile = File(localPath)
                if (!srcFile.exists() || !srcFile.isFile) continue
                zos.putNextEntry(ZipEntry(entryName))
                FileInputStream(srcFile).use { fis ->
                    var len: Int
                    while (fis.read(buffer).also { len = it } > 0) {
                        zos.write(buffer, 0, len)
                    }
                }
                zos.closeEntry()
            }
        }

        BackupExportSummary(
            file = outFile,
            examCount = exams.size,
            questionCount = questions.size,
            imageCount = pathToEntryName.size,
            wrongRecordCount = wrongRecords.size
        )
    }

    suspend fun importBackupZip(uri: Uri): BackupImportSummary = withContext(Dispatchers.IO) {
        val restoreDir = File(context.filesDir, "exam_sources/restored_${System.currentTimeMillis()}").apply {
            mkdirs()
        }
        val entryNameToLocalPath = mutableMapOf<String, String>()
        var backupJsonText: String? = null
        val buffer = ByteArray(16 * 1024)

        context.contentResolver.openInputStream(uri)?.use { rawIn ->
            ZipInputStream(rawIn).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    if (!entry.isDirectory && !name.contains("..")) {
                        when {
                            name == "backup.json" || name.endsWith("/backup.json") -> {
                                val baos = ByteArrayOutputStream()
                                var len: Int
                                while (zis.read(buffer).also { len = it } > 0) {
                                    baos.write(buffer, 0, len)
                                }
                                backupJsonText = baos.toString(Charsets.UTF_8.name())
                            }
                            name.startsWith("images/") -> {
                                val safeName = File(name).name.replace(Regex("""[^A-Za-z0-9._\-]"""), "_")
                                if (safeName.isNotBlank()) {
                                    val destFile = File(restoreDir, safeName)
                                    FileOutputStream(destFile).use { fos ->
                                        var len: Int
                                        while (zis.read(buffer).also { len = it } > 0) {
                                            fos.write(buffer, 0, len)
                                        }
                                    }
                                    entryNameToLocalPath[name] = destFile.absolutePath
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: error("無法讀取備份壓縮檔，請確認檔案是否存在。")

        val jsonText = backupJsonText ?: error("這個壓縮檔不是有效的「手機刷題不求人」備份檔（找不到 backup.json）。")
        restoreFromBackupJsonObject(
            root = JsonParser.parseString(jsonText).asJsonObject,
            zipImageMap = entryNameToLocalPath,
            restoreDir = restoreDir
        )
    }

    suspend fun importBackupJson(jsonText: String): BackupImportSummary = withContext(Dispatchers.IO) {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }
            .getOrElse { error("無法解析 JSON 備份檔：格式不正確") }
        val restoreDir = File(context.filesDir, "exam_sources/restored_${System.currentTimeMillis()}").apply {
            mkdirs()
        }
        restoreFromBackupJsonObject(
            root = root,
            zipImageMap = emptyMap(),
            restoreDir = restoreDir
        )
    }

    private suspend fun restoreFromBackupJsonObject(
        root: JsonObject,
        zipImageMap: Map<String, String>,
        restoreDir: File
    ): BackupImportSummary {
        val examsArr = root.getAsJsonArray("exams") ?: error("無效的備份檔：缺少 exams 欄位")
        val qArr = root.getAsJsonArray("questions") ?: error("無效的備份檔：缺少 questions 欄位")

        // Cache for deduplicating PWA base64 DataURL images if importing a .json backup
        val dataUrlToLocalPath = mutableMapOf<String, String>()
        var decodedCropCount = 0
        var decodedPageCount = 0

        fun resolveImagesForJsonObject(obj: JsonObject): List<String> {
            val resolved = mutableListOf<String>()
            // 1. Zip entry names (from Android .zip backup)
            val entries = obj.getAsJsonArray("sourceImageEntries")
            if (entries != null) {
                for (el in entries) {
                    val entryName = el.takeIf { !it.isJsonNull }?.asString ?: continue
                    val localPath = zipImageMap[entryName]
                    if (localPath != null) resolved.add(localPath)
                }
            }
            // 2. Embedded DataURL images (from PWA web .json backup!)
            val webImages = obj.getAsJsonArray("sourceImages")
            if (webImages != null) {
                for (el in webImages) {
                    if (el.isJsonNull) continue
                    val (isCrop, dataUrl) = if (el.isJsonObject) {
                        val imgObj = el.asJsonObject
                        val crop = imgObj.get("isCrop")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                        val url = imgObj.get("dataUrl")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                        crop to url
                    } else if (el.isJsonPrimitive) {
                        false to el.asString
                    } else {
                        continue
                    }
                    if (dataUrl.isBlank()) continue
                    val cached = dataUrlToLocalPath[dataUrl]
                    if (cached != null) {
                        resolved.add(cached)
                        continue
                    }
                    val savedPath = decodeDataUrlToFile(
                        dataUrl = dataUrl,
                        restoreDir = restoreDir,
                        isCrop = isCrop,
                        index = if (isCrop) ++decodedCropCount else ++decodedPageCount
                    )
                    if (savedPath != null) {
                        dataUrlToLocalPath[dataUrl] = savedPath
                        resolved.add(savedPath)
                    }
                }
            }
            return resolved
        }

        // Scope links to this restore only. A partial backup must never target an existing bank.
        val restoredKeys = mutableMapOf<String, String>()
        val questionsByExam = mutableMapOf<Long, MutableList<Pair<Int, QuestionDraft>>>()
        for (el in qArr) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val examId = obj.get("examId")?.takeIf { !it.isJsonNull }?.asLong ?: continue
            val orderIndex = obj.get("orderIndex")?.takeIf { !it.isJsonNull }?.asInt ?: 0
            val type = QuestionType.fromString(obj.get("type")?.takeIf { !it.isJsonNull }?.asString)
            val prompt = obj.get("prompt")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (prompt.isBlank()) continue

            val opts = obj.getAsJsonArray("options")
                ?.mapNotNull { it.takeIf { !it.isJsonNull }?.asString } ?: emptyList()
            val kws = obj.getAsJsonArray("keywords")
                ?.mapNotNull { it.takeIf { !it.isJsonNull }?.asString } ?: emptyList()
            val ans = obj.get("correctAnswer")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val exp = obj.get("explanation")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val rawText = obj.get("sourceRawText")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val imgPaths = resolveImagesForJsonObject(obj)

            questionsByExam.getOrPut(examId) { mutableListOf() }.add(
                orderIndex to QuestionDraft(
                    originKey = obj.get("originKey")?.takeUnless { it.isJsonNull }?.asString?.let { key ->
                        if (key.isBlank()) "" else restoredKeys.getOrPut(key) { java.util.UUID.randomUUID().toString() }
                    },
                    optionOrder = obj.get("optionOrder")?.takeUnless { it.isJsonNull }?.asString,
                    type = type,
                    prompt = prompt,
                    options = opts,
                    correctAnswer = ans,
                    keywords = kws,
                    explanation = exp,
                    sourceImagePaths = imgPaths,
                    sourceRawText = rawText
                )
            )
        }

        var importedExams = 0
        var importedQuestions = 0
        for (el in examsArr) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val oldId = obj.get("id")?.takeIf { !it.isJsonNull }?.asLong ?: continue
            val drafts = questionsByExam[oldId]?.sortedBy { it.first }?.map { it.second } ?: continue
            if (drafts.isEmpty()) continue
            val title = obj.get("title")?.takeIf { !it.isJsonNull }?.asString.orEmpty().ifBlank { "匯入題庫" }
            val subject = obj.get("subject")?.takeIf { !it.isJsonNull }?.asString.orEmpty().ifBlank { "一般科目" }
            val srcType = runCatching {
                ExamSourceType.valueOf(obj.get("sourceType")?.takeIf { !it.isJsonNull }?.asString.orEmpty())
            }.getOrDefault(ExamSourceType.SCANNED)
            val limit = obj.get("timeLimitMinutes")?.takeIf { !it.isJsonNull }?.asInt ?: 0
            repository.saveExamWithDrafts(title, subject, srcType, drafts, limit)
            importedExams++
            importedQuestions += drafts.size
        }

        // Also restore wrong records if present
        var importedWrongs = 0
        val wrongArr = root.getAsJsonArray("wrongRecords")
        if (wrongArr != null) {
            for (el in wrongArr) {
                if (!el.isJsonObject) continue
                val obj = el.asJsonObject
                val prompt = obj.get("prompt")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                if (prompt.isBlank()) continue
                val type = QuestionType.fromString(obj.get("questionType")?.takeIf { !it.isJsonNull }?.asString)
                val fp = obj.get("fingerprint")?.takeIf { !it.isJsonNull }?.asString
                    .orEmpty().ifBlank { ExamRepository.fingerprintOf(type, prompt) }
                val opts = obj.getAsJsonArray("options")
                    ?.mapNotNull { it.takeIf { !it.isJsonNull }?.asString } ?: emptyList()
                val kws = obj.getAsJsonArray("keywords")
                    ?.mapNotNull { it.takeIf { !it.isJsonNull }?.asString } ?: emptyList()
                val imgPaths = resolveImagesForJsonObject(obj)
                val record = WrongRecordEntity(
                    fingerprint = fp,
                    questionType = type,
                    prompt = prompt,
                    optionsJson = repository.encodeList(opts),
                    correctAnswer = obj.get("correctAnswer")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                    keywordsJson = repository.encodeList(kws),
                    explanation = obj.get("explanation")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                    lastUserAnswer = obj.get("lastUserAnswer")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                    sourceExamTitle = obj.get("sourceExamTitle")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                    wrongCount = obj.get("wrongCount")?.takeIf { !it.isJsonNull }?.asInt ?: 1,
                    lastWrongAt = obj.get("lastWrongAt")?.takeIf { !it.isJsonNull }?.asLong ?: System.currentTimeMillis(),
                    mastered = obj.get("mastered")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                    sourceImagePathsJson = repository.encodeList(imgPaths),
                    sourceRawText = obj.get("sourceRawText")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                )
                if (repository.restoreWrongRecordIfAbsent(record)) {
                    importedWrongs++
                }
            }
        }

        val totalRestoredImages = zipImageMap.size + dataUrlToLocalPath.size
        if (totalRestoredImages == 0) {
            restoreDir.delete()
        }

        return BackupImportSummary(
            examCount = importedExams,
            questionCount = importedQuestions,
            imageCount = totalRestoredImages,
            wrongRecordCount = importedWrongs
        )
    }

    private fun decodeDataUrlToFile(
        dataUrl: String,
        restoreDir: File,
        isCrop: Boolean,
        index: Int
    ): String? {
        return runCatching {
            val commaIdx = dataUrl.indexOf(',')
            val header = if (commaIdx > 0) dataUrl.substring(0, commaIdx).lowercase() else ""
            val base64Part = if (commaIdx > 0) dataUrl.substring(commaIdx + 1) else dataUrl
            val bytes = Base64.decode(base64Part, Base64.DEFAULT)
            if (bytes.isEmpty()) return null
            val ext = when {
                header.contains("image/png") -> "png"
                header.contains("image/webp") -> "webp"
                else -> "jpg"
            }
            val prefix = if (isCrop) QuestionCropper.CROP_FILE_PREFIX else "page_"
            val outFile = File(restoreDir, "${prefix}${index}.$ext")
            FileOutputStream(outFile).use { it.write(bytes) }
            outFile.absolutePath
        }.getOrNull()
    }
}
