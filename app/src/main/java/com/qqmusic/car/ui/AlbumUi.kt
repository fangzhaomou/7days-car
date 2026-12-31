package com.qqmusic.car.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.data.AlbumSummary

private val AlbumTileCoverShape = RoundedCornerShape(14.dp)
private val AlbumTileBadgeShape = RoundedCornerShape(6.dp)
private val AlbumTileBorderColor = Color.White.copy(alpha = 0.12f)
private val AlbumTileBadgeBg = Color.Black.copy(alpha = 0.56f)
private val AlbumTileBadgeFg = Color.White.copy(alpha = 0.92f)

/** Apple Music / YesPlayMusic 风格 1:1 专辑横滑方砖（单层 GPU graphicsLayer 圆角裁剪 + 静态令牌零滚动分配）。 */
@Composable
internal fun AppleSquareAlbumTile(
    album: AlbumSummary,
    size: Dp,
    onClick: () -> Unit,
) {
    val badgeText = remember(album.publishYear, album.songCount) {
        when {
            album.publishYear.isNotBlank() -> album.publishYear
            album.songCount > 0 -> "${album.songCount}首"
            else -> ""
        }
    }
    val sub = remember(album.artists, album.publishDate) {
        album.artists.ifBlank { album.publishDate }
    }
    val spec = currentAppThemeSpec
    val hasCover = album.effectiveCoverUrl.isNotBlank()
    Column(
        modifier = Modifier
            .width(size)
            .semantics(mergeDescendants = true) {}
            .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    shape = AlbumTileCoverShape
                    clip = true
                }
                .then(if (!hasCover) Modifier.background(CarColors.BgCardSolid) else Modifier)
                .then(if (!spec.isLight) Modifier.fastRoundRectBorder(0.75.dp, AlbumTileBorderColor, 14.dp) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (hasCover) {
                CarCoverImage(
                    url = album.effectiveCoverUrl,
                    decodeSizeDp = size,
                    maxDecodePx = 320,
                    contentDescription = null,
                    placeholderColor = spec.coverPlaceholderBg,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Album,
                    contentDescription = null,
                    tint = CarColors.TextMuted,
                    modifier = Modifier.size(40.dp),
                )
            }

            if (badgeText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(7.dp)
                        .background(AlbumTileBadgeBg, AlbumTileBadgeShape)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeText,
                        color = AlbumTileBadgeFg,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = album.title,
            color = CarColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 16.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (sub.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = sub,
                color = CarColors.TextMuted,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 响应式专辑网格（用于新碟首发、专辑搜索结果与我的收藏专辑）。 */
@Composable
internal fun AlbumCardGrid(
    albums: List<AlbumSummary>,
    onSelectAlbum: (AlbumSummary) -> Unit,
    bottomPadding: Dp = 104.dp,
) {
    val effectiveBottomPadding = if (LocalInOverlayDrawer.current) bottomPadding.coerceAtMost(24.dp) else bottomPadding
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 164.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        contentPadding = PaddingValues(bottom = effectiveBottomPadding),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(
            items = albums,
            key = { it.mid },
            contentType = { "album_grid_item" },
        ) { album ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {}
                    .tactileClickable(pressedScale = 0.96f, haptic = true) { onSelectAlbum(album) },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .graphicsLayer {
                            shape = AlbumTileCoverShape
                            clip = true
                        }
                        .background(CarColors.BgCardSolid)
                        .fastRoundRectBorder(0.75.dp, AlbumTileBorderColor, 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (album.effectiveCoverUrl.isNotBlank()) {
                        CarCoverImage(
                            url = album.effectiveCoverUrl,
                            decodeSizeDp = 180.dp,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Album,
                            contentDescription = null,
                            tint = CarColors.TextMuted,
                            modifier = Modifier.size(42.dp),
                        )
                    }
                    val cornerTag = when {
                        album.publishDate.isNotBlank() && album.publishDate.length >= 4 -> album.publishDate.take(4)
                        album.songCount > 0 -> "${album.songCount}首"
                        else -> ""
                    }
                    if (cornerTag.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                                .background(AlbumTileBadgeBg, AlbumTileBadgeShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = cornerTag,
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    text = album.title,
                    color = CarColors.TextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                val sub = listOfNotNull(
                    album.artists.takeIf { it.isNotBlank() },
                    album.songCount.takeIf { it > 0 }?.let { "${it}首" },
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        color = CarColors.TextMuted,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
