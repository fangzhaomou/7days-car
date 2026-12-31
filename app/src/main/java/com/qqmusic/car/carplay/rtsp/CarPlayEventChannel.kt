package com.qqmusic.car.carplay.rtsp

import com.qqmusic.car.carplay.crypto.CarPlayCrypto
import com.qqmusic.car.carplay.crypto.HapEncryptedChannel
import com.qqmusic.car.carplay.protocol.BinaryPlist
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Dual-stack TCP CarPlay reverse Event Channel (`eventPort`, default 7010).
 *
 * iPhone connects into this socket after Phase 1 SETUP.
 * Once connected, the receiver (head unit) sends encrypted HTTP `POST /command` requests
 * (`requestUI`, `changeModes`, `forceKeyFrame`, `hidSendReport`) over `Events-Salt` ChaCha20-Poly1305.
 */
class CarPlayEventChannel(
    private val port: Int = 7010,
    private val log: (String) -> Unit,
    private val onClientConnected: (CarPlayEventChannel) -> Unit = {},
) {
    private val running = AtomicBoolean(false)
    private val connected = AtomicBoolean(false)
    private val connSeq = AtomicLong(0L)
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var clientSocket: Socket? = null
    @Volatile
    private var sharedSecret: ByteArray? = null

    private class QueuedCommand(
        val payload: ByteArray,
        val droppable: Boolean,
    )

    private val sendQueue = LinkedBlockingQueue<QueuedCommand>(256)
    private val cseq = AtomicInteger(1)
    private var hidCount = 0

    val isConnected: Boolean get() = connected.get()

    fun start(sessionSharedSecret: ByteArray?): Int {
        val secretChanged = !sharedSecret.contentEquals(sessionSharedSecret)
        sharedSecret = sessionSharedSecret
        if (secretChanged) {
            // 新会话建立时清空上一会话残留队列，防止旧指令污染新连接
            sendQueue.clear()
        }
        if (running.getAndSet(true)) return serverSocket?.localPort ?: port

        return try {
            val ss = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName("::"), port), 4)
            }
            serverSocket = ss
            val boundPort = ss.localPort
            log("[Event] 反向事件通道已监听 [::]:$boundPort (加密=${sessionSharedSecret != null})")

            Thread({
                while (running.get()) {
                    try {
                        val sock = ss.accept()
                        sock.tcpNoDelay = true
                        sock.keepAlive = true
                        val mySeq = connSeq.incrementAndGet()
                        val prev = clientSocket
                        clientSocket = sock
                        runCatching { prev?.close() }
                        log("[Event] ✅ iPhone 已连入反向事件通道 #$mySeq: ${sock.inetAddress.hostAddress}:${sock.port}")
                        Thread({ handleEventSocket(sock, mySeq) }, "carplay-event-conn-$mySeq").start()
                    } catch (t: Throwable) {
                        if (running.get()) {
                            log("[Event] accept 结束: ${t.message}")
                        }
                    }
                }
            }, "carplay-event-accept").apply { start() }

            boundPort
        } catch (t: Throwable) {
            running.set(false)
            log("[Event] 启动失败: ${t.message}")
            -1
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        connSeq.incrementAndGet()
        connected.set(false)
        sendQueue.clear()
        sendQueue.offer(POISON_PILL)
        runCatching { clientSocket?.close() }
        clientSocket = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    fun sendRequestUi(url: String? = null) {
        val cleanUrl = url?.trim().takeIf { !it.isNullOrEmpty() }
        val payload: Map<String, Any> = if (cleanUrl == null) {
            linkedMapOf("type" to "requestUI")
        } else {
            linkedMapOf(
                "type" to "requestUI",
                "params" to linkedMapOf<String, Any>("url" to cleanUrl),
            )
        }
        enqueueCommand(if (cleanUrl == null) "requestUI" else "requestUI($cleanUrl)", BinaryPlist.encode(payload))
    }

    fun sendForceKeyFrame(displayUuid: String = CarPlayInfoBuilder.MAIN_DISPLAY_UUID) {
        val body = BinaryPlist.encode(
            linkedMapOf(
                "type" to "forceKeyFrame",
                "params" to linkedMapOf<String, Any>(
                    "uuid" to displayUuid,
                ),
            ),
        )
        val tag = if (displayUuid == CarPlayInfoBuilder.ALT_DISPLAY_UUID) "forceKeyFrame(AltScreen)" else "forceKeyFrame"
        enqueueCommand(tag, body)
    }

    /**
     * 停止指定屏幕（如仪表副屏）的 UI 渲染与视频推流（`type = "stopUI"`）。
     */
    fun sendStopUi(displayUuid: String = CarPlayInfoBuilder.ALT_DISPLAY_UUID) {
        val body = BinaryPlist.encode(buildStopUiMap(displayUuid))
        enqueueCommand("stopUI($displayUuid)", body)
    }

    /**
     * 实时向已连接的 iPhone 推送日间/夜间模式切换（`type = "setNightMode"`）。
     */
    fun sendNightMode(nightMode: Boolean) {
        val body = BinaryPlist.encode(buildSetNightModeMap(nightMode))
        enqueueCommand("setNightMode($nightMode)", body)
    }

    /**
     * 实时向已连接的 iPhone 推送 CarPlay 主 UI 外观更新（`type = "uiAppearanceUpdate"`）。
     */
    fun sendUiAppearanceUpdate(
        nightMode: Boolean,
        displayUuid: String = CarPlayInfoBuilder.MAIN_DISPLAY_UUID,
    ) {
        val body = BinaryPlist.encode(
            buildAppearanceUpdateMap(
                commandType = "uiAppearanceUpdate",
                nightMode = nightMode,
                displayUuid = displayUuid,
            ),
        )
        enqueueCommand("uiAppearanceUpdate(dark=$nightMode)", body)
    }

    /**
     * 实时向已连接的 iPhone 推送 CarPlay 地图外观更新（`type = "mapAppearanceUpdate"`）。
     */
    fun sendMapAppearanceUpdate(
        nightMode: Boolean,
        displayUuid: String = CarPlayInfoBuilder.MAIN_DISPLAY_UUID,
    ) {
        val body = BinaryPlist.encode(
            buildAppearanceUpdateMap(
                commandType = "mapAppearanceUpdate",
                nightMode = nightMode,
                displayUuid = displayUuid,
            ),
        )
        enqueueCommand("mapAppearanceUpdate(dark=$nightMode)", body)
    }

    /** 组合同步日夜外观（兼容旧版 `setNightMode` 与 iOS 13+/18/26 独立 UI/地图外观指令，支持按需同步仪表副屏）。 */
    fun syncDayNightAppearance(
        nightMode: Boolean,
        displayUuid: String = CarPlayInfoBuilder.MAIN_DISPLAY_UUID,
        includeAltScreen: Boolean = false,
    ) {
        sendNightMode(nightMode)
        sendUiAppearanceUpdate(nightMode, displayUuid)
        sendMapAppearanceUpdate(nightMode, displayUuid)
        if (includeAltScreen && displayUuid != CarPlayInfoBuilder.ALT_DISPLAY_UUID) {
            sendUiAppearanceUpdate(nightMode, CarPlayInfoBuilder.ALT_DISPLAY_UUID)
            sendMapAppearanceUpdate(nightMode, CarPlayInfoBuilder.ALT_DISPLAY_UUID)
        }
    }

    /**
     * 实时向已连接的 iPhone 下发 `changeModes` 指令切换 MainAudio (resourceID=2) 归属（免重连秒生效）：
     * - `allowCarPlayMedia = true`：发送 `transferType = 2 (Untake)` 交还给 iPhone，放行 CarPlay 媒体音频；
     * - `allowCarPlayMedia = false`：发送 `transferType = 1 (Take)` + `takeConstraint = 500` + `borrowConstraint = 100`
     *   由车机拿回 MainAudio，暂停 iPhone 媒体但始终保留导航/通话借用头枕通道。
     * 通过 CarPlay 反向事件通道 `changeModes`（`resourceID = 2`）切换 MainAudio 归属。
     */
    fun sendChangeMainAudioMode(allowCarPlayMedia: Boolean, reason: String = "UserAction") {
        val payload = buildChangeMainAudioModeMap(allowCarPlayMedia, reason)
        enqueueCommand(
            tag = if (allowCarPlayMedia) "changeModes(MainAudio->iPhone/Untake)" else "changeModes(MainAudio->HeadUnit/Take)",
            plistBody = BinaryPlist.encode(payload),
        )
    }

    /**
     * 当用户主动切回播放车机本机音乐（如 QQ 音乐）时，通知 iPhone 优雅暂停当前 CarPlay 媒体，
     * 同时把 `takeConstraint` 保持为 `Anytime(100)`，保证用户下次再点 CarPlay 放歌即可直接接管响起。
     */
    fun sendYieldMainAudioToHeadUnit(reason: String = "HeadUnitMediaPlayback") {
        val payload = buildChangeMainAudioModeMap(
            allowCarPlayMedia = false,
            reason = reason,
            takeConstraint = CarPlayInfoBuilder.CONSTRAINT_ANYTIME,
        )
        enqueueCommand(
            tag = "changeModes(MainAudio->HeadUnit/YieldAnytime)",
            plistBody = BinaryPlist.encode(payload),
        )
    }

    fun sendHidReport(hidUuid: String, reportBytes: ByteArray, droppable: Boolean = (hidUuid == CarPlayInfoBuilder.TOUCHSCREEN_HID_UUID)) {
        // CarPlay HID report command places "type", "uuid", and "hidReport" at top level (not under "params").
        val body = BinaryPlist.encode(
            linkedMapOf(
                "type" to "hidSendReport",
                "uuid" to hidUuid,
                "hidReport" to reportBytes,
            ),
        )
        hidCount++
        enqueueCommand(
            tag = "hidSendReport",
            plistBody = body,
            quiet = (hidCount > 5 && hidCount % 30 != 0),
            droppable = droppable,
        )
    }

    /**
     * 通过 CarPlay 反向事件通道发送 iAP2-over-Wi-Fi 原始帧（`type = "iAPSendMessage"`）。
     */
    fun sendIapMessage(iapData: ByteArray, tag: String = "iAPSendMessage", quiet: Boolean = false) {
        val body = BinaryPlist.encode(buildIapSendMessageMap(iapData))
        enqueueCommand(tag, body, quiet = quiet, droppable = false)
    }

    private fun enqueueCommand(
        tag: String,
        plistBody: ByteArray,
        quiet: Boolean = false,
        droppable: Boolean = false,
    ) {
        val seq = cseq.getAndIncrement()
        val header = buildString {
            append("POST /command RTSP/1.0\r\n")
            append("CSeq: $seq\r\n")
            append("Content-Type: application/x-apple-binary-plist\r\n")
            append("Content-Length: ${plistBody.size}\r\n")
            append("\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)

        val full = ByteArray(header.size + plistBody.size)
        System.arraycopy(header, 0, full, 0, header.size)
        System.arraycopy(plistBody, 0, full, header.size, plistBody.size)

        val item = QueuedCommand(payload = full, droppable = droppable)
        if (!sendQueue.offer(item)) {
            if (droppable) {
                // 队列拥塞时仅丢弃过时高频触摸点，绝不挤压队列里排队的 iAP2 / 媒体按键释放 / 模式切换关键指令
                return
            }
            val staleTouch = sendQueue.firstOrNull { it.droppable }
            if (staleTouch != null) {
                sendQueue.remove(staleTouch)
            } else {
                sendQueue.poll()
            }
            sendQueue.offer(item)
        }
        if (!quiet) {
            log("[Event] 入队指令 #$seq: $tag (${plistBody.size}B, connected=${connected.get()})")
        }
    }

    private fun handleEventSocket(sock: Socket, mySeq: Long) {
        try {
            val secret = sharedSecret
            val inStream: InputStream
            val outStream: OutputStream
            if (secret != null) {
                // Per Apple AirPlay 2 / CarPlay Events-Salt convention (Receiver perspective):
                // Receiver writes with Events-Write-Encryption-Key, reads with Events-Read-Encryption-Key.
                val writeKey = CarPlayCrypto.hkdfSha512(secret, "Events-Salt", "Events-Write-Encryption-Key", 32)
                val readKey = CarPlayCrypto.hkdfSha512(secret, "Events-Salt", "Events-Read-Encryption-Key", 32)
                val enc = HapEncryptedChannel(sock.getInputStream(), sock.getOutputStream(), readKey, writeKey)
                inStream = enc.inputStream
                outStream = enc.outputStream
            } else {
                inStream = sock.getInputStream()
                outStream = sock.getOutputStream()
            }

            if (connSeq.get() != mySeq) return
            connected.set(true)
            runCatching { onClientConnected(this) }
            val rxAlive = AtomicBoolean(true)

            val writerThread = Thread.currentThread()
            // Reader thread drains iPhone's HTTP 200 OK replies to our /command posts
            val reader = Thread({
                val buf = ByteArray(4096)
                var logged = 0
                try {
                    while (running.get() && connSeq.get() == mySeq && !sock.isClosed) {
                        val n = inStream.read(buf)
                        if (n <= 0) break
                        val preview = String(buf, 0, minOf(n, 80), StandardCharsets.ISO_8859_1)
                            .replace("\r\n", " | ")
                        val isErrorStatus = !preview.contains(" 200 ")
                        if (logged < 6 || isErrorStatus) {
                            log("[Event] RX 响应 (${n}B): $preview")
                            if (logged < 6) logged++
                        }
                    }
                } catch (t: Throwable) {
                    if (running.get() && connSeq.get() == mySeq && !sock.isClosed) {
                        log("[Event] RX 通道断开: ${t.message}")
                    }
                } finally {
                    rxAlive.set(false)
                    if (connSeq.get() == mySeq) {
                        connected.set(false)
                    }
                    // 立即唤醒阻塞在 sendQueue.take() 的写线程，零轮询、零泄漏
                    sendQueue.offer(POISON_PILL)
                    writerThread.interrupt()
                }
            }, "carplay-event-rx-$mySeq").apply { start() }

            // Writer loop：纯阻塞 take() + 毒丸唤醒，空闲期 0Hz CPU 唤醒
            while (running.get() && connSeq.get() == mySeq && rxAlive.get() && !sock.isClosed) {
                val cmd = try {
                    sendQueue.take()
                } catch (_: InterruptedException) {
                    break
                }
                if (cmd === POISON_PILL || cmd.payload.isEmpty()) continue
                outStream.write(cmd.payload)
                outStream.flush()
            }
            reader.interrupt()
        } catch (t: Throwable) {
            if (running.get() && connSeq.get() == mySeq) {
                log("[Event] 事件通道异常: ${t.message}")
            }
        } finally {
            if (connSeq.get() == mySeq) {
                connected.set(false)
            }
            if (clientSocket === sock) {
                clientSocket = null
            }
            runCatching { sock.close() }
        }
    }

    companion object {
        private val POISON_PILL = QueuedCommand(ByteArray(0), droppable = false)

        /** 构造日夜模式切换事件指令体（`setNightMode`）。 */
        fun buildSetNightModeMap(nightMode: Boolean): Map<String, Any> = linkedMapOf(
            "type" to "setNightMode",
            "params" to linkedMapOf<String, Any>(
                "nightMode" to nightMode,
            ),
        )

        /** 构造 UI / 地图外观更新事件指令体（`uiAppearanceUpdate` / `mapAppearanceUpdate`）。 */
        fun buildAppearanceUpdateMap(
            commandType: String,
            nightMode: Boolean,
            displayUuid: String = CarPlayInfoBuilder.MAIN_DISPLAY_UUID,
            appearanceSetting: Int = CarPlayInfoBuilder.APPEARANCE_SETTING_AUTOMATIC,
        ): Map<String, Any> = linkedMapOf(
            "type" to commandType,
            "params" to linkedMapOf<String, Any>(
                "uuid" to displayUuid,
                "appearanceMode" to CarPlayInfoBuilder.appearanceModeFor(nightMode),
                "appearanceSetting" to appearanceSetting,
            ),
        )

        /** 构造指定屏幕停流事件指令体（`stopUI`）。 */
        fun buildStopUiMap(displayUuid: String = CarPlayInfoBuilder.ALT_DISPLAY_UUID): Map<String, Any> = linkedMapOf(
            "type" to "stopUI",
            "params" to linkedMapOf<String, Any>(
                "uuid" to displayUuid,
            ),
        )

        /** 构造 iAP2-over-Wi-Fi 隧道事件封装体（`iAPSendMessage`）。 */
        fun buildIapSendMessageMap(iapData: ByteArray): Map<String, Any> = linkedMapOf(
            "type" to "iAPSendMessage",
            "params" to linkedMapOf<String, Any>(
                "data" to iapData,
            ),
        )

        /** 构造 MainAudio (`resourceID=2`) 模式切换指令体（`changeModes`）。 */
        fun buildChangeMainAudioModeMap(
            allowCarPlayMedia: Boolean,
            reason: String = "UserAction",
            takeConstraint: Int = CarPlayInfoBuilder.CONSTRAINT_USER_INITIATED,
        ): Map<String, Any> {
            val resourceEntry = if (allowCarPlayMedia) {
                linkedMapOf<String, Any>(
                    "resourceID" to 2,
                    "transferType" to 2, // 2 = Untake（车机释放 MainAudio 给 iPhone）
                )
            } else {
                linkedMapOf<String, Any>(
                    "resourceID" to 2,
                    "transferType" to 1, // 1 = Take（车机拿回 MainAudio）
                    "transferPriority" to 100,
                    "takeConstraint" to takeConstraint,
                    "borrowConstraint" to CarPlayInfoBuilder.CONSTRAINT_ANYTIME,
                )
            }
            return linkedMapOf(
                "type" to "changeModes",
                "params" to linkedMapOf<String, Any>(
                    "resources" to listOf(resourceEntry),
                    "reasonStr" to reason,
                ),
            )
        }
    }
}
