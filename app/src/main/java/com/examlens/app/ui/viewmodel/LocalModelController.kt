package com.examlens.app.ui.viewmodel

import android.app.ActivityManager
import android.content.Context
import com.examlens.app.data.model.LocalModel
import com.examlens.app.data.model.RecognitionMode
import com.examlens.app.domain.LocalExamRecognizer
import com.examlens.app.domain.ModelStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

data class ModelStatus(
    val ready: Set<LocalModel> = emptySet(),
    val partial: Map<LocalModel, Long> = emptyMap(),
    val working: LocalModel? = null,
    val downloading: Boolean = false,
    val message: String = ""
)

class LocalModelController(
    context: Context,
    private val scope: CoroutineScope,
    private val select: (RecognitionMode) -> Unit
) {
    private val store = ModelStore(File(context.noBackupFilesDir, "local-models"))
    val recognizer = LocalExamRecognizer(context, store)
    private var job: Job? = null
    private val mutable = MutableStateFlow(snapshot())
    val state = mutable.asStateFlow()
    val recommended = ActivityManager.MemoryInfo().let { info ->
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        if (info.totalMem >= 13L * 1024 * 1024 * 1024) LocalModel.E4B else LocalModel.E2B
    }

    private fun snapshot(message: String = "") = ModelStatus(
        ready = LocalModel.entries.filter(store::installed).toSet(),
        partial = LocalModel.entries.associateWith(store::partialBytes),
        message = message
    )

    fun use(model: LocalModel) {
        if (mutable.value.working != null || !recognizer.supported) return
        // Disable remote processing at the moment of selection, even if the download is interrupted.
        select(RecognitionMode.entries.first { it.model == model })
        if (store.installed(model)) {
            mutable.value = snapshot()
            return
        }
        runTask(model, "正在準備下載 $model…", download = true) {
            var previous = -1
            store.download(model) { bytes ->
                val percent = (bytes * 100 / model.bytes).toInt()
                if (percent != previous) {
                    previous = percent
                    mutable.update {
                        it.copy(
                            partial = it.partial + (model to bytes),
                            message = if (bytes == model.bytes) "正在驗證 $model 檔案…" else "正在下載 $model · $percent%"
                        )
                    }
                }
            }
            "$model 已下載並通過完整性驗證。"
        }
    }

    fun pause() {
        if (mutable.value.downloading) job?.cancel()
    }

    fun test(model: LocalModel) = runTask(model, "正在用範例題測試 $model…") {
        recognizer.test(model)
    }

    fun remove(model: LocalModel, current: LocalModel?) {
        if (mutable.value.working != null) return
        if (model == current) select(RecognitionMode.OFFLINE)
        runTask(model, "正在移除 $model…") {
            recognizer.remove(model)
            "已移除 $model，題庫與原圖均保留。"
        }
    }

    private fun runTask(model: LocalModel, label: String, download: Boolean = false, action: suspend () -> String) {
        if (mutable.value.working != null) return
        mutable.update { it.copy(working = model, downloading = download, message = label) }
        job = scope.launch {
            var message = "下載已暫停，稍後可繼續。"
            try {
                message = action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                message = "下載中斷，請確認網路與剩餘空間，再點繼續下載。"
            } catch (e: IllegalStateException) {
                message = e.message ?: "操作失敗，請再試一次。"
            } catch (_: Exception) {
                message = "模型操作失敗，請稍後再試。"
            } finally {
                mutable.value = snapshot(message)
            }
        }
    }
}
