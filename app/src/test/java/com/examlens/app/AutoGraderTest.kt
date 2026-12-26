package com.examlens.app

import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.data.model.QuestionType
import com.examlens.app.domain.AutoGrader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoGraderTest {

    private val grader = AutoGrader()

    @Test
    fun gradesTrueFalseAndMultipleChoiceAccurately() {
        val tfQ = QuestionEntity(
            id = 1, examId = 1, type = QuestionType.TRUE_FALSE,
            prompt = "測試是非", correctAnswer = "O"
        )
        assertTrue(grader.gradeLocally(tfQ, "對", emptyList()).isCorrect)
        assertFalse(grader.gradeLocally(tfQ, "X", emptyList()).isCorrect)

        val mcQ = QuestionEntity(
            id = 2, examId = 1, type = QuestionType.MULTIPLE_CHOICE,
            prompt = "測試選擇", correctAnswer = "B"
        )
        assertTrue(grader.gradeLocally(mcQ, "b", emptyList()).isCorrect)
        assertFalse(grader.gradeLocally(mcQ, "A", emptyList()).isCorrect)
    }

    @Test
    fun gradesFillInBlankWithMultipleBlanksAndSynonyms() {
        val multiBlank = QuestionEntity(
            id = 3, examId = 1, type = QuestionType.FILL_IN_BLANK,
            prompt = "沸點 ____ 冰點 ____", correctAnswer = "100, 0"
        )
        val full = grader.gradeLocally(multiBlank, "100，0", emptyList())
        assertTrue(full.isCorrect)
        assertEquals(1.0, full.scoreRatio, 0.01)

        val partial = grader.gradeLocally(multiBlank, "100, 5", emptyList())
        assertFalse(partial.isCorrect)
        assertEquals(0.5, partial.scoreRatio, 0.01)

        val singleBlank = QuestionEntity(
            id = 4, examId = 1, type = QuestionType.FILL_IN_BLANK,
            prompt = "光合作用吸收 ____", correctAnswer = "二氧化碳"
        )
        assertTrue(grader.gradeLocally(singleBlank, "CO2", listOf("二氧化碳", "CO2")).isCorrect)
    }

    @Test
    fun gradesShortAnswerByKeywords() {
        val essay = QuestionEntity(
            id = 5, examId = 1, type = QuestionType.SHORT_ANSWER,
            prompt = "為什麼高山水早沸騰？",
            correctAnswer = "高山氣壓較低，水的沸點下降。"
        )
        val good = grader.gradeLocally(essay, "因為高山氣壓變低，導致沸點下降", listOf("氣壓", "沸點", "下降"))
        assertTrue(good.isCorrect)
        assertTrue(good.scoreRatio >= 0.8)

        val bad = grader.gradeLocally(essay, "因為風太大", listOf("氣壓", "沸點", "下降"))
        assertFalse(bad.isCorrect)
    }

    @Test
    fun gradesMultiSelectWithExactMissedAndExtraFeedback() {
        val multi = QuestionEntity(
            id = 6, examId = 1, type = QuestionType.MULTI_SELECT,
            prompt = "哪些是再生能源？",
            correctAnswer = "A,C,D"
        )

        val exact = grader.gradeLocally(multi, "D,A,C", emptyList())
        assertTrue(exact.isCorrect)
        assertEquals(1.0, exact.scoreRatio, 0.01)

        val missedOne = grader.gradeLocally(multi, "A,C", emptyList())
        assertFalse(missedOne.isCorrect)
        assertTrue(missedOne.scoreRatio > 0.0 && missedOne.scoreRatio < 1.0)
        assertTrue(missedOne.feedback.contains("漏選"))

        val wrongExtra = grader.gradeLocally(multi, "A,B,C,D", emptyList())
        assertFalse(wrongExtra.isCorrect)
        assertEquals(0.0, wrongExtra.scoreRatio, 0.01)
        assertTrue(wrongExtra.feedback.contains("誤選"))
    }
}
