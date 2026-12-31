package com.qqmusic.car.carplay.video

import com.qqmusic.car.carplay.crypto.CarPlayCrypto
import java.io.EOFException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class VideoStreamSecurity(
    val streamConnectionId: String,
    val sharedSecret32: ByteArray? = null, // from Pair-Verify or SETUP shk
    val setupShk32: ByteArray? = null, // explicit 32B shk in SETUP
    val aesKey16: ByteArray? = null, // from legacy SETUP ekey
    val encryptionType: Int = 0, // 0=none, 1=AES-CTR, 4=ChaCha20-Poly1305
)

/**
 * Dual-stack TCP CarPlay Screen Video Stream (Type 110 MainScreen / Type 111 AltScreen) receiver.
 *
 * Parses 128-byte AirPlay/CarPlay screen stream headers:
 *   offset 0x00 (4B LE): payloadSize
 *   offset 0x04 (1B):    opcode (0=video frame, 1=avcC/hvcC config, 2=heartbeat/keepalive)
 *   offset 0x05 (1B):    smallFlags (0x10=keyframe/sync)
 *   offset 0x06 (2B LE): flags
 *   offset 0x08 (8B LE): NTP timestamp
 *
 * Automatically supports Plaintext (local loopback), AES-128-CTR (`AirPlayStreamKey`/`IV` + connId),
 * and ChaCha20-Poly1305 AEAD (`shk` / `DataStream-Salt`).
 */
class CarPlayVideoStreamServer(
    private val port: Int = 7012,
    private val decoder: CarPlayVideoDecoder,
    private val log: (String) -> Unit,
    private val onFirstConfigReceived: (() -> Unit)? = null,
    private val onStreamStalled: ((String) -> Unit)? = null,
    private val onClientConnected: (() -> Unit)? = null,
    private val onClientDisconnected: ((String) -> Unit)? = null,
    private val streamTypeLabel: String = "110",
    private val logPrefix: String = "[VideoNet]",
    private val threadNamePrefix: String = "carplay-video",
) {
    private val running = AtomicBoolean(false)
    private val connSeq = AtomicLong(0L)
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var clientSocket: Socket? = null
    @Volatile
    private var security: VideoStreamSecurity? = null
    @Volatile
    private var widthHint: Int = 1632
    @Volatile
    private var heightHint: Int = 1344
    @Volatile
    private var lastPacketRxAtMs: Long = 0L

    fun isRecentlyActive(withinMs: Long): Boolean {
        val last = lastPacketRxAtMs
        return last > 0L && (System.currentTimeMillis() - last) <= withinMs
    }

    fun start(sec: VideoStreamSecurity, width: Int, height: Int): Int {
        val prevSec = security
        security = sec
        widthHint = width
        heightHint = height
        if (running.getAndSet(true)) {
            // 同监听端口收到新 SETUP（streamConnectionId / 密钥变更）：主动断开旧数据连接，避免旧 rx 线程沿用陈旧解密上下文
            if (prevSec?.streamConnectionId != sec.streamConnectionId) {
                connSeq.incrementAndGet()
                val oldClient = clientSocket
                clientSocket = null
                runCatching { oldClient?.close() }
                log("$logPrefix 复用监听端口更新视频流 $streamTypeLabel 安全上下文 (connId=${sec.streamConnectionId})")
            }
            return serverSocket?.localPort ?: port
        }

        return try {
            val ss = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName("::"), port), 4)
            }
            serverSocket = ss
            val boundPort = ss.localPort
            log("$logPrefix 视频流 $streamTypeLabel 监听已启动 [::]:$boundPort (${width}×${height}, et=${sec.encryptionType}, connId=${sec.streamConnectionId})")

            Thread({
                while (running.get()) {
                    try {
                        val sock = ss.accept()
                        sock.tcpNoDelay = true
                        sock.keepAlive = true
                        sock.soTimeout = READ_TIMEOUT_MS
                        sock.receiveBufferSize = 512 * 1024
                        val mySeq = connSeq.incrementAndGet()
                        val prevSock = clientSocket
                        clientSocket = sock
                        runCatching { prevSock?.close() }
                        log("$logPrefix ✅ 收到视频流 $streamTypeLabel 连接 #$mySeq: ${sock.inetAddress.hostAddress}:${sock.port}")
                        onClientConnected?.invoke()
                        // 独立线程接收，彻底防止半开旧连接阻塞 accept() 吞掉 iPhone 新建流
                        Thread({ receiveLoop(sock, mySeq) }, "$threadNamePrefix-rx-$mySeq").start()
                    } catch (t: Throwable) {
                        if (running.get()) {
                            log("$logPrefix accept 结束: ${t.message}")
                        }
                    }
                }
            }, "$threadNamePrefix-accept").apply { start() }

            boundPort
        } catch (t: Throwable) {
            running.set(false)
            log("$logPrefix 启动失败: ${t.message}")
            -1
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        connSeq.incrementAndGet()
        lastPacketRxAtMs = 0L
        runCatching { clientSocket?.close() }
        clientSocket = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun receiveLoop(sock: Socket, mySeq: Long) {
        val sec = security ?: VideoStreamSecurity("0")
        val decryptor = AdaptiveFrameDecryptor(sec, log)
        val header = ByteArray(128)
        val headerBb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val skipTrash = ByteArray(4096)
        var frameIdx = 0L
        var configNotified = false
        var consecutiveReadTimeouts = 0

        var disconnectReason = "eof"
        try {
            val ins = sock.getInputStream()
            while (running.get() && connSeq.get() == mySeq && !sock.isClosed) {
                val gotHeader = try {
                    readFullyOrEof(ins, header)
                } catch (_: SocketTimeoutException) {
                    consecutiveReadTimeouts++
                    if (consecutiveReadTimeouts == 1) {
                        log("$logPrefix ⚠️ 视频流 #$mySeq 超过 ${READ_TIMEOUT_MS / 1000}s 未收包，请求补发关键帧")
                        onStreamStalled?.invoke("视频流读超时")
                        continue
                    } else {
                        log("$logPrefix ⚠️ 视频流 #$mySeq 连续 ${consecutiveReadTimeouts} 次读超时，关闭僵死连接等待重连")
                        disconnectReason = "read_timeout"
                        break
                    }
                }
                if (!gotHeader) break
                consecutiveReadTimeouts = 0
                lastPacketRxAtMs = System.currentTimeMillis()

                val payloadSize = headerBb.getInt(0)
                // Screen frame header layout:
                // header[4] is 1-byte uint8 opcode (0=video, 1=avcC/hvcC, 2=keepalive),
                // header[5] is 1-byte smallFlags (0x10 = keyframe/sync frame).
                val opcode = header[4].toInt() and 0xFF
                val smallFlags = header[5].toInt() and 0xFF
                val flags = headerBb.getShort(6).toInt() and 0xFFFF

                if (payloadSize < 0 || payloadSize > 8 * 1024 * 1024) {
                    log("$logPrefix ⚠️ 异常帧头 payloadSize=$payloadSize opcode=$opcode smallFlags=0x${smallFlags.toString(16)} flags=$flags，断开重建")
                    disconnectReason = "invalid_header"
                    break
                }

                when (opcode) {
                    1 -> {
                        // Codec config (`avcC` or `hvcC`) is always sent in plaintext
                        val cfg = ByteArray(payloadSize)
                        readFullyStrict(ins, cfg)
                        // iPhone 建流初期常发 0B 空配置占位包，直接忽略，绝不拿空 csd 重建 VPU 解码器或烧掉首帧请求！
                        if (payloadSize < 7) {
                            log("$logPrefix 忽略空/占位配置帧 (opcode=1, ${payloadSize}B)")
                            continue
                        }
                        val isHevc = CarPlayVideoDecoder.detectIsHevcCodecConfig(cfg)
                        val wFloat = CarPlayVideoDecoder.normalizeDimension(headerBb.getFloat(56), widthHint, 320..4096)
                        val hFloat = CarPlayVideoDecoder.normalizeDimension(headerBb.getFloat(60), heightHint, 240..2160)
                        log("$logPrefix 收到解码配置帧 (opcode=1, ${payloadSize}B, hevc=$isHevc, ${wFloat}×${hFloat})")
                        decoder.configureFromCodecData(cfg, isHevc, wFloat, hFloat)
                        if (!configNotified) {
                            configNotified = true
                            onFirstConfigReceived?.invoke()
                        }
                    }

                    0 -> {
                        val rawPayload = ByteArray(payloadSize)
                        readFullyStrict(ins, rawPayload)
                        val plain = decryptor.decryptVideoFrame(header, rawPayload)
                        if (frameIdx < 5L) {
                            if (frameIdx == 0L) decoder.setCryptoLabel(decryptor.activeModeName)
                            log("$logPrefix 视频帧 #$frameIdx 解密完成 mode=${decryptor.activeModeName}, plain=${plain.size}B, smallFlags=0x${smallFlags.toString(16)}")
                        }
                        frameIdx++
                        // 统一使用严格单调微秒时间戳，避免 32.32 NTP 有符号翻转或非微秒刻度影响 Hantro OMX 解码器
                        val ptsUs = System.nanoTime() / 1000L
                        decoder.submitFrame(plain, ptsUs, headerSmallFlags = smallFlags)
                    }

                    2 -> {
                        // Keepalive / heartbeat packet
                        if (payloadSize > 0) skipFully(ins, payloadSize, skipTrash)
                    }

                    else -> {
                        if (payloadSize > 0) skipFully(ins, payloadSize, skipTrash)
                        if (frameIdx < 5) {
                            log("$logPrefix 忽略辅助帧 opcode=$opcode flags=$flags size=$payloadSize")
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            disconnectReason = "${t.javaClass.simpleName}: ${t.message}"
            if (running.get() && connSeq.get() == mySeq) {
                log("$logPrefix 视频流 #$mySeq 断开: $disconnectReason")
            }
        } finally {
            val stillCurrent = running.get() && connSeq.get() == mySeq
            if (clientSocket === sock) {
                clientSocket = null
            }
            runCatching { sock.close() }
            if (stillCurrent) {
                onClientDisconnected?.invoke(disconnectReason)
            }
        }
    }

    companion object {
        private const val READ_TIMEOUT_MS = 15_000
    }

    private fun readFullyOrEof(ins: InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) {
            val n = ins.read(buf, off, buf.size - off)
            if (n < 0) return false
            off += n
        }
        return true
    }

    private fun readFullyStrict(ins: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = ins.read(buf, off, buf.size - off)
            if (n < 0) throw EOFException("Unexpected EOF in video stream")
            off += n
        }
    }

    private fun skipFully(ins: InputStream, len: Int, trash: ByteArray) {
        var rem = len
        while (rem > 0) {
            val n = ins.read(trash, 0, minOf(rem, trash.size))
            if (n < 0) throw EOFException("Unexpected EOF skipping $rem bytes")
            rem -= n
        }
    }

    /**
     * Multi-mode CarPlay video frame decryptor:
     *  - Plaintext (when et==0 & no keys, or frame is already valid AVCC/Annex-B)
     *  - ChaCha20-Poly1305 AEAD (OEM CarPlay over HAP pair-verify: `DataStream-Salt<connId>` /
     *    `DataStream-Output-Encryption-Key`, AAD = 128B header, 16B Poly1305 tag included at end of payloadSize,
     *    64-bit LE frame counter nonce starting at 0)
     *  - AES-128-CTR continuous stream cipher (`SHA-512("AirPlayStreamKey" + connId + baseKey)[0..16]`)
     */
    private class AdaptiveFrameDecryptor(
        private val sec: VideoStreamSecurity,
        private val log: (String) -> Unit,
    ) {
        private enum class Mode { UNDECIDED, PLAINTEXT, CHACHA_INLINE_TAG, AES_CTR }

        private var mode: Mode = Mode.UNDECIDED
        private var aesCipher: Cipher? = null
        private var chachaKey32: ByteArray? = null
        private var chachaUseAad: Boolean = true
        private var chachaCounter = 0L

        val activeModeName: String
            get() = when (mode) {
                Mode.PLAINTEXT -> "Plaintext"
                Mode.CHACHA_INLINE_TAG -> "ChaCha20-Poly1305"
                Mode.AES_CTR -> "AES-128-CTR"
                Mode.UNDECIDED -> "Auto"
            }

        fun decryptVideoFrame(header128: ByteArray, payload: ByteArray): ByteArray {
            if (mode == Mode.UNDECIDED) {
                chooseModeOnFirstFrame(header128, payload)?.let { return it }
            }
            return when (mode) {
                Mode.PLAINTEXT -> payload
                Mode.CHACHA_INLINE_TAG -> {
                    val key = chachaKey32 ?: return payload
                    if (payload.size <= 16) return ByteArray(0)
                    val nonce = CarPlayCrypto.hapNonceFromCounter(chachaCounter++)
                    CarPlayCrypto.chacha20Poly1305Decrypt(
                        key32 = key,
                        nonce12 = nonce,
                        ciphertextWithTag = payload,
                        aad = if (chachaUseAad) header128 else null,
                    )
                }
                Mode.AES_CTR -> aesCipher?.update(payload) ?: payload
                Mode.UNDECIDED -> payload
            }
        }

        private fun chooseModeOnFirstFrame(header128: ByteArray, payload: ByteArray): ByteArray? {
            // 1. Check if payload is already valid plaintext AVCC/Annex-B (loopback or unencrypted mode)
            if (sec.encryptionType == 0 || CarPlayVideoDecoder.looksLikeValidVideoFrame(payload)) {
                mode = Mode.PLAINTEXT
                log("[VideoCrypto] 锁定模式: 明文视频流 (Plaintext)")
                return payload
            }

            // 2. Try ChaCha20-Poly1305 with inline 16B tag at end of payload (exact Apple CarPlay SDK spec:
            //    chacha20_poly1305_init_64x64 + add_aad(header128) + decrypt(payloadSize - 16) + verify(last 16B))
            if (payload.size > 16) {
                val chachaCandidates = listOfNotNull(
                    sec.sharedSecret32?.let {
                        "DataStream-Output" to CarPlayCrypto.hkdfSha512(
                            it,
                            "DataStream-Salt${sec.streamConnectionId}",
                            "DataStream-Output-Encryption-Key",
                            32,
                        )
                    },
                    sec.setupShk32?.let { "shk" to it },
                    sec.sharedSecret32?.let {
                        "DataStream-Input" to CarPlayCrypto.hkdfSha512(
                            it,
                            "DataStream-Salt${sec.streamConnectionId}",
                            "DataStream-Input-Encryption-Key",
                            32,
                        )
                    },
                    sec.sharedSecret32?.let { "pvSecret" to it },
                )
                val nonce0 = CarPlayCrypto.hapNonceFromCounter(0L)
                for ((label, key32) in chachaCandidates) {
                    for (useAad in listOf(true, false)) {
                        val plain = runCatching {
                            CarPlayCrypto.chacha20Poly1305Decrypt(
                                key32 = key32,
                                nonce12 = nonce0,
                                ciphertextWithTag = payload,
                                aad = if (useAad) header128 else null,
                            )
                        }.getOrNull()
                        if (plain != null) {
                            chachaKey32 = key32
                            chachaUseAad = useAad
                            chachaCounter = 1L
                            mode = Mode.CHACHA_INLINE_TAG
                            log("[VideoCrypto] ✅ 首帧自动命中 ChaCha20-Poly1305 (key=$label, aad=$useAad, plain=${plain.size}B)")
                            return plain
                        }
                    }
                }
            }

            // 3. Try AES-128-CTR candidates (AirPlayStreamKey + connId + baseKey)
            val keySources = listOfNotNull(
                sec.aesKey16?.let { "ekey" to it },
                sec.setupShk32?.copyOf(16)?.let { "shk16" to it },
                sec.setupShk32?.let { "shk32" to it },
                sec.sharedSecret32?.copyOf(16)?.let { "pv16" to it },
                sec.sharedSecret32?.let { "pv32" to it },
            )
            for ((label, baseKey) in keySources) {
                val c = buildAesCtrCipher(sec.streamConnectionId, baseKey)
                val probe = c.update(payload.copyOfRange(0, minOf(payload.size, 32)))
                if (CarPlayVideoDecoder.looksLikeValidVideoFrame(probe)) {
                    val fullCipher = buildAesCtrCipher(sec.streamConnectionId, baseKey)
                    aesCipher = fullCipher
                    mode = Mode.AES_CTR
                    log("[VideoCrypto] ✅ 首帧自动命中 AES-128-CTR (source=$label, connId=${sec.streamConnectionId})")
                    return fullCipher.update(payload)
                }
            }

            log("[VideoCrypto] ⚠️ 未命中已知加密预设，透传原始帧以便诊断 (first8=${payload.take(8).joinToString(" ") { "%02X".format(it) }})")
            mode = Mode.PLAINTEXT
            return payload
        }

        private fun buildAesCtrCipher(connId: String, baseKey: ByteArray): Cipher {
            val kPrefix = "AirPlayStreamKey$connId".toByteArray(StandardCharsets.US_ASCII)
            val ivPrefix = "AirPlayStreamIV$connId".toByteArray(StandardCharsets.US_ASCII)
            val kHash = CarPlayCrypto.sha512(kPrefix, baseKey)
            val ivHash = CarPlayCrypto.sha512(ivPrefix, baseKey)
            val cipher = Cipher.getInstance("AES/CTR/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(kHash.copyOfRange(0, 16), "AES"),
                IvParameterSpec(ivHash.copyOfRange(0, 16)),
            )
            return cipher
        }
    }
}
