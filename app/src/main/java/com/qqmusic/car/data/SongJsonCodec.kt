package com.qqmusic.car.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 统一的 Song JSON 编解码器（供 HomeFeedCacheStore 与 QqSessionStore 共用）：
 * - 完整持久化全部 18 个曲目元数据字段（含 `songType`、`isVip` 与多档音质标记）；
 * - 向下兼容历史缓存中的 `"m"` 与 `"mid"` 两种主键名，升级零数据丢失。
 */
internal object SongJsonCodec {

    fun encode(s: Song): JSONObject = JSONObject().apply {
        put("mid", s.mid)
        if (s.mediaMid.isNotEmpty()) put("mm", s.mediaMid)
        if (s.id != 0L) put("id", s.id)
        if (s.songType != 0) put("st", s.songType)
        put("t", s.title)
        put("a", s.artists)
        if (s.albumMid.isNotEmpty()) put("am", s.albumMid)
        if (s.albumName.isNotEmpty()) put("an", s.albumName)
        if (s.durationSec != 0) put("d", s.durationSec)
        if (s.isVip) put("v", true)
        if (s.hasMaster) put("hm", true)
        if (s.hasHires) put("hh", true)
        if (s.hasAtmos2) put("h2", true)
        if (s.hasAtmos51) put("h5", true)
        if (s.hasAtmos71) put("h7", true)
        if (s.hasDolby) put("hd", true)
        if (s.hasFlac) put("hf", true)
        if (s.hasFileMeta) put("fm", true)
        if (s.genreCode != 0) put("g", s.genreCode)
        if (s.hasVolumeMeta) {
            put("vm", true)
            put("vg", s.volumeGainDb.toDouble())
            put("vp", s.volumePeak.toDouble())
            if (s.volumeLra > 0f) put("vl", s.volumeLra.toDouble())
        }
    }

    fun decode(o: JSONObject?): Song? {
        if (o == null) return null
        val mid = o.optString("mid").ifBlank { o.optString("m") }
        if (mid.isBlank()) return null
        return Song(
            mid = mid,
            mediaMid = o.optString("mm"),
            id = o.optLong("id", 0L),
            songType = o.optInt("st", 0),
            title = o.optString("t", mid),
            artists = o.optString("a", "未知歌手"),
            albumMid = o.optString("am"),
            albumName = o.optString("an"),
            durationSec = o.optInt("d", 0),
            isVip = o.optBoolean("v", false),
            hasMaster = o.optBoolean("hm", false),
            hasHires = o.optBoolean("hh", false),
            hasAtmos2 = o.optBoolean("h2", false),
            hasAtmos51 = o.optBoolean("h5", false),
            hasAtmos71 = o.optBoolean("h7", false),
            hasDolby = o.optBoolean("hd", false),
            hasFlac = o.optBoolean("hf", false),
            hasFileMeta = o.optBoolean("fm", false),
            genreCode = o.optInt("g", 0),
            volumeGainDb = o.optDouble("vg", 0.0).toFloat().takeIf { it.isFinite() } ?: 0f,
            volumePeak = o.optDouble("vp", 0.0).toFloat().takeIf { it.isFinite() && it >= 0f } ?: 0f,
            volumeLra = o.optDouble("vl", 0.0).toFloat().takeIf { it.isFinite() && it >= 0f } ?: 0f,
            hasVolumeMeta = o.optBoolean("vm", false),
        )
    }

    fun encodeList(list: List<Song>, limit: Int = Int.MAX_VALUE): JSONArray {
        val count = minOf(list.size, limit)
        return JSONArray().apply {
            for (i in 0 until count) {
                put(encode(list[i]))
            }
        }
    }

    fun decodeList(arr: JSONArray?): List<Song> {
        if (arr == null || arr.length() == 0) return emptyList()
        val out = ArrayList<Song>(arr.length())
        for (i in 0 until arr.length()) {
            decode(arr.optJSONObject(i))?.let { out += it }
        }
        return out
    }
}
