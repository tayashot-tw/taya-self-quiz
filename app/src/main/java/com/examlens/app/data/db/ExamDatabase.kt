package com.examlens.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.examlens.app.data.model.AttemptAnswerEntity
import com.examlens.app.data.model.AttemptEntity
import com.examlens.app.data.model.ExamEntity
import com.examlens.app.data.model.ExamSourceType
import com.examlens.app.data.model.QuestionEntity
import com.examlens.app.data.model.QuestionType
import com.examlens.app.data.model.WrongRecordEntity

class ExamConverters {
    @TypeConverter
    fun fromQuestionType(value: QuestionType): String = value.name

    @TypeConverter
    fun toQuestionType(value: String): QuestionType =
        runCatching { QuestionType.valueOf(value) }.getOrDefault(QuestionType.SHORT_ANSWER)

    @TypeConverter
    fun fromExamSourceType(value: ExamSourceType): String = value.name

    @TypeConverter
    fun toExamSourceType(value: String): ExamSourceType =
        runCatching { ExamSourceType.valueOf(value) }.getOrDefault(ExamSourceType.SCANNED)
}

@Database(
    entities = [
        ExamEntity::class,
        QuestionEntity::class,
        AttemptEntity::class,
        AttemptAnswerEntity::class,
        WrongRecordEntity::class
    ],
    version = 2,
    exportSchema = false
)
@TypeConverters(ExamConverters::class)
abstract class ExamDatabase : RoomDatabase() {
    abstract fun examDao(): ExamDao

    companion object {
        @Volatile
        private var INSTANCE: ExamDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE questions ADD COLUMN sourceImagePathsJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE questions ADD COLUMN sourceRawText TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE attempt_answers ADD COLUMN sourceImagePathsJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE attempt_answers ADD COLUMN sourceRawText TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE wrong_records ADD COLUMN sourceImagePathsJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE wrong_records ADD COLUMN sourceRawText TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): ExamDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ExamDatabase::class.java,
                    "examlens.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
