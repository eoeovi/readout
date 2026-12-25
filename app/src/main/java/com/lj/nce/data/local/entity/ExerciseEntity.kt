package com.lj.nce.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 六类练习的容器。kind 对应 PDF 的六个模块名，label 保留原文（用户要求用 PDF 原名）。
 * orderIndex = 内化阶梯顺序 1~6。
 */
@Entity("exercise")
data class ExerciseEntity(
    @PrimaryKey val id: String,          // "NCE2#003#cq"
    val bookKey: String,
    val lessonNo: Int,
    val kind: String,                    // cq | am | pd | ts | tp | sw
    val orderIndex: Int,
    val label: String,                   // PDF 原名，如 "Comprehension questions"
    val rawBody: String                  // 原文兜底
)

/** 练习条目：一道题 / 一条线索 / 一个话题 / 一段摘要。 */
@Entity("exerciseItem")
data class ExerciseItemEntity(
    @PrimaryKey val id: String,          // "NCE2#003#cq#1"
    val exerciseId: String,
    val idx: Int,
    val prompt: String,                  // 题目 / 线索 / 话题
    val answer: String?,                 // 参考答案（可空）
    val hint: String?,                   // (When)/(Who) 提示
    val demoLines: String?,              // Pattern drill 的 T/S1/S2 示范
    val refQuestion: String?             // Ask me if 的参考问法
)
