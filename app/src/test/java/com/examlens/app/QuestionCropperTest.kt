package com.examlens.app

import com.examlens.app.data.model.QuestionDraft
import com.examlens.app.data.model.QuestionType
import com.examlens.app.domain.OcrLineBox
import com.examlens.app.domain.OcrPageResult
import com.examlens.app.domain.QuestionCropper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionCropperTest {

    @Test
    fun convertsNormalizedBboxWithPaddingAndClampsToImageBounds() {
        val region = QuestionCropper.fromNormalizedBbox(
            pageIndex = 0,
            bbox = listOf(200, 50, 400, 950),
            imageWidth = 1000,
            imageHeight = 2000
        )
        assertNotNull(region)
        assertEquals(0, region!!.pageIndex)
        assertTrue(region.top < 400 && region.top >= 340)
        assertTrue(region.bottom > 800 && region.bottom <= 860)
        assertTrue(region.left < 50 && region.left >= 0)
        assertTrue(region.right > 950 && region.right <= 1000)
    }

    @Test
    fun locatesExactQuestionSliceWithoutBleedingIntoAdjacentQuestions() {
        val page = OcrPageResult(
            pageIndex = 0,
            imageWidth = 1000,
            imageHeight = 2000,
            text = "",
            lines = listOf(
                OcrLineBox("1. 地球繞太陽公轉一圈約365天。", 60, 100, 900, 150),
                OcrLineBox("2. 台灣最高峰是哪一座山？", 60, 320, 880, 370),
                OcrLineBox("(A) 雪山 (B) 玉山 (C) 阿里山 (D) 合歡山", 80, 390, 920, 440),
                OcrLineBox("3. 水在標準一大氣壓下的沸點是幾度？", 60, 620, 900, 670)
            )
        )

        val q2 = QuestionDraft(
            type = QuestionType.MULTIPLE_CHOICE,
            prompt = "台灣最高峰是哪一座山？",
            options = listOf("雪山", "玉山", "阿里山", "合歡山"),
            correctAnswer = "B"
        )
        val q3 = QuestionDraft(
            type = QuestionType.SHORT_ANSWER,
            prompt = "水在標準一大氣壓下的沸點是幾度？",
            correctAnswer = "100"
        )

        val region = QuestionCropper.locateByOcrLines(q2, q3, listOf(page))
        assertNotNull(region)
        // Must contain Q2 stem (320) and options (440), but NOT Q1 (150) or Q3 (620)
        assertTrue("top=${region!!.top} should be below Q1", region.top > 200)
        assertTrue("top=${region.top} should include Q2 stem", region.top <= 320)
        assertTrue("bottom=${region.bottom} should include Q2 options", region.bottom >= 440)
        assertTrue("bottom=${region.bottom} should stop before Q3", region.bottom < 560)
    }
}
