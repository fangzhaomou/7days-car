package com.qqmusic.car.data

import android.media.MediaCodecList
import android.util.Base64
import com.qqmusic.car.cache.AppMemoryCacheRegistry
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import javax.net.ssl.SSLException
import kotlin.math.abs

/**
 * QQ 音乐车机协议仓库：
 * - 搜索 / 联想 / 榜单（匿名可用）
 * - 个人资料 / 我的歌单 / 歌单详情（需登录态）
 * - 逐行歌词 + 译文
 * - 标准明文音频流取址（CgiGetVkey，强制 HTTPS，不涉及任何 DRM 解密）
 */
class QqMusicRepository(
    private val sessionStore: QqSessionStore,
) {
    /** 失效 songMid -> 已验证可播的同版本曲目缓存（避免重复探测与回切延迟）。 */
    private val replacementSongCache = ConcurrentHashMap<String, Song>()
    private val autoRefreshLock = Any()

    /** 仅用于单测注入网络响应/超时模拟，生产环境恒为 null。 */
    @Volatile
    internal var postMusicuForTest: ((String, String, JSONObject, Boolean, Boolean) -> JSONObject)? = null
    @Volatile
    internal var headStatusForTest: ((String) -> Int)? = null
    @Volatile
    internal var dolbySupportForTest: (() -> Boolean)? = null

    /**
     * 线程安全只读元数据短 TTL 内存 LRU 缓存（内存换 CPU）：
     * 歌单广场、新碟、榜单、专辑详情与近期搜索在 TTL 内零网络/TLS/签名/JSON 反序列化 CPU 消耗，
     * 全量接入 AppMemoryCacheRegistry 随系统内存压力分级缩容。
     */
    private class TimedLruCache<K, V>(
        private val maxEntries: Int,
        private val ttlMs: Long,
    ) {
        private data class Entry<V>(val value: V, val expireAtMs: Long)
        private val map = object : LinkedHashMap<K, Entry<V>>(maxEntries + 4, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Entry<V>>?): Boolean =
                size > maxEntries
        }

        @Synchronized
        fun get(key: K): V? {
            val e = map[key] ?: return null
            if (System.currentTimeMillis() > e.expireAtMs) {
                map.remove(key)
                return null
            }
            return e.value
        }

        @Synchronized
        fun put(key: K, value: V) {
            map[key] = Entry(value, System.currentTimeMillis() + ttlMs)
        }

        @Synchronized
        fun trimToFraction(frac: Float) {
            val target = (map.size * frac).toInt().coerceAtLeast(0)
            val iter = map.entries.iterator()
            var drop = map.size - target
            while (drop > 0 && iter.hasNext()) {
                iter.next()
                iter.remove()
                drop--
            }
        }

        @Synchronized
        fun clear() = map.clear()
    }

    private val squarePlaylistCache = TimedLruCache<String, List<PlaylistSummary>>(24, 3L * 60_000L)
    private val newAlbumCache = TimedLruCache<String, List<AlbumSummary>>(16, 3L * 60_000L)
    private val albumDetailCache = TimedLruCache<String, AlbumDetail>(48, 5L * 60_000L)
    private val chartSongsCache = TimedLruCache<String, List<Song>>(16, 3L * 60_000L)
    private val searchSongsCache = TimedLruCache<String, List<Song>>(32, 2L * 60_000L)

    init {
        AppMemoryCacheRegistry.register(
            name = "replacement_song_cache",
            isImageCache = false,
            trimToFraction = { frac ->
                val target = (replacementSongCache.size * frac).toInt()
                if (replacementSongCache.size > target) {
                    val iter = replacementSongCache.keys.iterator()
                    var drop = replacementSongCache.size - target
                    while (drop > 0 && iter.hasNext()) {
                        iter.next()
                        iter.remove()
                        drop--
                    }
                }
                squarePlaylistCache.trimToFraction(frac)
                newAlbumCache.trimToFraction(frac)
                albumDetailCache.trimToFraction(frac)
                chartSongsCache.trimToFraction(frac)
                searchSongsCache.trimToFraction(frac)
            },
            clearAll = {
                replacementSongCache.clear()
                squarePlaylistCache.clear()
                newAlbumCache.clear()
                albumDetailCache.clear()
                chartSongsCache.clear()
                searchSongsCache.clear()
            },
        )
    }

    @Volatile
    private var lastAutoRefreshMs: Long = 0L
    val defaultCharts: List<ChartInfo> = listOf(
        ChartInfo(topId = 26, title = "热歌榜", subtitle = "全站热度 Top 50"),
        ChartInfo(topId = 27, title = "新歌榜", subtitle = "近期热门新歌"),
        ChartInfo(topId = 4, title = "流行指数榜", subtitle = "实时飙升流行"),
        ChartInfo(topId = 62, title = "飙升榜", subtitle = "单日涨幅最快"),
        ChartInfo(topId = 3, title = "欧美榜", subtitle = "热门欧美流行"),
    )

    val defaultAlbumAreas: List<AlbumArea> = listOf(
        AlbumArea(id = 1, name = "内地"),
        AlbumArea(id = 2, name = "港台"),
        AlbumArea(id = 3, name = "欧美"),
        AlbumArea(id = 4, name = "韩国"),
        AlbumArea(id = 5, name = "日本"),
    )

    val defaultPlaylistCategories: List<PlaylistCategory> = listOf(
        PlaylistCategory(id = 0, name = "精选推荐"),
        PlaylistCategory(id = 3901, name = "驾驶"),
        PlaylistCategory(id = 3317, name = "官方歌单"),
        PlaylistCategory(id = 3902, name = "Chill Vibes"),
        PlaylistCategory(id = 36, name = "旅行"),
        PlaylistCategory(id = 59, name = "经典老歌"),
        PlaylistCategory(id = 3152, name = "流行"),
        PlaylistCategory(id = 45, name = "电子"),
        PlaylistCategory(id = 49, name = "轻音乐"),
        PlaylistCategory(id = 3357, name = "DJ神曲"),
        PlaylistCategory(id = 46, name = "爵士"),
        PlaylistCategory(id = 146, name = "粤语"),
    )

    private fun currentCookie(): String? {
        sessionStore.ensureCredentialsLoadedBlocking()
        return sessionStore.current.takeIf { it.isLoggedIn && it.qmKeyst.isNotBlank() }?.cookieHeader()
    }

    private fun currentGtk(): Int {
        sessionStore.ensureCredentialsLoadedBlocking()
        return sessionStore.current.cachedGtk.toInt()
    }

    /** 通用 musicu 写接口三通道重试模板（Android无签 -> Android签名 -> Web签名），统一处理 `req_0.code` 与幂等码 `80092`。 */
    private fun executeMusicuWrite(
        module: String,
        methods: List<String>,
        param: JSONObject,
        defaultError: String,
        allowIdempotent80092: Boolean = true,
        allowMissingRetCode: Boolean = false,
        onSuccessData: ((JSONObject?) -> Unit)? = null,
    ): Result<Unit> {
        var lastErr = defaultError
        for (method in methods) {
            for ((androidEnv, signed) in MUSICU_WRITE_ATTEMPTS) {
                val attempt = runCatching {
                    val root = postMusicu(
                        module = module,
                        method = method,
                        param = param,
                        useAndroid = androidEnv,
                        useSign = signed,
                    )
                    val req0 = root.optJSONObject("req_0")
                        ?: throw IllegalStateException("响应缺少 req_0")
                    val reqCode = req0.optInt("code", -1)
                    val data = req0.optJSONObject("data")
                    val retCode = data?.optInt("retCode", data.optInt("code", if (allowMissingRetCode) -1 else 0))
                        ?: if (allowMissingRetCode) -1 else 0
                    val ok = when {
                        reqCode == 0 && retCode == 0 -> true
                        allowMissingRetCode && reqCode == 0 && retCode == -1 -> true
                        allowIdempotent80092 && (reqCode == 80092 || retCode == 80092) -> true
                        else -> false
                    }
                    if (!ok) {
                        val msg = data?.optString("retMsg")?.takeIf { it.isNotBlank() }
                            ?: req0.optString("message").takeIf { it.isNotBlank() }
                            ?: "code=$reqCode, retCode=$retCode"
                        throw IllegalStateException(msg)
                    }
                    onSuccessData?.invoke(data)
                }
                if (attempt.isSuccess) return Result.success(Unit)
                lastErr = attempt.exceptionOrNull()?.message ?: lastErr
            }
        }
        return Result.failure(IllegalStateException(lastErr))
    }

    private fun buildCommJson(useAndroid: Boolean = false): JSONObject {
        sessionStore.ensureCredentialsLoadedBlocking()
        val s = sessionStore.current
        if (useAndroid) {
            return QqWebLogin.buildAndroidComm(guid = s.guid, uin = s.uin, musickey = s.qmKeyst).apply {
                s.cookies["tmeLoginType"]?.toIntOrNull()?.let { put("tmeLoginType", it) }
            }
        }
        val gtk = currentGtk()
        val uinLong = s.uin.toLongOrNull()
        return JSONObject()
            .put("uin", if (uinLong != null && uinLong > 0L) uinLong else s.uin.ifBlank { "0" })
            .put("format", "json")
            .put("inCharset", "utf-8")
            .put("outCharset", "utf-8")
            .put("notice", 0)
            .put("platform", "yqq.json")
            .put("needNewCode", 0)
            .put("need_new_code", 1)
            .put("chid", "0")
            .put("g_tk", gtk)
            .put("g_tk_new_20200303", gtk)
            .put("ct", 24)
            .put("cv", 4747474)
            .put("guid", s.guid)
    }

    private fun postMusicu(
        module: String,
        method: String,
        param: JSONObject,
        useAndroid: Boolean = false,
        useSign: Boolean = true,
    ): JSONObject {
        postMusicuForTest?.let { override ->
            return override(module, method, param, useAndroid, useSign)
        }
        val payload = JSONObject()
            .put("comm", buildCommJson(useAndroid = useAndroid))
            .put(
                "req_0",
                JSONObject()
                    .put("module", module)
                    .put("method", method)
                    .put("param", param),
            )
            .toString()
        val url = if (useSign) {
            val sign = QqSign.sign(payload)
            "https://u.y.qq.com/cgi-bin/musics.fcg?sign=$sign&_=${System.currentTimeMillis()}"
        } else {
            "https://u.y.qq.com/cgi-bin/musicu.fcg"
        }
        val resp = QqHttp.postJson(
            url = url,
            jsonBody = payload,
            cookie = currentCookie(),
            ua = if (useAndroid) QqHttp.APP_UA else QqHttp.WEB_UA,
        )
        return JSONObject(resp.text)
    }

    // ---- 搜索与联想 ------------------------------------------------------------

    fun searchSongs(keyword: String, page: Int = 1, pageSize: Int = 30): List<Song> {
        val q = keyword.trim()
        if (q.isEmpty()) return emptyList()
        val cacheKey = "${q.lowercase(Locale.ROOT)}:$page:$pageSize"
        searchSongsCache.get(cacheKey)?.let { return it }

        // 优先走新版桌面搜索接口 (ct=19, cv=2201)：响应快 (~200ms)、带完整 file.media_mid，避免 client_search_cp 偶发 500
        val desktopRes = runCatching {
            val s = sessionStore.current
            val uinLong = s.uin.toLongOrNull()
            val payload = JSONObject()
                .put(
                    "comm",
                    JSONObject()
                        .put("ct", 19)
                        .put("cv", 2201)
                        .put("guid", s.guid)
                        .put("uin", if (uinLong != null && uinLong > 0L) uinLong else 0),
                )
                .put(
                    "req_0",
                    JSONObject()
                        .put("module", "music.search.SearchCgiService")
                        .put("method", "DoSearchForQQMusicDesktop")
                        .put(
                            "param",
                            JSONObject()
                                .put("query", q)
                                .put("page_num", page)
                                .put("num_per_page", pageSize)
                                .put("search_type", 0)
                                .put("grp", 1),
                        ),
                )
                .toString()
            val resp = QqHttp.postJson(
                url = "https://u.y.qq.com/cgi-bin/musicu.fcg",
                jsonBody = payload,
                cookie = currentCookie(),
            )
            val list = JSONObject(resp.text)
                .optJSONObject("req_0")
                ?.optJSONObject("data")
                ?.optJSONObject("body")
                ?.optJSONObject("song")
                ?.optJSONArray("list")
            if (list != null && list.length() > 0) parseSongArray(list) else emptyList()
        }.getOrDefault(emptyList())

        if (desktopRes.isNotEmpty()) {
            searchSongsCache.put(cacheKey, desktopRes)
            return desktopRes
        }

        // 兜底：旧版 client_search_cp（匿名请求避免触发限流）
        val encoded = URLEncoder.encode(q, "UTF-8")
        val url = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp" +
            "?w=$encoded&p=$page&n=$pageSize&format=json&new_json=1"
        val resp = QqHttp.get(url = url, cookie = null)
        if (resp.code != 200 || resp.text.isBlank()) return emptyList()
        val list = JSONObject(resp.text)
            .optJSONObject("data")
            ?.optJSONObject("song")
            ?.optJSONArray("list") ?: return emptyList()
        val fallback = parseSongArray(list)
        if (fallback.isNotEmpty()) searchSongsCache.put(cacheKey, fallback)
        return fallback
    }

    /** 搜索公开歌单（DoSearchForQQMusicDesktop, search_type=3）。 */
    fun searchPlaylists(keyword: String, page: Int = 1, pageSize: Int = 24): List<PlaylistSummary> {
        val q = keyword.trim()
        if (q.isEmpty()) return emptyList()
        return runCatching {
            val s = sessionStore.current
            val uinLong = s.uin.toLongOrNull()
            val payload = JSONObject()
                .put(
                    "comm",
                    JSONObject()
                        .put("ct", 19)
                        .put("cv", 2201)
                        .put("guid", s.guid)
                        .put("uin", if (uinLong != null && uinLong > 0L) uinLong else 0),
                )
                .put(
                    "req_0",
                    JSONObject()
                        .put("module", "music.search.SearchCgiService")
                        .put("method", "DoSearchForQQMusicDesktop")
                        .put(
                            "param",
                            JSONObject()
                                .put("query", q)
                                .put("page_num", page)
                                .put("num_per_page", pageSize)
                                .put("search_type", 3)
                                .put("grp", 1),
                        ),
                )
                .toString()
            val resp = QqHttp.postJson(
                url = "https://u.y.qq.com/cgi-bin/musicu.fcg",
                jsonBody = payload,
                cookie = currentCookie(),
            )
            val list = JSONObject(resp.text)
                .optJSONObject("req_0")
                ?.optJSONObject("data")
                ?.optJSONObject("body")
                ?.optJSONObject("songlist")
                ?.optJSONArray("list") ?: return@runCatching emptyList()

            val out = ArrayList<PlaylistSummary>(list.length())
            for (i in 0 until list.length()) {
                val obj = list.optJSONObject(i) ?: continue
                val id = obj.optString("dissid").ifBlank { obj.optString("docid") }.trim()
                if (id.isBlank() || id == "0") continue
                val title = unescapeHtmlEntities(obj.optString("dissname").trim())
                val cover = normalizeHttps(obj.optString("imgurl"))
                val creator = unescapeHtmlEntities(obj.optJSONObject("creator")?.optString("name").orEmpty().trim())
                val songCount = obj.optInt("song_count", 0)
                val listenStr = obj.optString("listennumstr").ifBlank { formatPlayCount(obj.optLong("listennum", 0L)) }
                out += PlaylistSummary(
                    id = id,
                    title = title.ifBlank { "歌单 $id" },
                    coverUrl = cover,
                    songCount = songCount,
                    subtitle = listOfNotNull(
                        creator.takeIf { it.isNotBlank() },
                        listenStr.takeIf { it.isNotBlank() }?.let { "${it}播放" },
                    ).joinToString(" · "),
                    creatorName = creator,
                    playCountText = listenStr,
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    /** 搜索专辑（DoSearchForQQMusicDesktop, search_type=2）。 */
    fun searchAlbums(keyword: String, page: Int = 1, pageSize: Int = 24): List<AlbumSummary> {
        val q = keyword.trim()
        if (q.isEmpty()) return emptyList()
        return runCatching {
            val s = sessionStore.current
            val uinLong = s.uin.toLongOrNull()
            val payload = JSONObject()
                .put(
                    "comm",
                    JSONObject()
                        .put("ct", 19)
                        .put("cv", 2201)
                        .put("guid", s.guid)
                        .put("uin", if (uinLong != null && uinLong > 0L) uinLong else 0),
                )
                .put(
                    "req_0",
                    JSONObject()
                        .put("module", "music.search.SearchCgiService")
                        .put("method", "DoSearchForQQMusicDesktop")
                        .put(
                            "param",
                            JSONObject()
                                .put("query", q)
                                .put("page_num", page)
                                .put("num_per_page", pageSize)
                                .put("search_type", 2)
                                .put("grp", 1),
                        ),
                )
                .toString()
            val resp = QqHttp.postJson(
                url = "https://u.y.qq.com/cgi-bin/musicu.fcg",
                jsonBody = payload,
                cookie = currentCookie(),
            )
            val list = JSONObject(resp.text)
                .optJSONObject("req_0")
                ?.optJSONObject("data")
                ?.optJSONObject("body")
                ?.optJSONObject("album")
                ?.optJSONArray("list") ?: return@runCatching emptyList()

            val out = ArrayList<AlbumSummary>(list.length())
            val seen = HashSet<String>()
            for (i in 0 until list.length()) {
                val obj = list.optJSONObject(i) ?: continue
                val mid = obj.optString("albumMID").ifBlank { obj.optString("albumMid") }.trim()
                if (mid.isBlank() || !seen.add(mid)) continue
                val id = obj.optLong("albumID", obj.optLong("albumId", 0L))
                val title = unescapeHtmlEntities(obj.optString("albumName").trim())
                val singerArr = obj.optJSONArray("singer_list")
                val artists = buildString {
                    if (singerArr != null && singerArr.length() > 0) {
                        for (j in 0 until singerArr.length()) {
                            val name = unescapeHtmlEntities(singerArr.optJSONObject(j)?.optString("name").orEmpty().trim())
                            if (name.isNotBlank()) {
                                if (isNotEmpty()) append(" / ")
                                append(name)
                            }
                        }
                    }
                    if (isEmpty()) {
                        append(unescapeHtmlEntities(obj.optString("singerName").trim()))
                    }
                }
                val pubTime = obj.optString("publicTime").trim()
                val songCnt = obj.optInt("song_count", 0)
                val hdCover = "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg"
                out += AlbumSummary(
                    mid = mid,
                    id = id,
                    title = title.ifBlank { "未知专辑" },
                    artists = artists,
                    coverUrl = hdCover,
                    publishDate = pubTime,
                    songCount = songCnt,
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    /** 新碟首发（newalbum.NewAlbumServer.get_new_album_info，按地区 areaId=1..5 筛选）。 */
    fun getNewAlbums(
        areaId: Int = 1,
        page: Int = 1,
        pageSize: Int = 24,
        forceRefresh: Boolean = false,
    ): List<AlbumSummary> {
        val cacheKey = "$areaId:$page:$pageSize"
        if (!forceRefresh) {
            newAlbumCache.get(cacheKey)?.let { return it }
        }
        val result = runCatching {
            val root = postMusicu(
                module = "newalbum.NewAlbumServer",
                method = "get_new_album_info",
                param = JSONObject()
                    .put("area", areaId.coerceIn(1, 5))
                    .put("sin", ((page - 1) * pageSize).coerceAtLeast(0))
                    .put("num", pageSize.coerceIn(6, 40)),
                useAndroid = false,
                useSign = false,
            )
            val list = root.optJSONObject("req_0")
                ?.optJSONObject("data")
                ?.optJSONArray("albums") ?: return@runCatching emptyList()
            val out = ArrayList<AlbumSummary>(list.length())
            val seen = HashSet<String>()
            for (i in 0 until list.length()) {
                val obj = list.optJSONObject(i) ?: continue
                val mid = obj.optString("mid").trim()
                if (mid.isBlank() || !seen.add(mid)) continue
                val id = obj.optLong("id", 0L)
                val title = unescapeHtmlEntities(obj.optString("name").trim())
                val singers = obj.optJSONArray("singers")
                val artists = buildString {
                    if (singers != null) {
                        for (j in 0 until singers.length()) {
                            val name = unescapeHtmlEntities(singers.optJSONObject(j)?.optString("name").orEmpty().trim())
                            if (name.isNotBlank()) {
                                if (isNotEmpty()) append(" / ")
                                append(name)
                            }
                        }
                    }
                }
                val releaseDate = obj.optString("release_time").trim()
                val company = unescapeHtmlEntities(
                    obj.optJSONObject("company")?.optString("name").orEmpty().trim()
                        .ifBlank { obj.optJSONObject("companyshow")?.optString("name").orEmpty().trim() }
                )
                val ex = obj.optJSONObject("ex")
                val trackNums = ex?.optInt("track_nums", 0) ?: 0
                val desc = unescapeHtmlEntities(ex?.optString("desc").orEmpty().trim())
                out += AlbumSummary(
                    mid = mid,
                    id = id,
                    title = title.ifBlank { "新碟专辑" },
                    artists = artists,
                    coverUrl = "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg",
                    publishDate = releaseDate,
                    songCount = trackNums,
                    company = company,
                    description = desc,
                )
            }
            out
        }.getOrDefault(emptyList())
        if (result.isNotEmpty()) newAlbumCache.put(cacheKey, result)
        return result
    }

    /**
     * 拉取完整专辑详情与原曲序曲目列表（单次 musicu 批量双请求：GetAlbumDetail + GetAlbumSongList，
     * 完整保留 VIP / 臻品母带 / Hi-Res / 全景声 / 杜比 / FLAC 音质元数据；附旧版 CGI 兜底）。
     */
    fun getAlbumDetail(
        albumMid: String,
        fallbackHint: AlbumSummary? = null,
        forceRefresh: Boolean = false,
    ): AlbumDetail {
        val mid = albumMid.trim()
        if (mid.isEmpty()) {
            return AlbumDetail(
                album = fallbackHint ?: AlbumSummary(mid = "", title = "未知专辑"),
                songs = emptyList(),
            )
        }
        if (!forceRefresh) {
            albumDetailCache.get(mid)?.let { cached ->
                return if (fallbackHint != null && cached.album.isCollected != fallbackHint.isCollected) {
                    cached.copy(album = cached.album.copy(isCollected = fallbackHint.isCollected))
                } else {
                    cached
                }
            }
        }

        val fromMusicu = runCatching {
            val payload = JSONObject()
                .put("comm", buildCommJson(useAndroid = false))
                .put(
                    "detail",
                    JSONObject()
                        .put("module", "music.musichallAlbum.AlbumInfoServer")
                        .put("method", "GetAlbumDetail")
                        .put("param", JSONObject().put("albumMid", mid)),
                )
                .put(
                    "songs",
                    JSONObject()
                        .put("module", "music.musichallAlbum.AlbumSongList")
                        .put("method", "GetAlbumSongList")
                        .put(
                            "param",
                            JSONObject()
                                .put("albumMid", mid)
                                .put("begin", 0)
                                .put("num", 120)
                                .put("order", 2),
                        ),
                )
                .toString()
            val resp = QqHttp.postJson(
                url = "https://u.y.qq.com/cgi-bin/musicu.fcg",
                jsonBody = payload,
                cookie = currentCookie(),
            )
            val root = JSONObject(resp.text)

            val detailData = root.optJSONObject("detail")?.optJSONObject("data")
            val basicInfo = detailData?.optJSONObject("basicInfo")
            val companyName = unescapeHtmlEntities(
                detailData?.optJSONObject("company")?.optString("name").orEmpty().trim()
            )
            val singerArr = detailData?.optJSONObject("singer")?.optJSONArray("singerList")
            val artists = buildString {
                if (singerArr != null) {
                    for (i in 0 until singerArr.length()) {
                        val name = unescapeHtmlEntities(singerArr.optJSONObject(i)?.optString("name").orEmpty().trim())
                        if (name.isNotBlank()) {
                            if (isNotEmpty()) append(" / ")
                            append(name)
                        }
                    }
                }
            }

            val songsData = root.optJSONObject("songs")?.optJSONObject("data")
            val rawList = songsData?.optJSONArray("songList")
            val unwrapped = JSONArray()
            if (rawList != null) {
                for (i in 0 until rawList.length()) {
                    val item = rawList.optJSONObject(i) ?: continue
                    val info = item.optJSONObject("songInfo") ?: item
                    unwrapped.put(info)
                }
            }
            val parsedSongs = if (unwrapped.length() > 0) parseSongArray(unwrapped) else emptyList()
            val totalNum = songsData?.optInt("totalNum", parsedSongs.size) ?: parsedSongs.size

            val resolvedTitle = unescapeHtmlEntities(basicInfo?.optString("albumName").orEmpty().trim())
                .ifBlank { fallbackHint?.title.orEmpty() }
                .ifBlank { parsedSongs.firstOrNull()?.albumName.orEmpty() }
                .ifBlank { "专辑 $mid" }
            val resolvedArtists = artists
                .ifBlank { fallbackHint?.artists.orEmpty() }
                .ifBlank { parsedSongs.firstOrNull()?.artists.orEmpty() }
            val resolvedDate = basicInfo?.optString("publishDate").orEmpty().trim()
                .ifBlank { fallbackHint?.publishDate.orEmpty() }
            val resolvedDesc = unescapeHtmlEntities(basicInfo?.optString("desc").orEmpty().trim())
                .ifBlank { fallbackHint?.description.orEmpty() }
            val resolvedId = basicInfo?.optLong("albumID", 0L)?.takeIf { it > 0L }
                ?: fallbackHint?.id
                ?: 0L

            AlbumDetail(
                album = AlbumSummary(
                    mid = mid,
                    id = resolvedId,
                    title = resolvedTitle,
                    artists = resolvedArtists,
                    coverUrl = "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg",
                    publishDate = resolvedDate,
                    songCount = maxOf(totalNum, parsedSongs.size),
                    company = companyName.ifBlank { fallbackHint?.company.orEmpty() },
                    description = resolvedDesc,
                    isCollected = fallbackHint?.isCollected == true,
                ),
                songs = parsedSongs,
            )
        }.getOrNull()

        if (fromMusicu != null && fromMusicu.songs.isNotEmpty()) {
            albumDetailCache.put(mid, fromMusicu)
            return fromMusicu
        }

        // 兜底：旧版 fcg_v8_album_info_cp.fcg
        val fromLegacy = runCatching {
            val url = "https://c.y.qq.com/v8/fcg-bin/fcg_v8_album_info_cp.fcg" +
                "?albummid=${URLEncoder.encode(mid, "UTF-8")}&format=json&inCharset=utf8&outCharset=utf-8"
            val resp = QqHttp.get(
                url = url,
                cookie = currentCookie(),
                referer = "https://y.qq.com/n/ryqq/albumDetail/$mid",
            )
            val data = JSONObject(resp.text).optJSONObject("data") ?: return@runCatching null
            val list = data.optJSONArray("list")
            val songs = if (list != null) parseSongArray(list) else emptyList()
            AlbumDetail(
                album = AlbumSummary(
                    mid = mid,
                    id = data.optLong("id", fallbackHint?.id ?: 0L),
                    title = unescapeHtmlEntities(data.optString("name").trim())
                        .ifBlank { fallbackHint?.title ?: "专辑 $mid" },
                    artists = unescapeHtmlEntities(data.optString("singername").trim())
                        .ifBlank { fallbackHint?.artists.orEmpty() },
                    coverUrl = "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg",
                    publishDate = data.optString("aDate").trim().ifBlank { fallbackHint?.publishDate.orEmpty() },
                    songCount = maxOf(data.optInt("total", songs.size), songs.size),
                    company = unescapeHtmlEntities(data.optString("company").trim())
                        .ifBlank { fallbackHint?.company.orEmpty() },
                    description = unescapeHtmlEntities(data.optString("desc").trim())
                        .ifBlank { fallbackHint?.description.orEmpty() },
                    isCollected = fallbackHint?.isCollected == true,
                ),
                songs = songs,
            )
        }.getOrNull()

        val finalDetail = fromLegacy ?: fromMusicu ?: AlbumDetail(
            album = fallbackHint ?: AlbumSummary(mid = mid, title = "专辑 $mid"),
            songs = emptyList(),
        )
        if (finalDetail.songs.isNotEmpty()) albumDetailCache.put(mid, finalDetail)
        return finalDetail
    }

    /** 拉取「我收藏的专辑」（fcg_get_profile_order_asset.fcg reqtype=2 + AlbumFavRead.GetAlbumFavList 兜底）。 */
    fun getCollectedAlbums(): List<AlbumSummary> {
        sessionStore.ensureCredentialsLoadedBlocking()
        val s = sessionStore.current
        if (!s.isLoggedIn) return emptyList()

        // 主路径 1：Web 个人资产接口 reqtype=2（与 reqtype=3 收藏歌单同源）
        val fromWeb = runCatching {
            val url = "https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg" +
                "?ct=20&cid=205360956&userid=${URLEncoder.encode(s.uin, "UTF-8")}" +
                "&reqtype=2&sin=0&ein=200&format=json&g_tk=${currentGtk()}"
            val resp = QqHttp.get(
                url = url,
                cookie = s.cookieHeader(),
                referer = "https://y.qq.com/portal/profile.html",
            )
            val data = JSONObject(resp.text).optJSONObject("data") ?: return@runCatching emptyList()
            val arr = data.optJSONArray("albumlist")
                ?: data.optJSONArray("list")
                ?: return@runCatching emptyList()
            parseCollectedAlbumArray(arr)
        }.getOrDefault(emptyList())

        if (fromWeb.isNotEmpty()) return fromWeb

        // 兜底路径 2：music.musicasset.AlbumFavRead.GetAlbumFavList
        for (androidEnv in listOf(true, false)) {
            val fromRpc = runCatching {
                val root = postMusicu(
                    module = "music.musicasset.AlbumFavRead",
                    method = "GetAlbumFavList",
                    param = JSONObject()
                        .put("uin", s.uin)
                        .put("begin", 0)
                        .put("num", 200),
                    useAndroid = androidEnv,
                    useSign = false,
                )
                val data = root.optJSONObject("req_0")?.optJSONObject("data") ?: return@runCatching emptyList()
                val arr = data.optJSONArray("v_album")
                    ?: data.optJSONArray("albumlist")
                    ?: data.optJSONArray("list")
                    ?: return@runCatching emptyList()
                parseCollectedAlbumArray(arr)
            }.getOrDefault(emptyList())
            if (fromRpc.isNotEmpty()) return fromRpc
        }
        return emptyList()
    }

    private fun parseCollectedAlbumArray(arr: JSONArray): List<AlbumSummary> {
        val out = ArrayList<AlbumSummary>(arr.length())
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val mid = obj.optString("albummid")
                .ifBlank { obj.optString("albumMid") }
                .ifBlank { obj.optString("mid") }
                .trim()
            if (mid.isBlank() || !seen.add(mid)) continue
            val id = obj.optLong("albumid", obj.optLong("albumId", obj.optLong("id", 0L)))
            val title = unescapeHtmlEntities(
                obj.optString("albumname")
                    .ifBlank { obj.optString("albumName") }
                    .ifBlank { obj.optString("name") }
                    .trim()
            )
            val singerArr = obj.optJSONArray("singer") ?: obj.optJSONArray("singers")
            val artists = buildString {
                if (singerArr != null) {
                    for (j in 0 until singerArr.length()) {
                        val name = unescapeHtmlEntities(singerArr.optJSONObject(j)?.optString("name").orEmpty().trim())
                        if (name.isNotBlank()) {
                            if (isNotEmpty()) append(" / ")
                            append(name)
                        }
                    }
                }
                if (isEmpty()) {
                    append(
                        unescapeHtmlEntities(
                            obj.optString("singername")
                                .ifBlank { obj.optString("singerName") }
                                .trim()
                        )
                    )
                }
            }
            val pubTime = obj.optString("public_time")
                .ifBlank { obj.optString("publicTime") }
                .ifBlank { obj.optString("publishDate") }
                .ifBlank { obj.optString("ordertime") }
                .trim()
            val songCnt = obj.optInt("songnum", obj.optInt("song_count", obj.optInt("songNum", 0)))
            out += AlbumSummary(
                mid = mid,
                id = id,
                title = title.ifBlank { "收藏专辑" },
                artists = artists,
                coverUrl = "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg",
                publishDate = pubTime,
                songCount = songCnt,
                isCollected = true,
            )
        }
        return out
    }

    /** 收藏或取消收藏专辑（music.musicasset.AlbumFavWrite 多方法兼容 + 旧版 CGI 兜底）。 */
    fun setAlbumCollected(albumMid: String, albumId: Long = 0L, collect: Boolean): Result<Unit> {
        sessionStore.ensureCredentialsLoadedBlocking()
        if (!sessionStore.current.isLoggedIn) {
            return Result.failure(IllegalStateException("请先登录 QQ 音乐账号"))
        }
        val mid = albumMid.trim()
        if (mid.isEmpty()) return Result.failure(IllegalArgumentException("无效专辑 MID"))

        val methods = if (collect) listOf("FavAlbum", "AddAlbumFav") else listOf("CancelFavAlbum", "DelAlbumFav")
        val param = JSONObject()
            .put("albumMid", mid)
            .put("v_albumMid", JSONArray().put(mid))
            .apply {
                if (albumId > 0L) {
                    put("albumId", albumId)
                    put("v_albumId", JSONArray().put(albumId))
                }
            }

        val writeRes = executeMusicuWrite(
            module = "music.musicasset.AlbumFavWrite",
            methods = methods,
            param = param,
            defaultError = "收藏专辑操作失败",
        )
        if (writeRes.isSuccess) return writeRes
        val lastErr = writeRes.exceptionOrNull()?.message ?: "收藏专辑操作失败"

        // 兜底：传统 Web 收藏专辑 CGI
        val fallback = runCatching {
            val flag = if (collect) 1 else 2
            val url = "https://c.y.qq.com/folder/fcgi-bin/fcg_qm_order_album.fcg" +
                "?g_tk=${currentGtk()}&format=json&inCharset=utf8&outCharset=utf-8" +
                "&albummid=${URLEncoder.encode(mid, "UTF-8")}&flag=$flag&from=1&optype=1"
            val resp = QqHttp.get(
                url = url,
                cookie = sessionStore.current.cookieHeader(),
                referer = "https://y.qq.com/n/ryqq/albumDetail/$mid",
            )
            val code = JSONObject(resp.text).optInt("code", -1)
            if (code != 0) throw IllegalStateException("CGI code=$code")
        }
        return if (fallback.isSuccess) Result.success(Unit) else Result.failure(IllegalStateException(lastErr))
    }

    /** 歌单广场：categoryId=0 拉取精选推荐流；其余按分类 Tag ID 拉取广场歌单。 */
    fun getRecommendedPlaylists(
        categoryId: Int = 0,
        page: Int = 1,
        size: Int = 24,
        forceRefresh: Boolean = false,
    ): List<PlaylistSummary> {
        val cacheKey = "$categoryId:$page:$size"
        if (!forceRefresh) {
            squarePlaylistCache.get(cacheKey)?.let { return it }
        }
        val result = runCatching {
            if (categoryId == 0) {
                val root = postMusicu(
                    module = "music.playlist.PlaylistSquare",
                    method = "GetRecommendFeed",
                    param = JSONObject()
                        .put("From", ((page - 1) * size).coerceAtLeast(0))
                        .put("Size", size),
                    useAndroid = false,
                    useSign = false,
                )
                val list = root.optJSONObject("req_0")
                    ?.optJSONObject("data")
                    ?.optJSONArray("List") ?: return@runCatching emptyList()
                val out = ArrayList<PlaylistSummary>(list.length())
                for (i in 0 until list.length()) {
                    val basic = list.optJSONObject(i)
                        ?.optJSONObject("Playlist")
                        ?.optJSONObject("basic") ?: continue
                    val tid = basic.optLong("tid", 0L)
                    if (tid <= 0L) continue
                    val title = unescapeHtmlEntities(basic.optString("title").trim())
                    val coverObj = basic.optJSONObject("cover")
                    val cover = normalizeHttps(
                        coverObj?.optString("medium_url").orEmpty()
                            .ifBlank { coverObj?.optString("default_url").orEmpty() }
                            .ifBlank { coverObj?.optString("big_url").orEmpty() }
                    )
                    val creator = unescapeHtmlEntities(basic.optJSONObject("creator")?.optString("nick").orEmpty().trim())
                    val songCnt = basic.optInt("song_cnt", 0)
                    val playStr = formatPlayCount(basic.optLong("play_cnt", 0L))
                    out += PlaylistSummary(
                        id = tid.toString(),
                        title = title.ifBlank { "推荐歌单" },
                        coverUrl = cover,
                        songCount = songCnt,
                        subtitle = listOfNotNull(
                            creator.takeIf { it.isNotBlank() },
                            playStr.takeIf { it.isNotBlank() }?.let { "${it}播放" },
                        ).joinToString(" · "),
                        creatorName = creator,
                        playCountText = playStr,
                    )
                }
                out
            } else {
                val root = postMusicu(
                    module = "playlist.PlayListPlazaServer",
                    method = "get_playlist_by_category",
                    param = JSONObject()
                        .put("id", categoryId)
                        .put("titleid", categoryId)
                        .put("curPage", page.coerceAtLeast(1))
                        .put("size", size)
                        .put("order", 5),
                    useAndroid = false,
                    useSign = false,
                )
                val list = root.optJSONObject("req_0")
                    ?.optJSONObject("data")
                    ?.optJSONArray("v_playlist") ?: return@runCatching emptyList()
                val out = ArrayList<PlaylistSummary>(list.length())
                for (i in 0 until list.length()) {
                    val obj = list.optJSONObject(i) ?: continue
                    val tid = obj.optLong("tid", 0L)
                    if (tid <= 0L) continue
                    val title = unescapeHtmlEntities(obj.optString("title").trim())
                    val cover = normalizeHttps(
                        obj.optString("cover_url_medium")
                            .ifBlank { obj.optString("cover_url_big") }
                            .ifBlank { obj.optString("cover_url_small") }
                    )
                    val creator = unescapeHtmlEntities(
                        obj.optJSONObject("creator_info")?.optString("nick").orEmpty().trim()
                    )
                    val songIds = obj.optJSONArray("song_ids")
                    val songCnt = songIds?.length() ?: obj.optInt("song_cnt", 0)
                    val playStr = formatPlayCount(obj.optLong("access_num", 0L))
                    out += PlaylistSummary(
                        id = tid.toString(),
                        title = title.ifBlank { "分类歌单" },
                        coverUrl = cover,
                        songCount = songCnt,
                        subtitle = listOfNotNull(
                            creator.takeIf { it.isNotBlank() },
                            playStr.takeIf { it.isNotBlank() }?.let { "${it}播放" },
                        ).joinToString(" · "),
                        creatorName = creator,
                        playCountText = playStr,
                    )
                }
                out
            }
        }.getOrDefault(emptyList())
        if (result.isNotEmpty()) squarePlaylistCache.put(cacheKey, result)
        return result
    }

    fun smartbox(keyword: String): List<String> {
        val q = keyword.trim()
        if (q.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(q, "UTF-8")
        val url = "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?key=$encoded&format=json"
        val resp = QqHttp.get(url = url, cookie = currentCookie())
        val data = JSONObject(resp.text).optJSONObject("data") ?: return emptyList()
        val out = LinkedHashSet<String>()
        listOf("song", "singer", "album").forEach { section ->
            val items = data.optJSONObject(section)?.optJSONArray("itemlist") ?: return@forEach
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val name = item.optString("name").trim()
                val singer = item.optString("singer").trim()
                if (name.isNotEmpty()) {
                    out += if (section == "song" && singer.isNotEmpty()) "$name $singer" else name
                }
            }
        }
        return out.take(8)
    }

    // ---- 发现榜单（匿名即可用） ------------------------------------------------

    fun getChartSongs(
        topId: Int,
        count: Int = 50,
        forceRefresh: Boolean = false,
    ): List<Song> {
        val cacheKey = "$topId:$count"
        if (!forceRefresh) {
            chartSongsCache.get(cacheKey)?.let { return it }
        }
        val root = postMusicu(
            module = "musicToplist.ToplistInfoServer",
            method = "GetDetail",
            param = JSONObject()
                .put("topId", topId)
                .put("offset", 0)
                .put("num", count)
                .put("period", ""),
        )
        val data = root.optJSONObject("req_0")?.optJSONObject("data") ?: return emptyList()
        val songInfoList = data.optJSONArray("songInfoList")
        if (songInfoList != null && songInfoList.length() > 0) {
            val parsed = parseSongArray(songInfoList)
            if (parsed.isNotEmpty()) chartSongsCache.put(cacheKey, parsed)
            return parsed
        }
        return emptyList()
    }

    // ---- 每日 30 首 / 猜你喜欢（无限电台）/ 为你推荐 ---------------------------

    /** 按数字 songId 批量补全完整曲目信息（含 media_mid / 封面 / VIP 标记）。 */
    fun fetchTracksByIds(songIds: List<Long>): List<Song> {
        val uniqueIds = songIds.filter { it > 0L }.distinct()
        if (uniqueIds.isEmpty()) return emptyList()

        val byId = LinkedHashMap<Long, Song>()
        uniqueIds.chunked(50).forEach { batch ->
            runCatching {
                val idsArr = JSONArray()
                val typesArr = JSONArray()
                batch.forEach { id ->
                    idsArr.put(id)
                    typesArr.put(0)
                }
                val root = postMusicu(
                    module = "music.trackInfo.UniformRuleCtrl",
                    method = "CgiGetTrackInfo",
                    param = JSONObject()
                        .put("ids", idsArr)
                        .put("types", typesArr),
                    useAndroid = false,
                    useSign = false,
                )
                val tracks = root.optJSONObject("req_0")
                    ?.optJSONObject("data")
                    ?.optJSONArray("tracks")
                if (tracks != null) {
                    parseSongArray(tracks).forEach { song ->
                        if (song.id > 0L) byId[song.id] = song
                    }
                }
            }
        }
        return uniqueIds.mapNotNull { byId[it] }
    }

    /**
     * 拉取手机端首页推荐 Feed（Android comm 下返回完整 shelf 301 + shelf 207）：
     * - shelf 301: 每日30首 (subtype=510) + 新歌推荐 / 百万收藏 / 歌手漫游等入口卡 (type=500)
     * - shelf 207 (minister@*): 为你推荐 36 首歌曲卡
     */
    fun getHomeRecommendBundle(seenSongIds: List<Long> = emptyList()): HomeRecommendBundle {
        sessionStore.ensureCredentialsLoadedBlocking()
        val s = sessionStore.current
        val seenArr = JSONArray()
        seenSongIds.takeLast(80).forEach { seenArr.put(it.toString()) }

        val param = JSONObject()
            .put("direction", 0)
            .put("page", 1)
            .put("s_num", 0)
            .put("client_time", System.currentTimeMillis() / 1000L)
            .put("v_cache", JSONArray())
            .put("v_uniq", seenArr)
            .put(
                "ext",
                JSONObject()
                    .put("bluetooth", "0")
                    .put("has_login", if (s.isLoggedIn) "1" else "0"),
            )

        val root = postMusicu(
            module = "music.recommend.RecommendFeed",
            method = "get_recommend_feed",
            param = param,
            useAndroid = true,
            useSign = false,
        )
        val shelves = root.optJSONObject("req_0")
            ?.optJSONObject("data")
            ?.optJSONArray("v_shelf")
            ?: return HomeRecommendBundle()

        var daily30Id = ""
        var daily30Title = "每日30首"
        var daily30Cover = ""
        val entryCards = ArrayList<RecommendEntryCard>()
        val seenEntryIds = HashSet<String>()

        var forYouTitle = "为你推荐"
        var forYouModuleId = "minister@5@liked_songs"
        var forYouShelfId = "207"
        val forYouSongIds = ArrayList<Long>()

        for (i in 0 until shelves.length()) {
            val shelf = shelves.optJSONObject(i) ?: continue
            val shelfId = shelf.optLong("id", -1L)
            val moduleId = shelf.optJSONObject("extra_info")?.optString("moduleID").orEmpty()
            val shelfTitle = shelf.optString("title_content")
                .ifBlank { shelf.optString("title_template") }
                .trim()
            val cards = collectShelfCards(shelf)

            // 1. 首页第一排功能入口卡 (shelf 301 / recforyou@)
            if (shelfId == 301L || moduleId.startsWith("recforyou@")) {
                cards.forEach { card ->
                    val cardType = card.optInt("type", 0)
                    val subtype = card.optInt("subtype", 0)
                    val idStr = extractScalarId(card)
                    val title = card.optString("title").trim()
                    val subtitle = card.optString("subtitle").trim()
                    val cover = normalizeHttps(extractCardCover(card))
                    if (cardType == 500 && (subtype == 510 || title.contains("每日30首"))) {
                        if (idStr.toLongOrNull()?.let { it > 0L } == true) {
                            daily30Id = idStr
                        }
                        if (title.isNotBlank()) daily30Title = title
                        if (cover.isNotBlank()) daily30Cover = cover
                    } else if (
                        cardType == 500 &&
                        title.isNotBlank() &&
                        idStr.toLongOrNull()?.let { it > 0L } == true &&
                        seenEntryIds.add(idStr)
                    ) {
                        entryCards += RecommendEntryCard(
                            id = idStr,
                            title = title,
                            subtitle = subtitle,
                            coverUrl = cover,
                            subtype = subtype,
                        )
                    }
                }
            }

            // 2. 首页“为你推荐”歌曲楼层 (shelf 207 / minister@)
            if (forYouSongIds.isEmpty() && (shelfId == 207L || moduleId.startsWith("minister@"))) {
                val ids = cards.mapNotNull { c ->
                    extractScalarId(c).toLongOrNull()?.takeIf { it > 0L }
                }
                if (ids.isNotEmpty()) {
                    val cleanTitle = shelfTitle.takeIf {
                        it.isNotBlank() &&
                            !it.equals(s.nickname, ignoreCase = true) &&
                            it.length >= 3
                    }
                    if (!cleanTitle.isNullOrBlank()) forYouTitle = cleanTitle
                    if (moduleId.isNotBlank()) forYouModuleId = moduleId
                    if (shelfId > 0L) forYouShelfId = shelfId.toString()
                    forYouSongIds += ids
                }
            }
        }

        // 兜底：若登录后 shelf 301 未直接给每日30首 ID，尝试从 Mac 首页「今日私享」提取 data-rid
        if (daily30Id.isBlank() && s.isLoggedIn) {
            daily30Id = fetchDaily30PlaylistIdFromMacHome().orEmpty()
        }

        val hydratedForYou = if (forYouSongIds.isNotEmpty()) {
            fetchTracksByIds(forYouSongIds)
        } else {
            emptyList()
        }

        return HomeRecommendBundle(
            daily30PlaylistId = daily30Id,
            daily30Title = daily30Title,
            daily30CoverUrl = daily30Cover,
            entryCards = entryCards.take(6),
            forYouTitle = forYouTitle,
            forYouModuleId = forYouModuleId,
            forYouShelfId = forYouShelfId,
            forYouSongs = hydratedForYou,
        )
    }

    /** 刷新「为你推荐」单模块换一批（传上一批已看 songId 避免重复）。 */
    fun refreshForYouSongs(
        moduleId: String,
        shelfId: String,
        seenSongIds: List<Long>,
    ): List<Song> {
        val s = sessionStore.current
        val seenArr = JSONArray()
        seenSongIds.takeLast(80).forEach { seenArr.put(it.toString()) }

        val refreshed = runCatching {
            val param = JSONObject()
                .put(
                    "refresh_info",
                    JSONObject()
                        .put("ModuleID", moduleId.ifBlank { "minister@5@liked_songs" })
                        .put("ShelfID", shelfId.ifBlank { "207" }),
                )
                .put("client_time", System.currentTimeMillis() / 1000L)
                .put("v_cache", JSONArray())
                .put("v_uniq", seenArr)
                .put(
                    "ext",
                    JSONObject()
                        .put("bluetooth", "0")
                        .put("has_login", if (s.isLoggedIn) "1" else "0"),
                )
            val root = postMusicu(
                module = "music.recommend.RecommendFeed",
                method = "get_recommend_feed",
                param = param,
                useAndroid = true,
                useSign = false,
            )
            val targetId = shelfId.toLongOrNull() ?: 207L
            val shelves = root.optJSONObject("req_0")?.optJSONObject("data")?.optJSONArray("v_shelf")
                ?: return@runCatching emptyList<Song>()
            for (i in 0 until shelves.length()) {
                val sh = shelves.optJSONObject(i) ?: continue
                if (sh.optLong("id", -1L) == targetId) {
                    val ids = collectShelfCards(sh)
                        .mapNotNull { extractScalarId(it).toLongOrNull()?.takeIf { id -> id > 0L } }
                    if (ids.isNotEmpty()) return@runCatching fetchTracksByIds(ids)
                }
            }
            emptyList()
        }.getOrDefault(emptyList())

        return if (refreshed.isNotEmpty()) refreshed else getHomeRecommendBundle(seenSongIds).forYouSongs
    }

    /** 拉取「每日 30 首」完整曲目。 */
    fun getDaily30Songs(playlistId: String): List<Song> {
        val targetId = playlistId.ifBlank {
            if (sessionStore.current.isLoggedIn) fetchDaily30PlaylistIdFromMacHome().orEmpty() else ""
        }
        if (targetId.isBlank() || targetId == "0") return emptyList()
        return getPlaylistSongs(targetId)
    }

    /**
     * 拉取「猜你喜欢」电台歌曲（MbTrackRadioSvr.get_radio_track, id=99）。
     * 登录后支持按 seedSongIds 无限续拉新歌。
     */
    fun getGuessYouLike(
        seedSongIds: List<Long> = emptyList(),
        count: Int = 20,
        offset: Int = 0,
    ): List<Song> {
        val idsArr = JSONArray()
        seedSongIds.filter { it > 0L }.takeLast(30).forEach { idsArr.put(it) }
        val param = JSONObject()
            .put("id", 99)
            .put("num", count.coerceIn(5, 30))
            .put("from", offset.coerceAtLeast(0))
            .put("scene", 0)
            .put("song_ids", idsArr)

        for (androidEnv in listOf(true, false)) {
            val songs = runCatching {
                val root = postMusicu(
                    module = "music.radioProxy.MbTrackRadioSvr",
                    method = "get_radio_track",
                    param = param,
                    useAndroid = androidEnv,
                    useSign = false,
                )
                val tracks = root.optJSONObject("req_0")
                    ?.optJSONObject("data")
                    ?.optJSONArray("tracks")
                if (tracks != null && tracks.length() > 0) parseSongArray(tracks) else emptyList()
            }.getOrDefault(emptyList())
            if (songs.isNotEmpty()) return songs
        }
        return emptyList()
    }

    /** 按最近播放的 1~3 首歌曲续推风格相近曲目（AutoPlayServer.GetAutoPlayList，双端参数兼容）。 */
    fun getAutoPlaySongs(seedSongIds: List<Long>, amount: Int = 20): List<Song> {
        val seeds = seedSongIds.filter { it > 0L }.distinct().takeLast(3)
        if (seeds.isEmpty()) return emptyList()
        val vecSong = JSONArray()
        seeds.forEach { vecSong.put(it) }
        val param = JSONObject()
            .put("from", 0)
            .put("vecSong", vecSong)
            .put("amount", amount.coerceIn(5, 50))
        for (androidEnv in listOf(true, false)) {
            val songs = runCatching {
                val root = postMusicu(
                    module = "music.recommend.AutoPlayServer",
                    method = "GetAutoPlayList",
                    param = param,
                    useAndroid = androidEnv,
                    useSign = false,
                )
                val data = root.optJSONObject("req_0")?.optJSONObject("data") ?: return@runCatching emptyList()
                val arr = data.optJSONArray("vecSong")
                    ?: data.optJSONArray("tracks")
                    ?: data.optJSONArray("songlist")
                    ?: return@runCatching emptyList()
                parseSongArray(arr)
            }.getOrDefault(emptyList())
            if (songs.isNotEmpty()) return songs
        }
        return emptyList()
    }

    private fun fetchDaily30PlaylistIdFromMacHome(): String? {
        val cookie = currentCookie() ?: return null
        return runCatching {
            val resp = QqHttp.get(
                url = "https://c.y.qq.com/node/musicmac/v6/index.html",
                cookie = cookie,
                referer = "https://y.qq.com/",
                ua = "QQMusic/21",
            )
            val html = resp.text
            val marker = "今日私享"
            var searchFrom = 0
            while (true) {
                val idx = html.indexOf(marker, searchFrom)
                if (idx < 0) break
                val start = (idx - 4096).coerceAtLeast(0)
                val end = (idx + 4096).coerceAtMost(html.length)
                val window = html.substring(start, end)
                val rid = DATA_RID_REGEX
                    .findAll(window)
                    .mapNotNull { it.groupValues.getOrNull(1) }
                    .firstOrNull { (it.toLongOrNull() ?: 0L) > 0L }
                if (!rid.isNullOrBlank()) return@runCatching rid
                searchFrom = idx + marker.length
            }
            null
        }.getOrNull()
    }

    private fun collectShelfCards(shelf: JSONObject): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        val niches = shelf.optJSONArray("v_niche") ?: return out
        for (i in 0 until niches.length()) {
            val cards = niches.optJSONObject(i)?.optJSONArray("v_card") ?: continue
            for (j in 0 until cards.length()) {
                cards.optJSONObject(j)?.let { out += it }
            }
        }
        return out
    }

    private fun extractScalarId(obj: JSONObject): String {
        val raw = obj.opt("id") ?: return ""
        return when (raw) {
            is Number -> raw.toLong().toString()
            is String -> raw.trim()
            else -> ""
        }
    }

    private fun extractCardCover(card: JSONObject): String {
        val direct = card.optString("cover").trim()
        if (direct.isNotBlank()) return direct
        return card.optString("picurl")
            .ifBlank { card.optString("pic") }
            .trim()
    }

    // ---- 我的歌单（我喜欢 + 自建歌单 + 我收藏的歌单）与歌单管理（登录态） ---------

    /** 从 PlaylistBaseRead.GetPlaylistByUin 读取自建歌单真实 dirId / tid 映射。 */
    private fun fetchCreatedPlaylistsWithDirId(): List<PlaylistSummary> {
        val s = sessionStore.current
        if (!s.isLoggedIn) return emptyList()
        return runCatching {
            val root = postMusicu(
                module = "music.musicasset.PlaylistBaseRead",
                method = "GetPlaylistByUin",
                param = JSONObject().put("uin", s.uin),
                useAndroid = true,
                useSign = false,
            )
            val data = root.optJSONObject("req_0")?.optJSONObject("data") ?: return@runCatching emptyList()
            val arr = data.optJSONArray("v_playlist")
                ?: data.optJSONArray("v_dirinfo")
                ?: data.optJSONArray("list")
                ?: return@runCatching emptyList()
            val out = ArrayList<PlaylistSummary>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val dirId = item.optInt("dirId", item.optInt("dirid", 0))
                val tid = item.optLong("tid", item.optLong("dissid", 0L))
                if (tid <= 0L && dirId <= 0) continue
                val title = unescapeHtmlEntities(
                    item.optString("dirName")
                        .ifBlank { item.optString("title") }
                        .ifBlank { item.optString("name") }
                        .trim()
                )
                val isFav = dirId == 201 || title == "我喜欢"
                val cover = normalizeHttps(
                    item.optString("picUrl")
                        .ifBlank { item.optString("picurl") }
                        .ifBlank { item.optString("cover") }
                )
                val count = item.optInt("songNum", item.optInt("songnum", item.optInt("song_cnt", 0)))
                out += PlaylistSummary(
                    id = if (tid > 0L) tid.toString() else "dir_$dirId",
                    title = title.ifBlank { if (isFav) "我喜欢" else "自建歌单" },
                    coverUrl = cover,
                    songCount = count,
                    subtitle = if (count > 0) "${count}首" else "",
                    isFavorite = isFav,
                    dirId = dirId,
                    isCollected = false,
                    isOwnCreated = !isFav && dirId > 0,
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    /** 拉取「我收藏的歌单」（fcg_get_profile_order_asset.fcg, cid=205360956, reqtype=3）。 */
    fun getCollectedPlaylists(): List<PlaylistSummary> {
        sessionStore.ensureCredentialsLoadedBlocking()
        val s = sessionStore.current
        if (!s.isLoggedIn) return emptyList()
        return runCatching {
            val url = "https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg" +
                "?ct=20&cid=205360956&userid=${URLEncoder.encode(s.uin, "UTF-8")}" +
                "&reqtype=3&sin=0&ein=200&format=json&g_tk=${currentGtk()}"
            val resp = QqHttp.get(
                url = url,
                cookie = s.cookieHeader(),
                referer = "https://y.qq.com/portal/profile.html",
            )
            val data = JSONObject(resp.text).optJSONObject("data") ?: return@runCatching emptyList()
            val cdlist = data.optJSONArray("cdlist") ?: return@runCatching emptyList()
            val out = ArrayList<PlaylistSummary>(cdlist.length())
            for (i in 0 until cdlist.length()) {
                val item = cdlist.optJSONObject(i) ?: continue
                val id = item.optString("dissid").trim()
                if (id.isBlank() || id == "0") continue
                val title = unescapeHtmlEntities(item.optString("dissname").trim())
                val creator = unescapeHtmlEntities(item.optString("nickname").trim())
                val songCount = item.optInt("songnum", 0)
                val cover = normalizeHttps(item.optString("logo"))
                out += PlaylistSummary(
                    id = id,
                    title = title.ifBlank { "收藏歌单" },
                    coverUrl = cover,
                    songCount = songCount,
                    subtitle = if (creator.isNotBlank()) "by $creator" else "${songCount}首",
                    creatorName = creator,
                    isFavorite = false,
                    isCollected = true,
                    isOwnCreated = false,
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    fun getMyPlaylists(): List<PlaylistSummary> {
        sessionStore.ensureCredentialsLoadedBlocking()
        val s = sessionStore.current
        if (!s.isLoggedIn) return emptyList()

        // 4 路独立接口并发拉取（会员等级 + 自建 dirId + 主页歌单 + 收藏歌单），整体耗时由 4 RTT 压至 1 RTT
        val vipFuture: Future<*> = playlistIoPool.submit { runCatching { refreshAccountVipTier() } }
        val rpcCreatedFuture: Future<List<PlaylistSummary>> = playlistIoPool.submit<List<PlaylistSummary>> {
            fetchCreatedPlaylistsWithDirId()
        }
        val collectedFuture: Future<List<PlaylistSummary>> = playlistIoPool.submit<List<PlaylistSummary>> {
            getCollectedPlaylists()
        }

        // 当前线程直接执行主页歌单请求（无需多占线程）
        val homepageData = runCatching {
            val url = "https://c.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg" +
                "?cid=205360838&ct=20&userid=${URLEncoder.encode(s.uin, "UTF-8")}" +
                "&reqfrom=1&reqtype=0&format=json&g_tk=${currentGtk()}"
            val resp = QqHttp.get(url = url, cookie = s.cookieHeader())
            JSONObject(resp.text).optJSONObject("data")
        }.getOrNull()

        val rpcCreated = runCatching { rpcCreatedFuture.get() }.getOrDefault(emptyList())
        val collected = runCatching { collectedFuture.get() }.getOrDefault(emptyList())
        runCatching { vipFuture.get() }

        val dirIdByTid = HashMap<String, Int>(rpcCreated.size * 2)
        val dirIdByTitle = HashMap<String, Int>(rpcCreated.size * 2)
        rpcCreated.forEach { pl ->
            if (pl.dirId > 0) {
                dirIdByTid[pl.id] = pl.dirId
                dirIdByTitle[pl.title] = pl.dirId
            }
        }

        val result = ArrayList<PlaylistSummary>(rpcCreated.size + collected.size + 8)
        val seenIds = HashSet<String>((rpcCreated.size + collected.size + 8) * 2)

        if (homepageData != null) {
            homepageData.optJSONObject("creator")?.let { creator ->
                val nick = creator.optString("nick")
                val head = normalizeHttps(creator.optString("headpic"))
                if (nick.isNotBlank() || head.isNotBlank()) {
                    sessionStore.updateProfile(
                        nickname = nick.ifBlank { s.nickname },
                        avatarUrl = head.ifBlank { s.avatarUrl },
                    )
                }
            }

            val myMusic = homepageData.optJSONArray("mymusic")
            if (myMusic != null) {
                for (i in 0 until myMusic.length()) {
                    val item = myMusic.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    val title = unescapeHtmlEntities(item.optString("title").ifBlank { "我喜欢" })
                    if (id.isNotBlank() && id != "0" && seenIds.add(id)) {
                        val isFav = i == 0 || title.contains("喜欢")
                        result += PlaylistSummary(
                            id = id,
                            title = title,
                            coverUrl = normalizeHttps(item.optString("laypic")),
                            songCount = item.optInt("num0", 0),
                            subtitle = item.optString("subtitle"),
                            isFavorite = isFav,
                            dirId = if (isFav) 201 else (dirIdByTid[id] ?: 0),
                            isCollected = false,
                            isOwnCreated = false,
                        )
                    }
                }
            }

            val myDiss = homepageData.optJSONObject("mydiss")?.optJSONArray("list")
            if (myDiss != null) {
                for (i in 0 until myDiss.length()) {
                    val item = myDiss.optJSONObject(i) ?: continue
                    val id = item.optString("dissid")
                    if (id.isBlank() || !seenIds.add(id)) continue
                    val title = unescapeHtmlEntities(item.optString("title").ifBlank { "未命名歌单" })
                    val resolvedDirId = item.optInt("dirid", 0)
                        .takeIf { it > 0 }
                        ?: dirIdByTid[id]
                        ?: dirIdByTitle[title]
                        ?: 0
                    result += PlaylistSummary(
                        id = id,
                        title = title,
                        coverUrl = normalizeHttps(item.optString("picurl")),
                        songCount = parseSongCountFromSubtitle(item.optString("subtitle")),
                        subtitle = item.optString("subtitle"),
                        dirId = resolvedDirId,
                        isCollected = false,
                        isOwnCreated = true,
                    )
                }
            }
        }

        // 合并 RPC 中存在但主页尚未刷出的新建自建歌单（O(1) HashSet 查重）
        rpcCreated.forEach { pl ->
            if (!pl.id.startsWith("dir_") && seenIds.add(pl.id)) {
                result += pl
            }
        }

        // 合并「我收藏的歌单」（O(1) HashSet 查重）
        collected.forEach { pl ->
            if (seenIds.add(pl.id)) {
                result += pl
            }
        }
        return result
    }

    /**
     * 调用官方 `VipLogin.VipLoginInter.vip_login_base` 实时查询当前登录账号的真实会员分级：
     * - `svip > 0` → [AccountVipTier.SVIP]（超级会员，解锁全部 9 档音质）
     * - `identity` 任意绿钻/豪华绿钻/音乐包/家庭组/情侣/星级会员标志 > 0 → [AccountVipTier.VIP]
     * - 有效响应且全部会员标志均为 0 → [AccountVipTier.FREE]
     * - 网络或接口异常 → 保守保留原状态不误隐藏音质。
     */
    fun refreshAccountVipTier(): Pair<AccountVipTier, Int>? {
        sessionStore.ensureCredentialsLoadedBlocking()
        val s = sessionStore.current
        if (!s.isLoggedIn) {
            sessionStore.updateVipInfo(AccountVipTier.FREE, 0)
            return AccountVipTier.FREE to 0
        }
        val attempts = listOf(
            true to true,
            false to false,
        )
        for ((useAndroid, useSign) in attempts) {
            val parsed = runCatching {
                val root = postMusicu(
                    module = "VipLogin.VipLoginInter",
                    method = "vip_login_base",
                    param = JSONObject(),
                    useAndroid = useAndroid,
                    useSign = useSign,
                )
                val req0 = root.optJSONObject("req_0") ?: return@runCatching null
                if (req0.optInt("code", -1) != 0) return@runCatching null
                val data = req0.optJSONObject("data") ?: return@runCatching null
                val identity = data.optJSONObject("identity")
                val userinfo = data.optJSONObject("userinfo")
                val hasValidStructure = identity != null ||
                    userinfo != null ||
                    data.has("svip") ||
                    data.has("maxDirNum") ||
                    data.has("max_dir_num") ||
                    data.has("maxdirnum")
                if (!hasValidStructure) return@runCatching null

                val svip = data.optInt("svip", 0)
                val star = data.optInt("star", 0)
                val ystar = data.optInt("ystar", 0)
                val vip = identity?.optInt("vip", 0) ?: 0
                val hugeVip = identity?.optInt("HugeVip", 0) ?: 0
                val yearFlag = identity?.optInt("yearflag", 0) ?: 0
                val hugeYearFlag = identity?.optInt("HugeYearFlag", 0) ?: 0
                val eight = identity?.optInt("eight", 0) ?: 0
                val twelve = identity?.optInt("twelve", 0) ?: 0
                val groupVip = identity?.optInt("GroupVipFlag", 0) ?: 0
                val cpLover = identity?.optInt("CPLoverFlag", 0) ?: 0
                val childVip = identity?.optInt("ChildVip", 0) ?: 0
                val expVip = identity?.optInt("ExpVip", 0) ?: 0
                val adVip = identity?.optInt("AdVipFlag", 0) ?: 0
                val level = maxOf(
                    identity?.optInt("level", 0) ?: 0,
                    userinfo?.optInt("music_level", 0) ?: 0,
                ).coerceAtLeast(0)

                val tier = when {
                    svip > 0 -> AccountVipTier.SVIP
                    vip > 0 || hugeVip > 0 || yearFlag > 0 || hugeYearFlag > 0 ||
                        eight > 0 || twelve > 0 || groupVip > 0 || cpLover > 0 ||
                        childVip > 0 || expVip > 0 || adVip > 0 || star > 0 || ystar > 0 -> AccountVipTier.VIP
                    else -> AccountVipTier.FREE
                }
                tier to level
            }.getOrNull()

            if (parsed != null) {
                sessionStore.updateVipInfo(parsed.first, parsed.second)
                return parsed
            }
        }
        return null
    }

    /** 新建自建歌单（music.musicasset.PlaylistBaseWrite.AddPlaylist）。 */
    fun createPlaylist(name: String): Result<PlaylistSummary> {
        sessionStore.ensureCredentialsLoadedBlocking()
        val cleanName = name.trim()
        if (cleanName.isEmpty()) {
            return Result.failure(IllegalArgumentException("歌单名称不能为空"))
        }
        if (!sessionStore.current.isLoggedIn) {
            return Result.failure(IllegalStateException("请先登录 QQ 音乐账号"))
        }
        val param = JSONObject()
            .put("dirName", cleanName)
            .put("bFmtUtf8", true)
            .put("dirShow", 1)

        var created: PlaylistSummary? = null
        val res = executeMusicuWrite(
            module = "music.musicasset.PlaylistBaseWrite",
            methods = listOf("AddPlaylist"),
            param = param,
            defaultError = "创建歌单失败",
            allowIdempotent80092 = false,
            allowMissingRetCode = true,
        ) { data ->
            val dirId = data?.optInt("dirId", data.optInt("dirid", 0)) ?: 0
            val tid = data?.optLong("tid", data.optLong("dissid", 0L)) ?: 0L
            created = PlaylistSummary(
                id = if (tid > 0L) tid.toString() else "dir_$dirId",
                title = cleanName,
                songCount = 0,
                dirId = dirId,
                isOwnCreated = true,
            )
        }
        return res.map { created!! }
    }

    /** 删除自建歌单（music.musicasset.PlaylistBaseWrite.DelPlaylist）。 */
    fun deletePlaylist(playlist: PlaylistSummary): Result<Unit> {
        sessionStore.ensureCredentialsLoadedBlocking()
        if (!sessionStore.current.isLoggedIn) {
            return Result.failure(IllegalStateException("请先登录 QQ 音乐账号"))
        }
        if (playlist.isFavorite || playlist.isCollected) {
            return Result.failure(IllegalStateException("仅支持删除自建歌单"))
        }
        val resolvedDirId = resolveDirIdForPlaylist(playlist)
        if (resolvedDirId <= 0) {
            return Result.failure(IllegalStateException("未获取到该歌单的目录 ID，请先刷新歌单重试"))
        }
        val param = JSONObject()
            .put("dirId", resolvedDirId)
            .put("dirName", playlist.title)
            .put("bFmtUtf8", true)

        return executeMusicuWrite(
            module = "music.musicasset.PlaylistBaseWrite",
            methods = listOf("DelPlaylist"),
            param = param,
            defaultError = "删除歌单失败",
            allowIdempotent80092 = false,
        )
    }

    /** 向任意自建歌单添加或移除歌曲（music.musicasset.PlaylistDetailWrite）。 */
    fun modifyPlaylistSong(
        playlist: PlaylistSummary,
        song: Song,
        add: Boolean,
    ): Result<Unit> {
        if (playlist.isFavorite) {
            return setSongFavorite(song, favorite = add, favoriteTid = playlist.id.toLongOrNull() ?: 0L)
        }
        sessionStore.ensureCredentialsLoadedBlocking()
        if (!sessionStore.current.isLoggedIn) {
            return Result.failure(IllegalStateException("请先登录 QQ 音乐账号"))
        }
        val resolvedDirId = resolveDirIdForPlaylist(playlist)
        if (resolvedDirId <= 0) {
            return Result.failure(IllegalStateException("未获取到歌单「${playlist.title}」的 dirId，请刷新歌单后重试"))
        }
        val resolvedSong = if (song.id > 0L) song else (fetchTrackByMid(song.mid) ?: song)
        if (resolvedSong.id <= 0L) {
            return Result.failure(IllegalStateException("无法获取歌曲数字 ID (${song.mid})"))
        }
        val method = if (add) "AddSonglist" else "DelSonglist"
        val writeType = toSonglistWriteType(resolvedSong.songType)
        val tidLong = playlist.id.toLongOrNull() ?: 0L
        val tidCandidates = linkedSetOf<Long>().apply {
            if (tidLong > 0L) add(tidLong)
            add(0L)
        }
        var lastErr = "歌单歌曲同步失败"
        for (tid in tidCandidates) {
            val param = JSONObject()
                .put("dirId", resolvedDirId)
                .put("tid", tid)
                .put("bFmtUtf8", true)
                .put(
                    "v_songInfo",
                    JSONArray().put(
                        JSONObject()
                            .put("songId", resolvedSong.id)
                            .put("songType", writeType)
                    ),
                )
            val res = executeMusicuWrite(
                module = "music.musicasset.PlaylistDetailWrite",
                methods = listOf(method),
                param = param,
                defaultError = lastErr,
            )
            if (res.isSuccess) return res
            lastErr = res.exceptionOrNull()?.message ?: lastErr
        }
        return Result.failure(IllegalStateException(lastErr))
    }

    /** 收藏或取消收藏公开歌单（PlaylistFavWrite + 旧版 CGI 兜底）。 */
    fun setPlaylistCollected(playlistId: String, collect: Boolean): Result<Unit> {
        sessionStore.ensureCredentialsLoadedBlocking()
        if (!sessionStore.current.isLoggedIn) {
            return Result.failure(IllegalStateException("请先登录 QQ 音乐账号"))
        }
        val tid = playlistId.trim().toLongOrNull()
            ?: return Result.failure(IllegalArgumentException("无效歌单 ID"))

        val method = if (collect) "FavPlaylist" else "CancelFavPlaylist"
        val param = JSONObject()
            .put("tid", tid)
            .put("disstid", tid)
            .put("v_tid", JSONArray().put(tid))

        val writeRes = executeMusicuWrite(
            module = "music.musicasset.PlaylistFavWrite",
            methods = listOf(method),
            param = param,
            defaultError = "收藏操作失败",
        )
        if (writeRes.isSuccess) return writeRes
        val lastErr = writeRes.exceptionOrNull()?.message ?: "收藏操作失败"

        // 兜底：传统 Web 收藏歌单 CGI
        val fallback = runCatching {
            val flag = if (collect) 1 else 2
            val url = "https://c.y.qq.com/folder/fcgi-bin/fcg_qm_order_diss.fcg" +
                "?g_tk=${currentGtk()}&format=json&inCharset=utf8&outCharset=utf-8" +
                "&dissid=$tid&flag=$flag&from=1&optype=1"
            val resp = QqHttp.get(
                url = url,
                cookie = sessionStore.current.cookieHeader(),
                referer = "https://y.qq.com/n/ryqq/playlist/$tid",
            )
            val code = JSONObject(resp.text).optInt("code", -1)
            if (code != 0) throw IllegalStateException("CGI code=$code")
        }
        return if (fallback.isSuccess) Result.success(Unit) else Result.failure(IllegalStateException(lastErr))
    }

    private fun resolveDirIdForPlaylist(playlist: PlaylistSummary): Int {
        if (playlist.dirId > 0) return playlist.dirId
        val fromRpc = fetchCreatedPlaylistsWithDirId()
            .firstOrNull { it.id == playlist.id || it.title == playlist.title }
            ?.dirId ?: 0
        if (fromRpc > 0) return fromRpc
        val tid = playlist.id.toLongOrNull() ?: return 0
        return runCatching {
            val root = postMusicu(
                module = "music.srfDissInfo.aiDissInfo",
                method = "uniform_get_Dissinfo",
                param = JSONObject()
                    .put("disstid", tid)
                    .put("userinfo", 0)
                    .put("tag", 0)
                    .put("orderlist", 0)
                    .put("song_begin", 0)
                    .put("song_num", 1)
                    .put("onlysonglist", 0)
                    .put("ctx", 1),
            )
            root.optJSONObject("req_0")
                ?.optJSONObject("data")
                ?.optJSONObject("dirinfo")
                ?.optInt("dirid", 0) ?: 0
        }.getOrDefault(0)
    }

    fun getPlaylistSongs(
        disstid: String,
        onProgress: ((List<Song>) -> Unit)? = null,
        isCancelled: () -> Boolean = { false },
    ): List<Song> {
        val cleanId = disstid.trim()
        if (cleanId.isEmpty()) return emptyList()

        // 方案 1: musicu uniform_get_Dissinfo（分页拉取，首屏前 100 首即刻回调展示，后续静默追加至 1500 首）
        val fromMusicu = runCatching {
            val idLong = cleanId.toLongOrNull() ?: 0L
            if (idLong <= 0L) return@runCatching emptyList<Song>()
            val all = ArrayList<Song>()
            var begin = 0
            val pageSize = 100
            val maxSongs = 1500
            while (begin < maxSongs && !isCancelled()) {
                val root = postMusicu(
                    module = "music.srfDissInfo.aiDissInfo",
                    method = "uniform_get_Dissinfo",
                    param = JSONObject()
                        .put("disstid", idLong)
                        .put("userinfo", if (begin == 0) 1 else 0)
                        .put("tag", if (begin == 0) 1 else 0)
                        .put("orderlist", 1)
                        .put("song_begin", begin)
                        .put("song_num", pageSize)
                        .put("onlysonglist", if (begin == 0) 0 else 1)
                        .put("ctx", 1),
                )
                val data = root.optJSONObject("req_0")?.optJSONObject("data") ?: break
                val list = data.optJSONArray("songlist") ?: break
                val page = parseSongArray(list)
                if (page.isEmpty()) break
                all += page
                val total = data.optInt("total_song_num", page.size)
                begin += page.size
                val isLastPage = page.size < pageSize || all.size >= total || begin >= maxSongs
                if (!isLastPage && onProgress != null && !isCancelled()) {
                    onProgress(all.toList())
                }
                if (isLastPage) break
            }
            all
        }.getOrDefault(emptyList())

        if (fromMusicu.isNotEmpty() || isCancelled()) return fromMusicu

        // 方案 2: fcg_ucc_getcdinfo_byids_cp 兜底
        return runCatching {
            val url = "https://c.y.qq.com/qzone/fcgi-bin/fcg_ucc_getcdinfo_byids_cp.fcg" +
                "?type=1&json=1&utf8=1&onlysong=0&new_format=1&disstid=$cleanId&format=json"
            val resp = QqHttp.get(
                url = url,
                cookie = currentCookie(),
                referer = "https://y.qq.com/n/ryqq/playlist/$cleanId",
            )
            val cdlist = JSONObject(resp.text).optJSONArray("cdlist") ?: return@runCatching emptyList()
            val songs = cdlist.optJSONObject(0)?.optJSONArray("songlist") ?: return@runCatching emptyList()
            parseSongArray(songs)
        }.getOrDefault(emptyList())
    }

    // ---- 收藏 / 取消收藏至「我喜欢」（dirId = 201） ------------------------------

    private fun toSonglistWriteType(songType: Int): Int = when (songType) {
        0, 1 -> 0
        5, 111, 112, 113 -> songType
        else -> 1
    }

    /** 按 songMid 补全数字 songId、songType 与文件元数据（供写接口与取播使用）。 */
    fun fetchTrackByMid(songMid: String, songType: Int = 0): Song? {
        return runCatching {
            val root = postMusicu(
                module = "music.trackInfo.UniformRuleCtrl",
                method = "CgiGetTrackInfo",
                param = JSONObject()
                    .put("mids", JSONArray().put(songMid))
                    .put("types", JSONArray().put(songType)),
                useAndroid = false,
                useSign = false,
            )
            val tracks = root.optJSONObject("req_0")
                ?.optJSONObject("data")
                ?.optJSONArray("tracks")
            if (tracks != null && tracks.length() > 0) parseSongArray(tracks).firstOrNull() else null
        }.getOrNull()
    }

    /**
     * 添加或移除「我喜欢」曲目（music.musicasset.PlaylistDetailWrite · AddSonglist / DelSonglist，dirId=201）。
     */
    fun setSongFavorite(
        song: Song,
        favorite: Boolean,
        favoriteTid: Long = 0L,
    ): Result<Unit> {
        sessionStore.ensureCredentialsLoadedBlocking()
        if (!sessionStore.current.isLoggedIn) {
            return Result.failure(IllegalStateException("请先登录 QQ 音乐账号"))
        }

        val resolved = if (song.id > 0L) song else (fetchTrackByMid(song.mid) ?: song)
        if (resolved.id <= 0L) {
            return Result.failure(IllegalStateException("无法获取歌曲数字 ID (${song.mid})"))
        }

        val method = if (favorite) "AddSonglist" else "DelSonglist"
        val writeType = toSonglistWriteType(resolved.songType)
        val tidCandidates = linkedSetOf(0L).apply {
            if (favoriteTid > 0L) add(favoriteTid)
        }

        var lastErr = "服务器未返回成功状态"
        for (tid in tidCandidates) {
            val param = JSONObject()
                .put("dirId", 201)
                .put("tid", tid)
                .put("bFmtUtf8", true)
                .put(
                    "v_songInfo",
                    JSONArray().put(
                        JSONObject()
                            .put("songId", resolved.id)
                            .put("songType", writeType)
                    ),
                )
            val res = executeMusicuWrite(
                module = "music.musicasset.PlaylistDetailWrite",
                methods = listOf(method),
                param = param,
                defaultError = lastErr,
            )
            if (res.isSuccess) return res
            lastErr = res.exceptionOrNull()?.message ?: lastErr
        }
        return Result.failure(IllegalStateException(lastErr))
    }

    // ---- 播放地址取票（UrlGetVkey + 真实 media_mid + 同版本音频自动替换） ----

    /** 若歌曲列表未附带 file.media_mid，则按 songMid 查询真实 media_mid，避免 CDN 404。 */
    fun fetchMediaMid(songMid: String): String {
        return fetchTrackByMid(songMid)?.effectiveMediaMid ?: songMid
    }

    fun clearReplacementCache() {
        replacementSongCache.clear()
    }

    fun resolvePlayUrl(
        song: Song,
        qualityPriorityChain: List<AudioQuality> = sessionStore.current.qualityPriorityChain,
    ): Result<PlayUrlResult> {
        return try {
            sessionStore.ensureCredentialsLoadedBlocking()
            val chain = qualityPriorityChain.ifEmpty { sessionStore.current.qualityPriorityChain }
            val hasDolbyDecoder = dolbySupportForTest?.invoke() ?: deviceSupportsDolbyEac3()
            val skippedDolbyNote = if (chain.firstOrNull() == AudioQuality.DOLBY && !hasDolbyDecoder) {
                "本机无杜比 E-AC3-JOC 解码器，已按顺位自动回落"
            } else {
                ""
            }

            // 0) 命中已验证的同版本替换缓存：直接按最新音质顺位解析，免去再次等待原 mid 失败
            val cachedReplacement = replacementSongCache[song.mid]
            if (cachedReplacement != null) {
                val cachedRes = resolveDirectPlayUrl(
                    song = cachedReplacement,
                    chain = chain,
                    hasDolbyDecoder = hasDolbyDecoder,
                    skippedDolbyNote = skippedDolbyNote,
                    allowExtraFallback = true,
                )
                if (cachedRes.isSuccess) {
                    return Result.success(
                        attachReplacementMeta(
                            play = cachedRes.getOrThrow(),
                            original = song,
                            replacement = cachedReplacement,
                        )
                    )
                }
                val cachedErr = cachedRes.exceptionOrNull()
                if (isNetworkConnectivityError(cachedErr)) {
                    // 临时断网/超时不应误删已验证的同版本缓存，直接快速短路返回可读错误
                    return Result.failure(
                        IllegalStateException(formatNetworkFailureReason(cachedErr!!), cachedErr)
                    )
                }
                replacementSongCache.remove(song.mid)
            }

            // 1) 原曲元数据补全（保留原曲歌名/歌手/专辑/时长兜底，避免失效曲 CgiGetTrackInfo 返回空字段）
            val hydrated = hydrateSongForPlayback(song, chain)

            // 2) 原曲按音质顺位直连取票（含 C400 / OGG / 默认档位与 musics.fcg?sign= 回退）
            val directRes = resolveDirectPlayUrl(
                song = hydrated,
                chain = chain,
                hasDolbyDecoder = hasDolbyDecoder,
                skippedDolbyNote = skippedDolbyNote,
                allowExtraFallback = true,
            )
            if (directRes.isSuccess) return directRes
            val directErr = directRes.exceptionOrNull()
            if (isNetworkConnectivityError(directErr)) {
                // 弱网超时/无网络连接：跳过同版本搜索与静默续期，避免连环超时卡死几十秒
                return Result.failure(
                    IllegalStateException(formatNetworkFailureReason(directErr!!), directErr)
                )
            }
            var lastReason = directErr?.message ?: "未拿到有效 purl"

            // 3) 同版本音频自动替换（对齐官方「已帮你替换同版本音频」：仅在原曲失效且已登录时触发）
            if (sessionStore.current.isLoggedIn) {
                val replacementRes = resolveSameVersionReplacement(
                    original = hydrated,
                    chain = chain,
                    hasDolbyDecoder = hasDolbyDecoder,
                    skippedDolbyNote = skippedDolbyNote,
                )
                if (replacementRes != null) {
                    return Result.success(replacementRes)
                }
            }

            // 4) 若原曲与同版本候选均拿不到 purl，大概率是整号会话过期：带 10 分钟防抖静默续期一次再重试
            if (sessionStore.current.isLoggedIn && lastReason.contains("purl", ignoreCase = true)) {
                if (tryAutoRefreshSessionIfNeeded()) {
                    val retriedRes = resolveDirectPlayUrl(
                        song = hydrated,
                        chain = chain,
                        hasDolbyDecoder = hasDolbyDecoder,
                        skippedDolbyNote = skippedDolbyNote,
                        allowExtraFallback = true,
                    )
                    if (retriedRes.isSuccess) return retriedRes
                    val retryErr = retriedRes.exceptionOrNull()
                    if (isNetworkConnectivityError(retryErr)) {
                        return Result.failure(
                            IllegalStateException(formatNetworkFailureReason(retryErr!!), retryErr)
                        )
                    }
                    lastReason = retryErr?.message ?: lastReason

                    val replacementAfterRefresh = resolveSameVersionReplacement(
                        original = hydrated,
                        chain = chain,
                        hasDolbyDecoder = hasDolbyDecoder,
                        skippedDolbyNote = skippedDolbyNote,
                    )
                    if (replacementAfterRefresh != null) {
                        return Result.success(replacementAfterRefresh)
                    }
                }
            }

            val hint = if (!sessionStore.current.isLoggedIn) {
                "当前未登录，请先扫码或导入 Cookie 后再播放"
            } else {
                "取播失败：$lastReason（暂无可用同版本音源，可能因版权下架、需单独购专或登录已过期）"
            }
            Result.failure(IllegalStateException(hint))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val msg = if (isNetworkConnectivityError(t)) {
                formatNetworkFailureReason(t)
            } else {
                "取播异常：${t.message ?: t.javaClass.simpleName}"
            }
            Result.failure(IllegalStateException(msg, t))
        }
    }

    private fun hydrateSongForPlayback(song: Song, chain: List<AudioQuality>): Song {
        val needsHydrate = song.mediaMid.isBlank() ||
            song.durationSec <= 0 ||
            (!song.hasFileMeta && chain.any { it.isSvip })
        if (!needsHydrate) return song
        val fetched = fetchTrackByMid(song.mid, song.songType) ?: return song
        return fetched.copy(
            mid = song.mid,
            mediaMid = fetched.mediaMid.ifBlank { song.mediaMid },
            id = if (fetched.id > 0L) fetched.id else song.id,
            songType = if (fetched.songType != 0) fetched.songType else song.songType,
            title = fetched.title.takeIf { it.isNotBlank() && it != song.mid } ?: song.title,
            artists = fetched.artists.takeIf { it.isNotBlank() && it != "未知歌手" } ?: song.artists,
            albumMid = fetched.albumMid.ifBlank { song.albumMid },
            albumName = fetched.albumName.ifBlank { song.albumName },
            durationSec = if (fetched.durationSec > 0) fetched.durationSec else song.durationSec,
        )
    }

    private fun resolveDirectPlayUrl(
        song: Song,
        chain: List<AudioQuality>,
        hasDolbyDecoder: Boolean,
        skippedDolbyNote: String,
        allowExtraFallback: Boolean,
    ): Result<PlayUrlResult> {
        val mediaMid = song.effectiveMediaMid
        val attempts = AudioQuality.buildFallbackChain(chain, includeDolby = hasDolbyDecoder)
        var lastReason = "未拿到有效 purl"

        for (quality in attempts) {
            if (!song.mayHaveQuality(quality)) continue
            val fileName = "${quality.prefix}$mediaMid${quality.ext}"
            val res = requestVerifiedVkey(
                songMid = song.mid,
                fileName = fileName,
                quality = quality,
                songType = song.songType,
                allowSignedFallback = false,
            )
            if (res.isSuccess) {
                val play = res.getOrThrow()
                return Result.success(
                    if (skippedDolbyNote.isNotBlank()) play.copy(note = skippedDolbyNote) else play
                )
            }
            val err = res.exceptionOrNull()
            if (isNetworkConnectivityError(err)) return res
            lastReason = err?.message ?: lastReason
        }

        // 兜底 1：标准 M4A（C400 + media_mid，开启 musics.fcg?sign= 签名回退，覆盖仅提供 AAC/试听流的曲目）
        val m4aRes = requestVerifiedVkey(
            songMid = song.mid,
            fileName = "C400$mediaMid.m4a",
            quality = AudioQuality.STANDARD_128,
            songType = song.songType,
            allowSignedFallback = allowExtraFallback,
        )
        if (m4aRes.isSuccess) return m4aRes
        if (isNetworkConnectivityError(m4aRes.exceptionOrNull())) return m4aRes
        lastReason = m4aRes.exceptionOrNull()?.message ?: lastReason

        if (allowExtraFallback) {
            // 兜底 2：OGG 192k / 96k（部分老歌或冷门音源仅存在 OGG 格式）
            val oggCandidates = listOf(
                "O600$mediaMid.ogg" to AudioQuality.STANDARD_128,
                "O400$mediaMid.ogg" to AudioQuality.STANDARD_128,
            )
            for ((oggFile, oggQuality) in oggCandidates) {
                val oggRes = requestVerifiedVkey(
                    songMid = song.mid,
                    fileName = oggFile,
                    quality = oggQuality,
                    songType = song.songType,
                    allowSignedFallback = false,
                )
                if (oggRes.isSuccess) return oggRes
                if (isNetworkConnectivityError(oggRes.exceptionOrNull())) return oggRes
            }
        }

        // 兜底 3：不传自定义 filename，让服务端返回默认可播档位（含免费/试听，开启签名回退）
        val defaultRes = requestVerifiedVkey(
            songMid = song.mid,
            fileName = null,
            quality = AudioQuality.STANDARD_128,
            songType = song.songType,
            allowSignedFallback = allowExtraFallback,
        )
        if (defaultRes.isSuccess) return defaultRes
        if (isNetworkConnectivityError(defaultRes.exceptionOrNull())) return defaultRes
        lastReason = defaultRes.exceptionOrNull()?.message ?: lastReason

        return Result.failure(IllegalStateException(lastReason))
    }

    private fun tryAutoRefreshSessionIfNeeded(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastAutoRefreshMs < AUTO_REFRESH_COOLDOWN_MS) return false
        synchronized(autoRefreshLock) {
            val lockedNow = System.currentTimeMillis()
            if (lockedNow - lastAutoRefreshMs < AUTO_REFRESH_COOLDOWN_MS) return false
            val current = sessionStore.current
            val versionBeforeRefresh = sessionStore.currentSessionMutationVersion
            if (!current.isLoggedIn) return false
            lastAutoRefreshMs = lockedNow
            val refreshed = runCatching { QqWebLogin.tryRefreshSession(current).getOrNull() }.getOrNull()
                ?: return false
            if (refreshed.qmKeyst.isBlank() || refreshed.qmKeyst == current.qmKeyst) return false
            return sessionStore.saveSessionIfVersionMatches(
                expectedVersion = versionBeforeRefresh,
                uin = refreshed.uin,
                qmKeyst = refreshed.qmKeyst,
                cookies = refreshed.cookies,
                nickname = refreshed.nickname,
                avatarUrl = refreshed.avatarUrl,
                refreshKey = refreshed.refreshKey,
                refreshToken = refreshed.refreshToken,
                source = refreshed.loginSource.ifBlank { "auto-refresh" },
            )
        }
    }

    // ---- 同版本音频自动替换（对齐官方灰歌自动换源，严格防误替衍生版） ----

    private fun resolveSameVersionReplacement(
        original: Song,
        chain: List<AudioQuality>,
        hasDolbyDecoder: Boolean,
        skippedDolbyNote: String,
    ): PlayUrlResult? {
        val origParts = extractTitleParts(original.title)
        if (origParts.compactBase.isBlank() || original.title.trim() == original.mid) return null

        val primaryArtist = splitNormalizedArtists(original.artists).firstOrNull().orEmpty()
        val queryWithArtist = buildString {
            append(origParts.cleanBase)
            if (primaryArtist.isNotBlank()) {
                append(' ')
                append(primaryArtist)
            }
        }.trim()

        val candidatesByMid = LinkedHashMap<String, Song>()
        if (queryWithArtist.isNotBlank()) {
            runCatching { searchSongs(queryWithArtist, page = 1, pageSize = 20) }
                .getOrDefault(emptyList())
                .forEach { candidatesByMid.putIfAbsent(it.mid, it) }
        }

        var ranked = rankSameVersionCandidates(original, origParts, candidatesByMid.values)
        // 若组合搜索高分候选不足 2 首，再按纯歌名补召回一轮（兼容歌手别名或重上架合辑）
        if (ranked.size < 2 && origParts.cleanBase.isNotBlank() && origParts.cleanBase != queryWithArtist) {
            runCatching { searchSongs(origParts.cleanBase, page = 1, pageSize = 20) }
                .getOrDefault(emptyList())
                .forEach { candidatesByMid.putIfAbsent(it.mid, it) }
            ranked = rankSameVersionCandidates(original, origParts, candidatesByMid.values)
        }

        for (candidate in ranked.take(MAX_REPLACEMENT_ATTEMPTS)) {
            val hydratedCand = hydrateSongForPlayback(candidate, chain)
            if (hydratedCand.effectiveMediaMid == original.effectiveMediaMid) continue
            val candRes = resolveDirectPlayUrl(
                song = hydratedCand,
                chain = chain,
                hasDolbyDecoder = hasDolbyDecoder,
                skippedDolbyNote = skippedDolbyNote,
                allowExtraFallback = false,
            )
            if (candRes.isSuccess) {
                if (replacementSongCache.size >= MAX_REPLACEMENT_CACHE_SIZE) {
                    replacementSongCache.keys.take(40).forEach { replacementSongCache.remove(it) }
                }
                replacementSongCache[original.mid] = hydratedCand
                return attachReplacementMeta(
                    play = candRes.getOrThrow(),
                    original = original,
                    replacement = hydratedCand,
                )
            }
        }
        return null
    }

    private fun attachReplacementMeta(
        play: PlayUrlResult,
        original: Song,
        replacement: Song,
    ): PlayUrlResult {
        val albumDiff = replacement.albumName.trim().takeIf {
            it.isNotBlank() && !it.equals(original.albumName.trim(), ignoreCase = true)
        }
        val notice = if (albumDiff != null) {
            "已帮你替换同版本音频（《$albumDiff》）"
        } else {
            "已帮你替换同版本音频"
        }
        return play.copy(
            replacedSong = replacement,
            replaceNotice = notice,
        )
    }

    private data class TitleParts(
        val normalizedFull: String,
        val cleanBase: String,
        val compactBase: String,
        val versionGroups: Set<String>,
        val languageTags: Set<String>,
    )

    private fun rankSameVersionCandidates(
        original: Song,
        origParts: TitleParts,
        candidates: Collection<Song>,
    ): List<Song> {
        val origArtistTokens = splitArtistAliasSets(original.artists)
        val hasValidOrigArtist = origArtistTokens.isNotEmpty()
        val origAlbumKey = compactText(original.albumName)

        return candidates.asSequence()
            .filter { cand ->
                cand.mid.isNotBlank() &&
                    cand.mid != original.mid &&
                    cand.effectiveMediaMid != original.effectiveMediaMid
            }
            .mapNotNull { cand ->
                val score = scoreSameVersionCandidate(
                    original = original,
                    origParts = origParts,
                    origArtistTokens = origArtistTokens,
                    hasValidOrigArtist = hasValidOrigArtist,
                    origAlbumKey = origAlbumKey,
                    candidate = cand,
                )
                if (score != null) cand to score else null
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .toList()
    }

    private fun scoreSameVersionCandidate(
        original: Song,
        origParts: TitleParts,
        origArtistTokens: List<Set<String>>,
        hasValidOrigArtist: Boolean,
        origAlbumKey: String,
        candidate: Song,
    ): Int? {
        val candParts = extractTitleParts(candidate.title)
        // 1) 主标题必须严格一致（已忽略全半角、标点、空格与括号后缀）
        if (candParts.compactBase != origParts.compactBase) return null

        // 2) 衍生版本严格互斥：禁止原版替成 Live / DJ / 伴奏 / 翻唱 / 变速 / 钢琴版等，反之亦然
        if (candParts.versionGroups != origParts.versionGroups) return null

        // 3) 语种版本校验：禁止跨语种替换（如原版/国语替成粤语版，或粤语替成国语）
        if (origParts.languageTags.isNotEmpty()) {
            val conflicting = candParts.languageTags.isNotEmpty() &&
                candParts.languageTags.intersect(origParts.languageTags).isEmpty()
            if (conflicting) return null
        } else if (candParts.languageTags.isNotEmpty()) {
            // 原曲未标语种但候选明确标了“粤语/日语/英文版”等衍生语种，禁止替过去
            val strictOtherLang = candParts.languageTags.any { it != "lang_mandarin" }
            if (strictOtherLang) return null
        }

        // 4) 歌手校验：必须匹配到原歌手，杜绝翻唱误替
        var score = 50
        if (candParts.normalizedFull == origParts.normalizedFull) {
            score += 12
        }

        if (hasValidOrigArtist) {
            val candArtistTokens = splitArtistAliasSets(candidate.artists)
            if (candArtistTokens.isEmpty()) return null
            val matchedOrigCount = origArtistTokens.count { origSet ->
                candArtistTokens.any { candSet -> origSet.any { it in candSet } }
            }
            if (matchedOrigCount == 0) return null

            val primaryMatched = candArtistTokens.firstOrNull()?.any { it in origArtistTokens.first() } == true
            if (origArtistTokens.size == 1 && !primaryMatched) {
                // 单人原唱曲目，候选第一位主歌手不是原主歌手，通常是他人主导的翻唱/合作二创
                return null
            }
            if (primaryMatched) score += 35
            val maxArtists = maxOf(origArtistTokens.size, candArtistTokens.size)
            score += (matchedOrigCount * 24) / maxArtists
            val extraCandArtists = (candArtistTokens.size - matchedOrigCount).coerceAtLeast(0)
            score -= extraCandArtists * 14
        }

        // 5) 时长校验：超过 15 秒差大概率是不同编曲/剪辑片段，直接淘汰
        if (original.durationSec > 0 && candidate.durationSec > 0) {
            val diff = abs(candidate.durationSec - original.durationSec)
            when {
                diff <= 3 -> score += 45
                diff <= 8 -> score += 25
                diff <= 15 -> score += 5
                else -> return null
            }
        }

        // 6) 同专辑重上架与高阶母源优先
        val candAlbumKey = compactText(candidate.albumName)
        if (origAlbumKey.isNotBlank() && candAlbumKey == origAlbumKey) {
            score += 18
        }
        if (candidate.hasMaster) score += 8
        else if (candidate.hasHires) score += 7
        else if (candidate.hasAtmos71 || candidate.hasAtmos51) score += 6
        else if (candidate.hasFlac) score += 4

        return score
    }

    private fun extractTitleParts(raw: String): TitleParts {
        val normalized = normalizeWidthAndSpaces(raw).lowercase(Locale.ROOT)
        // 剥离括号内容与常见 " - xxx版/Live/DJ/伴奏" 尾部版本修饰
        val withoutBrackets = normalized
            .replace(BRACKET_CONTENT_REGEX, " ")
            .replace(DASH_SUFFIX_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        val cleanBase = withoutBrackets.ifBlank { normalized }
        val compactBase = compactText(cleanBase)
        val versionGroups = detectMarkerGroups(normalized, VERSION_MARKER_GROUPS)
        val languageTags = detectMarkerGroups(normalized, LANGUAGE_MARKER_GROUPS)
        return TitleParts(
            normalizedFull = normalized,
            cleanBase = cleanBase,
            compactBase = compactBase,
            versionGroups = versionGroups,
            languageTags = languageTags,
        )
    }

    private fun detectMarkerGroups(
        normalizedText: String,
        groups: Map<String, List<String>>,
    ): Set<String> {
        val hit = LinkedHashSet<String>()
        for ((groupKey, keywords) in groups) {
            if (keywords.any { kw -> containsMarker(normalizedText, kw) }) {
                hit += groupKey
            }
        }
        return hit
    }

    private fun containsMarker(text: String, keyword: String): Boolean {
        val isAsciiOnly = keyword.all { it.code < 128 }
        if (!isAsciiOnly) {
            return text.contains(keyword)
        }
        fun isAsciiWordChar(c: Char): Boolean =
            (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9')
        var start = 0
        while (true) {
            val idx = text.indexOf(keyword, startIndex = start)
            if (idx < 0) return false
            val beforeOk = idx == 0 || !isAsciiWordChar(text[idx - 1])
            val afterIdx = idx + keyword.length
            val afterOk = afterIdx >= text.length || !isAsciiWordChar(text[afterIdx])
            if (beforeOk && afterOk) return true
            start = idx + 1
        }
    }

    private fun splitNormalizedArtists(rawArtists: String): List<String> {
        val normalized = normalizeWidthAndSpaces(rawArtists)
        if (normalized.isBlank() || normalized == "未知歌手") return emptyList()
        return ARTIST_SPLIT_REGEX.split(normalized)
            .map { it.replace(BRACKET_CONTENT_REGEX, " ").trim() }
            .filter { it.isNotBlank() && it != "未知歌手" }
    }

    /** 将每位歌手拆成归一化别名集合（如 "周杰伦 (Jay Chou)" -> {"周杰伦", "jaychou"}）。 */
    private fun splitArtistAliasSets(rawArtists: String): List<Set<String>> {
        val normalized = normalizeWidthAndSpaces(rawArtists).lowercase(Locale.ROOT)
        if (normalized.isBlank() || normalized == "未知歌手") return emptyList()
        return ARTIST_SPLIT_REGEX.split(normalized)
            .mapNotNull { segment ->
                val trimmed = segment.trim()
                if (trimmed.isBlank() || trimmed == "未知歌手") return@mapNotNull null
                val aliases = LinkedHashSet<String>()
                val outside = compactText(trimmed.replace(BRACKET_CONTENT_REGEX, " "))
                if (outside.isNotBlank()) aliases += outside
                BRACKET_CONTENT_REGEX.findAll(trimmed).forEach { m ->
                    val inside = compactText(m.value)
                    if (inside.length >= 2) aliases += inside
                }
                val whole = compactText(trimmed)
                if (whole.isNotBlank()) aliases += whole
                aliases.takeIf { it.isNotEmpty() }
            }
    }

    private fun normalizeWidthAndSpaces(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            val mapped = when {
                ch == '\u3000' -> ' '
                ch in '\uFF01'..'\uFF5E' -> (ch.code - 0xFEE0).toChar()
                ch == '【' || ch == '［' -> '['
                ch == '】' || ch == '］' -> ']'
                ch == '（' -> '('
                ch == '）' -> ')'
                else -> ch
            }
            sb.append(mapped)
        }
        return sb.toString().replace(MULTI_SPACE_REGEX, " ").trim()
    }

    private fun compactText(text: String): String {
        val normalized = normalizeWidthAndSpaces(text).lowercase(Locale.ROOT)
        val sb = StringBuilder(normalized.length)
        for (ch in normalized) {
            if (ch.isLetterOrDigit() || ch in '\u4E00'..'\u9FFF') {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun probeVkeyQuality(
        songMid: String,
        mediaMid: String,
        quality: AudioQuality,
    ): Result<Pair<PlayUrlResult, Int>> {
        return try {
            val effectiveMediaMid = mediaMid.ifBlank { fetchMediaMid(songMid) }
            val fileName = "${quality.prefix}$effectiveMediaMid${quality.ext}"
            val res = requestVkeyBestEffort(songMid, fileName, quality)
            if (res.isFailure) return Result.failure(res.exceptionOrNull()!!)
            val play = res.getOrThrow()
            val head = headStatusForTest?.invoke(play.url) ?: QqHttp.headStatus(play.url)
            Result.success(play to head)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun requestVerifiedVkey(
        songMid: String,
        fileName: String?,
        quality: AudioQuality,
        songType: Int = 0,
        allowSignedFallback: Boolean = false,
    ): Result<PlayUrlResult> {
        val res = requestVkeyBestEffort(
            songMid = songMid,
            fileName = fileName,
            quality = quality,
            songType = songType,
            allowSignedFallback = allowSignedFallback,
        )
        if (res.isFailure) return res
        val play = res.getOrThrow()
        // 仅对高风险 SVIP 档位（母带/Hi-Res/全景声/杜比）或带异常 result 码的链接做 CDN HEAD 核验，
        // 常规 FLAC/320k/128k 在服务端返回有效 purl (result==0) 后直接放行给 ExoPlayer，切歌立省 1 个完整 CDN RTT！
        val needHeadCheck = quality.isSvip || play.note.startsWith("result=")
        if (!needHeadCheck) return Result.success(play)
        val head = headStatusForTest?.invoke(play.url) ?: QqHttp.headStatus(play.url)
        return if (head in 200..299 || head == 206) {
            Result.success(play)
        } else {
            Result.failure(IllegalStateException("CDN 不可直连 (HTTP $head, ${play.fileName})"))
        }
    }

    private fun requestVkeyBestEffort(
        songMid: String,
        fileName: String?,
        quality: AudioQuality,
        songType: Int = 0,
        allowSignedFallback: Boolean = false,
    ): Result<PlayUrlResult> {
        val songTypesToTry = if (songType != 0) listOf(songType, 0) else listOf(0)
        var lastErr: Result<PlayUrlResult>? = null

        for (st in songTypesToTry) {
            val webRes = requestVkeyOnce(
                songMid = songMid,
                fileName = fileName,
                quality = quality,
                module = "music.vkey.GetVkey",
                method = "UrlGetVkey",
                songType = st,
                useAndroid = false,
                useSign = false,
            )
            if (webRes.isSuccess) return webRes
            if (isNetworkConnectivityError(webRes.exceptionOrNull())) return webRes
            lastErr = webRes

            if (sessionStore.current.isLoggedIn) {
                val androidRes = requestVkeyOnce(
                    songMid = songMid,
                    fileName = fileName,
                    quality = quality,
                    module = "music.vkey.GetVkey",
                    method = "UrlGetVkey",
                    songType = st,
                    useAndroid = true,
                    useSign = false,
                )
                if (androidRes.isSuccess) return androidRes
                if (isNetworkConnectivityError(androidRes.exceptionOrNull())) return androidRes
            }
        }

        if (allowSignedFallback) {
            val signedWeb = requestVkeyOnce(
                songMid = songMid,
                fileName = fileName,
                quality = quality,
                module = "music.vkey.GetVkey",
                method = "UrlGetVkey",
                songType = songType,
                useAndroid = false,
                useSign = true,
            )
            if (signedWeb.isSuccess) return signedWeb
            if (isNetworkConnectivityError(signedWeb.exceptionOrNull())) return signedWeb
            if (sessionStore.current.isLoggedIn) {
                val signedAndroid = requestVkeyOnce(
                    songMid = songMid,
                    fileName = fileName,
                    quality = quality,
                    module = "music.vkey.GetVkey",
                    method = "UrlGetVkey",
                    songType = songType,
                    useAndroid = true,
                    useSign = true,
                )
                if (signedAndroid.isSuccess) return signedAndroid
                if (isNetworkConnectivityError(signedAndroid.exceptionOrNull())) return signedAndroid
            }
        }

        return lastErr ?: Result.failure(IllegalStateException("未拿到有效 purl"))
    }

    private fun requestVkeyOnce(
        songMid: String,
        fileName: String?,
        quality: AudioQuality,
        module: String,
        method: String,
        songType: Int = 0,
        useAndroid: Boolean,
        useSign: Boolean = false,
    ): Result<PlayUrlResult> {
        return try {
            val s = sessionStore.current
            val param = JSONObject()
                .put("guid", s.guid)
                .put("songmid", JSONArray().put(songMid))
                .put("songtype", JSONArray().put(songType))
                .put("uin", s.uin.ifBlank { "0" })
                .put("loginflag", 1)
                .put("platform", "20")
                .put("ctx", 0)
            if (!fileName.isNullOrBlank()) {
                param.put("filename", JSONArray().put(fileName))
            }

            val root = postMusicu(
                module = module,
                method = method,
                param = param,
                useAndroid = useAndroid,
                useSign = useSign,
            )
            val req0 = root.optJSONObject("req_0")
            val data = req0?.optJSONObject("data")
                ?: return Result.failure(IllegalStateException("响应缺少 data"))
            val midInfo = data.optJSONArray("midurlinfo")?.optJSONObject(0)
                ?: return Result.failure(IllegalStateException("响应缺少 midurlinfo"))

            val purl = midInfo.optString("purl").trim()
            val resultCode = midInfo.optInt("result", 0)
            if (purl.isBlank() || purl.contains("RS02", ignoreCase = true)) {
                return Result.failure(IllegalStateException("purl 为空或受限 (result=$resultCode)"))
            }

            val sipList = data.optJSONArray("sip")
            var host = "https://aqqmusic.tc.qq.com/"
            if (sipList != null) {
                val candidates = (0 until sipList.length())
                    .mapNotNull { sipList.optString(it).takeIf { u -> u.isNotBlank() } }
                val chosen = candidates.firstOrNull { it.startsWith("https://") }
                    ?: candidates.firstOrNull()
                if (!chosen.isNullOrBlank()) {
                    host = normalizeHttps(chosen)
                }
            }
            val finalUrl = if (purl.startsWith("http://") || purl.startsWith("https://")) {
                normalizeHttps(purl)
            } else {
                host.trimEnd('/') + "/" + purl.trimStart('/')
            }

            val resolvedFile = midInfo.optString("filename").ifBlank { fileName ?: "" }
            val actualQuality = AudioQuality.entries.firstOrNull {
                resolvedFile.startsWith(it.prefix, ignoreCase = true)
            } ?: quality
            Result.success(
                PlayUrlResult(
                    url = finalUrl,
                    quality = actualQuality,
                    fileName = resolvedFile,
                    note = if (resultCode != 0) "result=$resultCode" else "",
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    // ---- 逐行歌词与译文 --------------------------------------------------------

    fun getLyric(songMid: String): List<LyricLine> {
        val url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg" +
            "?songmid=${URLEncoder.encode(songMid, "UTF-8")}&format=json&nobase64=1"
        val resp = QqHttp.get(url = url, cookie = currentCookie())
        val obj = JSONObject(resp.text)
        val rawLyric = decodeMaybeBase64(obj.optString("lyric"))
        val rawTrans = decodeMaybeBase64(obj.optString("trans"))
        return LrcParser.parse(rawLyric, rawTrans)
    }

    // ---- 相似歌曲与歌曲热评（供沉浸播放舞台四段切换） --------------------------

    fun getSimilarSongs(song: Song, amount: Int = 20): List<Song> {
        val resolvedId = if (song.id > 0L) song.id else (fetchTrackByMid(song.mid)?.id ?: 0L)

        // 1. 优先查 QQ 音乐原生相似单曲推荐（music.recommend.TrackRelationServer.GetSimilarTrack）
        if (resolvedId > 0L) {
            val viaSimilarApi = runCatching {
                val param = JSONObject()
                    .put("songid", resolvedId)
                    .put("num", amount)
                val root = postMusicu(
                    module = "music.recommend.TrackRelationServer",
                    method = "GetSimilarTrack",
                    param = param,
                    useAndroid = false,
                    useSign = false,
                )
                val data = root.optJSONObject("req_0")?.optJSONObject("data")
                val arr = data?.optJSONArray("vecSong") ?: data?.optJSONArray("songlist")
                if (arr != null) parseSongArray(arr) else emptyList()
            }.getOrDefault(emptyList())
                .filterNot { it.mid == song.mid }
                .distinctBy { it.mid }
            if (viaSimilarApi.isNotEmpty()) return viaSimilarApi

            // 2. 次选：自动漫游 / 猜你喜欢电台以本曲为种子
            val viaAuto = runCatching { getAutoPlaySongs(listOf(resolvedId), amount = amount) }
                .getOrDefault(emptyList())
                .filterNot { it.mid == song.mid }
                .distinctBy { it.mid }
            if (viaAuto.isNotEmpty()) return viaAuto

            val viaRadio = runCatching { getGuessYouLike(seedSongIds = listOf(resolvedId), count = amount) }
                .getOrDefault(emptyList())
                .filterNot { it.mid == song.mid }
                .distinctBy { it.mid }
            if (viaRadio.isNotEmpty()) return viaRadio
        }

        // 3. 保底：取同主歌手热门代表曲目
        val primaryArtist = song.artists.substringBefore("/").substringBefore("、").trim()
        if (primaryArtist.isNotBlank() && primaryArtist != "未知歌手") {
            return runCatching { searchSongs(primaryArtist, page = 1, pageSize = amount) }
                .getOrDefault(emptyList())
                .filterNot { it.mid == song.mid }
                .distinctBy { it.mid }
        }
        return emptyList()
    }

    fun getSongComments(song: Song, pageSize: Int = 25): List<SongComment> {
        val resolvedId = if (song.id > 0L) song.id else (fetchTrackByMid(song.mid)?.id ?: 0L)
        if (resolvedId <= 0L) return emptyList()

        // 优先走 musicu 精彩评论接口
        val viaMusicu = runCatching {
            val param = JSONObject()
                .put("BizType", 1)
                .put("BizId", resolvedId.toString())
                .put("LastCommentSeqNo", "")
                .put("PageSize", pageSize)
                .put("PageNum", 0)
                .put("HotComment", 1)
                .put("WithAirborne", 0)
                .put("PicEnable", 1)
            val root = postMusicu(
                module = "music.globalComment.CommentRead",
                method = "GetNewCommentList",
                param = param,
                useAndroid = false,
                useSign = false,
            )
            val data = root.optJSONObject("req_0")?.optJSONObject("data") ?: return@runCatching emptyList()
            val out = ArrayList<SongComment>()
            parseCommentNodeList(data.optJSONObject("HotComment")?.optJSONArray("CommentList"), isHot = true, out = out)
            if (out.size < 12) {
                parseCommentNodeList(data.optJSONObject("CommentList")?.optJSONArray("Comments"), isHot = false, out = out)
            }
            out.distinctBy { it.id }
        }.getOrDefault(emptyList())
        if (viaMusicu.isNotEmpty()) return viaMusicu

        // 兜底走 H5 评论公开接口
        return runCatching {
            val url = "https://c.y.qq.com/base/fcgi-bin/fcg_global_comment_h5.fcg" +
                "?biztype=1&topid=$resolvedId&cmd=8&pagenum=0&pagesize=$pageSize&format=json"
            val resp = QqHttp.get(url = url, cookie = currentCookie())
            val root = JSONObject(resp.text)
            val out = ArrayList<SongComment>()
            parseLegacyCommentArray(root.optJSONObject("hot_comment")?.optJSONArray("commentlist"), isHot = true, out = out)
            if (out.size < 12) {
                parseLegacyCommentArray(root.optJSONObject("comment")?.optJSONArray("commentlist"), isHot = false, out = out)
            }
            out.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    private fun parseCommentNodeList(arr: JSONArray?, isHot: Boolean, out: MutableList<SongComment>) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val content = unescapeHtmlEntities(o.optString("Content").trim())
            if (content.isBlank()) continue
            val id = o.optString("CmId").ifBlank { "${if (isHot) "h" else "c"}_$i" }
            val author = o.optString("Nick").ifBlank { "QQ音乐听友" }
            val avatar = normalizeHttps(o.optString("Avatar"))
            val praise = o.optInt("PraiseNum", 0)
            val pubSec = o.optLong("PubTime", 0L)
            out += SongComment(
                id = id,
                author = author,
                avatarUrl = avatar,
                content = content,
                praiseCount = praise,
                timeText = formatCommentTime(pubSec),
                isHot = isHot,
            )
        }
    }

    private fun parseLegacyCommentArray(arr: JSONArray?, isHot: Boolean, out: MutableList<SongComment>) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val content = unescapeHtmlEntities(o.optString("rootcommentcontent").trim())
            if (content.isBlank()) continue
            val id = o.optString("commentid").ifBlank { "${if (isHot) "lh" else "lc"}_$i" }
            val author = o.optString("nick").ifBlank { "QQ音乐听友" }
            val avatar = normalizeHttps(o.optString("avatarurl"))
            val praise = o.optInt("praisenum", 0)
            val pubSec = o.optLong("time", 0L)
            out += SongComment(
                id = id,
                author = author,
                avatarUrl = avatar,
                content = content,
                praiseCount = praise,
                timeText = formatCommentTime(pubSec),
                isHot = isHot,
            )
        }
    }

    private fun formatCommentTime(epochSec: Long): String {
        if (epochSec <= 0L) return ""
        val cal = COMMENT_CALENDAR_TL.get()!!
        cal.timeInMillis = epochSec * 1000L
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        val buf = CharArray(10)
        buf[0] = ('0'.code + (y / 1000) % 10).toChar()
        buf[1] = ('0'.code + (y / 100) % 10).toChar()
        buf[2] = ('0'.code + (y / 10) % 10).toChar()
        buf[3] = ('0'.code + y % 10).toChar()
        buf[4] = '-'
        buf[5] = ('0'.code + m / 10).toChar()
        buf[6] = ('0'.code + m % 10).toChar()
        buf[7] = '-'
        buf[8] = ('0'.code + d / 10).toChar()
        buf[9] = ('0'.code + d % 10).toChar()
        return String(buf)
    }

    // ---- 里程碑 1 一键协议自检 -------------------------------------------------

    fun runDiagnostics(): List<DiagnosticItem> {
        val items = ArrayList<DiagnosticItem>()
        val s = sessionStore.current

        // 1. 会话状态
        items += DiagnosticItem(
            name = "1. 登录会话与设备指纹",
            status = if (s.isLoggedIn) DiagnosticStatus.PASS else DiagnosticStatus.WARN,
            detail = if (s.isLoggedIn) {
                "已登录 uin=${maskUin(s.uin)} · 来源=${s.loginSource.ifBlank { "unknown" }} · guid=${s.guid}"
            } else {
                "未登录（仅支持匿名搜索/榜单/歌词，取播需登录）· guid=${s.guid}"
            },
        )

        // 2. 搜索测试
        var probeSong = Song(
            mid = "0039MnYb0qxYhV",
            mediaMid = "003Qui1q2u1Zho",
            title = "晴天",
            artists = "周杰伦",
        )
        var probeName = "晴天"
        val tSearch = System.currentTimeMillis()
        runCatching { searchSongs("晴天", page = 1, pageSize = 5) }
            .onSuccess { list ->
                val dt = System.currentTimeMillis() - tSearch
                if (list.isNotEmpty()) {
                    probeSong = list.first()
                    probeName = "${probeSong.title} - ${probeSong.artists}"
                    val metaTags = buildList {
                        if (probeSong.hasMaster) add("母带")
                        if (probeSong.hasHires) add("Hi-Res")
                        if (probeSong.hasAtmos71) add("全景7.1")
                        if (probeSong.hasAtmos51) add("全景5.1")
                        if (probeSong.hasDolby) add("杜比")
                        if (probeSong.hasAtmos2) add("臻品2.0")
                        if (probeSong.hasFlac) add("FLAC")
                    }.joinToString("/").ifBlank { "基础" }
                    items += DiagnosticItem(
                        name = "2. 搜索接口 (DoSearchForQQMusicDesktop)",
                        status = DiagnosticStatus.PASS,
                        detail = "返回 ${list.size} 首，首条：$probeName · 元数据[$metaTags]",
                        latencyMs = dt,
                    )
                } else {
                    items += DiagnosticItem(
                        name = "2. 搜索接口 (DoSearchForQQMusicDesktop)",
                        status = DiagnosticStatus.WARN,
                        detail = "请求成功但返回空列表",
                        latencyMs = dt,
                    )
                }
            }
            .onFailure { err ->
                items += DiagnosticItem(
                    name = "2. 搜索接口 (DoSearchForQQMusicDesktop)",
                    status = DiagnosticStatus.FAIL,
                    detail = err.message ?: "请求异常",
                    latencyMs = System.currentTimeMillis() - tSearch,
                )
            }

        // 3. 榜单测试
        var chartSongsCache: List<Song> = emptyList()
        val tChart = System.currentTimeMillis()
        runCatching { getChartSongs(26, count = 15) }
            .onSuccess { songs ->
                chartSongsCache = songs
                items += DiagnosticItem(
                    name = "3. 热歌榜 (ToplistInfoServer)",
                    status = if (songs.isNotEmpty()) DiagnosticStatus.PASS else DiagnosticStatus.WARN,
                    detail = if (songs.isNotEmpty()) "获取 ${songs.size} 首，榜首：${songs.first().title}" else "空榜单",
                    latencyMs = System.currentTimeMillis() - tChart,
                )
            }
            .onFailure { err ->
                items += DiagnosticItem(
                    name = "3. 热歌榜 (ToplistInfoServer)",
                    status = DiagnosticStatus.FAIL,
                    detail = err.message ?: "失败",
                    latencyMs = System.currentTimeMillis() - tChart,
                )
            }

        // 4. 歌词测试
        val tLyric = System.currentTimeMillis()
        runCatching { getLyric(probeSong.mid) }
            .onSuccess { lines ->
                items += DiagnosticItem(
                    name = "4. 歌词接口 (fcg_query_lyric_new)",
                    status = if (lines.isNotEmpty()) DiagnosticStatus.PASS else DiagnosticStatus.WARN,
                    detail = "解析 ${lines.size} 行歌词",
                    latencyMs = System.currentTimeMillis() - tLyric,
                )
            }
            .onFailure { err ->
                items += DiagnosticItem(
                    name = "4. 歌词接口 (fcg_query_lyric_new)",
                    status = DiagnosticStatus.FAIL,
                    detail = err.message ?: "失败",
                    latencyMs = System.currentTimeMillis() - tLyric,
                )
            }

        // 4.5 会员权益接口实测（VipLogin.VipLoginInter.vip_login_base）
        if (s.isLoggedIn) {
            val tVip = System.currentTimeMillis()
            val vipResult = runCatching { refreshAccountVipTier() }.getOrNull()
            val dtVip = System.currentTimeMillis() - tVip
            items += if (vipResult != null) {
                val (tier, lvl) = vipResult
                val lvText = if (lvl > 0) " Lv.$lvl" else ""
                val scopeText = if (tier.canUseSvipQuality) "已解锁全部 9 档音质" else "自动收敛为 3 档常规音质"
                DiagnosticItem(
                    name = "4.5 账号会员权益 (vip_login_base)",
                    status = DiagnosticStatus.PASS,
                    detail = "${tier.badgeLabel}$lvText · $scopeText",
                    latencyMs = dtVip,
                )
            } else {
                DiagnosticItem(
                    name = "4.5 账号会员权益 (vip_login_base)",
                    status = DiagnosticStatus.WARN,
                    detail = "暂未获取到会员明细，保守保持全部 9 档可见",
                    latencyMs = dtVip,
                )
            }
        }

        // 5. SVIP 高阶与标准音质明文直连探测（自动挑选具备对应母源元数据的曲目实测 UrlGetVkey + HEAD）
        val pool = buildList {
            add(probeSong)
            addAll(chartSongsCache)
        }
        val probeTiers = sessionStore.current.availableQualities
        var anyVipSuccess = false
        for (q in probeTiers) {
            val targetSong = pool.firstOrNull { it.hasFileMeta && it.mayHaveQuality(q) } ?: probeSong
            val tVkey = System.currentTimeMillis()
            val probe = runCatching {
                probeVkeyQuality(targetSong.mid, targetSong.effectiveMediaMid, q)
            }.getOrElse { Result.failure(it) }
            val dt = System.currentTimeMillis() - tVkey
            val hasSourceMeta = !targetSong.hasFileMeta || targetSong.mayHaveQuality(q)
            if (probe.isSuccess) {
                val (play, head) = probe.getOrThrow()
                val ok = head in 200..299 || head == 206
                if (ok) anyVipSuccess = true
                items += DiagnosticItem(
                    name = "5. 明文音源 [${q.shortLabel}/${q.prefix}]",
                    status = if (ok) DiagnosticStatus.PASS else DiagnosticStatus.WARN,
                    detail = "${targetSong.title} · ${play.fileName} · HEAD=$head ${if (ok) "可直连播放" else "CDN 拒绝"}",
                    latencyMs = dt,
                )
            } else {
                val errMsg = probe.exceptionOrNull()?.message ?: "无 purl"
                val extra = if (!hasSourceMeta) "（样本曲无此档母源）" else if (q.isSvip) "（服务端可能仅下发加密版）" else ""
                items += DiagnosticItem(
                    name = "5. 明文音源 [${q.shortLabel}/${q.prefix}]",
                    status = if (s.isLoggedIn) DiagnosticStatus.WARN else DiagnosticStatus.FAIL,
                    detail = "${targetSong.title} · $errMsg$extra",
                    latencyMs = dt,
                )
            }
        }
        if (!anyVipSuccess) {
            val tFree = System.currentTimeMillis()
            val freeProbe = runCatching {
                probeVkeyQuality("0018RVIh1zYTVW", "004bUBjX3rQunZ", AudioQuality.STANDARD_128)
            }.getOrElse { Result.failure(it) }
            val dt = System.currentTimeMillis() - tFree
            if (freeProbe.isSuccess) {
                val (play, head) = freeProbe.getOrThrow()
                val ok = head in 200..299 || head == 206
                items += DiagnosticItem(
                    name = "5b. 非 VIP 曲目直连校验 [128k]",
                    status = if (ok) DiagnosticStatus.PASS else DiagnosticStatus.WARN,
                    detail = "完美夏天 (${play.fileName}) · HEAD=$head ${if (ok) "可直连播放（VIP 曲目需会员权益）" else "不可直连"}",
                    latencyMs = dt,
                )
            }
        }

        // 5c. 本机高阶音频解码器检测（FLAC / OGG Vorbis / 杜比 E-AC3-JOC）
        items += inspectAudioDecoderCapabilities()

        // 6. 个人歌单测试
        val tPl = System.currentTimeMillis()
        if (!s.isLoggedIn) {
            items += DiagnosticItem(
                name = "6. 我的歌单 / 我喜欢",
                status = DiagnosticStatus.WARN,
                detail = "跳过：需要先登录",
            )
        } else {
            runCatching { getMyPlaylists() }
                .onSuccess { pls ->
                    items += DiagnosticItem(
                        name = "6. 我的歌单 / 我喜欢",
                        status = if (pls.isNotEmpty()) DiagnosticStatus.PASS else DiagnosticStatus.WARN,
                        detail = if (pls.isNotEmpty()) {
                            "共 ${pls.size} 个歌单，首个：${pls.first().title} (${pls.first().songCount}首)"
                        } else {
                            "未读到歌单（检查 Cookie 是否含完整主页权限）"
                        },
                        latencyMs = System.currentTimeMillis() - tPl,
                    )
                }
                .onFailure { err ->
                    items += DiagnosticItem(
                        name = "6. 我的歌单 / 我喜欢",
                        status = DiagnosticStatus.FAIL,
                        detail = err.message ?: "请求失败",
                        latencyMs = System.currentTimeMillis() - tPl,
                    )
                }
        }

        return items
    }

    private fun inspectAudioDecoderCapabilities(): DiagnosticItem {
        return runCatching {
            val codecs = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter { !it.isEncoder }
            fun hasMime(mime: String): Boolean = codecs.any { info ->
                info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
            }
            val flac = hasMime("audio/flac")
            val vorbis = hasMime("audio/vorbis")
            val eac3 = hasMime("audio/eac3")
            val eac3Joc = hasMime("audio/eac3-joc")
            DiagnosticItem(
                name = "5c. 本机高阶解码器 (MediaCodec)",
                status = if (flac && vorbis) DiagnosticStatus.PASS else DiagnosticStatus.WARN,
                detail = "FLAC=${if (flac) "✓" else "✗"} · OGG=${if (vorbis) "✓" else "✗"} · 杜比E-AC3=${if (eac3) "✓" else "✗"} · 杜比全景声JOC=${if (eac3Joc) "✓" else "✗"}",
            )
        }.getOrElse { err ->
            DiagnosticItem(
                name = "5c. 本机高阶解码器 (MediaCodec)",
                status = DiagnosticStatus.WARN,
                detail = "探测异常：${err.message}",
            )
        }
    }

    // ---- 内部解析工具 ----------------------------------------------------------

    private fun parseSongArray(arr: JSONArray): List<Song> {
        val out = ArrayList<Song>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val mid = obj.optString("mid").ifBlank { obj.optString("songmid") }
            if (mid.isBlank()) continue
            val fileObj = obj.optJSONObject("file")
            val mediaMid = fileObj?.optString("media_mid")?.takeIf { it.isNotBlank() }
                ?: fileObj?.optString("strMediaMid")?.takeIf { it.isNotBlank() }
                ?: obj.optString("strMediaMid").takeIf { it.isNotBlank() }
                ?: obj.optString("media_mid").takeIf { it.isNotBlank() }
                ?: ""
            val id = obj.optLong("id", obj.optLong("songid", 0L))
            val songType = obj.optInt("type", obj.optInt("songtype", 0))
            val title = obj.optString("name")
                .ifBlank { obj.optString("title") }
                .ifBlank { obj.optString("songname") }
            val singersArr = obj.optJSONArray("singer")
            val artists = buildString {
                if (singersArr != null) {
                    for (j in 0 until singersArr.length()) {
                        val sName = singersArr.optJSONObject(j)?.optString("name").orEmpty()
                        if (sName.isNotBlank()) {
                            if (isNotEmpty()) append(" / ")
                            append(sName)
                        }
                    }
                }
            }.ifBlank { "未知歌手" }

            val albumObj = obj.optJSONObject("album")
            val albumMid = albumObj?.optString("mid")?.takeIf { it.isNotBlank() }
                ?: obj.optString("albummid")
            val albumName = albumObj?.optString("name")?.takeIf { it.isNotBlank() }
                ?: albumObj?.optString("title")?.takeIf { it.isNotBlank() }
                ?: obj.optString("albumname")
            val interval = obj.optInt("interval", 0)
            val pay = obj.optJSONObject("pay")
            val isVip = (pay?.optInt("pay_play", 0) ?: 0) == 1 ||
                (pay?.optInt("payplay", 0) ?: 0) == 1

            val sizeNew = fileObj?.optJSONArray("size_new")
            fun sizeNewAt(idx: Int): Long = sizeNew?.optLong(idx, 0L) ?: 0L
            val sizeHires = fileObj?.optLong("size_hires", 0L) ?: 0L
            val sizeFlac = fileObj?.optLong("size_flac", 0L) ?: obj.optLong("sizeflac", 0L)
            val sizeDolby = fileObj?.optLong("size_dolby", 0L) ?: 0L
            val hasFileMeta = fileObj != null && (
                sizeNew != null ||
                    fileObj.has("size_hires") ||
                    fileObj.has("size_flac") ||
                    fileObj.has("size_320mp3") ||
                    fileObj.has("size_128mp3")
                )

            val volumeObj = obj.optJSONObject("volume")
            val rawVolGain = volumeObj?.optDouble("gain", Double.NaN)?.toFloat() ?: Float.NaN
            val rawVolPeak = volumeObj?.optDouble("peak", Double.NaN)?.toFloat() ?: Float.NaN
            val rawVolLra = volumeObj?.optDouble("lra", 0.0)?.toFloat()?.takeIf { it.isFinite() && it >= 0f } ?: 0f
            val hasVolumeMeta = rawVolGain.isFinite() &&
                rawVolPeak.isFinite() &&
                rawVolPeak > 0.001f &&
                rawVolGain in -30f..24f &&
                (kotlin.math.abs(rawVolGain) > 0.001f || rawVolLra > 0.001f)

            out += Song(
                mid = mid,
                mediaMid = mediaMid,
                id = id,
                songType = songType,
                title = title.ifBlank { mid },
                artists = artists,
                albumMid = albumMid,
                albumName = albumName,
                durationSec = interval,
                isVip = isVip,
                hasMaster = sizeNewAt(0) > 0L,
                hasHires = sizeHires > 0L,
                hasAtmos2 = sizeNewAt(1) > 0L,
                hasAtmos51 = sizeNewAt(2) > 0L,
                hasAtmos71 = sizeNewAt(6) > 0L,
                hasDolby = sizeDolby > 0L,
                hasFlac = sizeFlac > 0L,
                hasFileMeta = hasFileMeta,
                genreCode = obj.optInt("genre", 0),
                volumeGainDb = if (hasVolumeMeta) rawVolGain else 0f,
                volumePeak = if (hasVolumeMeta) rawVolPeak else 0f,
                volumeLra = if (hasVolumeMeta) rawVolLra else 0f,
                hasVolumeMeta = hasVolumeMeta,
            )
        }
        return out
    }

    private fun decodeMaybeBase64(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.contains("[0") || trimmed.contains("[ti:") || trimmed.contains("\n")) {
            return unescapeHtmlEntities(trimmed)
        }
        return runCatching {
            val decoded = String(Base64.decode(trimmed, Base64.DEFAULT), Charsets.UTF_8)
            unescapeHtmlEntities(decoded)
        }.getOrElse { unescapeHtmlEntities(trimmed) }
    }

    private fun unescapeHtmlEntities(s: String): String {
        if (!s.contains('&')) return s
        return s.replace("&apos;", "'")
            .replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&#10;", "\n")
            .replace("&#32;", " ")
            .replace("&#39;", "'")
    }

    private fun parseSongCountFromSubtitle(subtitle: String): Int {
        return SONG_COUNT_SUBTITLE_REGEX.find(subtitle)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun formatPlayCount(count: Long): String = when {
        count >= 100_000_000L -> "%.1f亿".format(count / 100_000_000.0)
        count >= 10_000L -> "%.1f万".format(count / 10_000.0)
        count > 0L -> count.toString()
        else -> ""
    }

    private fun normalizeHttps(url: String): String {
        val u = url.trim()
        return when {
            u.startsWith("//") -> "https:$u"
            u.startsWith("http://") -> "https://" + u.removePrefix("http://")
            else -> u
        }
    }

    private fun maskUin(uin: String): String {
        if (uin.length <= 4) return uin
        return uin.take(2) + "***" + uin.takeLast(2)
    }

    companion object {
        private const val AUTO_REFRESH_COOLDOWN_MS = 10L * 60L * 1000L
        private const val MAX_REPLACEMENT_ATTEMPTS = 3
        private const val MAX_REPLACEMENT_CACHE_SIZE = 200

        private val MUSICU_WRITE_ATTEMPTS = listOf(
            true to false,
            true to true,
            false to true,
        )
        private val playlistIoPool = Executors.newFixedThreadPool(3) { r ->
            Thread(r, "qqcar-repo-io").apply { isDaemon = true }
        }
        private val COMMENT_CALENDAR_TL = ThreadLocal.withInitial { GregorianCalendar() }
        private val DATA_RID_REGEX = Regex("data-rid\\s*=\\s*[\"'](\\d+)[\"']")
        private val SONG_COUNT_SUBTITLE_REGEX = Regex("(\\d+)\\s*首")
        private val BRACKET_CONTENT_REGEX = Regex("\\([^)]*\\)|\\[[^\\]]*]|《[^》]*》")
        private val DASH_SUFFIX_REGEX = Regex("\\s+[-–—]\\s+(live|dj|remix|mix|demo|inst|instrumental|acoustic|piano|guitar|cover|现场|伴奏|纯音乐|混音|翻唱|铃声|片段|高潮版|变速|加速|降调|升调|钢琴版|吉他版|粤语版|国语版|日语版|英文版|重制版|remaster(?:ed)?).*$")
        private val MULTI_SPACE_REGEX = Regex("\\s+")
        private val ARTIST_SPLIT_REGEX = Regex("\\s*(?:/|、|,|&|×|\\bfeat\\.?|\\bft\\.?)\\s*", RegexOption.IGNORE_CASE)

        /** 衍生版本强互斥特征组（同组必须同有或同无，绝不把原版误替成 Live/DJ/伴奏/翻唱/变速/器乐版）。 */
        private val VERSION_MARKER_GROUPS: Map<String, List<String>> = mapOf(
            "live" to listOf("live", "现场", "演唱会", "音乐节", "concert", "unplugged", "不插电"),
            "dj" to listOf("dj", "remix", "mix", "混音", "电音", "夜店", "mashup", "串烧", "club"),
            "inst" to listOf("伴奏", "instrumental", "inst", "纯音乐", "karaoke", "ktv", "消音", "off vocal", "backing track"),
            "cover" to listOf("翻唱", "cover"),
            "edit" to listOf("铃声", "片段", "高潮版", "高潮", "sped up", "speed up", "slowed", "0.8x", "1.2x", "变速", "加速", "降调", "升调", "clip", "cut"),
            "arrange" to listOf(
                "钢琴版", "吉他版", "古筝版", "笛子版", "小提琴版", "弦乐版", "交响版",
                "戏腔版", "说唱版", "rap版", "男声版", "女声版", "合唱版", "独唱版",
                "清唱", "a cappella", "acappella", "demo", "试听", "acoustic", "piano", "guitar",
            ),
        )

        /** 语种版本特征组（防止国语/粤语/日语/英文跨语种误替）。 */
        private val LANGUAGE_MARKER_GROUPS: Map<String, List<String>> = mapOf(
            "lang_cantonese" to listOf("粤语", "cantonese"),
            "lang_mandarin" to listOf("国语", "普通话", "mandarin"),
            "lang_japanese" to listOf("日语", "日文", "japanese"),
            "lang_english" to listOf("英文版", "英语版", "english version", "english ver"),
        )

        private val cachedDolbySupport: Boolean by lazy {
            runCatching {
                val codecs = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter { !it.isEncoder }
                codecs.any { info ->
                    info.supportedTypes.any { mime ->
                        mime.equals("audio/eac3-joc", ignoreCase = true) ||
                            mime.equals("audio/eac3", ignoreCase = true)
                    }
                }
            }.getOrDefault(false)
        }

        /** 检测本机是否具备杜比 E-AC3 / E-AC3-JOC (D004) 解码器。 */
        fun deviceSupportsDolbyEac3(): Boolean = cachedDolbySupport

        /** 判断异常链中是否属于弱网超时、无网或底层套接字断联错误，供取播链路快速短路降级。 */
        internal fun isNetworkConnectivityError(throwable: Throwable?): Boolean {
            var cur = throwable
            var depth = 0
            while (cur != null && depth < 8) {
                if (cur is SocketTimeoutException ||
                    cur is UnknownHostException ||
                    cur is ConnectException ||
                    cur is NoRouteToHostException ||
                    cur is SocketException ||
                    cur is SSLException ||
                    cur is InterruptedIOException
                ) {
                    return true
                }
                if (cur is IOException) {
                    val msg = cur.message.orEmpty()
                    if (msg.contains("timeout", ignoreCase = true) ||
                        msg.contains("timed out", ignoreCase = true) ||
                        msg.contains("failed to connect", ignoreCase = true) ||
                        msg.contains("unable to resolve host", ignoreCase = true) ||
                        msg.contains("network is unreachable", ignoreCase = true) ||
                        msg.contains("connection reset", ignoreCase = true) ||
                        msg.contains("connection abort", ignoreCase = true) ||
                        msg.contains("software caused connection abort", ignoreCase = true)
                    ) {
                        return true
                    }
                }
                cur = cur.cause
                depth++
            }
            return false
        }

        internal fun formatNetworkFailureReason(throwable: Throwable): String {
            var cur: Throwable? = throwable
            var depth = 0
            while (cur != null && depth < 8) {
                when (cur) {
                    is SocketTimeoutException, is InterruptedIOException ->
                        return "网络请求超时，请检查车机网络连接后重试"
                    is UnknownHostException ->
                        return "当前网络不可用（无法解析服务器地址），请检查车机网络"
                    is ConnectException, is NoRouteToHostException ->
                        return "无法连接音频服务器，请检查车机网络连接"
                    is SSLException ->
                        return "安全连接中断，请检查车机网络或系统时间后重试"
                    is SocketException ->
                        return "网络连接中断，请稍后重试"
                }
                cur = cur.cause
                depth++
            }
            return "网络异常（${throwable.message ?: throwable.javaClass.simpleName}），请稍后重试"
        }
    }
}
