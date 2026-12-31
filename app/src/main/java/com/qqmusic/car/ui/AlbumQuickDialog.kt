package com.qqmusic.car.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.data.AlbumSummary
import com.qqmusic.car.data.Song
import com.qqmusic.car.ui.components.SongQualityBadge

/**
 * 专辑快捷浏览压屏窗内容（1:1 对齐 dialog_sheet_stack_wide_v2 / compact_v2 设计稿）：
 * - 全宽贴边、100% 不透明实底氛围压屏窗，无论歌曲数量多少一律铺满至顶；
 * - 横屏左 108dp 大封面 + 右侧竖排「大标题 / 可点歌手与元信息 / 纯白播放全部 + 圆形随机」+ 右上三圆钮；
 * - 极简无灰盒、无重复缩略图的 Apple Music 风格专辑曲目列表（等宽曲号 / 律动波形、歌名 + 音质微标、时长、红心、+）。
 */
@Composable
internal fun AlbumQuickSheetContent(
    album: AlbumSummary,
    songs: List<Song>,
    isLoading: Boolean,
    error: String,
    isCollected: Boolean,
    isMutating: Boolean,
    currentSongMid: String?,
    isPlaying: Boolean,
    favoriteSongMids: Set<String>,
    pullScope: PullDismissScope,
    isCompact: Boolean,
    onRefresh: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onToggleCollect: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onOpenArtist: (String) -> Unit,
) {
    val totalMinutes = remember(songs) { (songs.sumOf { it.durationSec } / 60).coerceAtLeast(0) }
    val metaLine = remember(album, songs.size, totalMinutes) {
        buildString {
            if (album.publishDate.isNotBlank()) append(album.publishDate)
            if (songs.isNotEmpty()) {
                if (isNotEmpty()) append(" · ")
                append("${songs.size} 首")
                if (totalMinutes > 0) append(" · ${totalMinutes} 分钟")
            } else if (album.songCount > 0) {
                if (isNotEmpty()) append(" · ")
                append("${album.songCount} 首")
            }
            if (album.company.isNotBlank() && !isCompact) {
                if (isNotEmpty()) append(" · ")
                append(album.company)
            }
            if (isEmpty()) append("专辑曲目列表")
        }
    }
    val hPad = if (isCompact) 18.dp else 36.dp
    val headerCircleSize = if (isCompact) 38.dp else 42.dp
    val spec = currentAppThemeSpec
    val inkPrimary = if (spec.isLight) CarColors.TextPrimary else Color.White
    val inkSecondary = if (spec.isLight) CarColors.TextSecondary else Color.White.copy(alpha = 0.86f)
    val inkMuted = if (spec.isLight) CarColors.TextMuted else Color.White.copy(alpha = 0.60f)
    val inkSubtle = if (spec.isLight) CarColors.TextMuted else Color.White.copy(alpha = 0.45f)
    val ctrlBg = if (spec.isLight) spec.glassFill else Color.White.copy(alpha = 0.10f)
    val ctrlBorder = if (spec.isLight) spec.borderSubtle else Color.White.copy(alpha = 0.18f)
    val heroBg = if (spec.isLight) spec.heroActionBg else Color.White
    val heroFg = if (spec.isLight) spec.heroActionFg else Color(0xFF0E1016)
    val activeRowBg = if (spec.isLight) Color(0x0F0F172A) else Color.White.copy(alpha = 0.085f)
    val albumAmbientState = rememberCoverAmbientColor(album.effectiveCoverUrl)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                val c = albumAmbientState.value
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            c.copy(alpha = if (spec.isLight) 0.14f else 0.24f),
                            c.copy(alpha = if (spec.isLight) 0.04f else 0.07f),
                            Color.Transparent,
                        ),
                    ),
                )
            },
    ) {
        PullDismissGrabber(scope = pullScope)

        // 顶部专辑信息与操作区（挂 pullHandleModifier 支持整块顶栏 1:1 向下滑关）
        if (isCompact) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(pullScope.pullHandleModifier)
                    .padding(start = hPad, end = hPad, top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ctrlBg)
                            .border(0.75.dp, ctrlBorder, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val cover = album.effectiveCoverUrl
                        if (cover.isNotBlank()) {
                            CarCoverImage(url = cover, decodeSizeDp = 128.dp, contentDescription = album.title, modifier = Modifier.fillMaxSize())
                        } else {
                            Icon(Icons.Rounded.Album, contentDescription = null, tint = inkMuted, modifier = Modifier.size(28.dp))
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = album.title.ifBlank { "专辑详情" },
                            color = inkPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (album.artists.isNotBlank()) {
                                Text(
                                    text = "${album.artists} ›",
                                    color = inkSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .clip(RoundedCornerShape(5.dp))
                                        .tactileClickable(pressedScale = 0.96f, haptic = true) { onOpenArtist(album.artists) }
                                        .padding(vertical = 1.dp),
                                )
                                Text("·", color = inkSubtle, fontSize = 12.sp)
                            }
                            Text(
                                text = metaLine,
                                color = inkMuted,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .size(headerCircleSize)
                                .clip(CircleShape)
                                .background(if (isCollected) CarColors.VipGold.copy(alpha = 0.22f) else ctrlBg)
                                .border(
                                    0.75.dp,
                                    if (isCollected) CarColors.VipGold.copy(alpha = 0.50f) else ctrlBorder,
                                    CircleShape,
                                )
                                .tactileClickable(enabled = !isMutating, pressedScale = 0.90f, haptic = true, onClick = onToggleCollect),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isCollected) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                contentDescription = if (isCollected) "取消收藏专辑" else "收藏专辑",
                                tint = if (isCollected) CarColors.VipGold else inkPrimary,
                                modifier = Modifier.size(18.dp),
                            )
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
                            Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = inkPrimary, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // 竖屏左右等宽双胶囊：高对比「▶ 播放全部」+「随机播放」
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (songs.isNotEmpty()) heroBg else ctrlBg,
                        shadowElevation = if (songs.isNotEmpty() && !spec.isLight) 6.dp else 0.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .tactileClickable(enabled = songs.isNotEmpty(), pressedScale = 0.95f, haptic = true, onClick = onPlayAll),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = if (songs.isNotEmpty()) heroFg else inkMuted, modifier = Modifier.size(19.dp))
                            Text("播放全部", color = if (songs.isNotEmpty()) heroFg else inkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(ctrlBg)
                            .border(0.75.dp, ctrlBorder, RoundedCornerShape(999.dp))
                            .tactileClickable(enabled = songs.isNotEmpty(), pressedScale = 0.95f, haptic = true, onClick = onShuffleAll),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = null,
                            tint = if (songs.isNotEmpty()) inkPrimary else inkSubtle,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = "随机播放",
                            color = if (songs.isNotEmpty()) inkPrimary else inkSubtle,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        } else {
            // 横屏 1:1 复刻 dialog_sheet_stack_wide_v2：左 108dp 大封面 + 中竖排标题/副标/按钮行 + 右上三圆钮
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(pullScope.pullHandleModifier)
                    .padding(start = hPad, end = hPad, top = 10.dp, bottom = 20.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(108.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(ctrlBg)
                        .border(0.75.dp, ctrlBorder, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    val cover = album.effectiveCoverUrl
                    if (cover.isNotBlank()) {
                        CarCoverImage(url = cover, decodeSizeDp = 216.dp, contentDescription = album.title, modifier = Modifier.fillMaxSize())
                    } else {
                        Icon(Icons.Rounded.Album, contentDescription = null, tint = inkMuted, modifier = Modifier.size(42.dp))
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(108.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = album.title.ifBlank { "专辑详情" },
                            color = inkPrimary,
                            fontSize = 25.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.6).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (album.artists.isNotBlank()) {
                                Text(
                                    text = "${album.artists} ›",
                                    color = inkSecondary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .clip(RoundedCornerShape(5.dp))
                                        .tactileClickable(pressedScale = 0.96f, haptic = true) { onOpenArtist(album.artists) }
                                        .padding(vertical = 1.dp),
                                )
                                Text("·", color = inkSubtle, fontSize = 13.sp)
                            }
                            Text(
                                text = metaLine,
                                color = inkMuted,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    }

                    // 紧贴封面底部齐平的操作按钮：高对比「▶ 播放全部」+ 42dp 圆形随机钮
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (songs.isNotEmpty()) heroBg else ctrlBg,
                            shadowElevation = if (songs.isNotEmpty() && !spec.isLight) 8.dp else 0.dp,
                            modifier = Modifier
                                .height(42.dp)
                                .tactileClickable(enabled = songs.isNotEmpty(), pressedScale = 0.95f, haptic = true, onClick = onPlayAll),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = if (songs.isNotEmpty()) heroFg else inkMuted, modifier = Modifier.size(20.dp))
                                Text("播放全部", color = if (songs.isNotEmpty()) heroFg else inkMuted, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(ctrlBg)
                                .border(0.75.dp, ctrlBorder, CircleShape)
                                .tactileClickable(enabled = songs.isNotEmpty(), pressedScale = 0.92f, haptic = true, onClick = onShuffleAll),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = "随机播放",
                                tint = if (songs.isNotEmpty()) inkPrimary else inkSubtle,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }

                // 右上两枚统一 42dp 圆形操作钮（收藏 / 关闭，与竖屏 100% 统一压屏窗心智）
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(headerCircleSize)
                            .clip(CircleShape)
                            .background(if (isCollected) CarColors.VipGold.copy(alpha = 0.22f) else ctrlBg)
                            .border(
                                0.75.dp,
                                if (isCollected) CarColors.VipGold.copy(alpha = 0.50f) else ctrlBorder,
                                CircleShape,
                            )
                            .tactileClickable(enabled = !isMutating, pressedScale = 0.90f, haptic = true, onClick = onToggleCollect),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isCollected) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = if (isCollected) "取消收藏专辑" else "收藏专辑",
                            tint = if (isCollected) CarColors.VipGold else inkPrimary,
                            modifier = Modifier.size(19.dp),
                        )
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
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = inkPrimary, modifier = Modifier.size(19.dp))
                    }
                }
            }
        }

        // 极细发丝分隔线
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = hPad)
                .height(0.75.dp)
                .background(spec.dividerFaint),
        )

        // 极简无灰盒、无重复缩略图的专辑曲目列表（1:1 复刻设计图）
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                isLoading -> CenteredLoading("正在加载专辑「${album.title}」曲目…")

                error.isNotBlank() && songs.isEmpty() -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(error, color = inkMuted, fontSize = 13.5.sp)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(ctrlBg)
                                .border(0.75.dp, ctrlBorder, RoundedCornerShape(999.dp))
                                .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onRefresh)
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = inkPrimary, modifier = Modifier.size(15.dp))
                                Text("重试", color = inkPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                songs.isEmpty() -> CenteredMessage("该专辑暂无可播放曲目")

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = hPad,
                            end = hPad,
                            top = 10.dp,
                            bottom = 28.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        itemsIndexed(
                            items = songs,
                            key = { idx, s -> "${s.mid}_$idx" },
                            contentType = { _, _ -> "album_sheet_track" },
                        ) { index, song ->
                            val active = song.mid == currentSongMid
                            val isLiked = song.mid in favoriteSongMids
                            val rowShape = RoundedCornerShape(14.dp)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(rowShape)
                                    .background(if (active) activeRowBg else Color.Transparent)
                                    .tactileClickable(pressedScale = 0.988f, haptic = true) { onPlaySong(index) }
                                    .padding(
                                        horizontal = if (isCompact) 10.dp else 14.dp,
                                        vertical = if (isCompact) 13.dp else 15.dp,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // 左侧等宽两位曲号 / 当前播放律动波形
                                Box(
                                    modifier = Modifier.width(if (isCompact) 32.dp else 38.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (active) {
                                        Icon(
                                            imageVector = Icons.Rounded.GraphicEq,
                                            contentDescription = "正在播放",
                                            tint = if (isPlaying) Color(0xFFE11D48) else inkPrimary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    } else {
                                        Text(
                                            text = "%02d".format(index + 1),
                                            style = CarType.TabularSmall,
                                            color = inkSubtle,
                                            fontSize = if (isCompact) 13.5.sp else 14.5.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }

                                // 歌名 + 精致音质微标（无重复专辑封面缩略图，极致纯粹）
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = song.title,
                                        color = inkPrimary,
                                        fontSize = if (isCompact) 15.sp else 16.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    song.topQualityBadge?.let { badge ->
                                        SongQualityBadge(badge = badge, outlined = true, fontSize = 9.5.sp)
                                    }
                                }

                                Spacer(Modifier.width(12.dp))

                                // 右侧等宽时长 + 下一首播放 + 极简线框红心 + 加入歌单 +（宽/窄屏均完整保留三项单曲操作）
                                val actionBtnSize = if (isCompact) 32.dp else 36.dp
                                val actionGap = if (isCompact) 2.dp else 6.dp
                                if (song.durationSec > 0 && !isCompact) {
                                    Text(
                                        text = formatMs(song.durationSec * 1000L),
                                        style = CarType.TabularSmall,
                                        color = inkMuted,
                                        fontSize = 13.5.sp,
                                    )
                                    Spacer(Modifier.width(18.dp))
                                }

                                if (!active) {
                                    Box(
                                        modifier = Modifier
                                            .size(actionBtnSize)
                                            .clip(CircleShape)
                                            .tactileClickable(pressedScale = 0.86f, haptic = true) { onPlayNext(song) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.QueuePlayNext,
                                            contentDescription = "下一首播放",
                                            tint = inkSecondary,
                                            modifier = Modifier.size(if (isCompact) 17.dp else 19.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(actionGap))
                                }

                                Box(
                                    modifier = Modifier
                                        .size(actionBtnSize)
                                        .clip(CircleShape)
                                        .tactileClickable(pressedScale = 0.86f, haptic = true) { onToggleFavorite(song) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                                        tint = if (isLiked) Color(0xFFE11D48) else inkSecondary,
                                        modifier = Modifier.size(if (isCompact) 18.dp else 20.dp),
                                    )
                                }

                                Spacer(Modifier.width(actionGap))
                                Box(
                                    modifier = Modifier
                                        .size(actionBtnSize)
                                        .clip(CircleShape)
                                        .tactileClickable(pressedScale = 0.86f, haptic = true) { onAddToPlaylist(song) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "加入歌单",
                                        tint = inkSecondary,
                                        modifier = Modifier.size(if (isCompact) 19.dp else 22.dp),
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
