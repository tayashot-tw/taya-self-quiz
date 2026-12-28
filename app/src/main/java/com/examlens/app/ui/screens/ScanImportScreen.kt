package com.examlens.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.examlens.app.data.model.AnswerSource
import com.examlens.app.data.model.QuestionDraft
import com.examlens.app.data.model.QuestionType
import com.examlens.app.domain.MockExamGenerator
import com.examlens.app.ui.components.BankPicker
import com.examlens.app.ui.components.QuestionEditDialog
import com.examlens.app.ui.components.QuestionTypeBadge
import com.examlens.app.ui.theme.BorderLight
import com.examlens.app.ui.theme.BrandBlue
import com.examlens.app.ui.theme.BrandBlueLight
import com.examlens.app.ui.theme.EssayPurple
import com.examlens.app.ui.theme.EssayPurpleBg
import com.examlens.app.ui.theme.FillAmber
import com.examlens.app.ui.theme.FillAmberBg
import com.examlens.app.ui.theme.TextSecondary
import com.examlens.app.ui.theme.TfGreen
import com.examlens.app.ui.theme.TfGreenBg
import com.examlens.app.ui.theme.WrongRed
import com.examlens.app.ui.viewmodel.MainViewModel
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScanImportScreen(
    viewModel: MainViewModel,
    onExamSaved: (examId: Long, wasAppended: Boolean) -> Unit
) {
    val context = LocalContext.current
    val scanState by viewModel.scanState.collectAsState()
    val aiSettings by viewModel.aiSettings.collectAsState()
    val exams by viewModel.exams.collectAsState()
    val banks = remember(exams) { MockExamGenerator.bankExams(exams) }
    // A user can still explicitly add questions from a practice paper's own detail page.
    val directTarget = exams.firstOrNull { it.id == scanState.targetAppendExamId && !it.sourceType.isBank }

    var pendingCameraUriStr by rememberSaveable { mutableStateOf<String?>(null) }
    var showPasteDialog by remember { mutableStateOf(false) }
    var showRawTextDialog by remember { mutableStateOf(false) }
    var showBatchAnswerDialog by remember { mutableStateOf(false) }
    var editingDraft by remember { mutableStateOf<QuestionDraft?>(null) }
    var showAddQuestionDialog by remember { mutableStateOf(false) }

    val takePictureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUriStr?.let { Uri.parse(it) }
        if (success && uri != null) {
            viewModel.importImages(listOf(uri))
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = createTempCameraUri(context)
            pendingCameraUriStr = uri.toString()
            takePictureLauncher.launch(uri)
        } else {
            viewModel.showMessage("需要相機權限才能拍攝考卷，您也可以改用「相簿選圖」")
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importImages(uris)
        }
    }

    val answerSheetGalleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importAnswerSheetImages(uris)
        }
    }

    val documentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importDocument(uri)
        }
    }

    fun launchCamera() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            val uri = createTempCameraUri(context)
            pendingCameraUriStr = uri.toString()
            takePictureLauncher.launch(uri)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (scanState.isProcessing) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(32.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(48.dp))
                Text(
                    text = scanState.statusText.ifBlank { "正在辨識考卷..." },
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "請稍候片刻，系統正在自動辨識是非、選擇、填充與問答題",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (scanState.canStopLocalAi) {
                    TextButton(onClick = viewModel::stopLocalRecognition) { Text("改用內建離線辨識") }
                }
            }
        }
        return
    }

    val hasResults = scanState.drafts.isNotEmpty() || scanState.rawRecognizedText.isNotBlank()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        if (!hasResults) {
            if (scanState.targetAppendExamId != null) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = BrandBlueLight),
                        border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "📌 本次加題將併入：「${scanState.targetAppendExamTitle}」",
                                fontWeight = FontWeight.Bold,
                                color = BrandBlue,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { viewModel.setScanAppendTarget(null) }) {
                                Text("改建新卷")
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    if (scanState.targetAppendExamId != null) "加題到現有題庫" else "匯入考卷",
                    style = MaterialTheme.typography.headlineMedium
                )
                Spacer(Modifier.height(6.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (aiSettings.isCloudEnabled) FillAmberBg else TfGreenBg
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (aiSettings.isCloudEnabled) FillAmber.copy(alpha = 0.5f) else TfGreen.copy(alpha = 0.4f)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (aiSettings.isCloudEnabled) {
                            "⚠️ 雲端 AI 會將考卷圖片和文字送到外部伺服器。機敏題庫請先到設定切換至內建離線或本機 AI 辨識。"
                        } else if (aiSettings.localModel != null) {
                            val models by viewModel.localModels.state.collectAsState()
                            if (models.ready.contains(aiSettings.localModel)) {
                                "本機 AI · Gemma 4 ${aiSettings.localModel} 逐頁整理考題。只採用原卷答案，不上傳考卷。"
                            } else {
                                "${aiSettings.localModel} 尚未下載完成，暫用內建離線辨識。請至 AI 設定繼續下載。"
                            }
                        } else {
                            "🔒 純本機離線安全模式：考卷照片、文件與題庫 100% 在手機本機處理與儲存，不會上傳任何外部伺服器。"
                        },
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = if (aiSettings.isCloudEnabled) Color(0xFF92400E) else Color(0xFF065F46),
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ImportTile(
                        title = "相機拍照",
                        desc = "直接拍實體考卷",
                        icon = Icons.Rounded.CameraAlt,
                        color = BrandBlue,
                        bg = BrandBlueLight,
                        modifier = Modifier.weight(1f),
                        onClick = { launchCamera() }
                    )
                    ImportTile(
                        title = "相簿選圖",
                        desc = "可一次選多張照片",
                        icon = Icons.Rounded.PhotoLibrary,
                        color = TfGreen,
                        bg = TfGreenBg,
                        modifier = Modifier.weight(1f),
                        onClick = { galleryLauncher.launch("image/*") }
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ImportTile(
                        title = "選取文件",
                        desc = "PDF / Word / TXT / 備份",
                        icon = Icons.Rounded.Description,
                        color = FillAmber,
                        bg = FillAmberBg,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            documentLauncher.launch(
                                arrayOf(
                                    "application/pdf",
                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                    "text/plain",
                                    "application/zip",
                                    "application/x-zip-compressed",
                                    "application/json",
                                    "image/*"
                                )
                            )
                        }
                    )
                    ImportTile(
                        title = "貼上文字",
                        desc = "直接貼考題內容",
                        icon = Icons.Rounded.TextFields,
                        color = EssayPurple,
                        bg = EssayPurpleBg,
                        modifier = Modifier.weight(1f),
                        onClick = { showPasteDialog = true }
                    )
                }
            }

            if (aiSettings.isCloudEnabled) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        border = BorderStroke(1.dp, BorderLight),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("原卷無答案時，由 AI 試填參考答案", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(
                                    "專業證照／國考建議關閉，避免 AI 猜錯答案；可在辨識後「批次貼上官方解答」。",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = scanState.allowAiInferAnswers,
                                onCheckedChange = viewModel::setAllowAiInferAnswers
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, BorderLight),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("小撇步：怎麼拍辨識度最高？", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("1. 題目頁與解答頁在不同圖片？用「相簿選圖」一次全選，系統會自動依題號將答案關聯配對！", style = MaterialTheme.typography.bodyMedium)
                        Text("2. 支援是非、單選、多選（複選）、填充、問答五大題型；專業考卷建議到設定切換「Gemini 3.5 Flash」。", style = MaterialTheme.typography.bodyMedium)
                        Text("3. 辨識完會清楚標示「原卷答案」與「AI 推論參考」，也能補掃解答頁或批次貼上官方正解！", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        } else {
            // Review & Edit parsed questions
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("檢查辨識結果", style = MaterialTheme.typography.titleLarge)
                        if (scanState.recognitionNote.isNotBlank()) {
                            Text(scanState.recognitionNote, fontSize = 13.sp, color = TextSecondary)
                        }
                        Text(
                            text = "共辨識 ${scanState.drafts.size} 題（點題目即可修改內容或答案）",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    TextButton(onClick = { viewModel.resetScanEditor(keepAppendTarget = true) }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("重新匯入")
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, BorderLight),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (banks.isNotEmpty() || directTarget != null) {
                            Text("儲存方式", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = scanState.targetAppendExamId == null,
                                    onClick = { viewModel.setScanAppendTarget(null) },
                                    label = { Text("建立新考卷") }
                                )
                                FilterChip(
                                    selected = scanState.targetAppendExamId != null,
                                    onClick = {
                                        if (scanState.targetAppendExamId == null) {
                                            banks.firstOrNull()?.let { viewModel.setScanAppendTarget(it.id, it.title) }
                                        }
                                    },
                                    label = { Text(if (directTarget == null) "加入現有題庫" else "加入指定練習卷") }
                                )
                            }
                        }

                        if (scanState.targetAppendExamId != null) {
                            if (directTarget != null) {
                                Text("加入練習卷「${directTarget.title}」，不計入原始題庫。", fontSize = 13.sp, color = TextSecondary)
                            } else {
                                Text("選擇要加入的原始題庫", fontSize = 13.sp, color = TextSecondary)
                                BankPicker(exams = banks, selectedId = scanState.targetAppendExamId) { exam ->
                                    if (exam != null) viewModel.setScanAppendTarget(exam.id, exam.title)
                                }
                            }
                        } else {
                            OutlinedTextField(
                                value = scanState.examTitle,
                                onValueChange = viewModel::updateScanTitle,
                                label = { Text("考卷名稱") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = scanState.examSubject,
                                onValueChange = viewModel::updateScanSubject,
                                label = { Text("科目分類") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showAddQuestionDialog = true },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("手動加題", fontSize = 13.sp)
                            }
                            OutlinedButton(
                                onClick = { answerSheetGalleryLauncher.launch("image/*") },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("選圖掃解答頁", fontSize = 13.sp)
                            }
                            OutlinedButton(
                                onClick = { showBatchAnswerDialog = true },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("貼上解答", fontSize = 13.sp)
                            }
                            if (scanState.rawRecognizedText.isNotBlank()) {
                                OutlinedButton(
                                    onClick = { showRawTextDialog = true },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("原文", fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            }

            itemsIndexed(scanState.drafts, key = { _, d -> d.tempId }) { index, draft ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, BorderLight),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingDraft = draft }
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "第 ${index + 1} 題",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = BrandBlue
                            )
                            Spacer(Modifier.width(8.dp))
                            QuestionTypeBadge(draft.type)
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = { editingDraft = draft },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = "編輯", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = { viewModel.deleteDraft(draft.tempId) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "刪除", tint = WrongRed, modifier = Modifier.size(18.dp))
                            }
                        }

                        Text(draft.prompt, style = MaterialTheme.typography.bodyLarge)

                        if (draft.type.hasOptions && draft.options.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                draft.options.forEachIndexed { idx, opt ->
                                    Text(
                                        text = "(${'A' + idx}) $opt",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color(0xFF334155)
                                    )
                                }
                            }
                        }

                        val (ansColor, sourceTag) = when {
                            draft.correctAnswer.isBlank() -> FillAmber to "未附答案（點卡片填入）"
                            draft.answerSource == AnswerSource.AI_INFERRED -> FillAmber to "⚠️ AI 推論參考（專業題請核對）"
                            else -> TfGreen to "✓ 原卷／已確認答案"
                        }
                        Text(
                            text = "答案：${draft.correctAnswer.ifBlank { "尚未設定" }}　[$sourceTag]",
                            color = ansColor,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            item {
                Button(
                    onClick = { viewModel.saveScannedExam(onExamSaved) },
                    enabled = scanState.drafts.isNotEmpty(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (scanState.targetAppendExamId != null) {
                            "加入至「${scanState.targetAppendExamTitle}」（+${scanState.drafts.size} 題）"
                        } else {
                            "儲存成新考卷（共 ${scanState.drafts.size} 題）"
                        },
                        fontSize = 15.sp
                    )
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }

    if (showPasteDialog) {
        var pasted by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPasteDialog = false },
            title = { Text("貼上考卷文字") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("直接貼上包含題號與選項的考卷文字，系統會自動分題與辨識題型：", fontSize = 13.sp, color = TextSecondary)
                    OutlinedTextField(
                        value = pasted,
                        onValueChange = { pasted = it },
                        placeholder = {
                            Text("範例：\n一、是非題\n1. (O) 地球是圓的。\n二、選擇題\n2. 台灣最高峰是？\n(A) 雪山 (B) 玉山 (C) 阿里山\n答案：B")
                        },
                        minLines = 6,
                        maxLines = 12,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPasteDialog = false
                        viewModel.parsePastedText(pasted)
                    },
                    enabled = pasted.isNotBlank()
                ) { Text("開始辨識") }
            },
            dismissButton = {
                TextButton(onClick = { showPasteDialog = false }) { Text("取消") }
            }
        )
    }

    if (showBatchAnswerDialog) {
        var answerSheet by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBatchAnswerDialog = false },
            title = { Text("批次貼上官方標準解答") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "可直接貼上官方解答，自動對應第 1 ~ ${scanState.drafts.size} 題並標記為「已確認答案」：",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = answerSheet,
                        onValueChange = { answerSheet = it },
                        placeholder = { Text("支援格式：\n• 1.A 2.C 3.B 4.O 5.X\n• 或直接依序貼：A C B O X\n• 或連打：ACBOX") },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.applyBatchOfficialAnswersToDrafts(answerSheet)
                        showBatchAnswerDialog = false
                    },
                    enabled = answerSheet.isNotBlank()
                ) { Text("一鍵套用解答") }
            },
            dismissButton = {
                TextButton(onClick = { showBatchAnswerDialog = false }) { Text("取消") }
            }
        )
    }

    if (showRawTextDialog) {
        AlertDialog(
            onDismissRequest = { showRawTextDialog = false },
            title = { Text("辨識出來的原始文字") },
            text = {
                OutlinedTextField(
                    value = scanState.rawRecognizedText,
                    onValueChange = {},
                    readOnly = true,
                    minLines = 8,
                    maxLines = 15,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = { showRawTextDialog = false }) { Text("關閉") }
            }
        )
    }

    if (editingDraft != null) {
        QuestionEditDialog(
            initial = editingDraft,
            onDismiss = { editingDraft = null },
            onSave = { updated ->
                viewModel.updateDraft(updated)
                editingDraft = null
            }
        )
    }

    if (showAddQuestionDialog) {
        QuestionEditDialog(
            initial = null,
            onDismiss = { showAddQuestionDialog = false },
            onSave = { newDraft ->
                viewModel.updateDraft(newDraft)
                showAddQuestionDialog = false
            }
        )
    }
}

@Composable
private fun ImportTile(
    title: String,
    desc: String,
    icon: ImageVector,
    color: Color,
    bg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BorderLight),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(bg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(30.dp))
            }
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(desc, fontSize = 12.sp, color = TextSecondary)
        }
    }
}

private fun createTempCameraUri(context: Context): Uri {
    val dir = File(context.cacheDir, "camera").apply { mkdirs() }
    val file = File(dir, "exam_photo_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}
