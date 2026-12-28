package com.examlens.app.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class QuestionType(val label: String, val shortLabel: String) {
    TRUE_FALSE("是非題", "是非"),
    MULTIPLE_CHOICE("單選題", "單選"),
    MULTI_SELECT("多選題", "多選"),
    FILL_IN_BLANK("填充題", "填充"),
    SHORT_ANSWER("問答題", "問答");

    val hasOptions: Boolean
        get() = this == MULTIPLE_CHOICE || this == MULTI_SELECT

    companion object {
        fun fromString(raw: String?): QuestionType {
            val v = raw?.trim()?.uppercase() ?: return SHORT_ANSWER
            return when {
                v.contains("TRUE") || v.contains("FALSE") || v.contains("是非") || v.contains("判斷") -> TRUE_FALSE
                v.contains("MULTI_SELECT") || v.contains("MULTISELECT") || v.contains("MULTIPLE_SELECT") ||
                    v.contains("多選") || v.contains("複選") -> MULTI_SELECT
                v.contains("CHOICE") || v.contains("MC") || v.contains("選擇") || v.contains("單選") -> MULTIPLE_CHOICE
                v.contains("FILL") || v.contains("BLANK") || v.contains("填充") || v.contains("填空") -> FILL_IN_BLANK
                else -> SHORT_ANSWER
            }
        }
    }
}

enum class ExamSourceType(val label: String) {
    SCANNED("匯入考卷"),
    MOCK("模擬考卷"),
    WRONG_REVIEW("錯題新卷"),
    SAMPLE("範例考卷");

    val isBank get() = this == SCANNED || this == SAMPLE
}

enum class AiProvider(val label: String, val defaultModel: String, val defaultBaseUrl: String) {
    OFFLINE("離線內建模式（免帳號）", "", ""),
    OPENROUTER("帳號一鍵登入（OpenRouter）", "openrouter/auto", "https://openrouter.ai/api/v1"),
    GEMINI("Google Gemini API", "gemini-3.5-flash-lite", "https://generativelanguage.googleapis.com"),
    OPENAI_COMPATIBLE("OpenAI 相容 API", "gpt-4o-mini", "https://api.openai.com/v1")
}

@Entity(tableName = "exams")
data class ExamEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val subject: String = "一般科目",
    val sourceType: ExamSourceType = ExamSourceType.SCANNED,
    val createdAt: Long = System.currentTimeMillis(),
    val timeLimitMinutes: Int = 0
)

@Entity(
    tableName = "questions",
    foreignKeys = [
        ForeignKey(
            entity = ExamEntity::class,
            parentColumns = ["id"],
            childColumns = ["examId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("examId")]
)
data class QuestionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val examId: Long,
    val orderIndex: Int = 0,
    val type: QuestionType,
    val prompt: String,
    val optionsJson: String = "[]",
    val correctAnswer: String = "",
    val keywordsJson: String = "[]",
    val explanation: String = "",
    val sourceImagePathsJson: String = "[]",
    val sourceRawText: String = "",
    // null = pre-1.8.1 copy, empty = independent, otherwise a shared, import-scoped key.
    val originKey: String? = null,
    val optionOrder: String? = null
)

@Entity(tableName = "attempts")
data class AttemptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val examId: Long,
    val examTitle: String,
    val startedAt: Long,
    val finishedAt: Long,
    val totalQuestions: Int,
    val correctCount: Int,
    val earnedPoints: Double,
    val maxPoints: Double,
    val percentage: Int,
    val usedAiGrading: Boolean = false
)

@Entity(
    tableName = "attempt_answers",
    foreignKeys = [
        ForeignKey(
            entity = AttemptEntity::class,
            parentColumns = ["id"],
            childColumns = ["attemptId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("attemptId")]
)
data class AttemptAnswerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val attemptId: Long,
    val questionId: Long,
    val questionOrder: Int,
    val questionType: QuestionType,
    val prompt: String,
    val optionsJson: String = "[]",
    val correctAnswer: String,
    val keywordsJson: String = "[]",
    val explanation: String = "",
    val userAnswer: String,
    val scoreRatio: Double, // 0.0 .. 1.0
    val isCorrect: Boolean,
    val feedback: String = "",
    val answeredAt: Long = System.currentTimeMillis(),
    val originKey: String? = null,
    val optionOrder: String? = null,
    val sourceImagePathsJson: String = "[]",
    val sourceRawText: String = ""
)

@Entity(
    tableName = "wrong_records",
    indices = [Index(value = ["fingerprint"], unique = true)]
)
data class WrongRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fingerprint: String,
    val questionType: QuestionType,
    val prompt: String,
    val optionsJson: String = "[]",
    val correctAnswer: String,
    val keywordsJson: String = "[]",
    val explanation: String = "",
    val lastUserAnswer: String = "",
    val sourceExamTitle: String = "",
    val wrongCount: Int = 1,
    val lastWrongAt: Long = System.currentTimeMillis(),
    val mastered: Boolean = false,
    val sourceImagePathsJson: String = "[]",
    val sourceRawText: String = ""
)

enum class AnswerSource(val label: String) {
    ORIGINAL("原卷答案"),
    AI_INFERRED("AI 推論參考"),
    NONE("未附答案")
}

/**
 * Editable UI/domain draft representation of a single question before saving or during parsing.
 */
data class QuestionDraft(
    val tempId: String = java.util.UUID.randomUUID().toString(),
    val type: QuestionType,
    val prompt: String,
    val options: List<String> = emptyList(),
    val correctAnswer: String = "",
    val keywords: List<String> = emptyList(),
    val explanation: String = "",
    val answerSource: AnswerSource = if (correctAnswer.isNotBlank()) AnswerSource.ORIGINAL else AnswerSource.NONE,
    val sourceImagePaths: List<String> = emptyList(),
    val sourceRawText: String = "",
    val sourcePageIndex: Int = -1,
    val sourceBbox: List<Int> = emptyList(), // [ymin, xmin, ymax, xmax] in 0..1000
    val originalNumber: Int? = null,
    val originKey: String? = "",
    val optionOrder: String? = null
)

data class ExamWithCount(
    val exam: ExamEntity,
    val questionCount: Int
)

data class GradedItemResult(
    val question: QuestionEntity,
    val userAnswer: String,
    val scoreRatio: Double,
    val isCorrect: Boolean,
    val feedback: String
)
