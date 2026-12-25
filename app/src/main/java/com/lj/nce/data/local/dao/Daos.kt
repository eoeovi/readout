package com.lj.nce.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.lj.nce.data.local.entity.AnswerEntity
import com.lj.nce.data.local.entity.BookEntity
import com.lj.nce.data.local.entity.ExerciseEntity
import com.lj.nce.data.local.entity.ExerciseItemEntity
import com.lj.nce.data.local.entity.LineEntity
import com.lj.nce.data.local.entity.ProgressEntity
import com.lj.nce.data.local.entity.UnitEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM book ORDER BY orderIndex")
    suspend fun all(): List<BookEntity>

    @Query("SELECT * FROM book WHERE key = :key")
    suspend fun byKey(key: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<BookEntity>)
}

@Dao
interface UnitDao {
    @Query("SELECT * FROM unit WHERE bookKey = :bookKey ORDER BY idx")
    suspend fun byBook(bookKey: String): List<UnitEntity>

    @Query("SELECT * FROM unit WHERE bookKey = :bookKey AND idx = :idx")
    suspend fun byIdx(bookKey: String, idx: Int): UnitEntity?

    @Query("SELECT COUNT(*) FROM unit WHERE downloadState = 2")
    fun downloadedCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<UnitEntity>)

    @Query("UPDATE unit SET downloadState = :state WHERE bookKey = :bookKey AND idx = :idx")
    suspend fun setDownloadState(bookKey: String, idx: Int, state: Int)

    @Query("DELETE FROM unit WHERE bookKey = :bookKey AND idx = :idx")
    suspend fun delete(bookKey: String, idx: Int)
}

@Dao
interface LineDao {
    @Query("SELECT * FROM line WHERE unitId = :unitId ORDER BY idx")
    suspend fun byUnit(unitId: String): List<LineEntity>

    @Query("SELECT COUNT(*) FROM line WHERE unitId = :unitId")
    suspend fun countByUnit(unitId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<LineEntity>)

    @Query("DELETE FROM line WHERE unitId = :unitId")
    suspend fun deleteByUnit(unitId: String)
}

@Dao
interface ProgressDao {
    @Query("SELECT * FROM progress WHERE unitId = :unitId")
    suspend fun byUnit(unitId: String): ProgressEntity?

    @Query("SELECT * FROM progress ORDER BY updatedAt DESC LIMIT 1")
    suspend fun mostRecent(): ProgressEntity?

    @Query("SELECT * FROM progress ORDER BY updatedAt DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<ProgressEntity>>

    @Query("SELECT COUNT(*) FROM progress WHERE positionMs > 0")
    fun startedCount(): Flow<Int>

    /**
     * 某一册里已开始学的课数（docs/15 §4）。
     *
     * 原来「继续学习」的进度条用全库的 startedCount 除以写死的 96 ——
     * 用户在 NCE1（144 课）时百分比完全不对。
     */
    @Query("SELECT COUNT(*) FROM progress WHERE positionMs > 0 AND unitId LIKE :bookKey || '#%'")
    fun startedCountInBook(bookKey: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ProgressEntity)
}

@Dao
interface ExerciseDao {
    @Query("SELECT * FROM exercise WHERE bookKey = :bookKey AND lessonNo = :lessonNo ORDER BY orderIndex")
    suspend fun byLesson(bookKey: String, lessonNo: Int): List<ExerciseEntity>

    @Query("SELECT * FROM exercise WHERE id = :id")
    suspend fun byId(id: String): ExerciseEntity?

    @Query("SELECT COUNT(*) FROM exercise WHERE bookKey = :bookKey AND lessonNo = :lessonNo AND kind = :kind")
    suspend fun countByKind(bookKey: String, lessonNo: Int, kind: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ExerciseEntity>)

    /** 重复导入 = 替换同课同类型（docs/08 §6.1） */
    @Query("DELETE FROM exercise WHERE bookKey = :bookKey AND lessonNo = :lessonNo AND kind = :kind")
    suspend fun deleteByKind(bookKey: String, lessonNo: Int, kind: String)

    @Query("DELETE FROM exercise WHERE bookKey = :bookKey AND lessonNo = :lessonNo")
    suspend fun deleteByLesson(bookKey: String, lessonNo: Int)

    @Transaction
    suspend fun replaceByKind(
        bookKey: String,
        lessonNo: Int,
        kind: String,
        exercise: ExerciseEntity,
        items: List<ExerciseItemEntity>
    ) {
        deleteByKind(bookKey, lessonNo, kind)
        upsertAll(listOf(exercise))
        items.forEach { upsertItems(listOf(it)) }
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<ExerciseItemEntity>)
}

@Dao
interface ExerciseItemDao {
    @Query("SELECT * FROM exerciseItem WHERE exerciseId = :exerciseId ORDER BY idx")
    suspend fun byExercise(exerciseId: String): List<ExerciseItemEntity>

    @Query("SELECT * FROM exerciseItem WHERE exerciseId = :exerciseId ORDER BY idx")
    suspend fun byExerciseId(exerciseId: String): List<ExerciseItemEntity>

    @Query("SELECT * FROM exerciseItem WHERE id = :id")
    suspend fun byId(id: String): ExerciseItemEntity?

    @Query("SELECT COUNT(*) FROM exerciseItem WHERE exerciseId = :exerciseId")
    suspend fun countByExercise(exerciseId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ExerciseItemEntity>)

    @Query("DELETE FROM exerciseItem WHERE exerciseId = :exerciseId")
    suspend fun deleteByExercise(exerciseId: String)

    /** 错题本：按 itemId 聚合，不分组不筛选（docs/08 §6.3） */
    @Query(
        """
        SELECT i.* FROM exerciseItem i
        INNER JOIN answer a ON a.itemId = i.id
        WHERE a.verdict IN ('wrong', 'partial')
        ORDER BY a.updatedAt DESC
        """
    )
    fun wrongItems(): Flow<List<ExerciseItemEntity>>
}

@Dao
interface AnswerDao {
    @Query("SELECT * FROM answer WHERE itemId = :itemId")
    suspend fun byItem(itemId: String): AnswerEntity?

    @Query("SELECT * FROM answer WHERE itemId IN (:itemIds)")
    suspend fun byItems(itemIds: List<String>): List<AnswerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(answer: AnswerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<AnswerEntity>)

    /** 有作答记录的题数 —— 书架「已做题」统计 */
    @Query("SELECT COUNT(*) FROM answer WHERE text IS NOT NULL AND text != ''")
    suspend fun answeredCount(): Int

    /**
     * 删除某几道题的作答。
     *
     * 题目被替换（重新生成 / 重新导入）时，答案必须一起删 ——
     * answer 表没有外键，不会自动级联，留着就会把旧答案套到新题上。
     */
    @Query("DELETE FROM answer WHERE itemId IN (:itemIds)")
    suspend fun deleteByItems(itemIds: List<String>)
}
