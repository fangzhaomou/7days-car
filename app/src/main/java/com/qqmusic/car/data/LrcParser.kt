package com.qqmusic.car.data

import java.lang.ref.WeakReference
import kotlin.math.abs

/**
 * 极速零正则 LRC 歌词解析与二分索引查找引擎：
 * - 单趟手写扫描 `[mm:ss(.fff)]` 标签并同步抽取正文，彻底消除双重 Regex 与 MatchResult/groupValues 分配；
 * - 译文对齐使用原始 `LongArray` + 二分查找（零红黑树/装箱 Long 开销，缓存友好）；
 * - 主歌词采用 `ArrayList` 保留同时间戳多行歌词（修复原 `TreeMap` 覆盖对唱行缺陷），且有序输入 O(N) 跳过排序；
 * - 内置单槽 WeakReference 紧凑 `LongArray` 时间轴索引，高频二分查句零对象解引用、L1 缓存友好。
 */
object LrcParser {
    private const val TRANSLATION_TOLERANCE_MS = 300L

    private class CachedTimeIndex(
        val listRef: WeakReference<List<LyricLine>>,
        val times: LongArray,
    )

    @Volatile
    private var lastTimeIndex: CachedTimeIndex? = null

    fun parse(lyricText: String, transText: String = ""): List<LyricLine> {
        if (lyricText.isBlank()) return emptyList()

        // 1. 解析译文为紧凑平行数组 (LongArray + Array<String>)，避免 TreeMap 节点与 Long 装箱
        var transTimes: LongArray? = null
        var transValues: Array<String>? = null
        var transCount = 0

        if (transText.isNotBlank()) {
            val rawTimes = LongArrayBuilder(64)
            val rawTexts = ArrayList<String>(64)
            var prevTs = Long.MIN_VALUE
            var sorted = true
            scanLrcText(transText) { timestamps, tsCount, content ->
                if (content == "//") return@scanLrcText
                for (i in 0 until tsCount) {
                    val ts = timestamps[i]
                    if (ts < prevTs) sorted = false
                    prevTs = ts
                    rawTimes.add(ts)
                    rawTexts.add(content)
                }
            }
            transCount = rawTexts.size
            if (transCount > 0) {
                if (sorted) {
                    transTimes = rawTimes.toArray()
                    transValues = rawTexts.toTypedArray()
                } else {
                    val indices = Array(transCount) { it }
                    val backing = rawTimes.backingArray()
                    indices.sortWith { a, b -> backing[a].compareTo(backing[b]) }
                    val tArr = LongArray(transCount)
                    val vArr = Array(transCount) { "" }
                    for (i in 0 until transCount) {
                        val idx = indices[i]
                        tArr[i] = backing[idx]
                        vArr[i] = rawTexts[idx]
                    }
                    transTimes = tArr
                    transValues = vArr
                }
            }
        }

        // 2. 解析主歌词并就地 O(log M) 对齐译文
        val out = ArrayList<LyricLine>(96)
        var prevTs = Long.MIN_VALUE
        var alreadySorted = true
        val tTimes = transTimes
        val tVals = transValues

        scanLrcText(lyricText) { timestamps, tsCount, content ->
            for (i in 0 until tsCount) {
                val ts = timestamps[i]
                if (ts < prevTs) alreadySorted = false
                prevTs = ts
                val trans = if (tTimes != null && tVals != null && transCount > 0) {
                    findNearestTranslation(tTimes, tVals, transCount, ts)
                } else {
                    ""
                }
                out.add(LyricLine(timeMs = ts, text = content, translation = trans))
            }
        }

        if (!alreadySorted && out.size > 1) {
            out.sortBy { it.timeMs }
        }
        if (out.isNotEmpty()) {
            val times = LongArray(out.size) { out[it].timeMs }
            lastTimeIndex = CachedTimeIndex(WeakReference(out), times)
        }
        return out
    }

    fun findActiveLineIndex(lines: List<LyricLine>, posMs: Long, leadMs: Long = 120L): Int {
        val size = lines.size
        if (size == 0) return -1
        val target = posMs + leadMs
        // 热路径：当前播放曲目的紧凑原始 LongArray 时间轴直接二分（0 LyricLine 指针跳跃、极致 L1 缓存局部性）
        val cached = lastTimeIndex
        if (cached != null && cached.listRef.get() === lines && cached.times.size == size) {
            val times = cached.times
            var low = 0
            var high = size - 1
            while (low <= high) {
                val mid = (low + high) ushr 1
                if (times[mid] <= target) {
                    low = mid + 1
                } else {
                    high = mid - 1
                }
            }
            return high
        }
        var low = 0
        var high = size - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= target) {
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return high
    }

    private fun findNearestTranslation(
        times: LongArray,
        values: Array<String>,
        size: Int,
        ts: Long,
    ): String {
        var lo = 0
        var hi = size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val v = times[mid]
            when {
                v == ts -> return values[mid]
                v < ts -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        // 退出时 hi 为最大 <= ts 下标，lo 为最小 > ts 下标
        val floorDiff = if (hi >= 0) abs(ts - times[hi]) else Long.MAX_VALUE
        val ceilDiff = if (lo < size) abs(times[lo] - ts) else Long.MAX_VALUE
        return when {
            floorDiff <= ceilDiff && floorDiff <= TRANSLATION_TOLERANCE_MS -> values[hi]
            ceilDiff <= TRANSLATION_TOLERANCE_MS -> values[lo]
            else -> ""
        }
    }

    /**
     * 零正则单趟逐行扫描器：直接遍历输入字符串，提取每行所有合法 `[mm:ss(.fff)]` 标签与去标签后的正文。
     */
    private inline fun scanLrcText(
        text: String,
        onLine: (timestamps: LongArray, count: Int, content: String) -> Unit,
    ) {
        val len = text.length
        var lineStart = 0
        var tsBuf = LongArray(8)
        var sb: StringBuilder? = null

        while (lineStart < len) {
            var lineEnd = lineStart
            while (lineEnd < len) {
                val c = text[lineEnd]
                if (c == '\n' || c == '\r') break
                lineEnd++
            }
            if (lineEnd > lineStart) {
                var pos = lineStart
                var tsCount = 0
                var hasInlineTag = false
                var contentStart = lineStart

                // 快速路径：先连续扫描行首所有时间标签（99.9% 的 LRC 仅在行首存在时间标签）
                while (pos < lineEnd && text[pos] == '[') {
                    val parsedEnd = parseTagEnd(text, pos, lineEnd)
                    if (parsedEnd > pos) {
                        val ts = parseTagMs(text, pos + 1, parsedEnd - 1)
                        if (tsCount == tsBuf.size) tsBuf = tsBuf.copyOf(tsBuf.size shl 1)
                        tsBuf[tsCount++] = ts
                        pos = parsedEnd
                    } else {
                        break
                    }
                }
                contentStart = pos

                // 检查剩余正文是否含 '['（极少数含行中时间标签才走拼接清理路径）
                var scan = pos
                while (scan < lineEnd) {
                    if (text[scan] == '[') {
                        val parsedEnd = parseTagEnd(text, scan, lineEnd)
                        if (parsedEnd > scan) {
                            hasInlineTag = true
                            break
                        }
                    }
                    scan++
                }

                if (hasInlineTag) {
                    val builder = sb ?: StringBuilder(64).also { sb = it }
                    builder.setLength(0)
                    var cursor = contentStart
                    while (cursor < lineEnd) {
                        if (text[cursor] == '[') {
                            val parsedEnd = parseTagEnd(text, cursor, lineEnd)
                            if (parsedEnd > cursor) {
                                val ts = parseTagMs(text, cursor + 1, parsedEnd - 1)
                                if (tsCount == tsBuf.size) tsBuf = tsBuf.copyOf(tsBuf.size shl 1)
                                tsBuf[tsCount++] = ts
                                cursor = parsedEnd
                                continue
                            }
                        }
                        builder.append(text[cursor])
                        cursor++
                    }
                    if (tsCount > 0) {
                        val content = trimBuilder(builder)
                        if (content.isNotEmpty()) {
                            onLine(tsBuf, tsCount, content)
                        }
                    }
                } else if (tsCount > 0) {
                    val content = trimRange(text, contentStart, lineEnd)
                    if (content.isNotEmpty()) {
                        onLine(tsBuf, tsCount, content)
                    }
                }
            }

            // 跳过 \r\n 或 \n 或 \r
            lineStart = lineEnd + 1
            if (lineEnd < len && text[lineEnd] == '\r' && lineStart < len && text[lineStart] == '\n') {
                lineStart++
            }
        }
    }

    /** 若 `text[start]` 处是合法 `[d{1,4}:dd(.d{1,3})?]` 标签，返回右括号后一位下标；否则返回 -1。 */
    private fun parseTagEnd(text: String, start: Int, end: Int): Int {
        var i = start + 1
        // 1~4 位分钟（兼容 >100 分钟长专辑/电台串烧）
        val minStart = i
        while (i < end && text[i] in '0'..'9' && i - minStart < 4) i++
        if (i == minStart || i >= end || text[i] != ':') return -1
        i++
        // 恰好 2 位秒
        if (i + 2 > end || text[i] !in '0'..'9' || text[i + 1] !in '0'..'9') return -1
        i += 2
        if (i < end && text[i] == '.') {
            i++
            val fracStart = i
            while (i < end && text[i] in '0'..'9' && i - fracStart < 3) i++
            if (i == fracStart) return -1
        }
        return if (i < end && text[i] == ']') i + 1 else -1
    }

    /** 直接按字符算术计算毫秒（0 字符串分配），输入已由 `parseTagEnd` 校验合法。 */
    private fun parseTagMs(text: String, start: Int, end: Int): Long {
        var i = start
        var min = 0L
        while (i < end && text[i] != ':') {
            min = min * 10L + (text[i] - '0')
            i++
        }
        i++ // skip ':'
        val sec = (text[i] - '0') * 10L + (text[i + 1] - '0')
        i += 2
        var ms = 0L
        if (i < end && text[i] == '.') {
            i++
            val fracLen = end - i
            ms = when (fracLen) {
                1 -> (text[i] - '0') * 100L
                2 -> ((text[i] - '0') * 10L + (text[i + 1] - '0')) * 10L
                else -> (text[i] - '0') * 100L + (text[i + 1] - '0') * 10L + (text[i + 2] - '0')
            }
        }
        return min * 60_000L + sec * 1_000L + ms
    }

    private fun trimRange(text: String, start: Int, end: Int): String {
        var s = start
        var e = end
        while (s < e && text[s] <= ' ') s++
        while (e > s && text[e - 1] <= ' ') e--
        return if (s >= e) "" else text.substring(s, e)
    }

    private fun trimBuilder(sb: StringBuilder): String {
        var s = 0
        var e = sb.length
        while (s < e && sb[s] <= ' ') s++
        while (e > s && sb[e - 1] <= ' ') e--
        return if (s >= e) "" else sb.substring(s, e)
    }

    private class LongArrayBuilder(initialCap: Int) {
        private var data = LongArray(initialCap)
        private var size = 0

        fun add(v: Long) {
            if (size == data.size) {
                data = data.copyOf(data.size shl 1)
            }
            data[size++] = v
        }

        fun backingArray(): LongArray = data

        fun toArray(): LongArray = if (size == data.size) data else data.copyOf(size)
    }
}
