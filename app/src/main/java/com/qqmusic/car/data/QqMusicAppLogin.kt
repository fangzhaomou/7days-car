package com.qqmusic.car.data

import android.util.Base64
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

data class MobileQrTicket(
    val qrcodeId: String,
    val pngBytes: ByteArray,
    val expiresInSec: Int,
)

/**
 * QQ 音乐 App 扫码登录：
 * 1. 调用 music.login.LoginServer.CreateQRCode 获取二维码 PNG 与 qrcodeID；
 * 2. 建立 wss://mu.y.qq.com/ws/handshake 的 MQTT 5.0 over WebSocket 长连接，
 *    订阅 management.qrcode_login/{qrcodeID} 接收实时扫码/确认/取消/过期推送；
 * 3. 收到 cookies 推送后，用一次性临时 token 调用 music.login.LoginServer.Login (tmeLoginType=6)
 *    换取正式 musickey、refresh_key 与 refresh_token。
 */
object QqMusicAppLogin {
    private const val MQTT_HOST = "wss://mu.y.qq.com"
    private const val KEEP_ALIVE_SECONDS = 45
    private const val MAX_REDIRECTS = 3

    fun createQrCode(guid: String): MobileQrTicket {
        val payload = JSONObject()
            .put("comm", QqWebLogin.buildAndroidComm(guid = guid))
            .put(
                "req_0",
                JSONObject()
                    .put("module", "music.login.LoginServer")
                    .put("method", "CreateQRCode")
                    .put("param", JSONObject().put("tmeAppID", "qqmusic")),
            )
            .toString()

        val resp = QqHttp.postJson(
            url = "https://u.y.qq.com/cgi-bin/musicu.fcg",
            jsonBody = payload,
            ua = QqHttp.APP_UA,
        )
        val root = runCatching { JSONObject(resp.text) }.getOrNull()
            ?: throw IllegalStateException("CreateQRCode 返回非 JSON (HTTP ${resp.code})")
        val data = root.optJSONObject("req_0")?.optJSONObject("data")
            ?: throw IllegalStateException("CreateQRCode 响应缺少 data")

        val qrcodeId = data.optString("qrcodeID").trim()
        val rawQr = data.optString("qrcode").trim()
        val expiresIn = data.optInt("expiresIn", 300).coerceIn(60, 900)
        if (qrcodeId.isBlank() || rawQr.isBlank()) {
            val code = data.optInt("code", root.optJSONObject("req_0")?.optInt("code", -1) ?: -1)
            throw IllegalStateException("创建 QQ 音乐二维码失败 (code=$code)")
        }

        val base64Part = rawQr.substringAfter("base64,", rawQr)
        val pngBytes = Base64.decode(base64Part, Base64.DEFAULT)
        if (pngBytes.isEmpty()) {
            throw IllegalStateException("QQ 音乐二维码图片解码失败")
        }
        return MobileQrTicket(qrcodeId = qrcodeId, pngBytes = pngBytes, expiresInSec = expiresIn)
    }

    /** 开启 MQTT 5 订阅流，持续推送扫码状态直至成功、取消、过期或出错。 */
    fun observeQrStatus(ticket: MobileQrTicket, guid: String): Flow<QrPollResult> = callbackFlow {
        val closed = AtomicBoolean(false)
        val exchanging = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
        val redirects = AtomicInteger(0)
        val activeSocket = AtomicReference<WebSocket?>(null)

        fun closeSocketSafely(ws: WebSocket?) {
            if (ws == null) return
            runCatching { ws.send(Mqtt5Codec.encodeDisconnect().toByteString()) }
            runCatching { ws.close(1000, "done") }
        }

        fun emitTerminal(result: QrPollResult) {
            if (finished.compareAndSet(false, true)) {
                trySend(result)
                closed.set(true)
                closeSocketSafely(activeSocket.getAndSet(null))
                close()
            }
        }

        // 二维码超时兜底
        val ttlJob = launch {
            delay(ticket.expiresInSec * 1000L)
            emitTerminal(QrPollResult.Expired("二维码已过期，请刷新"))
        }

        // MQTT 心跳
        val pingJob = AtomicReference<kotlinx.coroutines.Job?>(null)

        fun connect(path: String) {
            if (closed.get() || finished.get()) return
            var buffer = ByteArray(0)
            val request = Request.Builder()
                .url("$MQTT_HOST$path")
                .header("Sec-WebSocket-Protocol", "mqtt")
                .header("User-Agent", QqHttp.APP_UA)
                .header("Origin", "https://y.qq.com")
                .build()

            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val clientId = "${System.currentTimeMillis()}${Random.nextInt(1000, 10000)}"
                    val connectPacket = Mqtt5Codec.encodeConnect(
                        clientId = clientId,
                        keepAliveSeconds = KEEP_ALIVE_SECONDS,
                        authenticationMethod = "pass",
                        userProperties = linkedMapOf(
                            "tmeAppID" to "qqmusic",
                            "business" to "management",
                            "hashTag" to ticket.qrcodeId,
                            "clientTag" to "management.user",
                            "userID" to ticket.qrcodeId,
                        ),
                    )
                    webSocket.send(connectPacket.toByteString())
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    if (closed.get() || finished.get()) return
                    val chunk = bytes.toByteArray()
                    val merged = ByteArray(buffer.size + chunk.size)
                    System.arraycopy(buffer, 0, merged, 0, buffer.size)
                    System.arraycopy(chunk, 0, merged, buffer.size, chunk.size)

                    val decoded = runCatching { Mqtt5Codec.decodePackets(merged) }.getOrElse { err ->
                        emitTerminal(QrPollResult.Error("MQTT 报文解析失败: ${err.message}"))
                        return
                    }
                    buffer = decoded.rest

                    for (packet in decoded.packets) {
                        when (packet) {
                            is Mqtt5Codec.Packet.Connack -> {
                                if (packet.reasonCode == 0) {
                                    val sub = Mqtt5Codec.encodeSubscribe(
                                        packetId = 1,
                                        topic = "management.qrcode_login/${ticket.qrcodeId}",
                                        userProperties = linkedMapOf(
                                            "authorization" to "tmelogin",
                                            "pubsub" to "unicast",
                                        ),
                                    )
                                    webSocket.send(sub.toByteString())
                                    pingJob.getAndSet(
                                        launch {
                                            while (isActive && !closed.get()) {
                                                delay((KEEP_ALIVE_SECONDS / 2) * 1000L)
                                                if (!closed.get()) {
                                                    runCatching {
                                                        webSocket.send(Mqtt5Codec.encodePingreq().toByteString())
                                                    }
                                                }
                                            }
                                        },
                                    )?.cancel()
                                } else if (
                                    (packet.reasonCode == 156 || packet.reasonCode == 157) &&
                                    !packet.serverReference.isNullOrBlank()
                                ) {
                                    if (redirects.incrementAndGet() > MAX_REDIRECTS) {
                                        emitTerminal(QrPollResult.Error("QQ 音乐扫码通道重定向过多"))
                                        return
                                    }
                                    pingJob.getAndSet(null)?.cancel()
                                    val ref = packet.serverReference
                                    activeSocket.compareAndSet(webSocket, null)
                                    runCatching { webSocket.close(1000, "redirect") }
                                    connect("/ws/handshake/$ref")
                                    return
                                } else {
                                    emitTerminal(QrPollResult.Error("QQ 音乐扫码通道拒绝连接 (code=${packet.reasonCode})"))
                                    return
                                }
                            }

                            is Mqtt5Codec.Packet.Suback -> {
                                if (packet.reasonCodes.any { it >= 0x80 }) {
                                    emitTerminal(QrPollResult.Error("QQ 音乐扫码通道拒绝订阅 (code=${packet.reasonCodes.firstOrNull()})"))
                                    return
                                }
                                trySend(QrPollResult.Waiting)
                            }

                            is Mqtt5Codec.Packet.Publish -> {
                                if (packet.qos == 1 && packet.packetId != null) {
                                    webSocket.send(Mqtt5Codec.encodePuback(packet.packetId).toByteString())
                                }
                                when (packet.userProperties["type"]) {
                                    "scanned" -> trySend(QrPollResult.Scanned("已扫码，请在 QQ 音乐 App 内点击确认登录"))
                                    "timeout" -> emitTerminal(QrPollResult.Expired("二维码已过期，请刷新"))
                                    "canceled" -> emitTerminal(QrPollResult.Refused("已在 QQ 音乐 App 内取消登录"))
                                    "cookies" -> {
                                        if (exchanging.compareAndSet(false, true)) {
                                            val payloadText = packet.payload.decodeToString()
                                            launch(kotlinx.coroutines.Dispatchers.IO) {
                                                val result = exchangeTempCookies(
                                                    payloadText = payloadText,
                                                    qrcodeId = ticket.qrcodeId,
                                                    guid = guid,
                                                )
                                                emitTerminal(result)
                                            }
                                        }
                                    }
                                }
                            }

                            is Mqtt5Codec.Packet.Disconnect -> {
                                if (!exchanging.get()) {
                                    emitTerminal(QrPollResult.Error("QQ 音乐扫码通道被服务端断开 (code=${packet.reasonCode})"))
                                }
                            }

                            else -> Unit
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (!closed.get() && !exchanging.get() && webSocket === activeSocket.get()) {
                        emitTerminal(QrPollResult.Error("QQ 音乐扫码推送连接失败: ${t.message ?: "网络异常"}"))
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!closed.get() && !exchanging.get() && webSocket === activeSocket.get()) {
                        emitTerminal(QrPollResult.Error("QQ 音乐扫码通道意外关闭 ($code)"))
                    }
                }
            }

            activeSocket.set(QqHttp.wsClient.newWebSocket(request, listener))
        }

        connect("/ws/handshake")

        awaitClose {
            closed.set(true)
            ttlJob.cancel()
            pingJob.getAndSet(null)?.cancel()
            closeSocketSafely(activeSocket.getAndSet(null))
        }
    }

    private fun exchangeTempCookies(
        payloadText: String,
        qrcodeId: String,
        guid: String,
    ): QrPollResult {
        val root = runCatching { JSONObject(payloadText) }.getOrNull()
            ?: return QrPollResult.Error("扫码确认消息无法解析")

        val cookiesObj = root.optJSONObject("cookies")
        val extracted = LinkedHashMap<String, String>()
        if (cookiesObj != null) {
            val keys = cookiesObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = cookiesObj.optJSONObject(k)?.optString("value")
                    ?: cookiesObj.optString(k)
                if (v.isNotBlank()) extracted[k] = v.trim()
            }
        }

        val tempUin = extracted["qqmusic_uin"]
            ?: extracted["uin"]
            ?: root.optString("uin").trim()
        val tempKey = extracted["qqmusic_key"]
            ?: extracted["qm_keyst"]
            ?: root.optString("musickey").trim()

        if (tempUin.isBlank() || tempKey.isBlank()) {
            return QrPollResult.Error("扫码确认消息缺少账号信息")
        }

        val cleanUin = tempUin.removePrefix("o").trimStart('0').ifBlank { tempUin }
        val uinNum = cleanUin.toLongOrNull()

        val param = JSONObject()
            .put("qrCodeID", qrcodeId)
            .put("token", tempKey)
            .put("str_musicid", cleanUin)
            .apply {
                if (uinNum != null) put("musicid", uinNum)
            }

        val comm = QqWebLogin.buildAndroidComm(guid = guid)
            .put("tmeLoginType", 6)

        val payload = JSONObject()
            .put("comm", comm)
            .put(
                "req_0",
                JSONObject()
                    .put("module", "music.login.LoginServer")
                    .put("method", "Login")
                    .put("param", param),
            )
            .toString()

        val resp = runCatching {
            QqHttp.postJson(
                url = "https://u.y.qq.com/cgi-bin/musicu.fcg",
                jsonBody = payload,
                ua = QqHttp.APP_UA,
            )
        }.getOrElse { err ->
            return QrPollResult.Error("QQ 音乐换取正式凭据失败: ${err.message}")
        }

        return QqWebLogin.parseCgiLoginResult(
            resp = resp,
            guid = guid,
            defaultLoginType = extracted["tmeLoginType"] ?: "6",
            loginSource = "qqmusic_app_qr",
            stageLabel = "QQ音乐App换票",
            extraCookies = extracted,
        )
    }
}
