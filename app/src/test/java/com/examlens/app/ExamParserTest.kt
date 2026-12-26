package com.examlens.app

import com.examlens.app.data.model.QuestionType
import com.examlens.app.domain.ExamParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamParserTest {

    @Test
    fun parsesAllFourQuestionTypesAndAnswerKey() {
        val samplePaper = """
            國中自然期中考卷
            一、是非題
            1. (O) 地球繞著太陽公轉一圈大約需要 365 天。
            2. (X) 聲音可以在真空中傳播。

            二、選擇題
            3. 台灣最高峰是哪一座山？
            (A) 雪山 (B) 玉山 (C) 阿里山 (D) 合歡山
            答案：B
            解析：玉山主峰海拔 3952 公尺。

            三、填充題
            4. 水在標準一大氣壓下的沸點是 ____ 度C。
            答案：100

            四、問答題
            5. 請簡述為什麼高山上水比較早沸騰？
            答案：高山氣壓較低，水的沸點會下降。
        """.trimIndent()

        val result = ExamParser.parse(samplePaper)
        assertEquals("國中自然期中考卷", result.suggestedTitle)
        assertEquals("自然科學", result.suggestedSubject)
        assertEquals(5, result.questions.size)

        assertEquals(QuestionType.TRUE_FALSE, result.questions[0].type)
        assertEquals("O", result.questions[0].correctAnswer)

        assertEquals(QuestionType.TRUE_FALSE, result.questions[1].type)
        assertEquals("X", result.questions[1].correctAnswer)

        assertEquals(QuestionType.MULTIPLE_CHOICE, result.questions[2].type)
        assertEquals(4, result.questions[2].options.size)
        assertEquals("B", result.questions[2].correctAnswer)
        assertTrue(result.questions[2].explanation.contains("3952"))

        assertEquals(QuestionType.FILL_IN_BLANK, result.questions[3].type)
        assertEquals("100", result.questions[3].correctAnswer)

        assertEquals(QuestionType.SHORT_ANSWER, result.questions[4].type)
        assertTrue(result.questions[4].correctAnswer.contains("氣壓"))
    }

    @Test
    fun parsesTrailingAnswerKeySection() {
        val text = """
            常識小考
            一、是非題
            1. 太陽從東邊升起。
            2. 一天有 30 小時。

            參考答案：
            1. O  2. X
        """.trimIndent()

        val result = ExamParser.parse(text)
        assertEquals(2, result.questions.size)
        assertEquals("O", result.questions[0].correctAnswer)
        assertEquals("X", result.questions[1].correctAnswer)
    }

    @Test
    fun parsesNumericAndFullWidthOptionsAndBatchOfficialAnswers() {
        val proExam = """
            專業證照模擬卷
            1. 下列何者為正確敘述？
            (1) 甲選項 (2) 乙選項 (3) 丙選項 (4) 丁選項
            2. 下列哪一項符合法規？
            （Ａ）條文一 （Ｂ）條文二 （Ｃ）條文三
        """.trimIndent()

        val parsed = ExamParser.parse(proExam)
        assertEquals(2, parsed.questions.size)
        assertEquals(QuestionType.MULTIPLE_CHOICE, parsed.questions[0].type)
        assertEquals(4, parsed.questions[0].options.size)
        assertEquals(QuestionType.MULTIPLE_CHOICE, parsed.questions[1].type)
        assertEquals(3, parsed.questions[1].options.size)

        val map1 = ExamParser.parseBatchOfficialAnswers("1.C 2.A", 2)
        assertEquals("C", map1[1])
        assertEquals("A", map1[2])

        val map2 = ExamParser.parseBatchOfficialAnswers("B C O X", 4)
        assertEquals("B", map2[1])
        assertEquals("X", map2[4])

        val map3 = ExamParser.parseBatchOfficialAnswers("ACOX", 4)
        assertEquals("A", map3[1])
        assertEquals("O", map3[3])
    }

    @Test
    fun matchesSeparateAnswerKeyImageWithQuestionImagesAndPromotesMultiSelect() {
        // Suppose photo 1 is the answer key sheet and photo 2 is the question sheet (out of order!)
        val answerKeyPage = """
            標準答案表
            1. O   2. B   3. A,C,D
        """.trimIndent()

        val questionPage = """
            能源測驗卷
            1. 地球繞太陽公轉約365天。
            2. 台灣最高峰是哪一座山？
            (A) 雪山 (B) 玉山 (C) 阿里山 (D) 合歡山
            3. 下列哪些屬於再生能源？
            (A) 太陽能 (B) 燃煤 (C) 風力 (D) 地熱 (E) 天然氣
        """.trimIndent()

        val result = ExamParser.parsePages(listOf(answerKeyPage, questionPage))
        assertEquals(3, result.questions.size)
        assertEquals(3, result.matchedAnswerKeyCount)

        assertEquals(QuestionType.TRUE_FALSE, result.questions[0].type)
        assertEquals("O", result.questions[0].correctAnswer)

        assertEquals(QuestionType.MULTIPLE_CHOICE, result.questions[1].type)
        assertEquals("B", result.questions[1].correctAnswer)

        // Question 3 had options and matched multi-letter answer "A,C,D" -> auto-promoted to MULTI_SELECT!
        assertEquals(QuestionType.MULTI_SELECT, result.questions[2].type)
        assertEquals("A,C,D", result.questions[2].correctAnswer)
        assertEquals(5, result.questions[2].options.size)
    }

    @Test
    fun parsesOwnExportedPdfFormatWithAllFiveTypesAndAnswers() {
        val exportedPage1 = """
            班用機槍 （含參考解答）
            科目：5.56公厘班用機槍射擊教範　｜　共 5 題　｜　匯出時間：2026/12/26 12:00　｜　姓名：____________　得分：______

            1. 【是非題】 CLP三合一用油不可塗於握把上。
            (   ) 正確 (O)　　　(   ) 錯誤 (X)
            ▶ 參考答案：O

            2. 【單選題】 瓦斯調節器調至〔N〕處每分鐘可射擊？
            (A) 700至850發
            (B) 750至800發
            (C) 500至600發
            ▶ 參考答案：A
            解析：一般射速為每分鐘 700 至 850 發。
        """.trimIndent()

        val exportedPage2 = """
            3. 【多選題】 下列哪些屬於常見再生能源？
            [  ] (A) 太陽能
            [  ] (B) 燃煤
            [  ] (C) 風力
            ▶ 參考答案：A,C

            4. 【填充題】 水在一大氣壓下的沸點是 ____ 度C。
            作答：________________________________________
            ▶ 參考答案：100

            5. 【問答題】 請簡述造成滑機的主要原因？
            作答區：
            ▶ 參考答案：擊發阻鐵折斷或磨損。
        """.trimIndent()

        assertTrue(ExamParser.isExportedExamFormat(exportedPage1))
        assertTrue(!ExamParser.isLikelyStandaloneAnswerKeyPage(exportedPage1))

        val parsed = ExamParser.parsePages(listOf(exportedPage1, exportedPage2), fallbackTitle = "匯入考卷")
        assertEquals("班用機槍", parsed.suggestedTitle)
        assertEquals(5, parsed.questions.size)

        assertEquals(QuestionType.TRUE_FALSE, parsed.questions[0].type)
        assertEquals("O", parsed.questions[0].correctAnswer)
        assertTrue(!parsed.questions[0].prompt.contains("正確 (O)"))

        assertEquals(QuestionType.MULTIPLE_CHOICE, parsed.questions[1].type)
        assertEquals(3, parsed.questions[1].options.size)
        assertEquals("A", parsed.questions[1].correctAnswer)
        assertTrue(parsed.questions[1].explanation.contains("700"))

        assertEquals(QuestionType.MULTI_SELECT, parsed.questions[2].type)
        assertEquals(3, parsed.questions[2].options.size)
        assertEquals("A,C", parsed.questions[2].correctAnswer)

        assertEquals(QuestionType.FILL_IN_BLANK, parsed.questions[3].type)
        assertEquals("100", parsed.questions[3].correctAnswer)
        assertTrue(!parsed.questions[3].prompt.contains("作答："))

        assertEquals(QuestionType.SHORT_ANSWER, parsed.questions[4].type)
        assertTrue(parsed.questions[4].correctAnswer.contains("擊發阻鐵"))
    }
}
