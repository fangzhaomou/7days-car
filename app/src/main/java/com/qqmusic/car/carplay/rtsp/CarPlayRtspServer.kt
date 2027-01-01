package com.qqmusic.car.carplay.rtsp

import com.qqmusic.car.carplay.audio.AudioRoutingConfig
import com.qqmusic.car.carplay.audio.AudioStreamSetupRequest
import com.qqmusic.car.carplay.audio.CarPlayAudioFormats
import com.qqmusic.car.carplay.audio.CarPlayAudioStreamManager
import com.qqmusic.car.carplay.crypto.CarPlayCrypto
import com.qqmusic.car.carplay.crypto.HapEncryptedChannel
import com.qqmusic.car.carplay.crypto.HapPairingEngine
import com.qqmusic.car.carplay.crypto.MFiSapEngine
import com.qqmusic.car.carplay.crypto.PairingPeerStore
import com.qqmusic.car.carplay.protocol.BinaryPlist
import com.qqmusic.car.carplay.video.CarPlayVideoDecoder
import com.qqmusic.car.carplay.video.CarPlayVideoStreamServer
import com.qqmusic.car.carplay.video.VideoStreamSecurity
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class RtspHitSummary(
    val totalRequests: Int = 0,
    val infoHits: Int = 0,
    val pairHits: Int = 0,
    val setupHits: Int = 0,
    val encrypted: Boolean = false,
    val lastClient: String? = null,
    val lastRequestLine: String? = null,
)

data class RtspSessionState(
    val controlConnected: Boolean = false,
    val encrypted: Boolean = false,
    val videoStreamReady: Boolean = false,
    val altVideoStreamReady: Boolean = false,
    val peerAddress: String? = null,
)

/**
 * 无线 CarPlay 双栈 RTSP/HTTP 控制面服务器（TCP 7000）：
 * 完整支持 HAP Pair-Setup/Verify + MFi-SAP + /info + SETUP Phase 1/2 (主屏 110 / 仪表副屏 111 / 导航头枕 101 / 媒体通话 100) + RECORD/TEARDOWN，
 * 并向主工程实时上报精确的会话连接与视频就绪状态，确保「确认 CarPlay 连接后再提醒」与断开即时复位。
 */
class CarPlayRtspServer(
    private val port: Int = 7000,
    private val pairingUuid: String,
    private val accessoryEd25519Seed32: ByteArray,
    private val peerStore: PairingPeerStore,
    private val deviceMacProvider: () -> String,
    private val bluetoothMacProvider: () -> String,
    private val displayPresetProvider: () -> DisplayPreset,
    private val nightModeProvider: () -> Boolean = { true },
    private val altScreenEnabledProvider: () -> Boolean = { false },
    private val altScreenInitialUrlProvider: () -> String = { CarPlayInfoBuilder.ALT_DISPLAY_DEFAULT_URL },
    private val audioConfigProvider: () -> AudioRoutingConfig,
    private val videoDecoder: CarPlayVideoDecoder,
    private val altVideoDecoder: CarPlayVideoDecoder? = null,
    private val audioManager: CarPlayAudioStreamManager,
    private val log: (String) -> Unit,
    private val onHitUpdate: (RtspHitSummary) -> Unit,
    private val onSessionStateChanged: (RtspSessionState) -> Unit = {},
    private val onAltVideoStreamStateChanged: (Boolean) -> Unit = {},
    private val onAltVideoDataDisconnected: (String) -> Unit = {},
    private val onEventChannelConnected: () -> Unit = {},
    private val onSessionRecordStarted: (sessionId: Long) -> Unit = {},
    private val onIncomingIapMessage: (sessionId: Long, payload: ByteArray) -> Unit = { _, _ -> },
    private val onDisableBluetoothRequested: (targetMac: String?) -> Unit = {},
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val clientSockets = CopyOnWriteArrayList<Socket>()

    val eventChannel = CarPlayEventChannel(
        port = 7010,
        log = log,
        onClientConnected = { ch ->
            ch.syncDayNightAppearance(
                nightMode = nightModeProvider(),
                includeAltScreen = altScreenEnabledProvider(),
            )
            onEventChannelConnected()
        },
    )
    private val timingServer = NtpTimingServer(port = 7011, log = log)
    val videoServer = CarPlayVideoStreamServer(
        port = 7012,
        decoder = videoDecoder,
        log = log,
        onFirstConfigReceived = {
            Thread({
                Thread.sleep(100)
                if (running.get() && eventChannel.isConnected) {
                    eventChannel.sendForceKeyFrame()
                }
            }, "carplay-init-kf").start()
        },
        onStreamStalled = { reason ->
            if (running.get() && eventChannel.isConnected) {
                log("[RTSP] 收到视频流停滞告警 ($reason)，补发 forceKeyFrame")
                eventChannel.sendForceKeyFrame()
            }
        },
    )
    val altVideoServer: CarPlayVideoStreamServer? = altVideoDecoder?.let { dec ->
        CarPlayVideoStreamServer(
            port = 7013,
            decoder = dec,
            log = log,
            onFirstConfigReceived = {
                Thread({
                    Thread.sleep(120)
                    if (running.get() && eventChannel.isConnected) {
                        eventChannel.sendForceKeyFrame(CarPlayInfoBuilder.ALT_DISPLAY_UUID)
                    }
                }, "carplay-alt-init-kf").start()
            },
            onStreamStalled = { reason ->
                if (running.get() && eventChannel.isConnected) {
                    log("[RTSP] 收到仪表副屏视频流停滞告警 ($reason)，补发 AltScreen forceKeyFrame")
                    eventChannel.sendForceKeyFrame(CarPlayInfoBuilder.ALT_DISPLAY_UUID)
                }
            },
            onClientDisconnected = { reason ->
                if (running.get()) {
                    log("[RTSP] 仪表副屏视频数据连接中断 ($reason)，通知上层及时归还仪表显示权")
                    onAltVideoDataDisconnected(reason)
                }
            },
            streamTypeLabel = "111(仪表)",
            logPrefix = "[ClusterVideoNet]",
            threadNamePrefix = "carplay-alt-video",
        )
    }
    private val keepAliveSockets = CopyOnWriteArrayList<DatagramSocket>()

    private val totalReqs = AtomicInteger(0)
    private val infoHits = AtomicInteger(0)
    private val pairHits = AtomicInteger(0)
    private val setupHits = AtomicInteger(0)
    private val videoStreamStarted = AtomicBoolean(false)
    private val altVideoStreamStarted = AtomicBoolean(false)
    private val sessionSeq = AtomicLong(0L)
    private val activeControlSessionId = AtomicLong(0L)
    private val activeVideoOwnerSessionId = AtomicLong(0L)
    private val activeVideoConnId = AtomicLong(0L)
    private val activeAltVideoOwnerSessionId = AtomicLong(0L)
    private val activeAltVideoConnId = AtomicLong(0L)
    @Volatile
    private var lastKeepAliveRxAtMs: Long = 0L

    // 切换设备时防止刚被切走的旧手机短时间内重新连回抢占画面
    private val cooledPeerIps = java.util.concurrent.ConcurrentHashMap<String, Long>()

    val isRunning: Boolean get() = running.get()

    /** 用户关闭实验性仪表地图功能时由上层调用：同步撤回 RTSP 内部 111 归属并停止副屏监听。 */
    fun forceTeardownAltVideoStream() {
        activeAltVideoOwnerSessionId.set(0L)
        activeAltVideoConnId.set(0L)
        altVideoStreamStarted.set(false)
        altVideoServer?.stop()
    }

    fun clearPeerCooldown() {
        cooledPeerIps.clear()
    }

    /**
     * 仅断开当前活跃的 CarPlay 客户端会话（不关闭 RTSP 7000 监听，供切换设备秒切使用）。
     * @param cooldownPeerIpMs 大于 0 时对该旧客户端 IP 施加短时冷却，防止旧手机 Wi-Fi 立刻重连抢屏。
     */
    fun disconnectActiveClients(cooldownPeerIpMs: Long = 0L) {
        val now = System.currentTimeMillis()
        val activeList = clientSockets.toList()
        for (sock in activeList) {
            val host = runCatching { sock.inetAddress?.hostAddress }.getOrNull()
            if (cooldownPeerIpMs > 0L && !host.isNullOrBlank()) {
                cooledPeerIps[host] = now + cooldownPeerIpMs
                log("[RTSP] 已对旧设备 $host 加入 ${cooldownPeerIpMs / 1000}s 防抢连冷却")
            }
            runCatching { sock.close() }
            clientSockets.remove(sock)
        }
        videoStreamStarted.set(false)
        activeControlSessionId.set(0L)
        activeVideoOwnerSessionId.set(0L)
        val hadAlt = altVideoStreamStarted.getAndSet(false)
        activeAltVideoOwnerSessionId.set(0L)
        lastKeepAliveRxAtMs = 0L
        eventChannel.stop()
        timingServer.stop()
        videoServer.stop()
        altVideoServer?.stop()
        audioManager.stopAll()
        videoDecoder.release()
        altVideoDecoder?.release()
        if (hadAlt) onAltVideoStreamStateChanged(false)
        keepAliveSockets.forEach { runCatching { it.close() } }
        keepAliveSockets.clear()
        onSessionStateChanged(RtspSessionState())
        log("[RTSP] 已断开当前活跃 CarPlay 会话")
    }

    fun start(): Boolean {
        if (running.getAndSet(true)) return true
        return try {
            val ss = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName("::"), port), 16)
            }
            serverSocket = ss
            val p = displayPresetProvider()
            log("[RTSP] 双栈全协议控制面已启动 [::]:$port (HAP+MFi 3.0 + ${p.widthPx}×${p.heightPx})")

            Thread({
                while (running.get()) {
                    try {
                        val sock = ss.accept()
                        val peerHost = runCatching { sock.inetAddress?.hostAddress }.getOrNull()
                        val blockUntil = if (!peerHost.isNullOrBlank()) cooledPeerIps[peerHost] else null
                        if (blockUntil != null && System.currentTimeMillis() < blockUntil) {
                            log("[RTSP] 忽略冷却中旧设备重连请求: $peerHost")
                            runCatching { sock.close() }
                            continue
                        }
                        if (peerHost != null && blockUntil != null) {
                            cooledPeerIps.remove(peerHost)
                        }
                        sock.tcpNoDelay = true
                        sock.keepAlive = true
                        clientSockets.add(sock)
                        val remote = "${sock.inetAddress.hostAddress}:${sock.port}"
                        log("[RTSP] >>> 收到新 TCP 连接！来源: $remote <<<")
                        Thread({ handleClient(sock, remote) }, "rtsp-client-${sock.port}").start()
                    } catch (t: Throwable) {
                        if (running.get()) log("[RTSP] accept 结束: ${t.message}")
                    }
                }
            }, "carplay-rtsp-accept").apply { start() }
            true
        } catch (t: Throwable) {
            running.set(false)
            log("[RTSP] 启动失败 port=$port: ${t.message}")
            false
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        videoStreamStarted.set(false)
        activeControlSessionId.set(0L)
        activeVideoOwnerSessionId.set(0L)
        val hadAlt = altVideoStreamStarted.getAndSet(false)
        activeAltVideoOwnerSessionId.set(0L)
        lastKeepAliveRxAtMs = 0L
        eventChannel.stop()
        timingServer.stop()
        videoServer.stop()
        altVideoServer?.stop()
        audioManager.stopAll()
        altVideoDecoder?.release()
        if (hadAlt) onAltVideoStreamStateChanged(false)
        keepAliveSockets.forEach { runCatching { it.close() } }
        keepAliveSockets.clear()
        runCatching { serverSocket?.close() }
        serverSocket = null
        clientSockets.forEach { runCatching { it.close() } }
        clientSockets.clear()
        cooledPeerIps.clear()
        onSessionStateChanged(RtspSessionState())
        log("[RTSP] 控制面与所有媒体通道已停止")
    }

    private fun handleClient(sock: Socket, remote: String) {
        val mySessionId = sessionSeq.incrementAndGet()
        val accId = deviceMacProvider().uppercase()
        val pairing = HapPairingEngine(
            accessoryId = accId,
            accessoryEd25519Seed32 = accessoryEd25519Seed32,
            peerStore = peerStore,
            log = log,
        )
        val mfiSap = MFiSapEngine(log = log)

        var input: InputStream = sock.getInputStream()
        var output: OutputStream = sock.getOutputStream()
        var sessionSharedSecret: ByteArray? = null
        var setupShk: ByteArray? = null
        var setupEkey: ByteArray? = null
        var setupEt = 0
        var isEncrypted = false
        var thisClientStartedVideo = false
        var thisClientStartedAltVideo = false
        var iapRxCount = 0

        onSessionStateChanged(
            RtspSessionState(
                controlConnected = true,
                encrypted = false,
                videoStreamReady = false,
                peerAddress = remote,
            ),
        )

        try {
            sock.soTimeout = 60_000
            var consecutiveIdleTimeouts = 0

            while (running.get() && !sock.isClosed) {
                val req = try {
                    readHttpOrRtspRequest(input)
                } catch (_: SocketTimeoutException) {
                    val videoAlive = videoServer.isRecentlyActive(20_000L) ||
                        (altVideoServer?.isRecentlyActive(20_000L) == true)
                    val udpKaAlive = lastKeepAliveRxAtMs > 0L && (System.currentTimeMillis() - lastKeepAliveRxAtMs) < 30_000L
                    if (videoAlive || udpKaAlive) {
                        consecutiveIdleTimeouts = 0
                        continue
                    }
                    consecutiveIdleTimeouts++
                    if (consecutiveIdleTimeouts < 2) {
                        log("[RTSP] 会话 #$mySessionId 控制面空闲 60s（视频流/保活未活跃），继续观察一次")
                        continue
                    }
                    log("[RTSP] 会话 #$mySessionId ($remote) 控制面与媒体通道均失活超 120s，关闭释放")
                    break
                } ?: break
                consecutiveIdleTimeouts = 0
                val parts = req.requestLine.split(' ')
                val method = parts.getOrNull(0)?.uppercase() ?: ""
                val path = parts.getOrNull(1) ?: "/"
                val proto = parts.getOrNull(2)?.takeIf { it.startsWith("RTSP/") || it.startsWith("HTTP/") } ?: "RTSP/1.0"
                val cseq = req.headers["cseq"] ?: "1"

                val total = totalReqs.incrementAndGet()
                val isInfo = path.contains("/info", ignoreCase = true)
                val isPair = path.contains("/pair-", ignoreCase = true) || path.contains("/auth-setup", ignoreCase = true)
                val isSetup = method == "SETUP"

                if (isInfo) infoHits.incrementAndGet()
                if (isPair) pairHits.incrementAndGet()
                if (isSetup) setupHits.incrementAndGet()

                val isFeedback = path.contains("/feedback", ignoreCase = true)
                if (!isFeedback || total <= 10 || total % 15 == 0) {
                    log("[RTSP] RX #$total [$remote]${if (isEncrypted) " [ENC]" else ""}: $method $path | CSeq=$cseq | Body=${req.body.size}B")
                }

                onHitUpdate(
                    RtspHitSummary(
                        totalRequests = total,
                        infoHits = infoHits.get(),
                        pairHits = pairHits.get(),
                        setupHits = setupHits.get(),
                        encrypted = isEncrypted,
                        lastClient = remote,
                        lastRequestLine = "$method $path",
                    ),
                )

                when {
                    path.equals("/pair-setup", ignoreCase = true) -> {
                        val res = pairing.handlePairSetup(req.body)
                        writeResponse(output, proto, 200, "OK", cseq, "application/octet-stream", res.responseTlv)
                        if (res.upgradeToEncryptedControl && res.sharedSecret != null) {
                            sessionSharedSecret = res.sharedSecret
                            val ch = upgradeControlChannel(sock, res.sharedSecret)
                            input = ch.inputStream
                            output = ch.outputStream
                            isEncrypted = true
                            activeControlSessionId.set(mySessionId)
                            onSessionStateChanged(
                                RtspSessionState(
                                    controlConnected = true,
                                    encrypted = true,
                                    videoStreamReady = thisClientStartedVideo,
                                    peerAddress = remote,
                                ),
                            )
                        }
                    }

                    path.equals("/pair-verify", ignoreCase = true) -> {
                        val res = pairing.handlePairVerify(req.body)
                        writeResponse(output, proto, 200, "OK", cseq, "application/octet-stream", res.responseTlv)
                        if (res.upgradeToEncryptedControl && res.sharedSecret != null) {
                            sessionSharedSecret = res.sharedSecret
                            val ch = upgradeControlChannel(sock, res.sharedSecret)
                            input = ch.inputStream
                            output = ch.outputStream
                            isEncrypted = true
                            activeControlSessionId.set(mySessionId)
                            onSessionStateChanged(
                                RtspSessionState(
                                    controlConnected = true,
                                    encrypted = true,
                                    videoStreamReady = thisClientStartedVideo,
                                    peerAddress = remote,
                                ),
                            )
                            log("[RTSP] ✅ 控制通道已无缝切换至 ChaCha20-Poly1305 加密流")
                        }
                    }

                    path.equals("/auth-setup", ignoreCase = true) -> {
                        val resp = mfiSap.exchange(req.body)
                        if (resp != null) {
                            writeResponse(output, proto, 200, "OK", cseq, "application/octet-stream", resp)
                        } else {
                            writeResponse(output, proto, 500, "Internal Server Error", cseq, null, ByteArray(0))
                        }
                    }

                    isInfo -> {
                        val preset = displayPresetProvider()
                        val btMac = bluetoothMacProvider()
                        val audioCfg = audioConfigProvider()
                        val opusEncReady = audioManager.isOpusEncoderSupported
                        val altEnabled = altScreenEnabledProvider() && altVideoServer != null
                        val altUrl = altScreenInitialUrlProvider()
                        val plist = CarPlayInfoBuilder.buildInfoPlist(
                            preset = preset,
                            deviceMac = deviceMacProvider(),
                            bluetoothMac = btMac,
                            pairingUuid = pairingUuid,
                            ed25519PubKey32 = pairing.accessoryEd25519PublicKey,
                            nightMode = nightModeProvider(),
                            keepHeadUnitMainAudio = audioCfg.keepHeadUnitMainAudio,
                            opusUplinkSupported = opusEncReady,
                            altScreenEnabled = altEnabled,
                            altScreenInitialUrl = altUrl,
                        )
                        log(
                            "[RTSP] ✅ TX /info bplist (${plist.size}B, ${preset.widthPx}×${preset.heightPx}, " +
                                "MainAudio=${if (audioCfg.keepHeadUnitMainAudio) "车机优先" else "允许CP媒体"}, " +
                                "opusMicEnc=$opusEncReady, altScreen=$altEnabled)",
                        )
                        writeResponse(output, proto, 200, "OK", cseq, "application/x-apple-binary-plist", plist)
                    }

                    method == "SETUP" -> {
                        val dict = BinaryPlist.decodeDict(req.body)
                        log("[RTSP] SETUP keys=${dict?.keys} timingPort=${dict?.get("timingPort")} features=${dict?.get("features")}")
                        val respDict = LinkedHashMap<String, Any>()

                        (dict?.get("shk") as? ByteArray)?.let {
                            setupShk = it
                            log("[RTSP] SETUP 收到 shk (${it.size}B)")
                        }
                        (dict?.get("ekey") as? ByteArray)?.let { rawEkey ->
                            val dec = if (rawEkey.size == 16) mfiSap.decryptWithSessionCipher(rawEkey) else null
                            setupEkey = dec ?: rawEkey
                            log("[RTSP] SETUP 收到 ekey (${rawEkey.size}B, mfiSapDec=${dec != null})")
                        }
                        (dict?.get("et") as? Number)?.let {
                            setupEt = it.toInt()
                            log("[RTSP] SETUP encryptionType et=$setupEt")
                        }

                        @Suppress("UNCHECKED_CAST")
                        val streams = dict?.get("streams") as? List<Map<String, Any?>>
                        if (streams == null) {
                            val evPort = eventChannel.start(sessionSharedSecret)
                            val peerTimingPort = (dict?.get("timingPort") as? Number)?.toInt() ?: 0
                            val tmPort = timingServer.start(sock.inetAddress, peerTimingPort)
                            val keepAliveLowPower = (dict?.get("keepAliveLowPower") as? Boolean) == true ||
                                ((dict?.get("keepAliveLowPower") as? Number)?.toInt() ?: 0) != 0
                            if (evPort > 0) respDict["eventPort"] = evPort
                            if (tmPort > 0) respDict["timingPort"] = tmPort
                            if (keepAliveLowPower) {
                                val kaPort = openKeepAliveUdp()
                                respDict["keepAlivePort"] = kaPort
                            }
                            log("[RTSP] ✅ SETUP Phase 1 回复 eventPort=$evPort timingPort=$tmPort keepAlivePort=${respDict["keepAlivePort"]}")
                        } else {
                            val preset = displayPresetProvider()
                            val respStreams = ArrayList<Map<String, Any>>()
                            for (st in streams) {
                                val stType = (st["type"] as? Number)?.toInt() ?: continue
                                val connIdRaw = (st["streamConnectionID"] as? Number)?.toLong() ?: 0L
                                val connId = connIdRaw.toULong().toString()
                                val stShk = (st["shk"] as? ByteArray) ?: setupShk
                                log("[RTSP] SETUP stream type=$stType connId=$connId shk=${stShk?.size ?: 0}B")

                                if (stType == 110) {
                                    val sec = VideoStreamSecurity(
                                        streamConnectionId = connId,
                                        sharedSecret32 = sessionSharedSecret,
                                        setupShk32 = stShk,
                                        aesKey16 = setupEkey,
                                        encryptionType = if (setupEt != 0) setupEt else if (stShk != null || sessionSharedSecret != null) 4 else 0,
                                    )
                                    val dataPort = videoServer.start(sec, preset.widthPx, preset.heightPx)
                                    activeVideoOwnerSessionId.set(mySessionId)
                                    activeVideoConnId.set(connIdRaw)
                                    videoStreamStarted.set(true)
                                    thisClientStartedVideo = true
                                    onSessionStateChanged(
                                        RtspSessionState(
                                            controlConnected = true,
                                            encrypted = isEncrypted,
                                            videoStreamReady = true,
                                            altVideoStreamReady = thisClientStartedAltVideo && altVideoStreamStarted.get(),
                                            peerAddress = remote,
                                        ),
                                    )
                                    respStreams.add(
                                        linkedMapOf(
                                            "type" to 110,
                                            "dataPort" to dataPort,
                                        ),
                                    )
                                    log("[RTSP] ✅ 已为视频流 110 分配 dataPort=$dataPort (${preset.widthPx}×${preset.heightPx})")
                                } else if (stType == 111) {
                                    // 111 副屏独立分支：关闭、无解码器或绑口失败均直接忽略，绝不落入 UDP 保活兜底分支！
                                    if (altVideoServer != null && altScreenEnabledProvider()) {
                                        val sec = VideoStreamSecurity(
                                            streamConnectionId = connId,
                                            sharedSecret32 = sessionSharedSecret,
                                            setupShk32 = stShk,
                                            aesKey16 = setupEkey,
                                            encryptionType = if (setupEt != 0) setupEt else if (stShk != null || sessionSharedSecret != null) 4 else 0,
                                        )
                                        val altPort = altVideoServer.start(
                                            sec,
                                            CarPlayInfoBuilder.ALT_DISPLAY_WIDTH_PX,
                                            CarPlayInfoBuilder.ALT_DISPLAY_HEIGHT_PX,
                                        )
                                        if (altPort > 0) {
                                            activeAltVideoOwnerSessionId.set(mySessionId)
                                            activeAltVideoConnId.set(connIdRaw)
                                            altVideoStreamStarted.set(true)
                                            thisClientStartedAltVideo = true
                                            onSessionStateChanged(
                                                RtspSessionState(
                                                    controlConnected = true,
                                                    encrypted = isEncrypted,
                                                    videoStreamReady = thisClientStartedVideo,
                                                    altVideoStreamReady = true,
                                                    peerAddress = remote,
                                                ),
                                            )
                                            onAltVideoStreamStateChanged(true)
                                            respStreams.add(
                                                linkedMapOf(
                                                    "type" to 111,
                                                    "dataPort" to altPort,
                                                ),
                                            )
                                            log(
                                                "[RTSP] ✅ 已为仪表副屏视频流 111 (AltScreen) 分配 dataPort=$altPort " +
                                                    "(${CarPlayInfoBuilder.ALT_DISPLAY_WIDTH_PX}×${CarPlayInfoBuilder.ALT_DISPLAY_HEIGHT_PX})",
                                            )
                                        } else {
                                            log("[RTSP] ⚠️ 仪表副屏视频流 111 端口绑定失败，已跳过")
                                        }
                                    } else {
                                        log("[RTSP] 忽略仪表副屏视频流 111 SETUP（实验功能未开启或副屏服务未启用）")
                                    }
                                } else if (stType == 100 || stType == 101 || stType == 102) {
                                    val audioType = st["audioType"]?.toString() ?: "default"
                                    val rawAudioFormat = (st["audioFormat"] as? Number)?.toLong()
                                    val ct = (st["ct"] as? Number)?.toInt()
                                    val sr = (st["sr"] as? Number)?.toInt()
                                    val ch = (st["ch"] as? Number)?.toInt()
                                    val audioFormatMask = CarPlayAudioFormats.resolveFormatMask(
                                        explicitFormatMask = rawAudioFormat,
                                        compressionType = ct,
                                        sampleRate = sr,
                                        channels = ch,
                                    )
                                    val peerDataPort = (st["dataPort"] as? Number)?.toInt() ?: 0
                                    val spf = (st["spf"] as? Number)?.toInt() ?: 0
                                    log(
                                        "[RTSP] SETUP 音频流 type=$stType audioType=$audioType " +
                                            "fmt=0x${audioFormatMask.toString(16)} spf=$spf ct=${ct ?: 0} peerPort=$peerDataPort",
                                    )
                                    val audioShk = st["shk"] as? ByteArray
                                    val alloc = audioManager.setupStream(
                                        AudioStreamSetupRequest(
                                            streamType = stType,
                                            audioType = audioType,
                                            audioFormatMask = audioFormatMask,
                                            streamConnectionIdRaw = connIdRaw,
                                            streamConnectionIdUnsigned = connId,
                                            peerAddress = sock.inetAddress,
                                            peerDataPort = peerDataPort,
                                            samplesPerFrame = spf,
                                            sessionSharedSecret32 = sessionSharedSecret,
                                            explicitShk32 = audioShk,
                                            ownerSessionId = mySessionId,
                                        ),
                                    )
                                    val entry = linkedMapOf<String, Any>(
                                        "type" to stType,
                                        "dataPort" to alloc.dataPort,
                                        "streamConnectionID" to connIdRaw,
                                    )
                                    alloc.controlPort?.let { entry["controlPort"] = it }
                                    respStreams.add(entry)
                                    log(
                                        "[RTSP] ✅ 音频流应答 type=$stType dataPort=${alloc.dataPort} " +
                                            "controlPort=${alloc.controlPort ?: "-"}",
                                    )
                                } else {
                                    val sinkPort = openKeepAliveUdp()
                                    respStreams.add(
                                        linkedMapOf(
                                            "type" to stType,
                                            "dataPort" to sinkPort,
                                            "streamConnectionID" to connIdRaw,
                                        ),
                                    )
                                }
                            }
                            respDict["streams"] = respStreams
                        }

                        val respPlist = BinaryPlist.encode(respDict)
                        writeResponse(output, proto, 200, "OK", cseq, "application/x-apple-binary-plist", respPlist)
                    }

                    method == "RECORD" -> {
                        writeResponse(output, proto, 200, "OK", cseq, null, ByteArray(0))
                        log("[RTSP] ✅ RECORD 已应答 (会话 #$mySessionId，等待 iPhone 发起视频/音频流)")
                        if (sessionSeq.get() == mySessionId) {
                            activeControlSessionId.set(mySessionId)
                            runCatching { onSessionRecordStarted(mySessionId) }
                        }
                        Thread({
                            Thread.sleep(350)
                            if (running.get() &&
                                sessionSeq.get() == mySessionId &&
                                !thisClientStartedVideo &&
                                activeVideoOwnerSessionId.get() != mySessionId
                            ) {
                                eventChannel.sendRequestUi()
                            }
                        }, "carplay-request-ui-$mySessionId").start()
                    }

                    isFeedback -> {
                        val emptyPlist = BinaryPlist.encode(linkedMapOf<String, Any>())
                        writeResponse(output, proto, 200, "OK", cseq, "application/x-apple-binary-plist", emptyPlist)
                    }

                    path.equals("/command", ignoreCase = true) || path.endsWith("/command", ignoreCase = true) -> {
                        val cmdDict = BinaryPlist.decodeDict(req.body)
                        val cmdType = cmdDict?.get("type")?.toString()
                        @Suppress("UNCHECKED_CAST")
                        val cmdParams = cmdDict?.get("params") as? Map<String, Any?>
                        when (cmdType) {
                            "modesChanged" -> {
                                log("[RTSP] 收到 iPhone modesChanged: ${formatModesChangedSummary(cmdParams)}")
                            }
                            "duckAudio" -> {
                                val dur = cmdParams?.get("durationMs")
                                val lvl = cmdParams?.get("duckLevel")
                                log("[Audio] 收到 iPhone duckAudio (dur=${dur}ms, level=$lvl, 策略=${audioConfigProvider().musicPolicy.shortLabel})")
                            }
                            "unduckAudio" -> {
                                val dur = cmdParams?.get("durationMs")
                                log("[Audio] 收到 iPhone unduckAudio (dur=${dur}ms)")
                                audioManager.onPeerUnduckAudio()
                            }
                            "disableBluetooth" -> {
                                val devId = (cmdParams?.get("deviceID") as? String)
                                    ?: (cmdDict?.get("deviceID") as? String)
                                log(
                                    "[RTSP] 收到 iPhone disableBluetooth (deviceID=${devId ?: "当前设备"})，" +
                                        "准备断开该设备经典蓝牙 HFP/A2DP 音频链路以释放通话与麦克风",
                                )
                                onDisableBluetoothRequested(devId)
                            }
                            "iAPSendMessage" -> {
                                val iapBytes = (cmdParams?.get("data") as? ByteArray)
                                    ?: (cmdDict?.get("data") as? ByteArray)
                                if (iapBytes != null && iapBytes.isNotEmpty()) {
                                    val ownerSession = activeControlSessionId.get()
                                    if (ownerSession != 0L && ownerSession != mySessionId) {
                                        log("[RTSP] 忽略已过期旧会话 #$mySessionId 的 iAPSendMessage (当前会话 #$ownerSession)")
                                    } else {
                                        iapRxCount++
                                        if (iapRxCount <= 8) {
                                            val headHex = iapBytes.take(4).joinToString(" ") {
                                                (it.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0')
                                            }
                                            log("[RTSP] RX iAPSendMessage #$iapRxCount (${iapBytes.size}B, head=$headHex)")
                                        }
                                        onIncomingIapMessage(mySessionId, iapBytes)
                                    }
                                }
                            }
                            else -> {
                                log("[RTSP] 收到 iPhone /command: type=$cmdType params=${cmdParams?.keys}")
                            }
                        }
                        val emptyPlist = BinaryPlist.encode(linkedMapOf<String, Any>())
                        writeResponse(output, proto, 200, "OK", cseq, "application/x-apple-binary-plist", emptyPlist)
                    }

                    method == "FLUSH" -> {
                        audioManager.flushAll()
                        writeResponse(output, proto, 200, "OK", cseq, null, ByteArray(0))
                    }

                    method == "TEARDOWN" -> {
                        val tdDict = BinaryPlist.decodeDict(req.body)
                        @Suppress("UNCHECKED_CAST")
                        val tdStreams = tdDict?.get("streams") as? List<Map<String, Any?>>
                        log("[RTSP] 收到 TEARDOWN streams=${tdStreams?.map { it["type"] }}")
                        writeResponse(output, proto, 200, "OK", cseq, null, ByteArray(0))
                        if (tdStreams != null) {
                            for (st in tdStreams) {
                                val t = (st["type"] as? Number)?.toInt() ?: continue
                                val tdConnId = (st["streamConnectionID"] as? Number)?.toLong()
                                if (t == 100 || t == 101 || t == 102) {
                                    audioManager.teardownStream(
                                        streamType = t,
                                        ownerSessionId = mySessionId,
                                        streamConnectionIdRaw = tdConnId,
                                    )
                                } else if (t == 110) {
                                    val curConn = activeVideoConnId.get()
                                    val connMatches = tdConnId == null || curConn == 0L || tdConnId == curConn
                                    if (connMatches && activeVideoOwnerSessionId.compareAndSet(mySessionId, 0L)) {
                                        activeVideoConnId.set(0L)
                                        videoStreamStarted.set(false)
                                        videoServer.stop()
                                        videoDecoder.release()
                                        thisClientStartedVideo = false
                                        if (sessionSeq.get() == mySessionId) {
                                            onSessionStateChanged(
                                                RtspSessionState(
                                                    controlConnected = true,
                                                    encrypted = isEncrypted,
                                                    videoStreamReady = false,
                                                    altVideoStreamReady = thisClientStartedAltVideo && altVideoStreamStarted.get(),
                                                    peerAddress = remote,
                                                ),
                                            )
                                        }
                                    } else if (!connMatches) {
                                        log("[RTSP] 忽略旧主屏视频流 110 TEARDOWN (tdConnId=$tdConnId != cur=$curConn)")
                                    }
                                } else if (t == 111) {
                                    val curAltConn = activeAltVideoConnId.get()
                                    val connMatches = tdConnId == null || curAltConn == 0L || tdConnId == curAltConn
                                    if (connMatches && activeAltVideoOwnerSessionId.compareAndSet(mySessionId, 0L)) {
                                        activeAltVideoConnId.set(0L)
                                        altVideoStreamStarted.set(false)
                                        altVideoServer?.stop()
                                        altVideoDecoder?.release()
                                        thisClientStartedAltVideo = false
                                        onAltVideoStreamStateChanged(false)
                                        if (sessionSeq.get() == mySessionId) {
                                            onSessionStateChanged(
                                                RtspSessionState(
                                                    controlConnected = true,
                                                    encrypted = isEncrypted,
                                                    videoStreamReady = thisClientStartedVideo,
                                                    altVideoStreamReady = false,
                                                    peerAddress = remote,
                                                ),
                                            )
                                        }
                                    } else if (!connMatches) {
                                        log("[RTSP] 忽略旧副屏视频流 111 TEARDOWN (tdConnId=$tdConnId != cur=$curAltConn)")
                                    }
                                }
                            }
                        } else {
                            audioManager.stopBySession(mySessionId)
                            break
                        }
                    }

                    method == "OPTIONS" -> {
                        val resp = buildString {
                            append("$proto 200 OK\r\n")
                            append("CSeq: $cseq\r\n")
                            append("Public: ANNOUNCE, SETUP, RECORD, PAUSE, FLUSH, TEARDOWN, OPTIONS, GET_PARAMETER, SET_PARAMETER, POST, GET\r\n")
                            append("Server: AirTunes/475.8.2\r\n")
                            append("Content-Length: 0\r\n\r\n")
                        }
                        output.write(resp.toByteArray(StandardCharsets.US_ASCII))
                        output.flush()
                    }

                    else -> {
                        writeResponse(output, proto, 200, "OK", cseq, null, ByteArray(0))
                    }
                }
            }
        } catch (_: SocketTimeoutException) {
            log("[RTSP] 客户端 #$mySessionId ($remote) 空闲超时关闭")
        } catch (t: Throwable) {
            if (running.get()) {
                log("[RTSP] 客户端 #$mySessionId ($remote) 结束: ${t.message}")
            }
        } finally {
            clientSockets.remove(sock)
            runCatching { sock.close() }
            // 仅当本会话仍是当前视频流归属者时才回收视频服务器与解码器；音频流严格按归属会话精准回收
            audioManager.stopBySession(mySessionId)
            if (thisClientStartedVideo && activeVideoOwnerSessionId.compareAndSet(mySessionId, 0L)) {
                activeVideoConnId.set(0L)
                videoStreamStarted.set(false)
                videoServer.stop()
                videoDecoder.release()
            } else if (thisClientStartedVideo) {
                log("[RTSP] 旧会话 #$mySessionId 退出时已有新会话接管视频流，跳过视频回收")
            }
            if (thisClientStartedAltVideo && activeAltVideoOwnerSessionId.compareAndSet(mySessionId, 0L)) {
                activeAltVideoConnId.set(0L)
                altVideoStreamStarted.set(false)
                altVideoServer?.stop()
                altVideoDecoder?.release()
                onAltVideoStreamStateChanged(false)
            }
            if (clientSockets.isEmpty()) {
                eventChannel.stop()
                timingServer.stop()
                keepAliveSockets.forEach { runCatching { it.close() } }
                keepAliveSockets.clear()
                onSessionStateChanged(RtspSessionState())
            }
        }
    }

    private fun upgradeControlChannel(sock: Socket, sharedSecret: ByteArray): HapEncryptedChannel {
        val decryptKey = CarPlayCrypto.hkdfSha512(sharedSecret, "Control-Salt", "Control-Write-Encryption-Key", 32)
        val encryptKey = CarPlayCrypto.hkdfSha512(sharedSecret, "Control-Salt", "Control-Read-Encryption-Key", 32)
        return HapEncryptedChannel(sock.getInputStream(), sock.getOutputStream(), decryptKey, encryptKey)
    }

    private fun openKeepAliveUdp(): Int {
        return try {
            val ds = DatagramSocket(0, InetAddress.getByName("::"))
            keepAliveSockets.add(ds)
            Thread({
                val buf = ByteArray(2048)
                val pkt = DatagramPacket(buf, buf.size)
                while (running.get() && !ds.isClosed) {
                    try {
                        pkt.length = buf.size
                        ds.receive(pkt)
                        lastKeepAliveRxAtMs = System.currentTimeMillis()
                    } catch (_: Throwable) {
                        break
                    }
                }
            }, "carplay-keepalive-${ds.localPort}").start()
            ds.localPort
        } catch (_: Throwable) {
            7020
        }
    }

    private fun writeResponse(
        output: OutputStream,
        proto: String,
        code: Int,
        reason: String,
        cseq: String,
        contentType: String?,
        body: ByteArray,
    ) {
        val hdr = buildString {
            append("$proto $code $reason\r\n")
            append("CSeq: $cseq\r\n")
            append("Server: AirTunes/475.8.2\r\n")
            if (contentType != null) {
                append("Content-Type: $contentType\r\n")
            }
            append("Content-Length: ${body.size}\r\n")
            append("\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        output.write(hdr)
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    private data class RawRequest(
        val requestLine: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    )

    private fun readHttpOrRtspRequest(input: InputStream): RawRequest? {
        val headerBytes = ByteArrayOutputStream()
        var state = 0
        while (headerBytes.size() < 32 * 1024) {
            val b = input.read()
            if (b == -1) return null
            headerBytes.write(b)
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) 4 else if (b == '\r'.code) 1 else 0
                else -> 0
            }
            if (state == 4) break
        }
        if (state != 4) return null

        val text = headerBytes.toString(StandardCharsets.ISO_8859_1.name())
        val lines = text.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val reqLine = lines[0]
        val headers = LinkedHashMap<String, String>()
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                headers[lines[i].substring(0, idx).trim().lowercase()] = lines[i].substring(idx + 1).trim()
            }
        }
        val contentLen = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 512 * 1024) ?: 0
        val body = ByteArray(contentLen)
        var read = 0
        while (read < contentLen) {
            val n = input.read(body, read, contentLen - read)
            if (n <= 0) break
            read += n
        }
        return RawRequest(reqLine, headers, if (read == contentLen) body else body.copyOf(read))
    }

    private fun formatModesChangedSummary(params: Map<String, Any?>?): String {
        if (params == null) return "empty"
        fun entityName(v: Any?): String = when ((v as? Number)?.toInt()) {
            1 -> "iPhone"
            2 -> "车机"
            0 -> "无"
            else -> v?.toString() ?: "-"
        }
        @Suppress("UNCHECKED_CAST")
        val resources = (params["resources"] as? List<Map<String, Any?>>).orEmpty().map { r ->
            val id = when ((r["resourceID"] as? Number)?.toInt()) {
                1 -> "Screen"
                2 -> "MainAudio"
                else -> "Res#${r["resourceID"]}"
            }
            val cur = entityName(r["entity"])
            val perm = r["permanentEntity"]?.let { "/perm=${entityName(it)}" }.orEmpty()
            "$id=$cur$perm"
        }
        @Suppress("UNCHECKED_CAST")
        val appStates = (params["appStates"] as? List<Map<String, Any?>>).orEmpty().map { a ->
            val id = when ((a["appStateID"] as? Number)?.toInt()) {
                1 -> "Speech(${a["speechMode"] ?: "-"})"
                2 -> "Phone"
                3 -> "TurnByTurn"
                else -> "App#${a["appStateID"]}"
            }
            "$id=${entityName(a["entity"])}"
        }
        return "resources=[${resources.joinToString(", ")}] appStates=[${appStates.joinToString(", ")}]"
    }
}
