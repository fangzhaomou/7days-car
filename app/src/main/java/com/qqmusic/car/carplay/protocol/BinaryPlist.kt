package com.qqmusic.car.carplay.protocol

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Self-contained Apple Binary Property List (`bplist00`) encoder & decoder for CarPlay RTSP.
 *
 * Strictly ensures:
 *  - Root object is always index 0.
 *  - Unsigned integers (including ephemeral ports 32768..65535) use proper big-endian width
 *    so iOS CFPropertyList never misinterprets high ports or negative values.
 *  - Deduplicates repeated string keys compactly while preserving dictionary order.
 */
object BinaryPlist {
    private val MAGIC = "bplist00".toByteArray(StandardCharsets.US_ASCII)

    fun encode(root: Any?): ByteArray {
        val flatNodes = ArrayList<EncodedNode>()
        val strCache = HashMap<String, Int>()
        var trueIdx = -1
        var falseIdx = -1
        var nullIdx = -1

        fun intern(obj: Any?): Int {
            return when (obj) {
                null -> {
                    if (nullIdx >= 0) nullIdx else flatNodes.size.also {
                        nullIdx = it
                        flatNodes.add(EncodedNode.NullNode)
                    }
                }
                is Boolean -> {
                    if (obj) {
                        if (trueIdx >= 0) trueIdx else flatNodes.size.also {
                            trueIdx = it
                            flatNodes.add(EncodedNode.BoolNode(true))
                        }
                    } else {
                        if (falseIdx >= 0) falseIdx else flatNodes.size.also {
                            falseIdx = it
                            flatNodes.add(EncodedNode.BoolNode(false))
                        }
                    }
                }
                is String -> {
                    strCache[obj] ?: flatNodes.size.also {
                        strCache[obj] = it
                        flatNodes.add(EncodedNode.StringNode(obj))
                    }
                }
                is Int -> flatNodes.size.also { flatNodes.add(EncodedNode.IntNode(obj.toLong())) }
                is Long -> flatNodes.size.also { flatNodes.add(EncodedNode.IntNode(obj)) }
                is Float -> flatNodes.size.also { flatNodes.add(EncodedNode.RealNode(obj.toDouble())) }
                is Double -> flatNodes.size.also { flatNodes.add(EncodedNode.RealNode(obj)) }
                is ByteArray -> flatNodes.size.also { flatNodes.add(EncodedNode.DataNode(obj)) }
                is List<*> -> {
                    val myIdx = flatNodes.size
                    val placeholder = EncodedNode.ArrayNode(IntArray(obj.size))
                    flatNodes.add(placeholder)
                    for (i in obj.indices) {
                        placeholder.refs[i] = intern(obj[i])
                    }
                    myIdx
                }
                is Map<*, *> -> {
                    val myIdx = flatNodes.size
                    val entries = obj.entries.toList()
                    val placeholder = EncodedNode.DictNode(IntArray(entries.size), IntArray(entries.size))
                    flatNodes.add(placeholder)
                    for (i in entries.indices) {
                        placeholder.keyRefs[i] = intern(entries[i].key.toString())
                    }
                    for (i in entries.indices) {
                        placeholder.valRefs[i] = intern(entries[i].value)
                    }
                    myIdx
                }
                else -> intern(obj.toString())
            }
        }

        intern(root)

        val finalCount = flatNodes.size
        val finalRefSize = when {
            finalCount < 256 -> 1
            finalCount < 65536 -> 2
            else -> 4
        }

        val out = ByteArrayOutputStream()
        out.write(MAGIC)
        val offsets = LongArray(finalCount)

        for (i in 0 until finalCount) {
            offsets[i] = out.size().toLong()
            when (val node = flatNodes[i]) {
                EncodedNode.NullNode -> out.write(0x00)
                is EncodedNode.BoolNode -> out.write(if (node.v) 0x09 else 0x08)
                is EncodedNode.IntNode -> writeInt(out, node.v)
                is EncodedNode.RealNode -> {
                    out.write(0x23) // 8-byte IEEE 754 double
                    val bb = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putDouble(node.v)
                    out.write(bb.array())
                }
                is EncodedNode.DataNode -> {
                    writeMarkerAndCount(out, 0x40, node.bytes.size)
                    out.write(node.bytes)
                }
                is EncodedNode.StringNode -> {
                    val isAscii = node.s.all { it.code in 0..0x7F }
                    if (isAscii) {
                        val bytes = node.s.toByteArray(StandardCharsets.US_ASCII)
                        writeMarkerAndCount(out, 0x50, bytes.size)
                        out.write(bytes)
                    } else {
                        val bytes = node.s.toByteArray(StandardCharsets.UTF_16BE)
                        writeMarkerAndCount(out, 0x60, node.s.length)
                        out.write(bytes)
                    }
                }
                is EncodedNode.ArrayNode -> {
                    writeMarkerAndCount(out, 0xA0, node.refs.size)
                    for (r in node.refs) writeRef(out, r, finalRefSize)
                }
                is EncodedNode.DictNode -> {
                    writeMarkerAndCount(out, 0xD0, node.keyRefs.size)
                    for (r in node.keyRefs) writeRef(out, r, finalRefSize)
                    for (r in node.valRefs) writeRef(out, r, finalRefSize)
                }
            }
        }

        val offsetTableOffset = out.size().toLong()
        val offsetIntSize = when {
            offsetTableOffset < 256L -> 1
            offsetTableOffset < 65536L -> 2
            offsetTableOffset < 0x100000000L -> 4
            else -> 8
        }
        for (off in offsets) {
            writeUnsignedBe(out, off, offsetIntSize)
        }

        // 32-byte trailer: 6 unused bytes, offsetIntSize(1), objectRefSize(1), numObjects(8), topObject(8), offsetTableOffset(8)
        out.write(ByteArray(6))
        out.write(offsetIntSize)
        out.write(finalRefSize)
        writeUnsignedBe(out, finalCount.toLong(), 8)
        writeUnsignedBe(out, 0L, 8) // root is always index 0
        writeUnsignedBe(out, offsetTableOffset, 8)

        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): Any? {
        if (bytes.size < 40) return null
        for (i in 0 until 8) {
            if (bytes[i] != MAGIC[i]) return null
        }
        val trailer = ByteBuffer.wrap(bytes, bytes.size - 32, 32).order(ByteOrder.BIG_ENDIAN)
        trailer.position(trailer.position() + 6)
        val offsetIntSize = trailer.get().toInt() and 0xFF
        val objectRefSize = trailer.get().toInt() and 0xFF
        val numObjects = trailer.long.toInt()
        val topObject = trailer.long.toInt()
        val offsetTableOffset = trailer.long.toInt()

        if (numObjects <= 0 || topObject < 0 || topObject >= numObjects) return null
        if (offsetTableOffset < 8 || offsetTableOffset + numObjects * offsetIntSize > bytes.size - 32) return null

        val offsets = IntArray(numObjects) { i ->
            readUnsignedBe(bytes, offsetTableOffset + i * offsetIntSize, offsetIntSize).toInt()
        }

        fun decodeAt(objIdx: Int, depth: Int): Any? {
            if (depth > 32 || objIdx < 0 || objIdx >= numObjects) return null
            val pos = offsets[objIdx]
            if (pos < 8 || pos >= bytes.size - 32) return null
            val marker = bytes[pos].toInt() and 0xFF
            val hi = marker and 0xF0
            val lo = marker and 0x0F

            return when (hi) {
                0x00 -> when (marker) {
                    0x00 -> null
                    0x08 -> false
                    0x09 -> true
                    else -> null
                }
                0x10 -> {
                    val byteLen = 1 shl lo
                    if (byteLen == 8) {
                        ByteBuffer.wrap(bytes, pos + 1, 8).order(ByteOrder.BIG_ENDIAN).long
                    } else {
                        readUnsignedBe(bytes, pos + 1, byteLen)
                    }
                }
                0x20 -> {
                    val byteLen = 1 shl lo
                    val bb = ByteBuffer.wrap(bytes, pos + 1, byteLen).order(ByteOrder.BIG_ENDIAN)
                    if (byteLen == 4) bb.float.toDouble() else bb.double
                }
                0x30 -> {
                    // Date (double seconds since 2001-01-01)
                    ByteBuffer.wrap(bytes, pos + 1, 8).order(ByteOrder.BIG_ENDIAN).double
                }
                0x40 -> {
                    val (count, dataStart) = readCount(bytes, pos, lo)
                    bytes.copyOfRange(dataStart, (dataStart + count).coerceAtMost(bytes.size))
                }
                0x50 -> {
                    val (count, dataStart) = readCount(bytes, pos, lo)
                    String(bytes, dataStart, count.coerceAtMost(bytes.size - dataStart), StandardCharsets.US_ASCII)
                }
                0x60 -> {
                    val (count, dataStart) = readCount(bytes, pos, lo)
                    String(bytes, dataStart, (count * 2).coerceAtMost(bytes.size - dataStart), StandardCharsets.UTF_16BE)
                }
                0xA0 -> {
                    val (count, refStart) = readCount(bytes, pos, lo)
                    val list = ArrayList<Any?>(count)
                    for (i in 0 until count) {
                        val ref = readUnsignedBe(bytes, refStart + i * objectRefSize, objectRefSize).toInt()
                        list.add(decodeAt(ref, depth + 1))
                    }
                    list
                }
                0xD0 -> {
                    val (count, refStart) = readCount(bytes, pos, lo)
                    val map = LinkedHashMap<String, Any?>(count)
                    val valStart = refStart + count * objectRefSize
                    for (i in 0 until count) {
                        val kRef = readUnsignedBe(bytes, refStart + i * objectRefSize, objectRefSize).toInt()
                        val vRef = readUnsignedBe(bytes, valStart + i * objectRefSize, objectRefSize).toInt()
                        val k = decodeAt(kRef, depth + 1)?.toString() ?: ""
                        map[k] = decodeAt(vRef, depth + 1)
                    }
                    map
                }
                else -> null
            }
        }

        return decodeAt(topObject, 0)
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeDict(bytes: ByteArray): Map<String, Any?>? = decode(bytes) as? Map<String, Any?>

    private fun writeInt(out: ByteArrayOutputStream, v: Long) {
        when {
            v in 0L..0xFFL -> {
                out.write(0x10)
                out.write(v.toInt())
            }
            v in 0L..0xFFFFL -> {
                out.write(0x11)
                writeUnsignedBe(out, v, 2)
            }
            v in 0L..0xFFFFFFFFL -> {
                out.write(0x12)
                writeUnsignedBe(out, v, 4)
            }
            else -> {
                // Apple bplist spec: negative ints MUST be encoded as 8-byte signed big-endian (0x13)
                out.write(0x13)
                writeUnsignedBe(out, v, 8)
            }
        }
    }

    private fun writeMarkerAndCount(out: ByteArrayOutputStream, typeMask: Int, count: Int) {
        if (count < 15) {
            out.write(typeMask or count)
        } else {
            out.write(typeMask or 0x0F)
            writeInt(out, count.toLong())
        }
    }

    private fun writeRef(out: ByteArrayOutputStream, ref: Int, refSize: Int) {
        writeUnsignedBe(out, ref.toLong(), refSize)
    }

    private fun writeUnsignedBe(out: ByteArrayOutputStream, value: Long, byteCount: Int) {
        for (i in byteCount - 1 downTo 0) {
            out.write(((value ushr (i * 8)) and 0xFFL).toInt())
        }
    }

    private fun readUnsignedBe(bytes: ByteArray, offset: Int, byteCount: Int): Long {
        var v = 0L
        for (i in 0 until byteCount) {
            v = (v shl 8) or (bytes[offset + i].toLong() and 0xFFL)
        }
        return v
    }

    private fun readCount(bytes: ByteArray, markerPos: Int, lo: Int): Pair<Int, Int> {
        if (lo < 0x0F) return lo to (markerPos + 1)
        val intMarker = bytes[markerPos + 1].toInt() and 0xFF
        val byteLen = 1 shl (intMarker and 0x0F)
        val count = readUnsignedBe(bytes, markerPos + 2, byteLen).toInt()
        return count to (markerPos + 2 + byteLen)
    }

    private sealed class EncodedNode {
        data object NullNode : EncodedNode()
        data class BoolNode(val v: Boolean) : EncodedNode()
        data class IntNode(val v: Long) : EncodedNode()
        data class RealNode(val v: Double) : EncodedNode()
        data class DataNode(val bytes: ByteArray) : EncodedNode()
        data class StringNode(val s: String) : EncodedNode()
        data class ArrayNode(val refs: IntArray) : EncodedNode()
        data class DictNode(val keyRefs: IntArray, val valRefs: IntArray) : EncodedNode()
    }
}
