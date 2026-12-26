package com.examlens.app.domain

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class OcrLineBox(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

data class OcrPageResult(
    val pageIndex: Int, // 0-based
    val imageWidth: Int,
    val imageHeight: Int,
    val text: String,
    val lines: List<OcrLineBox>
)

data class OcrDocumentResult(
    val fullText: String,
    val pages: List<OcrPageResult>
)

class OcrEngine {
    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    suspend fun recognizeBitmapsWithBoxes(bitmaps: List<Bitmap>): OcrDocumentResult =
        withContext(Dispatchers.Default) {
            val pages = mutableListOf<OcrPageResult>()
            val texts = mutableListOf<String>()

            bitmaps.forEachIndexed { idx, bitmap ->
                val image = InputImage.fromBitmap(bitmap, 0)
                val result = recognizer.process(image).await()
                val text = result.text.trim()
                if (text.isNotEmpty()) texts.add(text)

                val lineBoxes = mutableListOf<OcrLineBox>()
                for (block in result.textBlocks) {
                    for (line in block.lines) {
                        val rect: Rect = line.boundingBox ?: continue
                        val lineText = line.text.trim()
                        if (lineText.isNotEmpty()) {
                            lineBoxes.add(
                                OcrLineBox(
                                    text = lineText,
                                    left = rect.left,
                                    top = rect.top,
                                    right = rect.right,
                                    bottom = rect.bottom
                                )
                            )
                        }
                    }
                }
                lineBoxes.sortWith(compareBy({ it.top }, { it.left }))

                pages.add(
                    OcrPageResult(
                        pageIndex = idx,
                        imageWidth = bitmap.width,
                        imageHeight = bitmap.height,
                        text = text,
                        lines = lineBoxes
                    )
                )
            }

            OcrDocumentResult(
                fullText = texts.joinToString("\n\n"),
                pages = pages
            )
        }
}
