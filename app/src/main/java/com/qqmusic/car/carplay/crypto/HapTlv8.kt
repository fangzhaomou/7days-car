package com.qqmusic.car.carplay.crypto

import java.io.ByteArrayOutputStream

/**
 * Apple HAP TLV8 encoder & decoder with full support for >255-byte fragmented items
 * (required for 384B SRP public keys, 608B MFi certificates, and encrypted M4/M5/M6 blobs).
 */
object HapTlv8 {
    const val TYPE_METHOD = 0x00
    const val TYPE_IDENTIFIER = 0x01
    const val TYPE_SALT = 0x02
    const val TYPE_PUBLIC_KEY = 0x03
    const val TYPE_PROOF = 0x04
    const val TYPE_ENCRYPTED_DATA = 0x05
    const val TYPE_STATE = 0x06
    const val TYPE_ERROR = 0x07
    const val TYPE_RETRY_DELAY = 0x08
    const val TYPE_CERTIFICATE = 0x09
    const val TYPE_SIGNATURE = 0x0A
    const val TYPE_PERMISSIONS = 0x0B
    const val TYPE_FRAGMENT_DATA = 0x0C
    const val TYPE_FRAGMENT_LAST = 0x0D
    const val TYPE_FLAGS = 0x13

    const val ERR_UNKNOWN = 0x01
    const val ERR_AUTHENTICATION = 0x02
    const val ERR_BACKOFF = 0x03
    const val ERR_MAX_PEERS = 0x04
    const val ERR_MAX_TRIES = 0x05
    const val ERR_UNAVAILABLE = 0x06
    const val ERR_BUSY = 0x07

    fun encode(vararg items: Pair<Int, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((type, value) in items) {
            if (value.isEmpty()) {
                out.write(type and 0xFF)
                out.write(0)
            } else {
                var off = 0
                while (off < value.size) {
                    val chunk = minOf(255, value.size - off)
                    out.write(type and 0xFF)
                    out.write(chunk)
                    out.write(value, off, chunk)
                    off += chunk
                }
            }
        }
        return out.toByteArray()
    }

    /**
     * Decodes HAP TLV8 bytes, automatically coalescing consecutive chunks with the same tag.
     */
    fun decode(bytes: ByteArray): Map<Int, ByteArray> {
        val map = LinkedHashMap<Int, ByteArrayOutputStream>()
        var off = 0
        while (off + 2 <= bytes.size) {
            val type = bytes[off].toInt() and 0xFF
            val len = bytes[off + 1].toInt() and 0xFF
            off += 2
            if (off + len > bytes.size) break
            val baos = map.getOrPut(type) { ByteArrayOutputStream() }
            if (len > 0) baos.write(bytes, off, len)
            off += len
        }
        return map.mapValues { it.value.toByteArray() }
    }

    fun u8(v: Int): ByteArray = byteArrayOf((v and 0xFF).toByte())

    fun readU32Le(bytes: ByteArray?): Int {
        if (bytes == null || bytes.isEmpty()) return 0
        var v = 0
        for (i in 0 until minOf(4, bytes.size)) {
            v = v or ((bytes[i].toInt() and 0xFF) shl (i * 8))
        }
        return v
    }
}
