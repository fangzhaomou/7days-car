package com.qqmusic.car.carplay.iap2

import com.qqmusic.car.carplay.audio.CarPlayNowPlayingDelta
import com.qqmusic.car.carplay.mfi.MfiCoprocessor
import com.qqmusic.car.carplay.navi.CarPlayLaneGuidanceUpdate
import com.qqmusic.car.carplay.navi.CarPlayManeuverUpdate
import com.qqmusic.car.carplay.navi.CarPlayRouteGuidanceUpdate
import java.io.ByteArrayOutputStream
import java.util.LinkedHashMap

/**
 * MFi 3.0 硬件认证凭据提供者接口（默认直连领克主板正版协处理器 [MfiCoprocessor]，单测可注入桩实现）。
 */
interface Iap2MfiProvider {
    fun readCertificate(): ByteArray?
    fun readCertSerial(): ByteArray?
    fun signChallenge(challenge: ByteArray): ByteArray?
}

object HardwareIap2MfiProvider : Iap2MfiProvider {
    override fun readCertificate(): ByteArray? = MfiCoprocessor.readCertificate()
    override fun readCertSerial(): ByteArray? = MfiCoprocessor.readCertSerial()
    override fun signChallenge(challenge: ByteArray): ByteArray? = MfiCoprocessor.signChallenge(challenge)
}

/**
 * 无线 CarPlay 内嵌 iAP2-over-Wi-Fi 隧道会话（严格独立于蓝牙 [Iap2BluetoothEngine]，零影响原蓝牙移交）：
 * - 传输层通过 CarPlay 反向事件通道 `POST /command (type="iAPSendMessage")` 发送、
 *   通过 RTSP 控制面 `POST /command (type="iAPSendMessage")` 接收；
 * - Link SYN 声明双会话：Session 1 (Control v2) + Session 2 (FileTransfer v2，兼容 v1/v2 Setup 头)；
 * - 严格兼容 iAP2 Control v2（先 0x1D02 识别、后 0xAA05 MFi 认证）与 v1（先认证、后识别）两种顺序，
 *   仅在识别与 MFi 认证均完成后自动下发 `0x5000 StartNowPlayingUpdates`，
 *   持续解析 `0x5001` 增量歌曲元数据并通过 Session 2 接收高清专辑封面 JPEG/PNG。
 */
class CarPlayIap2OverWifiSession(
    private val accessoryNameProvider: () -> String,
    private val btMacProvider: () -> String,
    private val sendRaw: (bytes: ByteArray, tag: String, quiet: Boolean) -> Unit,
    private val onNowPlayingDelta: (CarPlayNowPlayingDelta) -> Unit,
    private val onArtworkReceived: (transferId: Int, imageBytes: ByteArray) -> Unit,
    private val onSessionReadyChanged: (Boolean) -> Unit = {},
    private val enableRouteGuidanceProvider: () -> Boolean = { true },
    private val canSendProvider: () -> Boolean = { true },
    private val onRouteGuidanceUpdate: (CarPlayRouteGuidanceUpdate) -> Unit = {},
    private val onRouteGuidanceManeuverUpdate: (CarPlayManeuverUpdate) -> Unit = {},
    private val onLaneGuidanceUpdate: (CarPlayLaneGuidanceUpdate) -> Unit = {},
    private val onRouteGuidanceSessionReset: (reason: String) -> Unit = {},
    private val mfiProvider: Iap2MfiProvider = HardwareIap2MfiProvider,
    private val log: (String) -> Unit = {},
) {
    private class PendingTransfer(
        val expectedSize: Long,
        val hasExplicitExpectedSize: Boolean,
        val buffer: ByteArrayOutputStream = ByteArrayOutputStream(),
    )

    private val lock = Any()
    private val rxStream = ByteArrayOutputStream()
    private val pendingTransfers = LinkedHashMap<Int, PendingTransfer>()

    private var active = false
    private var detectDone = false
    private var synSent = false
    private var identified = false
    private var authenticated = false
    private var nowPlayingSubscribed = false
    private var routeGuidanceSubscribed = false
    private var txSeq = 0x20
    private var rxAck = 0
    private var hasRxSeq = false

    val isDetectDone: Boolean
        get() = synchronized(lock) { active && detectDone }

    val isReady: Boolean
        get() = synchronized(lock) { active && identified && authenticated && nowPlayingSubscribed }

    /**
     * CarPlay `RECORD` (Session Start) 后调用：重置状态机并发送 6 字节 iAP2 Detect Magic 启动 Wi-Fi 隧道握手。
     * @param forceRestart 新 RTSP 会话 `RECORD` 到达时传 `true`，避免旧会话残留 `detectDone` 阻塞重连握手；
     *                     补触发场景传 `false`，避免打断对端先手已开始的握手。
     */
    fun start(forceRestart: Boolean = false) {
        val magicToSend: ByteArray
        val notifyReadyLost: Boolean
        synchronized(lock) {
            if (!forceRestart && active && (detectDone || identified)) return
            notifyReadyLost = identified || authenticated || nowPlayingSubscribed
            resetLocked(notifyLost = false)
            active = true
            magicToSend = Iap2Codec.DETECT_MAGIC
        }
        if (forceRestart) {
            onRouteGuidanceSessionReset("iap2_force_restart")
        }
        if (notifyReadyLost) {
            onSessionReadyChanged(false)
        }
        log("[iAP2-WiFi] 启动 CarPlay NowPlaying 隧道 (forceRestart=$forceRestart)，TX Detect Magic (${magicToSend.size}B)")
        sendRaw(magicToSend, "iAP2(DetectMagic)", false)
    }

    /**
     * 若仍处于等待 Detect Magic 阶段，补发一次 6 字节 Detect Magic（避免首包早于 iPhone 隧道初始化被丢弃）。
     * @return `true` 表示已补发；`false` 表示会话已停止或已完成 Detect 无需再重试。
     */
    fun resendDetectMagicIfNeeded(): Boolean {
        val shouldSend = synchronized(lock) { active && !detectDone }
        if (!shouldSend) return false
        log("[iAP2-WiFi] 尚未收到对端 Detect Magic，补发 Detect Magic 重试")
        sendRaw(Iap2Codec.DETECT_MAGIC, "iAP2(DetectMagicRetry)", false)
        return true
    }

    /**
     * CarPlay 断连、切设备或停服时调用：释放流式缓冲与未完成封面分片。
     */
    fun stop() {
        val shouldNotify: Boolean
        synchronized(lock) {
            shouldNotify = identified || nowPlayingSubscribed
            resetLocked(notifyLost = false)
            active = false
        }
        if (shouldNotify) {
            onSessionReadyChanged(false)
        }
    }

    /**
     * 向 iPhone 下发 `0x5003 SetNowPlayingInformation` 拖动当前播放进度（ms）。
     */
    fun sendSeekElapsedTime(elapsedMs: Long): Boolean {
        val pkt: ByteArray
        synchronized(lock) {
            if (!active || !identified || !authenticated) return false
            val payload = Iap2Codec.buildSetNowPlayingElapsedTime(elapsedMs)
            pkt = buildSessionPacketLocked(Iap2Codec.SESSION_ID_CONTROL, payload)
        }
        sendRaw(pkt, "iAP2(SetElapsedTime=${elapsedMs}ms)", false)
        return true
    }

    /**
     * 运行中动态开关 iAP2 RouteGuidance (0x5200 / 0x5203) 订阅，免重连生效。
     * 仅在事件通道确认可达时才翻转本地订阅标志，避免传输未发出却误判已订阅。
     */
    fun setRouteGuidanceEnabled(enabled: Boolean): Boolean {
        if (!canSendProvider()) return false
        val pkt: ByteArray
        val tag: String
        synchronized(lock) {
            if (!active || !identified || !authenticated) return false
            if (enabled == routeGuidanceSubscribed) return true
            val payload = if (enabled) {
                Iap2Codec.buildStartRouteGuidanceUpdates()
            } else {
                Iap2Codec.buildStopRouteGuidanceUpdates()
            }
            tag = if (enabled) "iAP2(StartRouteGuidance)" else "iAP2(StopRouteGuidance)"
            pkt = buildSessionPacketLocked(Iap2Codec.SESSION_ID_CONTROL, payload)
            routeGuidanceSubscribed = enabled
        }
        log("[iAP2-WiFi] 动态切换 CarPlay 导航指引订阅 -> $enabled ($tag)")
        sendRaw(pkt, tag, false)
        return true
    }

    /** 当事件通道重连恢复或握手完成后，对齐期望的 RouteGuidance 订阅状态。 */
    fun syncRouteGuidanceSubscriptionIfReady(): Boolean {
        val want = enableRouteGuidanceProvider()
        return setRouteGuidanceEnabled(want)
    }

    /**
     * 接收来自 iPhone `POST /command (type="iAPSendMessage")` 的原始 iAP2 字节流（支持粘包/半包流式重组）。
     */
    fun onIncomingData(raw: ByteArray) {
        if (raw.isEmpty()) return
        val actions = ArrayList<() -> Unit>()
        synchronized(lock) {
            if (!active) {
                // 兼容 iPhone 主动先发 Detect Magic 的场景：自动激活状态机
                active = true
            }
            if (rxStream.size() + raw.size > MAX_RX_STREAM_BYTES) {
                log("[iAP2-WiFi] ⚠️ 接收缓冲区超限 (${rxStream.size() + raw.size}B)，重置流缓冲")
                rxStream.reset()
            }
            rxStream.write(raw)

            if (!detectDone) {
                var data = rxStream.toByteArray()
                val magicIdx = indexOfSubarray(data, Iap2Codec.DETECT_MAGIC)
                if (magicIdx >= 0) {
                    log("[iAP2-WiFi] RX Detect Magic OK")
                    detectDone = true
                    data = data.copyOfRange(magicIdx + Iap2Codec.DETECT_MAGIC.size, data.size)
                    rxStream.reset()
                    if (data.isNotEmpty()) rxStream.write(data)
                    sendSynLocked(actions)
                } else {
                    // 兼容对端跳过 Detect Magic 直接发 FF 5A SYN 帧的情况
                    val syncIdx = indexOfSync(data)
                    if (syncIdx >= 0 && data.size - syncIdx >= 9) {
                        val ctrl = data[syncIdx + 4].toInt() and 0xFF
                        if ((ctrl and Iap2Codec.CTRL_SYN) != 0) {
                            detectDone = true
                            val trimmed = data.copyOfRange(syncIdx, data.size)
                            rxStream.reset()
                            rxStream.write(trimmed)
                            if (!synSent) {
                                sendSynLocked(actions)
                            }
                        }
                    } else if (data.size > 64) {
                        val tail = data.copyOfRange(data.size - 16, data.size)
                        rxStream.reset()
                        rxStream.write(tail)
                    }
                }
            }

            while (detectDone) {
                val cur = rxStream.toByteArray()
                val syncIdx = indexOfSync(cur)
                if (syncIdx < 0) {
                    if (cur.size > 2) {
                        rxStream.reset()
                        rxStream.write(cur, cur.size - 1, 1)
                    }
                    break
                }
                if (syncIdx > 0) {
                    rxStream.reset()
                    rxStream.write(cur, syncIdx, cur.size - syncIdx)
                    continue
                }
                if (cur.size < 9) break
                val pktLen = ((cur[2].toInt() and 0xFF) shl 8) or (cur[3].toInt() and 0xFF)
                if (pktLen < 9 || pktLen > MAX_LINK_PACKET_BYTES) {
                    rxStream.reset()
                    rxStream.write(cur, 2, cur.size - 2)
                    continue
                }
                if (cur.size < pktLen) break

                val rawPkt = cur.copyOfRange(0, pktLen)
                val remaining = cur.copyOfRange(pktLen, cur.size)
                rxStream.reset()
                if (remaining.isNotEmpty()) rxStream.write(remaining)

                val pkt = Iap2Codec.decodeLinkPacket(rawPkt)
                if (pkt == null) {
                    log("[iAP2-WiFi] 丢弃校验失败 Link 帧 (len=$pktLen)")
                    continue
                }
                handleLinkPacketLocked(pkt, actions)
            }
        }

        for (action in actions) {
            action()
        }
    }

    private fun resetLocked(notifyLost: Boolean) {
        val hadReady = identified || authenticated || nowPlayingSubscribed
        rxStream.reset()
        pendingTransfers.clear()
        detectDone = false
        synSent = false
        identified = false
        authenticated = false
        nowPlayingSubscribed = false
        routeGuidanceSubscribed = false
        txSeq = 0x20
        rxAck = 0
        hasRxSeq = false
        if (notifyLost && hadReady) {
            onSessionReadyChanged(false)
        }
    }

    private fun sendSynLocked(actions: MutableList<() -> Unit>) {
        if (synSent) return
        val syn = Iap2Codec.encodeSynPacketWithFileTransfer(txSeq)
        synSent = true
        actions.add {
            log("[iAP2-WiFi] TX Link SYN (seq=$txSeq, sess1=Control/v2, sess2=FileTransfer/v2, ${syn.size}B)")
            sendRaw(syn, "iAP2(SYN)", false)
        }
    }

    private fun handleLinkPacketLocked(pkt: Iap2Codec.LinkPacket, actions: MutableList<() -> Unit>) {
        if (pkt.isRst) {
            log("[iAP2-WiFi] RX Link RST，重置会话状态")
            val hadReady = identified || nowPlayingSubscribed
            val hadRg = routeGuidanceSubscribed || identified
            resetLocked(notifyLost = false)
            if (hadRg) {
                actions.add { onRouteGuidanceSessionReset("iap2_link_rst") }
            }
            if (hadReady) {
                actions.add { onSessionReadyChanged(false) }
            }
            return
        }

        if (pkt.isSyn && pkt.isAck) {
            rxAck = pkt.seq
            hasRxSeq = true
            val ack = Iap2Codec.encodeAckPacket(seq = txSeq, ack = rxAck)
            actions.add {
                log("[iAP2-WiFi] RX Link SYN+ACK (peerSeq=${pkt.seq}) -> TX ACK")
                sendRaw(ack, "iAP2(SYN-ACK)", false)
            }
            return
        }

        if (pkt.isSyn && !pkt.isAck) {
            rxAck = pkt.seq
            hasRxSeq = true
            val synAck = Iap2Codec.encodeLinkPacket(
                control = Iap2Codec.CTRL_SYN or Iap2Codec.CTRL_ACK,
                seq = txSeq,
                ack = rxAck,
                sessionId = 0,
                payload = Iap2Codec.encodeSynPacketWithFileTransfer(txSeq).let { synFull ->
                    // 复用双会话 SYN 参数段
                    synFull.copyOfRange(9, synFull.size - 1)
                },
            )
            synSent = true
            actions.add {
                log("[iAP2-WiFi] RX Peer Link SYN (peerSeq=${pkt.seq}) -> TX SYN+ACK")
                sendRaw(synAck, "iAP2(SYN+ACK)", false)
            }
            return
        }

        if (pkt.payload.isEmpty()) return

        // 防止对端重传已确认的当前或历史 seq 帧（模 256 窗口判定），避免 FileTransfer 封面分片重复拼接损坏图片
        if (hasRxSeq) {
            val forwardDelta = (pkt.seq - rxAck) and 0xFF
            if (forwardDelta == 0 || forwardDelta >= 128) {
                val dupAck = Iap2Codec.encodeAckPacket(seq = txSeq, ack = rxAck)
                actions.add { sendRaw(dupAck, "iAP2(DupACK)", true) }
                return
            }
        }

        rxAck = pkt.seq
        hasRxSeq = true
        val ackPkt = Iap2Codec.encodeAckPacket(seq = txSeq, ack = rxAck)
        actions.add { sendRaw(ackPkt, "iAP2(ACK)", true) }

        when (pkt.sessionId) {
            Iap2Codec.SESSION_ID_CONTROL -> {
                val msgs = Iap2Codec.decodeControlMessages(pkt.payload)
                for (msg in msgs) {
                    handleControlMessageLocked(msg, actions)
                }
            }

            Iap2Codec.SESSION_ID_FILE_TRANSFER -> {
                handleFileTransferLocked(pkt.payload, actions)
            }
        }
    }

    private fun handleControlMessageLocked(msg: Iap2Codec.ControlMessage, actions: MutableList<() -> Unit>) {
        when (msg.messageId) {
            Iap2Codec.MSG_REQ_AUTH_CERT -> {
                val wantsSerial = msg.params.any { it.id == 0x0000 }
                if (wantsSerial) {
                    val serial = mfiProvider.readCertSerial()
                    if (serial == null) {
                        log("[iAP2-WiFi] ❌ 读取主板 MFi 3.0 证书序列号失败")
                        return
                    }
                    val resp = Iap2Codec.encodeControlMessage(
                        Iap2Codec.MSG_AUTH_CERT_SERIAL,
                        Iap2Codec.encodeTlv(0x0000, serial),
                    )
                    val pkt = buildSessionPacketLocked(Iap2Codec.SESSION_ID_CONTROL, resp)
                    actions.add {
                        log("[iAP2-WiFi] TX AuthCertSerial (0xAA06, ${serial.size}B)")
                        sendRaw(pkt, "iAP2(AuthCertSerial)", false)
                    }
                } else {
                    val cert = mfiProvider.readCertificate()
                    if (cert == null) {
                        log("[iAP2-WiFi] ❌ 读取主板 MFi 3.0 证书失败")
                        return
                    }
                    val resp = Iap2Codec.encodeControlMessage(
                        Iap2Codec.MSG_AUTH_CERT,
                        Iap2Codec.encodeTlv(0x0000, cert),
                    )
                    val pkt = buildSessionPacketLocked(Iap2Codec.SESSION_ID_CONTROL, resp)
                    actions.add {
                        log("[iAP2-WiFi] TX AuthCert (0xAA01, ${cert.size}B)")
                        sendRaw(pkt, "iAP2(AuthCert)", false)
                    }
                }
            }

            Iap2Codec.MSG_REQ_AUTH_CHALLENGE -> {
                val challenge = msg.params.firstOrNull { it.id == 0x0000 }?.value ?: return
                val sig = mfiProvider.signChallenge(challenge)
                if (sig == null) {
                    log("[iAP2-WiFi] ❌ 主板 MFi 3.0 硬件签名失败")
                    return
                }
                val resp = Iap2Codec.encodeControlMessage(
                    Iap2Codec.MSG_AUTH_CHALLENGE_RESPONSE,
                    Iap2Codec.encodeTlv(0x0000, sig),
                )
                val pkt = buildSessionPacketLocked(Iap2Codec.SESSION_ID_CONTROL, resp)
                actions.add {
                    log("[iAP2-WiFi] TX AuthChallengeResponse (0xAA03, ${sig.size}B)")
                    sendRaw(pkt, "iAP2(AuthChallengeResp)", false)
                }
            }

            Iap2Codec.MSG_AUTH_SUCCEEDED -> {
                authenticated = true
                if (!maybeStartNowPlayingLocked(actions, trigger = "0xAA05")) {
                    actions.add {
                        log("[iAP2-WiFi] ✅ MFi 3.0 认证通过 (0xAA05)，等待身份识别完成 (identified=$identified)")
                    }
                }
            }

            Iap2Codec.MSG_AUTH_FAILED -> {
                authenticated = false
                routeGuidanceSubscribed = false
                actions.add {
                    log("[iAP2-WiFi] ❌ MFi 3.0 认证失败 (0xAA04)")
                    onRouteGuidanceSessionReset("iap2_auth_failed")
                }
            }

            Iap2Codec.MSG_START_IDENTIFICATION -> {
                val name = accessoryNameProvider().ifBlank { "领克 08" }
                val btMacBytes = Iap2Codec.parseMacBytes(btMacProvider())
                val ident = Iap2Codec.buildCarPlayNowPlayingIdentification(
                    accessoryName = name,
                    btMacBytes = btMacBytes,
                )
                val pkt = buildSessionPacketLocked(Iap2Codec.SESSION_ID_CONTROL, ident)
                actions.add {
                    log("[iAP2-WiFi] TX NowPlaying IdentificationInformation (0x1D01, ${ident.size}B)")
                    sendRaw(pkt, "iAP2(IdentInfo)", false)
                }
            }

            Iap2Codec.MSG_IDENTIFICATION_ACCEPTED -> {
                identified = true
                if (!maybeStartNowPlayingLocked(actions, trigger = "0x1D02")) {
                    actions.add {
                        log("[iAP2-WiFi] ✅ 身份识别通过 (0x1D02)，等待 MFi 3.0 认证通过后再订阅 0x5000")
                    }
                }
            }

            Iap2Codec.MSG_IDENTIFICATION_REJECTED -> {
                identified = false
                routeGuidanceSubscribed = false
                val rejectedIds = msg.params.joinToString(",") { "0x${it.id.toString(16)}" }
                actions.add {
                    log("[iAP2-WiFi] ❌ 身份识别被拒绝 (0x1D03): params=[$rejectedIds]")
                    onRouteGuidanceSessionReset("iap2_ident_rejected")
                }
            }

            Iap2Codec.MSG_NOW_PLAYING_UPDATE -> {
                val delta = Iap2Codec.parseNowPlayingUpdate(msg)
                if (delta.hasAnyField) {
                    actions.add { onNowPlayingDelta(delta) }
                }
            }

            Iap2Codec.MSG_ROUTE_GUIDANCE_UPDATE -> {
                if (identified && authenticated && enableRouteGuidanceProvider()) {
                    val rg = Iap2Codec.parseRouteGuidanceUpdate(msg)
                    if (rg.hasAnyField) {
                        actions.add { onRouteGuidanceUpdate(rg) }
                    }
                }
            }

            Iap2Codec.MSG_ROUTE_GUIDANCE_MANEUVER_UPDATE -> {
                if (identified && authenticated && enableRouteGuidanceProvider()) {
                    val maneuver = Iap2Codec.parseRouteGuidanceManeuverUpdate(msg)
                    if (maneuver.index >= 0) {
                        actions.add { onRouteGuidanceManeuverUpdate(maneuver) }
                    }
                }
            }

            Iap2Codec.MSG_LANE_GUIDANCE_INFORMATION -> {
                if (identified && authenticated && enableRouteGuidanceProvider()) {
                    val lane = Iap2Codec.parseLaneGuidanceInformation(msg)
                    if (lane.index >= 0) {
                        actions.add { onLaneGuidanceUpdate(lane) }
                    }
                }
            }

            else -> {
                actions.add {
                    log("[iAP2-WiFi] 收到未处理控制消息: ${Iap2Codec.msgName(msg.messageId)} (params=${msg.params.size})")
                }
            }
        }
    }

    /**
     * 对齐领克原厂 `CpStackApiImpl` + `CNowPlayingUpdate::startNowPlayingUpdate`：
     * 现代 iPhone 在 Control Session v2 下按「先 0x1D02 识别、后 0xAA05 MFi 认证」执行，
     * 必须严格等到两者全部完成后才下发 `0x5000 StartNowPlayingUpdates`，避免未认证阶段发送被 iOS 静默丢弃。
     */
    private fun maybeStartNowPlayingLocked(actions: MutableList<() -> Unit>, trigger: String): Boolean {
        if (!identified || !authenticated || nowPlayingSubscribed) return false
        nowPlayingSubscribed = true
        val startNp = Iap2Codec.buildStartNowPlayingUpdates()
        val pkt = buildSessionPacketLocked(Iap2Codec.SESSION_ID_CONTROL, startNp)
        val wantRg = enableRouteGuidanceProvider()
        val canSendNow = canSendProvider()
        val rgPkt = if (wantRg && !routeGuidanceSubscribed && canSendNow) {
            routeGuidanceSubscribed = true
            buildSessionPacketLocked(Iap2Codec.SESSION_ID_CONTROL, Iap2Codec.buildStartRouteGuidanceUpdates())
        } else {
            null
        }
        actions.add {
            log("[iAP2-WiFi] ✅ 认证与识别全部完成 (trigger=$trigger) -> TX StartNowPlayingUpdates (0x5000)")
            sendRaw(pkt, "iAP2(StartNowPlaying)", false)
            if (rgPkt != null) {
                log("[iAP2-WiFi] ✅ 同步订阅导航 HUD 指引 -> TX StartRouteGuidanceUpdates (0x5200)")
                sendRaw(rgPkt, "iAP2(StartRouteGuidance)", false)
            }
            onSessionReadyChanged(true)
        }
        return true
    }

    /**
     * 解析 Session 2 FileTransfer 数据包（1:1 对齐领克原厂 `CLinkFileTransfer::handleMessage`）：
     * - byte[0] = transferId (uint8)
     * - byte[1] = flags (0x04 Setup / 0x80 FirstData / 0x00 Data / 0x40 LastData / 0xC0 FirstAndOnly / 0x02 Cancel / 0x06 Failure)
     */
    private fun handleFileTransferLocked(payload: ByteArray, actions: MutableList<() -> Unit>) {
        if (payload.size < 2) return
        val transferId = payload[0].toInt() and 0xFF
        val flags = payload[1].toInt() and 0xFF

        when {
            flags == Iap2Codec.FT_FLAG_SETUP -> {
                val totalSize = if (payload.size >= 10) {
                    Iap2Codec.decodeU64(payload.copyOfRange(2, 10)) ?: -1L
                } else {
                    -1L
                }
                if (totalSize in 1L..MAX_ARTWORK_BYTES) {
                    while (pendingTransfers.size >= MAX_CONCURRENT_TRANSFERS) {
                        val oldestKey = pendingTransfers.keys.firstOrNull() ?: break
                        pendingTransfers.remove(oldestKey)
                    }
                    pendingTransfers[transferId] = PendingTransfer(
                        expectedSize = totalSize,
                        hasExplicitExpectedSize = true,
                    )
                    val startResp = buildFileTransferControlPacketLocked(transferId, Iap2Codec.FT_FLAG_START)
                    actions.add {
                        log("[iAP2-FT] Setup id=$transferId size=${totalSize}B (hdr=${payload.size}B) -> TX Start")
                        sendRaw(startResp, "iAP2-FT(Start#$transferId)", true)
                    }
                } else if (totalSize == 0L) {
                    pendingTransfers.remove(transferId)
                    val cancelResp = buildFileTransferControlPacketLocked(transferId, Iap2Codec.FT_FLAG_CANCEL)
                    actions.add {
                        log("[iAP2-FT] 收到空封面 Setup id=$transferId (0B) -> TX Cancel")
                        sendRaw(cancelResp, "iAP2-FT(CancelEmpty#$transferId)", true)
                    }
                } else {
                    pendingTransfers.remove(transferId)
                    val cancelResp = buildFileTransferControlPacketLocked(transferId, Iap2Codec.FT_FLAG_CANCEL)
                    actions.add {
                        log("[iAP2-FT] ⚠️ 拒绝非法/超限封面传输 id=$transferId size=$totalSize -> TX Cancel")
                        sendRaw(cancelResp, "iAP2-FT(Cancel#$transferId)", false)
                    }
                }
            }

            (flags and 0xC0) == Iap2Codec.FT_FLAG_FIRST_AND_ONLY -> {
                pendingTransfers.remove(transferId)
                val dataLen = payload.size - 2
                if (dataLen in 1..MAX_ARTWORK_BYTES.toInt()) {
                    val bytes = payload.copyOfRange(2, payload.size)
                    finalizeArtworkLocked(transferId, bytes, actions)
                } else {
                    val cancelResp = buildFileTransferControlPacketLocked(transferId, Iap2Codec.FT_FLAG_CANCEL)
                    actions.add { sendRaw(cancelResp, "iAP2-FT(Cancel#$transferId)", true) }
                }
            }

            flags == Iap2Codec.FT_FLAG_FIRST_DATA -> {
                val entry = pendingTransfers[transferId] ?: run {
                    while (pendingTransfers.size >= MAX_CONCURRENT_TRANSFERS) {
                        val oldestKey = pendingTransfers.keys.firstOrNull() ?: break
                        pendingTransfers.remove(oldestKey)
                    }
                    PendingTransfer(
                        expectedSize = MAX_ARTWORK_BYTES,
                        hasExplicitExpectedSize = false,
                    ).also {
                        pendingTransfers[transferId] = it
                    }
                }
                entry.buffer.reset()
                appendTransferDataLocked(transferId, entry, payload, actions)
            }

            flags == Iap2Codec.FT_FLAG_DATA -> {
                val entry = pendingTransfers[transferId] ?: return
                appendTransferDataLocked(transferId, entry, payload, actions)
            }

            flags == Iap2Codec.FT_FLAG_LAST_DATA -> {
                val entry = pendingTransfers.remove(transferId) ?: return
                if (!appendTransferDataLocked(transferId, entry, payload, actions)) return
                val bytes = entry.buffer.toByteArray()
                if (entry.hasExplicitExpectedSize && bytes.size.toLong() != entry.expectedSize) {
                    val failResp = buildFileTransferControlPacketLocked(transferId, Iap2Codec.FT_FLAG_FAILURE)
                    actions.add {
                        log(
                            "[iAP2-FT] ⚠️ 封面分片长度不完整 id=$transferId actual=${bytes.size}B expected=${entry.expectedSize}B -> TX Failure",
                        )
                        sendRaw(failResp, "iAP2-FT(SizeMismatch#$transferId)", false)
                    }
                    return
                }
                finalizeArtworkLocked(transferId, bytes, actions)
            }

            flags == Iap2Codec.FT_FLAG_CANCEL || flags == Iap2Codec.FT_FLAG_FAILURE -> {
                pendingTransfers.remove(transferId)
                log("[iAP2-FT] 对端取消/中止传输 id=$transferId flags=0x${flags.toString(16)}")
            }

            else -> {
                log("[iAP2-FT] 收到未处理 FileTransfer 帧 id=$transferId flags=0x${flags.toString(16)} len=${payload.size}B")
            }
        }
    }

    private fun appendTransferDataLocked(
        transferId: Int,
        entry: PendingTransfer,
        payload: ByteArray,
        actions: MutableList<() -> Unit>,
    ): Boolean {
        val chunkLen = payload.size - 2
        if (chunkLen <= 0) return true
        if (entry.buffer.size().toLong() + chunkLen.toLong() > MAX_ARTWORK_BYTES) {
            pendingTransfers.remove(transferId)
            val cancelResp = buildFileTransferControlPacketLocked(transferId, Iap2Codec.FT_FLAG_CANCEL)
            actions.add {
                log("[iAP2-FT] ⚠️ 封面分片累计超出 4MiB 上限 id=$transferId -> TX Cancel")
                sendRaw(cancelResp, "iAP2-FT(CancelOverflow#$transferId)", false)
            }
            return false
        }
        entry.buffer.write(payload, 2, chunkLen)
        return true
    }

    private fun finalizeArtworkLocked(
        transferId: Int,
        bytes: ByteArray,
        actions: MutableList<() -> Unit>,
    ) {
        if (bytes.isEmpty() || !isSupportedImageHeader(bytes)) {
            val failResp = buildFileTransferControlPacketLocked(transferId, Iap2Codec.FT_FLAG_FAILURE)
            actions.add {
                log("[iAP2-FT] ⚠️ 封面数据格式无效 id=$transferId size=${bytes.size}B -> TX Failure")
                sendRaw(failResp, "iAP2-FT(Failure#$transferId)", false)
            }
            return
        }
        val successResp = buildFileTransferControlPacketLocked(transferId, Iap2Codec.FT_FLAG_SUCCESS)
        actions.add {
            log("[iAP2-FT] ✅ 接收高清专辑封面成功 id=$transferId (${bytes.size / 1024}KB) -> TX Success")
            sendRaw(successResp, "iAP2-FT(Success#$transferId)", true)
            onArtworkReceived(transferId, bytes)
        }
    }

    private fun buildFileTransferControlPacketLocked(transferId: Int, flag: Int): ByteArray =
        buildSessionPacketLocked(
            sessionId = Iap2Codec.SESSION_ID_FILE_TRANSFER,
            payload = byteArrayOf((transferId and 0xFF).toByte(), (flag and 0xFF).toByte()),
        )

    private fun buildSessionPacketLocked(sessionId: Int, payload: ByteArray): ByteArray {
        txSeq = (txSeq + 1) and 0xFF
        return Iap2Codec.encodeLinkPacket(
            control = Iap2Codec.CTRL_ACK,
            seq = txSeq,
            ack = rxAck,
            sessionId = sessionId,
            payload = payload,
        )
    }

    private fun indexOfSubarray(haystack: ByteArray, needle: ByteArray): Int {
        if (haystack.size < needle.size) return -1
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun indexOfSync(buf: ByteArray): Int {
        for (i in 0 until buf.size - 1) {
            if ((buf[i].toInt() and 0xFF) == 0xFF && (buf[i + 1].toInt() and 0xFF) == 0x5A) return i
        }
        return -1
    }

    companion object {
        const val MAX_ARTWORK_BYTES = 4L * 1024L * 1024L // 4 MiB 安全上限
        private const val MAX_RX_STREAM_BYTES = 128 * 1024
        private const val MAX_LINK_PACKET_BYTES = 65535
        private const val MAX_CONCURRENT_TRANSFERS = 4

        /** 校验 JPEG / PNG / WebP / HEIF 图片魔数，防止异常二进制写入本地缓存。 */
        fun isSupportedImageHeader(bytes: ByteArray): Boolean {
            if (bytes.size < 4) return false
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            // JPEG: FF D8
            if (b0 == 0xFF && b1 == 0xD8) return true
            // PNG: 89 50 4E 47
            if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return true
            // WebP: RIFF....WEBP
            if (bytes.size >= 12 &&
                b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
                bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() &&
                bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte()
            ) return true
            // HEIF / ISO BMFF: ....ftyp
            if (bytes.size >= 8 &&
                bytes[4] == 0x66.toByte() && bytes[5] == 0x74.toByte() &&
                bytes[6] == 0x79.toByte() && bytes[7] == 0x70.toByte()
            ) return true
            return false
        }
    }
}
