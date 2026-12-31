package com.qqmusic.car.player

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.qqmusic.car.CarMusicApp
import com.qqmusic.car.MainActivity
import com.qqmusic.car.carplay.EmbeddedCarPlayManager
import com.qqmusic.car.carplay.audio.CarPlayNowPlayingState
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 车机 Media3 后台媒体服务：
 * - 暴露标准 MediaSession 给 Flyme Auto 桌面音乐卡片、仪表盘/HUD、方向盘按键和语音助手；
 * - 统一投影「车机 QQ 音乐」与「无线 CarPlay 当前播放音乐」双音源：
 *   - 当 CarPlay 处于活跃音源（含播放中与暂停态）时，向系统推送 CarPlay 歌名/歌手/专辑/高清封面/进度，
 *     并将方向盘播放/暂停/上一首/下一首/拖动进度全部直接路由至 CarPlay（暂停态按播放键优先续播 CarPlay）；
 *   - 当用户手动切回 QQ 音乐、在 QQ 音乐点播、关闭 CarPlay 媒体音频或 CarPlay 断连时，无缝还原为 QQ 音乐。
 */
@OptIn(UnstableApi::class)
class CarMusicService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var carPlayBridgePlayer: CarPlayAwareForwardingPlayer? = null
    private val serviceErrorHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("CarMusicService", "Uncaught coroutine exception in CarMusicService", throwable)
    }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + serviceErrorHandler)

    override fun onCreate() {
        super.onCreate()
        val app = application as CarMusicApp
        val engine = app.playbackEngine

        val carPlayer = CarPlayAwareForwardingPlayer(engine)
        carPlayBridgePlayer = carPlayer

        val activityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            activityIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        mediaSession = MediaSession.Builder(this, carPlayer)
            .setSessionActivity(sessionActivity)
            .build()

        serviceScope.launch {
            EmbeddedCarPlayManager.nowPlaying.collectLatest { state ->
                carPlayer.onCarPlayStateUpdated(state)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        (application as? CarMusicApp)?.playbackEngine?.let { eng ->
            eng.flushPlaybackSnapshot(sync = true)
            eng.flushEqConfig(sync = true)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        carPlayBridgePlayer?.releaseBridge()
        carPlayBridgePlayer = null
        (application as? CarMusicApp)?.playbackEngine?.let { eng ->
            eng.flushPlaybackSnapshot(sync = true)
            eng.flushEqConfig(sync = true)
        }
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }
}

/**
 * 单曲目虚拟时间轴：确保底层 ExoPlayer 处于空闲态（冷启未播过 QQ 音乐）时，
 * 系统 MediaSession 依然能向领克仪表盘/HUD 完整输出 CarPlay 歌曲元数据、时长与进度条。
 */
@OptIn(UnstableApi::class)
private class CarPlaySingleItemTimeline(
    private val mediaItem: MediaItem,
    private val durationMs: Long,
    private val isSeekable: Boolean,
) : Timeline() {
    override fun getWindowCount(): Int = 1

    override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window {
        val durationUs = if (durationMs > 0L) durationMs * 1000L else C.TIME_UNSET
        return window.set(
            /* uid = */ Window.SINGLE_WINDOW_UID,
            /* mediaItem = */ mediaItem,
            /* manifest = */ null,
            /* presentationStartTimeMs = */ C.TIME_UNSET,
            /* windowStartTimeMs = */ C.TIME_UNSET,
            /* elapsedRealtimeEpochOffsetMs = */ C.TIME_UNSET,
            /* isSeekable = */ isSeekable,
            /* isDynamic = */ false,
            /* liveConfiguration = */ null,
            /* defaultPositionUs = */ 0L,
            /* durationUs = */ durationUs,
            /* firstPeriodIndex = */ 0,
            /* lastPeriodIndex = */ 0,
            /* positionInFirstPeriodUs = */ 0L,
        )
    }

    override fun getPeriodCount(): Int = 1

    override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period {
        val durationUs = if (durationMs > 0L) durationMs * 1000L else C.TIME_UNSET
        return period.set(
            /* id = */ if (setIds) PERIOD_UID else null,
            /* uid = */ if (setIds) PERIOD_UID else null,
            /* windowIndex = */ 0,
            /* durationUs = */ durationUs,
            /* positionInWindowUs = */ 0L,
        )
    }

    override fun getIndexOfPeriod(uid: Any): Int = if (uid == PERIOD_UID) 0 else C.INDEX_UNSET

    override fun getUidOfPeriod(periodIndex: Int): Any = PERIOD_UID

    companion object {
        private const val PERIOD_UID = "carplay_now_playing_period"
    }
}

/**
 * 双音源无缝桥接 ForwardingPlayer：
 * - CarPlay 活跃时（含暂停态）：接管全部元数据、封面、时长、播放状态与方向盘按键，暂停态按播放键优先续播 CarPlay；
 * - 非 CarPlay 活跃时：100% 透传给底层 ExoPlayer 与 [CarPlaybackEngine]。
 */
@OptIn(UnstableApi::class)
private class CarPlayAwareForwardingPlayer(
    private val engine: CarPlaybackEngine,
) : ForwardingPlayer(engine.exoPlayer) {

    private data class WrappedListenerEntry(
        val external: Player.Listener,
        val exoForwarder: Player.Listener,
    )

    private data class CachedMediaCacheKey(
        val trackSessionSeq: Long,
        val persistentId: Long,
        val isLyricTitleStream: Boolean,
        val displayTitle: String,
        val displayArtist: String,
        val albumTitle: String,
        val sourceLabel: String,
        val artworkRevision: Long,
        val artworkFileUri: String,
    )

    private val listenerEntries = CopyOnWriteArrayList<WrappedListenerEntry>()
    // 初始化为空态：确保冷启由 CarPlay 首次拉起服务时，collectLatest 必然触发一次完整状态与封面推送
    private var lastCarPlayState: CarPlayNowPlayingState = CarPlayNowPlayingState()
    private var cachedMetaKey: CachedMediaCacheKey? = null
    private var cachedMetadata: MediaMetadata? = null
    private var cachedMediaItem: MediaItem? = null

    private fun currentCarPlay(): CarPlayNowPlayingState = EmbeddedCarPlayManager.nowPlaying.value

    private fun isCarPlayActive(): Boolean = currentCarPlay().activeAsMusicSource

    private fun cacheKeyFor(np: CarPlayNowPlayingState): CachedMediaCacheKey = CachedMediaCacheKey(
        trackSessionSeq = np.trackSessionSeq,
        persistentId = np.persistentId,
        isLyricTitleStream = np.isLyricTitleStream,
        displayTitle = np.displayTitle,
        displayArtist = np.displayArtist,
        albumTitle = np.albumTitle,
        sourceLabel = np.sourceLabel,
        artworkRevision = np.artworkRevision,
        artworkFileUri = np.artworkFileUri,
    )

    private fun ensureCachedMedia(np: CarPlayNowPlayingState): Pair<MediaItem, MediaMetadata> {
        val key = cacheKeyFor(np)
        val hitItem = cachedMediaItem
        val hitMeta = cachedMetadata
        if (key == cachedMetaKey && hitItem != null && hitMeta != null) {
            return hitItem to hitMeta
        }
        val builder = MediaMetadata.Builder()
            .setTitle(np.displayTitle)
            .setArtist(np.displayArtist)
            .setAlbumTitle(np.albumTitle.ifBlank { np.sourceLabel })
            .setSubtitle(np.sourceLabel)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setIsPlayable(true)
        val artBytes = EmbeddedCarPlayManager.latestArtworkBytes()
        if (artBytes != null && artBytes.isNotEmpty() && !np.artworkIsFallback) {
            builder.setArtworkData(artBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        } else if (np.artworkFileUri.isNotBlank()) {
            runCatching { Uri.parse(np.artworkFileUri) }.getOrNull()?.let { uri ->
                builder.setArtworkUri(uri)
            }
        }
        val meta = builder.build()
        val idTag = when {
            np.trackSessionSeq > 0L -> "carplay:seq_${np.trackSessionSeq}"
            np.persistentId != 0L && !np.isLyricTitleStream -> "carplay:${np.persistentId.toULong().toString(16)}"
            else -> "carplay:${np.displayTitle.hashCode()}:${np.artworkRevision}"
        }
        val item = MediaItem.Builder()
            .setMediaId(idTag)
            .setMediaMetadata(meta)
            .build()
        cachedMetaKey = key
        cachedMetadata = meta
        cachedMediaItem = item
        return item to meta
    }

    private fun buildCarPlayMetadata(np: CarPlayNowPlayingState): MediaMetadata = ensureCachedMedia(np).second

    private fun buildCarPlayMediaItem(np: CarPlayNowPlayingState): MediaItem = ensureCachedMedia(np).first

    override fun addListener(listener: Player.Listener) {
        if (listenerEntries.any { it.external === listener }) return
        val exoForwarder = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (!isCarPlayActive()) listener.onEvents(this@CarPlayAwareForwardingPlayer, events)
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (!isCarPlayActive()) listener.onTimelineChanged(timeline, reason)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (!isCarPlayActive()) listener.onMediaItemTransition(mediaItem, reason)
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                if (!isCarPlayActive()) listener.onMediaMetadataChanged(mediaMetadata)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (!isCarPlayActive()) listener.onPlaybackStateChanged(playbackState)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!isCarPlayActive()) listener.onPlayWhenReadyChanged(playWhenReady, reason)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isCarPlayActive()) listener.onIsPlayingChanged(isPlaying)
            }

            override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                if (!isCarPlayActive()) listener.onAvailableCommandsChanged(getAvailableCommands())
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (!isCarPlayActive()) listener.onPositionDiscontinuity(oldPosition, newPosition, reason)
            }
        }
        listenerEntries.add(WrappedListenerEntry(external = listener, exoForwarder = exoForwarder))
        wrappedPlayer.addListener(exoForwarder)
    }

    override fun removeListener(listener: Player.Listener) {
        val matched = listenerEntries.firstOrNull { it.external === listener } ?: return
        listenerEntries.remove(matched)
        wrappedPlayer.removeListener(matched.exoForwarder)
    }

    fun releaseBridge() {
        for (entry in listenerEntries.toList()) {
            wrappedPlayer.removeListener(entry.exoForwarder)
        }
        listenerEntries.clear()
    }

    /** 必须在主线程调用：当 CarPlay 音源接管、元数据/封面/播停状态变化、或切回 QQ 音乐时通知系统 MediaSession 刷新。 */
    fun onCarPlayStateUpdated(next: CarPlayNowPlayingState) {
        val prev = lastCarPlayState
        lastCarPlayState = next

        val sourceSwitched = prev.activeAsMusicSource != next.activeAsMusicSource
        if (!sourceSwitched && !next.activeAsMusicSource) return

        val listeners = listenerEntries.map { it.external }
        if (listeners.isEmpty()) return

        // 先精细判断事件种类，再按需获取缓存对象（避免每次进度/歌词更新在主线程重复 clone 封面字节）
        val itemIdentityChanged = sourceSwitched || prev.trackSessionSeq != next.trackSessionSeq
        val metadataChanged = itemIdentityChanged ||
            prev.displayTitle != next.displayTitle ||
            prev.displayArtist != next.displayArtist ||
            prev.albumTitle != next.albumTitle ||
            prev.artworkRevision != next.artworkRevision ||
            prev.artworkFileUri != next.artworkFileUri
        val timelineChanged = itemIdentityChanged ||
            prev.effectiveDurationMs != next.effectiveDurationMs ||
            prev.canSeek != next.canSeek
        val commandsChanged = sourceSwitched || prev.canSeek != next.canSeek
        val playStateChanged = sourceSwitched || prev.isPlaying != next.isPlaying
        val elapsedChanged = sourceSwitched ||
            (prev.hasReliableProgress != next.hasReliableProgress) ||
            (
                next.hasReliableProgress &&
                    (prev.elapsedMs != next.elapsedMs || prev.elapsedAnchorRealtimeMs != next.elapsedAnchorRealtimeMs)
                )

        if (!itemIdentityChanged && !metadataChanged && !timelineChanged && !commandsChanged && !playStateChanged && !elapsedChanged) {
            return
        }

        val curTimeline = if (timelineChanged) getCurrentTimeline() else null
        val curItem = if (itemIdentityChanged || elapsedChanged) getCurrentMediaItem() else null
        val curMeta = if (metadataChanged) getMediaMetadata() else null
        val curPlaybackState = if (playStateChanged) getPlaybackState() else Player.STATE_READY
        val curPlayWhenReady = if (playStateChanged) getPlayWhenReady() else false
        val curIsPlaying = if (playStateChanged) isPlaying() else false
        val curCommands = if (commandsChanged) getAvailableCommands() else null

        val eventFlags = FlagSet.Builder()
        if (commandsChanged) {
            eventFlags.add(Player.EVENT_AVAILABLE_COMMANDS_CHANGED)
        }
        if (timelineChanged) {
            eventFlags.add(Player.EVENT_TIMELINE_CHANGED)
        }
        if (itemIdentityChanged) {
            eventFlags.add(Player.EVENT_MEDIA_ITEM_TRANSITION)
        }
        if (metadataChanged) {
            eventFlags.add(Player.EVENT_MEDIA_METADATA_CHANGED)
        }
        if (playStateChanged) {
            eventFlags.add(Player.EVENT_PLAYBACK_STATE_CHANGED)
            eventFlags.add(Player.EVENT_PLAY_WHEN_READY_CHANGED)
            eventFlags.add(Player.EVENT_IS_PLAYING_CHANGED)
        }
        if (elapsedChanged) {
            eventFlags.add(Player.EVENT_POSITION_DISCONTINUITY)
        }
        val combinedEvents = Player.Events(eventFlags.build())

        for (l in listeners) {
            if (commandsChanged && curCommands != null) {
                l.onAvailableCommandsChanged(curCommands)
            }
            if (timelineChanged && curTimeline != null) {
                l.onTimelineChanged(curTimeline, Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)
            }
            if (itemIdentityChanged) {
                l.onMediaItemTransition(curItem, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
            }
            if (metadataChanged && curMeta != null) {
                l.onMediaMetadataChanged(curMeta)
            }
            if (playStateChanged) {
                l.onPlaybackStateChanged(curPlaybackState)
                l.onPlayWhenReadyChanged(curPlayWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
                l.onIsPlayingChanged(curIsPlaying)
            }
            if (elapsedChanged) {
                val posMs = getCurrentPosition()
                val info = Player.PositionInfo(
                    /* windowUid = */ null,
                    /* mediaItemIndex = */ getCurrentMediaItemIndex(),
                    /* mediaItem = */ curItem,
                    /* periodUid = */ null,
                    /* periodIndex = */ getCurrentPeriodIndex(),
                    /* positionMs = */ posMs,
                    /* contentPositionMs = */ posMs,
                    /* adGroupIndex = */ C.INDEX_UNSET,
                    /* adIndexInAdGroup = */ C.INDEX_UNSET,
                )
                l.onPositionDiscontinuity(info, info, Player.DISCONTINUITY_REASON_SEEK)
            }
            if (combinedEvents.size() > 0) {
                l.onEvents(this, combinedEvents)
            }
        }
    }

    override fun getAvailableCommands(): Player.Commands {
        val np = currentCarPlay()
        if (np.activeAsMusicSource) {
            val builder = Player.Commands.Builder()
                .add(Player.COMMAND_PLAY_PAUSE)
                .add(Player.COMMAND_STOP)
                .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
                .add(Player.COMMAND_GET_METADATA)
                .add(Player.COMMAND_GET_TIMELINE)
                .add(Player.COMMAND_SEEK_TO_NEXT)
                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            if (np.canSeek) {
                builder.add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            }
            return builder.build()
        }
        return super.getAvailableCommands().buildUpon()
            .add(Player.COMMAND_PLAY_PAUSE)
            .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
            .add(Player.COMMAND_GET_METADATA)
            .add(Player.COMMAND_GET_TIMELINE)
            .add(Player.COMMAND_SEEK_TO_NEXT)
            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .build()
    }

    override fun isCommandAvailable(command: Int): Boolean {
        val np = currentCarPlay()
        if (np.activeAsMusicSource) {
            return when (command) {
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_STOP,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_TIMELINE -> true
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM -> np.canSeek
                Player.COMMAND_SEEK_BACK,
                Player.COMMAND_SEEK_FORWARD,
                Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
                Player.COMMAND_SEEK_TO_MEDIA_ITEM -> false
                else -> false
            }
        }
        return when (command) {
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> engine.hasQueue()
            else -> super.isCommandAvailable(command)
        }
    }

    override fun getCurrentTimeline(): Timeline {
        val np = currentCarPlay()
        if (!np.activeAsMusicSource) return super.getCurrentTimeline()
        val effDur = np.effectiveDurationMs
        return CarPlaySingleItemTimeline(
            mediaItem = buildCarPlayMediaItem(np),
            durationMs = effDur,
            isSeekable = np.canSeek,
        )
    }

    override fun getMediaItemCount(): Int =
        if (isCarPlayActive()) 1 else super.getMediaItemCount()

    override fun getMediaItemAt(index: Int): MediaItem {
        val np = currentCarPlay()
        if (np.activeAsMusicSource && index == 0) return buildCarPlayMediaItem(np)
        return super.getMediaItemAt(index)
    }

    override fun getCurrentMediaItemIndex(): Int =
        if (isCarPlayActive()) 0 else super.getCurrentMediaItemIndex()

    override fun getCurrentPeriodIndex(): Int =
        if (isCarPlayActive()) 0 else super.getCurrentPeriodIndex()

    override fun getCurrentMediaItem(): MediaItem? {
        val np = currentCarPlay()
        return if (np.activeAsMusicSource) buildCarPlayMediaItem(np) else super.getCurrentMediaItem()
    }

    override fun getMediaMetadata(): MediaMetadata {
        val np = currentCarPlay()
        return if (np.activeAsMusicSource) buildCarPlayMetadata(np) else super.getMediaMetadata()
    }

    override fun getPlaylistMetadata(): MediaMetadata {
        val np = currentCarPlay()
        return if (np.activeAsMusicSource) buildCarPlayMetadata(np) else super.getPlaylistMetadata()
    }

    override fun getPlayerError(): PlaybackException? =
        if (isCarPlayActive()) null else super.getPlayerError()

    override fun getPlaybackSuppressionReason(): Int =
        if (isCarPlayActive()) Player.PLAYBACK_SUPPRESSION_REASON_NONE else super.getPlaybackSuppressionReason()

    override fun isLoading(): Boolean =
        if (isCarPlayActive()) false else super.isLoading()

    override fun getPlaybackParameters(): PlaybackParameters =
        if (isCarPlayActive()) PlaybackParameters.DEFAULT else super.getPlaybackParameters()

    override fun getBufferedPosition(): Long =
        if (isCarPlayActive()) getCurrentPosition() else super.getBufferedPosition()

    override fun getContentBufferedPosition(): Long =
        if (isCarPlayActive()) getCurrentPosition() else super.getContentBufferedPosition()

    override fun getTotalBufferedDuration(): Long =
        if (isCarPlayActive()) 0L else super.getTotalBufferedDuration()

    override fun getBufferedPercentage(): Int {
        if (!isCarPlayActive()) return super.getBufferedPercentage()
        val dur = currentCarPlay().effectiveDurationMs
        if (dur <= 0L) return 0
        return ((getCurrentPosition() * 100L) / dur).toInt().coerceIn(0, 100)
    }

    override fun isPlayingAd(): Boolean =
        if (isCarPlayActive()) false else super.isPlayingAd()

    override fun getCurrentAdGroupIndex(): Int =
        if (isCarPlayActive()) C.INDEX_UNSET else super.getCurrentAdGroupIndex()

    override fun getCurrentAdIndexInAdGroup(): Int =
        if (isCarPlayActive()) C.INDEX_UNSET else super.getCurrentAdIndexInAdGroup()

    override fun getPlaybackState(): Int =
        if (isCarPlayActive()) Player.STATE_READY else super.getPlaybackState()

    override fun getPlayWhenReady(): Boolean {
        val np = currentCarPlay()
        return if (np.activeAsMusicSource) np.isPlaying else super.getPlayWhenReady()
    }

    override fun isPlaying(): Boolean {
        val np = currentCarPlay()
        return if (np.activeAsMusicSource) np.isPlaying else super.isPlaying()
    }

    override fun getDuration(): Long {
        val np = currentCarPlay()
        if (!np.activeAsMusicSource) return super.getDuration()
        val effDur = np.effectiveDurationMs
        return if (effDur > 0L) effDur else C.TIME_UNSET
    }

    override fun getCurrentPosition(): Long {
        val np = currentCarPlay()
        if (!np.activeAsMusicSource) return super.getCurrentPosition()
        return np.currentPositionMs(SystemClock.elapsedRealtime())
    }

    override fun getContentPosition(): Long =
        if (isCarPlayActive()) getCurrentPosition() else super.getContentPosition()

    override fun isCurrentMediaItemSeekable(): Boolean {
        val np = currentCarPlay()
        return if (np.activeAsMusicSource) {
            np.canSeek
        } else {
            super.isCurrentMediaItemSeekable()
        }
    }

    override fun hasNextMediaItem(): Boolean =
        if (isCarPlayActive()) true else engine.hasQueue()

    override fun hasPreviousMediaItem(): Boolean =
        if (isCarPlayActive()) true else engine.hasQueue()

    override fun seekToNext() {
        if (isCarPlayActive()) EmbeddedCarPlayManager.sendCarPlayNextTrack() else engine.skipNext()
    }

    override fun seekToNextMediaItem() {
        if (isCarPlayActive()) EmbeddedCarPlayManager.sendCarPlayNextTrack() else engine.skipNext()
    }

    override fun seekToPrevious() {
        if (isCarPlayActive()) EmbeddedCarPlayManager.sendCarPlayPreviousTrack() else engine.skipPrevious()
    }

    override fun seekToPreviousMediaItem() {
        if (isCarPlayActive()) EmbeddedCarPlayManager.sendCarPlayPreviousTrack() else engine.skipPrevious()
    }

    override fun seekTo(positionMs: Long) {
        val np = currentCarPlay()
        if (np.activeAsMusicSource) {
            if (np.canSeek) {
                EmbeddedCarPlayManager.seekCarPlayMediaTo(positionMs)
            }
        } else {
            engine.seekTo(positionMs)
        }
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        val np = currentCarPlay()
        if (np.activeAsMusicSource) {
            if (np.canSeek) {
                EmbeddedCarPlayManager.seekCarPlayMediaTo(positionMs)
            }
        } else {
            super.seekTo(mediaItemIndex, positionMs)
        }
    }

    override fun seekBack() {
        val np = currentCarPlay()
        if (np.activeAsMusicSource) {
            if (np.canSeek) {
                val target = (getCurrentPosition() - 10_000L).coerceAtLeast(0L)
                EmbeddedCarPlayManager.seekCarPlayMediaTo(target)
            }
        } else {
            super.seekBack()
        }
    }

    override fun seekForward() {
        val np = currentCarPlay()
        if (np.activeAsMusicSource) {
            if (np.canSeek) {
                val target = (getCurrentPosition() + 10_000L).coerceAtMost(np.effectiveDurationMs)
                EmbeddedCarPlayManager.seekCarPlayMediaTo(target)
            }
        } else {
            super.seekForward()
        }
    }

    override fun seekToDefaultPosition() {
        val np = currentCarPlay()
        if (np.activeAsMusicSource) {
            if (np.canSeek) EmbeddedCarPlayManager.seekCarPlayMediaTo(0L)
        } else {
            super.seekToDefaultPosition()
        }
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        if (isCarPlayActive()) {
            seekToDefaultPosition()
        } else {
            super.seekToDefaultPosition(mediaItemIndex)
        }
    }

    override fun play() {
        if (isCarPlayActive()) EmbeddedCarPlayManager.sendCarPlayPlay() else engine.play()
    }

    override fun pause() {
        if (isCarPlayActive()) EmbeddedCarPlayManager.sendCarPlayPause() else engine.pause()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (isCarPlayActive()) {
            if (playWhenReady) EmbeddedCarPlayManager.sendCarPlayPlay() else EmbeddedCarPlayManager.sendCarPlayPause()
        } else {
            if (playWhenReady) engine.play() else engine.pause()
        }
    }

    override fun stop() {
        if (isCarPlayActive()) {
            // 系统收到 STOP 指令时仅暂停 CarPlay，保留 CarPlay 卡片与音源归属直至用户手动切回
            EmbeddedCarPlayManager.sendCarPlayPause()
        } else {
            super.stop()
        }
    }
}
