package com.examlens.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.examlens.app.ui.components.formatTimeShort
import com.examlens.app.ui.theme.BorderLight
import com.examlens.app.ui.theme.BrandBlue
import com.examlens.app.ui.theme.BrandBlueDark
import com.examlens.app.ui.theme.BrandBlueLight
import com.examlens.app.ui.theme.EssayPurple
import com.examlens.app.ui.theme.EssayPurpleBg
import com.examlens.app.ui.theme.TextPrimary
import com.examlens.app.ui.theme.TextSecondary
import com.examlens.app.ui.theme.TfGreen
import com.examlens.app.ui.theme.TfGreenBg
import com.examlens.app.ui.theme.WrongRed
import com.examlens.app.ui.theme.WrongRedBg
import com.examlens.app.ui.viewmodel.MainViewModel

@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    onGoScan: () -> Unit,
    onGoExams: () -> Unit,
    onGoWrongBook: () -> Unit,
    onGoSettings: () -> Unit,
    onStartExam: (Long) -> Unit,
    onOpenAttempt: (Long) -> Unit
) {
    val stats by viewModel.stats.collectAsState()
    val aiSettings by viewModel.aiSettings.collectAsState()
    val models by viewModel.localModels.state.collectAsState()
    val attempts by viewModel.attempts.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Banner
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(
                    Brush.linearGradient(
                        listOf(BrandBlue, BrandBlueDark)
                    )
                )
                .padding(20.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "手機刷題不求人",
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(
                        color = Color.White.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.clickable(onClick = onGoSettings)
                    ) {
                        Text(
                            text = when {
                                aiSettings.isCloudEnabled -> "雲端 AI · 設定"
                                models.ready.contains(aiSettings.localModel) -> "本機 ${aiSettings.localModel} · 設定"
                                models.downloading -> "模型下載中"
                                else -> "離線 · AI 設定"
                            },
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Text(
                    text = "拍考卷 → 做模擬考自動批改 → 錯題編成新考卷，三步驟輕鬆複習！",
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HeroStatChip("題庫題數", "${stats.totalQuestionCount} 題", Modifier.weight(1f))
                    HeroStatChip("已考次數", "${stats.attemptCount} 次", Modifier.weight(1f))
                    HeroStatChip("待複習錯題", "${stats.unmasteredWrongCount} 題", Modifier.weight(1f))
                }
            }
        }

        // First-time friendly tryout card
        if (stats.examCount == 0) {
            Card(
                colors = CardDefaults.cardColors(containerColor = TfGreenBg),
                border = BorderStroke(1.dp, TfGreen.copy(alpha = 0.3f)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.School, contentDescription = null, tint = TfGreen)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "第一次使用？先試試範例考卷吧！",
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            fontSize = 16.sp
                        )
                    }
                    Text(
                        "一鍵載入包含「是非、選擇、填充、問答」四大題型的 8 題範例卷，馬上體驗自動批改與錯題組新卷。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(
                        onClick = {
                            viewModel.createSampleExam { newId -> onStartExam(newId) }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = TfGreen),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("載入範例考卷並立即試考")
                    }
                }
            }
        }

        // 3 Clear Step Action Cards
        Text(
            text = "快速開始（三步驟）",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 4.dp)
        )

        BigActionCard(
            stepLabel = "步驟 1",
            title = "拍照或匯入考卷",
            subtitle = "支援相機拍照、相簿圖片、PDF、Word (.docx)、TXT 與貼上文字，自動拆出是非/選擇/填充/問答題",
            icon = Icons.Rounded.CameraAlt,
            accentColor = BrandBlue,
            accentBg = BrandBlueLight,
            onClick = onGoScan
        )

        BigActionCard(
            stepLabel = "步驟 2",
            title = "生成模擬考 & 自動批改",
            subtitle = "自由挑選題庫重組模擬考或用 AI 出全新類似題，交卷立即批改並顯示詳細解析",
            icon = Icons.Rounded.Quiz,
            accentColor = EssayPurple,
            accentBg = EssayPurpleBg,
            onClick = onGoExams
        )

        BigActionCard(
            stepLabel = "步驟 3",
            title = "錯題複習 & 錯題組新卷",
            subtitle = if (stats.unmasteredWrongCount > 0) {
                "目前有 ${stats.unmasteredWrongCount} 題待複習！可逐題刷題，或自動把近幾次錯題編成一份新考卷"
            } else {
                "自動收錄每次考錯的題目，支援翻卡複習，也能一鍵將近幾次錯題自動編輯成新考卷"
            },
            icon = Icons.Rounded.ErrorOutline,
            accentColor = WrongRed,
            accentBg = WrongRedBg,
            onClick = onGoWrongBook
        )

        // Recent attempts preview
        if (attempts.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("最近測驗成績", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(
                    onClick = onGoWrongBook,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("近幾次錯題組卷", fontSize = 13.sp)
                }
            }

            attempts.take(3).forEach { attempt ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, BorderLight),
                    shape = RoundedCornerShape(14.dp),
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
                        val scoreColor = when {
                            attempt.percentage >= 80 -> TfGreen
                            attempt.percentage >= 60 -> BrandBlue
                            else -> WrongRed
                        }
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(scoreColor.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${attempt.percentage}分",
                                color = scoreColor,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(attempt.examTitle, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(
                                "答對 ${attempt.correctCount}/${attempt.totalQuestions} 題 · ${formatTimeShort(attempt.finishedAt)}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontSize = 13.sp
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TextSecondary)
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun HeroStatChip(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(label, color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp)
    }
}

@Composable
private fun BigActionCard(
    stepLabel: String,
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    accentBg: Color,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BorderLight),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(accentBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stepLabel, color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = TextPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, fontSize = 13.sp, lineHeight = 18.sp)
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TextSecondary)
        }
    }
}
