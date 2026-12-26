package com.examlens.app.domain

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.examlens.app.data.model.ExamEntity
import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.data.model.QuestionType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exports any exam (including auto-compiled wrong-question exams) into a clean, printable A4 PDF.
 */
class ExamPdfExporter(private val context: Context) {

    suspend fun exportExamToPdf(
        exam: ExamEntity,
        questions: List<QuestionEntity>,
        decodeOptions: (String) -> List<String>,
        includeAnswers: Boolean
    ): File = withContext(Dispatchers.IO) {
        val pdf = PdfDocument()
        val pageWidth = 595 // A4 at 72 dpi
        val pageHeight = 842
        val margin = 42f
        val contentWidth = (pageWidth - margin * 2).toInt()

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E3A8A")
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 10.5f
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 11.5f
        }
        val answerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#047857")
            textSize = 10.5f
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1f
        }

        var pageNumber = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas = page.canvas
        var y = margin

        fun newPage() {
            pdf.finishPage(page)
            pageNumber++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            canvas = page.canvas
            y = margin
        }

        fun drawWrapped(text: String, paint: TextPaint, indent: Float = 0f, bottomGap: Float = 6f) {
            val width = (contentWidth - indent.toInt()).coerceAtLeast(100)
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(3f, 1f)
                .build()
            if (y + layout.height > pageHeight - margin) {
                newPage()
            }
            canvas.save()
            canvas.translate(margin + indent, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + bottomGap
        }

        // Header
        val suffix = if (includeAnswers) "（含參考解答）" else "（測驗卷）"
        drawWrapped("${exam.title} $suffix", titlePaint, bottomGap = 4f)
        val dateStr = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date())
        drawWrapped(
            "科目：${exam.subject}　｜　共 ${questions.size} 題　｜　匯出時間：$dateStr　｜　姓名：____________　得分：______",
            subtitlePaint,
            bottomGap = 10f
        )
        canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
        y += 14f

        // Questions
        questions.forEachIndexed { idx, q ->
            val header = "${idx + 1}. 【${q.type.label}】 ${q.prompt}"
            drawWrapped(header, bodyPaint, bottomGap = 4f)

            when (q.type) {
                QuestionType.TRUE_FALSE -> {
                    drawWrapped("(   ) 正確 (O)　　　(   ) 錯誤 (X)", subtitlePaint, indent = 16f, bottomGap = 6f)
                }
                QuestionType.MULTIPLE_CHOICE -> {
                    val opts = decodeOptions(q.optionsJson)
                    opts.forEachIndexed { optIdx, optText ->
                        val letter = ('A' + optIdx)
                        drawWrapped("($letter) $optText", bodyPaint, indent = 16f, bottomGap = 3f)
                    }
                    y += 4f
                }
                QuestionType.MULTI_SELECT -> {
                    val opts = decodeOptions(q.optionsJson)
                    opts.forEachIndexed { optIdx, optText ->
                        val letter = ('A' + optIdx)
                        drawWrapped("[  ] ($letter) $optText", bodyPaint, indent = 16f, bottomGap = 3f)
                    }
                    y += 4f
                }
                QuestionType.FILL_IN_BLANK -> {
                    drawWrapped("作答：________________________________________", subtitlePaint, indent = 16f, bottomGap = 8f)
                }
                QuestionType.SHORT_ANSWER -> {
                    drawWrapped("作答區：", subtitlePaint, indent = 16f, bottomGap = 4f)
                    repeat(3) {
                        if (y + 18f > pageHeight - margin) newPage()
                        canvas.drawLine(margin + 16f, y + 12f, pageWidth - margin, y + 12f, linePaint)
                        y += 18f
                    }
                    y += 4f
                }
            }

            if (includeAnswers) {
                val ansText = buildString {
                    append("▶ 參考答案：${q.correctAnswer.ifBlank { "無" }}")
                    if (q.explanation.isNotBlank()) {
                        append("\n   解析：${q.explanation}")
                    }
                }
                drawWrapped(ansText, answerPaint, indent = 16f, bottomGap = 8f)
            }
            y += 6f
        }

        pdf.finishPage(page)

        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeTitle = exam.title.replace(Regex("""[\\/:*?"<>|\s]+"""), "_").take(30)
        val outFile = File(exportsDir, "${safeTitle}_${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { fos ->
            pdf.writeTo(fos)
        }
        pdf.close()
        outFile
    }
}
