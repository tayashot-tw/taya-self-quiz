package com.examlens.app.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.examlens.app.data.model.AiProvider
import com.examlens.app.data.prefs.AiSettings
import com.examlens.app.domain.DetectedClipboardKey
import com.examlens.app.domain.OAuthKeyImporter
import com.examlens.app.ui.theme.BorderLight
import com.examlens.app.ui.theme.BrandBlue
import com.examlens.app.ui.theme.BrandBlueLight
import com.examlens.app.ui.theme.FillAmber
import com.examlens.app.ui.theme.FillAmberBg
import com.examlens.app.ui.theme.TextPrimary
import com.examlens.app.ui.theme.TextSecondary
import com.examlens.app.ui.theme.TfGreen
import com.examlens.app.ui.theme.TfGreenBg
import com.examlens.app.ui.theme.WrongRed
import com.examlens.app.ui.theme.WrongRedBg
import com.examlens.app.ui.viewmodel.MainViewModel
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val windowInfo = LocalWindowInfo.current
    val currentSettings by viewModel.aiSettings.collectAsState()
    val isOAuthLoggingIn by viewModel.isOAuthLoggingIn.collectAsState()
    val isBusyGlobal by viewModel.isBusyGlobal.collectAsState()

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importBackupFile(uri)
        }
    }

    var detectedClipboardKey by remember { mutableStateOf<DetectedClipboardKey?>(null) }
    var showAiStudioWizard by remember { mutableStateOf(false) }
    var waitingForGoogleStudio by remember { mutableStateOf(false) }

    // Manual section state
    var showAdvancedManual by remember { mutableStateOf(false) }
    var manualProvider by remember(currentSettings) {
        mutableStateOf(
            if (currentSettings.provider == AiProvider.OFFLINE) AiProvider.GEMINI else currentSettings.provider
        )
    }
    var manualApiKey by remember(currentSettings) { mutableStateOf(currentSettings.apiKey) }
    var manualModel by remember(currentSettings) { mutableStateOf(currentSettings.modelName) }
    var manualBaseUrl by remember(currentSettings) { mutableStateOf(currentSettings.baseUrl) }

    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showSelectiveBackupDialog by remember { mutableStateOf(false) }

    fun readClipboardText(): String? {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        return cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
    }

    fun tryImportFromClipboard(showErrorIfNotFound: Boolean) {
        val clipText = readClipboardText()
        if (clipText.isNullOrBlank()) {
            if (showErrorIfNotFound) viewModel.showMessage("剪貼簿目前是空的，請先在網頁點擊「複製」金鑰喔！")
            return
        }
        val validation = OAuthKeyImporter.validateKeyInput(clipText)
        if (!validation.isValid) {
            if (showErrorIfNotFound) viewModel.showMessage(validation.message)
            return
        }
        val found = OAuthKeyImporter.detectKeyInText(clipText)
        if (found != null) {
            waitingForGoogleStudio = false
            showAiStudioWizard = false
            detectedClipboardKey = null
            testing = true
            testResult = null
            viewModel.importDetectedKey(found) { msg ->
                testing = false
                testResult = msg
            }
        } else if (showErrorIfNotFound) {
            viewModel.showMessage("剪貼簿內容不是標準 Gemini/OpenRouter 金鑰，已改放到下方手動輸入框供您確認。")
            manualApiKey = clipText
            showAdvancedManual = true
            showAiStudioWizard = false
        }
    }

    // Properly wait until the Android Window truly has focus (required on Android 10+ for clipboard!)
    LaunchedEffect(windowInfo.isWindowFocused, waitingForGoogleStudio, currentSettings) {
        if (currentSettings.localModel != null) {
            waitingForGoogleStudio = false
            showAiStudioWizard = false
            detectedClipboardKey = null
            showAdvancedManual = false
            return@LaunchedEffect
        }
        if (windowInfo.isWindowFocused) {
            delay(180)
            val clipText = readClipboardText()
            val found = OAuthKeyImporter.detectKeyInText(clipText)
            if (found != null && found.apiKey != currentSettings.apiKey) {
                if (waitingForGoogleStudio) {
                    waitingForGoogleStudio = false
                    showAiStudioWizard = false
                    detectedClipboardKey = null
                    testing = true
                    testResult = null
                    viewModel.importDetectedKey(found) { msg ->
                        testing = false
                        testResult = msg
                    }
                } else {
                    detectedClipboardKey = found
                }
            }
        }
    }

    fun openUrlInBrowser(url: String) {
        runCatching {
            CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
                .launchUrl(context, Uri.parse(url))
        }.onFailure {
            val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(fallback)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Text("帳號與 AI 引擎設定", style = MaterialTheme.typography.titleLarge)
        }

        // Security & Confidential Exam Warning Card (always visible!)
        Card(
            colors = CardDefaults.cardColors(containerColor = FillAmberBg),
            border = BorderStroke(1.dp, FillAmber.copy(alpha = 0.55f)),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = FillAmber, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "資安與機敏題庫提醒（請詳閱）",
                        fontWeight = FontWeight.Bold,
                        color = FillAmber,
                        fontSize = 14.sp
                    )
                }
                Text(
                    "• 啟用雲端 AI（Google Gemini／OpenRouter／OpenAI）時，考卷圖片與文字會傳送至該服務商伺服器處理（免費版 API 資料可能依其條款用於模型改進）。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = TextPrimary
                )
                Text(
                    "• 🔒 機敏或內部題庫請選「內建離線辨識」或「本機 AI 辨識」。兩者都在手機處理考卷，不會自動切換到雲端。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
            }
        }

        LocalModelCard(viewModel, currentSettings)

        // Current Connection Status Card
        if (currentSettings.isCloudEnabled) {
            Card(
                colors = CardDefaults.cardColors(containerColor = TfGreenBg),
                border = BorderStroke(1.dp, TfGreen.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = TfGreen, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("已啟用 AI 增強模式", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = TfGreen)
                            Text(
                                text = currentSettings.accountLabel.ifBlank { currentSettings.provider.label },
                                fontSize = 13.sp,
                                color = TextPrimary
                            )
                        }
                    }

                    Text(
                        text = "金鑰狀態：${OAuthKeyImporter.maskApiKey(currentSettings.apiKey)}（僅安全存於本機）",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )

                    val presetModels = when (currentSettings.provider) {
                        AiProvider.OPENROUTER -> listOf(
                            "openrouter/auto" to "自動選擇最適模型（推薦）",
                            "google/gemini-3.5-flash" to "Gemini 3.5 Flash",
                            "openai/gpt-4o-mini" to "GPT-4o mini"
                        )
                        AiProvider.GEMINI -> listOf(
                            "gemini-3.5-flash-lite" to "Gemini 3.5 Flash-Lite（推薦）",
                            "gemini-3.5-flash" to "Gemini 3.5 Flash（進階）"
                        )
                        else -> listOf(
                            "gpt-4o-mini" to "GPT-4o mini",
                            "gpt-4o" to "GPT-4o"
                        )
                    }

                    Text("切換 AI 模型（點一下即可）：", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        presetModels.forEach { (id, label) ->
                            FilterChip(
                                selected = currentSettings.effectiveModel == id,
                                onClick = { viewModel.updateActiveModel(id) },
                                label = { Text(label, fontSize = 13.sp) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                testing = true
                                testResult = null
                                viewModel.testAiConnection(currentSettings) { msg ->
                                    testing = false
                                    testResult = msg
                                }
                            },
                            enabled = !testing,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(if (testing) "測試中..." else "測試連線")
                        }
                        Button(
                            onClick = {
                                testResult = null
                                viewModel.logoutAiAccount()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = WrongRed),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("登出帳號")
                        }
                    }

                    if (testResult != null) {
                        Text(
                            text = testResult!!,
                            color = if (testResult!!.contains("成功")) TfGreen else WrongRed,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        } else if (currentSettings.localModel == null) {
            // Auto-detected clipboard key banner
            val detected = detectedClipboardKey
            if (detected != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = TfGreenBg),
                    border = BorderStroke(1.5.dp, TfGreen),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "✨ 偵測到新的 ${detected.provider.label} 金鑰（${detected.maskedKey}）",
                            fontWeight = FontWeight.Bold,
                            color = TfGreen,
                            fontSize = 15.sp
                        )
                        Button(
                            onClick = {
                                testing = true
                                testResult = null
                                viewModel.importDetectedKey(detected) { msg ->
                                    testing = false
                                    testResult = msg
                                }
                                detectedClipboardKey = null
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = TfGreen),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("一鍵自動匯入並測試連線")
                        }
                    }
                }
            }

            // Method 1: True zero-copy OAuth Account Login (OpenRouter)
            Card(
                colors = CardDefaults.cardColors(containerColor = BrandBlueLight),
                border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = BrandBlue)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "方式 1（最省事）：登入帳號全自動匯入",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = BrandBlue
                        )
                    }
                    Text(
                        "完全不用複製貼上！點下方按鈕用 Google 帳號或 Email 登入 OpenRouter，按一下「Authorize（授權）」就會自動匯入金鑰並跳回本 App。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )

                    if (isOAuthLoggingIn) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Text(
                                "正在等待瀏覽器完成帳號授權...",
                                fontWeight = FontWeight.SemiBold,
                                color = BrandBlue,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { viewModel.cancelAccountLogin() }) {
                                Text("取消")
                            }
                        }
                    } else {
                        Button(
                            onClick = {
                                viewModel.startOpenRouterAccountLogin { authUrl ->
                                    openUrlInBrowser(authUrl)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("登入帳號並自動匯入（免複製）", fontSize = 15.sp)
                        }
                    }
                }
            }

            // Method 2: Guided 3-step Google AI Studio Wizard
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, BorderLight),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "方式 2（Google 免費額度）：Google AI Studio 精靈引導",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text(
                        "因 Google 安全性規定不允許第三方 App 直接抓取帳號金鑰，我們準備了「3 步驟互動引導」帶您 30 秒建立並自動匯入：",
                        style = MaterialTheme.typography.bodyMedium
                    )

                    MiniStepRow("1", "打開 Google AI Studio 並用 Google 帳號登入")
                    MiniStepRow("2", "點「Create API key」建立後，點旁邊「Copy 複製圖示」")
                    MiniStepRow("3", "切回「手機刷題不求人」自動感應匯入（或點一鍵匯入按鈕）")

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { showAiStudioWizard = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("開始 3 步驟引導")
                        }
                        OutlinedButton(
                            onClick = { tryImportFromClipboard(showErrorIfNotFound = true) },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("一鍵匯入")
                        }
                    }
                }
            }

            // Offline reassurance card
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, BorderLight),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("📱 目前為「離線內建模式」", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(
                        "不設定任何 AI 帳號也能直接拍照辨識考卷、生成模擬考、自動批改並將近幾次錯題編成新考卷。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        // Method 3: Manual paste with built-in step-by-step tutorial & validator!
        if (currentSettings.localModel == null) Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderLight),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAdvancedManual = !showAdvancedManual },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("手動貼上 API 金鑰（附圖文步驟教學）", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    }
                    Icon(
                        imageVector = if (showAdvancedManual) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = TextSecondary
                    )
                }

                AnimatedVisibility(visible = showAdvancedManual) {
                    val validation = remember(manualApiKey) { OAuthKeyImporter.validateKeyInput(manualApiKey) }
                    val keyPortalUrl = when (manualProvider) {
                        AiProvider.GEMINI -> "https://aistudio.google.com/app/apikey"
                        AiProvider.OPENROUTER -> "https://openrouter.ai/keys"
                        else -> "https://platform.openai.com/api-keys"
                    }

                    Column(
                        modifier = Modifier.padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Built-in Step-by-Step Tutorial Box
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(FillAmberBg)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "📖 手動取得與貼上教學（${manualProvider.label}）",
                                fontWeight = FontWeight.Bold,
                                color = FillAmber,
                                fontSize = 14.sp
                            )
                            when (manualProvider) {
                                AiProvider.GEMINI -> {
                                    Text("① 點下方「開啟申請頁面」進入 Google AI Studio 並登入 Google 帳號。", fontSize = 13.sp)
                                    Text("② 點藍色的「Create API key（建立 API 金鑰）」按鈕，若詢問專案請選「建立新專案」即可。", fontSize = 13.sp)
                                    Text("③ 點金鑰右側的「複製（Copy）」圖示（完整金鑰以 AQ. 或 AIza 開頭）。", fontSize = 13.sp)
                                    Text("④ 回到這裡點「一鍵貼上」→「儲存並測試連線」就完成！", fontSize = 13.sp)
                                    Text("⚠️ 提醒：請務必點「複製圖示」，不要手動反白含有「...」的縮略預覽字。", fontSize = 12.sp, color = WrongRed)
                                }
                                AiProvider.OPENROUTER -> {
                                    Text("① 開啟 OpenRouter 金鑰頁並登入帳號。", fontSize = 13.sp)
                                    Text("② 點「Create Key」，輸入名稱後點建立。", fontSize = 13.sp)
                                    Text("③ 複製以 sk-or-v1- 開頭的金鑰，回到這裡點「一鍵貼上」。", fontSize = 13.sp)
                                }
                                else -> {
                                    Text("① 開啟您的 AI 平台 API Keys 頁面並建立一把新金鑰（通常以 sk- 開頭）。", fontSize = 13.sp)
                                    Text("② 若使用第三方相容服務（如 Groq、DeepSeek），請一併填寫 Base URL 與模型名稱。", fontSize = 13.sp)
                                }
                            }
                            OutlinedButton(
                                onClick = { openUrlInBrowser(keyPortalUrl) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("開啟申請金鑰網頁", fontSize = 13.sp)
                            }
                        }

                        Text("1. 選擇服務商", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        listOf(AiProvider.GEMINI, AiProvider.OPENROUTER, AiProvider.OPENAI_COMPATIBLE).forEach { p ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { manualProvider = p },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = manualProvider == p, onClick = { manualProvider = p })
                                Text(p.label, fontSize = 14.sp)
                            }
                        }

                        Text("2. 貼上金鑰", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = manualApiKey,
                                onValueChange = {
                                    manualApiKey = it
                                    val auto = OAuthKeyImporter.detectKeyInText(it)
                                    if (auto != null) manualProvider = auto.provider
                                },
                                label = { Text("API Key") },
                                placeholder = { Text("例如 AQ.Ab8... 或 AIza...") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = {
                                    val clip = readClipboardText()
                                    if (clip.isNullOrBlank()) {
                                        viewModel.showMessage("剪貼簿是空的，請先複製金鑰")
                                    } else {
                                        manualApiKey = clip
                                        val auto = OAuthKeyImporter.detectKeyInText(clip)
                                        if (auto != null) manualProvider = auto.provider
                                    }
                                },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = "一鍵貼上", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("貼上")
                            }
                        }

                        // Real-time validation hint
                        if (manualApiKey.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (validation.isValid) TfGreenBg else WrongRedBg)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = validation.message,
                                    color = if (validation.isValid) TfGreen else WrongRed,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        OutlinedTextField(
                            value = manualModel,
                            onValueChange = { manualModel = it },
                            label = { Text("模型名稱（建議留空，自動用最新：${manualProvider.defaultModel}）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (manualProvider == AiProvider.OPENAI_COMPATIBLE) {
                            OutlinedTextField(
                                value = manualBaseUrl,
                                onValueChange = { manualBaseUrl = it },
                                label = { Text("Base URL（留空用預設）") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Button(
                            onClick = {
                                val newSettings = AiSettings(
                                    provider = manualProvider,
                                    apiKey = manualApiKey.trim(),
                                    modelName = manualModel.trim(),
                                    baseUrl = manualBaseUrl.trim(),
                                    accountLabel = "手動設定（${manualProvider.label}）"
                                )
                                viewModel.saveAiSettings(newSettings)
                                showAdvancedManual = false
                                testing = true
                                testResult = null
                                viewModel.testAiConnection(newSettings) { msg ->
                                    testing = false
                                    testResult = msg
                                }
                            },
                            enabled = validation.isValid,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("儲存並自動測試連線", fontSize = 15.sp)
                        }
                    }
                }
            }
        }

        // Data management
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
                Text("資料管理與完整備份", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    "所有考卷、原始考卷圖片、作答紀錄、錯題本與帳號金鑰都安全儲存在您的手機本機中。",
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { showSelectiveBackupDialog = true },
                        enabled = !isBusyGlobal,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isBusyGlobal) "打包中..." else "匯出題庫備份", fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            importBackupLauncher.launch(
                                arrayOf(
                                    "application/zip",
                                    "application/x-zip-compressed",
                                    "application/json",
                                    "application/octet-stream",
                                    "*/*"
                                )
                            )
                        },
                        enabled = !isBusyGlobal,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("匯入題庫備份", fontSize = 13.sp)
                    }
                }
                Text(
                    "💡 可自由勾選「單獨一份」或「多份特定題庫」打包成 .zip（完整包含原始考卷照片與單題裁切圖），換機、備份或分享給同事都不遺失原圖；也支援匯入網頁版 .json 備份檔。",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.createSampleExam() },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("再載入範例卷")
                    }
                    Button(
                        onClick = { showClearConfirm = true },
                        colors = ButtonDefaults.buttonColors(containerColor = WrongRed),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("清除全部資料")
                    }
                }
            }
        }

        Text(
            text = "手機刷題不求人 v1.8.2（MIT 開源授權）\n僅供個人學習複習，匯入考卷請遵守著作權及單位資安規範。",
            fontSize = 11.sp,
            color = TextSecondary,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
        Spacer(Modifier.height(16.dp))
    }

    if (showSelectiveBackupDialog) {
        SelectiveBackupExportDialog(
            viewModel = viewModel,
            onDismiss = { showSelectiveBackupDialog = false }
        )
    }

    // 3-Step Interactive Google AI Studio Wizard Dialog
    if (showAiStudioWizard) {
        AlertDialog(
            onDismissRequest = {
                showAiStudioWizard = false
                waitingForGoogleStudio = false
            },
            title = { Text("Google AI Studio 3 步驟精靈") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "跟著以下 3 步操作，點「複製」後回到這個畫面就會自動完成匯入！",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )

                    WizardStepCard(
                        step = "1",
                        title = "開啟網頁並登入 Google 帳號",
                        desc = "點下方藍色按鈕開啟 Google AI Studio，若出現條款請勾選同意。"
                    )
                    Button(
                        onClick = {
                            waitingForGoogleStudio = true
                            openUrlInBrowser("https://aistudio.google.com/app/apikey")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("第 1 步：開啟 Google AI Studio")
                    }

                    WizardStepCard(
                        step = "2",
                        title = "建立並「點圖示複製」金鑰",
                        desc = "在網頁右上角或中間點「Create API key（建立金鑰）」→ 選一個專案建立 → 點金鑰旁邊的「複製圖示（Copy）」。\n⚠️ 不要用手選有「...」的縮略字！"
                    )

                    WizardStepCard(
                        step = "3",
                        title = "切回本 App 自動匯入",
                        desc = "複製完直接按返回鍵回到這裡，系統會自動匯入並測試連線；若沒有自動觸發，點下方綠色按鈕即可一鍵完成！"
                    )
                    Button(
                        onClick = { tryImportFromClipboard(showErrorIfNotFound = true) },
                        colors = ButtonDefaults.buttonColors(containerColor = TfGreen),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("第 3 步：我複製好了，一鍵匯入並測試")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showAiStudioWizard = false
                    waitingForGoogleStudio = false
                }) { Text("關閉") }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("確定清除所有資料？") },
            text = { Text("這將會刪除所有匯入的考卷、測驗紀錄與錯題本，且無法復原。") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearAllData()
                        showClearConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WrongRed)
                ) { Text("確定清除") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun MiniStepRow(number: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(BrandBlueLight),
            contentAlignment = Alignment.Center
        ) {
            Text(number, color = BrandBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 13.sp, color = TextPrimary)
    }
}

@Composable
private fun WizardStepCard(step: String, title: String, desc: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(BrandBlueLight.copy(alpha = 0.65f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(BrandBlue),
                contentAlignment = Alignment.Center
            ) {
                Text(step, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(8.dp))
            Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
        }
        Text(desc, fontSize = 12.sp, lineHeight = 18.sp, color = TextSecondary)
    }
}

@Composable
internal fun SelectiveBackupExportDialog(
    viewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val allExams by viewModel.exams.collectAsState()
    val exams = remember(allExams) { allExams.sortedByDescending { it.sourceType.isBank } }
    val allQuestions by viewModel.allQuestions.collectAsState()
    val wrongRecords by viewModel.wrongRecords.collectAsState()
    val isBusyGlobal by viewModel.isBusyGlobal.collectAsState()

    val countByExam = remember(allQuestions) { allQuestions.groupingBy { it.examId }.eachCount() }
    val imgCountByExam = remember(allQuestions) {
        allQuestions.groupBy { it.examId }.mapValues { (_, qs) ->
            qs.flatMap { viewModel.decodeList(it.sourceImagePathsJson) }.distinct().size
        }
    }

    var selectedIds by remember(exams) {
        mutableStateOf(exams.map { it.id }.toSet())
    }
    var includeWrongs by remember { mutableStateOf(true) }

    val selectedQuestionTotal = remember(selectedIds, countByExam) {
        selectedIds.sumOf { countByExam[it] ?: 0 }
    }

    AlertDialog(
        onDismissRequest = { if (!isBusyGlobal) onDismiss() },
        title = { Text("選擇要備份的題庫（含原圖）") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "可自由勾選單獨一份或多份特定題庫，連同原始考卷與單題裁切圖一起無損打包成 .zip：",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { selectedIds = exams.map { it.id }.toSet() },
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("全選", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = { selectedIds = emptySet() },
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("全不選", fontSize = 12.sp) }
                }

                if (exams.isEmpty()) {
                    Text("目前沒有任何考卷資料。", color = TextSecondary, fontSize = 13.sp)
                } else {
                    exams.forEach { exam ->
                        val checked = exam.id in selectedIds
                        val qCount = countByExam[exam.id] ?: 0
                        val imgCount = imgCountByExam[exam.id] ?: 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (checked) BrandBlueLight.copy(alpha = 0.45f) else Color.Transparent)
                                .clickable {
                                    selectedIds = if (checked) selectedIds - exam.id else selectedIds + exam.id
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selectedIds = if (it) selectedIds + exam.id else selectedIds - exam.id
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(exam.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                                Text(
                                    text = "${exam.sourceType.label} · ${exam.subject} · 共 $qCount 題" + if (imgCount > 0) " · 含 $imgCount 張原圖" else " · 純文字",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }

                if (wrongRecords.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { includeWrongs = !includeWrongs }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = includeWrongs, onCheckedChange = { includeWrongs = it })
                        Text(
                            "一併匯出錯題本紀錄（共 ${wrongRecords.size} 筆）",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextPrimary
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val chosen = selectedIds
                    val wrongs = includeWrongs
                    onDismiss()
                    viewModel.exportFullBackup(
                        selectedExamIds = chosen,
                        includeWrongRecords = wrongs
                    ) { summary ->
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            summary.file
                        )
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/zip"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, "手機刷題不求人－題庫備份（含原圖）")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "儲存或分享題庫備份 (.zip)"))
                    }
                },
                enabled = !isBusyGlobal && (selectedIds.isNotEmpty() || (includeWrongs && wrongRecords.isNotEmpty()))
            ) {
                Text("匯出（${selectedIds.size} 份 / $selectedQuestionTotal 題）")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusyGlobal) { Text("取消") }
        }
    )
}
