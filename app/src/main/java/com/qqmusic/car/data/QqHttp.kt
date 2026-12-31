package com.qqmusic.car.data

import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class HttpResponseData(
    val code: Int,
    val bytes: ByteArray,
    val setCookies: Map<String, String>,
    val location: String?,
) {
    /** 缓存 UTF-8 解码结果，避免调用方重复判空与 JSON 解析时二次分配整串。 */
    val text: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (bytes.isEmpty()) "" else bytes.decodeToString()
    }
}

/**
 * 按域名隔离的内存 CookieJar（读快照优化 + 严格并发安全）：
 * - 同一 Cookie 名在父域与子域同时存在时，优先返回域名最具体的一项（如 graph.qq.com > qq.com）；
 * - 写路径加 `snapshotLock` 串行重建预排序不可变快照，彻底杜绝多线程并发添加不同域名时丢失快照；
 * - 读路径按 host 后缀快速剪枝，跳过无关域名桶。
 */
class SimpleCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, ConcurrentHashMap<String, Cookie>>()
    private val snapshotLock = Any()

    @Volatile
    private var sortedAscending: List<Pair<String, ConcurrentHashMap<String, Cookie>>> = emptyList()

    private fun rebuildSortedSnapshotLocked() {
        sortedAscending = store.entries
            .map { it.key to it.value }
            .sortedBy { it.first.length }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val now = System.currentTimeMillis()
        var domainAdded = false
        for (i in cookies.indices) {
            val cookie = cookies[i]
            val domainKey = cookie.domain.trimStart('.').lowercase()
            var bucket = store[domainKey]
            if (bucket == null) {
                val created = ConcurrentHashMap<String, Cookie>()
                val prev = store.putIfAbsent(domainKey, created)
                if (prev == null) {
                    bucket = created
                    domainAdded = true
                } else {
                    bucket = prev
                }
            }
            if (cookie.value.isEmpty() || cookie.expiresAt < now) {
                bucket.remove(cookie.name)
            } else {
                bucket[cookie.name] = cookie
            }
        }
        if (domainAdded || sortedAscending.size != store.size) {
            synchronized(snapshotLock) {
                if (domainAdded || sortedAscending.size != store.size) {
                    rebuildSortedSnapshotLocked()
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val snapshot = sortedAscending
        if (snapshot.isEmpty()) return emptyList()
        val host = url.host
        val now = System.currentTimeMillis()
        var out: LinkedHashMap<String, Cookie>? = null
        for (i in snapshot.indices) {
            val (domain, bucket) = snapshot[i]
            if (!domainMatchesHost(host, domain)) continue
            bucket.values.forEach { cookie ->
                if (cookie.expiresAt >= now && cookie.matches(url)) {
                    (out ?: LinkedHashMap<String, Cookie>().also { out = it })[cookie.name] = cookie
                }
            }
        }
        val map = out ?: return emptyList()
        return if (map.isEmpty()) emptyList() else ArrayList(map.values)
    }

    fun snapshotFlatMap(hostFilter: String? = null): Map<String, String> {
        val snapshot = sortedAscending
        if (snapshot.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (i in snapshot.indices) {
            val (domain, bucket) = snapshot[i]
            if (hostFilter == null || domainMatchesHost(hostFilter, domain)) {
                bucket.values.forEach { c ->
                    if (c.value.isNotEmpty()) out[c.name] = c.value
                }
            }
        }
        return out
    }

    fun findCookie(name: String, domainContains: String? = null): String? {
        val snapshot = sortedAscending
        for (i in snapshot.lastIndex downTo 0) {
            val (domain, bucket) = snapshot[i]
            if (domainContains == null || domain.contains(domainContains, ignoreCase = true)) {
                bucket[name]?.value?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        return null
    }

    fun clear() {
        synchronized(snapshotLock) {
            store.clear()
            sortedAscending = emptyList()
        }
    }

    private fun domainMatchesHost(host: String, domain: String): Boolean {
        if (host.equals(domain, ignoreCase = true)) return true
        val diff = host.length - domain.length
        return diff > 1 &&
            host[diff - 1] == '.' &&
            host.regionMatches(diff, domain, 0, domain.length, ignoreCase = true)
    }
}

object QqHttp {
    const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    const val APP_UA = "QQMusic 20090008(android 14)"

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded".toMediaType()

    /**
     * 轻量内存 DNS 缓存（5 分钟 TTL）：消除高频封面拉取与接口请求反复走系统 getaddrinfo IPC 的 CPU 尖峰，
     * 缓存过期或空列表时透明回退系统 DNS，车机切网场景零粘滞风险。
     */
    private class CachedDns(
        private val ttlMs: Long = 5L * 60_000L,
    ) : Dns {
        private data class Entry(val addresses: List<InetAddress>, val expireAtMs: Long)
        private val cache = ConcurrentHashMap<String, Entry>()

        override fun lookup(hostname: String): List<InetAddress> {
            val now = System.currentTimeMillis()
            val hit = cache[hostname]
            if (hit != null && hit.expireAtMs > now && hit.addresses.isNotEmpty()) {
                return hit.addresses
            }
            val resolved = Dns.SYSTEM.lookup(hostname)
            if (resolved.isNotEmpty()) {
                if (cache.size > 128) cache.clear()
                cache[hostname] = Entry(resolved, now + ttlMs)
            }
            return resolved
        }

        fun clear() = cache.clear()
    }

    private val sharedDns = CachedDns()

    /** 统一调度器、内存 DNS 与长连接池（16 槽 5 分钟保活）：最大化复用 TCP+TLS 会话，削减重复 TLS 握手 CPU 尖峰。 */
    val client: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 8
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .dns(sharedDns)
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    val longPollClient: OkHttpClient by lazy {
        client.newBuilder()
            .readTimeout(35, TimeUnit.SECONDS)
            .build()
    }

    /** 大文件下载专用客户端（长读超时，独立 Dispatcher 不挤占音乐 API / 封面并发槽位）。 */
    val downloadClient: OkHttpClient by lazy {
        client.newBuilder()
            .dispatcher(Dispatcher().apply { maxRequests = 4; maxRequestsPerHost = 2 })
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    /** 复用主 client 的 Dispatcher 与连接池，消除独立 OkHttpClient 额外创建的线程组。 */
    val wsClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    fun newFlowClient(cookieJar: CookieJar, followRedirects: Boolean = false): OkHttpClient {
        return client.newBuilder()
            .cookieJar(cookieJar)
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)
            .build()
    }

    fun execute(
        url: String,
        method: String = "GET",
        cookie: String? = null,
        referer: String = "https://y.qq.com/",
        origin: String? = "https://y.qq.com",
        ua: String = WEB_UA,
        body: String? = null,
        contentType: String = "application/json; charset=utf-8",
        extraHeaders: Map<String, String> = emptyMap(),
        customClient: OkHttpClient = client,
    ): HttpResponseData {
        val rb = Request.Builder()
            .url(url)
            .header("User-Agent", ua)

        if (referer.isNotBlank()) {
            rb.header("Referer", referer)
        }
        if (!origin.isNullOrBlank()) {
            rb.header("Origin", origin)
        }
        if (!cookie.isNullOrBlank()) {
            rb.header("Cookie", cookie)
        }
        if (extraHeaders.isNotEmpty()) {
            extraHeaders.forEach { (k, v) -> rb.header(k, v) }
        }

        when {
            method.equals("POST", ignoreCase = true) -> {
                val mt = when (contentType) {
                    "application/json; charset=utf-8" -> JSON_MEDIA_TYPE
                    "application/x-www-form-urlencoded" -> FORM_MEDIA_TYPE
                    else -> contentType.toMediaType()
                }
                rb.post((body ?: "").toRequestBody(mt))
            }
            method.equals("HEAD", ignoreCase = true) -> rb.head()
            else -> rb.get()
        }

        customClient.newCall(rb.build()).execute().use { resp ->
            val rawBytes = resp.body?.bytes() ?: ByteArray(0)
            val setCookieHeaders = resp.headers("Set-Cookie")
            val setCookies = if (setCookieHeaders.isEmpty()) {
                emptyMap()
            } else {
                LinkedHashMap<String, String>(setCookieHeaders.size).also { map ->
                    for (hIdx in setCookieHeaders.indices) {
                        val header = setCookieHeaders[hIdx]
                        val semi = header.indexOf(';')
                        val pairEnd = if (semi >= 0) semi else header.length
                        val eq = header.indexOf('=')
                        if (eq in 1 until pairEnd) {
                            val k = header.substring(0, eq).trim()
                            val v = header.substring(eq + 1, pairEnd).trim()
                            if (k.isNotEmpty() && v.isNotEmpty()) {
                                map[k] = v
                            }
                        }
                    }
                }
            }
            return HttpResponseData(
                code = resp.code,
                bytes = rawBytes,
                setCookies = setCookies,
                location = resp.header("Location"),
            )
        }
    }

    fun get(
        url: String,
        cookie: String? = null,
        referer: String = "https://y.qq.com/",
        origin: String? = null,
        ua: String = WEB_UA,
        customClient: OkHttpClient = client,
    ): HttpResponseData = execute(
        url = url,
        method = "GET",
        cookie = cookie,
        referer = referer,
        origin = origin,
        ua = ua,
        customClient = customClient,
    )

    fun postJson(
        url: String,
        jsonBody: String,
        cookie: String? = null,
        referer: String = "https://y.qq.com/",
        origin: String? = "https://y.qq.com",
        ua: String = WEB_UA,
        customClient: OkHttpClient = client,
    ): HttpResponseData = execute(
        url = url,
        method = "POST",
        cookie = cookie,
        referer = referer,
        origin = origin,
        ua = ua,
        body = jsonBody,
        contentType = "application/json; charset=utf-8",
        customClient = customClient,
    )

    fun postForm(
        url: String,
        formBody: String,
        cookie: String? = null,
        referer: String = "https://y.qq.com/",
        origin: String? = "https://y.qq.com",
        ua: String = WEB_UA,
        customClient: OkHttpClient = client,
    ): HttpResponseData = execute(
        url = url,
        method = "POST",
        cookie = cookie,
        referer = referer,
        origin = origin,
        ua = ua,
        body = formBody,
        contentType = "application/x-www-form-urlencoded",
        customClient = customClient,
    )

    /** 极简 HEAD 探测：零 Body/Map 分配。 */
    fun headStatus(url: String, referer: String = "https://y.qq.com/"): Int {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", WEB_UA)
                .apply { if (referer.isNotBlank()) header("Referer", referer) }
                .head()
                .build()
            client.newCall(req).execute().use { it.code }
        }.getOrDefault(-1)
    }
}
