package com.qqmusic.car.data

import java.security.MessageDigest

/**
 * QQ 音乐 musics.fcg 的 zzc 签名（极速零格式化实现）：
 * - 复用 ThreadLocal SHA-1 MessageDigest，避免频繁 provider 查找；
 * - 直接查表映射 Hex 字符并原地对 20 字节摘要做 XOR，彻底消除 20 次 `String.format` 与 `substring.toInt(16)`；
 * - 自定义单趟过滤 Base64 编码直接写入 `CharArray`，单次构建最终签名字符串。
 */
object QqSign {
    private val P1I = intArrayOf(23, 14, 6, 36, 16, 40, 7, 19)
    private val P2I = intArrayOf(16, 1, 32, 12, 19, 27, 8, 5)
    private val SCR = intArrayOf(
        89, 39, 179, 150, 218, 82, 58, 252, 177, 52,
        186, 123, 120, 64, 242, 133, 143, 161, 121, 179,
    )
    private val HEX_LOWER = charArrayOf(
        '0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f',
    )
    // 直接存小写 Base64 字母表，跳过 '+' 与 '/'（后续不写出），零 `.replace()` 与 `.lowercase()`
    private val B64_LOWER = charArrayOf(
        'a', 'b', 'c', 'd', 'e', 'f', 'g', 'h', 'i', 'j', 'k', 'l', 'm', 'n', 'o', 'p',
        'q', 'r', 's', 't', 'u', 'v', 'w', 'x', 'y', 'z', 'a', 'b', 'c', 'd', 'e', 'f',
        'g', 'h', 'i', 'j', 'k', 'l', 'm', 'n', 'o', 'p', 'q', 'r', 's', 't', 'u', 'v',
        'w', 'x', 'y', 'z', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9', '+', '/',
    )
    private val sha1Local = object : ThreadLocal<MessageDigest>() {
        override fun initialValue(): MessageDigest = MessageDigest.getInstance("SHA-1")
    }

    fun sign(payload: String): String {
        val md = sha1Local.get()!!
        md.reset()
        val digest = md.digest(payload.toByteArray(Charsets.UTF_8))

        // 输出最大长度：3("zzc") + 8(p1) + 27(b64 of 20 bytes) + 8(p2) = 46
        val out = CharArray(46)
        var pos = 0
        out[pos++] = 'z'
        out[pos++] = 'z'
        out[pos++] = 'c'

        // P1（从 40 位十六进制摘要中按位取字符；索引 40 越界按原实现自动跳过）
        for (idx in P1I) {
            if (idx < 40) {
                val b = digest[idx ushr 1].toInt() and 0xFF
                out[pos++] = HEX_LOWER[if ((idx and 1) == 0) (b ushr 4) else (b and 0x0F)]
            }
        }

        // P3 = digest[i] xor SCR[i]，直接 3 字节一组编码为小写且过滤掉 '+'/'/'/'=' 的 Base64
        var i = 0
        while (i < 18) {
            val b0 = (digest[i].toInt() and 0xFF) xor SCR[i]
            val b1 = (digest[i + 1].toInt() and 0xFF) xor SCR[i + 1]
            val b2 = (digest[i + 2].toInt() and 0xFF) xor SCR[i + 2]
            val c0 = B64_LOWER[b0 ushr 2]
            val c1 = B64_LOWER[((b0 and 0x03) shl 4) or (b1 ushr 4)]
            val c2 = B64_LOWER[((b1 and 0x0F) shl 2) or (b2 ushr 6)]
            val c3 = B64_LOWER[b2 and 0x3F]
            if (c0 != '+' && c0 != '/') out[pos++] = c0
            if (c1 != '+' && c1 != '/') out[pos++] = c1
            if (c2 != '+' && c2 != '/') out[pos++] = c2
            if (c3 != '+' && c3 != '/') out[pos++] = c3
            i += 3
        }
        // 最后 2 字节（index 18, 19）
        val b18 = (digest[18].toInt() and 0xFF) xor SCR[18]
        val b19 = (digest[19].toInt() and 0xFF) xor SCR[19]
        val e0 = B64_LOWER[b18 ushr 2]
        val e1 = B64_LOWER[((b18 and 0x03) shl 4) or (b19 ushr 4)]
        val e2 = B64_LOWER[(b19 and 0x0F) shl 2]
        if (e0 != '+' && e0 != '/') out[pos++] = e0
        if (e1 != '+' && e1 != '/') out[pos++] = e1
        if (e2 != '+' && e2 != '/') out[pos++] = e2

        // P2
        for (idx in P2I) {
            if (idx < 40) {
                val b = digest[idx ushr 1].toInt() and 0xFF
                out[pos++] = HEX_LOWER[if ((idx and 1) == 0) (b ushr 4) else (b and 0x0F)]
            }
        }

        return String(out, 0, pos)
    }
}
