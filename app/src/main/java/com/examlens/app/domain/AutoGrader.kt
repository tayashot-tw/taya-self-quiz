package com.examlens.app.domain

import com.examlens.app.data.model.GradedItemResult
import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.data.model.QuestionType
import com.examlens.app.data.prefs.AiSettings

class AutoGrader(
    private val aiExamService: AiExamService? = null
) {

    suspend fun gradeExam(
        questions: List<QuestionEntity>,
        userAnswers: Map<Long, String>,
        decodeKeywords: (String) -> List<String>,
        aiSettings: AiSettings = AiSettings()
    ): Pair<List<GradedItemResult>, Boolean> {
        var usedAi = false
        val results = questions.map { q ->
            val userAns = userAnswers[q.id]?.trim().orEmpty()
            val keywords = decodeKeywords(q.keywordsJson)

            if (q.type == QuestionType.SHORT_ANSWER && userAns.isNotBlank() && aiSettings.isCloudEnabled && aiExamService != null) {
                val aiRes = aiExamService.gradeShortAnswerWithAi(
                    settings = aiSettings,
                    questionPrompt = q.prompt,
                    correctAnswer = q.correctAnswer,
                    keywords = keywords,
                    userAnswer = userAns
                )
                if (aiRes.isSuccess) {
                    usedAi = true
                    val outcome = aiRes.getOrThrow()
                    return@map GradedItemResult(
                        question = q,
                        userAnswer = userAns,
                        scoreRatio = outcome.scoreRatio,
                        isCorrect = outcome.isCorrect,
                        feedback = "AI 批改：${outcome.feedback}"
                    )
                }
            }
            gradeLocally(q, userAns, keywords)
        }
        return results to usedAi
    }

    fun gradeLocally(
        question: QuestionEntity,
        rawUserAnswer: String,
        keywords: List<String>
    ): GradedItemResult {
        val userAns = rawUserAnswer.trim()
        if (userAns.isEmpty()) {
            return GradedItemResult(
                question = question,
                userAnswer = "",
                scoreRatio = 0.0,
                isCorrect = false,
                feedback = "未作答"
            )
        }

        if (question.correctAnswer.isBlank()) {
            return GradedItemResult(
                question = question,
                userAnswer = userAns,
                scoreRatio = 1.0,
                isCorrect = true,
                feedback = "此題尚未設定標準答案，已保留您的作答供自我檢核。"
            )
        }

        return when (question.type) {
            QuestionType.TRUE_FALSE -> gradeTrueFalse(question, userAns)
            QuestionType.MULTIPLE_CHOICE -> gradeMultipleChoice(question, userAns)
            QuestionType.MULTI_SELECT -> gradeMultiSelect(question, userAns)
            QuestionType.FILL_IN_BLANK -> gradeFillInBlank(question, userAns, keywords)
            QuestionType.SHORT_ANSWER -> gradeShortAnswerLocally(question, userAns, keywords)
        }
    }

    private fun gradeTrueFalse(q: QuestionEntity, userAns: String): GradedItemResult {
        val expected = ExamParser.normalizeAnswerForType(QuestionType.TRUE_FALSE, q.correctAnswer)
        val actual = ExamParser.normalizeAnswerForType(QuestionType.TRUE_FALSE, userAns)
        val ok = expected == actual
        return GradedItemResult(
            question = q,
            userAnswer = actual,
            scoreRatio = if (ok) 1.0 else 0.0,
            isCorrect = ok,
            feedback = if (ok) "答對了！" else "正確答案是「${if (expected == "O") "正確 (O)" else "錯誤 (X)"}」。"
        )
    }

    private fun gradeMultipleChoice(q: QuestionEntity, userAns: String): GradedItemResult {
        val expected = ExamParser.normalizeAnswerForType(QuestionType.MULTIPLE_CHOICE, q.correctAnswer)
        val actual = ExamParser.normalizeAnswerForType(QuestionType.MULTIPLE_CHOICE, userAns)
        val ok = expected.equals(actual, ignoreCase = true)
        return GradedItemResult(
            question = q,
            userAnswer = actual,
            scoreRatio = if (ok) 1.0 else 0.0,
            isCorrect = ok,
            feedback = if (ok) "答對了！" else "正確選項是 ($expected)。"
        )
    }

    private fun gradeMultiSelect(q: QuestionEntity, userAns: String): GradedItemResult {
        val expectedNorm = ExamParser.normalizeAnswerForType(QuestionType.MULTI_SELECT, q.correctAnswer)
        val actualNorm = ExamParser.normalizeAnswerForType(QuestionType.MULTI_SELECT, userAns)

        val expectedSet = expectedNorm.split(',').filter { it.isNotBlank() }.toSet()
        val actualSet = actualNorm.split(',').filter { it.isNotBlank() }.toSet()

        if (expectedSet.isEmpty()) {
            return GradedItemResult(q, actualNorm, 1.0, true, "此題尚未設定標準答案。")
        }

        if (actualSet == expectedSet) {
            return GradedItemResult(
                question = q,
                userAnswer = actualNorm,
                scoreRatio = 1.0,
                isCorrect = true,
                feedback = "全部選項都選對了！"
            )
        }

        val missing = (expectedSet - actualSet).sorted()
        val extra = (actualSet - expectedSet).sorted()
        val ratio = if (extra.isEmpty() && actualSet.isNotEmpty()) {
            (actualSet.size.toDouble() / expectedSet.size.toDouble()) * 0.6
        } else {
            0.0
        }
        val details = buildList {
            if (missing.isNotEmpty()) add("漏選：${missing.joinToString(", ")}")
            if (extra.isNotEmpty()) add("誤選：${extra.joinToString(", ")}")
        }.joinToString("；")

        return GradedItemResult(
            question = q,
            userAnswer = actualNorm,
            scoreRatio = ratio,
            isCorrect = false,
            feedback = "正確答案為 ($expectedNorm)（$details）"
        )
    }

    private fun gradeFillInBlank(
        q: QuestionEntity,
        userAns: String,
        keywords: List<String>
    ): GradedItemResult {
        val expectedParts = splitAnswers(q.correctAnswer)
        val actualParts = splitAnswers(userAns)

        // Single blank with acceptable keyword synonyms (e.g., "二氧化碳" or "CO2")
        if (expectedParts.size == 1) {
            val normUser = normalizeText(userAns)
            val candidates = (listOf(q.correctAnswer) + keywords).map { normalizeText(it) }.filter { it.isNotEmpty() }
            val matched = candidates.any { cand -> normUser == cand || (cand.length >= 2 && normUser.contains(cand)) }
            return GradedItemResult(
                question = q,
                userAnswer = userAns,
                scoreRatio = if (matched) 1.0 else 0.0,
                isCorrect = matched,
                feedback = if (matched) "答對了！" else "參考答案：${q.correctAnswer}"
            )
        }

        // Multiple blanks
        var hit = 0
        for (i in expectedParts.indices) {
            val exp = normalizeText(expectedParts[i])
            val act = actualParts.getOrNull(i)?.let { normalizeText(it) } ?: ""
            if (exp.isNotEmpty() && (act == exp || act.contains(exp))) {
                hit++
            }
        }
        val ratio = hit.toDouble() / expectedParts.size.coerceAtLeast(1)
        val ok = ratio >= 0.99
        val fb = when {
            ok -> "全部空格都答對了！"
            hit > 0 -> "答對 $hit / ${expectedParts.size} 個空格，參考答案：${q.correctAnswer}"
            else -> "參考答案：${q.correctAnswer}"
        }
        return GradedItemResult(
            question = q,
            userAnswer = userAns,
            scoreRatio = ratio,
            isCorrect = ok,
            feedback = fb
        )
    }

    private fun gradeShortAnswerLocally(
        q: QuestionEntity,
        userAns: String,
        keywords: List<String>
    ): GradedItemResult {
        val normUser = normalizeText(userAns)
        val normRef = normalizeText(q.correctAnswer)

        if (normUser == normRef) {
            return GradedItemResult(q, userAns, 1.0, true, "回答非常完整且正確！")
        }

        val effectiveKeywords = keywords
            .map { normalizeText(it) }
            .filter { it.length >= 2 }
            .ifEmpty { extractAutoKeywords(q.correctAnswer) }

        val keywordScore = if (effectiveKeywords.isNotEmpty()) {
            val matched = effectiveKeywords.count { normUser.contains(it) }
            matched.toDouble() / effectiveKeywords.size
        } else {
            0.0
        }

        val overlapScore = characterBigramOverlap(normUser, normRef)
        val finalRatio = maxOf(keywordScore, overlapScore * 0.9).coerceIn(0.0, 1.0)
        val isCorrect = finalRatio >= 0.55

        val missedKeywords = effectiveKeywords.filterNot { normUser.contains(it) }.take(3)
        val feedback = when {
            finalRatio >= 0.85 -> "回答掌握了主要核心重點！（離線關鍵字比對）"
            isCorrect -> "大致正確！若能補充「${missedKeywords.joinToString("、")}」會更完整。"
            else -> {
                val hint = if (missedKeywords.isNotEmpty()) "，建議包含重點：${missedKeywords.joinToString("、")}" else ""
                "與參考答案仍有差距$hint。（若於設定開啟 AI 模式可獲得更細緻的語意批改）"
            }
        }
        return GradedItemResult(
            question = q,
            userAnswer = userAns,
            scoreRatio = finalRatio,
            isCorrect = isCorrect,
            feedback = feedback
        )
    }

    private fun splitAnswers(text: String): List<String> =
        text.split(Regex("""[,，、;；/\n]+"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun normalizeText(text: String): String =
        text.lowercase()
            .replace(Regex("""[\s\p{P}，。！？、：；（）【】「」『』°℃]"""), "")

    private fun extractAutoKeywords(reference: String): List<String> {
        val clean = reference.replace(Regex("""[，。！？、；：（）()「」\s]+"""), " ")
        return clean.split(" ")
            .map { normalizeText(it) }
            .filter { it.length >= 2 }
            .distinct()
            .take(6)
    }

    private fun characterBigramOverlap(a: String, b: String): Double {
        if (a.length < 2 || b.length < 2) return if (a == b && a.isNotEmpty()) 1.0 else 0.0
        val setA = a.windowed(2).toSet()
        val setB = b.windowed(2).toSet()
        val intersection = setA.intersect(setB).size
        return (2.0 * intersection) / (setA.size + setB.size).coerceAtLeast(1)
    }
}
