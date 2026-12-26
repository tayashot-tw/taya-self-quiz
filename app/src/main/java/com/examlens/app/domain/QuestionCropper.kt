package com.examlens.app.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.examlens.app.data.model.QuestionDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Pixel crop box (left, top, right, bottom) on a specific 0-based page image.
 */
data class QuestionCropRegion(
    val pageIndex: Int,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

/**
 * Crops individual question regions from exam page bitmaps using:
 * 1) AI-reported normalized bounding box [ymin, xmin, ymax, xmax] (0..1000) when available & valid;
 * 2) Automatic ML Kit OCR line-box matching fallback so BOTH AI mode and Offline mode get clean per-question crops!
 */
object QuestionCropper {

    const val CROP_FILE_PREFIX = "qcrop_"

    fun isCroppedFile(path: String): Boolean {
        return File(path).name.startsWith(CROP_FILE_PREFIX)
    }

    /**
     * Converts normalized [ymin, xmin, ymax, xmax] (0..1000) into a padded pixel crop region.
     */
    fun fromNormalizedBbox(
        pageIndex: Int,
        bbox: List<Int>,
        imageWidth: Int,
        imageHeight: Int
    ): QuestionCropRegion? {
        if (bbox.size != 4 || imageWidth <= 0 || imageHeight <= 0) return null
        val yMin = bbox[0].coerceIn(0, 1000)
        val xMin = bbox[1].coerceIn(0, 1000)
        val yMax = bbox[2].coerceIn(0, 1000)
        val xMax = bbox[3].coerceIn(0, 1000)
        if (yMax - yMin < 15 || xMax - xMin < 40) return null

        val padY = (imageHeight * 0.022f).toInt().coerceAtLeast(18)
        val padX = (imageWidth * 0.025f).toInt().coerceAtLeast(20)

        val top = ((yMin / 1000f) * imageHeight).toInt() - padY
        val bottom = ((yMax / 1000f) * imageHeight).toInt() + padY
        val left = ((xMin / 1000f) * imageWidth).toInt() - padX
        val right = ((xMax / 1000f) * imageWidth).toInt() + padX

        return clampRegion(pageIndex, left, top, right, bottom, imageWidth, imageHeight)
    }

    /**
     * Locates a question on OCR pages by matching its prompt start & option/end text
     * against ML Kit line bounding boxes, bounding the bottom by the next question if present.
     */
    fun locateByOcrLines(
        draft: QuestionDraft,
        nextDraft: QuestionDraft?,
        ocrPages: List<OcrPageResult>
    ): QuestionCropRegion? {
        if (ocrPages.isEmpty()) return null
        val promptNorm = normalizeForMatch(draft.prompt)
        if (promptNorm.length < 3) return null

        val promptAnchor = promptNorm.take(18)
        var bestPage: OcrPageResult? = null
        var bestStartIdx = -1
        var bestScore = 0.0

        // 1. Find the OCR line that genuinely starts this question's prompt
        val startPrefix = promptAnchor.take(minOf(6, promptAnchor.length))
        for (page in ocrPages) {
            for (i in page.lines.indices) {
                val lineNorm = normalizeForMatch(page.lines[i].text)
                if (lineNorm.isEmpty()) continue
                val directScore = similarityMatchScore(promptAnchor, lineNorm)
                val prefixOnThisLine = similarityMatchScore(startPrefix, lineNorm)
                val wrappedScore = if (prefixOnThisLine >= 0.4 && i + 1 < page.lines.size) {
                    similarityMatchScore(promptAnchor, lineNorm + normalizeForMatch(page.lines[i + 1].text)) * 0.95
                } else {
                    0.0
                }
                val score = maxOf(directScore, wrappedScore)
                if (score > bestScore) {
                    bestScore = score
                    bestPage = page
                    bestStartIdx = i
                }
            }
        }

        val page = bestPage ?: return null
        if (bestStartIdx < 0 || bestScore < 0.38) return null

        // 2. Find where this question ends on the same page
        var endIdx = bestStartIdx
        val nextAnchor = nextDraft?.prompt?.let { normalizeForMatch(it).take(16) }.orEmpty()
        val nextStartPrefix = nextAnchor.take(minOf(6, nextAnchor.length))
        val endAnchors = buildList {
            if (promptNorm.length > 18) add(promptNorm.takeLast(14))
            draft.options.forEach { opt ->
                val n = normalizeForMatch(opt)
                if (n.length >= 2) add(n.take(14))
            }
        }

        var stopAtIdx = page.lines.size
        if (nextAnchor.length >= 4) {
            for (j in (bestStartIdx + 1) until page.lines.size) {
                val lineNorm = normalizeForMatch(page.lines[j].text)
                val direct = similarityMatchScore(nextAnchor, lineNorm)
                val prefixHere = similarityMatchScore(nextStartPrefix, lineNorm)
                val wrapped = if (prefixHere >= 0.4 && j + 1 < page.lines.size) {
                    similarityMatchScore(nextAnchor, lineNorm + normalizeForMatch(page.lines[j + 1].text)) * 0.95
                } else {
                    0.0
                }
                if (maxOf(direct, wrapped) >= 0.5) {
                    stopAtIdx = j
                    break
                }
            }
        }

        val searchLimit = minOf(stopAtIdx, bestStartIdx + 18)
        for (j in bestStartIdx until searchLimit) {
            val lineNorm = normalizeForMatch(page.lines[j].text)
            if (endAnchors.any { anchor -> anchor.length >= 2 && similarityMatchScore(anchor, lineNorm) >= 0.45 }) {
                endIdx = j
            }
        }

        // If next question was found right below on the same page, include lines up to just before it
        if (stopAtIdx < page.lines.size && stopAtIdx - 1 > endIdx && (stopAtIdx - bestStartIdx) <= 16) {
            endIdx = stopAtIdx - 1
        }

        val matchedLines = page.lines.subList(bestStartIdx, (endIdx + 1).coerceAtMost(page.lines.size))
        if (matchedLines.isEmpty()) return null

        val padY = (page.imageHeight * 0.024f).toInt().coerceAtLeast(22)
        val padX = (page.imageWidth * 0.03f).toInt().coerceAtLeast(24)

        val minTop = matchedLines.minOf { it.top } - padY
        val maxBottom = matchedLines.maxOf { it.bottom } + padY
        val minLeft = matchedLines.minOf { it.left } - padX
        val maxRight = matchedLines.maxOf { it.right } + padX

        // Ensure readable horizontal span (avoid overly narrow crops on short lines)
        val width = maxRight - minLeft
        val finalLeft = if (width < page.imageWidth * 0.45f) (minLeft - page.imageWidth * 0.06f).toInt() else minLeft
        val finalRight = if (width < page.imageWidth * 0.45f) (maxRight + page.imageWidth * 0.2f).toInt() else maxRight

        return clampRegion(
            pageIndex = page.pageIndex,
            left = finalLeft,
            top = minTop,
            right = finalRight,
            bottom = maxBottom,
            imageWidth = page.imageWidth,
            imageHeight = page.imageHeight
        )
    }

    /**
     * Generates cropped JPEG files for each question draft and prepends the cropped file path
     * before full-page paths in `sourceImagePaths`.
     */
    suspend fun cropAndAttachQuestions(
        context: Context,
        drafts: List<QuestionDraft>,
        bitmaps: List<Bitmap>,
        fullPagePaths: List<String>,
        ocrPages: List<OcrPageResult>,
        sourceRawText: String
    ): List<QuestionDraft> = withContext(Dispatchers.IO) {
        if (bitmaps.isEmpty() || drafts.isEmpty()) {
            return@withContext drafts.map {
                it.copy(sourceImagePaths = fullPagePaths, sourceRawText = sourceRawText)
            }
        }

        val batchDir = File(context.filesDir, "exam_sources/crops_${System.currentTimeMillis()}").apply {
            mkdirs()
        }

        drafts.mapIndexed { idx, draft ->
            val nextDraft = drafts.getOrNull(idx + 1)

            // 1. Prefer AI bbox if valid
            val aiRegion = if (draft.sourcePageIndex in bitmaps.indices && draft.sourceBbox.size == 4) {
                val bmp = bitmaps[draft.sourcePageIndex]
                fromNormalizedBbox(draft.sourcePageIndex, draft.sourceBbox, bmp.width, bmp.height)
            } else {
                null
            }

            // 2. Fallback to ML Kit OCR line-box matching
            val region = aiRegion ?: locateByOcrLines(draft, nextDraft, ocrPages)

            val croppedPath = if (region != null && region.pageIndex in bitmaps.indices) {
                saveCroppedBitmap(batchDir, idx, bitmaps[region.pageIndex], region)
            } else {
                null
            }

            val combinedPaths = buildList {
                if (croppedPath != null) add(croppedPath)
                if (region != null && region.pageIndex in fullPagePaths.indices) {
                    add(fullPagePaths[region.pageIndex])
                } else {
                    addAll(fullPagePaths)
                }
            }

            draft.copy(
                sourceImagePaths = combinedPaths,
                sourceRawText = sourceRawText
            )
        }
    }

    /**
     * Memory-safe per-page cropper for large multi-page streamed PDFs:
     * decodes ONE saved page JPEG from disk at a time, crops all questions belonging to that page,
     * and immediately recycles the bitmap so peak RAM stays under ~10MB even for 100-page PDFs!
     */
    suspend fun cropAndAttachFromSavedPages(
        context: Context,
        drafts: List<QuestionDraft>,
        savedPagePaths: List<String>,
        ocrPages: List<OcrPageResult>,
        sourceRawText: String
    ): List<QuestionDraft> = withContext(Dispatchers.IO) {
        if (savedPagePaths.isEmpty() || drafts.isEmpty()) {
            return@withContext drafts.map {
                it.copy(sourceImagePaths = savedPagePaths.take(3), sourceRawText = sourceRawText)
            }
        }

        val batchDir = File(context.filesDir, "exam_sources/crops_${System.currentTimeMillis()}").apply {
            mkdirs()
        }

        // 1. Locate crop region for every draft (pure bounding-box math, zero bitmaps in memory)
        val regions = drafts.mapIndexed { idx, draft ->
            locateByOcrLines(draft, drafts.getOrNull(idx + 1), ocrPages)
        }

        // 2. Group draft indices by pageIndex so each page JPEG is decoded AT MOST ONCE
        val indicesByPage = mutableMapOf<Int, MutableList<Int>>()
        regions.forEachIndexed { idx, reg ->
            if (reg != null && reg.pageIndex in savedPagePaths.indices) {
                indicesByPage.getOrPut(reg.pageIndex) { mutableListOf() }.add(idx)
            }
        }

        val croppedPaths = arrayOfNulls<String>(drafts.size)
        for ((pageIdx, draftIndices) in indicesByPage) {
            val pagePath = savedPagePaths[pageIdx]
            val pageBitmap = runCatching { BitmapFactory.decodeFile(pagePath) }.getOrNull() ?: continue
            try {
                for (draftIdx in draftIndices) {
                    val reg = regions[draftIdx] ?: continue
                    val clamped = clampRegion(
                        pageIndex = pageIdx,
                        left = reg.left,
                        top = reg.top,
                        right = reg.right,
                        bottom = reg.bottom,
                        imageWidth = pageBitmap.width,
                        imageHeight = pageBitmap.height
                    ) ?: continue
                    croppedPaths[draftIdx] = saveCroppedBitmap(batchDir, draftIdx, pageBitmap, clamped)
                }
            } finally {
                pageBitmap.recycle()
            }
        }

        drafts.mapIndexed { idx, draft ->
            val reg = regions[idx]
            val crop = croppedPaths[idx]
            val pagePath = reg?.pageIndex?.let { savedPagePaths.getOrNull(it) }
            val paths = buildList {
                if (crop != null) add(crop)
                if (pagePath != null) {
                    add(pagePath)
                } else if (crop == null) {
                    addAll(savedPagePaths.take(3))
                }
            }
            draft.copy(
                sourceImagePaths = paths,
                sourceRawText = sourceRawText
            )
        }
    }

    private fun saveCroppedBitmap(
        dir: File,
        questionIdx: Int,
        source: Bitmap,
        region: QuestionCropRegion
    ): String? {
        return runCatching {
            val w = (region.right - region.left).coerceAtLeast(1)
            val h = (region.bottom - region.top).coerceAtLeast(1)
            val cropped = Bitmap.createBitmap(source, region.left, region.top, w, h)
            val outFile = File(dir, "${CROP_FILE_PREFIX}${questionIdx + 1}.jpg")
            FileOutputStream(outFile).use { fos ->
                cropped.compress(Bitmap.CompressFormat.JPEG, 90, fos)
            }
            if (cropped != source) cropped.recycle()
            outFile.absolutePath
        }.getOrNull()
    }

    private fun clampRegion(
        pageIndex: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        imageWidth: Int,
        imageHeight: Int
    ): QuestionCropRegion? {
        val l = left.coerceIn(0, (imageWidth - 2).coerceAtLeast(0))
        val t = top.coerceIn(0, (imageHeight - 2).coerceAtLeast(0))
        val r = right.coerceIn(l + 1, imageWidth)
        val b = bottom.coerceIn(t + 1, imageHeight)
        if (r - l < 24 || b - t < 20) return null
        return QuestionCropRegion(pageIndex, l, t, r, b)
    }

    private fun normalizeForMatch(text: String): String {
        return text.lowercase()
            .replace(Regex("""[\s\p{P}，。！？、：；（）【】「」『』＿_]"""), "")
    }

    private fun similarityMatchScore(needle: String, haystack: String): Double {
        if (needle.isEmpty() || haystack.isEmpty()) return 0.0
        if (haystack.contains(needle)) return 1.0
        if (needle.length < 2) return 0.0
        var hits = 0
        val total = needle.length - 1
        for (i in 0 until total) {
            if (haystack.contains(needle.substring(i, i + 2))) hits++
        }
        return hits.toDouble() / total.coerceAtLeast(1)
    }
}
