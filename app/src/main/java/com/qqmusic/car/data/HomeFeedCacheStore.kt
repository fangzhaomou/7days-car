package com.qqmusic.car.data

import android.content.Context
import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Immutable
data class CachedHomeFeed(
    val daily30Title: String = "每日30首",
    val daily30CoverUrl: String = "",
    val daily30PlaylistId: String = "",
    val daily30Songs: List<Song> = emptyList(),
    val guessSongs: List<Song> = emptyList(),
    val forYouTitle: String = "为你推荐",
    val forYouSongs: List<Song> = emptyList(),
    val entryCards: List<RecommendEntryCard> = emptyList(),
    val featuredPlaylists: List<PlaylistSummary> = emptyList(),
    val savedAtMs: Long = 0L,
) {
    val hasContent: Boolean
        get() = daily30Songs.isNotEmpty() || guessSongs.isNotEmpty() ||
            forYouSongs.isNotEmpty() || featuredPlaylists.isNotEmpty() || entryCards.isNotEmpty()
}

/**
 * 轻量级首页 SWR (Stale-While-Revalidate) 本地瞬开缓存：
 * - 使用独立原子文件（`filesDir/home_feed_swr_v1.json`）替代大体积 SharedPreferences，
 *   彻底避免冷启主线程 XML 解析与 `Activity.onStop` 时 `QueuedWork.waitToFinish()` 卡顿；
 * - 复用 [SongJsonCodec] 完整保留 `songType` 与 `isVip` 元数据，并自动兼容历史 SharedPreferences 一次性迁移。
 */
class HomeFeedCacheStore(context: Context) {
    private val appContext = context.applicationContext
    private val cacheFile = File(appContext.filesDir, CACHE_FILE_NAME)
    private val writeLock = Any()

    fun load(): CachedHomeFeed? = runCatching {
        val raw = when {
            cacheFile.isFile -> cacheFile.readText(Charsets.UTF_8)
            else -> migrateLegacyPrefsIfPresent()
        } ?: return null
        val root = JSONObject(raw)
        val feed = CachedHomeFeed(
            daily30Title = root.optString("d30t", "每日30首"),
            daily30CoverUrl = root.optString("d30c", ""),
            daily30PlaylistId = root.optString("d30id", ""),
            daily30Songs = SongJsonCodec.decodeList(root.optJSONArray("d30s")),
            guessSongs = SongJsonCodec.decodeList(root.optJSONArray("gs")),
            forYouTitle = root.optString("fyt", "为你推荐"),
            forYouSongs = SongJsonCodec.decodeList(root.optJSONArray("fys")),
            entryCards = decodeEntryCards(root.optJSONArray("ec")),
            featuredPlaylists = decodePlaylists(root.optJSONArray("fp")),
            savedAtMs = root.optLong("ts", 0L),
        )
        feed.takeIf { it.hasContent }
    }.getOrNull()

    fun save(feed: CachedHomeFeed) {
        if (!feed.hasContent) return
        runCatching {
            val root = JSONObject()
                .put("d30t", feed.daily30Title)
                .put("d30c", feed.daily30CoverUrl)
                .put("d30id", feed.daily30PlaylistId)
                .put("d30s", SongJsonCodec.encodeList(feed.daily30Songs, limit = 30))
                .put("gs", SongJsonCodec.encodeList(feed.guessSongs, limit = 20))
                .put("fyt", feed.forYouTitle)
                .put("fys", SongJsonCodec.encodeList(feed.forYouSongs, limit = 24))
                .put("ec", encodeEntryCards(feed.entryCards.take(12)))
                .put("fp", encodePlaylists(feed.featuredPlaylists.take(18)))
                .put("ts", System.currentTimeMillis())
            val json = root.toString()
            synchronized(writeLock) {
                val tmp = File(cacheFile.parentFile, "$CACHE_FILE_NAME.tmp")
                tmp.writeText(json, Charsets.UTF_8)
                if (!tmp.renameTo(cacheFile)) {
                    cacheFile.writeText(json, Charsets.UTF_8)
                    tmp.delete()
                }
            }
        }
    }

    fun clear() {
        synchronized(writeLock) {
            runCatching { cacheFile.delete() }
            runCatching {
                appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().clear().apply()
            }
        }
    }

    private fun migrateLegacyPrefsIfPresent(): String? {
        val legacyPrefs = appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        val raw = legacyPrefs.getString(LEGACY_KEY_FEED_JSON, null) ?: return null
        synchronized(writeLock) {
            runCatching {
                val tmp = File(cacheFile.parentFile, "$CACHE_FILE_NAME.tmp")
                tmp.writeText(raw, Charsets.UTF_8)
                if (!tmp.renameTo(cacheFile)) {
                    cacheFile.writeText(raw, Charsets.UTF_8)
                    tmp.delete()
                }
                legacyPrefs.edit().clear().apply()
            }
        }
        return raw
    }

    private fun encodeEntryCards(list: List<RecommendEntryCard>): JSONArray = JSONArray().apply {
        list.forEach { c ->
            put(
                JSONObject()
                    .put("id", c.id)
                    .put("t", c.title)
                    .put("s", c.subtitle)
                    .put("c", c.coverUrl)
                    .put("st", c.subtype)
            )
        }
    }

    private fun decodeEntryCards(arr: JSONArray?): List<RecommendEntryCard> {
        if (arr == null || arr.length() == 0) return emptyList()
        val out = ArrayList<RecommendEntryCard>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank()) continue
            out += RecommendEntryCard(
                id = id,
                title = o.optString("t"),
                subtitle = o.optString("s"),
                coverUrl = o.optString("c"),
                subtype = o.optInt("st", 0),
            )
        }
        return out
    }

    private fun encodePlaylists(list: List<PlaylistSummary>): JSONArray = JSONArray().apply {
        list.forEach { p ->
            put(
                JSONObject()
                    .put("id", p.id)
                    .put("t", p.title)
                    .put("c", p.coverUrl)
                    .put("sc", p.songCount)
                    .put("s", p.subtitle)
                    .put("cn", p.creatorName)
                    .put("pc", p.playCountText)
            )
        }
    }

    private fun decodePlaylists(arr: JSONArray?): List<PlaylistSummary> {
        if (arr == null || arr.length() == 0) return emptyList()
        val out = ArrayList<PlaylistSummary>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank()) continue
            out += PlaylistSummary(
                id = id,
                title = o.optString("t"),
                coverUrl = o.optString("c"),
                songCount = o.optInt("sc", 0),
                subtitle = o.optString("s"),
                creatorName = o.optString("cn"),
                playCountText = o.optString("pc"),
            )
        }
        return out
    }

    companion object {
        private const val CACHE_FILE_NAME = "home_feed_swr_v1.json"
        private const val LEGACY_PREFS_NAME = "qqmusic_car_home_swr_cache"
        private const val LEGACY_KEY_FEED_JSON = "home_feed_v1"
    }
}
