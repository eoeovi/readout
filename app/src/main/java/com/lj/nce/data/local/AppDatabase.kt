package com.lj.nce.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.lj.nce.data.local.dao.AnswerDao
import com.lj.nce.data.local.dao.BookDao
import com.lj.nce.data.local.dao.ExerciseDao
import com.lj.nce.data.local.dao.ExerciseItemDao
import com.lj.nce.data.local.dao.LineDao
import com.lj.nce.data.local.dao.ProgressDao
import com.lj.nce.data.local.dao.UnitDao
import com.lj.nce.data.local.entity.AnswerEntity
import com.lj.nce.data.local.entity.BookEntity
import com.lj.nce.data.local.entity.ExerciseEntity
import com.lj.nce.data.local.entity.ExerciseItemEntity
import com.lj.nce.data.local.entity.LineEntity
import com.lj.nce.data.local.entity.ProgressEntity
import com.lj.nce.data.local.entity.UnitEntity

@Database(
    entities = [
        BookEntity::class,
        UnitEntity::class,
        LineEntity::class,
        ProgressEntity::class,
        ExerciseEntity::class,
        ExerciseItemEntity::class,
        AnswerEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun unitDao(): UnitDao
    abstract fun lineDao(): LineDao
    abstract fun progressDao(): ProgressDao
    abstract fun exerciseDao(): ExerciseDao
    abstract fun exerciseItemDao(): ExerciseItemDao
    abstract fun answerDao(): AnswerDao

    /**
     * 替换某课某一类的练习，**同时清掉这些题的作答**。
     *
     * answer 表没有外键、不会随 exerciseItem 级联删除。
     * 题目被替换（重新导入 md / LLM 重新生成）后如果留着旧答案，
     * 新题 id 与旧题相同时，旧答案会直接套到新题上 —— 数据错位。
     *
     * 所以替换必须把答案一起清掉。
     */
    suspend fun replaceExerciseByKind(
        bookKey: String,
        lessonNo: Int,
        kind: String,
        exercise: ExerciseEntity,
        items: List<ExerciseItemEntity>
    ) {
        // 先查旧题 id —— 要删的是旧题的答案，不是新题的
        val oldIds = exerciseItemDao().byExerciseId(exercise.id).map { it.id }
        if (oldIds.isNotEmpty()) {
            answerDao().deleteByItems(oldIds)
        }
        exerciseDao().replaceByKind(bookKey, lessonNo, kind, exercise, items)
    }

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "nce.db"
            ).build().also { instance = it }
        }
    }
}
