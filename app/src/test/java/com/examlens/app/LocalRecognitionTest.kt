package com.examlens.app

import com.examlens.app.data.model.AiProvider
import com.examlens.app.data.model.ExamEntity
import com.examlens.app.data.model.ExamSourceType
import com.examlens.app.data.model.LocalModel
import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.data.model.QuestionType
import com.examlens.app.data.model.RecognitionMode
import com.examlens.app.data.prefs.AiSettings
import com.examlens.app.domain.AiExamService
import com.examlens.app.domain.LocalExamLayout
import com.examlens.app.domain.MockExamGenerator
import com.examlens.app.domain.VerifiedModelFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalRecognitionTest {
    @get:Rule val folder = TemporaryFolder()
    private val raw = "1. 下列哪個是水果？\nA. 蘋果\nB. 鉛筆"
    private val layout = raw.replace("1. ", "1. 【單選題】")

    @Test fun localSelectionDisablesRemoteEvenWithSavedKey() = runBlocking {
        val cloud = AiSettings(AiProvider.GEMINI, apiKey = "placeholder")
        assertTrue(cloud.isCloudEnabled)
        for (mode in listOf(RecognitionMode.E2B, RecognitionMode.E4B, RecognitionMode.OFFLINE)) {
            val selected = cloud.copy(mode = mode)
            assertFalse(selected.isCloudEnabled)
            assertEquals(mode, RecognitionMode.restore(mode.name, cloud.provider))
            assertTrue(AiExamService().parseExamWithAi(selected, emptyList(), raw, "範例", false).isFailure)
        }
        assertEquals(RecognitionMode.OFFLINE, AiSettings().mode)
        assertEquals(RecognitionMode.OFFLINE, RecognitionMode.restore("invalid", cloud.provider))
        assertEquals(RecognitionMode.CLOUD, RecognitionMode.restore(null, cloud.provider))
    }

    @Test fun modelSourcesArePinnedAndSizesDoNotOverflow() {
        for (model in LocalModel.entries) {
            assertTrue(model.bytes > Int.MAX_VALUE)
            assertTrue(model.url.startsWith("https://huggingface.co/litert-community/"))
            assertTrue(model.url.endsWith("/${model.revision}/${model.fileName}"))
            assertEquals(64, model.sha256.length)
        }
    }

    @Test fun resumeThenPublishOnlyVerifiedFile() {
        val final = folder.newFile("installed").also { it.delete() }
        val part = folder.newFile("pending")
        val download = VerifiedModelFile(final, part, 3,
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        assertThrows(IllegalStateException::class.java) { download.receive("ab".byteInputStream(), 0) {} }
        assertEquals(2L, part.length())
        assertFalse(final.exists())
        download.receive("c".byteInputStream(), 2) {}
        download.verifyAndInstall {}
        assertEquals("abc", final.readText())
        assertFalse(part.exists())
    }

    @Test fun corruptModelIsNeverPublished() {
        val final = folder.root.resolve("installed")
        val partial = folder.newFile()
        val target = VerifiedModelFile(final, partial, 3, "0".repeat(64))
        target.receive("bad".byteInputStream(), 0) {}
        assertThrows(IllegalStateException::class.java) { target.verifyAndInstall {} }
        assertFalse(partial.exists())
        assertFalse(final.exists())
    }

    @Test fun localLayoutKeepsOriginalAndExternalAnswers() {
        assertEquals(layout, LocalExamLayout.checkedPage(raw, layout))
        val key = "參考答案\n1. A 2. B 3. C"
        val exam = LocalExamLayout.finalize(listOf(raw, key), listOf(layout, key), "卷")!!
        assertEquals(listOf("蘋果", "鉛筆"), exam.questions.single().options)
        assertEquals("A", exam.questions.single().correctAnswer)
        assertNull(LocalExamLayout.finalize(listOf(raw), listOf("$layout\n答案：A"), "卷"))
    }

    @Test fun rejectGuessesChangedOptionsAndTruncatedQuestions() {
        assertNull(LocalExamLayout.checkedPage(raw, layout.replace("1.", "9.")))
        assertNull(LocalExamLayout.checkedPage(raw, "$layout\n答案：A"))
        assertNull(LocalExamLayout.checkedPage(raw, "$layout\nC. 香蕉"))
        assertNull(LocalExamLayout.checkedPage(raw, layout.replace("鉛筆", "香蕉")))
        assertNull(LocalExamLayout.checkedPage(raw + "\n2. 太陽從哪裡升起？", layout))
        assertNull(LocalExamLayout.checkedPage(raw, ""))
    }

    @Test fun malformedOptionMarkersCanBeRecoveredWithoutGeneratingText() {
        val ocr = "1. 下列哪個是水果？\nA｜蘋果\nB｜鉛筆"
        assertEquals(layout, LocalExamLayout.checkedPage(ocr, layout))
        val exam = LocalExamLayout.finalize(listOf(ocr), listOf(layout), "範例")!!
        assertEquals(listOf("蘋果", "鉛筆"), exam.questions.single().options)
        assertEquals("", exam.questions.single().correctAnswer)
    }

    @Test fun longInputSplitsWithoutLosingAnything() {
        val document = (1..250).joinToString("\n") { "$it. 哪一個選項正確？\nA. 甲\nB. 乙" }
        val chunks = LocalExamLayout.chunks(document)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 1700 })
        assertEquals(document, chunks.joinToString(""))
    }

    @Test fun olderSourcesRemainSelectableAfterManyNewPracticePapers() {
        val originals = (1L..12L).map { id ->
            ExamEntity(id = id, title = "同名題庫", sourceType =
                if (id == 1L) ExamSourceType.SAMPLE else ExamSourceType.SCANNED)
        }
        val practice = (13L..52L).map { id ->
            ExamEntity(id = id, title = "同名題庫", sourceType =
                if (id % 2 == 0L) ExamSourceType.MOCK else ExamSourceType.WRONG_REVIEW)
        }
        val exams = (originals + practice).reversed()
        val questions = exams.map {
            QuestionEntity(id = it.id, examId = it.id, type = QuestionType.TRUE_FALSE, prompt = "題目 ${it.id}")
        }
        assertEquals(originals.reversed(), MockExamGenerator.bankExams(exams))
        assertEquals(12, MockExamGenerator.bankQuestions(exams, questions).size)
        assertEquals(listOf(questions.last()), MockExamGenerator.bankQuestions(exams, questions, 1L))
        assertTrue(MockExamGenerator.bankQuestions(exams, questions, 13L).isEmpty())
        assertTrue(MockExamGenerator.bankQuestions(exams, questions, 52L).isEmpty())
        assertTrue(MockExamGenerator.bankQuestions(exams, questions, 99L).isEmpty())
        assertTrue(MockExamGenerator.bankExams(practice).isEmpty())
        assertEquals(52, exams.size)
    }

    @Test fun repeatedMockAndWrongPapersDoNotIncreaseOrBiasBank() {
        val exams = mutableListOf(
            ExamEntity(id = 1, title = "原卷"),
            ExamEntity(id = 2, title = "範例", sourceType = ExamSourceType.SAMPLE)
        )
        val q = QuestionEntity(id = 1, examId = 1, type = QuestionType.SHORT_ANSWER, prompt = "同樣的題目")
        val questions = mutableListOf(q, q.copy(id = 2, examId = 2))
        val initial = questions.toList()
        repeat(5) { i ->
            val id = 3L + i
            exams += ExamEntity(id = id, title = "原卷", sourceType =
                if (i % 2 == 0) ExamSourceType.MOCK else ExamSourceType.WRONG_REVIEW)
            questions += q.copy(examId = id, id = id, prompt = "新題 $id")
            assertEquals(initial, MockExamGenerator.bankQuestions(exams, questions))
        }
        assertTrue(MockExamGenerator.bankQuestions(exams.drop(2), questions).isEmpty())
        assertEquals(7, questions.size)
    }
}
