package com.qqmusic.car.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.data.AlbumSummary
import com.qqmusic.car.data.PlaylistSummary
import com.qqmusic.car.data.Song
import com.qqmusic.car.ui.components.SongQualityBadge

/**
 * 歌手快捷搜索底部叠层弹窗内容（挂载于 CarStackedBottomSheetLayer）：
 * - 固定直抵屏幕最顶部安全区，支持在其上方直接叠起第二层专辑底部弹窗；
 * - 承接当前播放页动态氛围色，内置代表作封面、多歌手切换、歌曲/专辑/歌单三栏与纯白高对比「播放全部」。
 */
@Composable
internal fun ArtistQuickSheetContent(
    ui: CarUiState,
    currentSongMid: String?,
    currentCoverUrl: String,
    isPlaying: Boolean,
    pullScope: PullDismissScope,
    isCompact: Boolean,
    onSelectCandidate: (String) -> Unit,
    onSelectMode: (SearchMode) -> Unit,
    onRefresh: () -> Unit,
    onOpenFullSearch: (String) -> Unit,
    onPlaySong: (Int) -> Unit,
    onPlayAllSongs: () -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onOpenAlbum: (AlbumSummary) -> Unit,
    onOpenPlaylist: (PlaylistSummary) -> Unit,
) {
    val artist = ui.artistDialogSelected
    val isTightDialog = isCompact
    val hPad = if (isTightDialog) 18.dp else 36.dp
    val headerCircleSize = if (isTightDialog) 38.dp else 42.dp
    val spec = currentAppThemeSpec
    val inkPrimary = if (spec.isLight) CarColors.TextPrimary else Color.White
    val inkSecondary = if (spec.isLight) CarColors.TextSecondary else Color.White.copy(alpha = 0.72f)
    val inkMuted = if (spec.isLight) CarColors.TextMuted else Color.White.copy(alpha = 0.56f)
    val ctrlBg = if (spec.isLight) spec.glassFill else Color.White.copy(alpha = 0.10f)
    val ctrlBgActive = if (spec.isLight) spec.glassFillStrong else Color.White.copy(alpha = 0.22f)
    val ctrlBorder = if (spec.isLight) spec.borderSubtle else Color.White.copy(alpha = 0.18f)
    val heroBg = if (spec.isLight) spec.heroActionBg else Color.White
    val heroFg = if (spec.isLight) spec.heroActionFg else Color(0xFF0E1016)
    val activeRowBg = if (spec.isLight) Color(0x0F0F172A) else Color.White.copy(alpha = 0.085f)

    // 优先取该歌手搜出的代表作/首张专辑封面作为视觉锚点，未加载完时回落当前播放封面
    val heroCoverUrl = remember(ui.artistDialogSongs, ui.artistDialogAlbums, currentCoverUrl, artist) {
        ui.artistDialogSongs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl
            ?: ui.artistDialogAlbums.firstOrNull { it.effectiveCoverUrl.isNotBlank() }?.effectiveCoverUrl
            ?: currentCoverUrl
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PullDismissGrabber(scope = pullScope)

        // 顶部信息与控制区（与专辑压屏窗 100% 同源边距与头部比例，挂 pullHandleModifier 支持向下滑关）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(pullScope.pullHandleModifier)
                .padding(
                    start = hPad,
                    end = hPad,
                    top = if (isTightDialog) 8.dp else 10.dp,
                    bottom = if (isTightDialog) 14.dp else 18.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (isTightDialog) 12.dp else 16.dp),
        ) {
            // 1. 歌手高清大封面 + 歌手名 + 成对统一圆钮（完整搜索 / 关闭）
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isTightDialog) 14.dp else 20.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isTightDialog) 60.dp else 80.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(ctrlBg)
                        .border(0.75.dp, ctrlBorder, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                                if (heroCoverUrl.isNotBlank()) {
                                    CarCoverImage(
                                        url = heroCoverUrl,
                                        decodeSizeDp = 96.dp,
                                        contentDescription = artist,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Text(
                                        text = artist.trim().take(1).ifEmpty { "♪" },
                                        color = inkPrimary,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = artist.ifBlank { "歌手探索" },
                                    color = inkPrimary,
                                    fontSize = if (isTightDialog) 20.sp else 25.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.55).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = buildString {
                                        if (ui.artistDialogSongs.isNotEmpty()) append("${ui.artistDialogSongs.size} 首热门")
                                        if (ui.artistDialogAlbums.isNotEmpty()) {
                                            if (isNotEmpty()) append(" · ")
                                            append("${ui.artistDialogAlbums.size} 张专辑")
                                        }
                                        if (ui.artistDialogPlaylists.isNotEmpty()) {
                                            if (isNotEmpty()) append(" · ")
                                            append("${ui.artistDialogPlaylists.size} 个歌单")
                                        }
                                        if (isEmpty()) append("同歌手歌曲 · 专辑 · 歌单")
                                    },
                                    color = inkMuted,
                                    fontSize = if (isTightDialog) 12.5.sp else 13.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (artist.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .size(headerCircleSize)
                                            .clip(CircleShape)
                                            .background(ctrlBg)
                                            .border(0.75.dp, ctrlBorder, CircleShape)
                                            .tactileClickable(pressedScale = 0.90f, haptic = true) {
                                                onOpenFullSearch(artist)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Search,
                                            contentDescription = "进入完整搜索页",
                                            tint = inkPrimary,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(headerCircleSize)
                                        .clip(CircleShape)
                                        .background(ctrlBg)
                                        .border(0.75.dp, ctrlBorder, CircleShape)
                                        .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = pullScope.dismissAnimated),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "关闭",
                                        tint = inkPrimary,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                        }

                        // 2. 合作曲目多歌手切换条（极简统一磨砂玻璃胶囊）
                        if (ui.artistDialogCandidates.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ui.artistDialogCandidates.forEach { cand ->
                                    val selected = cand == artist
                                    val chipBg by animateColorAsState(
                                        targetValue = if (selected) ctrlBgActive else ctrlBg,
                                        animationSpec = CarMotion.enterTween(150),
                                        label = "artistCandBg",
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(chipBg)
                                            .border(0.75.dp, ctrlBorder, RoundedCornerShape(999.dp))
                                            .tactileClickable(pressedScale = 0.95f, haptic = true) {
                                                onSelectCandidate(cand)
                                            }
                                            .padding(horizontal = 11.dp, vertical = 5.dp),
                                    ) {
                                        Text(
                                            text = cand,
                                            color = if (selected) inkPrimary else inkSecondary,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }

                        // 3. 克制磨砂三段切换（与搜索页同源玻璃语言）+ 高对比「播放全部」
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val tabs = remember {
                                listOf(
                                    SearchMode.SONGS to "歌曲",
                                    SearchMode.ALBUMS to "专辑",
                                    SearchMode.PLAYLISTS to "歌单",
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(spec.segmentTrackBg)
                                    .border(0.75.dp, spec.borderSubtle, RoundedCornerShape(11.dp))
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                tabs.forEach { (mode, title) ->
                                    val selected = ui.artistDialogMode == mode
                                    val count = when (mode) {
                                        SearchMode.SONGS -> ui.artistDialogSongs.size
                                        SearchMode.ALBUMS -> ui.artistDialogAlbums.size
                                        SearchMode.PLAYLISTS -> ui.artistDialogPlaylists.size
                                    }
                                    val tabBg by animateColorAsState(
                                        targetValue = if (selected) {
                                            if (spec.isLight) Color.White else Color.White.copy(alpha = 0.20f)
                                        } else {
                                            Color.Transparent
                                        },
                                        animationSpec = CarMotion.enterTween(160),
                                        label = "artistModeTabBg",
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(tabBg)
                                            .tactileClickable(pressedScale = 0.96f, haptic = true) {
                                                onSelectMode(mode)
                                            }
                                            .padding(
                                                horizontal = if (isTightDialog) 12.dp else 15.dp,
                                                vertical = 6.5.dp,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = if (count > 0 && !isTightDialog) "$title · $count" else title,
                                            color = if (selected) inkPrimary else inkMuted,
                                            fontSize = 12.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }

                            if (ui.artistDialogMode == SearchMode.SONGS && ui.artistDialogSongs.isNotEmpty() && !ui.isLoadingArtistDialog) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = heroBg,
                                    shadowElevation = if (spec.isLight) 0.dp else 6.dp,
                                    modifier = Modifier
                                        .height(33.dp)
                                        .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onPlayAllSongs),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = if (isTightDialog) 11.dp else 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = heroFg,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = if (isTightDialog) "播放" else "播放全部",
                                            color = heroFg,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 极细发丝分隔线（与头部左右边距对齐）
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = hPad)
                            .height(0.75.dp)
                            .background(spec.dividerFaint),
                    )

                    // 4. 全通透无框列表区（与专辑压屏窗统一宽舒边距）
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = hPad, vertical = 8.dp),
                    ) {
                        when {
                            ui.isLoadingArtistDialog -> {
                                val loadingLabel = when (ui.artistDialogMode) {
                                    SearchMode.SONGS -> "正在加载「$artist」热门歌曲…"
                                    SearchMode.ALBUMS -> "正在加载「$artist」专辑…"
                                    SearchMode.PLAYLISTS -> "正在加载「$artist」相关歌单…"
                                }
                                CenteredLoading(loadingLabel)
                            }

                            ui.artistDialogError.isNotBlank() &&
                                ((ui.artistDialogMode == SearchMode.SONGS && ui.artistDialogSongs.isEmpty()) ||
                                    (ui.artistDialogMode == SearchMode.ALBUMS && ui.artistDialogAlbums.isEmpty()) ||
                                    (ui.artistDialogMode == SearchMode.PLAYLISTS && ui.artistDialogPlaylists.isEmpty())) -> {
                                Column(
                                    modifier = Modifier.align(Alignment.Center),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = ui.artistDialogError,
                                        color = inkMuted,
                                        fontSize = 13.5.sp,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(ctrlBg)
                                            .border(0.75.dp, ctrlBorder, RoundedCornerShape(999.dp))
                                            .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onRefresh)
                                            .padding(horizontal = 14.dp, vertical = 7.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = inkPrimary, modifier = Modifier.size(15.dp))
                                            Text("重试", color = inkPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }

                            else -> {
                                AnimatedContent(
                                    targetState = ui.artistDialogMode,
                                    transitionSpec = {
                                        fadeIn(CarMotion.enterTween(160)) togetherWith fadeOut(CarMotion.exitTween(100))
                                    },
                                    label = "artistDialogTabBody",
                                    modifier = Modifier.fillMaxSize(),
                                ) { mode ->
                                    when (mode) {
                                        SearchMode.SONGS -> {
                                            if (ui.artistDialogSongs.isEmpty()) {
                                                CenteredMessage("未找到「$artist」相关歌曲")
                                            } else {
                                                LazyColumn(
                                                    modifier = Modifier.fillMaxSize(),
                                                    contentPadding = PaddingValues(top = 4.dp, bottom = 26.dp),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    itemsIndexed(
                                                        items = ui.artistDialogSongs,
                                                        key = { idx, s -> "${s.mid}_$idx" },
                                                        contentType = { _, _ -> "artist_sheet_song" },
                                                    ) { idx, song ->
                                                        val active = song.mid == currentSongMid
                                                        val isLiked = song.mid in ui.favoriteSongMids
                                                        val rowShape = RoundedCornerShape(14.dp)

                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .clip(rowShape)
                                                                .background(if (active) activeRowBg else Color.Transparent)
                                                                .tactileClickable(pressedScale = 0.988f, haptic = true) { onPlaySong(idx) }
                                                                .padding(
                                                                    horizontal = if (isTightDialog) 8.dp else 12.dp,
                                                                    vertical = if (isTightDialog) 10.dp else 11.dp,
                                                                ),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(if (isTightDialog) 42.dp else 46.dp)
                                                                    .clip(RoundedCornerShape(10.dp))
                                                                    .background(ctrlBg)
                                                                    .border(0.5.dp, ctrlBorder, RoundedCornerShape(10.dp)),
                                                                contentAlignment = Alignment.Center,
                                                            ) {
                                                                if (song.coverUrl.isNotBlank()) {
                                                                    CarCoverImage(
                                                                        url = song.coverUrl,
                                                                        decodeSizeDp = 92.dp,
                                                                        contentDescription = null,
                                                                        modifier = Modifier.fillMaxSize(),
                                                                    )
                                                                } else {
                                                                    Icon(Icons.Rounded.Album, contentDescription = null, tint = inkMuted, modifier = Modifier.size(20.dp))
                                                                }
                                                                if (active) {
                                                                    Box(
                                                                        modifier = Modifier
                                                                            .fillMaxSize()
                                                                            .background(Color.Black.copy(alpha = 0.45f)),
                                                                        contentAlignment = Alignment.Center,
                                                                    ) {
                                                                        Icon(
                                                                            imageVector = Icons.Rounded.GraphicEq,
                                                                            contentDescription = "正在播放",
                                                                            tint = if (isPlaying) Color(0xFFFB4B6C) else Color.White,
                                                                            modifier = Modifier.size(20.dp),
                                                                        )
                                                                    }
                                                                }
                                                            }

                                                            Spacer(Modifier.width(12.dp))

                                                            Column(
                                                                modifier = Modifier.weight(1f),
                                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                                            ) {
                                                                Row(
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                                                ) {
                                                                    Text(
                                                                        text = song.title,
                                                                        color = inkPrimary,
                                                                        fontSize = if (isTightDialog) 14.5.sp else 15.5.sp,
                                                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                                        maxLines = 1,
                                                                        overflow = TextOverflow.Ellipsis,
                                                                        modifier = Modifier.weight(1f, fill = false),
                                                                    )
                                                                    song.topQualityBadge?.let { badge ->
                                                                        SongQualityBadge(badge = badge, outlined = true, fontSize = 9.sp)
                                                                    }
                                                                }
                                                                Text(
                                                                    text = listOf(song.artists, song.albumName).filter { it.isNotBlank() }.joinToString(" · "),
                                                                    color = inkMuted,
                                                                    fontSize = 12.sp,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                )
                                                            }

                                                            Spacer(Modifier.width(10.dp))

                                                            if (song.durationSec > 0 && !isTightDialog) {
                                                                Text(
                                                                    text = formatMs(song.durationSec * 1000L),
                                                                    style = CarType.TabularSmall,
                                                                    color = inkMuted,
                                                                    fontSize = 13.sp,
                                                                )
                                                                Spacer(Modifier.width(14.dp))
                                                            }

                                                            val actionSize = if (isTightDialog) 32.dp else 36.dp
                                                            val actionGap = if (isTightDialog) 2.dp else 4.dp
                                                            if (!active) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .size(actionSize)
                                                                        .clip(CircleShape)
                                                                        .tactileClickable(pressedScale = 0.86f, haptic = true) { onPlayNext(song) },
                                                                    contentAlignment = Alignment.Center,
                                                                ) {
                                                                    Icon(
                                                                        imageVector = Icons.Rounded.QueuePlayNext,
                                                                        contentDescription = "下一首播放",
                                                                        tint = inkSecondary,
                                                                        modifier = Modifier.size(if (isTightDialog) 16.dp else 18.dp),
                                                                    )
                                                                }
                                                                Spacer(Modifier.width(actionGap))
                                                            }

                                                            Box(
                                                                modifier = Modifier
                                                                    .size(actionSize)
                                                                    .clip(CircleShape)
                                                                    .tactileClickable(pressedScale = 0.86f, haptic = true) { onToggleFavorite(song) },
                                                                contentAlignment = Alignment.Center,
                                                            ) {
                                                                Icon(
                                                                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                                                    contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                                                                    tint = if (isLiked) Color(0xFFE11D48) else inkSecondary,
                                                                    modifier = Modifier.size(if (isTightDialog) 17.dp else 19.dp),
                                                                )
                                                            }

                                                            Spacer(Modifier.width(actionGap))
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(actionSize)
                                                                    .clip(CircleShape)
                                                                    .tactileClickable(pressedScale = 0.86f, haptic = true) { onAddToPlaylist(song) },
                                                                contentAlignment = Alignment.Center,
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Rounded.Add,
                                                                    contentDescription = "加入歌单",
                                                                    tint = inkSecondary,
                                                                    modifier = Modifier.size(if (isTightDialog) 19.dp else 21.dp),
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        SearchMode.ALBUMS -> {
                                            if (ui.artistDialogAlbums.isEmpty()) {
                                                CenteredMessage("未找到「$artist」相关专辑")
                                            } else {
                                                AlbumCardGrid(
                                                    albums = ui.artistDialogAlbums,
                                                    onSelectAlbum = onOpenAlbum,
                                                    bottomPadding = 14.dp,
                                                )
                                            }
                                        }

                                        SearchMode.PLAYLISTS -> {
                                            if (ui.artistDialogPlaylists.isEmpty()) {
                                                CenteredMessage("未找到「$artist」相关歌单")
                                            } else {
                                                PlaylistCardGrid(
                                                    playlists = ui.artistDialogPlaylists,
                                                    onSelectPlaylist = onOpenPlaylist,
                                                    bottomPadding = 22.dp,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
    }
}
