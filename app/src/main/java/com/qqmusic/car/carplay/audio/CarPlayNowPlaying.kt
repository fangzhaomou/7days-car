package com.qqmusic.car.carplay.audio

import androidx.compose.runtime.Immutable
import com.qqmusic.car.data.Song
import kotlin.math.abs

/**
 * Apple iAP2 NowPlaying 播放状态枚举（对应 PlaybackAttributes TLV `0x00`）。
 */
enum class CarPlayPlaybackStatus(val rawCode: Int) {
    STOPPED(0),
    PLAYING(1),
    PAUSED(2),
    SEEK_FORWARD(3),
    SEEK_BACKWARD(4),
    ;

    val isActivePlayback: Boolean
        get() = this == PLAYING || this == SEEK_FORWARD || this == SEEK_BACKWARD

    companion object {
        fun fromRaw(code: Int): CarPlayPlaybackStatus = when (code) {
            1 -> PLAYING
            2 -> PAUSED
            3 -> SEEK_FORWARD
            4 -> SEEK_BACKWARD
            else -> STOPPED
        }
    }
}

/**
 * iAP2 `0x5001 NowPlayingUpdate` 单次增量消息解析结果。
 * iOS 每次仅下发发生变化的字段，未携带字段保持为 `null`，合并时保留原值。
 */
data class CarPlayNowPlayingDelta(
    val persistentId: Long? = null,
    val title: String? = null,
    val artist: String? = null,
    val albumTitle: String? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val durationMs: Long? = null,
    val artworkTransferId: Int? = null,
    val playbackStatus: CarPlayPlaybackStatus? = null,
    val elapsedMs: Long? = null,
    val queueIndex: Int? = null,
    val queueCount: Int? = null,
    val shuffleMode: Int? = null,
    val repeatMode: Int? = null,
    val appName: String? = null,
    val appBundleId: String? = null,
    val setElapsedTimeAvailable: Boolean? = null,
) {
    val hasAnyField: Boolean
        get() = persistentId != null ||
            title != null ||
            artist != null ||
            albumTitle != null ||
            albumArtist != null ||
            genre != null ||
            durationMs != null ||
            artworkTransferId != null ||
            playbackStatus != null ||
            elapsedMs != null ||
            queueIndex != null ||
            queueCount != null ||
            shuffleMode != null ||
            repeatMode != null ||
            appName != null ||
            appBundleId != null ||
            setElapsedTimeAvailable != null
}

/**
 * 无线 CarPlay 当前播放音乐统一状态：
 * - `activeAsMusicSource == true` 表示 CarPlay 已接管左侧音乐区与系统 `MediaSession`；
 * - 遵守用户确认的「手动点击切回才切」规则：CarPlay 暂停或音频流静默时保持 `activeAsMusicSource = true`，
 *   仅在用户点击「切回 QQ 音乐」、QQ 音乐主动起播、关闭「允许 CarPlay 媒体」开关或 CarPlay 断连时才清除。
 */
@Immutable
data class CarPlayNowPlayingState(
    val connected: Boolean = false,
    val iap2Active: Boolean = false,
    val activeAsMusicSource: Boolean = false,
    val hasAudioStreamActive: Boolean = false,
    val hasMetadataStatus: Boolean = false,
    val trackSessionSeq: Long = 0L,
    val persistentId: Long = 0L,
    val title: String = "",
    val lockedTrackTitle: String = "",
    val liveLyricLine: String = "",
    val isLyricTitleStream: Boolean = false,
    val hasReliableProgress: Boolean = true,
    val trackStartedRealtimeMs: Long = 0L,
    val lastTitleChangedRealtimeMs: Long = 0L,
    val titleChangesInTrack: Int = 0,
    val artist: String = "",
    val albumTitle: String = "",
    val albumArtist: String = "",
    val genre: String = "",
    val durationMs: Long = 0L,
    val playbackStatus: CarPlayPlaybackStatus = CarPlayPlaybackStatus.STOPPED,
    val elapsedMs: Long = 0L,
    val elapsedAnchorRealtimeMs: Long = 0L,
    val queueIndex: Int = 0,
    val queueCount: Int = 0,
    val appName: String = "",
    val appBundleId: String = "",
    val setElapsedTimeAvailable: Boolean? = null,
    val artworkTransferId: Int = -1,
    val artworkFileUri: String = "",
    val artworkRevision: Long = 0L,
    val artworkIsFallback: Boolean = false,
) {
    /**
     * 当前是否处于播放中：
     * - 收到 iAP2 `PlaybackStatus` 后以其为准（确保 CarPlay 暂停秒变暂停态）；
     * - 握手初期尚未收到元数据状态时，兜底依据 CarPlay 媒体音频流活跃态。
     */
    val isPlaying: Boolean
        get() = if (hasMetadataStatus) {
            playbackStatus.isActivePlayback
        } else {
            hasAudioStreamActive
        }

    /**
     * 当第三方 iOS 音乐 App 开启「车载蓝牙歌词」后，部分 App 会把 `artist` 写成 `"歌名 - 歌手"` 或把歌名/专辑放在 `albumTitle`。
     * 解析稳定的展示歌名与歌手，避免每句歌词覆盖主标题导致视觉闪烁。
     */
    private val parsedArtistPair: Pair<String, String>?
        get() = parseDashTrackArtistPair(artist)

    val displayTitle: String
        get() {
            if (!isLyricTitleStream) {
                return title.ifBlank {
                    if (appName.isNotBlank()) "$appName · CarPlay 音频" else "CarPlay 音频"
                }
            }
            // 车载歌词刷屏模式：优先展示稳定真歌名 -> artist 拆分歌名("歌名 - 歌手") -> 专辑名 -> 歌手/应用名，绝不用跳动歌词当主歌名
            val stable = lockedTrackTitle.takeIf { it.isNotBlank() && it != liveLyricLine }
            if (stable != null) return stable
            parsedArtistPair?.first?.takeIf { it.isNotBlank() && it != liveLyricLine }?.let { return it }
            val album = albumTitle.takeIf { it.isNotBlank() && it != liveLyricLine }
            if (album != null) return album
            val fallbackArtist = artist.ifBlank { albumArtist }
            if (fallbackArtist.isNotBlank()) return fallbackArtist
            return if (appName.isNotBlank()) "$appName · CarPlay 音频" else "CarPlay 音频"
        }

    val displayArtist: String
        get() {
            if (isLyricTitleStream) {
                parsedArtistPair?.second?.takeIf { it.isNotBlank() }?.let { return it }
            }
            return artist.ifBlank { albumArtist }.ifBlank {
                appName.ifBlank { "iPhone CarPlay" }
            }
        }

    val sourceLabel: String
        get() = if (appName.isNotBlank()) "CarPlay · $appName" else "CarPlay"

    /**
     * 对外展示的有效总时长（ms）：
     * 当 iOS 音乐 App 开启车载蓝牙歌词、把每句歌词伪装成 3~15 秒短曲目或反复归零进度时，
     * 主动固定为 `0L`，避免进度条每来一句歌词就归零重跑。
     */
    val effectiveDurationMs: Long
        get() = if (hasReliableProgress) durationMs.coerceAtLeast(0L) else 0L

    /** 统一可拖动进度能力（UI、MediaSession Commands、Timeline 与实际下发共用）。 */
    val canSeek: Boolean
        get() = hasReliableProgress && effectiveDurationMs > 0L && setElapsedTimeAvailable != false

    /** 供在线曲库二次补图使用的「可信歌名」（绝不拿一句实时歌词去搜歌）。 */
    val coverLookupTitle: String
        get() {
            if (!isLyricTitleStream) return title.trim()
            lockedTrackTitle.trim().takeIf { it.isNotBlank() && it != liveLyricLine }?.let { return it }
            parsedArtistPair?.first?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
            return ""
        }

    /** 供在线曲库二次补图使用的「可信专辑名」。 */
    val coverLookupAlbum: String
        get() = albumTitle.trim().takeIf { it.isNotBlank() && it != liveLyricLine }.orEmpty()

    /** 供在线曲库二次补图使用的「可信歌手名」（过滤掉纯应用名占位）。 */
    val coverLookupArtist: String
        get() {
            if (isLyricTitleStream) {
                parsedArtistPair?.second?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
            }
            return artist.ifBlank { albumArtist }.trim()
        }

    /**
     * 计算指定单调时钟时刻的当前播放进度（ms）：
     * - 车载歌词假进度模式固定为 `0L` 不乱跳；
     * - 暂停/停止态严格定格在 `elapsedMs`；
     * - 播放态按 `(nowRealtimeMs - elapsedAnchorRealtimeMs)` 实时线性插值，并封顶至总时长。
     */
    fun currentPositionMs(nowRealtimeMs: Long): Long {
        if (!hasReliableProgress) return 0L
        val base = elapsedMs.coerceAtLeast(0L)
        val raw = if (isPlaying && elapsedAnchorRealtimeMs > 0L) {
            base + (nowRealtimeMs - elapsedAnchorRealtimeMs).coerceAtLeast(0L)
        } else {
            base
        }
        return if (durationMs > 0L) raw.coerceIn(0L, durationMs) else raw.coerceAtLeast(0L)
    }

    /**
     * 投影为标准 `Song` 供全工程 8 套播放页皮肤、桌面小卡片、悬浮播控岛与 Coil 封面取色零改动复用。
     * `mid` 严格绑定真实曲目会话序号 [trackSessionSeq]，歌词滚动或封面异步到达时 `mid` 纹丝不动，避免 UI 误判切歌闪烁。
     */
    fun toVirtualSong(): Song {
        val idTag = if (trackSessionSeq > 0L) {
            "seq_$trackSessionSeq"
        } else if (persistentId != 0L && !isLyricTitleStream) {
            persistentId.toULong().toString(16)
        } else {
            "idle"
        }
        return Song(
            mid = "carplay:$idTag",
            title = displayTitle,
            artists = displayArtist,
            albumName = albumTitle.ifBlank { sourceLabel },
            durationSec = (effectiveDurationMs / 1000L).toInt().coerceAtLeast(0),
            customCoverUrl = artworkFileUri,
        )
    }

    /**
     * 应用单次 `0x5001 NowPlayingUpdate` 增量更新：
     * - 智能识别国内 iOS 音乐 App「车载蓝牙歌词」刷 `title`（含把每句歌词伪装成 3~20 秒短曲目/反复归零进度）的模式：
     *   同首歌内歌词滚动绝不判定为切歌，保留曲目会话 ID、稳定歌名与已获取封面，并在进度不可信时优雅固定进度条；
     * - 仅当歌手/专辑/真实长曲目时长/队列序号/可信 persistentId 发生真正变化时才触发换曲；
     * - 仅当 `allowAutoTakeover && status == PLAYING` 时激活 `activeAsMusicSource`，暂停/停止绝不自动撤回。
     */
    fun applyDelta(
        delta: CarPlayNowPlayingDelta,
        nowRealtimeMs: Long,
        allowAutoTakeover: Boolean,
    ): CarPlayNowPlayingState {
        if (!delta.hasAnyField) return this

        val incomingTitle = delta.title?.trim()
        val incomingArtist = delta.artist?.trim()
        val incomingAlbum = delta.albumTitle?.trim()
        val hasTrackMetadata = this.title.isNotBlank() || this.artist.isNotBlank() || this.albumTitle.isNotBlank()
        val hasPlaybackBootstrap = this.hasMetadataStatus || this.durationMs > 0L || this.elapsedMs > 0L
        val incomingHasTrackMetadata = !incomingTitle.isNullOrBlank() ||
            !incomingArtist.isNullOrBlank() ||
            !incomingAlbum.isNullOrBlank()

        val titleChanged = !incomingTitle.isNullOrBlank() &&
            this.title.isNotBlank() &&
            incomingTitle != this.title
        val explicitArtistChanged = !incomingArtist.isNullOrBlank() &&
            this.artist.isNotBlank() &&
            incomingArtist != this.artist
        val explicitAlbumChanged = !incomingAlbum.isNullOrBlank() &&
            this.albumTitle.isNotBlank() &&
            incomingAlbum != this.albumTitle
        val queueIndexChanged = delta.queueIndex != null &&
            this.queueCount > 1 &&
            delta.queueIndex != this.queueIndex
        val persistentChanged = delta.persistentId != null &&
            delta.persistentId != 0L &&
            this.persistentId != 0L &&
            delta.persistentId != this.persistentId

        val incomingShortDuration = delta.durationMs != null && delta.durationMs in 1L..LYRIC_SHORT_DURATION_MS
        val curShortDuration = this.durationMs in 1L..LYRIC_SHORT_DURATION_MS
        val durationChangedMeaningfully = delta.durationMs != null &&
            delta.durationMs > LYRIC_SHORT_DURATION_MS &&
            this.durationMs > LYRIC_SHORT_DURATION_MS &&
            abs(delta.durationMs - this.durationMs) >= 1_500L

        val sameArtistOrOmitted = incomingArtist.isNullOrBlank() || this.artist.isBlank() || incomingArtist == this.artist
        val sameAlbumOrOmitted = incomingAlbum.isNullOrBlank() || this.albumTitle.isBlank() || incomingAlbum == this.albumTitle
        val hasAnchorMeta = (this.artist.isNotBlank() && (incomingArtist.isNullOrBlank() || incomingArtist == this.artist)) ||
            (this.albumTitle.isNotBlank() && (incomingAlbum.isNullOrBlank() || incomingAlbum == this.albumTitle))
        val effectiveArtistAfter = incomingArtist ?: this.artist
        val hasDashTrackArtistHint = parseDashTrackArtistPair(effectiveArtistAfter) != null
        val sameRealDuration = delta.durationMs != null &&
            delta.durationMs > LYRIC_SHORT_DURATION_MS &&
            this.durationMs > LYRIC_SHORT_DURATION_MS &&
            abs(delta.durationMs - this.durationMs) < 1_500L
        val elapsedSinceLastTitleMs = if (this.lastTitleChangedRealtimeMs > 0L) {
            (nowRealtimeMs - this.lastTitleChangedRealtimeMs).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        val rapidTitleSwap = elapsedSinceLastTitleMs <= RAPID_LYRIC_SWAP_WINDOW_MS

        val frozenPosBefore = currentPositionMs(nowRealtimeMs)
        val elapsedResetToStart = delta.elapsedMs != null &&
            delta.elapsedMs <= 2_500L &&
            frozenPosBefore >= 5_000L
        val explicitStartOfTrackElapsed = delta.elapsedMs != null && delta.elapsedMs <= 2_500L

        // 高优先级真实切歌信号：
        // 1. 从短时长歌词恢复为正常长曲目（>20s）；
        // 2. 收到新 persistentId 且非短时长（即便此前处于歌词模式，只要带有真实长时长或进度归零也优先判真切歌）。
        val fromShortLyricToRealLongTrack = (this.isLyricTitleStream || curShortDuration) &&
            delta.durationMs != null &&
            delta.durationMs > LYRIC_SHORT_DURATION_MS &&
            (titleChanged || persistentChanged || explicitStartOfTrackElapsed)
        val newPersistentRealTrack = persistentChanged &&
            !incomingShortDuration &&
            (
                (!this.isLyricTitleStream && !curShortDuration) ||
                    (delta.durationMs != null && delta.durationMs > LYRIC_SHORT_DURATION_MS) ||
                    (elapsedResetToStart && delta.durationMs == null)
                )

        val noRealTrackSwitchSignals = !explicitArtistChanged &&
            !explicitAlbumChanged &&
            !queueIndexChanged &&
            !durationChangedMeaningfully &&
            !fromShortLyricToRealLongTrack &&
            !newPersistentRealTrack

        val sameExplicitPersistentId = delta.persistentId != null &&
            delta.persistentId != 0L &&
            this.persistentId != 0L &&
            delta.persistentId == this.persistentId

        // 识别「车载蓝牙歌词刷 title」：
        // - 已处于歌词流或单句短时长 <=20s（无上述高优先级真切歌信号）；
        // - 或非歌词模式下具备强歌词证据：同 persistentId 未归零 / 进度 >2.5s 持续推进中换标题 /
        //   artist 呈 "歌名 - 歌手" 格式 / 同歌手专辑内无 elapsed=0 的快速纯标题刷新（不误伤正常播 4s 手动切同专辑新歌）。
        val isLyricTitleUpdate = hasTrackMetadata &&
            titleChanged &&
            noRealTrackSwitchSignals &&
            (
                this.isLyricTitleStream ||
                    incomingShortDuration ||
                    curShortDuration ||
                    (sameExplicitPersistentId && !elapsedResetToStart) ||
                    (
                        hasAnchorMeta && !elapsedResetToStart && (
                            (delta.elapsedMs != null && delta.elapsedMs > 2_500L) ||
                                (hasDashTrackArtistHint && rapidTitleSwap) ||
                                (delta.elapsedMs == null && (sameRealDuration || rapidTitleSwap))
                            )
                        )
                )

        // 区分「半路接入首次补齐元数据（保留首帧已收到的播放状态、时长和进度）」与「真正切歌」
        val isInitialMetadataFill = !hasTrackMetadata && incomingHasTrackMetadata && hasPlaybackBootstrap
        val isFirstTrackBootstrap = !hasTrackMetadata && incomingHasTrackMetadata && !hasPlaybackBootstrap

        val trackChanged = !isLyricTitleUpdate && !isInitialMetadataFill && (
            isFirstTrackBootstrap ||
                explicitArtistChanged ||
                explicitAlbumChanged ||
                queueIndexChanged ||
                durationChangedMeaningfully ||
                fromShortLyricToRealLongTrack ||
                newPersistentRealTrack ||
                (titleChanged && !hasAnchorMeta) ||
                (titleChanged && explicitStartOfTrackElapsed && (delta.durationMs == null || delta.durationMs > LYRIC_SHORT_DURATION_MS))
            )

        val wasPlaying = this.isPlaying
        val nextStatus = delta.playbackStatus ?: this.playbackStatus
        val nextHasMetaStatus = this.hasMetadataStatus || delta.playbackStatus != null
        val nextIsPlaying = if (nextHasMetaStatus) nextStatus.isActivePlayback else this.hasAudioStreamActive

        val nextTrackSeq = when {
            trackChanged -> (this.trackSessionSeq + 1L).coerceAtLeast(1L)
            isInitialMetadataFill -> this.trackSessionSeq.coerceAtLeast(1L)
            else -> this.trackSessionSeq.coerceAtLeast(if (hasTrackMetadata) 1L else 0L)
        }

        val nextPersistentId = delta.persistentId ?: this.persistentId
        // 同专辑增量切歌（未重发 artist/albumTitle）遵循 iAP2 增量语义保留共享字段，仅在歌手/专辑明确变化或显式空串时更新
        val nextTitle = when {
            trackChanged -> incomingTitle ?: if (explicitArtistChanged || explicitAlbumChanged) "" else this.title
            else -> incomingTitle ?: this.title
        }
        val nextArtist = incomingArtist ?: this.artist
        val nextAlbumTitle = incomingAlbum ?: this.albumTitle
        val nextAlbumArtist = delta.albumArtist?.trim() ?: this.albumArtist
        val nextGenre = delta.genre?.trim() ?: this.genre
        val nextDurationMs = when {
            trackChanged -> (delta.durationMs ?: 0L).coerceAtLeast(0L)
            isLyricTitleUpdate && incomingShortDuration && this.durationMs > LYRIC_SHORT_DURATION_MS -> this.durationMs
            else -> (delta.durationMs ?: this.durationMs).coerceAtLeast(0L)
        }

        val nextTitleChangesInTrack = when {
            trackChanged -> 0
            titleChanged -> this.titleChangesInTrack + 1
            else -> this.titleChangesInTrack
        }
        val nextTrackStartedMs = when {
            trackChanged -> nowRealtimeMs
            this.trackStartedRealtimeMs == 0L -> nowRealtimeMs
            else -> this.trackStartedRealtimeMs
        }
        val nextLastTitleChangedMs = when {
            trackChanged -> nowRealtimeMs
            titleChanged -> nowRealtimeMs
            else -> this.lastTitleChangedRealtimeMs
        }

        // 首帧仅当「短时长 + artist 明确含 "歌名 - 歌手"」才立刻判歌词流，避免误杀专辑 8 秒短 Intro 单曲；
        // 普通短音频若第 2 帧在同歌手/专辑下继续刷新标题，再转入歌词推流模式。
        val bootstrapLyricHint = (trackChanged || isInitialMetadataFill) &&
            (incomingShortDuration || (isInitialMetadataFill && curShortDuration)) &&
            parseDashTrackArtistPair(nextArtist) != null
        val nextIsLyricStream = when {
            trackChanged -> bootstrapLyricHint
            isInitialMetadataFill -> this.isLyricTitleStream || bootstrapLyricHint
            isLyricTitleUpdate -> true
            else -> this.isLyricTitleStream
        }

        // 锁定可信歌名：
        // - 一旦确认歌词流且 artist 已包含稳定的 "歌名 - 歌手"，无条件释放首帧标题（不受 8 秒阈值限制，修复半路接入误锁首句歌词）；
        // - 半路接入（已有较大 elapsed >= 10s）或 8 秒内翻句且有 albumTitle 时同样释出首帧标题改用稳定元数据。
        val hasDashPairAfter = parseDashTrackArtistPair(nextArtist) != null
        // 仅依据首包进入曲目时的锚点 elapsedMs 判断是否半路接入，避免从 0 秒起播的真歌播满 15 秒出歌词时误释真歌名
        val joinedMidTrack = this.elapsedMs >= MID_TRACK_JOIN_ELAPSED_MS
        val nextLockedTitle = when {
            trackChanged -> if (nextIsLyricStream) "" else nextTitle
            isInitialMetadataFill -> if (nextIsLyricStream) "" else nextTitle
            isLyricTitleUpdate -> {
                val firstTitleHeldMs = (nowRealtimeMs - nextTrackStartedMs).coerceAtLeast(0L)
                val firstTitleLikelyAlsoLyric = this.lockedTrackTitle.isBlank() ||
                    curShortDuration ||
                    hasDashPairAfter ||
                    (this.titleChangesInTrack == 0 && (firstTitleHeldMs < FIRST_TITLE_LYRIC_SUSPECT_MS || joinedMidTrack) && nextAlbumTitle.isNotBlank())
                if (firstTitleLikelyAlsoLyric) "" else this.lockedTrackTitle
            }
            this.lockedTrackTitle.isBlank() && !nextIsLyricStream && !incomingTitle.isNullOrBlank() -> incomingTitle
            else -> this.lockedTrackTitle
        }

        val nextLiveLyric = when {
            trackChanged -> if (nextIsLyricStream) nextTitle else ""
            isInitialMetadataFill -> if (nextIsLyricStream) nextTitle else this.liveLyricLine
            isLyricTitleUpdate -> incomingTitle.orEmpty()
            else -> this.liveLyricLine
        }

        // 判定进度条是否可信：
        // 1. 歌词推流模式下若出现 <=20s 短时长、或歌词更新时 elapsedMs 归零/明显倒退，则固定进度条；
        // 2. 真切歌恢复正常长曲目或首次补齐正常长曲目时，恢复可信进度条。
        val lyricProgressReset = isLyricTitleUpdate && (
            incomingShortDuration ||
                curShortDuration ||
                (delta.elapsedMs != null && (delta.elapsedMs <= 2_500L && (frozenPosBefore >= 2_500L || this.titleChangesInTrack >= 1))) ||
                (delta.elapsedMs != null && frozenPosBefore > 0L && delta.elapsedMs + 2_000L < frozenPosBefore)
            )
        val nextReliableProgress = when {
            trackChanged -> !nextIsLyricStream
            isInitialMetadataFill -> if (nextIsLyricStream) false else this.hasReliableProgress
            lyricProgressReset -> false
            nextIsLyricStream && nextDurationMs in 1L..LYRIC_SHORT_DURATION_MS -> false
            else -> this.hasReliableProgress
        }

        // 封面归属管理：
        // - 真切歌时清空旧封面并等待新 artworkTransferId（绝不沿用上一首）；
        // - 同首歌歌词刷屏期间保留已有封面；但若 iPhone 显式下发了新的不同 artworkTransferId，清空旧 URI 重新匹配新封面。
        val artworkIdExplicitlyChanged = !trackChanged &&
            delta.artworkTransferId != null &&
            delta.artworkTransferId >= 0 &&
            this.artworkTransferId >= 0 &&
            delta.artworkTransferId != this.artworkTransferId
        val nextArtworkTransferId = when {
            trackChanged -> delta.artworkTransferId ?: -1
            else -> delta.artworkTransferId ?: this.artworkTransferId
        }
        val nextArtworkUri = when {
            trackChanged || artworkIdExplicitlyChanged -> ""
            else -> this.artworkFileUri
        }
        val nextArtworkIsFallback = when {
            trackChanged || artworkIdExplicitlyChanged -> false
            else -> this.artworkIsFallback
        }

        val nextElapsedMs: Long
        val nextAnchorMs: Long
        when {
            !nextReliableProgress -> {
                nextElapsedMs = 0L
                nextAnchorMs = nowRealtimeMs
            }
            delta.elapsedMs != null -> {
                nextElapsedMs = delta.elapsedMs.coerceAtLeast(0L)
                nextAnchorMs = nowRealtimeMs
            }
            trackChanged -> {
                nextElapsedMs = 0L
                nextAnchorMs = nowRealtimeMs
            }
            wasPlaying && !nextIsPlaying -> {
                // 从播放切到暂停且未携带 elapsedMs：锁定当前进度，绝不倒退或继续飘移
                nextElapsedMs = frozenPosBefore
                nextAnchorMs = nowRealtimeMs
            }
            !wasPlaying && nextIsPlaying -> {
                // 从暂停恢复播放且未携带 elapsedMs：以原暂停位置为锚点重新计时
                nextElapsedMs = this.elapsedMs.coerceAtLeast(0L)
                nextAnchorMs = nowRealtimeMs
            }
            else -> {
                nextElapsedMs = this.elapsedMs
                nextAnchorMs = this.elapsedAnchorRealtimeMs
            }
        }

        // 仅当本条增量消息「明确携带」PLAYING 且不在冷却期时自动接管音源；普通进度/歌词/元数据增量绝不重新抢回音源
        val nextActiveSource = when {
            allowAutoTakeover && delta.playbackStatus == CarPlayPlaybackStatus.PLAYING -> true
            else -> this.activeAsMusicSource
        }

        return copy(
            iap2Active = true,
            activeAsMusicSource = nextActiveSource,
            hasMetadataStatus = nextHasMetaStatus,
            trackSessionSeq = nextTrackSeq,
            persistentId = nextPersistentId,
            title = nextTitle,
            lockedTrackTitle = nextLockedTitle,
            liveLyricLine = nextLiveLyric,
            isLyricTitleStream = nextIsLyricStream,
            hasReliableProgress = nextReliableProgress,
            trackStartedRealtimeMs = nextTrackStartedMs,
            lastTitleChangedRealtimeMs = nextLastTitleChangedMs,
            titleChangesInTrack = nextTitleChangesInTrack,
            artist = nextArtist,
            albumTitle = nextAlbumTitle,
            albumArtist = nextAlbumArtist,
            genre = nextGenre,
            durationMs = nextDurationMs,
            playbackStatus = nextStatus,
            elapsedMs = if (nextDurationMs > 0L) nextElapsedMs.coerceIn(0L, nextDurationMs) else nextElapsedMs.coerceAtLeast(0L),
            elapsedAnchorRealtimeMs = nextAnchorMs,
            queueIndex = delta.queueIndex ?: this.queueIndex,
            queueCount = delta.queueCount ?: this.queueCount,
            appName = delta.appName?.ifBlank { this.appName } ?: this.appName,
            appBundleId = delta.appBundleId?.ifBlank { this.appBundleId } ?: this.appBundleId,
            setElapsedTimeAvailable = delta.setElapsedTimeAvailable ?: this.setElapsedTimeAvailable,
            artworkTransferId = nextArtworkTransferId,
            artworkFileUri = nextArtworkUri,
            artworkIsFallback = nextArtworkIsFallback,
        )
    }

    companion object {
        /** 单句蓝牙歌词常被 App 伪装成 2~20 秒短音频，用 20s 阈值区分正常长曲目。 */
        const val LYRIC_SHORT_DURATION_MS = 20_000L
        /** 同歌手/同专辑内 22 秒内连续变更 title 视为高频歌词刷新。 */
        private const val RAPID_LYRIC_SWAP_WINDOW_MS = 22_000L
        /** 切歌首包保持不足 8 秒即刷新且存在 albumTitle 时，认为首包本身也是半路接入的歌词。 */
        private const val FIRST_TITLE_LYRIC_SUSPECT_MS = 8_000L
        /** 半路接入时已播时长 >= 10s，说明首包标题很可能已经是行进中的歌词而非真歌名。 */
        private const val MID_TRACK_JOIN_ELAPSED_MS = 10_000L
    }

    /**
     * 更新高清专辑封面本地缓存 URI：
     * - 当到达带明确 `transferId >= 0` 的封面时，必须与当前曲目通过 `0x5001` 声明的 `artworkTransferId` 严格匹配；
     *   若新歌尚未声明 `artworkTransferId` (`-1`)，先拒收留待缓存回填，彻底杜绝上一首迟到封面串图；
     * - 若当前仅有在线曲库兜底封面，匹配的原生 iAP2 高清封面到达后会无条件升级替换。
     */
    fun applyArtwork(transferId: Int, fileUri: String, revision: Long): CarPlayNowPlayingState {
        if (transferId >= 0 && (artworkTransferId < 0 || artworkTransferId != transferId)) {
            return this
        }
        return copy(
            artworkTransferId = if (transferId >= 0) transferId else artworkTransferId,
            artworkFileUri = fileUri,
            artworkRevision = revision,
            artworkIsFallback = false,
        )
    }

    /**
     * 应用在线曲库二级封面兜底（仅当当前曲目无原生封面时生效，不篡改 `artworkTransferId`，
     * 一旦 iPhone 后续通过 Session 2 推送原生封面会被自动升级替换）。
     */
    fun applyFallbackArtwork(url: String, revision: Long): CarPlayNowPlayingState {
        if (url.isBlank() || artworkFileUri.isNotBlank()) return this
        return copy(
            artworkFileUri = url,
            artworkRevision = revision,
            artworkIsFallback = true,
        )
    }

    /**
     * 音频流首帧激活 / 900ms 静默停止回调：
     * - 首帧发声且允许 CarPlay 媒体时激活 `activeAsMusicSource = true`；
     * - 静默停止时仅将 `hasAudioStreamActive` 置为 `false`，**绝不撤销 `activeAsMusicSource`**，确保暂停态保留卡片与续播控制。
     */
    fun onAudioStreamActiveChanged(
        active: Boolean,
        allowAutoTakeover: Boolean,
        nowRealtimeMs: Long,
    ): CarPlayNowPlayingState {
        val frozenPos = if (!active && !hasMetadataStatus && hasAudioStreamActive) {
            currentPositionMs(nowRealtimeMs)
        } else {
            elapsedMs
        }
        val nextAnchor = when {
            // 纯音频流从非活跃重新激活时，以冻结进度与当前时钟重建锚点，绝不重复叠加静音期间经过的时间
            active && !hasAudioStreamActive && !hasMetadataStatus -> nowRealtimeMs
            active && elapsedAnchorRealtimeMs == 0L -> nowRealtimeMs
            else -> elapsedAnchorRealtimeMs
        }
        return copy(
            hasAudioStreamActive = active,
            activeAsMusicSource = if (active && allowAutoTakeover) true else activeAsMusicSource,
            elapsedMs = frozenPos,
            elapsedAnchorRealtimeMs = nextAnchor,
        )
    }

    /**
     * 仅切回车机 QQ 音乐音源（保留 iAP2 连接，下次 CarPlay 播放时仍可自动接管）。
     */
    fun deactivateMusicSource(nowRealtimeMs: Long): CarPlayNowPlayingState {
        val frozen = currentPositionMs(nowRealtimeMs)
        return copy(
            activeAsMusicSource = false,
            hasAudioStreamActive = false,
            playbackStatus = if (playbackStatus == CarPlayPlaybackStatus.PLAYING) CarPlayPlaybackStatus.PAUSED else playbackStatus,
            elapsedMs = frozen,
            elapsedAnchorRealtimeMs = nowRealtimeMs,
        )
    }
}

/**
 * 为不经 iAP2 Session 2 下发专辑封面（或开启「车载蓝牙歌词」覆盖歌名）的第三方 CarPlay 音乐 App 提供在线曲库二级封面匹配：
 * - 优先精确匹配 `title + artist`；
 * - 若歌名被车载歌词污染但存在 `albumTitle`，按 `albumName / title + artist` 匹配官方专辑封面；
 * - 若歌词模式下既无歌名也无专辑名且允许 `allowArtistOnlyFallback`，仅精确匹配歌手本人官方封面。
 */
internal fun pickCarPlayFallbackCoverUrl(
    title: String,
    artist: String,
    candidates: List<Song>,
    albumTitle: String = "",
    allowArtistOnlyFallback: Boolean = false,
): String {
    if (candidates.isEmpty()) return ""
    val normTitle = normalizeTrackMatchToken(title)
    val normAlbum = normalizeTrackMatchToken(albumTitle)
    val normArtist = normalizeTrackMatchToken(artist)
    val artistTokens = splitArtistTokens(artist)
    if (normTitle.isBlank() && normAlbum.isBlank() && (!allowArtistOnlyFallback || normArtist.isBlank())) {
        return ""
    }

    var bestUrl = ""
    var bestScore = 0
    for (song in candidates) {
        val cover = song.coverUrl
        if (cover.isBlank()) continue
        val candTitle = normalizeTrackMatchToken(song.title)
        val candAlbum = normalizeTrackMatchToken(song.albumName)
        val candArtist = normalizeTrackMatchToken(song.artists)

        val artistScore = when {
            normArtist.isBlank() -> 15
            candArtist == normArtist -> 40
            artistTokens.any { token -> token.length >= 2 && candArtist.contains(token) } ||
                (candArtist.length >= 2 && normArtist.contains(candArtist)) -> 28
            else -> 0
        }

        val titleScore = if (normTitle.isNotBlank() && candTitle.isNotBlank()) {
            when {
                candTitle == normTitle -> 60
                candTitle.contains(normTitle) || normTitle.contains(candTitle) -> 38
                else -> 0
            }
        } else {
            0
        }

        val albumScore = if (normAlbum.isNotBlank()) {
            when {
                candAlbum.isNotBlank() && candAlbum == normAlbum -> 58
                candTitle.isNotBlank() && candTitle == normAlbum -> 56
                candAlbum.isNotBlank() && (candAlbum.contains(normAlbum) || normAlbum.contains(candAlbum)) -> 36
                candTitle.isNotBlank() && (candTitle.contains(normAlbum) || normAlbum.contains(candTitle)) -> 34
                else -> 0
            }
        } else {
            0
        }

        val primaryScore = maxOf(titleScore, albumScore)
        val total = when {
            primaryScore > 0 -> {
                // 有歌手信息且歌名/专辑只是模糊包含时，要求歌手至少命中一项，避免同名无关曲目错配
                if (normArtist.isNotBlank() && primaryScore < 56 && artistScore == 0) 0 else primaryScore + artistScore
            }
            allowArtistOnlyFallback && normArtist.isNotBlank() && artistScore >= 40 -> 60
            else -> 0
        }
        if (total > bestScore) {
            bestScore = total
            bestUrl = cover
        }
    }
    return if (bestScore >= 60) bestUrl else ""
}

/**
 * 识别国内音乐 App 车载歌词模式下常见的 `"歌名 - 歌手"` 格式（例如 `"晴天 - 周杰伦"`）。
 */
internal fun parseDashTrackArtistPair(raw: String): Pair<String, String>? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    val sepIdx = trimmed.indexOf(" - ").takeIf { it > 0 }
        ?: trimmed.indexOf(" — ").takeIf { it > 0 }
        ?: return null
    val left = trimmed.substring(0, sepIdx).trim()
    val right = trimmed.substring(sepIdx + 3).trim()
    if (left.isBlank() || right.isBlank()) return null
    return left to right
}

private fun normalizeTrackMatchToken(raw: String): String {
    if (raw.isBlank()) return ""
    val stripped = raw
        .replace(Regex("\\([^)]*\\)|（[^）]*）|\\[[^]]*]"), " ")
        .lowercase()
    val sb = StringBuilder(stripped.length)
    for (ch in stripped) {
        if (ch.isLetterOrDigit()) sb.append(ch)
    }
    return sb.toString()
}

private fun splitArtistTokens(raw: String): List<String> =
    raw.split('/', '&', ',', '、', '，', ';', '；', '×')
        .map { normalizeTrackMatchToken(it) }
        .filter { it.isNotBlank() }
