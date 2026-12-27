package com.examlens.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.examlens.app.data.model.LocalModel
import com.examlens.app.data.model.RecognitionMode
import com.examlens.app.data.prefs.AiSettings
import com.examlens.app.ui.theme.BorderLight
import com.examlens.app.ui.theme.BrandBlue
import com.examlens.app.ui.theme.TextPrimary
import com.examlens.app.ui.theme.TextSecondary
import com.examlens.app.ui.theme.TfGreen
import com.examlens.app.ui.theme.TfGreenBg
import com.examlens.app.ui.theme.WrongRed
import com.examlens.app.ui.viewmodel.MainViewModel

@Composable
internal fun LocalModelCard(viewModel: MainViewModel, settings: AiSettings) {
    val models = viewModel.localModels
    val state by models.state.collectAsState()
    val scan by viewModel.scanState.collectAsState()
    val idle = state.working == null && !scan.isProcessing
    var remove by remember { mutableStateOf<LocalModel?>(null) }
    var resumeCloud by remember { mutableStateOf(false) }
    val current = settings.localModel
    val label = when {
        settings.isCloudEnabled -> "雲端 AI"
        current == null -> "內建離線辨識"
        current in state.ready -> "本機 AI · $current"
        else -> "內建離線辨識（$current 尚未就緒）"
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BorderLight),
        shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("本機 AI 辨識", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = TextPrimary)
            Text("目前使用 $label", color = if (settings.isCloudEnabled) TextPrimary else TfGreen,
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("選一個模型即可。首次從 Hugging Face 下載，建議使用 Wi-Fi。完成後可離線整理考卷，不猜答案，原圖和文字都留在手機。",
                fontSize = 13.sp, lineHeight = 19.sp, color = TextSecondary)
            if (!models.recognizer.supported) {
                Text("本機 AI 需要 64 位元裝置。仍可使用內建離線辨識。", color = WrongRed)
            }
            for (model in LocalModel.entries) {
                val active = current == model
                val installed = model in state.ready
                val bytes = state.partial[model] ?: 0L
                val busy = state.working == model
                val detail = if (model == LocalModel.E2B) "輕量，較省記憶體" else "進階，適合大記憶體手機"
                Card(
                    colors = CardDefaults.cardColors(containerColor = if (active) TfGreenBg else Color.White),
                    border = BorderStroke(1.dp, if (active) TfGreen else BorderLight),
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        val tag = when {
                            active && installed -> "使用中"
                            installed -> "已下載"
                            models.recommended == model -> "推薦"
                            else -> ""
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Gemma 4 $model", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(tag, color = if (installed) TfGreen else BrandBlue, fontSize = 13.sp)
                        }
                        Text("${model.sizeLabel} · $detail", color = TextSecondary, fontSize = 13.sp)
                        if (!installed && (bytes > 0 || busy)) {
                            LinearProgressIndicator(progress = { (bytes.toFloat() / model.bytes).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth())
                        }
                        if (busy) Text(state.message, fontSize = 13.sp, color = BrandBlue)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (busy && state.downloading) {
                                OutlinedButton(onClick = models::pause) { Text("暫停") }
                            } else if (!active || !installed) {
                                val action = when {
                                    installed -> "使用 $model"
                                    bytes > 0 -> "繼續下載"
                                    else -> "下載並使用"
                                }
                                Button(onClick = { models.use(model) }, enabled = idle && models.recognizer.supported) {
                                    Text(action, fontSize = 13.sp)
                                }
                            }
                            if (installed) {
                                OutlinedButton(onClick = { models.test(model) }, enabled = idle) { Text("測試") }
                            }
                            if (installed || bytes > 0) {
                                TextButton(onClick = { remove = model }, enabled = idle) { Text("移除", color = WrongRed) }
                            }
                        }
                    }
                }
            }
            if (state.message.isNotBlank() && state.working == null) {
                Text(state.message, fontSize = 13.sp, color = TextPrimary)
            }
            if (current != null || settings.isCloudEnabled) {
                OutlinedButton(
                    onClick = { viewModel.selectRecognition(RecognitionMode.OFFLINE) },
                    enabled = idle, modifier = Modifier.fillMaxWidth()
                ) { Text("切回內建離線辨識") }
                if (current != null && !settings.hasCloudAccount) {
                    Text("如需設定雲端帳號，請先切回內建離線辨識。", fontSize = 12.sp, color = TextSecondary)
                }
            }
            if (settings.hasCloudAccount && !settings.isCloudEnabled) {
                TextButton(onClick = { resumeCloud = true }, enabled = idle) {
                    Text("切換至已設定的雲端 AI（${settings.provider.label}）")
                }
            }
        }
    }
    remove?.let { model ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("移除 Gemma 4 $model？") },
            text = { Text("只移除模型和未完成的下載，保留題庫和原圖。若正在使用此模型，將切回內建離線辨識。") },
            confirmButton = { TextButton(onClick = { models.remove(model, current); remove = null }) { Text("移除", color = WrongRed) } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("取消") } }
        )
    }
    if (resumeCloud) {
        AlertDialog(
            onDismissRequest = { resumeCloud = false }, title = { Text("切換至雲端 AI？") },
            text = { Text("考卷圖片和文字將送至 ${settings.provider.label} 處理。機敏題庫請維持本機辨識。") },
            confirmButton = { TextButton(onClick = { viewModel.selectRecognition(RecognitionMode.CLOUD); resumeCloud = false }) { Text("啟用雲端") } },
            dismissButton = { TextButton(onClick = { resumeCloud = false }) { Text("取消") } }
        )
    }
}
