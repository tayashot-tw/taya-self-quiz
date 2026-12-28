package com.examlens.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.examlens.app.data.model.AttemptAnswerEntity
import com.examlens.app.data.model.AttemptEntity
import com.examlens.app.data.model.ExamEntity
import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.data.model.WrongRecordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ExamDao {
    @Query("SELECT * FROM exams ORDER BY createdAt DESC")
    fun observeAllExams(): Flow<List<ExamEntity>>

    @Query("SELECT * FROM exams ORDER BY createdAt DESC")
    suspend fun getAllExams(): List<ExamEntity>

    @Query("SELECT * FROM exams WHERE id = :examId")
    suspend fun getExamById(examId: Long): ExamEntity?

    @Query("SELECT * FROM exams WHERE id = :examId")
    fun observeExamById(examId: Long): Flow<ExamEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExam(exam: ExamEntity): Long

    @Update
    suspend fun updateExam(exam: ExamEntity)

    @Delete
    suspend fun deleteExam(exam: ExamEntity)

    @Query("SELECT q.* FROM questions q JOIN exams e ON q.examId = e.id " +
        "WHERE e.sourceType IN ('SCANNED','SAMPLE') AND q.originKey = :key LIMIT 2")
    suspend fun findOriginals(key: String): List<QuestionEntity>

    @Query("SELECT * FROM questions WHERE id = :questionId")
    suspend fun getQuestionById(questionId: Long): QuestionEntity?

    @Query("SELECT * FROM questions WHERE examId = :examId ORDER BY orderIndex ASC, id ASC")
    suspend fun getQuestionsForExam(examId: Long): List<QuestionEntity>

    @Query("SELECT * FROM questions WHERE examId = :examId ORDER BY orderIndex ASC, id ASC")
    fun observeQuestionsForExam(examId: Long): Flow<List<QuestionEntity>>

    @Query("SELECT MAX(orderIndex) FROM questions WHERE examId = :examId")
    suspend fun getMaxOrderIndex(examId: Long): Int?

    @Query("SELECT * FROM questions ORDER BY id DESC")
    fun observeAllQuestions(): Flow<List<QuestionEntity>>

    @Query("SELECT * FROM questions ORDER BY id DESC")
    suspend fun getAllQuestions(): List<QuestionEntity>

    @Query("SELECT COUNT(*) FROM questions WHERE examId = :examId")
    suspend fun countQuestionsInExam(examId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuestion(question: QuestionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuestions(questions: List<QuestionEntity>): List<Long>

    @Update
    suspend fun updateQuestion(question: QuestionEntity)

    @Query("DELETE FROM questions WHERE id = :questionId")
    suspend fun deleteQuestionById(questionId: Long)

    @Query("DELETE FROM questions WHERE examId = :examId")
    suspend fun deleteQuestionsByExam(examId: Long)

    // Attempts
    @Query("SELECT * FROM attempts ORDER BY finishedAt DESC")
    fun observeAllAttempts(): Flow<List<AttemptEntity>>

    @Query("SELECT * FROM attempts ORDER BY finishedAt DESC LIMIT :limit")
    suspend fun getRecentAttempts(limit: Int): List<AttemptEntity>

    @Query("SELECT * FROM attempts WHERE id = :attemptId")
    suspend fun getAttemptById(attemptId: Long): AttemptEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttempt(attempt: AttemptEntity): Long

    @Update
    suspend fun updateAttempt(attempt: AttemptEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttemptAnswers(answers: List<AttemptAnswerEntity>)

    @Update
    suspend fun updateAttemptAnswer(answer: AttemptAnswerEntity)

    @Query("SELECT * FROM attempt_answers WHERE attemptId = :attemptId ORDER BY questionOrder ASC, id ASC")
    suspend fun getAnswersForAttempt(attemptId: Long): List<AttemptAnswerEntity>

    @Query("SELECT * FROM attempt_answers WHERE attemptId IN (:attemptIds) AND isCorrect = 0 ORDER BY answeredAt DESC")
    suspend fun getWrongAnswersForAttempts(attemptIds: List<Long>): List<AttemptAnswerEntity>

    // Wrong records
    @Query("SELECT * FROM wrong_records ORDER BY mastered ASC, lastWrongAt DESC")
    fun observeAllWrongRecords(): Flow<List<WrongRecordEntity>>

    @Query("SELECT * FROM wrong_records ORDER BY mastered ASC, lastWrongAt DESC")
    suspend fun getAllWrongRecords(): List<WrongRecordEntity>

    @Query("SELECT * FROM wrong_records WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getWrongRecordByFingerprint(fingerprint: String): WrongRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWrongRecord(record: WrongRecordEntity): Long

    @Query("UPDATE wrong_records SET mastered = :mastered WHERE id = :id")
    suspend fun setWrongRecordMastered(id: Long, mastered: Boolean)

    @Query("DELETE FROM wrong_records WHERE id = :id")
    suspend fun deleteWrongRecord(id: Long)

    @Query("DELETE FROM exams")
    suspend fun clearAllExams()

    @Query("DELETE FROM attempts")
    suspend fun clearAllAttempts()

    @Query("DELETE FROM wrong_records")
    suspend fun clearAllWrongRecords()
}
