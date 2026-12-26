package com.examlens.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.examlens.app.data.model.QuestionType
import com.examlens.app.data.model.WrongRecordEntity
import com.examlens.app.ui.components.FriendlyEmptyState
import com.examlens.app.ui.components.QuestionTypeBadge
import com.examlens.app.ui.theme.BorderLight
import com.examlens.app.ui.theme.BrandBlue
import com.examlens.app.ui.theme.BrandBlueLight
import com.examlens.app.ui.theme.TextPrimary
import com.examlens.app.ui.theme.TextSecondary
import com.examlens.app.ui.theme.TfGreen
import com.examlens.app.ui.theme.TfGreenBg
import com.examlens.app.ui.theme.WrongRed
import com.examlens.app.ui.theme.WrongRedBg
import com.examlens.app.ui.viewmodel.MainViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WrongBookScreen(
    viewModel: MainViewModel,
    onStartCompiledExam: (Long) -> Unit
) {
    val wrongRecords by viewModel.wrongRecords.collectAsState()
    val attempts by viewModel.attempts.collectAsState()

    // Auto-compile recent wrong questions controls
    var recentCount by remember { mutableIntStateOf(3) } // 1, 3, 5, 0 (all)
    var excludeMastered by remember { mutableStateOf(true) }
    var selectedTypes by remember { mutableStateOf(QuestionType.entries.toSet()) }
    var customExamTitle by remember { mutableStateOf("") }
    var matchingCount by remember { mutableIntStateOf(0) }

    // View mode: 0 = 列表複習, 1 = 閃卡複習
    var reviewMode by remember { mutableIntStateOf(0) }
    var showOnlyUnmastered by remember { mutableStateOf(true) }
    var flashcardIndex by remember { mutableIntStateOf(0) }
    var flashcardShowAnswer by remember { mutableStateOf(false) }

    LaunchedEffect(recentCount, excludeMastered, selectedTypes, wrongRecords, attempts) {
        viewModel.countRecentWrongCandidates(
            recentAttemptCount = recentCount,
            allowedTypes = selectedTypes,
            excludeMastered = excludeMastered
        ) { count ->
            matchingCount = count
        }
    }

    val filteredRecords = remember(wrongRecords, showOnlyUnmastered) {
        if (showOnlyUnmastered) wrongRecords.filter { !it.mastered } else wrongRecords
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item {
            Text("錯題複習 & 自動組新卷", style = MaterialTheme.typography.headlineMedium)
            Text(
                text = "每次考試答錯的題目都會自動收集到這裡，隨時翻卡複習，或一鍵把近幾次錯題編成全新考卷！",
                style = MaterialTheme.typography.bodyMedium
            )
        }

        // Core Feature Card: Compile Recent Wrong Questions into New Exam
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = WrongRedBg),
                border = BorderStroke(1.dp, WrongRed.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = WrongRed)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "把「近幾次錯題」自動編成新考卷",
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = WrongRed
                        )
                    }

                    Text("1. 挑選最近幾次測驗的錯題：", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1 to "最近 1 次", 3 to "最近 3 次", 5 to "最近 5 次", 0 to "全部測驗").forEach { (n, label) ->
                            FilterChip(
                                selected = recentCount == n,
                                onClick = { recentCount = n },
                                label = { Text(label) }
                            )
                        }
                    }

                    Text("2. 要收錄的題型：", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        QuestionType.entries.forEach { t ->
                            val selected = t in selectedTypes
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedTypes = if (selected && selectedTypes.size > 1) {
                                        selectedTypes - t
                                    } else {
                                        selectedTypes + t
                                    }
                                },
                                label = { Text(t.label) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("自動排除已標記「已精熟」的題目", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Switch(checked = excludeMastered, onCheckedChange = { excludeMastered = it })
                    }

                    OutlinedTextField(
                        value = customExamTitle,
                        onValueChange = { customExamTitle = it },
                        label = { Text("新考卷名稱（選填，留空會自動命名）") },
                        placeholder = { Text("例如：考前終極錯題複習卷") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "符合條件的錯題：$matchingCount 題",
                            fontWeight = FontWeight.Bold,
                            color = if (matchingCount > 0) WrongRed else TextSecondary
                        )
                        Button(
                            onClick = {
                                viewModel.compileRecentWrongExam(
                                    recentAttemptCount = recentCount,
                                    allowedTypes = selectedTypes,
                                    excludeMastered = excludeMastered,
                                    customTitle = customExamTitle,
                                    shuffle = true
                                ) { newExamId ->
                                    customExamTitle = ""
                                    onStartCompiledExam(newExamId)
                                }
                            },
                            enabled = matchingCount > 0,
                            colors = ButtonDefaults.buttonColors(containerColor = WrongRed),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("生成新考卷並重考")
                        }
                    }
                }
            }
        }

        // Review Mode Switcher
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = reviewMode == 0,
                    onClick = { reviewMode = 0 },
                    label = { Text("清單複習 (${filteredRecords.size})") }
                )
                FilterChip(
                    selected = reviewMode == 1,
                    onClick = {
                        reviewMode = 1
                        flashcardIndex = 0
                        flashcardShowAnswer = false
                    },
                    leadingIcon = { Icon(Icons.Rounded.Style, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("翻卡背題") }
                )
                Spacer(Modifier.weight(1f))
                FilterChip(
                    selected = !showOnlyUnmastered,
                    onClick = { showOnlyUnmastered = !showOnlyUnmastered },
                    label = { Text(if (showOnlyUnmastered) "含已精熟" else "只看未熟") }
                )
            }
        }

        if (filteredRecords.isEmpty()) {
            item {
                FriendlyEmptyState(
                    icon = Icons.Rounded.School,
                    title = if (wrongRecords.isEmpty()) "目前沒有錯題紀錄" else "待複習錯題都精熟了！",
                    description = if (wrongRecords.isEmpty()) {
                        "做完模擬考並交卷批改後，答錯的題目會自動出現在這裡。"
                    } else {
                        "太厲害了！您可以點右上角切換顯示全部錯題。"
                    }
                )
            }
        } else if (reviewMode == 1) {
            // Flashcard Review Mode
            item {
                val safeIdx = flashcardIndex.coerceIn(0, filteredRecords.lastIndex)
                val rec = filteredRecords[safeIdx]
                val opts = remember(rec.optionsJson) { viewModel.decodeList(rec.optionsJson) }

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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            QuestionTypeBadge(rec.questionType)
                            Text(
                                "第 ${safeIdx + 1} / ${filteredRecords.size} 張 · 曾錯 ${rec.wrongCount} 次",
                                fontSize = 13.sp,
                                color = TextSecondary
                            )
                        }

                        Text(rec.prompt, fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)

                        if (rec.questionType.hasOptions && opts.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                opts.forEachIndexed { i, opt ->
                                    Text("(${'A' + i}) $opt", fontSize = 15.sp)
                                }
                            }
                        }

                        if (!flashcardShowAnswer) {
                            Button(
                                onClick = { flashcardShowAnswer = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Visibility, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("顯示正確答案與解析")
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(TfGreenBg)
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("正確答案：${rec.correctAnswer}", fontWeight = FontWeight.Bold, color = TfGreen, fontSize = 15.sp)
                                if (rec.lastUserAnswer.isNotBlank()) {
                                    Text("上次寫錯的答案：${rec.lastUserAnswer}", color = WrongRed, fontSize = 13.sp)
                                }
                                if (rec.explanation.isNotBlank()) {
                                    Text("💡 解析：${rec.explanation}", color = TextPrimary, fontSize = 14.sp)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        flashcardShowAnswer = false
                                        flashcardIndex = (safeIdx + 1) % filteredRecords.size
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("還不熟，下一題")
                                }
                                Button(
                                    onClick = {
                                        viewModel.toggleWrongMastered(rec)
                                        flashcardShowAnswer = false
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = TfGreen),
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (rec.mastered) "移回複習" else "記住了！")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // List Review Mode
            items(filteredRecords, key = { it.id }) { rec ->
                WrongRecordCard(
                    record = rec,
                    options = viewModel.decodeList(rec.optionsJson),
                    onToggleMastered = { viewModel.toggleWrongMastered(rec) },
                    onDelete = { viewModel.deleteWrongRecord(rec) }
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun WrongRecordCard(
    record: WrongRecordEntity,
    options: List<String>,
    onToggleMastered: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, if (record.mastered) TfGreen.copy(alpha = 0.3f) else BorderLight),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuestionTypeBadge(record.questionType)
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (record.mastered) TfGreenBg else WrongRedBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (record.mastered) "已精熟" else "曾錯 ${record.wrongCount} 次",
                        color = if (record.mastered) TfGreen else WrongRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "刪除", tint = TextSecondary, modifier = Modifier.size(18.dp))
                }
            }

            Text(record.prompt, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)

            if (record.questionType.hasOptions && options.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    options.forEachIndexed { idx, opt ->
                        Text("(${'A' + idx}) $opt", fontSize = 13.sp, color = TextSecondary)
                    }
                }
            }

            if (expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(BrandBlueLight)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("正確答案：${record.correctAnswer}", fontWeight = FontWeight.Bold, color = TfGreen, fontSize = 14.sp)
                    if (record.lastUserAnswer.isNotBlank()) {
                        Text("上次誤答：${record.lastUserAnswer}", color = WrongRed, fontSize = 13.sp)
                    }
                    if (record.explanation.isNotBlank()) {
                        Text("💡 解析：${record.explanation}", color = TextPrimary, fontSize = 13.sp)
                    }
                    if (record.sourceExamTitle.isNotBlank()) {
                        Text("來源考卷：${record.sourceExamTitle}", color = TextSecondary, fontSize = 12.sp)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(if (expanded) "隱藏答案" else "查看答案與解析")
                }
                Button(
                    onClick = onToggleMastered,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (record.mastered) BrandBlue else TfGreen
                    ),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(if (record.mastered) "移回待複習" else "標記已精熟")
                }
            }
        }
    }
}
