package com.qqmusic.car.launcher

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.data.LyricLine
import com.qqmusic.car.data.Song
import com.qqmusic.car.player.PlaybackProgressState
import com.qqmusic.car.player.PlaybackUiState
import com.qqmusic.car.ui.CarColors
import com.qqmusic.car.ui.CarCoverImage
import com.qqmusic.car.ui.rememberCoverAmbientColor
import com.qqmusic.car.ui.tactileClickable
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

@Immutable
private data class AudioCardPalette(
    val surfaceBg: Color,
    val surfaceBorder: Color,
    val glowMixTarget: Color,
    val glowAlpha: Float,
    val coverBg: Color,
    val coverBorder: Color,
    val coverIconTint: Color,
    val titleColor: Color,
    val subtitleColor: Color,
    val mutedColor: Color,
    val goldBadgeFg: Color,
    val goldBadgeBg: Color,
    val normalBadgeFg: Color,
    val normalBadgeBg: Color,
    val cornerBtnBg: Color,
    val cornerBtnTint: Color,
    val lyricStageBg: Color,
    val lyricActiveColor: Color,
    val lyricNeighborColor: Color,
    val seekTrackBg: Color,
    val seekFillStart: Color,
    val seekFillEnd: Color,
    val playBtnBg: Color,
    val playBtnFg: Color,
    val transportPrimary: Color,
    val transportSecondary: Color,
    val heartActive: Color,
)

private val DarkAudioCardPalette = AudioCardPalette(
    surfaceBg = Color(0xDC0D131F),
    surfaceBorder = Color.White.copy(alpha = 0.13f),
    glowMixTarget = Color(0xFF1D3549),
    glowAlpha = 0.30f,
    coverBg = Color(0xFF1A2334),
    coverBorder = Color.White.copy(alpha = 0.14f),
    coverIconTint = Color(0xFF7D90AE),
    titleColor = Color(0xFFF6F9FF),
    subtitleColor = Color(0xFF9BAAC2),
    mutedColor = Color(0xFF8A9AB4),
    goldBadgeFg = Color(0xFFF3CA74),
    goldBadgeBg = Color(0x26F3CA74),
    normalBadgeFg = Color(0xFFB5C4DC),
    normalBadgeBg = Color.White.copy(alpha = 0.08f),
    cornerBtnBg = Color.White.copy(alpha = 0.08f),
    cornerBtnTint = Color(0xFFE3ECF8),
    lyricStageBg = Color.White.copy(alpha = 0.045f),
    lyricActiveColor = Color.White,
    lyricNeighborColor = Color(0xFF8C9BB4).copy(alpha = 0.56f),
    seekTrackBg = Color.White.copy(alpha = 0.14f),
    seekFillStart = Color(0xFF1ED760),
    seekFillEnd = Color(0xFF8FF3BD),
    playBtnBg = Color(0xFFF4F7FD),
    playBtnFg = Color(0xFF0A101B),
    transportPrimary = Color(0xFFF0F4FC),
    transportSecondary = Color(0xFFB4C2D8),
    heartActive = Color(0xFFFF4D6D),
)

private val LightAudioCardPalette = AudioCardPalette(
    surfaceBg = Color(0xF7FFFFFF),
    surfaceBorder = Color(0x180F172A),
    glowMixTarget = Color(0xFFFFFFFF),
    glowAlpha = 0.18f,
    coverBg = Color(0xFFEDF1F7),
    coverBorder = Color(0x140F172A),
    coverIconTint = Color(0xFF64748B),
    titleColor = Color(0xFF111827),
    subtitleColor = Color(0xFF526074),
    mutedColor = Color(0xFF6B778B),
    goldBadgeFg = Color(0xFFB4690E),
    goldBadgeBg = Color(0x20F59E0B),
    normalBadgeFg = Color(0xFF475569),
    normalBadgeBg = Color(0x100F172A),
    cornerBtnBg = Color(0x0D0F172A),
    cornerBtnTint = Color(0xFF1E293B),
    lyricStageBg = Color(0x080F172A),
    lyricActiveColor = Color(0xFF0F172A),
    lyricNeighborColor = Color(0xFF64748B).copy(alpha = 0.72f),
    seekTrackBg = Color(0x160F172A),
    seekFillStart = Color(0xFF10B981),
    seekFillEnd = Color(0xFF1ED760),
    playBtnBg = Color(0xFF111827),
    playBtnFg = Color.White,
    transportPrimary = Color(0xFF111827),
    transportSecondary = Color(0xFF526074),
    heartActive = Color(0xFFE11D48),
)

/**
 * 模式 1 · 紧凑精致音频卡片（原布局零改动，完整支持深色 / 昼间陶瓷白亮色双风格）：
 * - **专辑模式**：紧凑高效（~104dp 高），去掉歌词条与多余顶行，呈现 `56dp 封面 + 曲名/歌手/真实音质微标 + 极细进度条 + 5 键主控`；
 * - **歌词模式**：轻巧 3 行同步歌词舞台（~134dp 高），顶部紧凑曲目条 + 中段 2~3 行居中实时同步歌词 + 底部细进度条与 5 键主控。
 */
@Composable
internal fun LauncherAudioCard(
    playback: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgressState>,
    lyricIndexFlow: StateFlow<Int>,
    isLiked: Boolean,
    isLight: Boolean,
    cardWidth: Dp,
    viewMode: MiniAudioCardViewMode,
    showThreeColumnSwitch: Boolean = true,
    onToggleViewMode: () -> Unit,
    onSwitchToThreeColumn: () -> Unit,
    onOpenFloatingPlayer: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPrev: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onRequireHighPrecisionLyrics: (Boolean) -> Unit,
    onSwitchBackToQqMusic: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = if (isLight) LightAudioCardPalette else DarkAudioCardPalette
    val song = playback.currentSong
    val ambientState = rememberCoverAmbientColor(song?.coverUrl)

    DisposableEffect(viewMode, playback.isPlaying, playback.lyrics.isNotEmpty()) {
        val active = viewMode == MiniAudioCardViewMode.LYRICS && playback.isPlaying && playback.lyrics.isNotEmpty()
        onRequireHighPrecisionLyrics(active)
        onDispose {
            onRequireHighPrecisionLyrics(false)
        }
    }

    val qualityShort = remember(
        playback.isCarPlaySource,
        playback.carPlaySourceLabel,
        playback.activeQuality,
        playback.spatialDecision,
    ) {
        if (playback.isCarPlaySource) {
            playback.carPlaySourceLabel.ifBlank { "CarPlay" }
        } else {
            val q = playback.activeQuality?.shortLabel.orEmpty()
            val spatialOn = playback.spatialDecision?.effectiveMode?.isSpatialEngine == true
            when {
                q.isNotBlank() -> q
                spatialOn -> "全景声"
                else -> ""
            }
        }
    }
    val isGoldBadge = playback.isCarPlaySource ||
        playback.activeQuality?.isSvip == true ||
        playback.spatialDecision?.effectiveMode?.isSpatialEngine == true

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = palette.surfaceBg,
        border = BorderStroke(1.dp, palette.surfaceBorder),
        shadowElevation = 0.dp,
        modifier = modifier
            .width(cardWidth)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val glow = lerp(ambientState.value, palette.glowMixTarget, if (isLight) 0.86f else 0.35f)
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                glow.copy(alpha = palette.glowAlpha),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.14f, size.height * 0.25f),
                            radius = size.width * 0.78f,
                        ),
                    )
                }
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AnimatedContent(
                    targetState = viewMode,
                    transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
                    label = "compactAudioCardMode",
                    modifier = Modifier.fillMaxWidth(),
                ) { mode ->
                    when (mode) {
                        MiniAudioCardViewMode.ALBUM -> {
                            CompactAlbumBody(
                                song = song,
                                palette = palette,
                                qualityShort = qualityShort,
                                isGoldBadge = isGoldBadge,
                                showThreeColumnSwitch = showThreeColumnSwitch,
                                onClickCover = onOpenFloatingPlayer,
                                onToggleToLyrics = onToggleViewMode,
                                onSwitchToThreeColumn = onSwitchToThreeColumn,
                            )
                        }

                        MiniAudioCardViewMode.LYRICS -> {
                            CompactLyricsBody(
                                song = song,
                                palette = palette,
                                lyrics = playback.lyrics,
                                lyricIndexFlow = lyricIndexFlow,
                                showThreeColumnSwitch = showThreeColumnSwitch,
                                carPlaySourceLabel = if (playback.isCarPlaySource) playback.carPlaySourceLabel else "",
                                onClickHeader = onOpenFloatingPlayer,
                                onToggleToAlbum = onToggleViewMode,
                                onSwitchToThreeColumn = onSwitchToThreeColumn,
                            )
                        }
                    }
                }

                CompactSeekBar(
                    progressFlow = progressFlow,
                    palette = palette,
                    fallbackDurationMs = playback.durationMs,
                    onSeek = onSeek,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (playback.isCarPlaySource && onSwitchBackToQqMusic != null) {
                        CompactCardIconBtn(
                            icon = Icons.Rounded.SwapHoriz,
                            contentDescription = "切回 QQ 音乐",
                            tint = palette.seekFillStart,
                            iconSize = 19.dp,
                            onClick = onSwitchBackToQqMusic,
                        )
                    } else {
                        CompactCardIconBtn(
                            icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = if (isLiked) "取消收藏" else "收藏歌曲",
                            tint = if (isLiked) palette.heartActive else palette.transportSecondary,
                            iconSize = 17.dp,
                            onClick = onToggleFavorite,
                        )
                    }
                    CompactCardIconBtn(
                        icon = Icons.Rounded.SkipPrevious,
                        contentDescription = "上一首",
                        tint = palette.transportPrimary,
                        iconSize = 21.dp,
                        onClick = onPrev,
                    )
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(palette.playBtnBg)
                            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onTogglePlay),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playback.isPlaying) "暂停" else "播放",
                            tint = palette.playBtnFg,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    CompactCardIconBtn(
                        icon = Icons.Rounded.SkipNext,
                        contentDescription = "下一首",
                        tint = palette.transportPrimary,
                        iconSize = 21.dp,
                        onClick = onNext,
                    )
                    CompactCardIconBtn(
                        icon = Icons.Rounded.OpenInFull,
                        contentDescription = "展开完整浮层",
                        tint = palette.transportSecondary,
                        iconSize = 16.dp,
                        onClick = onOpenFloatingPlayer,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactAlbumBody(
    song: Song?,
    palette: AudioCardPalette,
    qualityShort: String,
    isGoldBadge: Boolean,
    showThreeColumnSwitch: Boolean,
    onClickCover: () -> Unit,
    onToggleToLyrics: () -> Unit,
    onSwitchToThreeColumn: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.coverBg)
                .border(0.65.dp, palette.coverBorder, RoundedCornerShape(12.dp))
                .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClickCover),
            contentAlignment = Alignment.Center,
        ) {
            if (song != null && song.coverUrl.isNotBlank()) {
                CarCoverImage(
                    url = song.coverUrl,
                    decodeSizeDp = 64.dp,
                    contentDescription = song.title,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Album,
                    contentDescription = null,
                    tint = palette.coverIconTint,
                    modifier = Modifier.size(26.dp),
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .tactileClickable(pressedScale = 0.98f, haptic = false, onClick = onClickCover),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = song?.title?.ifBlank { "未在播放" } ?: "点击选歌",
                color = palette.titleColor,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = song?.artists?.ifBlank { "七天" } ?: "七天",
                    color = palette.subtitleColor,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (qualityShort.isNotBlank()) {
                    Text(
                        text = qualityShort,
                        color = if (isGoldBadge) palette.goldBadgeFg else palette.normalBadgeFg,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (isGoldBadge) palette.goldBadgeBg else palette.normalBadgeBg)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TinyCornerIconBtn(
                icon = Icons.Rounded.Lyrics,
                contentDescription = "切至歌词模式",
                bg = palette.cornerBtnBg,
                tint = palette.cornerBtnTint,
                onClick = onToggleToLyrics,
            )
            if (showThreeColumnSwitch) {
                TinyCornerIconBtn(
                    icon = Icons.Rounded.ViewColumn,
                    contentDescription = "切至三栏模式",
                    bg = palette.cornerBtnBg,
                    tint = palette.cornerBtnTint,
                    onClick = onSwitchToThreeColumn,
                )
            }
        }
    }
}

@Composable
private fun CompactLyricsBody(
    song: Song?,
    palette: AudioCardPalette,
    lyrics: List<LyricLine>,
    lyricIndexFlow: StateFlow<Int>,
    showThreeColumnSwitch: Boolean,
    carPlaySourceLabel: String = "",
    onClickHeader: () -> Unit,
    onToggleToAlbum: () -> Unit,
    onSwitchToThreeColumn: () -> Unit,
) {
    val activeIdx by lyricIndexFlow.collectAsState()
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.coverBg)
                    .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClickHeader),
                contentAlignment = Alignment.Center,
            ) {
                if (song != null && song.coverUrl.isNotBlank()) {
                    CarCoverImage(
                        url = song.coverUrl,
                        decodeSizeDp = 28.dp,
                        contentDescription = song.title,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = palette.coverIconTint,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
            Text(
                text = song?.let {
                    if (it.artists.isNotBlank()) "${it.title} · ${it.artists}" else it.title
                }?.ifBlank { "未在播放" } ?: "未在播放",
                color = palette.titleColor,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .tactileClickable(pressedScale = 0.98f, haptic = false, onClick = onClickHeader),
            )
            TinyCornerIconBtn(
                icon = Icons.Rounded.Album,
                contentDescription = "切至专辑模式",
                bg = palette.cornerBtnBg,
                tint = palette.cornerBtnTint,
                onClick = onToggleToAlbum,
            )
            if (showThreeColumnSwitch) {
                TinyCornerIconBtn(
                    icon = Icons.Rounded.ViewColumn,
                    contentDescription = "切至三栏模式",
                    bg = palette.cornerBtnBg,
                    tint = palette.cornerBtnTint,
                    onClick = onSwitchToThreeColumn,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.lyricStageBg)
                .tactileClickable(pressedScale = 0.99f, haptic = false, onClick = onToggleToAlbum)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (lyrics.isEmpty()) {
                Text(
                    text = when {
                        carPlaySourceLabel.isNotBlank() -> "$carPlaySourceLabel · 轻触回专辑"
                        song == null -> "暂未播放歌曲"
                        else -> "暂无同步歌词 · 轻触回专辑"
                    },
                    color = palette.mutedColor,
                    fontSize = 11.5.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                val safeIdx = activeIdx.coerceIn(0, lyrics.lastIndex)
                AnimatedContent(
                    targetState = safeIdx,
                    transitionSpec = {
                        (fadeIn(tween(180)) + slideInVertically(tween(220)) { h -> h / 4 }) togetherWith
                            (fadeOut(tween(140)) + slideOutVertically(tween(180)) { h -> -h / 4 })
                    },
                    label = "compactCardLyricLine",
                    modifier = Modifier.fillMaxSize(),
                ) { idx ->
                    val prevLine = lyrics.getOrNull(idx - 1)?.text?.trim().orEmpty()
                    val curLine = lyrics.getOrNull(idx)?.text?.trim().orEmpty()
                    val nextLine = lyrics.getOrNull(idx + 1)?.text?.trim().orEmpty()
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceEvenly,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = prevLine.ifBlank { " " },
                            color = palette.lyricNeighborColor,
                            fontSize = 10.5.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = curLine.ifBlank { "♪" },
                            color = palette.lyricActiveColor,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = nextLine.ifBlank { " " },
                            color = palette.lyricNeighborColor,
                            fontSize = 10.5.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactSeekBar(
    progressFlow: StateFlow<PlaybackProgressState>,
    palette: AudioCardPalette,
    fallbackDurationMs: Long,
    onSeek: (Long) -> Unit,
) {
    val progress by progressFlow.collectAsState()
    val totalMs = (if (progress.durationMs > 0L) progress.durationMs else fallbackDurationMs).coerceAtLeast(0L)
    val playedMs = progress.positionMs.coerceIn(0L, totalMs.coerceAtLeast(1L))
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var barWidthPx by remember { mutableFloatStateOf(1f) }

    val displayFraction = if (dragging) {
        dragFraction
    } else if (totalMs > 0L) {
        (playedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val shownMs = if (dragging) (totalMs * dragFraction).toLong() else playedMs

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = formatCardTime(shownMs),
            color = palette.mutedColor,
            fontSize = 9.5.sp,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(12.dp)
                .onSizeChanged { barWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(totalMs) {
                    detectTapGestures { offset ->
                        if (totalMs > 0L) {
                            val frac = (offset.x / barWidthPx).coerceIn(0f, 1f)
                            onSeek((totalMs * frac).toLong())
                        }
                    }
                }
                .pointerInput(totalMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (totalMs > 0L) {
                                dragging = true
                                dragFraction = (offset.x / barWidthPx).coerceIn(0f, 1f)
                            }
                        },
                        onDragCancel = { dragging = false },
                        onDragEnd = {
                            if (dragging && totalMs > 0L) {
                                onSeek((totalMs * dragFraction).toLong())
                            }
                            dragging = false
                        },
                        onHorizontalDrag = { change, _ ->
                            if (totalMs > 0L) {
                                change.consume()
                                dragFraction = (change.position.x / barWidthPx).coerceIn(0f, 1f)
                            }
                        },
                    )
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(palette.seekTrackBg),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(displayFraction.coerceAtLeast(0.001f))
                    .height(3.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(
                        Brush.horizontalGradient(listOf(palette.seekFillStart, palette.seekFillEnd)),
                    ),
            )
        }
        Text(
            text = formatCardTime(totalMs),
            color = palette.mutedColor,
            fontSize = 9.5.sp,
        )
    }
}

@Composable
private fun TinyCornerIconBtn(
    icon: ImageVector,
    contentDescription: String,
    bg: Color,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(13.5.dp),
        )
    }
}

@Composable
private fun CompactCardIconBtn(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    iconSize: Dp,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .tactileClickable(pressedScale = 0.89f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

private fun formatCardTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", min, sec)
}
