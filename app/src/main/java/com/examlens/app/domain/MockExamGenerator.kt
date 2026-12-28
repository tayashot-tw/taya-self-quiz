package com.examlens.app.domain

import com.examlens.app.data.model.QuestionDraft
import com.examlens.app.data.model.ExamEntity
import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.data.model.QuestionType
import kotlin.random.Random

/**
 * Generates mock exams from existing questions (with option shuffling for multiple choice
 * and automatic answer letter remapping so the mock exam feels fresh even offline!).
 */
object MockExamGenerator {

    // Derived papers keep their snapshots for replay, but never feed the whole bank again.
    fun bankExams(exams: List<ExamEntity>): List<ExamEntity> = exams.filter { it.sourceType.isBank }

    fun bankQuestions(
        exams: List<ExamEntity>, questions: List<QuestionEntity>, sourceExamId: Long? = null
    ): List<QuestionEntity> {
        val bankIds = bankExams(exams).mapTo(hashSetOf()) { it.id }
        if (sourceExamId != null) {
            if (sourceExamId !in bankIds) return emptyList()
            return questions.filter { it.examId == sourceExamId }
        }
        return questions.filter { it.examId in bankIds }
    }

    fun buildOfflineMockDrafts(
        sourceQuestions: List<QuestionEntity>,
        targetCount: Int,
        allowedTypes: Set<QuestionType>,
        shuffleQuestions: Boolean,
        shuffleMcOptions: Boolean,
        decodeOptions: (String) -> List<String>,
        decodeKeywords: (String) -> List<String>,
        random: Random = Random.Default
    ): List<QuestionDraft> {
        val filtered = sourceQuestions.filter { it.type in allowedTypes }
        if (filtered.isEmpty()) return emptyList()

        val ordered = if (shuffleQuestions) filtered.shuffled(random) else filtered
        val selected = ordered.take(targetCount.coerceAtLeast(1))

        return selected.map { q ->
            val options = decodeOptions(q.optionsJson)
            val keywords = decodeKeywords(q.keywordsJson)
            val srcImages = decodeOptions(q.sourceImagePathsJson)
            if (q.type.hasOptions && shuffleMcOptions && options.size >= 2) {
                shuffleChoiceOptions(q, options, keywords, srcImages, random)
            } else {
                QuestionDraft(
                    type = q.type,
                    prompt = q.prompt,
                    options = options,
                    correctAnswer = q.correctAnswer,
                    keywords = keywords,
                    explanation = q.explanation,
                    sourceImagePaths = srcImages,
                    originKey = q.originKey,
                    optionOrder = q.optionOrder,
                    sourceRawText = q.sourceRawText
                )
            }
        }
    }

    private fun shuffleChoiceOptions(
        q: QuestionEntity,
        options: List<String>,
        keywords: List<String>,
        srcImages: List<String>,
        random: Random
    ): QuestionDraft {
        val indexed = options.mapIndexed { idx, text -> idx to text }.shuffled(random)
        val newOptions = indexed.map { it.second }

        val newCorrectAnswer = if (q.type == QuestionType.MULTI_SELECT) {
            val origIndices = Regex("[A-Fa-f]").findAll(q.correctAnswer)
                .map { letterToIndex(it.value) }
                .filter { it in options.indices }
                .toSet()
            if (origIndices.isNotEmpty()) {
                origIndices.mapNotNull { origIdx ->
                    val newPos = indexed.indexOfFirst { it.first == origIdx }
                    if (newPos >= 0) indexToLetter(newPos) else null
                }.sorted().joinToString(",")
            } else {
                q.correctAnswer
            }
        } else {
            val correctIdx = letterToIndex(q.correctAnswer)
            if (correctIdx in options.indices) {
                val newPos = indexed.indexOfFirst { it.first == correctIdx }
                indexToLetter(newPos)
            } else {
                q.correctAnswer
            }
        }
        return QuestionDraft(
            type = q.type,
            prompt = q.prompt,
            options = newOptions,
            originKey = q.originKey,
            optionOrder = QuestionOrigin.shuffle(q.optionOrder, indexed.map { it.first }),
            correctAnswer = newCorrectAnswer,
            keywords = keywords,
            explanation = q.explanation,
            sourceImagePaths = srcImages,
            sourceRawText = q.sourceRawText
        )
    }

    fun letterToIndex(letter: String): Int {
        val ch = letter.trim().uppercase().firstOrNull() ?: return -1
        return if (ch in 'A'..'Z') ch - 'A' else -1
    }

    fun indexToLetter(index: Int): String {
        return if (index in 0..25) ('A' + index).toString() else ""
    }
}
