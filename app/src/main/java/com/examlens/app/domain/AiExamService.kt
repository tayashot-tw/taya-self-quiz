package com.examlens.app.domain

import android.graphics.Bitmap
import android.util.Base64
import com.examlens.app.data.model.AiProvider
import com.examlens.app.data.model.AnswerSource
import com.examlens.app.data.model.QuestionDraft
import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.data.model.QuestionType
import com.examlens.app.data.prefs.AiSettings
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

data class AiGradeOutcome(
    val scoreRatio: Double,
    val isCorrect: Boolean,
    val feedback: String
)

class AiExamService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    private val gson = Gson()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun testConnection(settings: AiSettings): Result<String> = withContext(Dispatchers.IO) {
        if (!settings.isCloudEnabled) {
            return@withContext Result.failure(IllegalStateException("尚未設定 AI 模式或 API Key"))
        }
        runCatching {
            val reply = sendPrompt(
                settings = settings,
                prompt = "請只回覆兩個字：連線成功",
                images = emptyList()
            )
            if (reply.isBlank()) throw IllegalStateException("AI 沒有回傳內容")
            "連線成功！模型：${settings.effectiveModel}"
        }
    }

    suspend fun parseExamWithAi(
        settings: AiSettings,
        bitmaps: List<Bitmap>,
        ocrOrDocText: String,
        fallbackTitle: String,
        inferMissingAnswers: Boolean = true
    ): Result<ParsedExamResult> = withContext(Dispatchers.IO) {
        if (!settings.isCloudEnabled) {
            return@withContext Result.failure(IllegalStateException("AI 模式未啟用"))
        }
        runCatching {
            val batches = if (bitmaps.isNotEmpty()) {
                bitmaps.take(10).chunked(2)
            } else {
                listOf(emptyList())
            }

            var detectedTitle = fallbackTitle
            var detectedSubject = "一般科目"
            val allQuestions = mutableListOf<QuestionDraft>()
            val allAnswerKeys = linkedMapOf<Int, AnswerKeyEntry>()

            batches.forEachIndexed { batchIdx, pageBatch ->
                val batchStartPage = batchIdx * 2 // 0-based page index offset
                val prompt = buildString {
                    appendLine("你是一位極度嚴謹的繁體中文專業考卷轉錄員。請仔細逐字辨識提供的考卷圖片或文字中的所有題目與獨立解答表。")
                    if (batches.size > 1) {
                        appendLine("（這是整份考卷的第 ${batchIdx + 1} / ${batches.size} 批次頁面，請完整辨識這幾頁出現的每一題或獨立解答表，不要遺漏。）")
                    }
                    appendLine("【最高原則 1：極致準確轉錄】")
                    appendLine("- 請直接精讀圖片中的原始文字；特別仔細核對專業術語、英文字母、數字、小數點、正負號、上下標、單位與括號，絕不猜字或隨意改寫題意。")
                    appendLine("- 若底下附有離線 OCR 文字，僅供參考；只要與圖片原字不符，一律以圖片為準！")
                    appendLine("【最高原則 2：嚴格忠實原卷，絕對禁止自行新增選項，正確區分單選與多選】")
                    appendLine("- 題型 type 只能是：TRUE_FALSE（是非題）、MULTIPLE_CHOICE（單選題）、MULTI_SELECT（多選／複選題）、FILL_IN_BLANK（填充題）、SHORT_ANSWER（問答題）。")
                    appendLine("- 只有原卷「實際印出多個選項」的題目才能標為 MULTIPLE_CHOICE 或 MULTI_SELECT；options 必須與原卷選項數量完全一致（原卷 2~5 個就放幾個，嚴禁自動補選項），僅移除開頭 A./(A)/(1) 標記。")
                    appendLine("- 若原卷標示多選／複選／選出所有正確項目，或正確答案包含 2 個以上選項字母，請標為 MULTI_SELECT，correctAnswer 用半形逗號分隔如 \"A,C,D\"；單選題標為 MULTIPLE_CHOICE，correctAnswer 填單一字母如 \"B\"。")
                    appendLine("- 原卷「沒有印出選項」的題目，絕對不可標為 MULTIPLE_CHOICE 或 MULTI_SELECT，options 必須為 []。")
                    appendLine("【最高原則 3：支援題目與解答分開在不同圖片（跨圖自動關聯）】")
                    appendLine("- 每題務必填上原卷題號 \"questionNumber\"（整數，例如 1, 2, 3...），以便與不同圖片的解答頁自動配對！")
                    appendLine("- 若圖片中包含「獨立解答頁／答案表／詳解頁」（只有題號與對應答案／解析，沒有完整題幹），請把它們全部放進 \"answerKeys\": [{\"number\":1,\"answer\":\"A,C\",\"explanation\":\"解析\"}]，絕對不要把解答表硬拆成空題幹的題目！")
                    appendLine("【最高原則 4：誠實標示答案來源（answerSource）】")
                    appendLine("- 若原卷本身有印出正確答案，請直接照抄並設 \"answerSource\":\"ORIGINAL\"。")
                    if (inferMissingAnswers) {
                        appendLine("- 若原卷「沒有」印出答案，請審慎推論最可能的參考答案並設 \"answerSource\":\"AI_INFERRED\"；若對專業冷門題沒有把握，寧可留空 \"\" 並設 \"answerSource\":\"NONE\"。")
                    } else {
                        appendLine("- 若原卷「沒有」印出答案，請務必將 correctAnswer 留空 \"\" 並設 \"answerSource\":\"NONE\"，嚴禁猜答案！")
                    }
                    appendLine("- 是非題答案統一轉為 \"O\"（正確）或 \"X\"（錯誤）；填充題多格用逗號分隔；問答題 keywords 放 3~6 個核心關鍵詞。")
                    if (pageBatch.isNotEmpty()) {
                        appendLine("【最高原則 5：單題定位框（供裁切只顯示該題）】")
                        appendLine("- 請為每題附上它在圖片中的位置：\"page\": 1（本批第幾張圖，從 1 開始）與 \"bbox\": [ymin, xmin, ymax, xmax]（0~1000 正規化座標，完整框住該題題號、題幹與所有選項，不要框到其他題目）。")
                    }
                    appendLine("請「只輸出純 JSON」，不要加任何說明文字或 Markdown 標記，結構如下：")
                    appendLine(
                        """{"title":"考卷名稱","subject":"科目","questions":[{"questionNumber":1,"type":"TRUE_FALSE|MULTIPLE_CHOICE|MULTI_SELECT|FILL_IN_BLANK|SHORT_ANSWER","prompt":"原卷題幹","options":[],"correctAnswer":"","answerSource":"ORIGINAL|AI_INFERRED|NONE","keywords":[],"explanation":"","page":1,"bbox":[100,40,260,960]}],"answerKeys":[{"number":1,"answer":"A,C","explanation":""}]}"""
                    )
                    if (ocrOrDocText.isNotBlank() && pageBatch.isEmpty()) {
                        appendLine("\n以下是文件文字內容：")
                        appendLine(ocrOrDocText.take(14000))
                    } else if (ocrOrDocText.isNotBlank() && batches.size == 1) {
                        appendLine("\n（離線 OCR 輔助文字，若與圖片不符請一律以圖片為準）：")
                        appendLine(ocrOrDocText.take(6000))
                    }
                }

                val rawJson = sendPrompt(settings, prompt, pageBatch)
                val (parsed, batchKeys) = parseAiExamJsonWithKeys(rawJson, fallbackTitle, inferMissingAnswers, batchStartPage)
                if (batchIdx == 0) {
                    if (parsed.suggestedTitle.isNotBlank()) detectedTitle = parsed.suggestedTitle
                    if (parsed.suggestedSubject.isNotBlank()) detectedSubject = parsed.suggestedSubject
                }
                allQuestions.addAll(parsed.questions)
                allAnswerKeys.putAll(batchKeys)
            }

            // Cross-image automatic question <-> answer-key linking across all batches!
            val (finalQuestions, matchedCount) = if (allAnswerKeys.isNotEmpty()) {
                ExamParser.mergeAnswerKeyIntoDrafts(allQuestions, allAnswerKeys)
            } else {
                allQuestions to 0
            }

            ParsedExamResult(detectedTitle, detectedSubject, finalQuestions, matchedCount)
        }
    }

    suspend fun extractAnswerKeyFromImagesWithAi(
        settings: AiSettings,
        bitmaps: List<Bitmap>,
        ocrText: String
    ): Result<Map<Int, AnswerKeyEntry>> = withContext(Dispatchers.IO) {
        if (!settings.isCloudEnabled) {
            return@withContext Result.failure(IllegalStateException("AI 模式未啟用"))
        }
        runCatching {
            val prompt = buildString {
                appendLine("請從提供的考卷解答圖片或文字中，完整辨識每一題的題號與對應標準答案（以及若有附解析請一併摘錄）。")
                appendLine("規則：是非題答案填 O 或 X；單選題填單一字母 A~E；多選題填逗號分隔字母如 \"A,C,D\"；填充／問答題照原文字。")
                appendLine("""請只輸出純 JSON：{"answerKeys":[{"number":1,"answer":"B","explanation":""}]}""")
                if (ocrText.isNotBlank() && bitmaps.isEmpty()) {
                    appendLine("\n解答文字：\n${ocrText.take(10000)}")
                }
            }
            val raw = sendPrompt(settings, prompt, bitmaps.take(4))
            val cleaned = extractJsonObject(raw)
            val root = JsonParser.parseString(cleaned).asJsonObject
            parseAnswerKeysArray(root)
        }
    }

    suspend fun generateMockQuestionsWithAi(
        settings: AiSettings,
        sourceQuestions: List<QuestionEntity>,
        targetCount: Int,
        requestedTypes: Set<QuestionType>,
        decodeOptions: (String) -> List<String>
    ): Result<List<QuestionDraft>> = withContext(Dispatchers.IO) {
        if (!settings.isCloudEnabled) {
            return@withContext Result.failure(IllegalStateException("AI 模式未啟用"))
        }
        runCatching {
            val sampleSummary = sourceQuestions.take(25).mapIndexed { i, q ->
                val opts = decodeOptions(q.optionsJson)
                val optStr = if (opts.isNotEmpty()) " 選項:${opts.joinToString("/")}" else ""
                "${i + 1}. [${q.type.label}] ${q.prompt}$optStr (答:${q.correctAnswer})"
            }.joinToString("\n")

            val typeLabels = requestedTypes.joinToString("、") { "${it.name}(${it.label})" }
            val prompt = buildString {
                appendLine("你是一位教學經驗豐富的老師，請參考以下原有考題的考點與難度，重新出 $targetCount 題「全新的模擬考題」（不要直接照抄原題，請改寫情境、數值或相關延伸觀念，題目必須清楚易懂）。")
                appendLine("請只使用以下題型：$typeLabels。")
                appendLine("是非題答案填 O 或 X；單選題提供 4 個選項且答案填 A/B/C/D；多選題（MULTI_SELECT）提供 4~5 個選項且答案用逗號分隔如 A,C,D；填充題空格用 ____ 表示；每題都附上簡短易懂的繁體中文解析。")
                appendLine("請「只輸出純 JSON」，格式如下：")
                appendLine(
                    """{"questions":[{"type":"TRUE_FALSE","prompt":"題目","options":[],"correctAnswer":"O","keywords":[],"explanation":"解析"}]}"""
                )
                appendLine("\n原題庫參考：")
                appendLine(sampleSummary)
            }

            val rawJson = sendPrompt(settings, prompt, emptyList())
            val parsed = parseAiExamJson(rawJson, "AI 模擬考")
            if (parsed.questions.isEmpty()) throw IllegalStateException("AI 未能產生有效題目")
            parsed.questions.take(targetCount)
        }
    }

    suspend fun gradeShortAnswerWithAi(
        settings: AiSettings,
        questionPrompt: String,
        correctAnswer: String,
        keywords: List<String>,
        userAnswer: String
    ): Result<AiGradeOutcome> = withContext(Dispatchers.IO) {
        if (!settings.isCloudEnabled) {
            return@withContext Result.failure(IllegalStateException("AI 模式未啟用"))
        }
        runCatching {
            val prompt = buildString {
                appendLine("你是一位親切公正的老師，請批改以下學生的問答題作答。")
                appendLine("題目：$questionPrompt")
                appendLine("參考答案：$correctAnswer")
                if (keywords.isNotEmpty()) appendLine("重點關鍵詞：${keywords.joinToString("、")}")
                appendLine("學生作答：$userAnswer")
                appendLine("請依語意正確度給分（scoreRatio 介於 0.0 到 1.0，>= 0.7 視為答對 isCorrect=true），並給 1~2 句簡單易懂、鼓勵性的繁體中文評語。")
                appendLine("""請只輸出純 JSON：{"scoreRatio":0.85,"isCorrect":true,"feedback":"評語"}""")
            }
            val raw = extractJsonObject(sendPrompt(settings, prompt, emptyList()))
            val obj = JsonParser.parseString(raw).asJsonObject
            val ratio = obj.get("scoreRatio")?.asDouble?.coerceIn(0.0, 1.0) ?: 0.0
            val correct = obj.get("isCorrect")?.asBoolean ?: (ratio >= 0.7)
            val feedback = obj.get("feedback")?.asString?.trim().orEmpty()
                .ifBlank { if (correct) "回答切合重點！" else "建議再對照參考答案補充重點。" }
            AiGradeOutcome(ratio, correct, feedback)
        }
    }

    private fun sendPrompt(
        settings: AiSettings,
        prompt: String,
        images: List<Bitmap>
    ): String {
        return when (settings.provider) {
            AiProvider.GEMINI -> callGemini(settings, prompt, images)
            AiProvider.OPENROUTER, AiProvider.OPENAI_COMPATIBLE -> callOpenAiCompatible(settings, prompt, images)
            AiProvider.OFFLINE -> throw IllegalStateException("離線模式不可呼叫 AI")
        }
    }

    private fun callGemini(
        settings: AiSettings,
        prompt: String,
        images: List<Bitmap>
    ): String {
        val primaryModel = settings.effectiveModel.removePrefix("models/")
        val result = executeGeminiGenerate(settings, primaryModel, prompt, images)
        if (result.isSuccess) return result.getOrThrow()

        val ex = result.exceptionOrNull()
        // If Google returns 404 for a retired/unavailable model, automatically discover an active flash model and retry!
        if (ex is GeminiModelNotFoundException) {
            val fallbackCandidates = buildList {
                discoverAvailableGeminiModels(settings).forEach { add(it) }
                add("gemini-3.5-flash-lite")
                add("gemini-3.5-flash")
                add("gemini-2.5-flash-lite")
            }.distinct().filterNot { it == primaryModel }

            for (fallback in fallbackCandidates.take(4)) {
                val retry = executeGeminiGenerate(settings, fallback, prompt, images)
                if (retry.isSuccess) return retry.getOrThrow()
            }
        }
        throw (ex ?: IllegalStateException("Gemini API 呼叫失敗"))
    }

    private fun executeGeminiGenerate(
        settings: AiSettings,
        modelId: String,
        prompt: String,
        images: List<Bitmap>
    ): Result<String> {
        val url = "${settings.effectiveBaseUrl}/v1beta/models/$modelId:generateContent?key=${settings.apiKey}"

        val parts = JsonArray()
        parts.add(JsonObject().apply { addProperty("text", prompt) })
        for (bmp in images) {
            val base64 = bitmapToBase64Jpeg(bmp)
            parts.add(JsonObject().apply {
                add("inline_data", JsonObject().apply {
                    addProperty("mime_type", "image/jpeg")
                    addProperty("data", base64)
                })
            })
        }

        val bodyObj = JsonObject().apply {
            add("contents", JsonArray().apply {
                add(JsonObject().apply {
                    add("parts", parts)
                })
            })
            // Gemini 3.5+ models prefer default reasoning config without custom temperature
            if (!modelId.contains("3.")) {
                add("generationConfig", JsonObject().apply {
                    addProperty("temperature", 0.2)
                })
            }
        }

        val request = Request.Builder()
            .url(url)
            .post(gson.toJson(bodyObj).toRequestBody(jsonMediaType))
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                val respBody = response.body?.string().orEmpty()
                if (response.code == 404) {
                    throw GeminiModelNotFoundException("Gemini API 錯誤 (404): ${respBody.take(240)}")
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("Gemini API 錯誤 (${response.code}): ${respBody.take(240)}")
                }
                val root = JsonParser.parseString(respBody).asJsonObject
                val candidates = root.getAsJsonArray("candidates")
                    ?: throw IllegalStateException("Gemini 未回傳結果")
                val content = candidates[0].asJsonObject.getAsJsonObject("content")
                val respParts = content.getAsJsonArray("parts")
                respParts[0].asJsonObject.get("text").asString
            }
        }
    }

    private fun discoverAvailableGeminiModels(settings: AiSettings): List<String> {
        return runCatching {
            val url = "${settings.effectiveBaseUrl}/v1beta/models?key=${settings.apiKey}"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string().orEmpty()
                val arr = JsonParser.parseString(body).asJsonObject.getAsJsonArray("models")
                    ?: return emptyList()
                arr.mapNotNull { el ->
                    val obj = el.asJsonObject
                    val methods = obj.getAsJsonArray("supportedGenerationMethods")
                        ?.mapNotNull { it.asString } ?: emptyList()
                    val name = obj.get("name")?.asString?.removePrefix("models/") ?: return@mapNotNull null
                    if ("generateContent" in methods && name.contains("gemini") && name.contains("flash")) {
                        name
                    } else {
                        null
                    }
                }.sortedByDescending { it }
            }
        }.getOrDefault(emptyList())
    }

    private class GeminiModelNotFoundException(message: String) : IllegalStateException(message)

    private fun callOpenAiCompatible(
        settings: AiSettings,
        prompt: String,
        images: List<Bitmap>
    ): String {
        val url = "${settings.effectiveBaseUrl}/chat/completions"

        val contentArray = JsonArray()
        contentArray.add(JsonObject().apply {
            addProperty("type", "text")
            addProperty("text", prompt)
        })
        for (bmp in images) {
            val base64 = bitmapToBase64Jpeg(bmp)
            contentArray.add(JsonObject().apply {
                addProperty("type", "image_url")
                add("image_url", JsonObject().apply {
                    addProperty("url", "data:image/jpeg;base64,$base64")
                })
            })
        }

        val bodyObj = JsonObject().apply {
            addProperty("model", settings.effectiveModel)
            addProperty("temperature", 0.2)
            add("messages", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("role", "user")
                    add("content", contentArray)
                })
            })
        }

        val requestBuilder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${settings.apiKey}")
            .post(gson.toJson(bodyObj).toRequestBody(jsonMediaType))

        if (settings.provider == AiProvider.OPENROUTER) {
            requestBuilder
                .header("HTTP-Referer", "https://tayashot-tw.github.io/taya-self-quiz/")
                .header("X-Title", "TayaSelfQuiz")
        }
        val request = requestBuilder.build()

        client.newCall(request).execute().use { response ->
            val respBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("AI API 錯誤 (${response.code}): ${respBody.take(200)}")
            }
            val root = JsonParser.parseString(respBody).asJsonObject
            val choices = root.getAsJsonArray("choices")
                ?: throw IllegalStateException("AI 未回傳結果")
            return choices[0].asJsonObject
                .getAsJsonObject("message")
                .get("content").asString
        }
    }

    private fun bitmapToBase64Jpeg(bitmap: Bitmap): String {
        val maxSide = 2048
        val scaled = if (maxOf(bitmap.width, bitmap.height) > maxSide) {
            val ratio = maxSide.toFloat() / maxOf(bitmap.width, bitmap.height)
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
        if (scaled != bitmap) scaled.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun parseAiExamJson(
        rawText: String,
        fallbackTitle: String,
        allowInferredAnswers: Boolean = true,
        batchPageOffset: Int = 0
    ): ParsedExamResult {
        return parseAiExamJsonWithKeys(rawText, fallbackTitle, allowInferredAnswers, batchPageOffset).first
    }

    private fun parseAnswerKeysArray(root: JsonObject): Map<Int, AnswerKeyEntry> {
        val map = linkedMapOf<Int, AnswerKeyEntry>()
        val arr = root.getAsJsonArray("answerKeys") ?: return map
        for (el in arr) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val num = obj.get("number")?.takeIf { !it.isJsonNull }?.runCatching { asInt }?.getOrNull() ?: continue
            val ans = obj.get("answer")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val exp = obj.get("explanation")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (ans.isNotBlank()) {
                map[num] = AnswerKeyEntry(num, ans, exp)
            }
        }
        return map
    }

    private fun parseAiExamJsonWithKeys(
        rawText: String,
        fallbackTitle: String,
        allowInferredAnswers: Boolean = true,
        batchPageOffset: Int = 0
    ): Pair<ParsedExamResult, Map<Int, AnswerKeyEntry>> {
        val cleaned = extractJsonObject(rawText)
        val root = JsonParser.parseString(cleaned).asJsonObject
        val title = root.get("title")?.takeIf { !it.isJsonNull }?.asString?.trim()
            .orEmpty().ifBlank { fallbackTitle }
        val subject = root.get("subject")?.takeIf { !it.isJsonNull }?.asString?.trim()
            .orEmpty().ifBlank { "一般科目" }

        val answerKeys = parseAnswerKeysArray(root)
        val arr = root.getAsJsonArray("questions") ?: JsonArray()
        val drafts = mutableListOf<QuestionDraft>()
        for (el in arr) {
            val obj = el.asJsonObject
            val rawType = QuestionType.fromString(obj.get("type")?.takeIf { !it.isJsonNull }?.asString)
            val prompt = obj.get("prompt")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (prompt.isBlank()) continue

            val options = mutableListOf<String>()
            obj.getAsJsonArray("options")?.forEach { optEl ->
                if (!optEl.isJsonNull) {
                    val s = optEl.asString.trim()
                    if (s.isNotEmpty()) options.add(s)
                }
            }
            val rawAns = obj.get("correctAnswer")?.takeIf { !it.isJsonNull }?.asString.orEmpty()

            // Defensive guard: never allow choice types without at least 2 real options,
            // and auto-promote to MULTI_SELECT if answer has multiple option letters
            val type = when {
                rawType.hasOptions && options.size < 2 -> {
                    if (Regex("""(_{2,}|＿{2,}|（\s+）|\(\s+\))""").containsMatchIn(prompt)) {
                        QuestionType.FILL_IN_BLANK
                    } else {
                        QuestionType.SHORT_ANSWER
                    }
                }
                rawType == QuestionType.MULTIPLE_CHOICE && ExamParser.isMultiLetterAnswer(rawAns) -> {
                    QuestionType.MULTI_SELECT
                }
                else -> rawType
            }
            val keywords = mutableListOf<String>()
            obj.getAsJsonArray("keywords")?.forEach { kwEl ->
                if (!kwEl.isJsonNull) {
                    val s = kwEl.asString.trim()
                    if (s.isNotEmpty()) keywords.add(s)
                }
            }
            val rawSource = obj.get("answerSource")?.takeIf { !it.isJsonNull }?.asString?.trim()?.uppercase().orEmpty()
            var answerSource = when (rawSource) {
                "ORIGINAL" -> AnswerSource.ORIGINAL
                "AI_INFERRED" -> AnswerSource.AI_INFERRED
                "NONE" -> AnswerSource.NONE
                else -> if (rawAns.isBlank()) AnswerSource.NONE else AnswerSource.AI_INFERRED
            }
            var normalizedAns = ExamParser.normalizeAnswerForType(type, rawAns)
            if (!allowInferredAnswers && answerSource == AnswerSource.AI_INFERRED) {
                normalizedAns = ""
                answerSource = AnswerSource.NONE
            }
            if (normalizedAns.isBlank()) {
                answerSource = AnswerSource.NONE
            }
            val explanation = obj.get("explanation")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val qNum = obj.get("questionNumber")?.takeIf { !it.isJsonNull }?.runCatching { asInt }?.getOrNull()
            val pageInBatch = obj.get("page")?.takeIf { !it.isJsonNull }?.runCatching { asInt }?.getOrNull() ?: 1
            val globalPageIdx = (batchPageOffset + (pageInBatch - 1).coerceAtLeast(0))
            val bbox = mutableListOf<Int>()
            obj.getAsJsonArray("bbox")?.forEach { bEl ->
                if (!bEl.isJsonNull) {
                    bEl.runCatching { asInt }.getOrNull()?.let { bbox.add(it) }
                }
            }

            drafts.add(
                QuestionDraft(
                    type = type,
                    prompt = prompt,
                    options = if (type.hasOptions) options else emptyList(),
                    correctAnswer = normalizedAns,
                    keywords = keywords,
                    explanation = explanation,
                    answerSource = answerSource,
                    sourcePageIndex = if (bbox.size == 4) globalPageIdx else -1,
                    sourceBbox = if (bbox.size == 4) bbox else emptyList(),
                    originalNumber = qNum
                )
            )
        }
        return ParsedExamResult(title, subject, drafts) to answerKeys
    }

    private fun extractJsonObject(text: String): String {
        val trimmed = text.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return trimmed.substring(start, end + 1)
        }
        return trimmed
    }
}
