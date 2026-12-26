package com.examlens.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.examlens.app.data.model.AnswerSource
import com.examlens.app.data.model.ExamSourceType
import com.examlens.app.data.model.QuestionDraft
import com.examlens.app.data.model.QuestionType
import com.examlens.app.ui.theme.BrandBlue
import com.examlens.app.ui.theme.BrandBlueLight
import com.examlens.app.ui.theme.EssayPurple
import com.examlens.app.ui.theme.EssayPurpleBg
import com.examlens.app.ui.theme.FillAmber
import com.examlens.app.ui.theme.FillAmberBg
import com.examlens.app.ui.theme.McBlue
import com.examlens.app.ui.theme.McBlueBg
import com.examlens.app.ui.theme.MultiTeal
import com.examlens.app.ui.theme.MultiTealBg
import com.examlens.app.ui.theme.TextSecondary
import com.examlens.app.ui.theme.TfGreen
import com.examlens.app.ui.theme.TfGreenBg
import com.examlens.app.ui.theme.WrongRed
import com.examlens.app.ui.theme.WrongRedBg
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun QuestionTypeBadge(type: QuestionType, modifier: Modifier = Modifier) {
    val (bg, fg) = when (type) {
        QuestionType.TRUE_FALSE -> TfGreenBg to TfGreen
        QuestionType.MULTIPLE_CHOICE -> McBlueBg to McBlue
        QuestionType.MULTI_SELECT -> MultiTealBg to MultiTeal
        QuestionType.FILL_IN_BLANK -> FillAmberBg to FillAmber
        QuestionType.SHORT_ANSWER -> EssayPurpleBg to EssayPurple
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = type.label,
            color = fg,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun ExamSourceBadge(sourceType: ExamSourceType, modifier: Modifier = Modifier) {
    val (bg, fg) = when (sourceType) {
        ExamSourceType.SCANNED -> McBlueBg to McBlue
        ExamSourceType.MOCK -> EssayPurpleBg to EssayPurple
        ExamSourceType.WRONG_REVIEW -> WrongRedBg to WrongRed
        ExamSourceType.SAMPLE -> TfGreenBg to TfGreen
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = sourceType.label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun FriendlyEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            color = BrandBlueLight,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.size(72.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(36.dp)
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = TextSecondary
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(actionLabel)
            }
        }
    }
}

fun formatTimeShort(timestamp: Long): String {
    return SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(timestamp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuestionEditDialog(
    initial: QuestionDraft?,
    onDismiss: () -> Unit,
    onSave: (QuestionDraft) -> Unit
) {
    var selectedType by remember { mutableStateOf(initial?.type ?: QuestionType.MULTIPLE_CHOICE) }
    var prompt by remember { mutableStateOf(initial?.prompt ?: "") }
    var optA by remember { mutableStateOf(initial?.options?.getOrNull(0) ?: "") }
    var optB by remember { mutableStateOf(initial?.options?.getOrNull(1) ?: "") }
    var optC by remember { mutableStateOf(initial?.options?.getOrNull(2) ?: "") }
    var optD by remember { mutableStateOf(initial?.options?.getOrNull(3) ?: "") }
    var optE by remember { mutableStateOf(initial?.options?.getOrNull(4) ?: "") }
    var answer by remember { mutableStateOf(initial?.correctAnswer ?: if (selectedType == QuestionType.TRUE_FALSE) "O" else "") }
    var keywordsText by remember { mutableStateOf(initial?.keywords?.joinToString(", ") ?: "") }
    var explanation by remember { mutableStateOf(initial?.explanation ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (initial == null) "手動新增題目" else "編輯題目")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("1. 選擇題型", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    QuestionType.entries.forEach { t ->
                        FilterChip(
                            selected = selectedType == t,
                            onClick = {
                                selectedType = t
                                if (t == QuestionType.TRUE_FALSE && answer !in listOf("O", "X")) {
                                    answer = "O"
                                } else if (t == QuestionType.MULTIPLE_CHOICE && answer !in listOf("A", "B", "C", "D", "E")) {
                                    answer = "A"
                                } else if (t == QuestionType.MULTI_SELECT) {
                                    val letters = Regex("[A-Ea-e]").findAll(answer).map { it.value.uppercase() }.distinct().sorted().toList()
                                    answer = letters.joinToString(",")
                                }
                            },
                            label = { Text(t.label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("題目內容") },
                    placeholder = { Text("例如：地球繞太陽公轉一圈約 365 天。") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                if (selectedType.hasOptions) {
                    Text("2. 選項內容", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    OutlinedTextField(value = optA, onValueChange = { optA = it }, label = { Text("選項 A") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = optB, onValueChange = { optB = it }, label = { Text("選項 B") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = optC, onValueChange = { optC = it }, label = { Text("選項 C") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = optD, onValueChange = { optD = it }, label = { Text("選項 D") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = optE, onValueChange = { optE = it }, label = { Text("選項 E（選填）") }, modifier = Modifier.fillMaxWidth())
                }

                Text("標準答案", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                when (selectedType) {
                    QuestionType.TRUE_FALSE -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilterChip(
                                selected = answer == "O",
                                onClick = { answer = "O" },
                                label = { Text("⭕ 正確 (O)") }
                            )
                            FilterChip(
                                selected = answer == "X",
                                onClick = { answer = "X" },
                                label = { Text("❌ 錯誤 (X)") }
                            )
                        }
                    }
                    QuestionType.MULTIPLE_CHOICE -> {
                        val letters = if (optE.isNotBlank()) listOf("A", "B", "C", "D", "E") else listOf("A", "B", "C", "D")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            letters.forEach { letter ->
                                FilterChip(
                                    selected = answer.equals(letter, ignoreCase = true),
                                    onClick = { answer = letter },
                                    label = { Text(letter) }
                                )
                            }
                        }
                    }
                    QuestionType.MULTI_SELECT -> {
                        val selectedSet = remember(answer) {
                            Regex("[A-Ea-e]").findAll(answer).map { it.value.uppercase() }.toSet()
                        }
                        val letters = if (optE.isNotBlank()) listOf("A", "B", "C", "D", "E") else listOf("A", "B", "C", "D")
                        Text("可複選多個正確選項：", fontSize = 12.sp, color = TextSecondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            letters.forEach { letter ->
                                val isSel = letter in selectedSet
                                FilterChip(
                                    selected = isSel,
                                    onClick = {
                                        val next = if (isSel) selectedSet - letter else selectedSet + letter
                                        answer = next.sorted().joinToString(",")
                                    },
                                    label = { Text(letter) }
                                )
                            }
                        }
                    }
                    QuestionType.FILL_IN_BLANK -> {
                        OutlinedTextField(
                            value = answer,
                            onValueChange = { answer = it },
                            label = { Text("正確答案（多格用逗號分隔）") },
                            placeholder = { Text("例如：100, 0") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    QuestionType.SHORT_ANSWER -> {
                        OutlinedTextField(
                            value = answer,
                            onValueChange = { answer = it },
                            label = { Text("參考標準答案") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = keywordsText,
                            onValueChange = { keywordsText = it },
                            label = { Text("評分重點關鍵詞（逗號分隔，選填）") },
                            placeholder = { Text("例如：氣壓, 沸點, 下降") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                OutlinedTextField(
                    value = explanation,
                    onValueChange = { explanation = it },
                    label = { Text("解析說明（選填，複習用）") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (prompt.isBlank()) return@Button
                    val opts = if (selectedType.hasOptions) {
                        listOf(optA, optB, optC, optD, optE).map { it.trim() }.filter { it.isNotEmpty() }
                    } else {
                        emptyList()
                    }
                    val kws = keywordsText.split(Regex("[,，、]+"))
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    onSave(
                        QuestionDraft(
                            tempId = initial?.tempId ?: java.util.UUID.randomUUID().toString(),
                            type = selectedType,
                            prompt = prompt.trim(),
                            options = opts,
                            correctAnswer = answer.trim(),
                            keywords = kws,
                            explanation = explanation.trim(),
                            answerSource = if (answer.isNotBlank()) AnswerSource.ORIGINAL else AnswerSource.NONE
                        )
                    )
                },
                enabled = prompt.isNotBlank()
            ) {
                Text("儲存題目")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
