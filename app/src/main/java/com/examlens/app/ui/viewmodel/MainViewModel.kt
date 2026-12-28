package com.examlens.app.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.examlens.app.ExamLensApp
import com.examlens.app.data.model.AiProvider
import com.examlens.app.data.model.LocalModel
import com.examlens.app.data.model.RecognitionMode
import com.examlens.app.data.model.AnswerSource
import com.examlens.app.data.model.AttemptAnswerEntity
import com.examlens.app.data.model.AttemptEntity
import com.examlens.app.data.model.ExamEntity
import com.examlens.app.data.model.ExamSourceType
import com.examlens.app.data.model.QuestionDraft
import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.data.model.QuestionType
import com.examlens.app.data.model.WrongRecordEntity
import com.examlens.app.data.prefs.AiSettings
import com.examlens.app.domain.BackupExportSummary
import com.examlens.app.domain.BackupImportSummary
import com.examlens.app.domain.DetectedClipboardKey
import com.examlens.app.domain.ExamParser
import com.examlens.app.domain.LocalRecognition
import com.examlens.app.domain.MockExamGenerator
import com.examlens.app.domain.OAuthKeyImporter
import com.examlens.app.domain.OcrPageResult
import com.examlens.app.domain.QuestionCropper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class ScanEditorState(
    val isProcessing: Boolean = false,
    val statusText: String = "",
    val rawRecognizedText: String = "",
    val examTitle: String = "",
    val examSubject: String = "一般科目",
    val drafts: List<QuestionDraft> = emptyList(),
    val usedAi: Boolean = false,
    val recognitionNote: String = "",
    val canStopLocalAi: Boolean = false,
    val targetAppendExamId: Long? = null,
    val targetAppendExamTitle: String = "",
    val allowAiInferAnswers: Boolean = true,
    val sourceImagePaths: List<String> = emptyList()
)

data class ActiveExamSession(
    val exam: ExamEntity,
    val questions: List<QuestionEntity>,
    val currentIndex: Int = 0,
    val answers: Map<Long, String> = emptyMap(),
    val startedAt: Long = System.currentTimeMillis(),
    val isGrading: Boolean = false
)

data class AttemptDetailState(
    val attempt: AttemptEntity,
    val answers: List<AttemptAnswerEntity>
)

data class DashboardStats(
    val examCount: Int = 0,
    val totalQuestionCount: Int = 0,
    val attemptCount: Int = 0,
    val unmasteredWrongCount: Int = 0
)

class MainViewModel(private val app: ExamLensApp) : ViewModel() {

    private val repo = app.repository
    private val prefs = app.preferences

    val exams: StateFlow<List<ExamEntity>> = repo.examsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allQuestions: StateFlow<List<QuestionEntity>> = repo.allQuestionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val attempts: StateFlow<List<AttemptEntity>> = repo.attemptsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val wrongRecords: StateFlow<List<WrongRecordEntity>> = repo.wrongRecordsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val stats: StateFlow<DashboardStats> = combine(
        exams, allQuestions, attempts, wrongRecords
    ) { e, q, a, w ->
        DashboardStats(
            examCount = e.size,
            totalQuestionCount = MockExamGenerator.bankQuestions(e, q).size,
            attemptCount = a.size,
            unmasteredWrongCount = w.count { !it.mastered }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardStats())

    private val _aiSettings = MutableStateFlow(prefs.loadAiSettings())
    val aiSettings: StateFlow<AiSettings> = _aiSettings.asStateFlow()
    val localModels = LocalModelController(app, viewModelScope, ::selectRecognition)
    @Volatile private var stopLocal = false

    fun stopLocalRecognition() {
        stopLocal = true
        _scanState.update { it.copy(canStopLocalAi = false, statusText = "本段結束後改用內建離線辨識…") }
    }

    fun selectRecognition(mode: RecognitionMode) {
        val settings = _aiSettings.value.copy(mode = mode)
        prefs.saveAiSettings(settings)
        _aiSettings.value = settings
    }

    private val _scanState = MutableStateFlow(ScanEditorState())
    val scanState: StateFlow<ScanEditorState> = _scanState.asStateFlow()

    private val _activeSession = MutableStateFlow<ActiveExamSession?>(null)
    val activeSession: StateFlow<ActiveExamSession?> = _activeSession.asStateFlow()

    private val _attemptDetail = MutableStateFlow<AttemptDetailState?>(null)
    val attemptDetail: StateFlow<AttemptDetailState?> = _attemptDetail.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _isBusyGlobal = MutableStateFlow(false)
    val isBusyGlobal: StateFlow<Boolean> = _isBusyGlobal.asStateFlow()

    private val _isOAuthLoggingIn = MutableStateFlow(false)
    val isOAuthLoggingIn: StateFlow<Boolean> = _isOAuthLoggingIn.asStateFlow()

    private val _autoAdvanceNext = MutableStateFlow(prefs.isAutoAdvanceEnabled())
    val autoAdvanceNext: StateFlow<Boolean> = _autoAdvanceNext.asStateFlow()

    fun setAutoAdvanceNext(enabled: Boolean) {
        prefs.setAutoAdvanceEnabled(enabled)
        _autoAdvanceNext.value = enabled
    }

    private val _managingExamId = MutableStateFlow<Long?>(null)
    val managingExamId: StateFlow<Long?> = _managingExamId.asStateFlow()

    val managingExam: StateFlow<ExamEntity?> = combine(_managingExamId, exams) { id, list ->
        if (id == null) null else list.firstOrNull { it.id == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val managingQuestions: StateFlow<List<QuestionEntity>> = combine(_managingExamId, allQuestions) { id, list ->
        if (id == null) emptyList()
        else list.filter { it.examId == id }.sortedWith(compareBy({ it.orderIndex }, { it.id }))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun decodeList(json: String): List<String> = repo.decodeList(json)

    fun clearToast() {
        _toastMessage.value = null
    }

    fun showMessage(msg: String) {
        _toastMessage.value = msg
    }

    // ---- Settings & Account Login Auto-Import ----
    fun saveAiSettings(settings: AiSettings) {
        prefs.saveAiSettings(settings)
        _aiSettings.value = settings
        showMessage("設定已儲存")
    }

    fun startOpenRouterAccountLogin(onLaunchBrowser: (String) -> Unit) {
        if (_isOAuthLoggingIn.value) return
        val initialSettings = _aiSettings.value
        viewModelScope.launch {
            _isOAuthLoggingIn.value = true
            val result = OAuthKeyImporter.performOpenRouterPkceLogin(
                onAuthUrlReady = onLaunchBrowser
            )
            _isOAuthLoggingIn.value = false
            if (_aiSettings.value !== initialSettings) return@launch
            result.onSuccess { imported ->
                val newSettings = AiSettings(
                    provider = AiProvider.OPENROUTER,
                    apiKey = imported.apiKey,
                    modelName = AiProvider.OPENROUTER.defaultModel,
                    baseUrl = AiProvider.OPENROUTER.defaultBaseUrl,
                    accountLabel = imported.accountLabel
                )
                prefs.saveAiSettings(newSettings)
                _aiSettings.value = newSettings
                showMessage("✅ 帳號登入成功！已自動匯入 AI 金鑰並啟用 AI 模式")
            }.onFailure { err ->
                showMessage("未完成登入：${err.message}")
            }
        }
    }

    fun cancelAccountLogin() {
        OAuthKeyImporter.cancelPendingLogin()
        _isOAuthLoggingIn.value = false
    }

    fun importDetectedKey(
        detected: DetectedClipboardKey,
        onTestFinished: ((String) -> Unit)? = null
    ) {
        val label = when (detected.provider) {
            AiProvider.GEMINI -> "已透過 Google AI Studio 匯入"
            AiProvider.OPENROUTER -> "已匯入 OpenRouter 金鑰"
            AiProvider.OPENAI_COMPATIBLE -> "已匯入 OpenAI 相容金鑰"
            AiProvider.OFFLINE -> ""
        }
        val newSettings = AiSettings(
            provider = detected.provider,
            apiKey = detected.apiKey,
            modelName = detected.provider.defaultModel,
            baseUrl = detected.provider.defaultBaseUrl,
            accountLabel = label
        )
        prefs.saveAiSettings(newSettings)
        _aiSettings.value = newSettings
        showMessage("✅ 已自動匯入 ${detected.provider.label} 金鑰，正在測試連線...")
        if (onTestFinished != null) {
            testAiConnection(newSettings, onTestFinished)
        }
    }

    fun updateActiveModel(model: String) {
        val updated = _aiSettings.value.copy(modelName = model)
        prefs.saveAiSettings(updated)
        _aiSettings.value = updated
        showMessage("已切換 AI 模型為 $model")
    }

    fun logoutAiAccount() {
        val offline = prefs.clearAiAccount()
        _aiSettings.value = offline
        showMessage("已登出並移除金鑰，切換回離線內建模式")
    }

    fun testAiConnection(settings: AiSettings, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val res = app.aiExamService.testConnection(settings)
            val msg = res.getOrElse { "連線失敗：${it.message}" }
            onDone(msg)
        }
    }

    // ---- Sample Exam ----
    fun createSampleExam(onCreated: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val id = repo.createSampleExam()
            showMessage("已建立範例考卷（含是非、選擇、填充、問答共 8 題）")
            onCreated(id)
        }
    }

    // ---- Scan & Import ----
    fun importImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val settings = _aiSettings.value
        viewModelScope.launch {
            _scanState.update { it.copy(isProcessing = true, statusText = "正在讀取照片並辨識文字...") }
            runCatching {
                val doc = app.documentExtractor.loadImages(uris)
                if (doc.pageBitmaps.isEmpty()) error("無法讀取所選照片，請重試。")
                processImportedContent(doc.displayName, doc.rawText, doc.pageBitmaps, settings)
            }.onFailure { err ->
                _scanState.update { it.copy(isProcessing = false, statusText = "") }
                showMessage("辨識失敗：${err.message}")
            }
        }
    }

    fun importDocument(uri: Uri) {
        val settings = _aiSettings.value
        viewModelScope.launch {
            // If user picked a full backup (.zip or .json), restore directly without OCR!
            if (app.documentExtractor.isZipUri(uri) || app.documentExtractor.isJsonUri(uri)) {
                importBackupFile(uri)
                return@launch
            }

            if (app.documentExtractor.isPdfUri(uri)) {
                _scanState.update { it.copy(isProcessing = true, statusText = "正在準備讀取 PDF 考卷...") }
                runCatching {
                    val streamed = app.documentExtractor.processPdfStreaming(
                        uri = uri,
                        ocrEngine = app.ocrEngine,
                        maxPages = 100
                    ) { current, total ->
                        _scanState.update {
                            it.copy(statusText = "正在逐頁讀取 PDF（第 $current / $total 頁）...")
                        }
                    }
                    if (streamed.fullText.isBlank()) {
                        streamed.previewBitmaps.forEach { if (!it.isRecycled) it.recycle() }
                        error("PDF 頁面中找不到可辨識的文字，請確認檔案內容清晰且非空白頁。")
                    }

                    val cleanTitle = streamed.displayName.substringBeforeLast('.').ifBlank { "匯入PDF考卷" }
                    val isExportedFormat = ExamParser.isExportedExamFormat(streamed.fullText)
                    settings.localModel?.let { model ->
                        streamed.previewBitmaps.forEach { if (!it.isRecycled) it.recycle() }
                        val limit = if (streamed.totalPages > streamed.processedPages)
                            "原檔共 ${streamed.totalPages} 頁，只處理前 ${streamed.processedPages} 頁。" else ""
                        processLocalImport(model, cleanTitle, streamed.fullText, streamed.savedPagePaths, streamed.ocrPages, limit)
                        return@runCatching
                    }

                    // Use AI Vision ONLY for small (<= 6 pages) non-exported PDFs when AI is enabled
                    if (!isExportedFormat && streamed.previewBitmaps.isNotEmpty() && settings.isCloudEnabled) {
                        processImportedContent(
                            displayName = streamed.displayName,
                            initialText = streamed.fullText,
                            bitmaps = streamed.previewBitmaps,
                            settings = settings,
                            preSavedPagePaths = streamed.savedPagePaths,
                            preOcrPages = streamed.ocrPages
                        )
                        return@runCatching
                    }

                    // Streaming offline path: supports up to 100 pages with low RAM + per-question image cropping!
                    streamed.previewBitmaps.forEach { if (!it.isRecycled) it.recycle() }
                    _scanState.update { it.copy(statusText = "正在整理全部題目與答案（共 ${streamed.processedPages} 頁）...") }

                    val pageTexts = streamed.ocrPages.map { it.text }.filter { it.isNotBlank() }
                    val parsed = if (pageTexts.size >= 2) {
                        ExamParser.parsePages(pageTexts, fallbackTitle = cleanTitle)
                    } else {
                        ExamParser.parse(streamed.fullText, fallbackTitle = cleanTitle)
                    }

                    _scanState.update {
                        it.copy(statusText = "正在為 ${parsed.questions.size} 題自動剪裁原始題圖...")
                    }
                    val withCropped = QuestionCropper.cropAndAttachFromSavedPages(
                        context = app,
                        drafts = parsed.questions,
                        savedPagePaths = streamed.savedPagePaths,
                        ocrPages = streamed.ocrPages,
                        sourceRawText = streamed.fullText
                    )

                    val prevTargetId = _scanState.value.targetAppendExamId
                    val prevTargetTitle = _scanState.value.targetAppendExamTitle
                    val allowInfer = _scanState.value.allowAiInferAnswers
                    _scanState.value = ScanEditorState(
                        isProcessing = false,
                        statusText = "",
                        rawRecognizedText = streamed.fullText,
                        examTitle = parsed.suggestedTitle,
                        examSubject = parsed.suggestedSubject,
                        drafts = withCropped,
                        usedAi = false,
                        targetAppendExamId = prevTargetId,
                        targetAppendExamTitle = prevTargetTitle,
                        allowAiInferAnswers = allowInfer,
                        sourceImagePaths = streamed.savedPagePaths.take(6)
                    )

                    if (withCropped.isEmpty()) {
                        showMessage("PDF 已讀取 ${streamed.processedPages} 頁，但未能自動拆出題號，可點「原文」檢視或手動加題。")
                    } else {
                        val truncNote = if (streamed.totalPages > streamed.processedPages) {
                            "（原檔共 ${streamed.totalPages} 頁，已讀取前 ${streamed.processedPages} 頁）"
                        } else {
                            ""
                        }
                        val formatNote = if (isExportedFormat) "已自動辨識匯出考卷格式，" else ""
                        showMessage("✅ ${formatNote}成功從 ${streamed.processedPages} 頁 PDF 辨識出 ${withCropped.size} 題$truncNote！")
                    }
                }.onFailure { err ->
                    _scanState.update { it.copy(isProcessing = false, statusText = "") }
                    showMessage("匯入 PDF 失敗：${err.message}")
                }
                return@launch
            }

            _scanState.update { it.copy(isProcessing = true, statusText = "正在解析文件內容...") }
            runCatching {
                val doc = app.documentExtractor.loadFile(uri)
                if (doc.rawText.isBlank() && doc.pageBitmaps.isEmpty()) {
                    error("檔案中找不到可辨識的文字或頁面。")
                }
                processImportedContent(doc.displayName, doc.rawText, doc.pageBitmaps, settings)
            }.onFailure { err ->
                _scanState.update { it.copy(isProcessing = false, statusText = "") }
                showMessage("匯入失敗：${err.message}")
            }
        }
    }

    fun parsePastedText(text: String) {
        val settings = _aiSettings.value
        if (text.isBlank()) {
            showMessage("請先貼上考卷文字")
            return
        }
        viewModelScope.launch {
            _scanState.update { it.copy(isProcessing = true, statusText = "正在分析題目與題型...") }
            runCatching {
                processImportedContent("貼上文字考卷", text, emptyList(), settings)
            }.onFailure { err ->
                _scanState.update { it.copy(isProcessing = false, statusText = "") }
                showMessage("解析失敗：${err.message}")
            }
        }
    }

    private suspend fun processLocalImport(
        model: LocalModel, title: String, raw: String, paths: List<String>,
        pages: List<OcrPageResult>, note: String = ""
    ) {
        val texts = pages.map { it.text }.ifEmpty { listOf(raw) }
        stopLocal = false
        val result = try {
            if (ExamParser.isExportedExamFormat(raw)) {
                LocalRecognition(null, "已使用專用格式讀取 App 匯出的考卷。")
            } else {
                localModels.recognizer.recognize(model, texts, paths, title, progress = { message ->
                    _scanState.update { it.copy(statusText = message, canStopLocalAi = !stopLocal) }
                }, stop = { stopLocal })
            }
        } finally {
            _scanState.update { it.copy(canStopLocalAi = false) }
        }
        val parsed = result.exam ?: ExamParser.parsePages(texts, title)
        _scanState.update { it.copy(statusText = "正在保留原卷並裁切單題圖片…") }
        val drafts = QuestionCropper.cropAndAttachFromSavedPages(app, parsed.questions, paths, pages, raw)
        val previous = _scanState.value
        _scanState.value = ScanEditorState(
            rawRecognizedText = raw, examTitle = parsed.suggestedTitle, examSubject = parsed.suggestedSubject,
            drafts = drafts, usedAi = result.exam != null, recognitionNote = result.message + note,
            targetAppendExamId = previous.targetAppendExamId, targetAppendExamTitle = previous.targetAppendExamTitle,
            allowAiInferAnswers = previous.allowAiInferAnswers, sourceImagePaths = paths
        )
        showMessage(if (drafts.isEmpty()) "未能拆出題目，請核對原文或手動加題。" else "已離線整理 ${drafts.size} 題，請核對原卷。")
    }

    private suspend fun processImportedContent(
        displayName: String,
        initialText: String,
        bitmaps: List<android.graphics.Bitmap>,
        settings: AiSettings,
        preSavedPagePaths: List<String>? = null,
        preOcrPages: List<OcrPageResult>? = null
    ) {
        val cleanTitle = displayName.substringBeforeLast('.').ifBlank { "掃描考卷" }
        // Persist original page images to private storage so users can inspect them after grading!
        val savedSourceImagePaths = preSavedPagePaths ?: if (bitmaps.isNotEmpty()) {
            app.documentExtractor.persistSourceBitmaps(bitmaps)
        } else {
            emptyList()
        }

        var ocrText = initialText
        var ocrPages: List<OcrPageResult> = preOcrPages ?: emptyList()
        if (bitmaps.isNotEmpty() && preOcrPages == null) {
            _scanState.update { it.copy(statusText = "正在用內建離線辨識讀取文字與題目位置（共 ${bitmaps.size} 頁）...") }
            val ocrDoc = app.ocrEngine.recognizeBitmapsWithBoxes(bitmaps)
            ocrPages = ocrDoc.pages
            if (ocrText.isBlank()) {
                ocrText = ocrDoc.fullText
            }
        }

        settings.localModel?.let { model ->
            bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            check(savedSourceImagePaths.size == bitmaps.size) { "無法儲存全部原卷，請確認手機空間。" }
            processLocalImport(model, cleanTitle, ocrText, savedSourceImagePaths, ocrPages)
            return
        }
        val prevTargetId = _scanState.value.targetAppendExamId
        val prevTargetTitle = _scanState.value.targetAppendExamTitle
        val allowInfer = _scanState.value.allowAiInferAnswers

        // A change of mode during file loading must never opt an import into cloud processing.
        if (settings.isCloudEnabled && _aiSettings.value == settings) {
            _scanState.update {
                it.copy(
                    statusText = if (bitmaps.size > 2) {
                        "正在透過 AI 分批高精度辨識與定位（共 ${bitmaps.size} 頁）..."
                    } else {
                        "正在透過 AI 高精度辨識題目、選項與單題裁切定位..."
                    }
                )
            }
            val aiResult = app.aiExamService.parseExamWithAi(
                settings = settings,
                bitmaps = bitmaps,
                ocrOrDocText = ocrText,
                fallbackTitle = cleanTitle,
                inferMissingAnswers = allowInfer
            )
            if (aiResult.isSuccess) {
                val parsed = aiResult.getOrThrow()
                if (parsed.questions.isNotEmpty()) {
                    _scanState.update { it.copy(statusText = "正在自動剪裁每一題的原始圖片...") }
                    val withCroppedSource = QuestionCropper.cropAndAttachQuestions(
                        context = app,
                        drafts = parsed.questions,
                        bitmaps = bitmaps,
                        fullPagePaths = savedSourceImagePaths,
                        ocrPages = ocrPages,
                        sourceRawText = ocrText
                    )
                    val inferredCount = withCroppedSource.count { it.answerSource == AnswerSource.AI_INFERRED }
                    _scanState.value = ScanEditorState(
                        isProcessing = false,
                        statusText = "",
                        rawRecognizedText = ocrText,
                        examTitle = parsed.suggestedTitle,
                        examSubject = parsed.suggestedSubject,
                        drafts = withCroppedSource,
                        usedAi = true,
                        targetAppendExamId = prevTargetId,
                        targetAppendExamTitle = prevTargetTitle,
                        allowAiInferAnswers = allowInfer,
                        sourceImagePaths = savedSourceImagePaths
                    )
                    val extra = buildString {
                        if (parsed.matchedAnswerKeyCount > 0) {
                            append("，並自動從解答頁配對 ${parsed.matchedAnswerKeyCount} 題原卷答案")
                        }
                        if (inferredCount > 0) {
                            append("（$inferredCount 題為 AI 推論參考，專業題建議核對）")
                        }
                    }
                    showMessage("AI 已辨識出 ${withCroppedSource.size} 題$extra")
                    return
                }
            }
            // Fallback gracefully to offline parser if AI call fails
            showMessage("AI 連線逾時或失敗，已自動改用離線辨識整理。")
        }

        val pageTexts = ocrPages.map { it.text }.filter { it.isNotBlank() }
        val parsed = if (pageTexts.size >= 2) {
            ExamParser.parsePages(pageTexts, fallbackTitle = cleanTitle)
        } else {
            ExamParser.parse(ocrText, fallbackTitle = cleanTitle)
        }
        val withCroppedSource = QuestionCropper.cropAndAttachQuestions(
            context = app,
            drafts = parsed.questions,
            bitmaps = bitmaps,
            fullPagePaths = savedSourceImagePaths,
            ocrPages = ocrPages,
            sourceRawText = ocrText
        )
        _scanState.value = ScanEditorState(
            isProcessing = false,
            statusText = "",
            rawRecognizedText = ocrText,
            examTitle = parsed.suggestedTitle,
            examSubject = parsed.suggestedSubject,
            drafts = withCroppedSource,
            usedAi = false,
            targetAppendExamId = prevTargetId,
            targetAppendExamTitle = prevTargetTitle,
            allowAiInferAnswers = allowInfer,
            sourceImagePaths = savedSourceImagePaths
        )
        if (withCroppedSource.isEmpty()) {
            showMessage("辨識出文字但未能自動拆出題號，您可以檢視原文或手動新增題目。")
        } else {
            val matchHint = if (parsed.matchedAnswerKeyCount > 0) {
                "，並自動從解答頁配對 ${parsed.matchedAnswerKeyCount} 題原卷答案！"
            } else {
                "，點題目卡片即可修改！"
            }
            showMessage("已離線辨識出 ${withCroppedSource.size} 題$matchHint")
        }
    }

    fun updateScanTitle(title: String) {
        _scanState.update { it.copy(examTitle = title) }
    }

    fun updateScanSubject(subject: String) {
        _scanState.update { it.copy(examSubject = subject) }
    }

    fun updateDraft(updated: QuestionDraft) {
        _scanState.update { state ->
            val withSource = updated.copy(
                sourceImagePaths = updated.sourceImagePaths.ifEmpty { state.sourceImagePaths },
                sourceRawText = updated.sourceRawText.ifBlank { state.rawRecognizedText }
            )
            val exists = state.drafts.any { it.tempId == withSource.tempId }
            val newList = if (exists) {
                state.drafts.map { if (it.tempId == withSource.tempId) withSource else it }
            } else {
                state.drafts + withSource
            }
            state.copy(drafts = newList)
        }
    }

    fun deleteDraft(tempId: String) {
        _scanState.update { state ->
            state.copy(drafts = state.drafts.filterNot { it.tempId == tempId })
        }
    }

    fun setAllowAiInferAnswers(allow: Boolean) {
        _scanState.update { it.copy(allowAiInferAnswers = allow) }
    }

    fun applyBatchOfficialAnswersToDrafts(rawAnswerText: String) {
        val currentDrafts = _scanState.value.drafts
        if (currentDrafts.isEmpty()) return
        val parsedMap = ExamParser.parseBatchOfficialAnswers(rawAnswerText, currentDrafts.size)
        if (parsedMap.isEmpty()) {
            showMessage("未辨識到解答格式，請輸入例如：1.A 2.AC 3.O 或 A AC O")
            return
        }
        val entryMap = parsedMap.mapValues { (k, v) -> com.examlens.app.domain.AnswerKeyEntry(k, v) }
        val (updated, applied) = ExamParser.mergeAnswerKeyIntoDrafts(currentDrafts, entryMap)
        _scanState.update { it.copy(drafts = updated) }
        showMessage("已套用 $applied 題官方標準答案！")
    }

    fun importAnswerSheetImages(uris: List<Uri>) {
        val settings = _aiSettings.value
        if (uris.isEmpty()) return
        val currentDrafts = _scanState.value.drafts
        if (currentDrafts.isEmpty()) return

        viewModelScope.launch {
            _scanState.update { it.copy(isProcessing = true, statusText = "正在辨識解答頁圖片並自動配對題號...") }
            runCatching {
                val doc = app.documentExtractor.loadImages(uris)
                if (doc.pageBitmaps.isEmpty()) error("無法讀取解答頁圖片")
                val ocrDoc = app.ocrEngine.recognizeBitmapsWithBoxes(doc.pageBitmaps)
                val answerMap = if (settings.isCloudEnabled && _aiSettings.value == settings) {
                    app.aiExamService.extractAnswerKeyFromImagesWithAi(
                        settings = settings,
                        bitmaps = doc.pageBitmaps,
                        ocrText = ocrDoc.fullText
                    ).getOrElse {
                        ExamParser.extractAnswerKeyEntries(ocrDoc.fullText)
                    }
                } else {
                    ExamParser.extractAnswerKeyEntries(ocrDoc.fullText)
                }

                if (answerMap.isEmpty()) {
                    _scanState.update { it.copy(isProcessing = false, statusText = "") }
                    showMessage("解答頁圖片中未找到題號與答案配對，可改用「批次貼解答」手動輸入。")
                    return@launch
                }

                val (merged, matched) = ExamParser.mergeAnswerKeyIntoDrafts(currentDrafts, answerMap)
                _scanState.update {
                    it.copy(
                        isProcessing = false,
                        statusText = "",
                        drafts = merged
                    )
                }
                showMessage("✅ 已自動從解答頁配對 $matched 題原卷標準答案！")
            }.onFailure { err ->
                _scanState.update { it.copy(isProcessing = false, statusText = "") }
                showMessage("辨識解答頁失敗：${err.message}")
            }
        }
    }

    fun setScanAppendTarget(examId: Long?, examTitle: String = "") {
        _scanState.update {
            it.copy(
                targetAppendExamId = examId,
                targetAppendExamTitle = examTitle
            )
        }
    }

    fun resetScanEditor(keepAppendTarget: Boolean = false) {
        val prev = _scanState.value
        _scanState.value = if (keepAppendTarget) {
            ScanEditorState(
                targetAppendExamId = prev.targetAppendExamId,
                targetAppendExamTitle = prev.targetAppendExamTitle,
                allowAiInferAnswers = prev.allowAiInferAnswers
            )
        } else {
            ScanEditorState(allowAiInferAnswers = prev.allowAiInferAnswers)
        }
    }

    fun saveScannedExam(onSaved: (examId: Long, wasAppended: Boolean) -> Unit) {
        val state = _scanState.value
        if (state.drafts.isEmpty()) {
            showMessage("至少需要 1 題才能儲存喔！")
            return
        }
        viewModelScope.launch {
            val targetId = state.targetAppendExamId
            if (targetId != null) {
                val added = repo.appendDraftsToExam(targetId, state.drafts)
                val targetName = state.targetAppendExamTitle.ifBlank { "題庫" }
                _scanState.value = ScanEditorState()
                showMessage("已成功將 $added 題加入「$targetName」！")
                onSaved(targetId, true)
            } else {
                val examId = repo.saveExamWithDrafts(
                    title = state.examTitle.ifBlank { "掃描考卷" },
                    subject = state.examSubject.ifBlank { "一般科目" },
                    sourceType = ExamSourceType.SCANNED,
                    drafts = state.drafts
                )
                _scanState.value = ScanEditorState()
                showMessage("考卷已儲存成功（共 ${state.drafts.size} 題）！")
                onSaved(examId, false)
            }
        }
    }

    // ---- Existing Exam / Question Bank Management ----
    fun openExamManager(examId: Long) {
        _managingExamId.value = examId
    }

    fun addManualQuestionToExam(examId: Long, draft: QuestionDraft) {
        viewModelScope.launch {
            repo.appendDraftsToExam(examId, listOf(draft))
            showMessage("已新增 1 題至題庫！")
        }
    }

    fun updateQuestionInManagingExam(existing: QuestionEntity, draft: QuestionDraft) {
        viewModelScope.launch {
            runCatching { repo.updateQuestion(existing, draft) }
                .onSuccess { showMessage(it.message) }
                .onFailure { showMessage("未能儲存，請重新開啟題目後再試。") }
        }
    }

    fun deleteQuestionFromManagingExam(questionId: Long) {
        viewModelScope.launch {
            repo.deleteQuestion(questionId)
            showMessage("已刪除該題")
        }
    }

    fun updateExamMeta(exam: ExamEntity, newTitle: String, newSubject: String) {
        viewModelScope.launch {
            repo.updateExamMeta(exam, newTitle, newSubject)
            showMessage("考卷資訊已更新")
        }
    }

    // ---- Mock Exam Generation ----
    fun generateMockExam(
        sourceExamId: Long?, // null = original bank, excluding generated papers
        title: String,
        targetCount: Int,
        allowedTypes: Set<QuestionType>,
        useAiNewVariants: Boolean,
        shuffleQuestions: Boolean,
        timeLimitMinutes: Int,
        onGenerated: (Long) -> Unit
    ) {
        viewModelScope.launch {
            _isBusyGlobal.value = true
            try {
                val pool = if (sourceExamId != null) {
                    repo.getQuestionsForExam(sourceExamId)
                } else {
                    MockExamGenerator.bankQuestions(repo.getAllExams(), repo.getAllQuestions())
                }
                if (pool.isEmpty()) {
                    showMessage("題庫目前是空的，請先匯入考卷或載入範例考卷！")
                    return@launch
                }

                val drafts = if (useAiNewVariants && _aiSettings.value.isCloudEnabled) {
                    val aiRes = app.aiExamService.generateMockQuestionsWithAi(
                        settings = _aiSettings.value,
                        sourceQuestions = pool,
                        targetCount = targetCount,
                        requestedTypes = allowedTypes,
                        decodeOptions = repo::decodeList
                    )
                    if (aiRes.isSuccess) {
                        aiRes.getOrThrow()
                    } else {
                        showMessage("AI 出題失敗（${aiRes.exceptionOrNull()?.message}），改用題庫亂數組卷。")
                        MockExamGenerator.buildOfflineMockDrafts(
                            sourceQuestions = pool,
                            targetCount = targetCount,
                            allowedTypes = allowedTypes,
                            shuffleQuestions = shuffleQuestions,
                            shuffleMcOptions = true,
                            decodeOptions = repo::decodeList,
                            decodeKeywords = repo::decodeList
                        )
                    }
                } else {
                    MockExamGenerator.buildOfflineMockDrafts(
                        sourceQuestions = pool,
                        targetCount = targetCount,
                        allowedTypes = allowedTypes,
                        shuffleQuestions = shuffleQuestions,
                        shuffleMcOptions = true,
                        decodeOptions = repo::decodeList,
                        decodeKeywords = repo::decodeList
                    )
                }

                if (drafts.isEmpty()) {
                    showMessage("所選題型中目前沒有可用題目，請勾選更多題型。")
                    return@launch
                }

                val finalTitle = title.ifBlank {
                    if (useAiNewVariants && _aiSettings.value.isCloudEnabled) "AI 模擬考卷" else "模擬考卷"
                }
                val newExamId = repo.saveExamWithDrafts(
                    title = finalTitle,
                    subject = "模擬測驗",
                    sourceType = ExamSourceType.MOCK,
                    drafts = drafts,
                    timeLimitMinutes = timeLimitMinutes
                )
                showMessage("已生成「$finalTitle」（共 ${drafts.size} 題）！")
                onGenerated(newExamId)
            } finally {
                _isBusyGlobal.value = false
            }
        }
    }

    // ---- Compile Recent Wrong Questions into New Exam ----
    fun countRecentWrongCandidates(
        recentAttemptCount: Int,
        allowedTypes: Set<QuestionType>,
        excludeMastered: Boolean,
        onCounted: (Int) -> Unit
    ) {
        viewModelScope.launch {
            val list = repo.getRecentWrongAnswers(recentAttemptCount, allowedTypes, excludeMastered)
            onCounted(list.size)
        }
    }

    fun compileRecentWrongExam(
        recentAttemptCount: Int,
        allowedTypes: Set<QuestionType>,
        excludeMastered: Boolean,
        customTitle: String,
        shuffle: Boolean,
        onCreated: (Long) -> Unit
    ) {
        viewModelScope.launch {
            val list = repo.getRecentWrongAnswers(recentAttemptCount, allowedTypes, excludeMastered)
            if (list.isEmpty()) {
                showMessage("這個範圍內沒有符合條件的錯題喔！")
                return@launch
            }
            val ordered = if (shuffle) list.shuffled() else list
            val rangeLabel = if (recentAttemptCount <= 0) "全部" else "近 $recentAttemptCount 次"
            val title = customTitle.ifBlank { "錯題新考卷（$rangeLabel 測驗）" }
            val newId = repo.saveExamWithDrafts(
                title = title,
                subject = "錯題強化",
                sourceType = ExamSourceType.WRONG_REVIEW,
                drafts = ordered,
                timeLimitMinutes = (ordered.size * 2).coerceIn(5, 60)
            )
            showMessage("已自動將 ${ordered.size} 題錯題編成「$title」！")
            onCreated(newId)
        }
    }

    // ---- Taking Exam & Auto Grading ----
    fun startExam(examId: Long, onReady: () -> Unit) {
        viewModelScope.launch {
            val pair = repo.getExamWithQuestions(examId)
            if (pair == null || pair.second.isEmpty()) {
                showMessage("這份考卷沒有題目可以作答")
                return@launch
            }
            _activeSession.value = ActiveExamSession(
                exam = pair.first,
                questions = pair.second,
                currentIndex = 0,
                answers = emptyMap(),
                startedAt = System.currentTimeMillis()
            )
            onReady()
        }
    }

    fun setAnswer(questionId: Long, answer: String) {
        _activeSession.update { session ->
            session?.copy(answers = session.answers + (questionId to answer))
        }
    }

    fun jumpToQuestion(index: Int) {
        _activeSession.update { session ->
            if (session == null) null
            else session.copy(currentIndex = index.coerceIn(0, (session.questions.size - 1).coerceAtLeast(0)))
        }
    }

    fun submitActiveExam(onGraded: (Long) -> Unit) {
        val session = _activeSession.value ?: return
        if (session.isGrading) return
        viewModelScope.launch {
            _activeSession.update { it?.copy(isGrading = true) }
            try {
                val (gradedList, usedAi) = app.autoGrader.gradeExam(
                    questions = session.questions,
                    userAnswers = session.answers,
                    decodeKeywords = repo::decodeList,
                    aiSettings = _aiSettings.value
                )
                val attemptId = repo.saveGradedAttempt(
                    exam = session.exam,
                    startedAt = session.startedAt,
                    results = gradedList,
                    usedAiGrading = usedAi
                )
                val detail = repo.getAttemptWithAnswers(attemptId)
                _attemptDetail.value = detail?.let { AttemptDetailState(it.first, it.second) }
                _activeSession.value = null
                onGraded(attemptId)
            } catch (e: Exception) {
                _activeSession.update { it?.copy(isGrading = false) }
                showMessage("批改發生錯誤：${e.message}")
            }
        }
    }

    fun loadAttemptDetail(attemptId: Long, onLoaded: () -> Unit = {}) {
        viewModelScope.launch {
            val detail = repo.getAttemptWithAnswers(attemptId)
            if (detail != null) {
                _attemptDetail.value = AttemptDetailState(detail.first, detail.second)
                onLoaded()
            }
        }
    }

    fun correctQuestionFromResult(
        attempt: AttemptEntity,
        answer: AttemptAnswerEntity,
        correctedDraft: QuestionDraft
    ) {
        viewModelScope.launch {
            val tempQuestion = QuestionEntity(
                id = answer.questionId,
                examId = attempt.examId,
                orderIndex = answer.questionOrder,
                type = correctedDraft.type,
                prompt = correctedDraft.prompt.trim(),
                optionsJson = repo.encodeList(correctedDraft.options),
                correctAnswer = correctedDraft.correctAnswer.trim(),
                keywordsJson = repo.encodeList(correctedDraft.keywords),
                explanation = correctedDraft.explanation.trim(),
                sourceImagePathsJson = answer.sourceImagePathsJson,
                sourceRawText = answer.sourceRawText
            )
            val reGraded = app.autoGrader.gradeLocally(
                question = tempQuestion,
                rawUserAnswer = answer.userAnswer,
                keywords = correctedDraft.keywords
            )
            runCatching {
                repo.correctQuestionFromAttemptAnswer(attempt, answer, correctedDraft, reGraded)
            }.onSuccess { (updatedAttempt, updatedAnswers, message) ->
                _attemptDetail.value = AttemptDetailState(updatedAttempt, updatedAnswers)
                showMessage("$message（目前總分 ${updatedAttempt.percentage} 分）")
            }.onFailure {
                showMessage("更正未儲存，請重新開啟成績單後再試。")
            }
        }
    }

    // ---- Exam Management & PDF Export ----
    fun deleteExam(exam: ExamEntity) {
        viewModelScope.launch {
            repo.deleteExam(exam)
            showMessage("已刪除「${exam.title}」")
        }
    }

    fun exportExamPdf(examId: Long, includeAnswers: Boolean, onExported: (File) -> Unit) {
        viewModelScope.launch {
            _isBusyGlobal.value = true
            try {
                val pair = repo.getExamWithQuestions(examId)
                if (pair == null || pair.second.isEmpty()) {
                    showMessage("找不到考卷題目")
                    return@launch
                }
                val file = app.pdfExporter.exportExamToPdf(
                    exam = pair.first,
                    questions = pair.second,
                    decodeOptions = repo::decodeList,
                    includeAnswers = includeAnswers
                )
                onExported(file)
            } catch (e: Exception) {
                showMessage("匯出 PDF 失敗：${e.message}")
            } finally {
                _isBusyGlobal.value = false
            }
        }
    }

    // ---- Wrong Book ----
    fun toggleWrongMastered(record: WrongRecordEntity) {
        viewModelScope.launch {
            repo.setWrongRecordMastered(record.id, !record.mastered)
            showMessage(if (!record.mastered) "太棒了！已標記為「已精熟」" else "已移回「待複習」")
        }
    }

    fun deleteWrongRecord(record: WrongRecordEntity) {
        viewModelScope.launch {
            repo.deleteWrongRecord(record.id)
            showMessage("已從錯題本移除")
        }
    }

    fun clearAllData() {
        viewModelScope.launch {
            repo.clearAllData()
            showMessage("已清除所有考卷與紀錄")
        }
    }

    // ---- Full Lossless Backup (with Original & Cropped Exam Images!) ----
    fun exportFullBackup(
        selectedExamIds: Set<Long>? = null,
        includeWrongRecords: Boolean = true,
        onExported: (BackupExportSummary) -> Unit
    ) {
        viewModelScope.launch {
            _isBusyGlobal.value = true
            try {
                val summary = app.backupManager.exportFullBackupZip(
                    selectedExamIds = selectedExamIds,
                    includeWrongRecords = includeWrongRecords
                )
                if (summary.examCount == 0 && summary.questionCount == 0 && summary.wrongRecordCount == 0) {
                    showMessage("沒有勾選到任何可匯出的題庫或資料喔！")
                    return@launch
                }
                val imgHint = if (summary.imageCount > 0) "（含 ${summary.imageCount} 張原始題圖）" else ""
                showMessage("✅ 備份完成！共 ${summary.examCount} 份考卷、${summary.questionCount} 題$imgHint")
                onExported(summary)
            } catch (e: Exception) {
                showMessage("匯出備份失敗：${e.message}")
            } finally {
                _isBusyGlobal.value = false
            }
        }
    }

    fun importBackupFile(uri: Uri, onImported: (BackupImportSummary) -> Unit = {}) {
        viewModelScope.launch {
            _isBusyGlobal.value = true
            try {
                val summary = if (app.documentExtractor.isZipUri(uri)) {
                    app.backupManager.importBackupZip(uri)
                } else {
                    // Try zip first if content starts with PK header; fallback to JSON
                    val rawText = app.documentExtractor.readPlainText(uri)
                    if (rawText.startsWith("PK")) {
                        app.backupManager.importBackupZip(uri)
                    } else {
                        app.backupManager.importBackupJson(rawText)
                    }
                }
                val imgHint = if (summary.imageCount > 0) "、${summary.imageCount} 張原始題圖" else ""
                val wrongHint = if (summary.wrongRecordCount > 0) "、${summary.wrongRecordCount} 筆錯題紀錄" else ""
                showMessage("✅ 已還原 ${summary.examCount} 份考卷（共 ${summary.questionCount} 題$imgHint$wrongHint）！")
                onImported(summary)
            } catch (e: Exception) {
                showMessage("匯入備份失敗：${e.message}")
            } finally {
                _isBusyGlobal.value = false
            }
        }
    }
}

class MainViewModelFactory(private val app: ExamLensApp) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return MainViewModel(app) as T
    }
}
