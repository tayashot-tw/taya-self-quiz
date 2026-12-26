package com.examlens.app

import android.app.Application
import com.examlens.app.data.db.ExamDatabase
import com.examlens.app.data.prefs.AppPreferences
import com.examlens.app.data.repository.ExamRepository
import com.examlens.app.domain.AiExamService
import com.examlens.app.domain.AutoGrader
import com.examlens.app.domain.DocumentTextExtractor
import com.examlens.app.domain.ExamBackupManager
import com.examlens.app.domain.ExamPdfExporter
import com.examlens.app.domain.OcrEngine

class ExamLensApp : Application() {
    lateinit var database: ExamDatabase
        private set
    lateinit var repository: ExamRepository
        private set
    lateinit var preferences: AppPreferences
        private set
    lateinit var documentExtractor: DocumentTextExtractor
        private set
    lateinit var ocrEngine: OcrEngine
        private set
    lateinit var aiExamService: AiExamService
        private set
    lateinit var autoGrader: AutoGrader
        private set
    lateinit var pdfExporter: ExamPdfExporter
        private set
    lateinit var backupManager: ExamBackupManager
        private set

    override fun onCreate() {
        super.onCreate()
        database = ExamDatabase.getInstance(this)
        repository = ExamRepository(database.examDao())
        preferences = AppPreferences(this)
        documentExtractor = DocumentTextExtractor(this)
        ocrEngine = OcrEngine()
        aiExamService = AiExamService()
        autoGrader = AutoGrader(aiExamService)
        pdfExporter = ExamPdfExporter(this)
        backupManager = ExamBackupManager(this, repository)
    }
}
