package com.lj.nce.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 作答。一个实体装下六种题型的作答（docs/08 §1.3）——
 * 手写文字与 ASR 转写文字地位完全相同，都存在 text 里。
 */
@Entity("answer")
data class AnswerEntity(
    @PrimaryKey val itemId: String,      // 题目 ID = exerciseItem.id
    val mode: String,                    // "write" | "speak"
    val text: String,                    // 手写 or ASR 转写，统一存放
    val recordingPath: String?,          // 录音文件（说模式才有）
    val verdict: String?,                // correct | partial | wrong | advice | skip
    val feedback: String?,               // LLM 建议，≤30 字
    val updatedAt: Long
)
