package com.examlens.app.data.repository

import com.examlens.app.data.db.ExamDao
import com.examlens.app.data.model.AttemptAnswerEntity
import com.examlens.app.data.model.AttemptEntity
import com.examlens.app.data.model.ExamEntity
import com.examlens.app.data.model.ExamSourceType
import com.examlens.app.data.model.GradedItemResult
import com.examlens.app.data.model.QuestionDraft
import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.data.model.QuestionType
import com.examlens.app.data.model.WrongRecordEntity
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToInt

class ExamRepository(
    private val dao: ExamDao,
    private val gson: Gson = Gson()
) {
    val examsFlow: Flow<List<ExamEntity>> = dao.observeAllExams()
    val allQuestionsFlow: Flow<List<QuestionEntity>> = dao.observeAllQuestions()
    val attemptsFlow: Flow<List<AttemptEntity>> = dao.observeAllAttempts()
    val wrongRecordsFlow: Flow<List<WrongRecordEntity>> = dao.observeAllWrongRecords()

    fun encodeList(items: List<String>): String = gson.toJson(items)

    fun decodeList(json: String): List<String> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val type = object : TypeToken<List<String>>() {}.type
            gson.fromJson<List<String>>(json, type) ?: emptyList()
        }.getOrDefault(emptyList())
    }

    suspend fun saveExamWithDrafts(
        title: String,
        subject: String,
        sourceType: ExamSourceType,
        drafts: List<QuestionDraft>,
        timeLimitMinutes: Int = 0
    ): Long {
        val examId = dao.insertExam(
            ExamEntity(
                title = title.ifBlank { "未命名考卷" },
                subject = subject.ifBlank { "一般科目" },
                sourceType = sourceType,
                createdAt = System.currentTimeMillis(),
                timeLimitMinutes = timeLimitMinutes
            )
        )
        val entities = drafts.mapIndexed { idx, draft ->
            QuestionEntity(
                examId = examId,
                orderIndex = idx,
                type = draft.type,
                prompt = draft.prompt.trim(),
                optionsJson = encodeList(draft.options.map { it.trim() }.filter { it.isNotEmpty() }),
                correctAnswer = draft.correctAnswer.trim(),
                keywordsJson = encodeList(draft.keywords.map { it.trim() }.filter { it.isNotEmpty() }),
                explanation = draft.explanation.trim(),
                sourceImagePathsJson = encodeList(draft.sourceImagePaths),
                sourceRawText = draft.sourceRawText
            )
        }
        dao.insertQuestions(entities)
        return examId
    }

    suspend fun getExamWithQuestions(examId: Long): Pair<ExamEntity, List<QuestionEntity>>? {
        val exam = dao.getExamById(examId) ?: return null
        val questions = dao.getQuestionsForExam(examId)
        return exam to questions
    }

    fun observeExam(examId: Long): Flow<ExamEntity?> = dao.observeExamById(examId)

    fun observeExamQuestions(examId: Long): Flow<List<QuestionEntity>> = dao.observeQuestionsForExam(examId)

    suspend fun appendDraftsToExam(examId: Long, drafts: List<QuestionDraft>): Int {
        if (drafts.isEmpty()) return 0
        val startOrder = (dao.getMaxOrderIndex(examId) ?: -1) + 1
        val entities = drafts.mapIndexed { idx, draft ->
            QuestionEntity(
                examId = examId,
                orderIndex = startOrder + idx,
                type = draft.type,
                prompt = draft.prompt.trim(),
                optionsJson = encodeList(draft.options.map { it.trim() }.filter { it.isNotEmpty() }),
                correctAnswer = draft.correctAnswer.trim(),
                keywordsJson = encodeList(draft.keywords.map { it.trim() }.filter { it.isNotEmpty() }),
                explanation = draft.explanation.trim(),
                sourceImagePathsJson = encodeList(draft.sourceImagePaths),
                sourceRawText = draft.sourceRawText
            )
        }
        dao.insertQuestions(entities)
        return entities.size
    }

    suspend fun updateQuestion(existing: QuestionEntity, draft: QuestionDraft) {
        dao.updateQuestion(
            existing.copy(
                type = draft.type,
                prompt = draft.prompt.trim(),
                optionsJson = encodeList(draft.options.map { it.trim() }.filter { it.isNotEmpty() }),
                correctAnswer = draft.correctAnswer.trim(),
                keywordsJson = encodeList(draft.keywords.map { it.trim() }.filter { it.isNotEmpty() }),
                explanation = draft.explanation.trim()
            )
        )
    }

    suspend fun deleteQuestion(questionId: Long) {
        dao.deleteQuestionById(questionId)
    }

    suspend fun updateExamMeta(exam: ExamEntity, newTitle: String, newSubject: String) {
        dao.updateExam(
            exam.copy(
                title = newTitle.trim().ifBlank { exam.title },
                subject = newSubject.trim().ifBlank { exam.subject }
            )
        )
    }

    suspend fun getAllExams(): List<ExamEntity> = dao.getAllExams()

    suspend fun getAllQuestions(): List<QuestionEntity> = dao.getAllQuestions()

    suspend fun getAllWrongRecords(): List<WrongRecordEntity> = dao.getAllWrongRecords()

    suspend fun restoreWrongRecordIfAbsent(record: WrongRecordEntity): Boolean {
        val existing = dao.getWrongRecordByFingerprint(record.fingerprint)
        if (existing != null) return false
        dao.upsertWrongRecord(record)
        return true
    }

    suspend fun getQuestionsForExam(examId: Long): List<QuestionEntity> = dao.getQuestionsForExam(examId)

    suspend fun deleteExam(exam: ExamEntity) = dao.deleteExam(exam)

    suspend fun saveGradedAttempt(
        exam: ExamEntity,
        startedAt: Long,
        results: List<GradedItemResult>,
        usedAiGrading: Boolean
    ): Long {
        val finishedAt = System.currentTimeMillis()
        val total = results.size
        val correctCount = results.count { it.isCorrect }
        val earnedPoints = results.sumOf { it.scoreRatio * 100.0 } / total.coerceAtLeast(1)
        val percentage = earnedPoints.roundToInt().coerceIn(0, 100)

        val attemptId = dao.insertAttempt(
            AttemptEntity(
                examId = exam.id,
                examTitle = exam.title,
                startedAt = startedAt,
                finishedAt = finishedAt,
                totalQuestions = total,
                correctCount = correctCount,
                earnedPoints = earnedPoints,
                maxPoints = 100.0,
                percentage = percentage,
                usedAiGrading = usedAiGrading
            )
        )

        val answerEntities = results.mapIndexed { idx, r ->
            AttemptAnswerEntity(
                attemptId = attemptId,
                questionId = r.question.id,
                questionOrder = idx,
                questionType = r.question.type,
                prompt = r.question.prompt,
                optionsJson = r.question.optionsJson,
                correctAnswer = r.question.correctAnswer,
                keywordsJson = r.question.keywordsJson,
                explanation = r.question.explanation,
                userAnswer = r.userAnswer,
                scoreRatio = r.scoreRatio,
                isCorrect = r.isCorrect,
                feedback = r.feedback,
                answeredAt = finishedAt,
                sourceImagePathsJson = r.question.sourceImagePathsJson,
                sourceRawText = r.question.sourceRawText
            )
        }
        dao.insertAttemptAnswers(answerEntities)

        // Update wrong records automatically
        for (r in results) {
            val fp = fingerprintOf(r.question.type, r.question.prompt)
            val existing = dao.getWrongRecordByFingerprint(fp)
            if (!r.isCorrect) {
                val updated = if (existing != null) {
                    existing.copy(
                        optionsJson = r.question.optionsJson,
                        correctAnswer = r.question.correctAnswer,
                        keywordsJson = r.question.keywordsJson,
                        explanation = r.question.explanation.ifBlank { existing.explanation },
                        lastUserAnswer = r.userAnswer,
                        sourceExamTitle = exam.title,
                        wrongCount = existing.wrongCount + 1,
                        lastWrongAt = finishedAt,
                        mastered = false,
                        sourceImagePathsJson = if (r.question.sourceImagePathsJson != "[]") r.question.sourceImagePathsJson else existing.sourceImagePathsJson,
                        sourceRawText = r.question.sourceRawText.ifBlank { existing.sourceRawText }
                    )
                } else {
                    WrongRecordEntity(
                        fingerprint = fp,
                        questionType = r.question.type,
                        prompt = r.question.prompt,
                        optionsJson = r.question.optionsJson,
                        correctAnswer = r.question.correctAnswer,
                        keywordsJson = r.question.keywordsJson,
                        explanation = r.question.explanation,
                        lastUserAnswer = r.userAnswer,
                        sourceExamTitle = exam.title,
                        wrongCount = 1,
                        lastWrongAt = finishedAt,
                        mastered = false,
                        sourceImagePathsJson = r.question.sourceImagePathsJson,
                        sourceRawText = r.question.sourceRawText
                    )
                }
                dao.upsertWrongRecord(updated)
            }
        }

        return attemptId
    }

    suspend fun correctQuestionFromAttemptAnswer(
        attempt: AttemptEntity,
        answer: AttemptAnswerEntity,
        draft: QuestionDraft,
        reGraded: GradedItemResult
    ): Pair<AttemptEntity, List<AttemptAnswerEntity>> {
        val optionsJson = encodeList(draft.options.map { it.trim() }.filter { it.isNotEmpty() })
        val keywordsJson = encodeList(draft.keywords.map { it.trim() }.filter { it.isNotEmpty() })

        // 1. Update question in the Question Bank (questions table)
        val bankQuestion = dao.getQuestionById(answer.questionId)
        if (bankQuestion != null) {
            dao.updateQuestion(
                bankQuestion.copy(
                    type = draft.type,
                    prompt = draft.prompt.trim(),
                    optionsJson = optionsJson,
                    correctAnswer = draft.correctAnswer.trim(),
                    keywordsJson = keywordsJson,
                    explanation = draft.explanation.trim()
                )
            )
        }

        // 2. Sync Wrong Book record if present
        val oldFp = fingerprintOf(answer.questionType, answer.prompt)
        val newFp = fingerprintOf(draft.type, draft.prompt.trim())
        val existingWrong = dao.getWrongRecordByFingerprint(oldFp)
        if (existingWrong != null) {
            if (reGraded.isCorrect) {
                // User's answer was actually right once the bank typo was fixed!
                dao.deleteWrongRecord(existingWrong.id)
            } else {
                dao.upsertWrongRecord(
                    existingWrong.copy(
                        fingerprint = newFp,
                        questionType = draft.type,
                        prompt = draft.prompt.trim(),
                        optionsJson = optionsJson,
                        correctAnswer = draft.correctAnswer.trim(),
                        keywordsJson = keywordsJson,
                        explanation = draft.explanation.trim()
                    )
                )
            }
        }

        // 3. Update this attempt answer with corrected text & re-graded score
        val updatedAnswer = answer.copy(
            questionType = draft.type,
            prompt = draft.prompt.trim(),
            optionsJson = optionsJson,
            correctAnswer = draft.correctAnswer.trim(),
            keywordsJson = keywordsJson,
            explanation = draft.explanation.trim(),
            scoreRatio = reGraded.scoreRatio,
            isCorrect = reGraded.isCorrect,
            feedback = reGraded.feedback
        )
        dao.updateAttemptAnswer(updatedAnswer)

        // 4. Recalculate attempt total score
        val allAnswers = dao.getAnswersForAttempt(attempt.id)
        val total = allAnswers.size.coerceAtLeast(1)
        val correctCount = allAnswers.count { it.isCorrect }
        val earnedPoints = allAnswers.sumOf { it.scoreRatio * 100.0 } / total
        val percentage = earnedPoints.roundToInt().coerceIn(0, 100)
        val updatedAttempt = attempt.copy(
            correctCount = correctCount,
            earnedPoints = earnedPoints,
            percentage = percentage
        )
        dao.updateAttempt(updatedAttempt)
        return updatedAttempt to allAnswers
    }

    suspend fun getAttemptWithAnswers(attemptId: Long): Pair<AttemptEntity, List<AttemptAnswerEntity>>? {
        val attempt = dao.getAttemptById(attemptId) ?: return null
        val answers = dao.getAnswersForAttempt(attemptId)
        return attempt to answers
    }

    suspend fun getRecentWrongAnswers(
        recentAttemptCount: Int,
        allowedTypes: Set<QuestionType>,
        excludeMastered: Boolean
    ): List<QuestionDraft> {
        val allMasteredFingerprints = if (excludeMastered) {
            dao.getAllWrongRecords().filter { it.mastered }.map { it.fingerprint }.toSet()
        } else {
            emptySet()
        }

        val attempts = if (recentAttemptCount <= 0) {
            dao.getRecentAttempts(500)
        } else {
            dao.getRecentAttempts(recentAttemptCount)
        }
        if (attempts.isEmpty()) return emptyList()

        val wrongAnswers = dao.getWrongAnswersForAttempts(attempts.map { it.id })
        val seen = linkedMapOf<String, AttemptAnswerEntity>()
        for (ans in wrongAnswers) {
            if (ans.questionType !in allowedTypes) continue
            val fp = fingerprintOf(ans.questionType, ans.prompt)
            if (excludeMastered && fp in allMasteredFingerprints) continue
            if (fp !in seen) {
                seen[fp] = ans
            }
        }

        return seen.values.map { ans ->
            QuestionDraft(
                type = ans.questionType,
                prompt = ans.prompt,
                options = decodeList(ans.optionsJson),
                correctAnswer = ans.correctAnswer,
                keywords = decodeList(ans.keywordsJson),
                explanation = ans.explanation,
                sourceImagePaths = decodeList(ans.sourceImagePathsJson),
                sourceRawText = ans.sourceRawText
            )
        }
    }

    suspend fun setWrongRecordMastered(id: Long, mastered: Boolean) {
        dao.setWrongRecordMastered(id, mastered)
    }

    suspend fun deleteWrongRecord(id: Long) {
        dao.deleteWrongRecord(id)
    }

    suspend fun clearAllData() {
        dao.clearAllExams()
        dao.clearAllAttempts()
        dao.clearAllWrongRecords()
    }

    suspend fun createSampleExam(): Long {
        val drafts = listOf(
            QuestionDraft(
                type = QuestionType.TRUE_FALSE,
                prompt = "地球繞著太陽公轉一圈大約需要 365 天。",
                correctAnswer = "O",
                explanation = "地球公轉週期約為 365.2422 天，因此每四年會有一次閏年。"
            ),
            QuestionDraft(
                type = QuestionType.TRUE_FALSE,
                prompt = "聲音在真空中也能像光一樣快速傳播。",
                correctAnswer = "X",
                explanation = "聲音屬於力學波，需要介質（固體、液體或氣體）才能傳播，無法在真空中傳播。"
            ),
            QuestionDraft(
                type = QuestionType.MULTIPLE_CHOICE,
                prompt = "下列哪一種氣體在地球大氣中所佔的體積比例最高？",
                options = listOf("氧氣", "氮氣", "二氧化碳", "氬氣"),
                correctAnswer = "B",
                explanation = "乾燥空氣中氮氣約佔 78%，氧氣約佔 21%，氬氣約 0.9%，二氧化碳約 0.04%。"
            ),
            QuestionDraft(
                type = QuestionType.MULTIPLE_CHOICE,
                prompt = "台灣最高峰是哪一座山？",
                options = listOf("雪山", "玉山", "阿里山", "合歡山"),
                correctAnswer = "B",
                explanation = "玉山主峰海拔 3,952 公尺，是台灣及東北亞第一高峰。"
            ),
            QuestionDraft(
                type = QuestionType.MULTI_SELECT,
                prompt = "（多選題）下列哪些屬於常見的再生能源？",
                options = listOf("太陽能", "燃煤發電", "風力發電", "地熱能", "天然氣"),
                correctAnswer = "A,C,D",
                explanation = "太陽能、風力與地熱皆可自然再生；燃煤與天然氣屬於化石燃料。"
            ),
            QuestionDraft(
                type = QuestionType.FILL_IN_BLANK,
                prompt = "水在標準一大氣壓下的沸點是 ____ 度C，冰點是 ____ 度C。",
                correctAnswer = "100, 0",
                keywords = listOf("100", "0"),
                explanation = "在一大氣壓下，純水的沸點為攝氏 100 度，凝固點（冰點）為攝氏 0 度。"
            ),
            QuestionDraft(
                type = QuestionType.FILL_IN_BLANK,
                prompt = "植物進行光合作用時，主要吸收空氣中的 ____ 並釋放出氧氣。",
                correctAnswer = "二氧化碳",
                keywords = listOf("二氧化碳", "CO2"),
                explanation = "光合作用利用光能將水與二氧化碳轉換為葡萄糖與氧氣。"
            ),
            QuestionDraft(
                type = QuestionType.SHORT_ANSWER,
                prompt = "請簡述為什麼高山上煮水比較容易沸騰，但食物卻比較不容易煮熟？",
                correctAnswer = "高山氣壓較低，水的沸點會下降（不到100度就沸騰），因此水溫不夠高，食物不容易煮熟。",
                keywords = listOf("氣壓", "沸點", "下降", "溫度"),
                explanation = "海拔越高大氣壓力越低，水的沸點隨氣壓降低而下降，導致加熱水溫上限變低。"
            ),
            QuestionDraft(
                type = QuestionType.SHORT_ANSWER,
                prompt = "請舉出兩種常見的再生能源，並簡述其優點。",
                correctAnswer = "例如太陽能與風力發電。優點是取之不盡、可自然再生，且發電過程碳排放量極低，對環境友善。",
                keywords = listOf("太陽能", "風力", "水力", "地熱", "再生", "環保", "低碳"),
                explanation = "常見再生能源包含太陽能、風力、水力、地熱與生質能，可減少化石燃料依賴與溫室氣體排放。"
            )
        )
        return saveExamWithDrafts(
            title = "自然常識範例考卷（含四大題型）",
            subject = "自然與生活科技",
            sourceType = ExamSourceType.SAMPLE,
            drafts = drafts,
            timeLimitMinutes = 15
        )
    }

    companion object {
        fun fingerprintOf(type: QuestionType, prompt: String): String {
            val normalized = prompt.lowercase()
                .replace(Regex("[\\s\\p{P}，。！？、：；（）【】「」『』]"), "")
            return "${type.name}:$normalized"
        }
    }
}
