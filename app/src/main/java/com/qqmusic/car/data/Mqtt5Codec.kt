package com.qqmusic.car.data

/**
 * 极简高性能 OASIS MQTT 5.0 二进制编解码器（零外部依赖，用于 QQ 音乐 App 扫码 wss://mu.y.qq.com 推送通道）。
 * - 编码路径精确预计算帧总长度并一次分配单 `ByteArray` 直写（零 `ByteArrayOutputStream` 扩容与二次拷贝）；
 * - 解码路径避免热路径小对象装箱与不必要中间拷贝。
 */
internal object Mqtt5Codec {
    private val EMPTY_BYTES = ByteArray(0)
    private val PINGREQ_BYTES = byteArrayOf(0xC0.toByte(), 0x00)
    private val DISCONNECT_BYTES = byteArrayOf(0xE0.toByte(), 0x00)

    sealed class Packet {
        data class Connack(
            val reasonCode: Int,
            val serverReference: String? = null,
        ) : Packet()

        data class Suback(
            val packetId: Int,
            val reasonCodes: List<Int>,
        ) : Packet()

        data class Publish(
            val topic: String,
            val qos: Int,
            val packetId: Int?,
            val payload: ByteArray,
            val userProperties: Map<String, String>,
        ) : Packet()

        data object PingResp : Packet()
        data object PubAck : Packet()
        data class Disconnect(val reasonCode: Int) : Packet()
        data object Other : Packet()
    }

    data class DecodeResult(
        val packets: List<Packet>,
        val rest: ByteArray,
    )

    fun encodeConnect(
        clientId: String,
        keepAliveSeconds: Int,
        authenticationMethod: String?,
        userProperties: Map<String, String>,
    ): ByteArray {
        val hasAuth = !authenticationMethod.isNullOrBlank()
        val authLen = if (hasAuth) utf8ByteLength(authenticationMethod!!) else 0
        val clientIdLen = utf8ByteLength(clientId)

        var propsLen = 0
        if (hasAuth) propsLen += 1 + 2 + authLen
        if (userProperties.isNotEmpty()) {
            for ((k, v) in userProperties) {
                propsLen += 1 + 2 + utf8ByteLength(k) + 2 + utf8ByteLength(v)
            }
        }

        // Fixed body: 2+4("MQTT") + 1(ver=5) + 1(flags=0x02) + 2(keepAlive) + varInt(propsLen) + propsLen + 2 + clientIdLen
        val bodyLen = 10 + varIntSize(propsLen) + propsLen + 2 + clientIdLen
        val out = ByteArray(1 + varIntSize(bodyLen) + bodyLen)
        var pos = 0
        out[pos++] = 0x10
        pos = putVarInt(out, pos, bodyLen)
        // Protocol Name "MQTT"
        out[pos++] = 0
        out[pos++] = 4
        out[pos++] = 'M'.code.toByte()
        out[pos++] = 'Q'.code.toByte()
        out[pos++] = 'T'.code.toByte()
        out[pos++] = 'T'.code.toByte()
        out[pos++] = 5 // MQTT 5.0
        out[pos++] = 0x02 // Clean Start
        out[pos++] = ((keepAliveSeconds ushr 8) and 0xFF).toByte()
        out[pos++] = (keepAliveSeconds and 0xFF).toByte()
        pos = putVarInt(out, pos, propsLen)
        if (hasAuth) {
            out[pos++] = 0x15
            pos = putLengthPrefixedUtf8(out, pos, authenticationMethod!!, authLen)
        }
        if (userProperties.isNotEmpty()) {
            for ((k, v) in userProperties) {
                out[pos++] = 0x26
                pos = putLengthPrefixedUtf8(out, pos, k, utf8ByteLength(k))
                pos = putLengthPrefixedUtf8(out, pos, v, utf8ByteLength(v))
            }
        }
        putLengthPrefixedUtf8(out, pos, clientId, clientIdLen)
        return out
    }

    fun encodeSubscribe(
        packetId: Int,
        topic: String,
        userProperties: Map<String, String> = emptyMap(),
    ): ByteArray {
        val topicLen = utf8ByteLength(topic)
        var propsLen = 0
        if (userProperties.isNotEmpty()) {
            for ((k, v) in userProperties) {
                propsLen += 1 + 2 + utf8ByteLength(k) + 2 + utf8ByteLength(v)
            }
        }

        val bodyLen = 2 + varIntSize(propsLen) + propsLen + 2 + topicLen + 1
        val out = ByteArray(1 + varIntSize(bodyLen) + bodyLen)
        var pos = 0
        out[pos++] = 0x82.toByte()
        pos = putVarInt(out, pos, bodyLen)
        out[pos++] = ((packetId ushr 8) and 0xFF).toByte()
        out[pos++] = (packetId and 0xFF).toByte()
        pos = putVarInt(out, pos, propsLen)
        if (userProperties.isNotEmpty()) {
            for ((k, v) in userProperties) {
                out[pos++] = 0x26
                pos = putLengthPrefixedUtf8(out, pos, k, utf8ByteLength(k))
                pos = putLengthPrefixedUtf8(out, pos, v, utf8ByteLength(v))
            }
        }
        pos = putLengthPrefixedUtf8(out, pos, topic, topicLen)
        out[pos] = 0x00 // QoS 0
        return out
    }

    private fun utf8ByteLength(s: String): Int {
        val n = s.length
        var len = 0
        var i = 0
        while (i < n) {
            val c = s[i].code
            if (c < 0x80) {
                len += 1
            } else if (c < 0x800) {
                len += 2
            } else if (c in 0xD800..0xDBFF && i + 1 < n && s[i + 1].code in 0xDC00..0xDFFF) {
                len += 4
                i++
            } else {
                len += 3
            }
            i++
        }
        return len
    }

    private fun putLengthPrefixedUtf8(out: ByteArray, start: Int, s: String, utf8Len: Int): Int {
        var pos = start
        out[pos++] = ((utf8Len ushr 8) and 0xFF).toByte()
        out[pos++] = (utf8Len and 0xFF).toByte()
        val n = s.length
        // ASCII 快速直写路径（99% MQTT 属性/clientId 为纯 ASCII）
        if (utf8Len == n) {
            var i = 0
            while (i < n) {
                out[pos++] = s[i].code.toByte()
                i++
            }
            return pos
        }
        var i = 0
        while (i < n) {
            val c = s[i].code
            when {
                c < 0x80 -> out[pos++] = c.toByte()
                c < 0x800 -> {
                    out[pos++] = (0xC0 or (c ushr 6)).toByte()
                    out[pos++] = (0x80 or (c and 0x3F)).toByte()
                }
                c in 0xD800..0xDBFF && i + 1 < n && s[i + 1].code in 0xDC00..0xDFFF -> {
                    val cp = 0x10000 + ((c - 0xD800) shl 10) + (s[++i].code - 0xDC00)
                    out[pos++] = (0xF0 or (cp ushr 18)).toByte()
                    out[pos++] = (0x80 or ((cp ushr 12) and 0x3F)).toByte()
                    out[pos++] = (0x80 or ((cp ushr 6) and 0x3F)).toByte()
                    out[pos++] = (0x80 or (cp and 0x3F)).toByte()
                }
                else -> {
                    out[pos++] = (0xE0 or (c ushr 12)).toByte()
                    out[pos++] = (0x80 or ((c ushr 6) and 0x3F)).toByte()
                    out[pos++] = (0x80 or (c and 0x3F)).toByte()
                }
            }
            i++
        }
        return pos
    }

    fun encodePuback(packetId: Int): ByteArray = byteArrayOf(
        0x40,
        0x02,
        ((packetId ushr 8) and 0xFF).toByte(),
        (packetId and 0xFF).toByte(),
    )

    fun encodePingreq(): ByteArray = PINGREQ_BYTES.copyOf()

    fun encodeDisconnect(): ByteArray = DISCONNECT_BYTES.copyOf()

    fun decodePackets(buffer: ByteArray): DecodeResult {
        val bufSize = buffer.size
        if (bufSize == 0) return DecodeResult(emptyList(), EMPTY_BYTES)
        val packets = ArrayList<Packet>(2)
        var offset = 0
        while (offset < bufSize) {
            val first = buffer[offset].toInt() and 0xFF
            val packed = decodeVarIntPacked(buffer, offset + 1, bufSize)
            if (packed < 0L) break
            val remLen = (packed ushr 8).toInt()
            val varLen = (packed and 0xFFL).toInt()
            val bodyStart = offset + 1 + varLen
            val bodyEnd = bodyStart + remLen
            if (bodyEnd > bufSize) break
            packets += decodeBodySlice(first, buffer, bodyStart, bodyEnd)
            offset = bodyEnd
        }
        val rest = if (offset < bufSize) buffer.copyOfRange(offset, bufSize) else EMPTY_BYTES
        return DecodeResult(packets, rest)
    }

    private fun decodeBodySlice(first: Int, data: ByteArray, start: Int, end: Int): Packet {
        val bodyLen = end - start
        return when (first ushr 4) {
            2 -> {
                val reasonCode = if (bodyLen > 1) data[start + 1].toInt() and 0xFF else 0
                val serverRef = if (bodyLen > 2) parsePropertiesServerRefOnly(data, start + 2, end) else null
                Packet.Connack(reasonCode = reasonCode, serverReference = serverRef)
            }
            9 -> {
                val packetId = readUInt16(data, start, end)
                val packed = decodeVarIntPacked(data, start + 2, end)
                val codeStart = if (packed >= 0L) {
                    start + 2 + (packed and 0xFFL).toInt() + (packed ushr 8).toInt()
                } else {
                    start + 2
                }
                val codes = ArrayList<Int>((end - codeStart).coerceAtLeast(0))
                for (i in codeStart until end) {
                    codes += data[i].toInt() and 0xFF
                }
                Packet.Suback(packetId = packetId, reasonCodes = codes)
            }
            3 -> {
                val qos = (first ushr 1) and 0x03
                val topicLen = readUInt16(data, start, end)
                val topicEnd = start + 2 + topicLen
                if (topicEnd > end) throw IllegalArgumentException("MQTT 字符串越界")
                val topic = String(data, start + 2, topicLen, Charsets.UTF_8)
                var cursor = topicEnd
                var packetId: Int? = null
                if (qos > 0) {
                    packetId = readUInt16(data, cursor, end)
                    cursor += 2
                }
                val propsPacked = decodeVarIntPacked(data, cursor, end)
                if (propsPacked < 0L) throw IllegalArgumentException("MQTT 属性长度缺失")
                val propsLen = (propsPacked ushr 8).toInt()
                val propsStart = cursor + (propsPacked and 0xFFL).toInt()
                val propsEnd = propsStart + propsLen
                if (propsEnd > end) throw IllegalArgumentException("MQTT 属性越界")
                val userProps = if (propsLen == 0) {
                    emptyMap()
                } else {
                    parseUserProperties(data, propsStart, propsEnd)
                }
                val payload = if (propsEnd < end) data.copyOfRange(propsEnd, end) else EMPTY_BYTES
                Packet.Publish(
                    topic = topic,
                    qos = qos,
                    packetId = packetId,
                    payload = payload,
                    userProperties = userProps,
                )
            }
            13 -> Packet.PingResp
            14 -> Packet.Disconnect(reasonCode = if (bodyLen > 0) data[start].toInt() and 0xFF else 0)
            4 -> Packet.PubAck
            else -> Packet.Other
        }
    }

    private fun parsePropertiesServerRefOnly(data: ByteArray, offset: Int, limit: Int): String? {
        val packed = decodeVarIntPacked(data, offset, limit)
        if (packed < 0L) throw IllegalArgumentException("MQTT 属性长度缺失")
        var cursor = offset + (packed and 0xFFL).toInt()
        val end = cursor + (packed ushr 8).toInt()
        if (end > limit) throw IllegalArgumentException("MQTT 属性越界")
        var serverRef: String? = null
        while (cursor < end) {
            val id = data[cursor++].toInt() and 0xFF
            when (id) {
                0x1C -> {
                    val len = readUInt16(data, cursor, end)
                    val sEnd = cursor + 2 + len
                    if (sEnd > end) throw IllegalArgumentException("MQTT 字符串越界")
                    serverRef = String(data, cursor + 2, len, Charsets.UTF_8)
                    cursor = sEnd
                }
                0x26 -> {
                    val kLen = readUInt16(data, cursor, end)
                    val vStart = cursor + 2 + kLen
                    val vLen = readUInt16(data, vStart, end)
                    cursor = vStart + 2 + vLen
                }
                else -> cursor = skipPropertyPayload(id, data, cursor, end)
            }
        }
        return serverRef
    }

    private fun parseUserProperties(data: ByteArray, start: Int, end: Int): Map<String, String> {
        var cursor = start
        var map: LinkedHashMap<String, String>? = null
        while (cursor < end) {
            val id = data[cursor++].toInt() and 0xFF
            when (id) {
                0x26 -> {
                    val kLen = readUInt16(data, cursor, end)
                    val kEnd = cursor + 2 + kLen
                    if (kEnd > end) throw IllegalArgumentException("MQTT 字符串越界")
                    val k = String(data, cursor + 2, kLen, Charsets.UTF_8)
                    val vLen = readUInt16(data, kEnd, end)
                    val vEnd = kEnd + 2 + vLen
                    if (vEnd > end) throw IllegalArgumentException("MQTT 字符串越界")
                    val v = String(data, kEnd + 2, vLen, Charsets.UTF_8)
                    (map ?: LinkedHashMap<String, String>(4).also { map = it })[k] = v
                    cursor = vEnd
                }
                0x1C -> {
                    val len = readUInt16(data, cursor, end)
                    cursor += 2 + len
                }
                else -> cursor = skipPropertyPayload(id, data, cursor, end)
            }
        }
        return map ?: emptyMap()
    }

    private fun skipPropertyPayload(id: Int, data: ByteArray, cursor: Int, end: Int): Int = when (id) {
        0x03, 0x08, 0x09, 0x12, 0x15, 0x16, 0x1A, 0x1F -> cursor + 2 + readUInt16(data, cursor, end)
        0x01, 0x17, 0x19, 0x24, 0x25, 0x28, 0x29, 0x2A -> cursor + 1
        0x13, 0x21, 0x22, 0x23 -> cursor + 2
        0x02, 0x11, 0x18, 0x27 -> cursor + 4
        0x0B -> {
            val p = decodeVarIntPacked(data, cursor, end)
            if (p < 0L) throw IllegalArgumentException("MQTT 属性变长整数缺失")
            cursor + (p and 0xFFL).toInt()
        }
        else -> throw IllegalArgumentException("未知 MQTT 属性 0x${id.toString(16)}")
    }

    private fun varIntSize(value: Int): Int = when {
        value < 128 -> 1
        value < 16_384 -> 2
        value < 2_097_152 -> 3
        else -> 4
    }

    private fun putVarInt(out: ByteArray, offset: Int, value: Int): Int {
        var pos = offset
        var rest = value
        do {
            var b = rest and 0x7F
            rest = rest ushr 7
            if (rest > 0) b = b or 0x80
            out[pos++] = b.toByte()
        } while (rest > 0)
        return pos
    }

    /** 将 (value, length) 打包进单个非负 Long（高 56 位为 value，低 8 位为 length），缺失返回 -1L，零对象分配。 */
    private fun decodeVarIntPacked(data: ByteArray, offset: Int, limit: Int): Long {
        var multiplier = 1
        var value = 0
        for (i in 0 until 4) {
            val idx = offset + i
            if (idx >= limit) return -1L
            val b = data[idx].toInt() and 0xFF
            value += (b and 0x7F) * multiplier
            if ((b and 0x80) == 0) {
                return (value.toLong() shl 8) or (i + 1).toLong()
            }
            multiplier = multiplier shl 7
        }
        throw IllegalArgumentException("MQTT 变长整数格式错误")
    }

    private fun readUInt16(data: ByteArray, offset: Int, limit: Int): Int {
        if (offset + 1 >= limit) return 0
        return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    }
}
