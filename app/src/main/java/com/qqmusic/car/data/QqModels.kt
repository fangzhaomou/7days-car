package com.qqmusic.car.data

import androidx.compose.runtime.Immutable

@Immutable
data class Song(
    val mid: String,
    val mediaMid: String = "",
    val id: Long = 0L,
    val songType: Int = 0,
    val title: String,
    val artists: String,
    val albumMid: String = "",
    val albumName: String = "",
    val durationSec: Int = 0,
    val isVip: Boolean = false,
    val hasMaster: Boolean = false,
    val hasHires: Boolean = false,
    val hasAtmos2: Boolean = false,
    val hasAtmos51: Boolean = false,
    val hasAtmos71: Boolean = false,
    val hasDolby: Boolean = false,
    val hasFlac: Boolean = false,
    val hasFileMeta: Boolean = false,
    val genreCode: Int = 0,
    /** QQ 音乐官方预计算的整曲响度增益（基于 -18 LUFS 基准，单位 dB），用于曲目级固定音量均衡。 */
    val volumeGainDb: Float = 0f,
    /** QQ 音乐官方预计算的整曲归一化峰值（0.0..1.0+），用于严格峰值防削顶。 */
    val volumePeak: Float = 0f,
    /** QQ 音乐官方预计算的整曲响度动态范围（LRA，单位 LU）。 */
    val volumeLra: Float = 0f,
    /** 是否携带有效的官方响度元数据（过滤全 0 占位）。 */
    val hasVolumeMeta: Boolean = false,
    /** 自定义封面 URI（用于无线 CarPlay 专辑封面本地缓存等非 QQ 音乐 CDN 音源，空字符串时走默认 albumMid CDN）。 */
    val customCoverUrl: String = "",
) {
    val effectiveMediaMid: String
        get() = mediaMid.ifBlank { mid }

    val isCarPlayVirtual: Boolean
        get() = mid.startsWith("carplay:")

    val coverUrl: String
        get() = when {
            customCoverUrl.isNotBlank() -> customCoverUrl
            albumMid.isNotBlank() -> "https://y.gtimg.cn/music/photo_new/T002R500x500M000$albumMid.jpg"
            else -> ""
        }

    val mediaId: String
        get() = mid

    /** 若曲目附带 file.size_* 元数据，则按实际可用档位过滤，避免无效探测耗时。 */
    fun mayHaveQuality(quality: AudioQuality): Boolean {
        if (!hasFileMeta) return true
        return when (quality) {
            AudioQuality.MASTER -> hasMaster
            AudioQuality.HIRES -> hasHires
            AudioQuality.ATMOS_2 -> hasAtmos2
            AudioQuality.ATMOS_51 -> hasAtmos51
            AudioQuality.ATMOS_71 -> hasAtmos71
            AudioQuality.DOLBY -> hasDolby
            AudioQuality.FLAC -> hasFlac
            AudioQuality.HQ_320, AudioQuality.STANDARD_128 -> true
        }
    }

    /** 用于歌曲列表展示的最高阶音质徽标。 */
    val topQualityBadge: String?
        get() = when {
            hasMaster -> "母带"
            hasHires -> "Hi-Res"
            hasDolby -> "杜比"
            hasAtmos51 || hasAtmos71 -> "全景"
            hasAtmos2 -> "臻品"
            hasFlac -> "SQ"
            else -> null
        }
}

@Immutable
data class PlaylistSummary(
    val id: String,
    val title: String,
    val coverUrl: String = "",
    val songCount: Int = 0,
    val subtitle: String = "",
    val isFavorite: Boolean = false,
    val dirId: Int = 0,
    val creatorName: String = "",
    val playCountText: String = "",
    val isCollected: Boolean = false,
    val isOwnCreated: Boolean = false,
)

@Immutable
data class PlaylistCategory(
    val id: Int,
    val name: String,
)

@Immutable
data class AlbumArea(
    val id: Int,
    val name: String,
)

@Immutable
data class AlbumSummary(
    val mid: String,
    val id: Long = 0L,
    val title: String,
    val artists: String = "",
    val coverUrl: String = "",
    val publishDate: String = "",
    val songCount: Int = 0,
    val company: String = "",
    val description: String = "",
    val isCollected: Boolean = false,
) {
    val effectiveCoverUrl: String
        get() = coverUrl.ifBlank {
            if (mid.isNotBlank()) "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg" else ""
        }

    val publishYear: String
        get() = publishDate.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) }.orEmpty()
}

@Immutable
data class AlbumDetail(
    val album: AlbumSummary,
    val songs: List<Song>,
)

@Immutable
data class ChartInfo(
    val topId: Int,
    val title: String,
    val subtitle: String,
)

@Immutable
data class RecommendEntryCard(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val coverUrl: String = "",
    val subtype: Int = 0,
)

data class HomeRecommendBundle(
    val daily30PlaylistId: String = "",
    val daily30Title: String = "每日30首",
    val daily30CoverUrl: String = "",
    val entryCards: List<RecommendEntryCard> = emptyList(),
    val forYouTitle: String = "为你推荐",
    val forYouModuleId: String = "minister@5@liked_songs",
    val forYouShelfId: String = "207",
    val forYouSongs: List<Song> = emptyList(),
)

@Immutable
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translation: String = "",
)

@Immutable
data class SongComment(
    val id: String,
    val author: String,
    val avatarUrl: String = "",
    val content: String,
    val praiseCount: Int = 0,
    val timeText: String = "",
    val isHot: Boolean = false,
)

data class PlayUrlResult(
    val url: String,
    val quality: AudioQuality,
    val fileName: String,
    val note: String = "",
    val replacedSong: Song? = null,
    val replaceNotice: String = "",
)

enum class DiagnosticStatus {
    PASS,
    WARN,
    FAIL,
}

@Immutable
data class DiagnosticItem(
    val name: String,
    val status: DiagnosticStatus,
    val detail: String,
    val latencyMs: Long = 0L,
)
