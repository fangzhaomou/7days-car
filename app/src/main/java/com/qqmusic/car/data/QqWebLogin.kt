package com.qqmusic.car.data

import android.net.Uri
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder

enum class QrLoginType(
    val label: String,
    val appName: String,
    val hint: String,
) {
    QQ_MUSIC_APP(
        label = "QQ音乐 App",
        appName = "手机 QQ 音乐 App",
        hint = "使用手机「QQ 音乐」App 扫一扫确认登录（走 MQTT 5 实时推送，带长效 refresh 凭据）",
    ),
    QQ(
        label = "手机 QQ",
        appName = "手机 QQ",
        hint = "使用手机 QQ 扫描二维码并确认授权（走 QQ 互联 OAuth 换取 qm_keyst）",
    ),
    WECHAT(
        label = "微信",
        appName = "手机微信",
        hint = "使用手机微信扫描二维码并确认授权（走微信开放平台换取 QQ 音乐凭据）",
    ),
}

sealed class QrPollResult {
    data object Waiting : QrPollResult()
    data class Scanned(val message: String) : QrPollResult()
    data class Expired(val message: String) : QrPollResult()
    data class Refused(val message: String) : QrPollResult()
    data class Success(
        val uin: String,
        val qmKeyst: String,
        val nickname: String,
        val avatarUrl: String,
        val refreshKey: String,
        val refreshToken: String,
        val cookies: Map<String, String>,
        val loginSource: String,
    ) : QrPollResult()
    data class Error(val message: String) : QrPollResult()
}

data class QrSessionTicket(
    val qrsig: String,
    val pngBytes: ByteArray,
    val cookieJar: SimpleCookieJar,
    val flowClient: OkHttpClient = QqHttp.newFlowClient(cookieJar, followRedirects = false),
)

/**
 * QQ 互联 Web 扫码登录（手机 QQ）以及三通道统一的会话静默续期。
 */
object QqWebLogin {
    private const val APP_ID = "716027609"
    private const val DAID = "383"
    private const val CLIENT_ID = "100497308"
    private const val LOGIN_JUMP = "https://graph.qq.com/oauth2.0/login_jump"
    private const val REDIRECT_URI = "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/"
    private val AUTH_CODE_LOC_REGEX = Regex("[?&]code=([^&#\\s]+)")
    private val AUTH_CODE_BODY_REGEX = Regex("[?&]code=([A-Za-z0-9]+)")
    private val PTUI_CB_HEAD_REGEX = Regex("ptuiCB\\(\\s*'(\\d+)'\\s*,\\s*'[^']*'\\s*,\\s*'([^']*)'")
    private val QUOTED_URL_REGEX = Regex("'(https?://[^'\\s]+)'")

    /** ptqrtoken 派生（初始值 0）。 */
    fun hash33(qrsig: String): Int {
        var e = 0
        for (c in qrsig) {
            e += (e shl 5) + c.code
        }
        return e and 0x7fffffff
    }

    /** QQ 互联 / y.qq.com 的 g_tk 派生（初始值 5381）。 */
    fun getGtk(skey: String): Int {
        var hash = 5381
        for (c in skey) {
            hash += (hash shl 5) + c.code
        }
        return hash and 0x7fffffff
    }

    fun startQrSession(): QrSessionTicket {
        val jar = SimpleCookieJar()
        val flowClient = QqHttp.newFlowClient(jar, followRedirects = false)
        val url = "https://ssl.ptlogin2.qq.com/ptqrshow" +
            "?appid=$APP_ID&e=2&l=M&s=3&d=72&v=4&t=${Math.random()}" +
            "&daid=$DAID&pt_3rd_aid=$CLIENT_ID" +
            "&u1=${URLEncoder.encode(LOGIN_JUMP, "UTF-8")}"

        val resp = QqHttp.execute(
            url = url,
            method = "GET",
            referer = "https://xui.ptlogin2.qq.com/",
            origin = null,
            ua = QqHttp.WEB_UA,
            customClient = flowClient,
        )
        val qrsig = resp.setCookies["qrsig"] ?: jar.findCookie("qrsig") ?: ""
        if (resp.code != 200 || resp.bytes.isEmpty() || qrsig.isBlank()) {
            throw IllegalStateException("获取手机 QQ 二维码失败 (HTTP ${resp.code}, bytes=${resp.bytes.size})")
        }
        return QrSessionTicket(qrsig = qrsig, pngBytes = resp.bytes, cookieJar = jar, flowClient = flowClient)
    }

    fun pollAndExchange(ticket: QrSessionTicket, guid: String): QrPollResult {
        val flowClient = ticket.flowClient
        val token = hash33(ticket.qrsig)
        val now = System.currentTimeMillis()
        val pollUrl = "https://ssl.ptlogin2.qq.com/ptqrlogin" +
            "?u1=${URLEncoder.encode(LOGIN_JUMP, "UTF-8")}" +
            "&ptqrtoken=$token&ptredirect=0&h=1&t=1&g=1&from_ui=1&ptlang=2052" +
            "&action=0-0-$now&js_ver=20102616&js_type=1&pt_uistyle=40" +
            "&aid=$APP_ID&daid=$DAID&pt_3rd_aid=$CLIENT_ID&has_onekey=1"

        val resp = QqHttp.execute(
            url = pollUrl,
            method = "GET",
            referer = "https://xui.ptlogin2.qq.com/",
            origin = null,
            ua = QqHttp.WEB_UA,
            customClient = flowClient,
        )
        if (resp.code >= 400) {
            return QrPollResult.Error("QQ 登录网关返回 HTTP ${resp.code}")
        }
        val parsed = parsePtuiCB(resp.text)
            ?: return QrPollResult.Error("无法解析扫码状态: ${resp.text.take(60)}")

        return when (parsed.code) {
            66 -> QrPollResult.Waiting
            67 -> QrPollResult.Scanned(parsed.message.ifBlank { "已扫码，请在手机 QQ 上确认登录" })
            65 -> QrPollResult.Expired(parsed.message.ifBlank { "二维码已过期，请刷新" })
            68 -> QrPollResult.Refused(parsed.message.ifBlank { "已在手机 QQ 上取消登录" })
            0 -> completeOAuthExchange(ticket, parsed.redirectUrl, parsed.nickname, guid)
            else -> QrPollResult.Error("扫码异常 (${parsed.code}): ${parsed.message}")
        }
    }

    private fun completeOAuthExchange(
        ticket: QrSessionTicket,
        checkSigUrl: String,
        nicknameFromPt: String,
        guid: String,
    ): QrPollResult {
        if (checkSigUrl.isBlank()) {
            return QrPollResult.Error("手机 QQ 确认成功但未返回 check_sig 跳转地址")
        }

        val flowClient = ticket.flowClient

        // Step 1: 逐跳跟随 check_sig，按域名收集 graph.qq.com 的 p_skey / skey / uin
        var nextUrl: String? = checkSigUrl
        var hops = 0
        while (!nextUrl.isNullOrBlank() && hops < 5) {
            val cur = nextUrl
            val r = QqHttp.execute(
                url = cur,
                method = "GET",
                referer = "",
                origin = null,
                ua = QqHttp.WEB_UA,
                customClient = flowClient,
            )
            val loc = r.location
            nextUrl = if (!loc.isNullOrBlank() && r.code in 300..399) {
                runCatching { URI(cur).resolve(loc).toString() }.getOrDefault(loc)
            } else {
                null
            }
            hops++
        }

        val pSkey = ticket.cookieJar.findCookie("p_skey", "graph.qq.com")
            ?: ticket.cookieJar.findCookie("p_skey")
            ?: ticket.cookieJar.findCookie("skey")
            ?: ""

        if (pSkey.isBlank()) {
            return QrPollResult.Error("check_sig 未下发 p_skey（可能触发账号风控），可改用「QQ音乐 App 扫码」或「导入 Cookie」")
        }

        // Step 2: graph.qq.com/oauth2.0/authorize 换取 authorization code
        // 关键：Referer 与 Origin 必须为 graph.qq.com，不能传 y.qq.com
        val gtk = getGtk(pSkey)
        val form = listOf(
            "response_type" to "code",
            "client_id" to CLIENT_ID,
            "redirect_uri" to REDIRECT_URI,
            "scope" to "get_user_info,get_app_friends",
            "state" to "state",
            "switch" to "",
            "from_ptlogin" to "1",
            "src" to "1",
            "update_auth" to "1",
            "openapi" to "1010_1030",
            "g_tk" to gtk.toString(),
            "auth_time" to System.currentTimeMillis().toString(),
            "ui" to guid,
        ).joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

        val authResp = QqHttp.postForm(
            url = "https://graph.qq.com/oauth2.0/authorize",
            formBody = form,
            referer = "https://graph.qq.com/oauth2.0/show",
            origin = "https://graph.qq.com",
            ua = QqHttp.WEB_UA,
            customClient = flowClient,
        )

        val location = authResp.location ?: ""
        val code = extractAuthCode(location, if (location.isBlank()) authResp.text else "")

        if (code.isBlank()) {
            val hostHint = runCatching { Uri.parse(location).host ?: "" }.getOrDefault("")
            return QrPollResult.Error("OAuth 授权未返回 code (HTTP ${authResp.code}, host=$hostHint)，可改用「QQ音乐 App 扫码」")
        }

        // Step 3: 用 code 向 QQConnectLogin.LoginServer.QQLogin 换取 QQ 音乐 qm_keyst / uin
        val reqPayload = JSONObject()
            .put(
                "comm",
                JSONObject()
                    .put("g_tk", gtk)
                    .put("g_tk_new_20200303", gtk)
                    .put("platform", "yqq.json")
                    .put("format", "json")
                    .put("inCharset", "utf-8")
                    .put("outCharset", "utf-8")
                    .put("notice", 0)
                    .put("need_new_code", 1)
                    .put("chid", "0")
                    .put("ct", 24)
                    .put("cv", 4747474),
            )
            .put(
                "req_0",
                JSONObject()
                    .put("module", "QQConnectLogin.LoginServer")
                    .put("method", "QQLogin")
                    .put("param", JSONObject().put("code", code)),
            )

        val musicCookies = ticket.cookieJar.snapshotFlatMap("u.y.qq.com")
        val musicCookieHeader = musicCookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        val loginResp = QqHttp.postJson(
            url = "https://u.y.qq.com/cgi-bin/musicu.fcg",
            jsonBody = reqPayload.toString(),
            cookie = musicCookieHeader.ifBlank { null },
            referer = "https://y.qq.com/",
            origin = "https://y.qq.com",
            ua = QqHttp.WEB_UA,
        )

        return parseCgiLoginResult(
            resp = loginResp,
            guid = guid,
            fallbackNickname = nicknameFromPt,
            defaultLoginType = "2",
            loginSource = "qq_web_qr",
            stageLabel = "QQLogin",
        )
    }

    /** 统一解析 QQConnectLogin.LoginServer.QQLogin 与 music.login.LoginServer.Login 的换票响应。 */
    internal fun parseCgiLoginResult(
        resp: HttpResponseData,
        guid: String,
        fallbackNickname: String = "",
        defaultLoginType: String = "2",
        loginSource: String,
        stageLabel: String,
        extraCookies: Map<String, String> = emptyMap(),
    ): QrPollResult {
        val root = runCatching { JSONObject(resp.text) }.getOrNull()
            ?: return QrPollResult.Error("$stageLabel 响应非 JSON (HTTP ${resp.code})")
        val req0 = root.optJSONObject("req_0")
        val data = req0?.optJSONObject("data") ?: JSONObject()

        val mergedCookies = LinkedHashMap<String, String>()
        extraCookies.forEach { (k, v) -> if (v.isNotBlank()) mergedCookies[k] = v }
        mergedCookies.putAll(resp.setCookies)

        val uin = data.optString("str_musicid")
            .ifBlank { data.optLong("musicid", 0L).takeIf { it > 0L }?.toString() ?: "" }
            .ifBlank { mergedCookies["uin"] ?: "" }
            .ifBlank { mergedCookies["qqmusic_uin"] ?: "" }
            .ifBlank { mergedCookies["wxuin"] ?: "" }
            .trim()
            .removePrefix("o")
            .trimStart('0')

        val qmKeyst = data.optString("musickey")
            .ifBlank { mergedCookies["qm_keyst"] ?: "" }
            .ifBlank { mergedCookies["qqmusic_key"] ?: "" }
            .ifBlank { mergedCookies["musickey"] ?: "" }
            .trim()

        if (uin.isBlank() || qmKeyst.isBlank()) {
            val errCode = data.optInt("code", req0?.optInt("code", -1) ?: -1)
            return QrPollResult.Error("$stageLabel 未签发有效凭据 (${classifyErrorCode(errCode)})")
        }

        val refreshKey = data.optString("refresh_key")
            .ifBlank { mergedCookies["refresh_key"] ?: "" }
            .ifBlank { mergedCookies["psrf_qqrefresh_token"] ?: "" }
        val refreshToken = data.optString("refresh_token")
            .ifBlank { mergedCookies["refresh_token"] ?: "" }
            .ifBlank { mergedCookies["psrf_qqaccess_token"] ?: "" }
        val openid = data.optString("openid")
            .ifBlank { mergedCookies["openid"] ?: "" }
            .ifBlank { mergedCookies["psrf_qqopenid"] ?: "" }
        val accessToken = data.optString("access_token")
            .ifBlank { mergedCookies["access_token"] ?: "" }
        val loginType = data.optString("loginType")
            .ifBlank { mergedCookies["tmeLoginType"] ?: "" }
            .ifBlank { defaultLoginType }
        val nick = data.optString("nick").ifBlank { fallbackNickname }
        val head = data.optString("headurl")

        mergedCookies["uin"] = uin
        mergedCookies["o_cookie"] = uin
        mergedCookies["qqmusic_uin"] = uin
        mergedCookies["musicid"] = uin
        mergedCookies["qm_keyst"] = qmKeyst
        mergedCookies["qqmusic_key"] = qmKeyst
        mergedCookies["musickey"] = qmKeyst
        mergedCookies["guid"] = guid
        mergedCookies["pgv_pvid"] = guid
        mergedCookies["tmeAppID"] = "qqmusic"
        mergedCookies["tmeLoginType"] = loginType
        if (refreshKey.isNotBlank()) {
            mergedCookies["refresh_key"] = refreshKey
            mergedCookies["psrf_qqrefresh_token"] = refreshKey
        }
        if (refreshToken.isNotBlank()) {
            mergedCookies["refresh_token"] = refreshToken
            mergedCookies["psrf_qqaccess_token"] = refreshToken
        }
        if (accessToken.isNotBlank()) mergedCookies["access_token"] = accessToken
        if (openid.isNotBlank()) {
            mergedCookies["openid"] = openid
            mergedCookies["psrf_qqopenid"] = openid
        }
        data.optString("unionid").takeIf { it.isNotBlank() }?.let { mergedCookies["psrf_qqunionid"] = it }

        return QrPollResult.Success(
            uin = uin,
            qmKeyst = qmKeyst,
            nickname = nick,
            avatarUrl = head,
            refreshKey = refreshKey,
            refreshToken = refreshToken,
            cookies = mergedCookies,
            loginSource = loginSource,
        )
    }

    /** 尝试静默续期：先按 QQLogin 路径，再回退到 music.login.LoginServer refresh-token 路径。 */
    fun tryRefreshSession(session: SessionState): Result<SessionState> {
        if (!session.isLoggedIn) {
            return Result.failure(IllegalStateException("当前未登录"))
        }

        val loginType = session.cookies["tmeLoginType"]
            ?: if (session.qmKeyst.startsWith("W_X")) "1" else "2"

        // 路线 1：QQ 互联 / 非微信账号，先用 QQConnectLogin.LoginServer.QQLogin（签名与非签名各试一次）
        if (loginType != "1") {
            for (useSign in listOf(true, false)) {
                val res = runCatching {
                    val comm = buildAndroidComm(session.guid, session.uin, session.qmKeyst)
                    val payload = JSONObject()
                        .put("comm", comm)
                        .put(
                            "req_0",
                            JSONObject()
                                .put("module", "QQConnectLogin.LoginServer")
                                .put("method", "QQLogin")
                                .put(
                                    "param",
                                    JSONObject()
                                        .put("expired_in", 7_776_000)
                                        .put("musicid", session.uin)
                                        .put("musickey", session.qmKeyst),
                                ),
                        )
                        .toString()
                    val url = if (useSign) {
                        "https://u.y.qq.com/cgi-bin/musics.fcg?_=${System.currentTimeMillis()}&sign=${QqSign.sign(payload)}"
                    } else {
                        "https://u.y.qq.com/cgi-bin/musicu.fcg"
                    }
                    val resp = QqHttp.postJson(
                        url = url,
                        jsonBody = payload,
                        cookie = session.cookieHeader(),
                        ua = QqHttp.APP_UA,
                    )
                    extractRefreshedSession(session, resp)
                }.getOrNull()
                if (res != null) return Result.success(res)
            }
        }

        // 路线 2：QQ 音乐 App / 微信 refresh-token 续期
        val comm = buildAndroidComm(session.guid, session.uin, session.qmKeyst)
            .put("tmeLoginType", loginType.toIntOrNull() ?: 2)
        val uinLong = session.uin.toLongOrNull() ?: 0L
        val payload = JSONObject()
            .put("comm", comm)
            .put(
                "req_0",
                JSONObject()
                    .put("module", "music.login.LoginServer")
                    .put("method", "Login")
                    .put(
                        "param",
                        JSONObject()
                            .put("openid", session.cookies["openid"] ?: session.cookies["psrf_qqopenid"] ?: "")
                            .put("access_token", session.cookies["access_token"] ?: "")
                            .put("refresh_token", session.refreshToken.ifBlank { session.cookies["refresh_token"] ?: "" })
                            .put("refresh_key", session.refreshKey.ifBlank { session.cookies["refresh_key"] ?: "" })
                            .put("musickey", session.qmKeyst)
                            .put("musicid", uinLong)
                            .put("str_musicid", session.uin)
                            .put("loginMode", 2),
                    ),
            )
            .toString()

        val resp = QqHttp.postJson(
            url = "https://u.y.qq.com/cgi-bin/musicu.fcg",
            jsonBody = payload,
            cookie = session.cookieHeader(),
            ua = QqHttp.APP_UA,
        )
        val refreshed = extractRefreshedSession(session, resp)
        if (refreshed != null) {
            return Result.success(refreshed)
        }
        val errCode = runCatching {
            JSONObject(resp.text).optJSONObject("req_0")?.let { r0 ->
                r0.optJSONObject("data")?.optInt("code", r0.optInt("code", -1)) ?: r0.optInt("code", -1)
            }
        }.getOrNull()
        return Result.failure(IllegalStateException("续期未返回新的 musickey (${classifyErrorCode(errCode ?: -1)})"))
    }

    internal fun buildAndroidComm(guid: String, uin: String = "", musickey: String = ""): JSONObject {
        return JSONObject()
            .put("ct", 11)
            .put("cv", 20090008)
            .put("v", 20090008)
            .put("chid", "10003505")
            .put("tmeAppID", "qqmusic")
            .put("guid", guid)
            .apply {
                if (uin.isNotBlank() && uin != "0") put("qq", uin)
                if (musickey.isNotBlank()) put("authst", musickey)
            }
    }

    private fun extractRefreshedSession(session: SessionState, resp: HttpResponseData): SessionState? {
        val root = runCatching { JSONObject(resp.text) }.getOrNull() ?: return null
        val data = root.optJSONObject("req_0")?.optJSONObject("data") ?: JSONObject()
        val newKey = data.optString("musickey")
            .ifBlank { resp.setCookies["qm_keyst"] ?: "" }
            .ifBlank { resp.setCookies["qqmusic_key"] ?: "" }
            .trim()
        if (newKey.isBlank()) return null

        val merged = LinkedHashMap<String, String>(session.cookies)
        merged.putAll(resp.setCookies)
        merged["qm_keyst"] = newKey
        merged["qqmusic_key"] = newKey
        merged["musickey"] = newKey
        merged["guid"] = session.guid
        val newRefreshKey = data.optString("refresh_key").ifBlank { session.refreshKey }
        val newRefreshToken = data.optString("refresh_token").ifBlank { session.refreshToken }
        if (newRefreshKey.isNotBlank()) merged["refresh_key"] = newRefreshKey
        if (newRefreshToken.isNotBlank()) merged["refresh_token"] = newRefreshToken

        return session.copy(
            qmKeyst = newKey,
            refreshKey = newRefreshKey,
            refreshToken = newRefreshToken,
            cookies = merged,
            updatedAtMs = System.currentTimeMillis(),
        )
    }

    private fun extractAuthCode(location: String, body: String): String {
        val fromLoc = runCatching { Uri.parse(location).getQueryParameter("code") }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: AUTH_CODE_LOC_REGEX.find(location)?.groupValues?.getOrNull(1)
        if (!fromLoc.isNullOrBlank()) return fromLoc
        if (body.isNotBlank()) {
            val fromBody = AUTH_CODE_BODY_REGEX.find(body)?.groupValues?.getOrNull(1)
            if (!fromBody.isNullOrBlank()) return fromBody
        }
        return ""
    }

    private fun classifyErrorCode(code: Int): String = when (code) {
        104400, 104401, 1000 -> "授权已失效或已使用 code=$code"
        104604 -> "请求过于频繁 code=$code"
        20279 -> "登录设备数量已达上限 code=$code"
        20277, 20278, 20450 -> "账号受限 code=$code"
        else -> "code=$code"
    }

    private data class PtuiCB(
        val code: Int,
        val redirectUrl: String,
        val message: String,
        val nickname: String,
    )

    /**
     * 宽松解析 ptuiCB('码','0','URL','0','提示','昵称', ...)：
     * 不再把结尾锚死在固定 6 个参数，兼容新版 ptlogin2 返回的 7+ 参数、尾部空格或昵称含特殊字符。
     */
    private fun parsePtuiCB(body: String): PtuiCB? {
        val head = PTUI_CB_HEAD_REGEX.find(body)
        if (head != null) {
            val code = head.groupValues[1].toIntOrNull() ?: -1
            val redirectUrl = head.groupValues[2]
            val innerStart = body.indexOf('(', head.range.first)
            val innerEnd = body.lastIndexOf(')')
            val args = if (innerStart >= 0 && innerEnd > innerStart) {
                parseQuotedArgs(body.substring(innerStart + 1, innerEnd))
            } else {
                emptyList()
            }
            val message = args.getOrNull(4).orEmpty()
            val nickname = args.getOrNull(5).orEmpty()
            return PtuiCB(code = code, redirectUrl = redirectUrl, message = message, nickname = nickname)
        }

        // 兜底：无数字码时按文案识别
        return when {
            body.contains("已失效") -> PtuiCB(65, "", "二维码已过期，请刷新", "")
            body.contains("未扫描") || body.contains("未失效") -> PtuiCB(66, "", "等待扫码", "")
            body.contains("认证中") || body.contains("本次登录需要") -> PtuiCB(67, "", "已扫码，请在手机 QQ 上确认登录", "")
            body.contains("拒绝") -> PtuiCB(68, "", "已取消登录", "")
            body.contains("登录成功") -> {
                val url = QUOTED_URL_REGEX.find(body)?.groupValues?.getOrNull(1).orEmpty()
                PtuiCB(0, url, "登录成功", "")
            }
            else -> null
        }
    }

    /** 逐字符解析逗号分隔的单引号参数，兼容转义单引号 \'。 */
    private fun parseQuotedArgs(inner: String): List<String> {
        val out = ArrayList<String>(8)
        var i = 0
        while (i < inner.length) {
            if (inner[i] == '\'') {
                i++
                val sb = StringBuilder()
                while (i < inner.length) {
                    val ch = inner[i]
                    if (ch == '\\' && i + 1 < inner.length) {
                        sb.append(inner[i + 1])
                        i += 2
                    } else if (ch == '\'') {
                        i++
                        break
                    } else {
                        sb.append(ch)
                        i++
                    }
                }
                out += sb.toString()
            } else {
                i++
            }
        }
        return out
    }
}
