package com.examlens.app.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

data class ImportedDocument(
    val displayName: String,
    val rawText: String = "",
    val pageBitmaps: List<Bitmap> = emptyList(),
    val isJsonBackup: Boolean = false,
    val isPdf: Boolean = false
)

data class StreamedPdfResult(
    val displayName: String,
    val totalPages: Int,
    val processedPages: Int,
    val ocrPages: List<OcrPageResult>,
    val fullText: String,
    val savedPagePaths: List<String>,
    val previewBitmaps: List<Bitmap> // kept only when <= 6 pages for AI vision
)

class DocumentTextExtractor(private val context: Context) {

    /**
     * Persists scanned exam page bitmaps into app-private storage so users can always
     * inspect the original exam pages later when reviewing graded answers or editing questions.
     */
    suspend fun persistSourceBitmaps(bitmaps: List<Bitmap>): List<String> = withContext(Dispatchers.IO) {
        if (bitmaps.isEmpty()) return@withContext emptyList()
        val batchDir = File(context.filesDir, "exam_sources/${System.currentTimeMillis()}").apply {
            mkdirs()
        }
        bitmaps.mapIndexedNotNull { idx, bmp ->
            runCatching {
                val outFile = File(batchDir, "page_${idx + 1}.jpg")
                FileOutputStream(outFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos)
                }
                outFile.absolutePath
            }.getOrNull()
        }
    }

    suspend fun loadImages(uris: List<Uri>): ImportedDocument = withContext(Dispatchers.IO) {
        val bitmaps = uris.mapNotNull { decodeScaledBitmap(it, maxDimension = 2400) }
        val name = uris.firstOrNull()?.let { queryDisplayName(it) } ?: "拍照考卷"
        ImportedDocument(displayName = name, pageBitmaps = bitmaps)
    }

    fun isPdfUri(uri: Uri): Boolean {
        val displayName = queryDisplayName(uri)?.lowercase().orEmpty()
        val mime = context.contentResolver.getType(uri)?.lowercase().orEmpty()
        return mime == "application/pdf" || displayName.endsWith(".pdf")
    }

    fun isJsonUri(uri: Uri): Boolean {
        val displayName = queryDisplayName(uri)?.lowercase().orEmpty()
        val mime = context.contentResolver.getType(uri)?.lowercase().orEmpty()
        return mime == "application/json" || displayName.endsWith(".json")
    }

    fun isZipUri(uri: Uri): Boolean {
        val displayName = queryDisplayName(uri)?.lowercase().orEmpty()
        val mime = context.contentResolver.getType(uri)?.lowercase().orEmpty()
        return mime == "application/zip" ||
            mime == "application/x-zip-compressed" ||
            displayName.endsWith(".zip") ||
            displayName.endsWith(".sqbackup")
    }

    suspend fun readPlainText(uri: Uri): String = withContext(Dispatchers.IO) {
        extractPlainText(uri)
    }

    /**
     * Memory-safe streaming PDF processor: renders ONE page at a time, runs ML Kit OCR on it,
     * saves the JPEG to disk, and immediately recycles the bitmap (supports up to 60 pages with ~8MB RAM!).
     */
    suspend fun processPdfStreaming(
        uri: Uri,
        ocrEngine: OcrEngine,
        maxPages: Int = 100,
        onProgress: (current: Int, total: Int) -> Unit
    ): StreamedPdfResult = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(uri) ?: "匯入PDF考卷"
        val tempFile = File(context.cacheDir, "temp_import_${System.currentTimeMillis()}.pdf")
        val batchDir = File(context.filesDir, "exam_sources/pdf_${System.currentTimeMillis()}").apply { mkdirs() }

        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output -> input.copyTo(output) }
            } ?: error("無法讀取 PDF 檔案串流（請確認檔案存在於本機）")

            if (tempFile.length() == 0L) error("PDF 檔案大小為 0，無法解析")

            val pfd = android.os.ParcelFileDescriptor.open(
                tempFile,
                android.os.ParcelFileDescriptor.MODE_READ_ONLY
            )
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val totalPages = renderer.pageCount
                    if (totalPages <= 0) error("PDF 中沒有任何頁面")
                    val count = minOf(totalPages, maxPages)

                    val ocrPages = mutableListOf<OcrPageResult>()
                    val texts = mutableListOf<String>()
                    val savedPaths = mutableListOf<String>()
                    val previewBitmaps = mutableListOf<Bitmap>()
                    val keepBitmapsForVision = count <= 6

                    for (i in 0 until count) {
                        onProgress(i + 1, count)
                        val bitmap = renderer.openPage(i).use { page ->
                            val targetMax = if (count > 10) 1600f else 1900f
                            val scale = (targetMax / maxOf(page.width, page.height).coerceAtLeast(1))
                                .coerceIn(1.2f, 2.5f)
                            val width = (page.width * scale).toInt().coerceAtLeast(1)
                            val height = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            val canvas = Canvas(bmp)
                            canvas.drawColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            bmp
                        }

                        // Save page JPEG to disk for source preview
                        val outFile = File(batchDir, "page_${i + 1}.jpg")
                        FileOutputStream(outFile).use { fos ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 82, fos)
                        }
                        savedPaths.add(outFile.absolutePath)

                        // OCR this single page immediately
                        val singleDoc = ocrEngine.recognizeBitmapsWithBoxes(listOf(bitmap))
                        val pageRes = singleDoc.pages.firstOrNull()?.copy(pageIndex = i)
                        if (pageRes != null) {
                            ocrPages.add(pageRes)
                            if (pageRes.text.isNotBlank()) texts.add(pageRes.text)
                        }

                        if (keepBitmapsForVision) {
                            previewBitmaps.add(bitmap)
                        } else {
                            bitmap.recycle()
                        }
                    }

                    StreamedPdfResult(
                        displayName = displayName,
                        totalPages = totalPages,
                        processedPages = count,
                        ocrPages = ocrPages,
                        fullText = texts.joinToString("\n\n"),
                        savedPagePaths = savedPaths,
                        previewBitmaps = previewBitmaps
                    )
                }
            }
        } finally {
            tempFile.delete()
        }
    }

    suspend fun loadFile(uri: Uri): ImportedDocument = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(uri) ?: "匯入文件"
        val mime = context.contentResolver.getType(uri)?.lowercase() ?: ""
        val lowerName = displayName.lowercase()

        when {
            mime == "application/json" || lowerName.endsWith(".json") -> {
                val text = extractPlainText(uri)
                ImportedDocument(displayName = displayName, rawText = text, isJsonBackup = true)
            }

            mime.startsWith("image/") || lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") ||
                lowerName.endsWith(".png") || lowerName.endsWith(".webp") -> {
                val bmp = decodeScaledBitmap(uri, maxDimension = 2400)
                ImportedDocument(
                    displayName = displayName,
                    pageBitmaps = listOfNotNull(bmp)
                )
            }

            mime == "application/pdf" || lowerName.endsWith(".pdf") -> {
                ImportedDocument(displayName = displayName, isPdf = true)
            }

            lowerName.endsWith(".docx") ||
                mime == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> {
                val text = extractDocxText(uri)
                ImportedDocument(displayName = displayName, rawText = text)
            }

            else -> {
                val text = extractPlainText(uri)
                ImportedDocument(displayName = displayName, rawText = text)
            }
        }
    }

    private fun decodeScaledBitmap(uri: Uri, maxDimension: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDimension * 2 ||
                bounds.outHeight / sampleSize > maxDimension * 2
            ) {
                sampleSize *= 2
            }

            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null

            val rotated = applyExifOrientation(uri, decoded)
            scaleDownIfNeeded(rotated, maxDimension)
        }.getOrNull()
    }

    private fun applyExifOrientation(uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }

        val fixed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (fixed != bitmap) bitmap.recycle()
        return fixed
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val maxSide = maxOf(w, h)
        if (maxSide <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / maxSide.toFloat()
        val matrix = Matrix().apply { postScale(ratio, ratio) }
        val scaled = Bitmap.createBitmap(bitmap, 0, 0, w, h, matrix, true)
        if (scaled != bitmap) bitmap.recycle()
        return scaled
    }

    private fun renderPdfToBitmaps(uri: Uri, maxPages: Int): List<Bitmap> {
        val tempFile = File(context.cacheDir, "temp_import_${System.currentTimeMillis()}.pdf")
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output -> input.copyTo(output) }
            } ?: return emptyList()

            val pfd = android.os.ParcelFileDescriptor.open(
                tempFile,
                android.os.ParcelFileDescriptor.MODE_READ_ONLY
            )
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val count = minOf(renderer.pageCount, maxPages)
                    val list = mutableListOf<Bitmap>()
                    for (i in 0 until count) {
                        renderer.openPage(i).use { page ->
                            val scale = (2200f / maxOf(page.width, page.height).coerceAtLeast(1))
                                .coerceIn(1.5f, 3.0f)
                            val width = (page.width * scale).toInt().coerceAtLeast(1)
                            val height = (page.height * scale).toInt().coerceAtLeast(1)
                            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            val canvas = Canvas(bitmap)
                            canvas.drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            list.add(bitmap)
                        }
                    }
                    list
                }
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            tempFile.delete()
        }
    }

    private fun extractDocxText(uri: Uri): String {
        val sb = StringBuilder()
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name == "word/document.xml") {
                        val xmlBytes = readZipEntryBytes(zip)
                        parseWordXml(xmlBytes, sb)
                        break
                    }
                    entry = zip.nextEntry
                }
            }
        }
        return sb.toString().trim()
    }

    private fun readZipEntryBytes(zip: ZipInputStream): ByteArray {
        val baos = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var len: Int
        while (zip.read(buffer).also { len = it } > 0) {
            baos.write(buffer, 0, len)
        }
        return baos.toByteArray()
    }

    private fun parseWordXml(xmlBytes: ByteArray, out: StringBuilder) {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(xmlBytes.inputStream(), "UTF-8")
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "w:t", "t" -> {
                            out.append(parser.nextText())
                        }
                        "w:br", "br" -> out.append("\n")
                        "w:tab", "tab" -> out.append(" ")
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "w:p" || parser.name == "p") {
                        out.append("\n")
                    }
                }
            }
            event = parser.next()
        }
    }

    private fun extractPlainText(uri: Uri): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return ""
        val utf8 = bytes.toString(Charsets.UTF_8)
        return if (utf8.contains('\uFFFD')) {
            runCatching { String(bytes, charset("Big5")) }.getOrDefault(utf8)
        } else {
            utf8
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }
}
