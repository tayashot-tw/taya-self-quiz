package com.examlens.app

import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.data.model.QuestionType
import com.examlens.app.domain.MockExamGenerator
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class MockExamGeneratorTest {

    private val gson = Gson()
    private fun decode(json: String): List<String> {
        val type = object : TypeToken<List<String>>() {}.type
        return gson.fromJson(json, type) ?: emptyList()
    }

    @Test
    fun shufflingMcOptionsPreservesCorrectAnswerText() {
        val options = listOf("雪山", "玉山", "阿里山", "合歡山")
        val q = QuestionEntity(
            id = 1,
            examId = 1,
            type = QuestionType.MULTIPLE_CHOICE,
            prompt = "台灣最高峰？",
            optionsJson = gson.toJson(options),
            correctAnswer = "B" // 玉山
        )

        repeat(20) { seed ->
            val drafts = MockExamGenerator.buildOfflineMockDrafts(
                sourceQuestions = listOf(q),
                targetCount = 1,
                allowedTypes = setOf(QuestionType.MULTIPLE_CHOICE),
                shuffleQuestions = false,
                shuffleMcOptions = true,
                decodeOptions = ::decode,
                decodeKeywords = { emptyList() },
                random = Random(seed)
            )
            val draft = drafts.first()
            val idx = MockExamGenerator.letterToIndex(draft.correctAnswer)
            assertEquals("玉山", draft.options[idx])
        }
    }

    @Test
    fun shufflingMultiSelectOptionsPreservesAllCorrectAnswerTexts() {
        val options = listOf("太陽能", "燃煤", "風力", "地熱", "天然氣")
        val q = QuestionEntity(
            id = 2,
            examId = 1,
            type = QuestionType.MULTI_SELECT,
            prompt = "哪些是再生能源？",
            optionsJson = gson.toJson(options),
            correctAnswer = "A,C,D" // 太陽能, 風力, 地熱
        )

        repeat(20) { seed ->
            val drafts = MockExamGenerator.buildOfflineMockDrafts(
                sourceQuestions = listOf(q),
                targetCount = 1,
                allowedTypes = setOf(QuestionType.MULTI_SELECT),
                shuffleQuestions = false,
                shuffleMcOptions = true,
                decodeOptions = ::decode,
                decodeKeywords = { emptyList() },
                random = Random(seed)
            )
            val draft = drafts.first()
            val chosenTexts = draft.correctAnswer.split(',')
                .map { draft.options[MockExamGenerator.letterToIndex(it)] }
                .toSet()
            assertEquals(setOf("太陽能", "風力", "地熱"), chosenTexts)
        }
    }
}
