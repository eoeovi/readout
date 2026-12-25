package com.lj.nce.data.repo

import com.lj.nce.data.local.AppDatabase
import com.lj.nce.data.local.entity.ExerciseEntity
import com.lj.nce.data.local.entity.ExerciseItemEntity

/**
 * 练习数据导入器。规则见 docs/08 §6.1：
 * - 入口：设置页粘贴文本 / 选择文件
 * - 重复导入同一课同一类型 = 替换而非追加
 */
class HomeworkImporter(private val db: AppDatabase) {

    data class ImportReport(
        val lessons: Int,
        val cq: Int,
        val am: Int,
        val pdGroups: Int,
        val ts: Int,
        val tp: Int,
        val sw: Int,
        val anomalies: List<String>
    ) {
        val total: Int get() = cq + am + pdGroups + ts + tp + sw
    }

    suspend fun import(bookKey: String, mdText: String): ImportReport {
        val lessons = MdHomeworkParser.parseAll(mdText)
        val anomalies = mutableListOf<String>()
        var cq = 0; var am = 0; var pd = 0; var ts = 0; var tp = 0; var sw = 0

        for (l in lessons) {
            val base = "$bookKey#${l.lessonNo.toString().padStart(3, '0')}"

            // ① Comprehension questions
            if (l.cq.isNotEmpty()) {
                db.replaceExerciseByKind(
                    bookKey, l.lessonNo, "cq",
                    ExerciseEntity(
                        id = "$base#cq", bookKey = bookKey, lessonNo = l.lessonNo,
                        kind = "cq", orderIndex = 1,
                        label = MdHomeworkParser.KINDS[0].pdfTitle,
                        rawBody = ""
                    ),
                    l.cq.mapIndexed { i, it ->
                        ExerciseItemEntity(
                            id = "$base#cq#${it.idx}",
                            exerciseId = "$base#cq",
                            idx = i,
                            prompt = it.prompt,
                            answer = it.answer,
                            hint = it.hint,
                            demoLines = null,
                            refQuestion = null
                        )
                    }
                )
                cq += l.cq.size
            } else anomalies.add("L${l.lessonNo} Comprehension 为空")

            // ② Asking questions: Ask me if…
            if (l.am.isNotEmpty()) {
                val demo = (l.amDemoT + l.amDemoS).joinToString("\n")
                db.replaceExerciseByKind(
                    bookKey, l.lessonNo, "am",
                    ExerciseEntity(
                        id = "$base#am", bookKey = bookKey, lessonNo = l.lessonNo,
                        kind = "am", orderIndex = 2,
                        label = MdHomeworkParser.KINDS[1].pdfTitle,
                        rawBody = demo
                    ),
                    l.am.mapIndexed { i, it ->
                        ExerciseItemEntity(
                            id = "$base#am#${it.idx}",
                            exerciseId = "$base#am",
                            idx = i,
                            prompt = it.prompt,
                            answer = null,
                            hint = it.hint,
                            demoLines = demo.ifEmpty { null },
                            refQuestion = null
                        )
                    }
                )
                am += l.am.size
                if (l.am.size < 5) anomalies.add("L${l.lessonNo} Ask me if 仅 ${l.am.size} 条")
            }

            // ③ Pattern drill —— 每组算一个条目
            if (l.pd.isNotEmpty()) {
                db.replaceExerciseByKind(
                    bookKey, l.lessonNo, "pd",
                    ExerciseEntity(
                        id = "$base#pd", bookKey = bookKey, lessonNo = l.lessonNo,
                        kind = "pd", orderIndex = 3,
                        label = MdHomeworkParser.KINDS[2].pdfTitle,
                        rawBody = ""
                    ),
                    l.pd.mapIndexed { i, g ->
                        ExerciseItemEntity(
                            id = "$base#pd#${g.no}",
                            exerciseId = "$base#pd",
                            idx = i,
                            prompt = g.drills.joinToString("\n").ifEmpty { g.demo.joinToString("\n") },
                            answer = null,
                            hint = null,
                            demoLines = g.demo.joinToString("\n").ifEmpty { null },
                            refQuestion = null
                        )
                    }
                )
                pd += l.pd.size
            }

            // ④ Tell the story
            if (l.ts.isNotEmpty()) {
                db.replaceExerciseByKind(
                    bookKey, l.lessonNo, "ts",
                    ExerciseEntity(
                        id = "$base#ts", bookKey = bookKey, lessonNo = l.lessonNo,
                        kind = "ts", orderIndex = 4,
                        label = MdHomeworkParser.KINDS[3].pdfTitle,
                        rawBody = ""
                    ),
                    l.ts.mapIndexed { i, it ->
                        ExerciseItemEntity(
                            id = "$base#ts#${it.idx}",
                            exerciseId = "$base#ts",
                            idx = i,
                            prompt = it.prompt,
                            answer = null, hint = null, demoLines = null, refQuestion = null
                        )
                    }
                )
                ts += l.ts.size
            }

            // ⑤ Topics for discussion
            if (l.tp.isNotEmpty()) {
                db.replaceExerciseByKind(
                    bookKey, l.lessonNo, "tp",
                    ExerciseEntity(
                        id = "$base#tp", bookKey = bookKey, lessonNo = l.lessonNo,
                        kind = "tp", orderIndex = 5,
                        label = MdHomeworkParser.KINDS[4].pdfTitle,
                        rawBody = ""
                    ),
                    l.tp.mapIndexed { i, it ->
                        ExerciseItemEntity(
                            id = "$base#tp#${it.idx}",
                            exerciseId = "$base#tp",
                            idx = i,
                            prompt = it.prompt,
                            answer = null, hint = null, demoLines = null, refQuestion = null
                        )
                    }
                )
                tp += l.tp.size
            }

            // ⑥ Key to Summary writing
            if (l.sw.isNotEmpty()) {
                db.replaceExerciseByKind(
                    bookKey, l.lessonNo, "sw",
                    ExerciseEntity(
                        id = "$base#sw", bookKey = bookKey, lessonNo = l.lessonNo,
                        kind = "sw", orderIndex = 6,
                        label = MdHomeworkParser.KINDS[5].pdfTitle,
                        rawBody = ""
                    ),
                    l.sw.mapIndexed { i, p ->
                        ExerciseItemEntity(
                            id = "$base#sw#${i + 1}",
                            exerciseId = "$base#sw",
                            idx = i,
                            prompt = "用 3~5 句话概括这个故事",
                            answer = p,
                            hint = null, demoLines = null, refQuestion = null
                        )
                    }
                )
                sw += l.sw.size
            }
        }

        return ImportReport(lessons.size, cq, am, pd, ts, tp, sw, anomalies)
    }

    /**
     * 落库 LLM 生成的某一类练习。
     *
     * 与 md 导入走同一张表、同一个替换事务（连带清掉旧作答）—— 重复生成即替换，
     * 语义与「重复导入自动覆盖」一致（docs/08 §6.1）。
     */
    suspend fun saveGenerated(
        bookKey: String,
        lessonNo: Int,
        kind: String,
        items: List<com.lj.nce.data.remote.LlmExerciseGenerator.GeneratedItem>
    ) {
        val base = "$bookKey#${lessonNo.toString().padStart(3, '0')}"
        val meta = MdHomeworkParser.KINDS.firstOrNull { it.id == kind } ?: return
        val orderIndex = meta.orderIndex

        val exercise = ExerciseEntity(
            id = "$base#$kind",
            bookKey = bookKey,
            lessonNo = lessonNo,
            kind = kind,
            orderIndex = orderIndex,
            label = meta.pdfTitle,
            rawBody = ""
        )

        val entities = items.mapIndexed { i, it ->
            ExerciseItemEntity(
                id = "$base#$kind#$i",
                exerciseId = "$base#$kind",
                idx = i,
                prompt = it.prompt,
                answer = it.answer,
                hint = it.hint,
                demoLines = it.demoLines,
                refQuestion = null
            )
        }

        db.replaceExerciseByKind(bookKey, lessonNo, kind, exercise, entities)
    }
}
