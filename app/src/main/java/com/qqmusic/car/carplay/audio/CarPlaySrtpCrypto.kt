package com.qqmusic.car.carplay.audio

import com.qqmusic.car.carplay.crypto.CarPlayCrypto
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class DecryptedRtpAudioPacket(
    val payloadType: Int,
    val sequenceNumber: Int,
    val timestamp: Long,
    val ssrc: Long,
    val payload: ByteArray,
    val cryptoMode: String,
)

/**
 * Apple CarPlay SRTP ChaCha20-Poly1305 packet codec.
 *
 * Packet wire format (UDP `type=100` MainAudio & `type=101` AltAudio):
 *   [0 .. 11]         12-byte RTP header (V=2, PT, Seq(2B BE), Timestamp(4B BE), SSRC(4B BE))
 *   [12 .. len-24)    Encrypted audio payload (PCM 16-bit LE or compressed frame)
 *   [len-24 .. len-8) 16-byte Poly1305 authentication tag
 *   [len-8 .. len)    8-byte little-endian nonce (padded with 4 leading zeros to 12B IETF nonce)
 *
 * AAD:
 *   - Modern iOS (build >= threshold): 8 bytes = RTP header[4..12) (Timestamp + SSRC)
 *   - Legacy iOS: 12 bytes = RTP header[0..12)
 *   Automatically detects and locks the active AAD length & key on the first valid packet.
 */
class CarPlaySrtpCrypto(
    streamConnectionIdUnsigned: String,
    sessionSharedSecret32: ByteArray?,
    explicitShk32: ByteArray? = null,
) {
    private val salt = "DataStream-Salt$streamConnectionIdUnsigned"

    /** Downlink (iPhone -> Head Unit playback) key candidates in priority order. */
    private val rxCandidates: List<Pair<String, ByteArray>> = buildList {
        explicitShk32?.takeIf { it.size == 32 }?.let { add("shk" to it) }
        sessionSharedSecret32?.takeIf { it.size == 32 }?.let { secret ->
            add(
                "DataStream-Output" to CarPlayCrypto.hkdfSha512(
                    ikm = secret,
                    salt = salt,
                    info = "DataStream-Output-Encryption-Key",
                    length = 32,
                ),
            )
            add(
                "DataStream-Input" to CarPlayCrypto.hkdfSha512(
                    ikm = secret,
                    salt = salt,
                    info = "DataStream-Input-Encryption-Key",
                    length = 32,
                ),
            )
        }
    }

    /**
     * Uplink (Head Unit Mic -> iPhone) key derived via `DataStream-Input-Encryption-Key`.
     * For `type=100/101/102`, keys are derived from `sessionSharedSecret` when present,
     * falling back to explicit stream `shk` only otherwise.
     */
    val txKey32: ByteArray? = sessionSharedSecret32?.takeIf { it.size == 32 }?.let { secret ->
        CarPlayCrypto.hkdfSha512(
            ikm = secret,
            salt = salt,
            info = "DataStream-Input-Encryption-Key",
            length = 32,
        )
    } ?: explicitShk32?.takeIf { it.size == 32 }

    @Volatile
    private var lockedRxKey: ByteArray? = null

    @Volatile
    private var lockedAadOffset: Int = 4 // 4 -> 8B AAD (header[4..12)), 0 -> 12B AAD (header[0..12))

    @Volatile
    private var lockedPlaintext: Boolean = false

    @Volatile
    var activeModeName: String = if (rxCandidates.isEmpty()) "Plaintext" else "Auto"
        private set

    private var txNonceCounter: Long = 0L

    /**
     * Parses and decrypts an incoming UDP RTP/SRTP audio packet, returning 1 or more audio frames.
     * Supports both standard single-frame RTP/SRTP and RFC 2198 RED redundant audio packets
     * (`PT ∈ {104, 105, 108, 109}`, where plaintext `4*N - 3` byte RED block headers precede
     * the ChaCha20-Poly1305 ciphertext).
     */
    fun decryptPackets(packet: ByteArray, length: Int = packet.size): List<DecryptedRtpAudioPacket> {
        if (length < 12) return emptyList()
        val version = (packet[0].toInt() ushr 6) and 0x03
        if (version != 2) return emptyList()

        val csrcCount = packet[0].toInt() and 0x0F
        val hasExtension = (packet[0].toInt() and 0x10) != 0
        var headerLen = 12 + csrcCount * 4
        if (length < headerLen) return emptyList()
        if (hasExtension) {
            if (length < headerLen + 4) return emptyList()
            val extWords = ((packet[headerLen + 2].toInt() and 0xFF) shl 8) or
                (packet[headerLen + 3].toInt() and 0xFF)
            headerLen += 4 + extWords * 4
            if (length < headerLen) return emptyList()
        }

        val pt = packet[1].toInt() and 0x7F
        val seq = ((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)
        val ts = ((packet[4].toLong() and 0xFFL) shl 24) or
            ((packet[5].toLong() and 0xFFL) shl 16) or
            ((packet[6].toLong() and 0xFFL) shl 8) or
            (packet[7].toLong() and 0xFFL)
        val ssrc = ((packet[8].toLong() and 0xFFL) shl 24) or
            ((packet[9].toLong() and 0xFFL) shl 16) or
            ((packet[10].toLong() and 0xFFL) shl 8) or
            (packet[11].toLong() and 0xFFL)

        // Check RFC 2198 RED plaintext block headers (OEM PT ∈ {104, 105, 108, 109})
        val redBlocks = if (isRedPayloadType(pt)) parseRedHeaders(packet, headerLen, length) else null

        if (redBlocks != null && redBlocks.blocks.isNotEmpty()) {
            val plain = decryptPayloadSpan(packet, headerLen + redBlocks.headerBytes, length)
            if (plain != null) {
                val unpacked = splitRedPayload(
                    red = redBlocks,
                    decryptedPayload = plain,
                    primarySeq = seq,
                    primaryTimestamp = ts,
                    ssrc = ssrc,
                    cryptoMode = activeModeName,
                )
                if (unpacked.isNotEmpty()) return unpacked
            }
        }

        // Standard single-frame path (also serves as fallback if a packet carrying PT 104..109 wasn't RED-wrapped)
        val plain = decryptPayloadSpan(packet, headerLen, length) ?: return emptyList()
        return listOf(DecryptedRtpAudioPacket(pt, seq, ts, ssrc, plain, activeModeName))
    }

    /**
     * Parses and decrypts an incoming UDP RTP/SRTP audio packet, returning the primary (latest) frame.
     * Returns null if packet is malformed (too short) or fails authentication.
     */
    fun decryptPacket(packet: ByteArray, length: Int = packet.size): DecryptedRtpAudioPacket? {
        return decryptPackets(packet, length).lastOrNull()
    }

    private fun decryptPayloadSpan(packet: ByteArray, payloadOffset: Int, length: Int): ByteArray? {
        if (payloadOffset < 12 || payloadOffset > length) return null

        // Plaintext path (no session secret or locked plaintext loopback)
        if (rxCandidates.isEmpty() || lockedPlaintext) {
            activeModeName = "Plaintext"
            return packet.copyOfRange(payloadOffset, length)
        }

        // Encrypted SRTP packet must carry at least payloadOffset + 16B tag + 8B nonce
        if (length < payloadOffset + 24) return null

        val nonce12 = ByteArray(12)
        System.arraycopy(packet, length - 8, nonce12, 4, 8)
        val cipherWithTag = packet.copyOfRange(payloadOffset, length - 8)

        // Fast path once key & AAD offset are locked
        val fastKey = lockedRxKey
        if (fastKey != null) {
            val aad = packet.copyOfRange(lockedAadOffset, 12)
            return runCatching {
                CarPlayCrypto.chacha20Poly1305Decrypt(fastKey, nonce12, cipherWithTag, aad)
            }.getOrNull()
        }

        // Discovery on first packet: try 8B AAD (header[4..12)) first, then 12B AAD (header[0..12))
        for ((label, key) in rxCandidates) {
            for (aadOff in intArrayOf(4, 0)) {
                val aad = packet.copyOfRange(aadOff, 12)
                val plain = runCatching {
                    CarPlayCrypto.chacha20Poly1305Decrypt(key, nonce12, cipherWithTag, aad)
                }.getOrNull()
                if (plain != null) {
                    lockedRxKey = key
                    lockedAadOffset = aadOff
                    val aadLen = 12 - aadOff
                    activeModeName = "SRTP-ChaCha20($label,AAD=${aadLen}B)"
                    return plain
                }
            }
        }
        return null
    }

    private data class RedBlockHeader(
        val blockPt: Int,
        val timestampOffset: Int,
        val blockLength: Int, // -1 for primary (last) block which consumes remaining bytes
    )

    private data class ParsedRedHeaders(
        val headerBytes: Int,
        val blocks: List<RedBlockHeader>,
    )

    private fun parseRedHeaders(packet: ByteArray, startOffset: Int, length: Int): ParsedRedHeaders? {
        if (startOffset >= length) return null
        val blocks = ArrayList<RedBlockHeader>(4)
        var pos = startOffset
        var count = 0
        while (pos < length && count < 8) {
            val b0 = packet[pos].toInt() and 0xFF
            val hasNext = (b0 and 0x80) != 0
            val blockPt = b0 and 0x7F
            if (hasNext) {
                if (pos + 4 > length) return null
                val b1 = packet[pos + 1].toInt() and 0xFF
                val b2 = packet[pos + 2].toInt() and 0xFF
                val b3 = packet[pos + 3].toInt() and 0xFF
                val tsOffset = (b1 shl 6) or (b2 ushr 2)
                val blockLen = ((b2 and 0x03) shl 8) or b3
                blocks.add(RedBlockHeader(blockPt, tsOffset, blockLen))
                pos += 4
                count++
            } else {
                blocks.add(RedBlockHeader(blockPt, 0, -1))
                pos += 1
                return ParsedRedHeaders(headerBytes = pos - startOffset, blocks = blocks)
            }
        }
        return null
    }

    private fun splitRedPayload(
        red: ParsedRedHeaders,
        decryptedPayload: ByteArray,
        primarySeq: Int,
        primaryTimestamp: Long,
        ssrc: Long,
        cryptoMode: String,
    ): List<DecryptedRtpAudioPacket> {
        val totalBlocks = red.blocks.size
        val out = ArrayList<DecryptedRtpAudioPacket>(totalBlocks)
        var cursor = 0
        for (i in 0 until totalBlocks) {
            val blk = red.blocks[i]
            val end = if (blk.blockLength < 0) {
                decryptedPayload.size
            } else {
                (cursor + blk.blockLength).coerceAtMost(decryptedPayload.size)
            }
            if (end > cursor) {
                val frame = decryptedPayload.copyOfRange(cursor, end)
                val frameSeq = (primarySeq - (totalBlocks - 1 - i)) and 0xFFFF
                val frameTs = (primaryTimestamp - blk.timestampOffset.toLong()) and 0xFFFFFFFFL
                out.add(
                    DecryptedRtpAudioPacket(
                        payloadType = blk.blockPt,
                        sequenceNumber = frameSeq,
                        timestamp = frameTs,
                        ssrc = ssrc,
                        payload = frame,
                        cryptoMode = if (totalBlocks > 1) "$cryptoMode+RED($totalBlocks)" else cryptoMode,
                    ),
                )
            }
            cursor = end
            if (cursor >= decryptedPayload.size) break
        }
        return out
    }

    /**
     * Composes and encrypts an outgoing uplink UDP RTP/SRTP audio packet (Mic -> iPhone).
     * Per Apple CarPlay audio RTP conventions, `payloadType` matches `streamType & 0x7F` (100 for MainAudio)
     * and `ssrc` is fixed to 0.
     */
    fun encryptUplinkPacket(
        pcmPayload: ByteArray,
        payloadType: Int = 100,
        sequenceNumber: Int,
        timestamp: Long,
        ssrc: Int = 0,
        aadOffset: Int = lockedAadOffset,
    ): ByteArray {
        val header = ByteArray(12)
        val bb = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        header[0] = 0x80.toByte() // V=2, P=0, X=0, CC=0
        header[1] = (payloadType and 0x7F).toByte()
        bb.putShort(2, (sequenceNumber and 0xFFFF).toShort())
        bb.putInt(4, (timestamp and 0xFFFFFFFFL).toInt())
        bb.putInt(8, ssrc)

        val key = txKey32
        if (key == null) {
            val out = ByteArray(12 + pcmPayload.size)
            System.arraycopy(header, 0, out, 0, 12)
            System.arraycopy(pcmPayload, 0, out, 12, pcmPayload.size)
            return out
        }

        val nonceCounter = txNonceCounter++
        val nonce12 = CarPlayCrypto.hapNonceFromCounter(nonceCounter)
        val aad = header.copyOfRange(aadOffset, 12)
        val cipherWithTag = CarPlayCrypto.chacha20Poly1305Encrypt(key, nonce12, pcmPayload, aad)

        val out = ByteArray(12 + cipherWithTag.size + 8)
        System.arraycopy(header, 0, out, 0, 12)
        System.arraycopy(cipherWithTag, 0, out, 12, cipherWithTag.size)
        System.arraycopy(nonce12, 4, out, 12 + cipherWithTag.size, 8) // 8-byte LE nonce trailer
        return out
    }

    companion object {
        /**
         * Apple CarPlay RFC 2198 RED payload types (`PT ∈ {104, 105, 108, 109}`).
         */
        fun isRedPayloadType(pt: Int): Boolean = pt == 104 || pt == 105 || pt == 108 || pt == 109
    }
}
