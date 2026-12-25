package com.lj.nce.player

/**
 * 播放模式。**只有三个**（2026-12-16 精简，docs/14 §3）。
 *
 * 砍掉了原来的六模式（默认/点读/跟读/单句循环/本课循环/全书循环）——
 * 点读与跟读语义混杂、跟读链路长收益低，用户明确要求精简。
 *
 * 三个模式统一交互：**点击课文的任何一句 → 定位到该句开头并播放**。
 *
 * | 模式 | 行为 |
 * |---|---|
 * | [ONE] | 焦点固定在当前句，反复播放当前句，不串入上下句 |
 * | [LESSON] | 从当前句继续整段播，播完本课从头再播 |
 * | [BOOK] | 整册连续播，本课结束自动切下一课 |
 */
enum class PlayMode(val display: String, val desc: String) {
    ONE("单句循环", "反复播放当前这一句"),
    LESSON("本课循环", "本课反复听"),
    BOOK("全书循环", "整册连续听")
}

/** 译文显示模式（2026-12-16 收敛为二态，docs/14 §6） */
enum class TranslationMode(val display: String) {
    BILINGUAL("双语"),
    EN_ONLY("仅英文")
}

/** 7 档倍速，0.5x ~ 2.0x */
val SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
