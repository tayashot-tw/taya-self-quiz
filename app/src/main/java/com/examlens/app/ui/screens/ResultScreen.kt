package com.examlens.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.examlens.app.data.model.AttemptAnswerEntity
import com.examlens.app.data.model.QuestionDraft
import com.examlens.app.data.model.QuestionType
import com.examlens.app.domain.QuestionCropper
import com.examlens.app.ui.components.QuestionEditDialog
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
import java.io.File
import kotlin.math.roundToInt

@Composable
fun ResultScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    onGoWrongBook: () -> Unit,
    onRetakeExam: (Long) -> Unit
) {
    val detail by viewModel.attemptDetail.collectAsState()
    var onlyWrong by remember { mutableStateOf(false) }
    var viewingSourceFor by remember { mutableStateOf<AttemptAnswerEntity?>(null) }
    var correctingAnswer by remember { mutableStateOf<AttemptAnswerEntity?>(null) }

    val current = detail
    if (current == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("載入成績報告中...")
        }
        return
    }

    val attempt = current.attempt
    val wrongCount = current.answers.count { !it.isCorrect }
    val shownAnswers = if (onlyWrong) current.answers.filter { !it.isCorrect } else current.answers

    val scoreColor = when {
        attempt.percentage >= 80 -> TfGreen
        attempt.percentage >= 60 -> BrandBlue
        else -> WrongRed
    }
    val praiseText = when {
        attempt.percentage >= 90 -> "太強了！幾乎全部答對！"
        attempt.percentage >= 75 -> "表現很棒！再複習一下錯題就能拿滿分！"
        attempt.percentage >= 60 -> "順利及格！錯題已自動收錄到錯題本方便複習。"
        else -> "別灰心！錯題都已經自動存進錯題本，重練一次進步超快！"
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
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
                Text("自動批改成績單", style = MaterialTheme.typography.titleLarge)
            }
        }

        // Score Summary Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, BorderLight),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(attempt.examTitle, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .clip(CircleShape)
                            .background(scoreColor.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${attempt.percentage}",
                                color = scoreColor,
                                fontSize = 36.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text("分", color = scoreColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text(
                        text = "答對 ${attempt.correctCount} 題　｜　錯題 $wrongCount 題　｜　共 ${attempt.totalQuestions} 題",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = TextPrimary
                    )
                    Text(
                        text = praiseText,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (attempt.usedAiGrading) {
                        Text(
                            text = "✨ 問答題已使用 AI 語意批改",
                            color = BrandBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onRetakeExam(attempt.examId) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("重考本卷")
                        }
                        if (wrongCount > 0) {
                            Button(
                                onClick = onGoWrongBook,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("去錯題本")
                            }
                        }
                    }
                }
            }
        }

        // Filter row
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !onlyWrong,
                    onClick = { onlyWrong = false },
                    label = { Text("全部題目 (${current.answers.size})") }
                )
                FilterChip(
                    selected = onlyWrong,
                    onClick = { onlyWrong = true },
                    label = { Text("只看錯題 ($wrongCount)") }
                )
            }
        }

        itemsIndexed(shownAnswers, key = { _, ans -> ans.id }) { _, ans ->
            val options = remember(ans.optionsJson) { viewModel.decodeList(ans.optionsJson) }
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (ans.isCorrect) TfGreen.copy(alpha = 0.35f) else WrongRed.copy(alpha = 0.4f)
                ),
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
                        Icon(
                            imageVector = if (ans.isCorrect) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel,
                            contentDescription = null,
                            tint = if (ans.isCorrect) TfGreen else WrongRed,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "第 ${ans.questionOrder + 1} 題",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Spacer(Modifier.width(8.dp))
                        QuestionTypeBadge(ans.questionType)
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "得分 ${(ans.scoreRatio * 100).roundToInt()}%",
                            color = if (ans.isCorrect) TfGreen else WrongRed,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }

                    Text(ans.prompt, style = MaterialTheme.typography.bodyLarge)

                    if (ans.questionType.hasOptions && options.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            options.forEachIndexed { i, opt ->
                                Text("(${'A' + i}) $opt", fontSize = 13.sp, color = TextSecondary)
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (ans.isCorrect) TfGreenBg else WrongRedBg)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "您的作答：${ans.userAnswer.ifBlank { "（未作答）" }}",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = if (ans.isCorrect) TfGreen else WrongRed
                        )
                        Text(
                            text = "正確答案：${ans.correctAnswer.ifBlank { "未設定" }}",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = TextPrimary
                        )
                        if (ans.feedback.isNotBlank()) {
                            Text(
                                text = "批改評語：${ans.feedback}",
                                fontSize = 13.sp,
                                color = TextSecondary
                            )
                        }
                    }

                    if (ans.explanation.isNotBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(BrandBlueLight)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "💡 解析：${ans.explanation}",
                                fontSize = 13.sp,
                                color = TextPrimary
                            )
                        }
                    }

                    // View original exam source & Correct Question Bank buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewingSourceFor = ans },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.ImageSearch, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("查看原始題本", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = { correctingAnswer = ans },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("更正題庫", fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    // Original Source Image / Document Text Viewer Dialog
    if (viewingSourceFor != null) {
        val targetAns = viewingSourceFor!!
        val imagePaths = remember(targetAns.sourceImagePathsJson) {
            viewModel.decodeList(targetAns.sourceImagePathsJson).filter { File(it).exists() }
        }
        SourceMaterialViewerDialog(
            questionNumber = targetAns.questionOrder + 1,
            imagePaths = imagePaths,
            rawText = targetAns.sourceRawText,
            onDismiss = { viewingSourceFor = null },
            onCorrectClick = {
                viewingSourceFor = null
                correctingAnswer = targetAns
            }
        )
    }

    // Correct Question Bank Dialog (updates bank, wrong book, and re-grades attempt!)
    if (correctingAnswer != null) {
        val targetAns = correctingAnswer!!
        val initialDraft = remember(targetAns) {
            QuestionDraft(
                tempId = targetAns.id.toString(),
                type = targetAns.questionType,
                prompt = targetAns.prompt,
                options = viewModel.decodeList(targetAns.optionsJson),
                correctAnswer = targetAns.correctAnswer,
                keywords = viewModel.decodeList(targetAns.keywordsJson),
                explanation = targetAns.explanation,
                sourceImagePaths = viewModel.decodeList(targetAns.sourceImagePathsJson),
                sourceRawText = targetAns.sourceRawText
            )
        }
        QuestionEditDialog(
            initial = initialDraft,
            onDismiss = { correctingAnswer = null },
            onSave = { updated ->
                viewModel.correctQuestionFromResult(attempt, targetAns, updated)
                correctingAnswer = null
            }
        )
    }
}

@Composable
private fun SourceMaterialViewerDialog(
    questionNumber: Int,
    imagePaths: List<String>,
    rawText: String,
    onDismiss: () -> Unit,
    onCorrectClick: () -> Unit
) {
    val croppedPath = remember(imagePaths) { imagePaths.firstOrNull { QuestionCropper.isCroppedFile(it) } }
    val fullPagePaths = remember(imagePaths) { imagePaths.filterNot { QuestionCropper.isCroppedFile(it) } }

    // 0 = 單題裁切原圖, 1 = 整頁原圖, 2 = 原始文字
    var selectedTab by remember(croppedPath, fullPagePaths, rawText) {
        mutableIntStateOf(
            when {
                croppedPath != null -> 0
                fullPagePaths.isNotEmpty() -> 1
                else -> 2
            }
        )
    }
    var pageIndex by remember { mutableIntStateOf(0) }
    var scale by remember(selectedTab, pageIndex) { mutableFloatStateOf(1f) }
    var offset by remember(selectedTab, pageIndex) { mutableStateOf(Offset.Zero) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("第 $questionNumber 題・原始題本對照") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (croppedPath == null && fullPagePaths.isEmpty() && rawText.isBlank()) {
                    Text(
                        "這題沒有保存原始題本圖片或原文（可能是範例考卷、手動新增，或在更新前建立的舊考卷）。\n\n之後透過拍照、選圖、PDF 或文件匯入的新考卷，都會自動保存並裁切該題原圖供隨時對照！",
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (croppedPath != null) {
                            FilterChip(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                label = { Text("✂️ 本題裁切", fontSize = 12.sp) }
                            )
                        }
                        if (fullPagePaths.isNotEmpty()) {
                            FilterChip(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                label = { Text("整頁原圖", fontSize = 12.sp) }
                            )
                        }
                        if (rawText.isNotBlank()) {
                            FilterChip(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                label = { Text("原文", fontSize = 12.sp) }
                            )
                        }
                    }

                    val activeImagePath = when (selectedTab) {
                        0 -> croppedPath
                        1 -> fullPagePaths.getOrNull(pageIndex.coerceIn(0, (fullPagePaths.size - 1).coerceAtLeast(0)))
                        else -> null
                    }

                    if (activeImagePath != null) {
                        val bitmap = remember(activeImagePath) {
                            runCatching { BitmapFactory.decodeFile(activeImagePath) }.getOrNull()
                        }

                        if (selectedTab == 1 && fullPagePaths.size > 1) {
                            val safeIdx = pageIndex.coerceIn(0, fullPagePaths.lastIndex)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = { pageIndex = (safeIdx - 1).coerceAtLeast(0) },
                                    enabled = safeIdx > 0
                                ) { Text("上一頁") }
                                Text(
                                    "第 ${safeIdx + 1} / ${fullPagePaths.size} 頁（雙指可縮放）",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                                TextButton(
                                    onClick = { pageIndex = (safeIdx + 1).coerceAtMost(fullPagePaths.lastIndex) },
                                    enabled = safeIdx < fullPagePaths.lastIndex
                                ) { Text("下一頁") }
                            }
                        } else {
                            Text(
                                text = if (selectedTab == 0) "已自動裁切為本題區域（雙指可放大拖曳）" else "提示：雙指可放大拖曳查看小字",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 180.dp, max = 380.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF0F172A))
                                .pointerInput(selectedTab, pageIndex) {
                                    detectTransformGestures { _, pan, zoom, _ ->
                                        val newScale = (scale * zoom).coerceIn(1f, 4f)
                                        scale = newScale
                                        offset = if (newScale > 1f) offset + pan else Offset.Zero
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = "原始考卷圖片",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer(
                                            scaleX = scale,
                                            scaleY = scale,
                                            translationX = offset.x,
                                            translationY = offset.y
                                        )
                                )
                            } else {
                                Text("無法讀取原始圖片檔案", color = Color.White)
                            }
                        }

                        if (scale > 1.05f) {
                            TextButton(
                                onClick = {
                                    scale = 1f
                                    offset = Offset.Zero
                                },
                                modifier = Modifier.align(Alignment.End)
                            ) { Text("重設縮放") }
                        }
                    } else if (rawText.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 160.dp, max = 340.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFF1F5F9))
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            Text(rawText, fontSize = 13.sp, lineHeight = 20.sp, color = TextPrimary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onCorrectClick) {
                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("發現誤差？更正此題")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("關閉") }
        }
    )
}
