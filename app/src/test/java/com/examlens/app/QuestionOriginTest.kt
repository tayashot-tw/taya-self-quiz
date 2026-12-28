package com.examlens.app

import com.examlens.app.data.model.QuestionDraft
import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.data.model.QuestionType
import com.examlens.app.domain.MockExamGenerator
import com.examlens.app.domain.QuestionOrigin
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class QuestionOriginTest {
    private val bank = QuestionDraft(type = QuestionType.MULTIPLE_CHOICE, prompt = "選出正確答案",
        options = listOf("甲", "乙", "丙"), correctAnswer = "A", originKey = "source",
        sourceImagePaths = listOf("qcrop_1.jpg", "page_1.jpg"))
    private val copy = bank.copy(optionOrder = "CAB", options = listOf("丙", "甲", "乙"), correctAnswer = "B")

    @Test fun shuffledAnswerAndTextReturnToTheirOriginalSlots() {
        val updated = copy.copy(prompt = "更正題幹", options = listOf("丙正", "甲", "乙"),
            correctAnswer = "A", explanation = "解析", keywords = listOf("重點"))
        val root = QuestionOrigin.project(copy, updated, bank)!!.original
        assertEquals(listOf("甲", "乙", "丙正"), root.options)
        assertEquals("C", root.correctAnswer)
        assertEquals("更正題幹", root.prompt)
        assertEquals("解析", root.explanation)
        assertEquals(listOf("重點"), root.keywords)
        assertEquals(bank.sourceImagePaths, root.sourceImagePaths)
    }

    @Test fun shuffledMultiSelectAndDuplicateLabelsUsePositions() {
        val root = bank.copy(type = QuestionType.MULTI_SELECT, options = listOf("甲", "甲", "乙"))
        val prior = copy.copy(type = root.type, options = listOf("乙", "甲", "甲"))
        val new = prior.copy(correctAnswer = "A,C", options = listOf("乙", "甲", "甲正"))
        val fixed = QuestionOrigin.project(prior, new, root)!!.original
        assertEquals("B,C", fixed.correctAnswer)
        assertEquals(listOf("甲", "甲正", "乙"), fixed.options)
        assertNull(QuestionOrigin.legacyOrder(prior, root))
    }

    @Test fun newMocksAndNestedShufflesKeepRootAndCorrectIndex() {
        var q = QuestionEntity(id = 2, examId = 1, type = bank.type, prompt = bank.prompt, correctAnswer = "A",
            originKey = "original", optionsJson = "choices")
        var options = bank.options
        repeat(10) { n ->
            val d = MockExamGenerator.buildOfflineMockDrafts(listOf(q), 1, setOf(q.type), false, true,
                { if (it == "choices") options else emptyList() }, { emptyList() }, Random(n))
            // In the next round the stored choice order is the previous draft's order.
            val generated = d.single()
            assertEquals("original", generated.originKey)
            assertEquals(3, generated.options.size)
            assertEquals("甲", generated.options[generated.correctAnswer.single() - 'A'])
            val root = QuestionOrigin.project(generated, generated.copy(correctAnswer = "C"), bank)!!.original
            assertEquals(generated.options[2], bank.options[root.correctAnswer.single() - 'A'])
            options = generated.options
            q = q.copy(optionsJson = "choices", optionOrder = generated.optionOrder, correctAnswer = generated.correctAnswer)
        }
    }

    @Test fun staleExamDoesNotRevertEarlierEditsToUnchangedFields() {
        val latest = bank.copy(prompt = "新版題幹", options = listOf("甲", "乙正", "丙"), explanation = "新說明")
        val saved = QuestionOrigin.project(copy, copy.copy(correctAnswer = "A"), latest)!!.original
        assertEquals(latest.copy(correctAnswer = "C"), saved)
    }

    @Test fun legacyUsesMatchingCropOrExactPromptAndUnambiguousOptions() {
        assertEquals("CAB", QuestionOrigin.legacyOrder(copy.copy(prompt = "舊卷已改過題幹"), bank))
        assertNull(QuestionOrigin.legacyOrder(copy.copy(sourceImagePaths = listOf("qcrop_2.jpg")), bank))
        assertEquals("CAB", QuestionOrigin.legacyOrder(copy.copy(sourceImagePaths = emptyList()), bank))
        assertNull(QuestionOrigin.legacyOrder(copy.copy(options = listOf("丙", "乙", "乙")), bank))
        assertNull(QuestionOrigin.project(copy.copy(optionOrder = "AAA"), copy, bank))
        assertNull(QuestionOrigin.project(copy, copy.copy(correctAnswer = "E"), bank))
    }

    @Test fun noOptionTypesKeepAnswersVerbatim() {
        for (type in listOf(QuestionType.SHORT_ANSWER, QuestionType.FILL_IN_BLANK, QuestionType.TRUE_FALSE)) {
            val original = bank.copy(type = type, options = emptyList(), correctAnswer = "")
            val newAnswer = if (type == QuestionType.TRUE_FALSE) "X" else "ABC，甲乙丙"
            val edit = original.copy(prompt = "新題幹", correctAnswer = newAnswer)
            assertEquals(edit, QuestionOrigin.project(original, edit, original)!!.original)
        }
    }
}
