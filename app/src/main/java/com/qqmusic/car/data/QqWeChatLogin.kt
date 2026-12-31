package com.qqmusic.car.data

import org.json.JSONObject
import java.net.SocketTimeoutException
import java.net.URLEncoder

data class WxQrTicket(
    val uuid: String,
    val pngBytes: ByteArray,
)

/**
 * 微信扫码登录 QQ 音乐（微信开放平台 AppID: wx48db31d50e334801）：
 * 1. 请求 open.weixin.qq.com/connect/qrconnect 提取 uuid 与二维码 PNG；
 * 2. 长轮询 lp.open.weixin.qq.com/connect/l/qrconnect?uuid=...；
 * 3. wx_errcode=405 拿到 wx_code 后，调用 music.login.LoginServer.Login (tmeLoginType="1") 换取正式凭据。
 */
object QqWeChatLogin {
    private const val WX_APP_ID = "wx48db31d50e334801"
    private val WX_UUID_REGEX = Regex("uuid=([^\"&'\\s]+)")
    private val WX_POLL_REGEX = Regex("window\\.wx_errcode=(\\d+);window\\.wx_code='([^']*)'")
    private const val QR_CONNECT_URL =
        "https://open.weixin.qq.com/connect/qrconnect" +
            "?appid=$WX_APP_ID" +
            "&redirect_uri=https%3A%2F%2Fy.qq.com%2Fportal%2Fwx_redirect.html%3Flogin_type%3D2%26surl%3Dhttps%3A%2F%2Fy.qq.com%2F" +
            "&response_type=code&scope=snsapi_login&state=STATE" +
            "&href=https%3A%2F%2Fy.qq.com%2Fmediastyle%2Fmusic_v17%2Fsrc%2Fcss%2Fpopup_wechat.css%23wechat_redirect"

    fun startQrSession(): WxQrTicket {
        val pageResp = QqHttp.get(
            url = QR_CONNECT_URL,
            referer = "https://y.qq.com/",
            origin = null,
            ua = QqHttp.WEB_UA,
        )
        val uuid = WX_UUID_REGEX.find(pageResp.text)?.groupValues?.getOrNull(1).orEmpty()
        if (uuid.isBlank()) {
            throw IllegalStateException("获取微信二维码会话 uuid 失败 (HTTP ${pageResp.code})")
        }

        val imgResp = QqHttp.get(
            url = "https://open.weixin.qq.com/connect/qrcode/$uuid",
            referer = "https://open.weixin.qq.com/",
            origin = null,
            ua = QqHttp.WEB_UA,
        )
        if (imgResp.code != 200 || imgResp.bytes.isEmpty()) {
            throw IllegalStateException("获取微信二维码图片失败 (HTTP ${imgResp.code})")
        }
        return WxQrTicket(uuid = uuid, pngBytes = imgResp.bytes)
    }

    fun pollAndExchange(ticket: WxQrTicket, guid: String): QrPollResult {
        val pollUrl = "https://lp.open.weixin.qq.com/connect/l/qrconnect" +
            "?uuid=${URLEncoder.encode(ticket.uuid, "UTF-8")}&_=${System.currentTimeMillis()}"

        val text = try {
            val resp = QqHttp.get(
                url = pollUrl,
                referer = "https://open.weixin.qq.com/",
                origin = null,
                ua = QqHttp.WEB_UA,
                customClient = QqHttp.longPollClient,
            )
            resp.text
        } catch (_: SocketTimeoutException) {
            return QrPollResult.Waiting
        } catch (err: Exception) {
            return QrPollResult.Waiting
        }

        val match = WX_POLL_REGEX.find(text)
            ?: return QrPollResult.Waiting

        val errCode = match.groupValues[1].toIntOrNull() ?: 408
        val wxCode = match.groupValues[2]

        return when (errCode) {
            408 -> QrPollResult.Waiting
            404 -> QrPollResult.Scanned("微信已扫码，请在手机微信上点击确认登录")
            403 -> QrPollResult.Refused("已在微信内取消授权")
            402, 500 -> QrPollResult.Expired("微信二维码已过期，请刷新")
            405 -> {
                if (wxCode.isBlank()) {
                    QrPollResult.Error("微信授权确认但未返回 wx_code")
                } else {
                    exchangeWxCode(wxCode, guid)
                }
            }
            else -> QrPollResult.Error("微信扫码返回未知状态 ($errCode)")
        }
    }

    private fun exchangeWxCode(wxCode: String, guid: String): QrPollResult {
        val payload = JSONObject()
            .put(
                "comm",
                JSONObject()
                    .put("ct", 24)
                    .put("cv", 4747474)
                    .put("platform", "yqq.json")
                    .put("chid", "0")
                    .put("uin", 0)
                    .put("g_tk", 5381)
                    .put("g_tk_new_20200303", 5381)
                    .put("format", "json")
                    .put("inCharset", "utf-8")
                    .put("outCharset", "utf-8")
                    .put("notice", 0)
                    .put("need_new_code", 1)
                    .put("tmeAppID", "qqmusic")
                    .put("tmeLoginType", "1"),
            )
            .put(
                "req_0",
                JSONObject()
                    .put("module", "music.login.LoginServer")
                    .put("method", "Login")
                    .put(
                        "param",
                        JSONObject()
                            .put("code", wxCode)
                            .put("strAppid", WX_APP_ID),
                    ),
            )
            .toString()

        val resp = QqHttp.postJson(
            url = "https://u.y.qq.com/cgi-bin/musicu.fcg",
            jsonBody = payload,
            referer = "https://y.qq.com/",
            origin = "https://y.qq.com",
            ua = QqHttp.WEB_UA,
        )

        return QqWebLogin.parseCgiLoginResult(
            resp = resp,
            guid = guid,
            defaultLoginType = "1",
            loginSource = "wechat_qr",
            stageLabel = "微信换票",
        )
    }
}
