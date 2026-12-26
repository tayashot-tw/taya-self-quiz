package com.examlens.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.examlens.app.data.model.QuestionDraft
import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.data.model.QuestionType
import com.examlens.app.ui.components.FriendlyEmptyState
import com.examlens.app.ui.components.QuestionEditDialog
import com.examlens.app.ui.components.QuestionTypeBadge
import com.examlens.app.ui.theme.BorderLight
import com.examlens.app.ui.theme.BrandBlue
import com.examlens.app.ui.theme.BrandBlueLight
import com.examlens.app.ui.theme.EssayPurple
import com.examlens.app.ui.theme.EssayPurpleBg
import com.examlens.app.ui.theme.FillAmber
import com.examlens.app.ui.theme.FillAmberBg
import com.examlens.app.ui.theme.TextPrimary
import com.examlens.app.ui.theme.TextSecondary
import com.examlens.app.ui.theme.TfGreen
import com.examlens.app.ui.theme.TfGreenBg
import com.examlens.app.ui.theme.WrongRed
import com.examlens.app.ui.viewmodel.MainViewModel
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExamDetailScreen(
    examId: Long,
    viewModel: MainViewModel,
    onBack: () -> Unit,
    onStartExam: (Long) -> Unit,
    onGoScanReview: () -> Unit
) {
    val context = LocalContext.current
    val allExams by viewModel.exams.collectAsState()
    val allQuestions by viewModel.allQuestions.collectAsState()
    val isBusyGlobal by viewModel.isBusyGlobal.collectAsState()

    LaunchedEffect(examId) {
        viewModel.openExamManager(examId)
    }

    val currentExam = remember(allExams, examId) {
        allExams.firstOrNull { it.id == examId }
    }
    val questions = remember(allQuestions, examId) {
        allQuestions
            .filter { it.examId == examId }
            .sortedWith(compareBy({ it.orderIndex }, { it.id }))
    }

    var selectedTypeFilter by remember { mutableStateOf<QuestionType?>(null) }
    var pendingCameraUriStr by rememberSaveable { mutableStateOf<String?>(null) }
    var showManualAddDialog by remember { mutableStateOf(false) }
    var editingQuestion by remember { mutableStateOf<QuestionEntity?>(null) }
    var showPasteDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    fun prepareAppendTarget() {
        val title = currentExam?.title.orEmpty()
        viewModel.resetScanEditor(keepAppendTarget = false)
        viewModel.setScanAppendTarget(examId, title)
    }

    // Register all ActivityResultLaunchers unconditionally BEFORE any early return
    val takePictureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUriStr?.let { Uri.parse(it) }
        if (success && uri != null) {
            prepareAppendTarget()
            viewModel.importImages(listOf(uri))
            onGoScanReview()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = createDetailCameraUri(context)
            pendingCameraUriStr = uri.toString()
            takePictureLauncher.launch(uri)
        } else {
            viewModel.showMessage("需要相機權限才能拍照加題，您也可以改用「選圖加題」")
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            prepareAppendTarget()
            viewModel.importImages(uris)
            onGoScanReview()
        }
    }

    val documentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            prepareAppendTarget()
            viewModel.importDocument(uri)
            onGoScanReview()
        }
    }

    if (currentExam == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("找不到這份考卷，可能已被刪除。", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onBack, shape = RoundedCornerShape(12.dp)) {
                Text("返回考卷列表")
            }
        }
        return
    }

    fun launchCameraAdd() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            val uri = createDetailCameraUri(context)
            pendingCameraUriStr = uri.toString()
            takePictureLauncher.launch(uri)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val shownQuestions = remember(questions, selectedTypeFilter) {
        if (selectedTypeFilter == null) questions else questions.filter { it.type == selectedTypeFilter }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header bar
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = currentExam.title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            maxLines = 1,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        IconButton(
                            onClick = { showRenameDialog = true },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = "修改名稱", tint = TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        text = "${currentExam.subject} · 目前共 ${questions.size} 題",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                }
                IconButton(
                    onClick = {
                        viewModel.exportFullBackup(
                            selectedExamIds = setOf(currentExam.id),
                            includeWrongRecords = false
                        ) { summary ->
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                summary.file
                            )
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/zip"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_SUBJECT, "${currentExam.title}－題庫備份（含原圖）")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "儲存或分享「${currentExam.title}」備份 (.zip)"))
                        }
                    },
                    enabled = questions.isNotEmpty() && !isBusyGlobal
                ) {
                    Icon(Icons.Rounded.Backup, contentDescription = "單獨備份此題庫", tint = BrandBlue)
                }
                Button(
                    onClick = { onStartExam(currentExam.id) },
                    enabled = questions.isNotEmpty(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("開考")
                }
            }
        }

        // Prominent "Add More Questions to This Bank" Action Panel
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = BrandBlueLight),
                border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.3f)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "➕ 繼續加題到這份題庫",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = BrandBlue
                    )
                    Text(
                        "隨時都能用拍照、相簿圖片、文件、貼字或手動輸入追加新題目！",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickAddTile(
                            label = "拍照加題",
                            icon = Icons.Rounded.CameraAlt,
                            color = BrandBlue,
                            bg = Color.White,
                            modifier = Modifier.weight(1f),
                            onClick = { launchCameraAdd() }
                        )
                        QuickAddTile(
                            label = "選圖加題",
                            icon = Icons.Rounded.PhotoLibrary,
                            color = TfGreen,
                            bg = Color.White,
                            modifier = Modifier.weight(1f),
                            onClick = { galleryLauncher.launch("image/*") }
                        )
                        QuickAddTile(
                            label = "文件加題",
                            icon = Icons.Rounded.Description,
                            color = FillAmber,
                            bg = Color.White,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                documentLauncher.launch(
                                    arrayOf(
                                        "application/pdf",
                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                        "text/plain",
                                        "image/*"
                                    )
                                )
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickAddTile(
                            label = "貼上文字加題",
                            icon = Icons.Rounded.TextFields,
                            color = EssayPurple,
                            bg = Color.White,
                            modifier = Modifier.weight(1f),
                            onClick = { showPasteDialog = true }
                        )
                        QuickAddTile(
                            label = "手動新增單題",
                            icon = Icons.Rounded.AddCircleOutline,
                            color = TfGreen,
                            bg = TfGreenBg,
                            modifier = Modifier.weight(1f),
                            onClick = { showManualAddDialog = true }
                        )
                    }
                }
            }
        }

        // Question type filter chips
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = selectedTypeFilter == null,
                    onClick = { selectedTypeFilter = null },
                    label = { Text("全部 (${questions.size})") }
                )
                QuestionType.entries.forEach { t ->
                    val cnt = questions.count { it.type == t }
                    if (cnt > 0) {
                        FilterChip(
                            selected = selectedTypeFilter == t,
                            onClick = { selectedTypeFilter = if (selectedTypeFilter == t) null else t },
                            label = { Text("${t.shortLabel} ($cnt)") }
                        )
                    }
                }
            }
        }

        if (shownQuestions.isEmpty()) {
            item {
                FriendlyEmptyState(
                    icon = Icons.Rounded.Quiz,
                    title = "目前還沒有題目",
                    description = "點上方「拍照加題」、「選圖加題」或「手動新增單題」就能立刻擴充這份題庫！"
                )
            }
        } else {
            itemsIndexed(shownQuestions, key = { _, q -> q.id }) { idx, q ->
                val options = remember(q.optionsJson) { viewModel.decodeList(q.optionsJson) }
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, BorderLight),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingQuestion = q }
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("第 ${idx + 1} 題", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = BrandBlue)
                            Spacer(Modifier.width(8.dp))
                            QuestionTypeBadge(q.type)
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = { editingQuestion = q },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = "編輯", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = { viewModel.deleteQuestionFromManagingExam(q.id) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "刪除", tint = WrongRed, modifier = Modifier.size(18.dp))
                            }
                        }

                        Text(q.prompt, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)

                        if (q.type.hasOptions && options.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                options.forEachIndexed { oIdx, opt ->
                                    Text("(${'A' + oIdx}) $opt", fontSize = 13.sp, color = TextSecondary)
                                }
                            }
                        }

                        Text(
                            text = "參考答案：${q.correctAnswer.ifBlank { "尚未設定（點卡片填寫）" }}",
                            color = if (q.correctAnswer.isBlank()) FillAmber else TfGreen,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    if (showManualAddDialog) {
        QuestionEditDialog(
            initial = null,
            onDismiss = { showManualAddDialog = false },
            onSave = { draft ->
                viewModel.addManualQuestionToExam(currentExam.id, draft)
                showManualAddDialog = false
            }
        )
    }

    if (editingQuestion != null) {
        val target = editingQuestion!!
        val initialDraft = remember(target) {
            QuestionDraft(
                tempId = target.id.toString(),
                type = target.type,
                prompt = target.prompt,
                options = viewModel.decodeList(target.optionsJson),
                correctAnswer = target.correctAnswer,
                keywords = viewModel.decodeList(target.keywordsJson),
                explanation = target.explanation
            )
        }
        QuestionEditDialog(
            initial = initialDraft,
            onDismiss = { editingQuestion = null },
            onSave = { updatedDraft ->
                viewModel.updateQuestionInManagingExam(target, updatedDraft)
                editingQuestion = null
            }
        )
    }

    if (showPasteDialog) {
        var pasted by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPasteDialog = false },
            title = { Text("貼上文字加題至「${currentExam.title}」") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("貼上新的題目文字，辨識檢查後會直接追加進這份題庫：", fontSize = 13.sp, color = TextSecondary)
                    OutlinedTextField(
                        value = pasted,
                        onValueChange = { pasted = it },
                        placeholder = { Text("例如：\n1. (O) 地球是圓的。\n2. 台灣最高峰？\n(A) 雪山 (B) 玉山\n答案：B") },
                        minLines = 5,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPasteDialog = false
                        prepareAppendTarget()
                        viewModel.parsePastedText(pasted)
                        onGoScanReview()
                    },
                    enabled = pasted.isNotBlank()
                ) { Text("開始辨識並加題") }
            },
            dismissButton = {
                TextButton(onClick = { showPasteDialog = false }) { Text("取消") }
            }
        )
    }

    if (showRenameDialog) {
        var newTitle by remember(currentExam) { mutableStateOf(currentExam.title) }
        var newSubject by remember(currentExam) { mutableStateOf(currentExam.subject) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("修改考卷資訊") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("考卷／題庫名稱") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newSubject,
                        onValueChange = { newSubject = it },
                        label = { Text("科目分類") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateExamMeta(currentExam, newTitle, newSubject)
                        showRenameDialog = false
                    },
                    enabled = newTitle.isNotBlank()
                ) { Text("儲存") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun QuickAddTile(
    label: String,
    icon: ImageVector,
    color: Color,
    bg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(1.dp, BorderLight),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        }
    }
}

private fun createDetailCameraUri(context: Context): Uri {
    val dir = File(context.cacheDir, "camera").apply { mkdirs() }
    val file = File(dir, "exam_append_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}
