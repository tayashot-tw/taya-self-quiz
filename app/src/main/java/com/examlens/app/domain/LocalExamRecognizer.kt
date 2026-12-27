package com.examlens.app.domain

import android.content.Context
import android.os.Build
import com.examlens.app.data.model.LocalModel
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class LocalRecognition(val exam: ParsedExamResult?, val message: String)

/** One engine per import. No remote client or account is available to this recognizer. */
class LocalExamRecognizer(private val context: Context, private val store: ModelStore) {
    private val lock = Mutex()
    val supported = Build.SUPPORTED_64_BIT_ABIS.any { it == "arm64-v8a" || it == "x86_64" } &&
        android.os.Process.is64Bit()

    suspend fun remove(model: LocalModel) = withContext(Dispatchers.IO) {
        lock.withLock { store.remove(model) }
    }

    suspend fun test(model: LocalModel): String {
        val sample = "1. 下列哪個是水果？\nA. 蘋果\nB. 鉛筆"
        val result = recognize(model, listOf(sample), emptyList(), "測試", {})
        val q = result.exam?.questions?.singleOrNull()
        return if (q != null && q.options == listOf("蘋果", "鉛筆")) {
            "測試通過，${result.message}。已核對範例題目與兩個選項。"
        } else {
            "測試未通過。${result.message}"
        }
    }

    suspend fun recognize(
        model: LocalModel,
        pages: List<String>,
        images: List<String>,
        title: String,
        progress: (String) -> Unit,
        stop: () -> Boolean = { false }
    ): LocalRecognition = withContext(Dispatchers.IO) {
        lock.withLock {
            fun fallback(reason: String) = LocalRecognition(null, "$reason，改用內建離線辨識。")
            if (!supported) return@withLock fallback("這台裝置不支援本機模型")
            if (!store.installed(model)) return@withLock fallback("$model 尚未下載完成")
            if (pages.all { it.isBlank() || ExamParser.isLikelyStandaloneAnswerKeyPage(it) }) {
                return@withLock fallback("僅有解答頁或無可核對的文字")
            }
            val scope = currentCoroutineContext()
            for (gpu in listOf(true, false)) {
                val device = if (gpu) "GPU" else "CPU"
                if (stop()) return@withLock fallback("已停止本機 AI")
                scope.ensureActive()
                progress("正在載入 Gemma 4 $model（$device）…")
                try {
                    // On a driver failure retry using CPU with OCR text alone.
                    val vision = gpu && images.isNotEmpty()
                    val config = EngineConfig(
                        modelPath = store.file(model).absolutePath,
                        backend = if (gpu) Backend.GPU() else Backend.CPU(),
                        visionBackend = if (vision) Backend.GPU() else null,
                        maxNumTokens = 6144,
                        cacheDir = context.cacheDir.absolutePath
                    )
                    Engine(config).use { engine ->
                        engine.initialize()
                        val layouts = mutableListOf<String>()
                        var accepted = 0
                        var rejected = 0
                        pages.forEachIndexed { index, raw ->
                            if (raw.isBlank() || ExamParser.isLikelyStandaloneAnswerKeyPage(raw)) {
                                layouts.add(raw)
                                return@forEachIndexed
                            }
                            val chunks = LocalExamLayout.chunks(raw)
                            val pieces = chunks.mapIndexed { part, chunk ->
                                scope.ensureActive()
                                if (stop()) return@withLock fallback("已停止本機 AI")
                                val sub = if (chunks.size > 1) "，第 ${part + 1}/${chunks.size} 段" else ""
                                progress("$model（$device）正在整理第 ${index + 1}/${pages.size} 頁$sub…")
                                val path = if (vision && chunks.size == 1) images.getOrNull(index) else null
                                val response = readPage(engine, chunk, path)
                                val checked = LocalExamLayout.checkedPage(chunk, response)
                                if (checked != null) accepted++ else rejected++
                                checked ?: chunk
                            }
                            layouts.add(pieces.joinToString("\n"))
                        }
                        if (stop()) return@withLock fallback("已停止本機 AI")
                        val exam = if (accepted > 0) LocalExamLayout.finalize(pages, layouts, title) else null
                        if (exam == null) return@withLock fallback("$model 的結果未通過原卷比對")
                        val extra = if (rejected > 0) "，另有 $rejected 段保留內建辨識結果" else ""
                        return@withLock LocalRecognition(exam, "本機 $model（$device）已整理 $accepted 段$extra")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: LinkageError) {
                    return@withLock fallback("手機不支援此推論引擎")
                } catch (_: OutOfMemoryError) {
                    return@withLock fallback("可用記憶體不足")
                } catch (_: Exception) {
                    // Do not log model input, paths or exceptions containing exam text.
                    if (!gpu) return@withLock fallback("$model 無法執行，請關閉其他應用程式再試")
                }
            }
            fallback("本機模型無法載入")
        }
    }

    private fun readPage(engine: Engine, raw: String, path: String?): String {
        val config = ConversationConfig(
            samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.1),
            maxOutputToken = 2700
        )
        // A fresh conversation keeps previous pages out of the context and bounds memory.
        return engine.createConversation(config).use { session ->
            val inputs = buildList {
                if (path != null && File(path).isFile) add(Content.ImageFile(path))
                add(Content.Text(LocalExamLayout.instruction(raw)))
            }
            session.sendMessage(Contents.of(inputs)).contents.toString()
        }
    }
}
