package com.examlens.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.examlens.app.data.model.ExamEntity
import com.examlens.app.data.model.QuestionType
import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.domain.MockExamGenerator
import com.examlens.app.ui.components.BankPicker
import com.examlens.app.ui.components.ExamSourceBadge
import com.examlens.app.ui.components.FriendlyEmptyState
import com.examlens.app.ui.components.formatTimeShort
import com.examlens.app.ui.theme.BorderLight
import com.examlens.app.ui.theme.BrandBlue
import com.examlens.app.ui.theme.EssayPurple
import com.examlens.app.ui.theme.EssayPurpleBg
import com.examlens.app.ui.theme.TextSecondary
import com.examlens.app.ui.theme.WrongRed
import com.examlens.app.ui.viewmodel.MainViewModel
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExamListScreen(
    viewModel: MainViewModel,
    onStartExam: (Long) -> Unit,
    onManageExam: (Long) -> Unit,
    onOpenAttempt: (Long) -> Unit,
    onGoScan: () -> Unit
) {
    val context = LocalContext.current
    val exams by viewModel.exams.collectAsState()
    val allQuestions by viewModel.allQuestions.collectAsState()
    val attempts by viewModel.attempts.collectAsState()
    val aiSettings by viewModel.aiSettings.collectAsState()

    var showMockDialog by remember { mutableStateOf(false) }
    var examToExport by remember { mutableStateOf<ExamEntity?>(null) }
    var examToDelete by remember { mutableStateOf<ExamEntity?>(null) }
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    val banks = remember(exams) { MockExamGenerator.bankExams(exams) }
    val practice = remember(exams) { exams.filterNot { it.sourceType.isBank } }
    val visibleExams = if (selectedTab == 0) banks else practice

    val countByExamId = remember(allQuestions) {
        allQuestions.groupingBy { it.examId }.eachCount()
    }

    fun sharePdf(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享或列印考卷 PDF"))
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item {
            Text("考卷與模擬考", style = MaterialTheme.typography.headlineMedium)
        }

        // Prominent Generate Mock Exam Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = EssayPurpleBg),
                border = BorderStroke(1.dp, EssayPurple.copy(alpha = 0.3f)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "✨ 一鍵生成模擬考",
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = EssayPurple
                        )
                        Text(
                            text = if (aiSettings.isCloudEnabled) {
                                "可選「AI 出全新類似題」或「題庫隨機抽題組卷」"
                            } else {
                                "自動從現有題庫抽題、打亂題序與選項生成新模擬卷"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 13.sp
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = { showMockDialog = true },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("出題")
                    }
                }
            }
        }

        // Sub-tab switcher
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("原始題庫 (${banks.size})", "練習卷 (${practice.size})", "測驗紀錄 (${attempts.size})")
                    .forEachIndexed { index, label ->
                        FilterChip(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            label = { Text(label) }
                        )
                    }
            }
        }

        if (selectedTab != 2) {
            if (visibleExams.isEmpty()) {
                item {
                    if (selectedTab == 0) {
                        FriendlyEmptyState(
                            icon = Icons.Rounded.Quiz,
                            title = "還沒有原始題庫",
                            description = "請先匯入考卷，或回首頁載入範例考卷。",
                            actionLabel = "前往匯入考卷",
                            onAction = onGoScan
                        )
                    } else {
                        FriendlyEmptyState(
                            icon = Icons.Rounded.Quiz,
                            title = "還沒有練習卷",
                            description = "模擬考卷和錯題重組卷會保存在這裡，隨時可以重考。"
                        )
                    }
                }
            } else {
                items(visibleExams, key = { it.id }) { exam ->
                    val qCount = countByExamId[exam.id] ?: 0
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        border = BorderStroke(1.dp, BorderLight),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onManageExam(exam.id) }
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ExamSourceBadge(exam.sourceType)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${exam.subject} · 共 $qCount 題",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                                Spacer(Modifier.weight(1f))
                                IconButton(
                                    onClick = { examToExport = exam },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = "匯出PDF", tint = BrandBlue, modifier = Modifier.size(20.dp))
                                }
                                IconButton(
                                    onClick = { examToDelete = exam },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "刪除", tint = WrongRed, modifier = Modifier.size(20.dp))
                                }
                            }
                            Text(exam.title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(
                                text = "建立於 ${formatTimeShort(exam.createdAt)} · 點此管理或繼續加題",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { onManageExam(exam.id) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("管理 / 加題")
                                }
                                Button(
                                    onClick = { onStartExam(exam.id) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("開始作答")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            if (attempts.isEmpty()) {
                item {
                    FriendlyEmptyState(
                        icon = Icons.Rounded.Quiz,
                        title = "還沒有測驗紀錄",
                        description = "完成一次模擬考並交卷批改後，成績與檢討紀錄就會出現在這裡。"
                    )
                }
            } else {
                items(attempts, key = { it.id }) { attempt ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        border = BorderStroke(1.dp, BorderLight),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenAttempt(attempt.id) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(attempt.examTitle, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(
                                    text = "答對 ${attempt.correctCount} / ${attempt.totalQuestions} 題 · ${formatTimeShort(attempt.finishedAt)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontSize = 13.sp
                                )
                            }
                            Text(
                                text = "${attempt.percentage} 分",
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp,
                                color = if (attempt.percentage >= 60) BrandBlue else WrongRed
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }

    if (showMockDialog) {
        GenerateMockDialog(
            banks = banks,
            questions = allQuestions,
            aiEnabled = aiSettings.isCloudEnabled,
            onDismiss = { showMockDialog = false },
            onGenerate = { sourceId, title, count, types, useAi, shuffle, minutes ->
                showMockDialog = false
                viewModel.generateMockExam(
                    sourceExamId = sourceId,
                    title = title,
                    targetCount = count,
                    allowedTypes = types,
                    useAiNewVariants = useAi,
                    shuffleQuestions = shuffle,
                    timeLimitMinutes = minutes
                ) { newId ->
                    onStartExam(newId)
                }
            }
        )
    }

    if (examToExport != null) {
        val target = examToExport!!
        AlertDialog(
            onDismissRequest = { examToExport = null },
            title = { Text("匯出考卷 PDF") },
            text = { Text("您想匯出哪種版本的「${target.title}」？匯出後可直接列印或分享。") },
            confirmButton = {
                Button(onClick = {
                    examToExport = null
                    viewModel.exportExamPdf(target.id, includeAnswers = false) { sharePdf(it) }
                }) { Text("空白測驗卷") }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    examToExport = null
                    viewModel.exportExamPdf(target.id, includeAnswers = true) { sharePdf(it) }
                }) { Text("含答案解析版") }
            }
        )
    }

    if (examToDelete != null) {
        val target = examToDelete!!
        AlertDialog(
            onDismissRequest = { examToDelete = null },
            title = { Text("刪除考卷？") },
            text = { Text("確定要刪除「${target.title}」嗎？（已收錄進錯題本的題目仍會保留）") },
            confirmButton = {
                Button(onClick = {
                    viewModel.deleteExam(target)
                    examToDelete = null
                }) { Text("確定刪除") }
            },
            dismissButton = {
                TextButton(onClick = { examToDelete = null }) { Text("取消") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenerateMockDialog(
    banks: List<ExamEntity>,
    questions: List<QuestionEntity>,
    aiEnabled: Boolean,
    onDismiss: () -> Unit,
    onGenerate: (
        sourceExamId: Long?,
        title: String,
        targetCount: Int,
        allowedTypes: Set<QuestionType>,
        useAiNewVariants: Boolean,
        shuffleQuestions: Boolean,
        timeLimitMinutes: Int
    ) -> Unit
) {
    var selectedExamId by remember(banks) { mutableStateOf<Long?>(null) }
    val bank = remember(banks, questions) { MockExamGenerator.bankQuestions(banks, questions) }
    val counts = remember(bank) { bank.groupingBy { it.examId }.eachCount() }
    val source = remember(selectedExamId, bank) {
        if (selectedExamId == null) bank else bank.filter { it.examId == selectedExamId }
    }
    val totalQuestionsCount = source.size
    val availableTypes = source.map { it.type }.toSet()
    var title by remember { mutableStateOf("模擬考卷") }
    var countSlider by remember(selectedExamId, totalQuestionsCount) { mutableFloatStateOf(minOf(10, totalQuestionsCount.coerceAtLeast(1)).toFloat()) }
    var selectedTypes by remember(selectedExamId, availableTypes) { mutableStateOf(availableTypes) }
    var useAi by remember { mutableStateOf(aiEnabled) }
    var shuffle by remember { mutableStateOf(true) }
    var timeLimit by remember { mutableStateOf(15) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("生成模擬考卷") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("模擬考名稱") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("出題來源", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                BankPicker(
                    exams = banks,
                    selectedId = selectedExamId,
                    allLabel = "全部題庫（${bank.size} 題）",
                    counts = counts,
                    onSelect = { selectedExamId = it?.id }
                )
                Text(
                    if (bank.isEmpty()) "請先匯入考卷或載入範例考卷。"
                    else "只從原始題庫出題。舊模擬卷和錯題卷可到「練習卷」重考。",
                    fontSize = 12.sp, color = TextSecondary
                )
                Text("包含題型", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuestionType.entries.forEach { t ->
                        val active = t in selectedTypes
                        FilterChip(
                            selected = active,
                            onClick = {
                                selectedTypes = if (active && selectedTypes.size > 1) {
                                    selectedTypes - t
                                } else {
                                    selectedTypes + t
                                }
                            },
                            label = { Text(t.label) }
                        )
                    }
                }

                Text("題數：${countSlider.roundToInt()} 題", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Slider(
                    value = countSlider,
                    onValueChange = { countSlider = it },
                    valueRange = 1f..maxOf(20, totalQuestionsCount).coerceAtMost(40).toFloat()
                )

                Text("測驗限時", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "不限時", 10 to "10 分鐘", 15 to "15 分鐘", 30 to "30 分鐘").forEach { (mins, label) ->
                        FilterChip(
                            selected = timeLimit == mins,
                            onClick = { timeLimit = mins },
                            label = { Text(label) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("打亂題目與選項順序", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("避免死背位置，練習效果更好", fontSize = 12.sp, color = TextSecondary)
                    }
                    Switch(checked = shuffle, onCheckedChange = { shuffle = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AI 生成全新類似題", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            text = if (aiEnabled) "⚠️ 會將參考題目傳送至外部 AI 伺服器，機敏題庫請勿開啟" else "需先在右上角設定登入 AI（機敏題庫請維持關閉）",
                            fontSize = 12.sp,
                            color = if (aiEnabled) Color(0xFFB45309) else TextSecondary
                        )
                    }
                    Switch(
                        checked = useAi && aiEnabled,
                        onCheckedChange = { useAi = it },
                        enabled = aiEnabled
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onGenerate(
                        selectedExamId,
                        title,
                        countSlider.roundToInt(),
                        selectedTypes,
                        useAi && aiEnabled,
                        shuffle,
                        timeLimit
                    )
                },
                enabled = totalQuestionsCount > 0
            ) {
                Text("生成並開考")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
