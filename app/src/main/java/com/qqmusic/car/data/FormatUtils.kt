package com.qqmusic.car.data

import java.io.File

/**
 * 全站统一的高性能基础格式化、编码、目录计算与歌手拆分工具（消除多模块重复实现与正则重编译）。
 */
object FormatUtils {
    private val HEX_LOWER = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f')
    private val HEX_UPPER = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'A', 'B', 'C', 'D', 'E', 'F')

    val ARTIST_SPLIT_REGEX = Regex("\\s*(?:/|、|,|，|\\b(?:feat|ft)\\.?(?=\\s|$)|&)\\s*", RegexOption.IGNORE_CASE)

    /** 查表法零 Formatter 分配转十六进制字符串。 */
    fun bytesToHex(bytes: ByteArray, uppercase: Boolean = false): String {
        val alphabet = if (uppercase) HEX_UPPER else HEX_LOWER
        val chars = CharArray(bytes.size shl 1)
        var outIdx = 0
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[outIdx++] = alphabet[v ushr 4]
            chars[outIdx++] = alphabet[v and 0x0F]
        }
        return String(chars)
    }

    /** 迭代式计算目录字节总体积（避免深层递归栈开销）。 */
    fun computeDirectoryBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length().coerceAtLeast(0L)
        var total = 0L
        val stack = ArrayDeque<File>(16)
        stack.addLast(dir)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            val children = current.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    stack.addLast(child)
                } else {
                    total += child.length().coerceAtLeast(0L)
                }
            }
        }
        return total
    }

    /** 统一字节大小格式化（B / KB / MB / GB）。 */
    fun formatByteSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / kb)
            bytes < 1024L * 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / mb)
            else -> String.format(java.util.Locale.US, "%.2f GB", bytes / gb)
        }
    }

    /** 统一毫秒时长格式化（零 String.format，支持 00:00 / 1:02:03）。 */
    fun formatDurationMs(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
        val hours = totalSec / 3600
        val minutes = (totalSec % 3600) / 60
        val seconds = totalSec % 60
        return if (hours > 0) {
            buildString(8) {
                append(hours).append(':')
                if (minutes < 10) append('0')
                append(minutes).append(':')
                if (seconds < 10) append('0')
                append(seconds)
            }
        } else {
            buildString(5) {
                if (minutes < 10) append('0')
                append(minutes).append(':')
                if (seconds < 10) append('0')
                append(seconds)
            }
        }
    }

    /** 统一多歌手拆分（去重保序）。 */
    fun splitArtistCandidates(raw: String): List<String> {
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed == "未知歌手") return emptyList()
        val parts = ARTIST_SPLIT_REGEX.split(trimmed)
        if (parts.size <= 1) return listOf(trimmed)
        val out = ArrayList<String>(parts.size)
        val seen = HashSet<String>(parts.size * 2)
        for (part in parts) {
            val clean = part.trim()
            if (clean.isNotEmpty() && seen.add(clean.lowercase())) {
                out += clean
            }
        }
        return if (out.isEmpty()) listOf(trimmed) else out
    }
}
