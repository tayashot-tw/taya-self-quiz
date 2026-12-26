package com.examlens.app.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.examlens.app.data.model.QuestionType
import com.examlens.app.ui.components.QuestionTypeBadge
import com.examlens.app.ui.theme.BorderLight
import com.examlens.app.ui.theme.BrandBlue
import com.examlens.app.ui.theme.BrandBlueLight
import com.examlens.app.ui.theme.MultiTeal
import com.examlens.app.ui.theme.MultiTealBg
import com.examlens.app.ui.theme.TextPrimary
import com.examlens.app.ui.theme.TextSecondary
import com.examlens.app.ui.theme.TfGreen
import com.examlens.app.ui.theme.TfGreenBg
import com.examlens.app.ui.theme.WrongRed
import com.examlens.app.ui.theme.WrongRedBg
import com.examlens.app.ui.viewmodel.MainViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TakeExamScreen(
    viewModel: MainViewModel,
    onExit: () -> Unit,
    onFinished: (Long) -> Unit
) {
    val session by viewModel.activeSession.collectAsState()
    val autoAdvanceNext by viewModel.autoAdvanceNext.collectAsState()
    val coroutineScope = rememberCoroutineScope()
    var autoAdvanceJob by remember { mutableStateOf<Job?>(null) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showSubmitConfirm by remember { mutableStateOf(false) }
    var elapsedSeconds by remember { mutableIntStateOf(0) }

    val currentSession = session
    if (currentSession == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("載入考卷中...")
        }
        return
    }

    LaunchedEffect(currentSession.startedAt) {
        while (true) {
            elapsedSeconds = ((System.currentTimeMillis() - currentSession.startedAt) / 1000).toInt().coerceAtLeast(0)
            delay(1000)
        }
    }

    if (currentSession.isGrading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(48.dp))
                Text("正在自動批改考卷...", style = MaterialTheme.typography.titleMedium)
                Text("系統會自動計算分數、產生評語並收錄錯題", style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }

    val total = currentSession.questions.size
    val idx = currentSession.currentIndex.coerceIn(0, (total - 1).coerceAtLeast(0))
    val question = currentSession.questions[idx]
    val currentAnswer = currentSession.answers[question.id] ?: ""
    val answeredCount = currentSession.answers.count { it.value.isNotBlank() }

    val timerText = remember(elapsedSeconds, currentSession.exam.timeLimitMinutes) {
        val limitSec = currentSession.exam.timeLimitMinutes * 60
        val displaySec = if (limitSec > 0) (limitSec - elapsedSeconds).coerceAtLeast(0) else elapsedSeconds
        val m = displaySec / 60
        val s = displaySec % 60
        String.format("%02d:%02d", m, s)
    }

    fun selectChoiceAndMaybeAdvance(answerValue: String) {
        viewModel.setAnswer(question.id, answerValue)
        autoAdvanceJob?.cancel()
        if (autoAdvanceNext && idx < total - 1) {
            val targetIdx = idx + 1
            autoAdvanceJob = coroutineScope.launch {
                delay(350)
                viewModel.jumpToQuestion(targetIdx)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        // Top header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onExit) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(currentSession.exam.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                Text("第 ${idx + 1} / $total 題 · 已答 $answeredCount 題", fontSize = 12.sp, color = TextSecondary)
            }
            Surface(
                color = BrandBlueLight,
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Timer, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(timerText, color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
            IconButton(onClick = { showJumpDialog = true }) {
                Icon(Icons.Rounded.GridView, contentDescription = "題號總覽", tint = BrandBlue)
            }
        }

        LinearProgressIndicator(
            progress = { (idx + 1).toFloat() / total.coerceAtLeast(1).toFloat() },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(4.dp))
        )

        Spacer(Modifier.height(8.dp))

        // Auto-advance quick toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = autoAdvanceNext,
                onClick = { viewModel.setAutoAdvanceNext(!autoAdvanceNext) },
                leadingIcon = {
                    Icon(Icons.Rounded.SkipNext, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                label = {
                    Text(
                        if (autoAdvanceNext) "自動跳下一題：開" else "自動跳下一題：關",
                        fontSize = 12.sp
                    )
                }
            )
        }

        Spacer(Modifier.height(6.dp))

        // Question card body
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, BorderLight),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        QuestionTypeBadge(question.type)
                        Spacer(Modifier.width(8.dp))
                        Text("第 ${idx + 1} 題", fontWeight = FontWeight.Bold, color = TextSecondary)
                    }
                    Text(
                        text = question.prompt,
                        fontSize = 18.sp,
                        lineHeight = 27.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary
                    )
                }
            }

            // Answer input area tailored to each question type
            when (question.type) {
                QuestionType.TRUE_FALSE -> {
                    Text("請點選您的答案：", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextSecondary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TrueFalseOptionButton(
                            label = "⭕ 正確 (O)",
                            selected = currentAnswer == "O",
                            activeColor = TfGreen,
                            activeBg = TfGreenBg,
                            modifier = Modifier.weight(1f),
                            onClick = { selectChoiceAndMaybeAdvance("O") }
                        )
                        TrueFalseOptionButton(
                            label = "❌ 錯誤 (X)",
                            selected = currentAnswer == "X",
                            activeColor = WrongRed,
                            activeBg = WrongRedBg,
                            modifier = Modifier.weight(1f),
                            onClick = { selectChoiceAndMaybeAdvance("X") }
                        )
                    }
                }

                QuestionType.MULTIPLE_CHOICE -> {
                    val options = remember(question.optionsJson) { viewModel.decodeList(question.optionsJson) }
                    Text("單選題：請選擇一個選項", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextSecondary)
                    options.forEachIndexed { optIdx, optText ->
                        val letter = ('A' + optIdx).toString()
                        val selected = currentAnswer.equals(letter, ignoreCase = true)
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) BrandBlueLight else Color.White
                            ),
                            border = BorderStroke(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) BrandBlue else BorderLight
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectChoiceAndMaybeAdvance(letter) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) BrandBlue else Color(0xFFF1F5F9)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        letter,
                                        color = if (selected) Color.White else TextPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    optText,
                                    fontSize = 16.sp,
                                    color = TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                QuestionType.MULTI_SELECT -> {
                    val options = remember(question.optionsJson) { viewModel.decodeList(question.optionsJson) }
                    val selectedSet = remember(currentAnswer) {
                        Regex("[A-Fa-f]").findAll(currentAnswer).map { it.value.uppercase() }.toSet()
                    }
                    Text(
                        text = "多選題：可勾選多個選項（已選 ${selectedSet.size} 個，選完請按「下一題」）",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = MultiTeal
                    )
                    options.forEachIndexed { optIdx, optText ->
                        val letter = ('A' + optIdx).toString()
                        val selected = letter in selectedSet
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) MultiTealBg else Color.White
                            ),
                            border = BorderStroke(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) MultiTeal else BorderLight
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val next = if (selected) selectedSet - letter else selectedSet + letter
                                    viewModel.setAnswer(question.id, next.sorted().joinToString(","))
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (selected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    tint = if (selected) MultiTeal else TextSecondary,
                                    modifier = Modifier.size(26.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) MultiTeal else Color(0xFFF1F5F9)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        letter,
                                        color = if (selected) Color.White else TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    optText,
                                    fontSize = 16.sp,
                                    color = TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                QuestionType.FILL_IN_BLANK -> {
                    Text("請輸入填充答案：", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextSecondary)
                    OutlinedTextField(
                        value = currentAnswer,
                        onValueChange = { viewModel.setAnswer(question.id, it) },
                        placeholder = { Text("若有多個空格，請用逗號「,」隔開，例如：100, 0") },
                        minLines = 2,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                QuestionType.SHORT_ANSWER -> {
                    Text("請輸入您的回答：", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextSecondary)
                    OutlinedTextField(
                        value = currentAnswer,
                        onValueChange = { viewModel.setAnswer(question.id, it) },
                        placeholder = { Text("請用自己的話簡單說明重點...") },
                        minLines = 5,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Bottom Prev / Next / Submit buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = { viewModel.jumpToQuestion(idx - 1) },
                enabled = idx > 0,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
            ) {
                Text("上一題")
            }

            if (idx < total - 1) {
                Button(
                    onClick = { viewModel.jumpToQuestion(idx + 1) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .height(50.dp)
                ) {
                    Text("下一題")
                }
            } else {
                Button(
                    onClick = { showSubmitConfirm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = TfGreen),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .height(50.dp)
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("交卷並批改")
                }
            }
        }
    }

    if (showJumpDialog) {
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("題號總覽（藍底＝已作答）") },
            text = {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    currentSession.questions.forEachIndexed { qIdx, q ->
                        val answered = !currentSession.answers[q.id].isNullOrBlank()
                        val isCurrent = qIdx == idx
                        Surface(
                            color = when {
                                isCurrent -> BrandBlue
                                answered -> BrandBlueLight
                                else -> Color(0xFFF1F5F9)
                            },
                            border = if (isCurrent) BorderStroke(2.dp, BrandBlue) else null,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .size(44.dp)
                                .clickable {
                                    viewModel.jumpToQuestion(qIdx)
                                    showJumpDialog = false
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${qIdx + 1}",
                                    color = if (isCurrent) Color.White else TextPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showJumpDialog = false
                    showSubmitConfirm = true
                }) { Text("直接交卷") }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) { Text("關閉") }
            }
        )
    }

    if (showSubmitConfirm) {
        val unanswered = total - answeredCount
        AlertDialog(
            onDismissRequest = { showSubmitConfirm = false },
            title = { Text("確定交卷並自動批改？") },
            text = {
                Text(
                    if (unanswered > 0) {
                        "還有 $unanswered 題尚未作答，確定要直接交卷嗎？未作答題目會計為錯題並收錄至錯題本。"
                    } else {
                        "所有題目都已完成作答！交卷後系統將立即自動批改並產生解析報告。"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSubmitConfirm = false
                        viewModel.submitActiveExam(onFinished)
                    }
                ) { Text("確定交卷") }
            },
            dismissButton = {
                TextButton(onClick = { showSubmitConfirm = false }) { Text("再檢查一下") }
            }
        )
    }
}

@Composable
private fun TrueFalseOptionButton(
    label: String,
    selected: Boolean,
    activeColor: Color,
    activeBg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = if (selected) activeBg else Color.White),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) activeColor else BorderLight),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .height(74.dp)
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) activeColor else TextPrimary
            )
        }
    }
}
