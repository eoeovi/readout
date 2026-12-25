package com.lj.nce.player

/**
 * LRC 容错解析器。逻辑与 docs/02 §2.5 一致，与 tools/audit_lrc.py 同口径。
 *
 * 关键点：严格正则会静默丢掉 12 行有效内容（涉及 11 课），丢句后高亮错位。
 * 四种畸形形态：
 *   分钟 3~4 位  [000:53.22] [0000:38.251] → 00:53.22
 *   缺冒号      [0007.820] [00058.462]     → 00:07.820
 *   秒 3 位     [00:013.202]               → 00:13.202
 *   小数 1 位   [00:21.0]                  → 00:21.000
 */
object LrcParser {

    private val WITH_COLON = Regex("""^\[(\d{1,4}):(\d{1,3})\.(\d{1,3})\](.*)$""")
    private val NO_COLON = Regex("""^\[(\d{3,6})\.(\d{1,3})\](.*)$""")

    /** 与 Web 端一致的整体偏移（毫秒） */
    private const val TIME_OFFSET_MS = 300

    /** 句长下限保护：NCE3(85) 45 课有两句时间戳完全相同，句长 0 会导致 seek 风暴 */
    const val MIN_SENTENCE_MS = 150

    /**
     * 高亮判定的起始容差（ms）。
     *
     * 精确 seek 到 `startMs` 后，MP3 解码帧粒度会让 `currentPosition` 短暂落在
     * 句首之前几十毫秒。若用严格二分判定，高亮会闪回上一句 —— 就是用户说的
     * 「点句子先跳到上一句一下」。这里给一个容差窗口吸收帧误差。
     */
    const val START_TOLERANCE_MS = 120

    data class Line(
        val startMs: Int,
        val en: String,
        val zh: String?,
        val rawTs: String,
        val repaired: Boolean
    )

    data class ParseResult(
        val lines: List<Line>,
        val rawLineCount: Int,
        val malformedCount: Int
    )

    private val META_PREFIXES = listOf("[al:", "[ar:", "[ti:", "[by:", "[au:", "[offset:")

    fun parse(text: String): ParseResult {
        val rawLines = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .filterNot { line -> META_PREFIXES.any { line.startsWith(it) } }
            .toList()

        var malformed = 0
        val parsed = rawLines.mapNotNull { raw ->
            val r = parseOne(raw)
            if (r?.repaired == true) malformed++
            r
        }.sortedBy { it.startMs }

        return ParseResult(parsed, rawLines.size, malformed)
    }

    private fun parseOne(raw: String): Line? {
        var minutes: Int
        var seconds: Int
        var frac: String
        var body: String
        var repaired = false

        val m = WITH_COLON.matchEntire(raw)
        if (m != null) {
            minutes = m.groupValues[1].toInt()
            seconds = m.groupValues[2].toInt()
            frac = m.groupValues[3]
            body = m.groupValues[4]
        } else {
            val n = NO_COLON.matchEntire(raw) ?: return null
            val digits = n.groupValues[1]
            minutes = if (digits.length > 2) digits.dropLast(2).toInt() else 0
            seconds = digits.takeLast(2).toInt()
            frac = n.groupValues[2]
            body = n.groupValues[3]
            // 只有「缺冒号」这一形态算修复；分钟位数异常走标准分支，
            // 口径与 tools/audit_lrc.py 的 parse_lenient 一致
            repaired = true
        }

        if (seconds >= 60) return null

        val body2 = body.trim()
        val en = body2.substringBefore('|').trim()
        if (en.isEmpty()) return null            // 只有时间戳没有文本 → 正确丢弃

        val zh = body2.substringAfter('|', "").trim().ifEmpty { null }

        // 全整数毫秒运算，不用浮点 —— 浮点会引入 ±1ms 误差
        // （例：12.902f * 1000 = 12901.999 → toInt() 得 12901，比正确值少 1ms）
        val fracMs = frac.padEnd(3, '0').take(3).toInt()
        // 107 课首句减偏移后为负 → clamp 到 0，否则 seekTo 传负数会抛异常
        val startMs = (minutes * 60_000 + seconds * 1000 + fracMs - TIME_OFFSET_MS).coerceAtLeast(0)

        return Line(
            startMs = startMs,
            en = en,
            zh = zh,
            rawTs = raw.takeWhile { it != ']' }.plus("]"),
            repaired = repaired
        )
    }

    /**
     * 句子边界：**下一句的起点就是本句的终点**。
     *
     * 2026-12-16 修正（docs/14 §2）：原来用
     * `maxOf(next.startMs, cur.startMs + MIN_SENTENCE_MS)` —— 两句挨得近时
     * 会取 `cur.startMs+150`，把本句尾部截掉一小截。单句循环回跳到这个边界，
     * 就会出现「上一句尾巴 / 下一句开头」混进当前句的串音。
     *
     * 现在直接取下一句起点；只有最后一句才用音频总时长兜底。
     *
     * 退化保护：个别课有两句时间戳完全相同（NCE3(85) 45 课），
     * 此时终点 == 起点，单句循环会立刻回跳造成「卡住不动」。
     * 这种情况下保底给 [MIN_SENTENCE_MS]。
     */
    fun endOf(lines: List<Line>, i: Int, durationMs: Long): Int {
        if (i < lines.lastIndex) {
            val nextStart = lines[i + 1].startMs
            return if (nextStart <= lines[i].startMs) {
                lines[i].startMs + MIN_SENTENCE_MS
            } else {
                nextStart
            }
        }
        return maxOf(durationMs.toInt(), lines[i].startMs + MIN_SENTENCE_MS)
    }

    /**
     * 某一时刻所在的句子索引；无匹配返回 -1。
     *
     * 严格二分：不带容差（用于计算「句尾是否已到」这类精确判断）。
     */
    fun indexAt(lines: List<Line>, posMs: Int): Int {
        if (lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= posMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }

    /**
     * 带起始容差的句子索引 —— 用于**高亮判定**。
     *
     * 背景：精确 seek 到 `startMs` 后，MP3 解码的帧粒度（44.1kHz 下约 26ms）
     * 会让 `currentPosition` 短暂落在句首**之前**几十毫秒。
     * 用严格二分判定，高亮就会闪回上一句 —— 就是用户说的
     * 「点句子先跳到上一句一下，然后再往下」。
     *
     * 算法：
     * 1. 严格二分得 `strict` = 最后一个 `startMs <= posMs` 的下标；
     * 2. 若下一句 `next` 的起点距当前位置不足 [START_TOLERANCE_MS]，
     *    说明「其实正处在 next 的句首附近」（seek 后的帧误差），判为 `next`；
     * 3. 但若 `strict` 本身是精确命中（`posMs == startMs`），优先判 `strict`，
     *    避免两句挨得近时提前跳到下一句。
     *
     * 返回 -1 表示还没进第一句。
     */
    fun indexAtWithTolerance(lines: List<Line>, posMs: Int): Int {
        if (lines.isEmpty()) return -1

        val strict = indexAt(lines, posMs)
        if (strict < 0) {
            // 还没进第一句：在第一句的容差窗口内就算第一句
            val first = lines[0]
            return if (posMs >= first.startMs - START_TOLERANCE_MS) 0 else -1
        }

        val next = strict + 1
        if (next < lines.size) {
            val distToNext = lines[next].startMs - posMs
            if (distToNext > 0 && distToNext <= START_TOLERANCE_MS) {
                // 距下一句句首很近 → 大概率是 seek 后的帧误差
                // 但若当前句本身就是精确命中，不提前跳
                val ownDist = posMs - lines[strict].startMs
                return if (ownDist > distToNext) next else strict
            }
        }
        return strict
    }
}
