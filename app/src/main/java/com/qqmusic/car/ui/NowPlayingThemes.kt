package com.qqmusic.car.ui

import android.graphics.Bitmap
import android.graphics.Paint as AndroidPaint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.runtime.Stable
import com.qqmusic.car.ui.components.CarSwitchRow
import com.qqmusic.car.ui.components.LocalPlaybackVisualActive
import java.util.concurrent.atomic.AtomicInteger
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.CarMusicApp
import com.qqmusic.car.data.AudioQuality
import com.qqmusic.car.data.LyricLine
import com.qqmusic.car.data.Song
import com.qqmusic.car.player.PlaybackProgressState
import com.qqmusic.car.player.PlaybackUiState
import com.qqmusic.car.player.RepeatMode
import com.qqmusic.car.spatial.ResolvedSpatialDecision
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.SpatialRoutingMode
import com.qqmusic.car.spatial.SpatialSchemeMode
import com.qqmusic.car.spatial.SpatialSourceCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 全屏播放页子页签（所有主题下均保持统一风格原地切换，不跳转回旧底栏/旧视觉）。
 */
internal enum class NowPlayingTab(val title: String) {
    PLAYING("正在播放"),
    COMMENTS("评论"),
    QUEUE("播放队列"),
    SIMILAR("相似歌曲"),
}

/**
 * 全屏「正在播放」舞台可选皮肤（4 套含歌词沉浸皮肤 + 4 套横屏无歌词纯享皮肤）：
 * - 全部采用低耗 GPU 渲染与 Hardware Bitmap 精确降采样，适配 2.5K/3K 车机大屏与平板/手机；
 * - 旧版已移除的主题 ID（gallery_frame / crimson_fade）由 fromId 自动平滑回退至 CLASSIC_STAGE。
 */
enum class NowPlayingTheme(
    val id: String,
    val title: String,
    val subtitle: String,
    val isNoLyricPure: Boolean = false,
    val usesOverlaySheets: Boolean = false,
) {
    CLASSIC_STAGE(
        id = "classic_stage",
        title = "经典倾斜",
        subtitle = "左超大歌词 · 右倾斜封面 · 加长盲操底栏",
    ),
    APPLE_FROSTED(
        id = "apple_frosted",
        title = "苹果磨砂",
        subtitle = "左方封面一体控台 · 右侧歌词/队列无缝切换",
    ),
    OCEAN_HORIZON(
        id = "ocean_horizon",
        title = "海平沉浸",
        subtitle = "全幅三向溶图剧照 · 竖向悬浮胶囊与极简底栏",
    ),
    SODA_CLEAN(
        id = "soda_clean",
        title = "汽水极简",
        subtitle = "纯净无框封面 · 轻盈细轨 · 上下滑切歌",
        usesOverlaySheets = true,
    ),
    COVER_FLOW_3D(
        id = "cover_flow_3d",
        title = "立体封面墙",
        subtitle = "3D 队列封面画廊 · 无歌词纯享 · 点滑切歌",
        isNoLyricPure = true,
        usesOverlaySheets = true,
    ),
    DARK_VINYL(
        id = "dark_vinyl",
        title = "暗夜黑胶",
        subtitle = "左主驾控台 · 右拟物黑胶唱机与金属唱臂",
        isNoLyricPure = true,
        usesOverlaySheets = true,
    ),
    EXPRESSIVE_WAVE(
        id = "expressive_wave",
        title = "几何波浪",
        subtitle = "左超宽主控与波浪进度条 · 右大圆角画报封面",
        isNoLyricPure = true,
        usesOverlaySheets = true,
    ),
    AIR_GALLERY(
        id = "air_gallery",
        title = "柔雾画框",
        subtitle = "暗夜柔雾弥散画布 · 居中数字画框与轻透底栏",
        isNoLyricPure = true,
        usesOverlaySheets = true,
    ),
    ;

    companion object {
        val lyricThemes: List<NowPlayingTheme> = entries.filter { !it.isNoLyricPure }
        val pureNoLyricThemes: List<NowPlayingTheme> = entries.filter { it.isNoLyricPure }

        fun fromId(id: String?): NowPlayingTheme =
            entries.firstOrNull { it.id == id } ?: CLASSIC_STAGE
    }
}

/**
 * 全屏播放页展示模式（3 套主题全尺寸通用，尤其面向 1/3 小屏与手机竖屏单手一键切换）：
 * - ALBUM：专辑模式（小屏纯享超大专辑封面与曲目信息；横屏展示主题招牌封面双栏）；
 * - LYRICS：歌词模式（聚焦全幅沉浸同步大歌词，封面收拢为紧凑曲目头或柔和氛围底）。
 */
enum class NowPlayingDisplayMode(
    val id: String,
    val title: String,
    val shortTitle: String,
) {
    ALBUM("album", "专辑模式", "专辑"),
    LYRICS("lyrics", "歌词模式", "歌词"),
    ;

    fun toggle(): NowPlayingDisplayMode = if (this == ALBUM) LYRICS else ALBUM

    companion object {
        fun fromId(id: String?): NowPlayingDisplayMode =
            entries.firstOrNull { it.id == id } ?: ALBUM
    }
}

/**
 * 紧凑玻璃「专辑 | 歌词」二段切换胶囊（3 套主题通用，严格 36dp 统一顶栏高度，0 永动动画）。
 */
@Composable
internal fun NowPlayingDisplayModeSwitch(
    mode: NowPlayingDisplayMode,
    onSelect: (NowPlayingDisplayMode) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val sp = currentStagePalette
    val appSpec = currentAppThemeSpec
    val containerBg = when {
        !sp.isLight -> Color.Black.copy(alpha = 0.28f)
        appSpec.isFrosted -> Color(0xE8FFFFFF)
        else -> Color(0xF0FFFFFF)
    }
    val containerBorder = if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.18f)
    Row(
        modifier = modifier
            .height(PlayerChromeTokens.TopControlHeight)
            .clip(RoundedCornerShape(999.dp))
            .background(containerBg)
            .border(0.75.dp, containerBorder, RoundedCornerShape(999.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NowPlayingDisplayMode.entries.forEach { item ->
            val selected = item == mode
            val bg by animateColorAsState(
                targetValue = if (selected) sp.activeChipBg else Color.Transparent,
                animationSpec = CarMotion.enterTween(160),
                label = "displayModePillBg",
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(bg)
                    .tactileClickable(pressedScale = 0.94f, haptic = true) { onSelect(item) }
                    .padding(horizontal = if (compact) 10.dp else 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = item.shortTitle,
                    color = when {
                        selected -> sp.activeChipFg
                        sp.isLight -> sp.inkSecondary
                        else -> Color.White.copy(alpha = 0.78f)
                    },
                    fontSize = if (compact) 11.5.sp else 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 统一解析当前曲目声学路由语义色（供快捷调校弹窗内强调指示使用）。
 */
internal fun audioRouteAccentColor(
    decision: ResolvedSpatialDecision?,
    isBypassAudition: Boolean,
): Color = when {
    isBypassAudition -> CarColors.VipGold
    decision == null -> if (CarColors.isLightPalette) CarColors.TextSecondary else Color.White.copy(alpha = 0.78f)
    decision.effectiveMode == SpatialSchemeMode.BYPASS -> if (CarColors.isLightPalette) CarColors.TextSecondary else Color.White.copy(alpha = 0.78f)
    decision.routingMode == SpatialRoutingMode.FORCE_LOCK -> CarColors.VipGold
    decision.effectiveMode == SpatialSchemeMode.SAF_NATIVE -> CarColors.AccentGreen
    decision.effectiveMode == SpatialSchemeMode.STFT_KOTLIN -> CarColors.AccentViolet
    decision.effectiveMode == SpatialSchemeMode.NATIVE_PASSTHROUGH &&
        decision.sourceCategory.isNativeMultichannel -> CarColors.AccentSky
    else -> if (CarColors.isLightPalette) CarColors.TextSecondary else Color.White.copy(alpha = 0.78f)
}

internal enum class RoutePillStyle {
    /** 融入播放器主题的半透明微标签（与 ThemeTinyPill 音质/专辑标签视觉完全统一） */
    SUBTLE_TAG,
    /** 融入经典倾斜等横屏顶栏的药丸暗玻璃胶囊（与顶栏音质胶囊同高同款） */
    TOP_CAPSULE,
    /** 快捷调校弹窗内带语义色圆点的状态徽章 */
    DIALOG_ACCENT,
}

/**
 * 播放器音频路由微标：简洁呈现当前歌曲路由结果（如 `SAF·7.1.2` / `STFT·7.1.2` / `原生 5.1` / `原声直通`），
 * 样式原生融入当前播放页主题，点击原地弹出全景声快捷调校窗。
 */
@Composable
internal fun NowPlayingAudioRoutePill(
    decision: ResolvedSpatialDecision?,
    isBypassAudition: Boolean = false,
    style: RoutePillStyle = RoutePillStyle.SUBTLE_TAG,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = decision?.playerRouteShortText(isBypassAudition)
        ?: if (isBypassAudition) "对比原声" else "原声直通"

    when (style) {
        RoutePillStyle.SUBTLE_TAG -> {
            val isLightPill = currentAppThemeSpec.isLight
            val textColor = when {
                isBypassAudition -> CarColors.VipGold
                isLightPill -> CarColors.TextPrimary
                else -> Color.White.copy(alpha = 0.88f)
            }
            Box(
                modifier = modifier
                    .height(PlayerChromeTokens.MicroTagHeight)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isLightPill) Color(0x100F172A) else Color.White.copy(alpha = 0.14f))
                    .border(0.5.dp, if (isLightPill) Color(0x1C0F172A) else Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                    .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClick)
                    .padding(horizontal = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = textColor,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        RoutePillStyle.TOP_CAPSULE -> {
            val sp = currentStagePalette
            val textColor = when {
                isBypassAudition -> CarColors.VipGold
                sp.isLight -> sp.inkPrimary
                else -> Color.White.copy(alpha = 0.92f)
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (sp.isLight) sp.pillBg else Color.Black.copy(alpha = 0.26f),
                border = BorderStroke(0.75.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.18f)),
                modifier = modifier
                    .height(32.dp)
                    .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClick),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = textColor,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        RoutePillStyle.DIALOG_ACCENT -> {
            val sp = currentStagePalette
            val accent = audioRouteAccentColor(decision, isBypassAudition)
            Row(
                modifier = modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (sp.isLight) sp.surfaceSubtle else Color.Black.copy(alpha = 0.28f))
                    .border(0.75.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(999.dp))
                    .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClick)
                    .padding(horizontal = 8.dp, vertical = 3.5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                Text(
                    text = label,
                    color = accent,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 三套播放页主题统一「歌手 · 专辑」纯文字交互行（无按钮框，全主题 100% 一致）：
 * - 统一展示 `歌手 ›  ·  专辑名 ›`（无专辑名时仅显示歌手名）；
 * - 点击歌手弹出同歌手快捷搜索弹窗，点击专辑名进入专辑详情页。
 */
@Composable
internal fun NowPlayingArtistAlbumText(
    song: Song?,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: () -> Unit,
    fontSize: TextUnit = 13.sp,
    emptyPlaceholder: String = "",
    modifier: Modifier = Modifier,
) {
    val sp = currentStagePalette
    val artists = song?.artists?.trim().orEmpty()
    val albumName = song?.albumName?.trim().orEmpty()
    val canOpenArtist = artists.isNotEmpty()
    val canOpenAlbum = albumName.isNotEmpty() && !song?.albumMid.isNullOrBlank()

    if (!canOpenArtist && albumName.isEmpty()) {
        if (emptyPlaceholder.isNotBlank()) {
            Text(
                text = emptyPlaceholder,
                color = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.62f),
                fontSize = fontSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = modifier,
            )
        }
        return
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (canOpenArtist) {
            Text(
                text = "$artists ›",
                color = if (sp.isLight) sp.inkSecondary else Color.White.copy(alpha = 0.86f),
                fontSize = fontSize,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(5.dp))
                    .tactileClickable(pressedScale = 0.96f, haptic = true) {
                        onOpenArtist(artists)
                    }
                    .padding(vertical = 1.dp),
            )
        }
        if (canOpenArtist && albumName.isNotEmpty()) {
            Text(
                text = "·",
                color = if (sp.isLight) sp.inkMuted.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.42f),
                fontSize = fontSize,
                maxLines = 1,
            )
        }
        if (albumName.isNotEmpty()) {
            Text(
                text = if (canOpenAlbum) "$albumName ›" else albumName,
                color = when {
                    sp.isLight -> if (canOpenAlbum) sp.inkMuted else sp.inkMuted.copy(alpha = 0.80f)
                    else -> Color.White.copy(alpha = if (canOpenAlbum) 0.68f else 0.56f)
                },
                fontSize = fontSize,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(5.dp))
                    .then(
                        if (canOpenAlbum) {
                            Modifier.tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onOpenAlbum)
                        } else {
                            Modifier
                        }
                    )
                    .padding(vertical = 1.dp),
            )
        }
    }
}

/**
 * 全端播放页主题统一「音质 + 音乐风格 + 当前生效 EQ + 声场路由」玻璃微标组：
 * - 「母带 / Hi-Res / FLAC」：点击切换音质；
 * - 「音乐风格」（如 流行 / 摇滚 / 重金属 / 国风）与「当前生效 EQ」（如 智能·摇滚现场 / EQ·车舱防闷 / EQ·原声）：
 *   通过 `LocalEqLiveBadgeFlow` 叶子节点局部订阅，切歌与调 EQ 零牵连外部播放页重组，点击直达调音快捷窗；
 * - 「声场路由」（如 SAF·2.0 / 原声直通）：点击弹全景声快捷窗。
 */
@Composable
internal fun NowPlayingQualityRouteBadges(
    quality: AudioQuality,
    decision: ResolvedSpatialDecision?,
    isBypassAudition: Boolean,
    onOpenQualityPicker: () -> Unit,
    onOpenSpatial: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLightBadge = currentAppThemeSpec.isLight
    val eqBadgeFlow = LocalEqLiveBadgeFlow.current
    val eqBadge = if (eqBadgeFlow != null) eqBadgeFlow.collectAsState().value else null
    val carPlayFlow = LocalCarPlaySourceStateFlow.current
    val carPlayBadge = if (carPlayFlow != null) carPlayFlow.collectAsState().value else null
    val onSwitchBackToQq = LocalSwitchBackToQqMusic.current
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (carPlayBadge != null && carPlayBadge.active) {
            ThemeTinyPill(
                label = carPlayBadge.sourceLabel.ifBlank { "CarPlay" },
                onClick = onOpenSpatial,
                tint = if (isLightBadge) Color(0xFF0284C7) else Color(0xFF38BDF8),
            )
            if (onSwitchBackToQq != null) {
                ThemeTinyPill(
                    label = "切回 QQ 音乐",
                    onClick = onSwitchBackToQq,
                    tint = if (isLightBadge) Color(0xFF047857) else Color(0xFF34D399),
                )
            }
        } else {
            ThemeTinyPill(
                label = quality.shortLabel,
                onClick = onOpenQualityPicker,
                tint = when {
                    quality.isSvip && isLightBadge -> Color(0xFFB45309)
                    quality.isSvip -> Color(0xFFFDE68A)
                    isLightBadge -> CarColors.TextPrimary
                    else -> Color.White.copy(alpha = 0.88f)
                },
            )
        }
        if ((carPlayBadge == null || !carPlayBadge.active) && eqBadge != null && eqBadge.genreShortLabel.isNotBlank()) {
            ThemeTinyPill(
                label = eqBadge.genreShortLabel,
                onClick = onOpenSpatial,
                tint = if (isLightBadge) Color(0xFF0369A1) else Color(0xFF7DD3FC),
            )
        }
        if (eqBadge != null && eqBadge.eqShortLabel.isNotBlank()) {
            val eqTint = when {
                eqBadge.isBypassAudition -> if (isLightBadge) Color(0xFFB45309) else Color(0xFFFCD34D)
                eqBadge.isAutoGenreApplied -> if (isLightBadge) Color(0xFF6D28D9) else Color(0xFFC4B5FD)
                eqBadge.isEqActive -> if (isLightBadge) Color(0xFF047857) else Color(0xFF6EE7B7)
                else -> if (isLightBadge) CarColors.TextMuted else Color.White.copy(alpha = 0.62f)
            }
            ThemeTinyPill(
                label = eqBadge.eqShortLabel,
                onClick = onOpenSpatial,
                tint = eqTint,
            )
        }
        NowPlayingAudioRoutePill(
            decision = decision,
            isBypassAudition = isBypassAudition,
            style = RoutePillStyle.SUBTLE_TAG,
            onClick = onOpenSpatial,
        )
    }
}

private val LyricFocusEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val LyricBoldTypeface: Typeface by lazy { Typeface.create(Typeface.SANS_SERIF, 800, false) }
private val LyricMediumTypeface: Typeface by lazy { Typeface.create(Typeface.SANS_SERIF, 500, false) }

private enum class LyricRowTier {
    CURRENT,
    BROWSING,
    NEAR,
    MID,
    FAR,
}

@Immutable
private data class LyricViewportStyle(
    val activeColorArgb: Int,
    val translationActiveColorArgb: Int,
    val activeFontSizePx: Float,
    val activeLineHeightPx: Float,
    val translationFontSizePx: Float,
    val translationLineHeightPx: Float,
    val inactiveBaseScale: Float,
    val enableDepthBlur: Boolean,
    val farBlurRadiusPx: Float,
    val rowHorizontalPaddingPx: Int,
)

private val lyricViewportConsumerSeq = AtomicInteger(1)

@Stable
private class LyricTransitionHolder(
    var fromAlpha: Float,
    var fromScale: Float,
    var fromBlurMix: Float,
    var toAlpha: Float,
    var toScale: Float,
    var toBlurMix: Float,
) {
    fun alphaAt(t: Float): Float = fromAlpha + (toAlpha - fromAlpha) * t
    fun scaleAt(t: Float): Float = fromScale + (toScale - fromScale) * t
    fun blurMixAt(t: Float): Float = fromBlurMix + (toBlurMix - fromBlurMix) * t
}

@Stable
private data class BlurredLyricEntry(
    val bitmap: Bitmap,
    val padPx: Int,
)

/**
 * 超低耗跨版本光学景深同步歌词视口（经典倾斜 / 苹果磨砂 / 海平沉浸 / 汽水极简统一共用）：
 * 1. 零整屏重组：不解包 `activeIndexState`，各行通过 `derivedStateOf` 收敛为 5 级离散 `LyricRowTier`，
 *    切句时仅状态变化的 2~5 行局部触发过渡，远景行（distance >= 3）0 重组、0 动画；
 * 2. 零动态重模糊：彻底弃用逐帧新建 `BlurEffect` 与 CPU 逐字 `BlurMaskFilter`，改为后台线程一次性生成
 *    `0.40×` 降采样单通道 Alpha 3-Pass 预模糊静态纹理（每行整首歌仅算 1 次，耗时 <0.3ms，LruCache 复用），
 *    切句动画仅在清晰层与静态预模糊层间做纯 GPU 透明度交叉淡变 + 左锚点矩阵缩放；
 * 3. 零 Subcomposition / 零离屏层：彻底移除每行内嵌的 `BoxWithConstraints`，透明度下沉至 Canvas Paint
 *    绘制，0 离屏 saveLayer、0 绘制期对象分配，动画收敛至 235ms 显著压低切句 CPU 与活跃帧数。
 */
@Composable
internal fun ThemeLyricsViewport(
    lyrics: List<LyricLine>,
    lyricIndexFlow: StateFlow<Int>,
    onSeekToLine: (Long) -> Unit,
    activeColor: Color = currentStagePalette.inkPrimary,
    inactiveColor: Color = currentStagePalette.lyricInactive,
    translationActiveColor: Color = currentStagePalette.lyricTransActive,
    translationInactiveColor: Color = currentStagePalette.lyricTransInactive,
    activeFontSize: TextUnit = 30.sp,
    inactiveFontSize: TextUnit = 19.sp,
    activeLineHeight: TextUnit = 38.sp,
    inactiveLineHeight: TextUnit = 26.sp,
    itemSpacing: Dp = 20.dp,
    topPadding: Dp = 32.dp,
    bottomPadding: Dp = 110.dp,
    enableDepthBlur: Boolean = false,
    nearBlurRadius: Dp = 2.4.dp,
    farBlurRadius: Dp = 6.0.dp,
    emptyText: String = "纯音乐或暂无同步歌词",
    modifier: Modifier = Modifier,
) {
    val sp = currentStagePalette
    val carPlayFlow = LocalCarPlaySourceStateFlow.current
    val carPlayBadge = if (carPlayFlow != null) carPlayFlow.collectAsState().value else null
    val onSwitchBackToQq = LocalSwitchBackToQqMusic.current
    if (lyrics.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            if (carPlayBadge != null && carPlayBadge.active) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = buildString {
                            append("当前正由 ")
                            append(carPlayBadge.sourceLabel.ifBlank { "CarPlay" })
                            append(if (carPlayBadge.isPlaying) " 播放" else " 暂停")
                        },
                        color = sp.inkPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "无线 CarPlay 协议暂不推送实时歌词 · 方向盘与左侧播控已接管",
                        color = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.56f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (onSwitchBackToQq != null) {
                        ThemeTinyPill(
                            label = "切回 QQ 音乐",
                            onClick = onSwitchBackToQq,
                            tint = if (sp.isLight) Color(0xFF047857) else Color(0xFF34D399),
                        )
                    }
                }
            } else {
                Text(
                    text = emptyText,
                    color = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.46f),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        return
    }

    val context = LocalContext.current
    val density = LocalDensity.current
    val visualActive = LocalPlaybackVisualActive.current
    val activeIndexState = if (visualActive) {
        lyricIndexFlow.collectAsState()
    } else {
        remember { mutableIntStateOf(lyricIndexFlow.value) }
    }
    val listState = rememberLazyListState()
    val userBrowsingState = remember { mutableStateOf(false) }
    val viewportWidthPxState = remember { mutableIntStateOf(0) }
    val lastScrolledTargetState = remember(lyrics) { mutableIntStateOf(-1) }

    // 每个歌词视口实例分配唯一消费令牌，并受全站视觉活跃状态门控，杜绝多实例互踩与后台 250ms 唤醒
    val consumerId = remember { "theme_lyrics_viewport_${lyricViewportConsumerSeq.getAndIncrement()}" }
    val shouldHighPrecision = visualActive && lyrics.isNotEmpty()
    DisposableEffect(context, consumerId, shouldHighPrecision) {
        val engine = (context.applicationContext as? CarMusicApp)?.playbackEngine
        engine?.setLyricTickerHighPrecision(shouldHighPrecision, consumerId)
        onDispose {
            engine?.setLyricTickerHighPrecision(false, consumerId)
        }
    }

    val inactiveBaseScale = remember(activeFontSize, inactiveFontSize) {
        if (activeFontSize.value > 0f && inactiveFontSize.value > 0f) {
            (inactiveFontSize.value / activeFontSize.value).coerceIn(0.72f, 0.88f)
        } else {
            0.78f
        }
    }
    val effectiveSpacing = remember(itemSpacing) { (itemSpacing * 0.82f).coerceAtLeast(10.dp) }
    val translationFontSize = remember(activeFontSize) {
        (activeFontSize.value * 0.48f).coerceIn(13f, 16.5f).sp
    }
    val translationLineHeight = remember(translationFontSize) {
        (translationFontSize.value * 1.38f).sp
    }

    val style = remember(
        density,
        activeColor,
        translationActiveColor,
        activeFontSize,
        activeLineHeight,
        translationFontSize,
        translationLineHeight,
        inactiveBaseScale,
        enableDepthBlur,
        farBlurRadius,
    ) {
        with(density) {
            LyricViewportStyle(
                activeColorArgb = activeColor.toArgb(),
                translationActiveColorArgb = translationActiveColor.toArgb(),
                activeFontSizePx = activeFontSize.toPx(),
                activeLineHeightPx = activeLineHeight.toPx(),
                translationFontSizePx = translationFontSize.toPx(),
                translationLineHeightPx = translationLineHeight.toPx(),
                inactiveBaseScale = inactiveBaseScale,
                enableDepthBlur = enableDepthBlur,
                farBlurRadiusPx = farBlurRadius.toPx().coerceIn(4f, 18f),
                rowHorizontalPaddingPx = 8.dp.roundToPx(),
            )
        }
    }

    // 每首歌独立静态模糊图 HARDWARE 纹理 LRU 缓存（64 项上限 ≈ 6MB 显存，覆盖整首常规歌词全部行，滚唱全程 0 CPU 重模糊与 0 纹理上传）
    val blurCache = remember(
        lyrics,
        style.enableDepthBlur,
        style.activeFontSizePx,
        style.farBlurRadiusPx,
        style.activeColorArgb,
        style.translationActiveColorArgb,
    ) {
        if (style.enableDepthBlur) LruCache<Long, BlurredLyricEntry>(64) else null
    }

    // 仅在用户手指真实拖动浏览时临时拉清；自动跟唱滚动期间恒为 false，彻底杜绝切句闪烁
    val isUserDragged by listState.interactionSource.collectIsDraggedAsState()

    LaunchedEffect(lyrics) {
        userBrowsingState.value = false
        val initIdx = activeIndexState.value
        val initTarget = if (initIdx >= 0 && initIdx < lyrics.size) (initIdx - 2).coerceAtLeast(0) else 0
        lastScrolledTargetState.intValue = initTarget
        listState.scrollToItem(initTarget)
    }

    LaunchedEffect(isUserDragged) {
        if (isUserDragged) {
            userBrowsingState.value = true
            lastScrolledTargetState.intValue = -1
        } else if (userBrowsingState.value) {
            snapshotFlow { listState.isScrollInProgress }.first { !it }
            delay(1100L)
            userBrowsingState.value = false
        }
    }

    LaunchedEffect(lyrics) {
        snapshotFlow { activeIndexState.value to userBrowsingState.value }
            .collect { (idx, browsing) ->
                if (!browsing && idx >= 0 && idx < lyrics.size) {
                    val target = (idx - 2).coerceAtLeast(0)
                    if (target != lastScrolledTargetState.intValue) {
                        lastScrolledTargetState.intValue = target
                        if (listState.firstVisibleItemIndex != target || listState.firstVisibleItemScrollOffset != 0) {
                            listState.animateScrollToItem(target)
                        }
                    }
                }
            }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(effectiveSpacing),
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                if (size.width > 0 && size.width != viewportWidthPxState.intValue) {
                    viewportWidthPxState.intValue = size.width
                }
            },
    ) {
        itemsIndexed(
            items = lyrics,
            key = { idx, line -> "${idx}_${line.timeMs}" },
            contentType = { _, _ -> "theme_lyric_line" },
        ) { index, line ->
            ThemeLyricRow(
                index = index,
                line = line,
                activeIndexState = activeIndexState,
                userBrowsingState = userBrowsingState,
                viewportWidthPxState = viewportWidthPxState,
                style = style,
                blurCache = blurCache,
                onClickLine = {
                    userBrowsingState.value = false
                    lastScrolledTargetState.intValue = -1
                    onSeekToLine(line.timeMs)
                },
            )
        }
    }
}

private fun targetAlphaFor(tier: LyricRowTier): Float = when (tier) {
    LyricRowTier.CURRENT -> 1.00f
    LyricRowTier.BROWSING -> 0.72f
    LyricRowTier.NEAR -> 0.56f
    LyricRowTier.MID -> 0.34f
    LyricRowTier.FAR -> 0.18f
}

private fun targetScaleFor(tier: LyricRowTier, inactiveBaseScale: Float): Float = when (tier) {
    LyricRowTier.CURRENT -> 1.00f
    LyricRowTier.BROWSING -> (inactiveBaseScale + 0.06f).coerceAtMost(0.94f)
    LyricRowTier.NEAR -> inactiveBaseScale
    LyricRowTier.MID -> (inactiveBaseScale * 0.97f).coerceAtLeast(0.68f)
    LyricRowTier.FAR -> (inactiveBaseScale * 0.94f).coerceAtLeast(0.66f)
}

private fun targetBlurMixFor(tier: LyricRowTier, enableDepthBlur: Boolean): Float {
    if (!enableDepthBlur) return 0f
    return when (tier) {
        LyricRowTier.CURRENT, LyricRowTier.BROWSING -> 0.00f
        LyricRowTier.NEAR -> 0.62f
        LyricRowTier.MID -> 0.92f
        LyricRowTier.FAR -> 1.00f
    }
}

@Composable
private fun ThemeLyricRow(
    index: Int,
    line: LyricLine,
    activeIndexState: State<Int>,
    userBrowsingState: State<Boolean>,
    viewportWidthPxState: State<Int>,
    style: LyricViewportStyle,
    blurCache: LruCache<Long, BlurredLyricEntry>?,
    onClickLine: () -> Unit,
) {
    val tier by remember(index, activeIndexState, userBrowsingState) {
        derivedStateOf {
            val active = activeIndexState.value
            when {
                index == active -> LyricRowTier.CURRENT
                userBrowsingState.value -> LyricRowTier.BROWSING
                else -> {
                    val distance = if (active >= 0) kotlin.math.abs(index - active) else index
                    when {
                        distance == 0 -> LyricRowTier.CURRENT
                        distance == 1 -> LyricRowTier.NEAR
                        distance == 2 -> LyricRowTier.MID
                        else -> LyricRowTier.FAR
                    }
                }
            }
        }
    }

    val targetAlpha = targetAlphaFor(tier)
    val targetScale = targetScaleFor(tier, style.inactiveBaseScale)
    val targetBlurMix = targetBlurMixFor(tier, style.enableDepthBlur)

    // 单行仅持 1 个 Animatable + 0 分配插值容器；滚入新行直接处于稳态（0 动画），切句可随时中断接续
    val transition = remember {
        LyricTransitionHolder(
            fromAlpha = targetAlpha,
            fromScale = targetScale,
            fromBlurMix = targetBlurMix,
            toAlpha = targetAlpha,
            toScale = targetScale,
            toBlurMix = targetBlurMix,
        )
    }
    val animProgress = remember { Animatable(1f) }

    LaunchedEffect(targetAlpha, targetScale, targetBlurMix) {
        if (kotlin.math.abs(transition.toAlpha - targetAlpha) > 0.001f ||
            kotlin.math.abs(transition.toScale - targetScale) > 0.001f ||
            kotlin.math.abs(transition.toBlurMix - targetBlurMix) > 0.001f
        ) {
            val curT = animProgress.value.coerceIn(0f, 1f)
            transition.fromAlpha = transition.alphaAt(curT)
            transition.fromScale = transition.scaleAt(curT)
            transition.fromBlurMix = transition.blurMixAt(curT)
            transition.toAlpha = targetAlpha
            transition.toScale = targetScale
            transition.toBlurMix = targetBlurMix
            val duration = if (tier == LyricRowTier.BROWSING) 170 else 235
            animProgress.snapTo(0f)
            animProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = duration, easing = LyricFocusEasing),
            )
        }
    }

    val availWidthPx = (viewportWidthPxState.value - style.rowHorizontalPaddingPx).coerceAtLeast(0)
    val needBlurLayer = style.enableDepthBlur && (targetBlurMix > 0.01f || transition.fromBlurMix > 0.01f)

    // 仅缩放矩阵在 graphicsLayer 中读取，alpha 下沉至内部 Canvas Paint，彻底消灭离屏 saveLayer 与 RenderEffect
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = transition.scaleAt(animProgress.value)
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0f, 0.5f)
                clip = false
            }
            .tactileClickable(pressedScale = 0.99f, onClick = onClickLine)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CachedBlurLyricCanvas(
            cacheKey = packLyricBlurKey(index, availWidthPx, isTranslation = false),
            text = line.text,
            availWidthPx = availWidthPx,
            colorArgb = style.activeColorArgb,
            fontSizePx = style.activeFontSizePx,
            lineHeightPx = style.activeLineHeightPx,
            typeface = LyricBoldTypeface,
            letterSpacingEm = -0.02f,
            farBlurRadiusPx = style.farBlurRadiusPx,
            needBlurLayer = needBlurLayer,
            blurCache = blurCache,
            transition = transition,
            animProgress = animProgress,
        )
        if (line.translation.isNotBlank()) {
            CachedBlurLyricCanvas(
                cacheKey = packLyricBlurKey(index, availWidthPx, isTranslation = true),
                text = line.translation,
                availWidthPx = availWidthPx,
                colorArgb = style.translationActiveColorArgb,
                fontSizePx = style.translationFontSizePx,
                lineHeightPx = style.translationLineHeightPx,
                typeface = LyricMediumTypeface,
                letterSpacingEm = 0f,
                farBlurRadiusPx = style.farBlurRadiusPx,
                needBlurLayer = needBlurLayer,
                blurCache = blurCache,
                transition = transition,
                animProgress = animProgress,
            )
        }
    }
}

private fun packLyricBlurKey(index: Int, availWidthPx: Int, isTranslation: Boolean): Long =
    ((index.toLong() and 0xFFFFFL) shl 21) or
        ((availWidthPx.toLong() and 0xFFFFFL) shl 1) or
        (if (isTranslation) 1L else 0L)

private fun buildLyricStaticLayout(
    text: String,
    availWidthPx: Int,
    colorArgb: Int,
    fontSizePx: Float,
    lineHeightPx: Float,
    typeface: Typeface,
    letterSpacingEm: Float,
): Pair<TextPaint, StaticLayout> {
    val tp = TextPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.SUBPIXEL_TEXT_FLAG).apply {
        color = colorArgb
        textSize = fontSizePx
        letterSpacing = letterSpacingEm
        this.typeface = typeface
    }
    val fm = tp.fontMetrics
    val naturalLineH = (fm.descent - fm.ascent).coerceAtLeast(1f)
    val extraSpacing = (lineHeightPx - naturalLineH).coerceAtLeast(0f)
    val layout = StaticLayout.Builder
        .obtain(text, 0, text.length, tp, availWidthPx)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setLineSpacing(extraSpacing, 1.0f)
        .setIncludePad(false)
        .build()
    return Pair(tp, layout)
}

/**
 * 零动态模糊重算的双层交叉淡变歌词行画布：
 * - 清晰层直接硬件绘制缓存的 `StaticLayout`；
 * - 模糊层由后台线程按 `0.40×` 降采样 + 单通道 Alpha 3-Pass 分离式高斯近似一次性预渲染并写入 LRU 缓存；
 * - 绘制期仅按 `animProgress` 实时调节两个复用 Paint 的 alpha（0 对象分配、0 模糊重算、0 离屏 FBO）。
 */
@Composable
private fun CachedBlurLyricCanvas(
    cacheKey: Long,
    text: String,
    availWidthPx: Int,
    colorArgb: Int,
    fontSizePx: Float,
    lineHeightPx: Float,
    typeface: Typeface,
    letterSpacingEm: Float,
    farBlurRadiusPx: Float,
    needBlurLayer: Boolean,
    blurCache: LruCache<Long, BlurredLyricEntry>?,
    transition: LyricTransitionHolder,
    animProgress: Animatable<Float, *>,
) {
    if (text.isEmpty()) return
    val density = LocalDensity.current
    if (availWidthPx <= 0) {
        Spacer(Modifier.fillMaxWidth().height(with(density) { lineHeightPx.toDp() }))
        return
    }

    val sharpHolder = remember(text, availWidthPx, fontSizePx, lineHeightPx, typeface, letterSpacingEm, colorArgb) {
        buildLyricStaticLayout(
            text = text,
            availWidthPx = availWidthPx,
            colorArgb = colorArgb,
            fontSizePx = fontSizePx,
            lineHeightPx = lineHeightPx,
            typeface = typeface,
            letterSpacingEm = letterSpacingEm,
        )
    }
    val sharpPaint = sharpHolder.first
    val sharpLayout = sharpHolder.second
    val layoutHeightPx = sharpLayout.height.coerceAtLeast(1)
    val baseAlpha = (colorArgb ushr 24) and 0xFF
    val heightDp = with(density) { layoutHeightPx.toDp() }

    val cachedNow = remember(cacheKey, blurCache) { blurCache?.get(cacheKey) }
    var blurredEntry by remember(cacheKey, blurCache) { mutableStateOf(cachedNow) }

    LaunchedEffect(cacheKey, blurCache, needBlurLayer) {
        if (!needBlurLayer || blurCache == null) return@LaunchedEffect
        val hit = blurCache.get(cacheKey)
        if (hit != null) {
            if (blurredEntry !== hit) blurredEntry = hit
            return@LaunchedEffect
        }
        val generated = withContext(Dispatchers.Default) {
            renderPreBlurredLyricBitmap(
                text = text,
                availWidthPx = availWidthPx,
                layoutHeightPx = layoutHeightPx,
                colorArgb = colorArgb,
                fontSizePx = fontSizePx,
                lineHeightPx = lineHeightPx,
                typeface = typeface,
                letterSpacingEm = letterSpacingEm,
                sigmaPx = farBlurRadiusPx,
            )
        }
        if (generated != null) {
            blurCache.put(cacheKey, generated)
            blurredEntry = generated
        }
    }

    val bitmapPaint = remember {
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG)
    }
    val dstRect = remember { RectF() }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp),
    ) {
        val t = animProgress.value.coerceIn(0f, 1f)
        val overallAlpha = transition.alphaAt(t).coerceIn(0f, 1f)
        if (overallAlpha <= 0.004f) return@Canvas
        val blurMix = transition.blurMixAt(t).coerceIn(0f, 1f)
        val blurEntry = blurredEntry

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            if (blurEntry == null || blurMix <= 0.01f) {
                sharpPaint.alpha = (baseAlpha * overallAlpha).roundToInt().coerceIn(0, 255)
                sharpLayout.draw(native)
            } else if (blurMix >= 0.99f) {
                val pad = blurEntry.padPx.toFloat()
                dstRect.set(-pad, -pad, availWidthPx + pad, layoutHeightPx + pad)
                bitmapPaint.alpha = (255f * overallAlpha).roundToInt().coerceIn(0, 255)
                native.drawBitmap(blurEntry.bitmap, null, dstRect, bitmapPaint)
            } else {
                // 视觉能量守恒交叉淡变：清晰层平滑淡出，静态预模糊层同步淡入，过渡丝滑无发灰凹陷
                val sharpWeight = (1f - blurMix).pow(1.15f)
                val blurWeight = blurMix.pow(0.85f)
                val sAlpha = (baseAlpha * overallAlpha * sharpWeight).roundToInt().coerceIn(0, 255)
                if (sAlpha > 1) {
                    sharpPaint.alpha = sAlpha
                    sharpLayout.draw(native)
                }
                val bAlpha = (255f * overallAlpha * blurWeight).roundToInt().coerceIn(0, 255)
                if (bAlpha > 1) {
                    val pad = blurEntry.padPx.toFloat()
                    dstRect.set(-pad, -pad, availWidthPx + pad, layoutHeightPx + pad)
                    bitmapPaint.alpha = bAlpha
                    native.drawBitmap(blurEntry.bitmap, null, dstRect, bitmapPaint)
                }
            }
        }
    }
}

/**
 * 后台线程一次性生成 `0.40×` 降采样单通道 Alpha 预模糊歌词小图：
 * - RGB 恒锁目标色，仅对单通道 Alpha 做 3-Pass 分离式滑动窗口高斯近似（杜绝边缘发黑、跨芯片 100% 一致）；
 * - 按 `actualScaleX/Y` 亚像素校准，放大绘制回屏幕与清晰 `StaticLayout` 0.00px 严丝合缝重合。
 */
private fun renderPreBlurredLyricBitmap(
    text: String,
    availWidthPx: Int,
    layoutHeightPx: Int,
    colorArgb: Int,
    fontSizePx: Float,
    lineHeightPx: Float,
    typeface: Typeface,
    letterSpacingEm: Float,
    sigmaPx: Float,
): BlurredLyricEntry? {
    if (availWidthPx <= 0 || layoutHeightPx <= 0) return null
    val padPx = ceil(sigmaPx * 2.4f).toInt().coerceIn(8, 44)
    val fullW = availWidthPx + padPx * 2
    val fullH = layoutHeightPx + padPx * 2
    val scale = minOf(0.40f, 720f / fullW.toFloat(), 240f / fullH.toFloat()).coerceIn(0.18f, 0.44f)
    val bmpW = ceil(fullW * scale).toInt().coerceAtLeast(2)
    val bmpH = ceil(fullH * scale).toInt().coerceAtLeast(2)
    val actualScaleX = bmpW.toFloat() / fullW.toFloat()
    val actualScaleY = bmpH.toFloat() / fullH.toFloat()

    val bitmap = runCatching {
        Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
    }.getOrNull() ?: return null

    val (_, layout) = buildLyricStaticLayout(
        text = text,
        availWidthPx = availWidthPx,
        colorArgb = android.graphics.Color.WHITE,
        fontSizePx = fontSizePx,
        lineHeightPx = lineHeightPx,
        typeface = typeface,
        letterSpacingEm = letterSpacingEm,
    )

    val bmpCanvas = android.graphics.Canvas(bitmap)
    bmpCanvas.save()
    bmpCanvas.scale(actualScaleX, actualScaleY)
    bmpCanvas.translate(padPx.toFloat(), padPx.toFloat())
    layout.draw(bmpCanvas)
    bmpCanvas.restore()

    val count = bmpW * bmpH
    val pixels = IntArray(count)
    bitmap.getPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)
    val alphaBuf = IntArray(count) { i -> (pixels[i] ushr 24) and 0xFF }

    val sigmaScaled = sigmaPx * ((actualScaleX + actualScaleY) * 0.5f)
    val boxRadius = (sqrt(sigmaScaled * sigmaScaled + 0.25f) - 0.5f).roundToInt().coerceIn(1, 12)
    boxBlurAlpha3Pass(alphaBuf, bmpW, bmpH, boxRadius)

    val rgbMask = colorArgb and 0x00FFFFFF
    val baseAlpha = (colorArgb ushr 24) and 0xFF
    if (baseAlpha == 255) {
        for (i in 0 until count) {
            val a = alphaBuf[i]
            pixels[i] = if (a > 0) (a shl 24) or rgbMask else 0
        }
    } else {
        for (i in 0 until count) {
            val a = (alphaBuf[i] * baseAlpha + 127) / 255
            pixels[i] = if (a > 0) (a shl 24) or rgbMask else 0
        }
    }
    bitmap.setPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)
    // API 26+ 直接上传为 HARDWARE 不可变 GPU 显存纹理，消除每帧切句淡入淡出时的 CPU->GPU 纹理拷贝
    val gpuBitmap = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
        val hw = runCatching { bitmap.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
        if (hw != null) {
            bitmap.recycle()
            hw
        } else {
            bitmap.prepareToDraw()
            bitmap
        }
    } else {
        bitmap.prepareToDraw()
        bitmap
    }
    return BlurredLyricEntry(bitmap = gpuBitmap, padPx = padPx)
}

private fun boxBlurAlpha3Pass(alpha: IntArray, w: Int, h: Int, radius: Int) {
    if (radius <= 0 || w <= 1 || h <= 1) return
    val temp = IntArray(w * h)
    val div = radius * 2 + 1
    repeat(3) {
        for (y in 0 until h) {
            val rowOffset = y * w
            var sum = 0
            for (dx in -radius..radius) {
                sum += alpha[rowOffset + dx.coerceIn(0, w - 1)]
            }
            for (x in 0 until w) {
                temp[rowOffset + x] = (sum + radius) / div
                val removeX = (x - radius).coerceAtLeast(0)
                val addX = (x + radius + 1).coerceAtMost(w - 1)
                sum += alpha[rowOffset + addX] - alpha[rowOffset + removeX]
            }
        }
        for (x in 0 until w) {
            var sum = 0
            for (dy in -radius..radius) {
                sum += temp[dy.coerceIn(0, h - 1) * w + x]
            }
            for (y in 0 until h) {
                alpha[y * w + x] = (sum + radius) / div
                val removeY = (y - radius).coerceAtLeast(0)
                val addY = (y + radius + 1).coerceAtMost(h - 1)
                sum += temp[addY * w + x] - temp[removeY * w + x]
            }
        }
    }
}

/**
 * Apple Music / 海平沉浸风格超轻细轨进度滑块（独立订阅 progressFlow，零外部重组）：
 * - 支持剩余负时间（-2:24，Apple 风格）或总时长（03:59，海平风格）；
 * - 1:1 拖拽与点击直跳，纯 GPU Canvas 绘制。
 */
@Composable
internal fun SlimLineProgressScrubber(
    progressFlow: StateFlow<PlaybackProgressState>,
    fallbackDurationMs: Long,
    onSeek: (Long) -> Unit,
    showRemainingNegative: Boolean = false,
    showAlwaysThumb: Boolean = false,
    activeColor: Color = currentStagePalette.trackFill,
    trackColor: Color = if (currentStagePalette.isLight) currentStagePalette.trackBg else Color.White.copy(alpha = 0.24f),
    modifier: Modifier = Modifier,
) {
    val sp = currentStagePalette
    val timeColor = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.62f)
    val visualActive = LocalPlaybackVisualActive.current
    val prog = if (visualActive) progressFlow.collectAsState().value else remember { progressFlow.value }
    val totalMs = (prog.durationMs.takeIf { it > 0L } ?: fallbackDurationMs).coerceAtLeast(1L)
    val liveFraction = (prog.positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val haptic = LocalHapticFeedback.current

    val shownFraction = if (isDragging) dragFraction else liveFraction
    val shownPosMs = if (isDragging) (dragFraction * totalMs).toLong() else prog.positionMs
    val rightText = if (showRemainingNegative) {
        "-${formatMs((totalMs - shownPosMs).coerceAtLeast(0L))}"
    } else {
        formatMs(totalMs)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(totalMs) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSeek((frac * totalMs).toLong())
                    }
                }
                .pointerInput(totalMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            dragFraction = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val target = (dragFraction * totalMs).toLong()
                            isDragging = false
                            onSeek(target)
                        },
                        onDragCancel = { isDragging = false },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackH = if (isDragging) 6.dp.toPx() else 3.5.dp.toPx()
                val cy = size.height * 0.5f
                val cr = CornerRadius(trackH * 0.5f, trackH * 0.5f)
                val fillW = (size.width * shownFraction).coerceIn(0f, size.width)

                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(0f, cy - trackH * 0.5f),
                    size = Size(size.width, trackH),
                    cornerRadius = cr,
                )
                if (fillW > 0.5f) {
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(0f, cy - trackH * 0.5f),
                        size = Size(fillW, trackH),
                        cornerRadius = cr,
                    )
                }
                if (showAlwaysThumb || isDragging) {
                    val r = if (isDragging) 6.5.dp.toPx() else 5.dp.toPx()
                    val cx = fillW.coerceIn(r, (size.width - r).coerceAtLeast(r))
                    drawCircle(color = activeColor, radius = r, center = Offset(cx, cy))
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatMs(shownPosMs),
                style = CarType.TabularSmall.copy(color = timeColor, fontSize = 11.sp),
            )
            Text(
                text = rightText,
                style = CarType.TabularSmall.copy(color = timeColor, fontSize = 11.sp),
            )
        }
    }
}

/**
 * 沉浸主题右栏非歌词页签（播放队列 / 热评 / 相似歌曲）统一顶栏：
 * - 通透融入当前主题底色，提供清晰标题、副信息、刷新/返回歌词快捷胶囊。
 */
@Composable
private fun ThemeSubPaneHeader(
    title: String,
    subtitle: String = "",
    badgeText: String = "",
    onRefresh: (() -> Unit)? = null,
    onBackToLyrics: () -> Unit,
) {
    val sp = currentStagePalette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    color = sp.inkPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.35).sp,
                )
                if (badgeText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(CarColors.AccentSky.copy(alpha = if (sp.isLight) 0.14f else 0.22f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = badgeText,
                            color = if (sp.isLight) CarColors.AccentSky else Color(0xFFBAE6FD),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.56f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onRefresh != null) {
                ThemeTopIconCircle(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "刷新",
                    onClick = onRefresh,
                    bg = if (sp.isLight) sp.pillBg else Color.White.copy(alpha = 0.14f),
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (sp.isLight) sp.pillBg else Color.White.copy(alpha = 0.16f))
                    .border(0.75.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.20f), RoundedCornerShape(999.dp))
                    .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onBackToLyrics)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "返回歌词",
                    color = sp.inkPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

// ---- 主题 1：苹果磨砂（左方封面与播控一体控台常驻 + 右侧歌词/热评/队列/相似无缝原地切换） ----

@Composable
internal fun AppleFrostedStageContent(
    ui: CarUiState,
    activeTab: NowPlayingTab,
    onSelectTab: (NowPlayingTab) -> Unit,
    displayMode: NowPlayingDisplayMode,
    onSelectDisplayMode: (NowPlayingDisplayMode) -> Unit,
    playback: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgressState>,
    lyricIndexFlow: StateFlow<Int>,
    ambientColorState: State<Color>,
    preferredQuality: AudioQuality,
    lyricBlurEnabled: Boolean,
    isLiked: Boolean,
    favoriteSongMids: Set<String>,
    pullDownDismissModifier: Modifier,
    grabberWidth: Dp,
    grabberColor: Color,
    onClose: () -> Unit,
    onOpenThemePicker: () -> Unit,
    onOpenQualityPicker: () -> Unit,
    onOpenSpatial: () -> Unit,
    onOpenAlbum: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleSongFavorite: (Song) -> Unit,
    onAddSongToPlaylist: (Song) -> Unit,
    onRemoveQueueAt: (Int) -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onRefreshComments: () -> Unit,
    onPlaySimilarSong: (Int) -> Unit,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleRepeat: () -> Unit,
    isEmbeddedHome: Boolean = false,
    disableVerticalSwipeTrack: Boolean = false,
    leftRailClearance: Dp = 0.dp,
    onOpenHomeDrawer: (() -> Unit)? = null,
) {
    val song = playback.currentSong
    val allowVerticalSwipeTrack = isEmbeddedHome && !disableVerticalSwipeTrack && ui.verticalSwipeTrackEnabled
    val shownQuality = playback.activeQuality ?: preferredQuality
    val decision = playback.spatialDecision
    val spatialOn = !playback.isSpatialBypassAudition &&
        decision?.effectiveMode != SpatialSchemeMode.BYPASS &&
        (playback.activeSpatialLayout != SpatialLayout.OFF || playback.isNativeMultichannelSource)
    val spatialDotColor: Color? = when {
        playback.isSpatialBypassAudition -> CarColors.VipGold
        spatialOn -> CarColors.AccentGreen
        else -> null
    }
    val coverScale by animateFloatAsState(
        targetValue = if (playback.isPlaying) 1f else 0.94f,
        animationSpec = CarMotion.enterTween(300),
        label = "appleCoverScale",
    )
    val stageBgOverride = LocalStageBackgroundOverride.current
    val sp = currentStagePalette
    val appSpec = currentAppThemeSpec
    val appleDockBg = when {
        !sp.isLight -> Color.Black.copy(alpha = 0.30f)
        appSpec.isFrosted -> Color(0xEBFFFFFF)
        else -> Color(0xF5FFFFFF)
    }
    val appleWideDockBg = when {
        !sp.isLight -> Color.Black.copy(alpha = 0.34f)
        appSpec.isFrosted -> Color(0xEBFFFFFF)
        else -> Color(0xF5FFFFFF)
    }
    val appleDockBorder = if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.20f)
    val appleWideDockBorder = if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.22f)
    val applePlayCircleBg = if (sp.isLight) sp.playBtnBg else Color.White.copy(alpha = 0.22f)
    val applePlayCircleBorder = if (sp.isLight) Color.Transparent else Color.White.copy(alpha = 0.26f)
    val applePlayCircleFg = if (sp.isLight) sp.playBtnFg else Color.White

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
    ) {
        // Apple Music 柔和雾面灰调氛围底（异步后台烘焙 256×160 HARDWARE 双纹理淡入，0 主线程光栅化阻塞）
        CarStageBackdropLayer(
            darkStyle = StageBackdropStyle.APPLE_FROSTED_DARK,
            fallbackAmbientColor = ambientColorState.value,
            spec = appSpec,
            stageBgOverride = stageBgOverride,
            modifier = Modifier.fillMaxSize(),
        )
        val isVerticalWindow = maxWidth < 680.dp || maxWidth < maxHeight * 0.98f
        val switchDisplayMode: (NowPlayingDisplayMode) -> Unit = { target ->
            onSelectDisplayMode(target)
            if (activeTab != NowPlayingTab.PLAYING) {
                onSelectTab(NowPlayingTab.PLAYING)
            }
        }
        if (isVerticalWindow) {
            // 小窗口 / 手机竖屏专属 Apple 磨砂布局：支持「专辑模式（大封面为主）」与「歌词模式（全屏柔焦大歌词）」一键切换
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(LocalStageTopSafeInsets.current)
                    .padding(start = 18.dp + leftRailClearance, end = 18.dp, top = 6.dp, bottom = 6.dp),
            ) {
                // 极简顶部拉手条（嵌入汽水首页时隐藏下拉关闭条）
                if (!isEmbeddedHome) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .then(pullDownDismissModifier)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onClose,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(grabberWidth)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(grabberColor),
                        )
                    }

                    Spacer(Modifier.height(4.dp))
                } else {
                    Spacer(Modifier.height(6.dp))
                }

                // 顶栏：左收起(或嵌入首页时为探索音乐入口) | 中「专辑 / 歌词」切换胶囊 | 右切皮肤
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(pullDownDismissModifier),
                ) {
                    if (isEmbeddedHome && onOpenHomeDrawer != null) {
                        EmbeddedHomeExplorePill(
                            isRadioMode = playback.isRadioMode,
                            compact = true,
                            onClick = onOpenHomeDrawer,
                            modifier = Modifier.align(Alignment.CenterStart),
                        )
                    } else if (!isEmbeddedHome) {
                        ThemeTopIconCircle(
                            icon = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "收起全屏",
                            onClick = onClose,
                        )
                    }
                    NowPlayingDisplayModeSwitch(
                        mode = displayMode,
                        onSelect = switchDisplayMode,
                        compact = true,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    ThemeTopIconCircle(
                        icon = Icons.Rounded.Palette,
                        contentDescription = "切换播放页皮肤",
                        onClick = onOpenThemePicker,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }

                Spacer(Modifier.height(8.dp))

                // 顶部紧凑曲目头卡（供歌词页与队列/热评/相似子页签复用；点击小封面可滑回专辑页）
                val compactTrackHeader: @Composable () -> Unit = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(pullDownDismissModifier),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .graphicsLayer {
                                    scaleX = coverScale
                                    scaleY = coverScale
                                    shadowElevation = 18f
                                    shape = RoundedCornerShape(12.dp)
                                    clip = true
                                }
                                .background(if (sp.isLight) Color(0xFFEDF1F7) else Color.Black.copy(alpha = 0.28f))
                                .border(0.75.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                                .tactileClickable(pressedScale = 0.94f, haptic = true) {
                                    switchDisplayMode(NowPlayingDisplayMode.ALBUM)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            val cover = song?.coverUrl.orEmpty()
                            if (cover.isNotBlank()) {
                                CarCoverImage(
                                    url = cover,
                                    decodeSizeDp = 96.dp,
                                    contentDescription = song?.title,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(Icons.Rounded.Album, contentDescription = null, tint = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.35f), modifier = Modifier.size(26.dp))
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = song?.title ?: "未选择歌曲",
                                color = sp.inkPrimary,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            NowPlayingArtistAlbumText(
                                song = song,
                                onOpenArtist = onOpenArtist,
                                onOpenAlbum = onOpenAlbum,
                                fontSize = 12.sp,
                                emptyPlaceholder = "轻触挑选好歌",
                            )
                            NowPlayingQualityRouteBadges(
                                quality = shownQuality,
                                decision = decision,
                                isBypassAudition = playback.isSpatialBypassAudition,
                                onOpenQualityPicker = onOpenQualityPicker,
                                onOpenSpatial = onOpenSpatial,
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ThemeTopIconCircle(
                                icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = "喜欢",
                                tint = if (isLiked) Color(0xFFFB7185) else sp.inkPrimary,
                                onClick = onToggleFavorite,
                            )
                            ThemeTopIconCircle(Icons.AutoMirrored.Rounded.PlaylistAdd, "加入歌单", onAddToPlaylist)
                        }
                    }
                }

                if (activeTab != NowPlayingTab.PLAYING) {
                    compactTrackHeader()
                    Spacer(Modifier.height(8.dp))
                }

                // 中央全宽内容舞台（专辑 / 歌词 / 评论 / 队列 / 相似平滑淡切，不干扰全屏下拉返回手势）
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    AnimatedContent(
                        targetState = activeTab to displayMode,
                        transitionSpec = {
                            fadeIn(CarMotion.enterTween(180)) togetherWith fadeOut(CarMotion.exitTween(110))
                        },
                        label = "appleFrostedCompactTab",
                        modifier = Modifier.fillMaxSize(),
                    ) { (tab, mode) ->
                        when (tab) {
                            NowPlayingTab.PLAYING -> if (mode == NowPlayingDisplayMode.ALBUM) {
                                // 1/3 小屏 & 手机竖屏「苹果磨砂 · 专辑页」：纯享超大圆角封面主角（支持上滑下一首 / 下拉上一首）
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AlbumVerticalSwipeContainer(
                                        enabled = allowVerticalSwipeTrack,
                                        hasQueue = playback.queue.isNotEmpty(),
                                        onPrev = onPrev,
                                        onNext = onNext,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .then(pullDownDismissModifier),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxHeight(0.92f)
                                                .widthIn(max = 316.dp)
                                                .aspectRatio(1f)
                                                .graphicsLayer {
                                                    scaleX = coverScale
                                                    scaleY = coverScale
                                                    shadowElevation = 28f
                                                    shape = RoundedCornerShape(20.dp)
                                                    clip = true
                                                }
                                                .background(if (sp.isLight) Color(0xFFEDF1F7) else Color.Black.copy(alpha = 0.28f))
                                                .border(0.75.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            val cover = song?.coverUrl.orEmpty()
                                            if (cover.isNotBlank()) {
                                                CarCoverImage(
                                                    url = cover,
                                                    decodeSizeDp = 320.dp,
                                                    contentDescription = song?.title,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            } else {
                                                Icon(Icons.Rounded.Album, contentDescription = null, tint = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.32f), modifier = Modifier.size(72.dp))
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Text(
                                                text = song?.title ?: "未选择歌曲",
                                                color = sp.inkPrimary,
                                                fontSize = 19.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            NowPlayingArtistAlbumText(
                                                song = song,
                                                onOpenArtist = onOpenArtist,
                                                onOpenAlbum = onOpenAlbum,
                                                fontSize = 12.5.sp,
                                                emptyPlaceholder = "轻触挑选好歌",
                                            )
                                            NowPlayingQualityRouteBadges(
                                                quality = shownQuality,
                                                decision = decision,
                                                isBypassAudition = playback.isSpatialBypassAudition,
                                                onOpenQualityPicker = onOpenQualityPicker,
                                                onOpenSpatial = onOpenSpatial,
                                            )
                                        }
                                        ThemeTopIconCircle(
                                            icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            contentDescription = "喜欢",
                                            tint = if (isLiked) Color(0xFFFB7185) else sp.inkPrimary,
                                            onClick = onToggleFavorite,
                                        )
                                        ThemeTopIconCircle(Icons.AutoMirrored.Rounded.PlaylistAdd, "加入歌单", onAddToPlaylist)
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    compactTrackHeader()
                                    ThemeLyricsViewport(
                                        lyrics = playback.lyrics,
                                        lyricIndexFlow = lyricIndexFlow,
                                        onSeekToLine = onSeek,
                                        activeColor = sp.inkPrimary,
                                        inactiveColor = if (sp.isLight) sp.lyricInactive else Color.White.copy(alpha = 0.42f),
                                        activeFontSize = 24.sp,
                                        inactiveFontSize = 17.sp,
                                        activeLineHeight = 32.sp,
                                        inactiveLineHeight = 24.sp,
                                        itemSpacing = 16.dp,
                                        topPadding = 12.dp,
                                        bottomPadding = 44.dp,
                                        enableDepthBlur = lyricBlurEnabled,
                                        nearBlurRadius = 2.0.dp,
                                        farBlurRadius = 4.8.dp,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth(),
                                    )
                                }
                            }

                            NowPlayingTab.QUEUE -> {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    ThemeSubPaneHeader(
                                        title = "待播清单",
                                        subtitle = "共 ${playback.queue.size} 首",
                                        onBackToLyrics = { onSelectTab(NowPlayingTab.PLAYING) },
                                    )
                                    Box(modifier = Modifier.weight(1f)) {
                                        QueuePanel(
                                            playback = playback,
                                            favoriteSongMids = favoriteSongMids,
                                            onSelectIndex = onSelectQueueIndex,
                                            onToggleFavorite = onToggleSongFavorite,
                                            onAddToPlaylist = onAddSongToPlaylist,
                                            onRemoveAt = onRemoveQueueAt,
                                            onClose = { onSelectTab(NowPlayingTab.PLAYING) },
                                            showHeader = false,
                                            contentPadding = 0.dp,
                                            bottomPadding = 12.dp,
                                        )
                                    }
                                }
                            }

                            NowPlayingTab.COMMENTS -> {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    ThemeSubPaneHeader(
                                        title = "歌曲热评",
                                        subtitle = song?.title.orEmpty(),
                                        onRefresh = onRefreshComments,
                                        onBackToLyrics = { onSelectTab(NowPlayingTab.PLAYING) },
                                    )
                                    Box(modifier = Modifier.weight(1f)) {
                                        StageCommentsPane(
                                            comments = ui.songComments,
                                            isLoading = ui.isLoadingComments,
                                            error = ui.commentsError,
                                            onRefresh = onRefreshComments,
                                            horizontalPadding = 0.dp,
                                            bottomPadding = 12.dp,
                                        )
                                    }
                                }
                            }

                            NowPlayingTab.SIMILAR -> {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    ThemeSubPaneHeader(
                                        title = "相似歌曲",
                                        subtitle = if (ui.similarSongs.isNotEmpty()) "${ui.similarSongs.size} 首同风格推荐" else song?.title.orEmpty(),
                                        onBackToLyrics = { onSelectTab(NowPlayingTab.PLAYING) },
                                    )
                                    Box(modifier = Modifier.weight(1f)) {
                                        StageSimilarSongsPane(
                                            songs = ui.similarSongs,
                                            isLoading = ui.isLoadingSimilarSongs,
                                            error = ui.similarSongsError,
                                            currentSongMid = song?.mid,
                                            isPlaying = playback.isPlaying,
                                            favoriteSongMids = favoriteSongMids,
                                            onPlaySong = onPlaySimilarSong,
                                            onToggleFavorite = onToggleSongFavorite,
                                            onAddToPlaylist = onAddSongToPlaylist,
                                            horizontalPadding = 0.dp,
                                            bottomPadding = 12.dp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // 底部：Apple 负剩余时间细进度条 + 5 键居中大触控播控 + 居中 4 键切换胶囊
                SlimLineProgressScrubber(
                    progressFlow = progressFlow,
                    fallbackDurationMs = playback.durationMs,
                    onSeek = onSeek,
                    showRemainingNegative = true,
                    showAlwaysThumb = false,
                )

                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val repeatIcon = when (playback.repeatMode) {
                        RepeatMode.LIST -> Icons.Rounded.Repeat
                        RepeatMode.SINGLE -> Icons.Rounded.RepeatOne
                        RepeatMode.SHUFFLE -> Icons.Rounded.Shuffle
                    }
                    Icon(
                        imageVector = repeatIcon,
                        contentDescription = playback.repeatMode.label,
                        tint = if (playback.repeatMode != RepeatMode.LIST) {
                            if (sp.isLight) CarColors.AccentGreen else Color.White
                        } else {
                            if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.60f)
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onCycleRepeat)
                            .padding(9.dp),
                    )
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "上一首",
                        tint = sp.inkPrimary,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onPrev)
                            .padding(8.dp),
                    )
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(applePlayCircleBg)
                            .border(0.75.dp, applePlayCircleBorder, CircleShape)
                            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onTogglePlay),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (playback.isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.2.dp, color = applePlayCircleFg)
                        } else {
                            Icon(
                                imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "播放/暂停",
                                tint = applePlayCircleFg,
                                modifier = Modifier.size(31.dp),
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "下一首",
                        tint = sp.inkPrimary,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onNext)
                            .padding(8.dp),
                    )
                    val queueActive = activeTab == NowPlayingTab.QUEUE
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (queueActive) (if (sp.isLight) sp.pillBgStrong else Color.White.copy(alpha = 0.24f)) else Color.Transparent)
                            .tactileClickable(pressedScale = 0.88f, haptic = true) {
                                onSelectTab(if (queueActive) NowPlayingTab.PLAYING else NowPlayingTab.QUEUE)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = "播放列表",
                            tint = if (queueActive) sp.inkPrimary else (if (sp.isLight) sp.inkSecondary else Color.White.copy(alpha = 0.84f)),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Row(
                        modifier = Modifier
                            .height(PlayerChromeTokens.SideRailWidth)
                            .clip(RoundedCornerShape(999.dp))
                            .background(appleDockBg)
                            .border(0.75.dp, appleDockBorder, RoundedCornerShape(999.dp))
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppleDockTabButton(
                            icon = Icons.Rounded.FormatQuote,
                            contentDescription = "同步歌词",
                            selected = activeTab == NowPlayingTab.PLAYING,
                            onClick = { onSelectTab(NowPlayingTab.PLAYING) },
                        )
                        AppleDockTabButton(
                            icon = Icons.Rounded.SurroundSound,
                            contentDescription = "全景声",
                            selected = false,
                            statusDotColor = spatialDotColor,
                            onClick = onOpenSpatial,
                        )
                        AppleDockTabButton(
                            icon = Icons.Rounded.ChatBubbleOutline,
                            contentDescription = "热评",
                            selected = activeTab == NowPlayingTab.COMMENTS,
                            onClick = { onSelectTab(if (activeTab == NowPlayingTab.COMMENTS) NowPlayingTab.PLAYING else NowPlayingTab.COMMENTS) },
                        )
                        AppleDockTabButton(
                            icon = Icons.Rounded.AutoAwesome,
                            contentDescription = "相似歌曲",
                            selected = activeTab == NowPlayingTab.SIMILAR,
                            onClick = { onSelectTab(if (activeTab == NowPlayingTab.SIMILAR) NowPlayingTab.PLAYING else NowPlayingTab.SIMILAR) },
                        )
                    }
                }
            }
        } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(LocalStageTopSafeInsets.current)
                .padding(start = 42.dp + leftRailClearance, end = 42.dp, top = 10.dp, bottom = 10.dp),
        ) {
            // 顶部：严格 36dp 水平仪表线（非嵌入首页时显示收起与下拉把手；右上恒驻切换皮肤）
            val appleExpandedTop = isEmbeddedHome && LocalEmbeddedHomeNavConfig.current.expandTopMenu
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (appleExpandedTop) 42.dp else PlayerChromeTokens.TopControlHeight)
                    .then(pullDownDismissModifier),
            ) {
                if (!isEmbeddedHome) {
                    ThemeTopIconCircle(
                        icon = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "收起全屏",
                        onClick = onClose,
                        modifier = Modifier.align(Alignment.CenterStart),
                    )

                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .height(22.dp)
                            .width(120.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onClose,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(grabberWidth)
                                .height(4.5.dp)
                                .clip(CircleShape)
                                .background(grabberColor),
                        )
                    }
                } else if (onOpenHomeDrawer != null) {
                    EmbeddedHomeExplorePill(
                        isRadioMode = playback.isRadioMode,
                        compact = false,
                        onClick = onOpenHomeDrawer,
                        modifier = Modifier.align(Alignment.CenterStart),
                    )
                }

                Row(
                    modifier = Modifier.align(Alignment.CenterEnd),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 横屏大屏已常驻「左大封面 + 右全歌词」双栏，不再提供多余的纯歌词模式切换
                    ThemeTopIconCircle(Icons.Rounded.Palette, "切换播放页皮肤", onOpenThemePicker)
                }
            }

            Spacer(Modifier.height(10.dp))

            // 苹果磨砂横屏核心双栏内容（供「专辑页」与非 PLAYING 子页签复用）
            val appleWideSplitContent: @Composable () -> Unit = {
                // 主体双栏（专辑模式）：左 42% 封面与全套播控始终常驻 | 右 58% 歌词 / 评论 / 队列 / 相似无缝切换
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                // 左栏：Apple Music 经典大正方形封面 + 歌名/红心 + 剩余负时间进度条 + 5 键播控
                Column(
                    modifier = Modifier
                        .weight(0.42f)
                        .fillMaxHeight()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    AlbumVerticalSwipeContainer(
                        enabled = allowVerticalSwipeTrack,
                        hasQueue = playback.queue.isNotEmpty(),
                        onPrev = onPrev,
                        onNext = onNext,
                        modifier = Modifier
                            .widthIn(max = 356.dp)
                            .fillMaxWidth(0.92f)
                            .aspectRatio(1f)
                            .then(pullDownDismissModifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = coverScale
                                    scaleY = coverScale
                                    shadowElevation = 30f
                                    shape = RoundedCornerShape(18.dp)
                                    clip = true
                                }
                                .background(if (sp.isLight) Color(0xFFEDF1F7) else Color.Black.copy(alpha = 0.25f))
                                .border(0.75.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            val cover = song?.coverUrl.orEmpty()
                            if (cover.isNotBlank()) {
                                CarCoverImage(
                                    url = cover,
                                    decodeSizeDp = 356.dp,
                                    contentDescription = song?.title,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(Icons.Rounded.Album, contentDescription = null, tint = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.3f), modifier = Modifier.size(84.dp))
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    // 封面下方信息区（宽度与封面严格对齐）
                    Column(
                        modifier = Modifier
                            .widthIn(max = 356.dp)
                            .fillMaxWidth(0.92f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = song?.title ?: "未选择歌曲",
                                    color = sp.inkPrimary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                NowPlayingArtistAlbumText(
                                    song = song,
                                    onOpenArtist = onOpenArtist,
                                    onOpenAlbum = onOpenAlbum,
                                    fontSize = 13.sp,
                                    emptyPlaceholder = "轻触挑选好歌",
                                )
                                NowPlayingQualityRouteBadges(
                                    quality = shownQuality,
                                    decision = decision,
                                    isBypassAudition = playback.isSpatialBypassAudition,
                                    onOpenQualityPicker = onOpenQualityPicker,
                                    onOpenSpatial = onOpenSpatial,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ThemeTopIconCircle(
                                    icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "喜欢",
                                    tint = if (isLiked) Color(0xFFFB7185) else sp.inkPrimary,
                                    onClick = onToggleFavorite,
                                )
                                ThemeTopIconCircle(Icons.AutoMirrored.Rounded.PlaylistAdd, "加入歌单", onAddToPlaylist)
                            }
                        }

                        // Apple 经典细进度条（右侧显示剩余负时间 -2:24）
                        SlimLineProgressScrubber(
                            progressFlow = progressFlow,
                            fallbackDurationMs = playback.durationMs,
                            onSeek = onSeek,
                            showRemainingNegative = true,
                            showAlwaysThumb = false,
                        )

                        // Apple 经典 5 键大触控播控排（去音量条，居中大按钮适合车机盲操）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val repeatIcon = when (playback.repeatMode) {
                                RepeatMode.LIST -> Icons.Rounded.Repeat
                                RepeatMode.SINGLE -> Icons.Rounded.RepeatOne
                                RepeatMode.SHUFFLE -> Icons.Rounded.Shuffle
                            }
                            Icon(
                                imageVector = repeatIcon,
                                contentDescription = playback.repeatMode.label,
                                tint = if (playback.repeatMode != RepeatMode.LIST) {
                                    if (sp.isLight) CarColors.AccentGreen else Color.White
                                } else {
                                    if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.56f)
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onCycleRepeat)
                                    .padding(9.dp),
                            )
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = "上一首",
                                tint = sp.inkPrimary,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onPrev)
                                    .padding(8.dp),
                            )
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(applePlayCircleBg)
                                    .border(0.75.dp, applePlayCircleBorder, CircleShape)
                                    .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onTogglePlay),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (playback.isLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.2.dp, color = applePlayCircleFg)
                                } else {
                                    Icon(
                                        imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = "播放/暂停",
                                        tint = applePlayCircleFg,
                                        modifier = Modifier.size(34.dp),
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "下一首",
                                tint = sp.inkPrimary,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onNext)
                                    .padding(8.dp),
                            )
                            val wideQueueActive = activeTab == NowPlayingTab.QUEUE
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(if (wideQueueActive) (if (sp.isLight) sp.pillBgStrong else Color.White.copy(alpha = 0.24f)) else Color.Transparent)
                                    .tactileClickable(pressedScale = 0.88f, haptic = true) {
                                        onSelectTab(if (wideQueueActive) NowPlayingTab.PLAYING else NowPlayingTab.QUEUE)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = "播放列表",
                                    tint = if (wideQueueActive) sp.inkPrimary else (if (sp.isLight) sp.inkSecondary else Color.White.copy(alpha = 0.84f)),
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }

                // 右栏：在 歌词 / 评论 / 播放队列 / 相似歌曲 间原地无缝切换，右下胶囊全程驻留高亮
                Box(
                    modifier = Modifier
                        .weight(0.58f)
                        .fillMaxHeight(),
                ) {
                    AnimatedContent(
                        targetState = activeTab,
                        transitionSpec = {
                            fadeIn(CarMotion.enterTween(180)) togetherWith fadeOut(CarMotion.exitTween(110))
                        },
                        label = "appleFrostedRightTab",
                        modifier = Modifier.fillMaxSize(),
                    ) { tab ->
                        when (tab) {
                            NowPlayingTab.PLAYING -> {
                                ThemeLyricsViewport(
                                    lyrics = playback.lyrics,
                                    lyricIndexFlow = lyricIndexFlow,
                                    onSeekToLine = onSeek,
                                    activeColor = sp.inkPrimary,
                                    inactiveColor = if (sp.isLight) sp.lyricInactive else Color.White.copy(alpha = 0.42f),
                                    activeFontSize = 33.sp,
                                    inactiveFontSize = 25.sp,
                                    activeLineHeight = 42.sp,
                                    inactiveLineHeight = 33.sp,
                                    itemSpacing = 24.dp,
                                    topPadding = 48.dp,
                                    bottomPadding = 128.dp,
                                    enableDepthBlur = lyricBlurEnabled,
                                    nearBlurRadius = 2.5.dp,
                                    farBlurRadius = 6.2.dp,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            NowPlayingTab.QUEUE -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(top = 12.dp),
                                ) {
                                    ThemeSubPaneHeader(
                                        title = "待播清单",
                                        subtitle = buildString {
                                            append("共 ${playback.queue.size} 首")
                                            if (playback.preloadedNextSongTitle.isNotBlank()) {
                                                append(" · 下一首：${playback.preloadedNextSongTitle}")
                                            }
                                        },
                                        badgeText = if (playback.preloadedNextSongMid.isNotBlank()) "已预加载下首" else "",
                                        onBackToLyrics = { onSelectTab(NowPlayingTab.PLAYING) },
                                    )
                                    Box(modifier = Modifier.weight(1f)) {
                                        QueuePanel(
                                            playback = playback,
                                            favoriteSongMids = favoriteSongMids,
                                            onSelectIndex = onSelectQueueIndex,
                                            onToggleFavorite = onToggleSongFavorite,
                                            onAddToPlaylist = onAddSongToPlaylist,
                                            onRemoveAt = onRemoveQueueAt,
                                            onClose = { onSelectTab(NowPlayingTab.PLAYING) },
                                            showHeader = false,
                                            contentPadding = 0.dp,
                                            bottomPadding = 72.dp,
                                        )
                                    }
                                }
                            }

                            NowPlayingTab.COMMENTS -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(top = 12.dp),
                                ) {
                                    ThemeSubPaneHeader(
                                        title = "歌曲热评",
                                        subtitle = song?.title.orEmpty(),
                                        onRefresh = onRefreshComments,
                                        onBackToLyrics = { onSelectTab(NowPlayingTab.PLAYING) },
                                    )
                                    Box(modifier = Modifier.weight(1f)) {
                                        StageCommentsPane(
                                            comments = ui.songComments,
                                            isLoading = ui.isLoadingComments,
                                            error = ui.commentsError,
                                            onRefresh = onRefreshComments,
                                            horizontalPadding = 0.dp,
                                            bottomPadding = 72.dp,
                                        )
                                    }
                                }
                            }

                            NowPlayingTab.SIMILAR -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(top = 12.dp),
                                ) {
                                    ThemeSubPaneHeader(
                                        title = "相似歌曲",
                                        subtitle = if (ui.similarSongs.isNotEmpty()) "为你推荐 ${ui.similarSongs.size} 首同风格曲目" else song?.title.orEmpty(),
                                        onBackToLyrics = { onSelectTab(NowPlayingTab.PLAYING) },
                                    )
                                    Box(modifier = Modifier.weight(1f)) {
                                        StageSimilarSongsPane(
                                            songs = ui.similarSongs,
                                            isLoading = ui.isLoadingSimilarSongs,
                                            error = ui.similarSongsError,
                                            currentSongMid = song?.mid,
                                            isPlaying = playback.isPlaying,
                                            favoriteSongMids = favoriteSongMids,
                                            onPlaySong = onPlaySimilarSong,
                                            onToggleFavorite = onToggleSongFavorite,
                                            onAddToPlaylist = onAddSongToPlaylist,
                                            horizontalPadding = 0.dp,
                                            bottomPadding = 72.dp,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 右下角复刻 Apple Music 悬浮玻璃切换胶囊（严格 44dp 高，与左下 5 键主控基线齐平）
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(bottom = 12.dp)
                            .height(PlayerChromeTokens.SideRailWidth)
                            .clip(RoundedCornerShape(999.dp))
                            .background(appleWideDockBg)
                            .border(0.75.dp, appleWideDockBorder, RoundedCornerShape(999.dp))
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppleDockTabButton(
                            icon = Icons.Rounded.FormatQuote,
                            contentDescription = "同步歌词",
                            selected = activeTab == NowPlayingTab.PLAYING,
                            onClick = { onSelectTab(NowPlayingTab.PLAYING) },
                        )
                        AppleDockTabButton(
                            icon = Icons.Rounded.SurroundSound,
                            contentDescription = "全景声",
                            selected = false,
                            statusDotColor = spatialDotColor,
                            onClick = onOpenSpatial,
                        )
                        AppleDockTabButton(
                            icon = Icons.Rounded.ChatBubbleOutline,
                            contentDescription = "热评",
                            selected = activeTab == NowPlayingTab.COMMENTS,
                            onClick = {
                                onSelectTab(if (activeTab == NowPlayingTab.COMMENTS) NowPlayingTab.PLAYING else NowPlayingTab.COMMENTS)
                            },
                        )
                        AppleDockTabButton(
                            icon = Icons.Rounded.AutoAwesome,
                            contentDescription = "相似歌曲",
                            selected = activeTab == NowPlayingTab.SIMILAR,
                            onClick = {
                                onSelectTab(if (activeTab == NowPlayingTab.SIMILAR) NowPlayingTab.PLAYING else NowPlayingTab.SIMILAR)
                            },
                        )
                    }
                }
            }
            }

            // 横屏大屏直接固定展示「左封面控台 + 右全歌词/队列/热评/相似」双栏（取消大屏纯歌词模式）
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                appleWideSplitContent()
            }
        }
        }
    }
}

@Composable
private fun AppleDockTabButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    statusDotColor: Color? = null,
    onClick: () -> Unit,
) {
    val sp = currentStagePalette
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (selected) sp.activeChipBg else Color.Transparent)
            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                selected -> if (sp.isLight) sp.activeChipFg else Color(0xFF14161D)
                sp.isLight -> sp.inkPrimary.copy(alpha = 0.82f)
                else -> Color.White.copy(alpha = 0.84f)
            },
            modifier = Modifier.size(18.dp),
        )
        if (statusDotColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 5.dp, end = 5.dp)
                    .size(5.5.dp)
                    .clip(CircleShape)
                    .background(statusDotColor),
            )
        }
    }
}

// ---- 主题 2：海平沉浸（全幅三向溶图剧照 + 竖胶囊工具栏 + 极简左控右轨全子页签常驻统一） ----

@Composable
internal fun OceanHorizonStageContent(
    ui: CarUiState,
    activeTab: NowPlayingTab,
    onSelectTab: (NowPlayingTab) -> Unit,
    displayMode: NowPlayingDisplayMode,
    onSelectDisplayMode: (NowPlayingDisplayMode) -> Unit,
    playback: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgressState>,
    lyricIndexFlow: StateFlow<Int>,
    ambientColorState: State<Color>,
    preferredQuality: AudioQuality,
    lyricBlurEnabled: Boolean,
    isLiked: Boolean,
    favoriteSongMids: Set<String>,
    pullDownDismissModifier: Modifier,
    grabberWidth: Dp,
    grabberColor: Color,
    onClose: () -> Unit,
    onOpenThemePicker: () -> Unit,
    onOpenQualityPicker: () -> Unit,
    onOpenSpatial: () -> Unit,
    onOpenAlbum: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleSongFavorite: (Song) -> Unit,
    onAddSongToPlaylist: (Song) -> Unit,
    onRemoveQueueAt: (Int) -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onRefreshComments: () -> Unit,
    onPlaySimilarSong: (Int) -> Unit,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleRepeat: () -> Unit,
    isEmbeddedHome: Boolean = false,
    disableVerticalSwipeTrack: Boolean = false,
    leftRailClearance: Dp = 0.dp,
    onOpenHomeDrawer: (() -> Unit)? = null,
) {
    val song = playback.currentSong
    val allowVerticalSwipeTrack = isEmbeddedHome && !disableVerticalSwipeTrack && ui.verticalSwipeTrackEnabled
    val shownQuality = playback.activeQuality ?: preferredQuality
    val decision = playback.spatialDecision
    val oceanSpatialOn = !playback.isSpatialBypassAudition &&
        decision?.effectiveMode != SpatialSchemeMode.BYPASS &&
        (playback.activeSpatialLayout != SpatialLayout.OFF || playback.isNativeMultichannelSource)
    val oceanSpatialDotColor: Color? = when {
        playback.isSpatialBypassAudition -> CarColors.VipGold
        oceanSpatialOn -> CarColors.AccentGreen
        else -> null
    }
    val stageBgOverride = LocalStageBackgroundOverride.current
    val sp = currentStagePalette
    val appSpec = currentAppThemeSpec
    val isFixedDarkBg = stageBgOverride == StageBackgroundOverride.FIXED_DARK
    val isFixedLightBg = stageBgOverride == StageBackgroundOverride.FIXED_LIGHT
    val oceanTopCircleBg = if (sp.isLight) Color(0xD8FFFFFF) else Color.Black.copy(alpha = 0.30f)
    val oceanActionCircleBg = if (sp.isLight) sp.pillBg else Color.Black.copy(alpha = 0.28f)
    val oceanCapsuleBg = when {
        !sp.isLight -> Color.White.copy(alpha = 0.14f)
        appSpec.isFrosted -> Color(0xEBFFFFFF)
        else -> Color(0xF5FFFFFF)
    }
    val oceanRailBg = when {
        !sp.isLight -> Color.White.copy(alpha = 0.16f)
        appSpec.isFrosted -> Color(0xEBFFFFFF)
        else -> Color(0xF5FFFFFF)
    }
    val oceanCapsuleBorder = if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.22f)
    val oceanPlayBtnBg = if (sp.isLight) sp.playBtnBg else Color.White
    val oceanPlayBtnFg = if (sp.isLight) sp.playBtnFg else Color(0xFF0C1A2B)

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
    ) {
        CarStageBackdropLayer(
            darkStyle = StageBackdropStyle.OCEAN_HORIZON_DARK,
            fallbackAmbientColor = ambientColorState.value,
            spec = appSpec,
            stageBgOverride = stageBgOverride,
            modifier = Modifier.fillMaxSize(),
        )
        val isVerticalWindow = maxWidth < 680.dp || maxWidth < maxHeight * 0.98f
        val isSubPane = activeTab != NowPlayingTab.PLAYING
        val oceanCompactDimState = animateFloatAsState(
            targetValue = if (isSubPane || displayMode == NowPlayingDisplayMode.LYRICS) 1f else 0f,
            animationSpec = CarMotion.enterTween(240),
            label = "oceanCompactDim",
        )
        val switchDisplayMode: (NowPlayingDisplayMode) -> Unit = { target ->
            onSelectDisplayMode(target)
            if (activeTab != NowPlayingTab.PLAYING) {
                onSelectTab(NowPlayingTab.PLAYING)
            }
        }
        if (isVerticalWindow) {
            // 小窗口 / 手机竖屏专属「海平沉浸」双模式构图（平滑切换不干扰下拉返回）：
            // 当存在桌面一体化左侧栏（leftRailClearance > 0）时，封面剧照与溶图严格绕开左侧栏并补左缘羽化，保证侧栏图标 100% 清晰
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = leftRailClearance),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.76f)
                        .align(Alignment.TopCenter)
                        .then(pullDownDismissModifier),
                    contentAlignment = Alignment.Center,
                ) {
                    val cover = song?.coverUrl.orEmpty()
                    if (cover.isNotBlank()) {
                        CarCoverImage(
                            url = cover,
                            decodeSizeDp = 420.dp,
                            contentDescription = song?.title,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(Icons.Rounded.Album, contentDescription = null, tint = if (sp.isLight) sp.inkMuted.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.22f), modifier = Modifier.size(86.dp))
                    }
                }

                // 竖向海平平滑溶图遮罩：仅在 drawBehind 绘制阶段读取渐暗动画值（0 组合重组）
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val c = ambientColorState.value
                            val deepSea = when {
                                sp.isLight && isFixedLightBg -> DesktopFixedLightColor
                                sp.isLight -> lerp(c, appSpec.backdropBase, 0.86f)
                                isFixedDarkBg -> DesktopFixedDarkColor
                                else -> lerp(c, Color(0xFF0E1B2B), 0.56f)
                            }
                            val abyss = when {
                                sp.isLight && isFixedLightBg -> DesktopFixedLightColor
                                sp.isLight -> appSpec.backdropBottom
                                isFixedDarkBg -> DesktopFixedDarkColor
                                else -> lerp(c, Color(0xFF09121F), 0.72f)
                            }
                            val dimFactor = oceanCompactDimState.value
                            val topAlpha = (if (sp.isLight) 0.52f else 0.42f) + 0.42f * dimFactor
                            val midTopAlpha = 0.78f * dimFactor
                            val midStop = 0.46f - 0.08f * dimFactor
                            val midAlpha = 0.24f + 0.68f * dimFactor
                            val lowStop = 0.66f - 0.10f * dimFactor
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.00f to deepSea.copy(alpha = topAlpha.coerceAtMost(1f)),
                                    0.16f to deepSea.copy(alpha = midTopAlpha),
                                    midStop to deepSea.copy(alpha = midAlpha),
                                    lowStop to deepSea.copy(alpha = 0.96f),
                                    1.00f to abyss,
                                )
                            )
                            // 绕开左侧栏时在封面左边界叠加柔和羽化过渡，消除硬直裁切感
                            if (leftRailClearance > 0.dp) {
                                val featherW = 24.dp.toPx().coerceAtMost(size.width * 0.14f)
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(
                                            deepSea,
                                            deepSea.copy(alpha = 0.55f),
                                            Color.Transparent,
                                        ),
                                        startX = 0f,
                                        endX = featherW,
                                    ),
                                    size = Size(featherW, size.height),
                                )
                            }
                        },
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(LocalStageTopSafeInsets.current)
                    .padding(start = 18.dp + leftRailClearance, end = 18.dp, top = 6.dp, bottom = 6.dp),
            ) {
                // 极简顶部拉手条（嵌入汽水首页时隐藏）
                if (!isEmbeddedHome) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .then(pullDownDismissModifier)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onClose,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(grabberWidth)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(grabberColor),
                        )
                    }

                    Spacer(Modifier.height(4.dp))
                } else {
                    Spacer(Modifier.height(6.dp))
                }

                // 顶栏：左收起(或嵌入首页时为探索音乐入口) | 中「专辑 / 歌词」切换胶囊 | 右切皮肤
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(pullDownDismissModifier),
                ) {
                    if (isEmbeddedHome && onOpenHomeDrawer != null) {
                        EmbeddedHomeExplorePill(
                            isRadioMode = playback.isRadioMode,
                            compact = true,
                            onClick = onOpenHomeDrawer,
                            modifier = Modifier.align(Alignment.CenterStart),
                        )
                    } else if (!isEmbeddedHome) {
                        ThemeTopIconCircle(
                            icon = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "收起全屏",
                            onClick = onClose,
                            bg = oceanTopCircleBg,
                        )
                    }
                    NowPlayingDisplayModeSwitch(
                        mode = displayMode,
                        onSelect = switchDisplayMode,
                        compact = true,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    ThemeTopIconCircle(
                        icon = Icons.Rounded.Palette,
                        contentDescription = "切换播放页皮肤",
                        onClick = onOpenThemePicker,
                        bg = oceanTopCircleBg,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }

                // 中央全宽内容舞台（专辑 / 歌词 / 子页签平滑淡切，不干扰全屏下拉返回手势）
                AnimatedContent(
                    targetState = activeTab to displayMode,
                    transitionSpec = {
                        fadeIn(CarMotion.enterTween(180)) togetherWith fadeOut(CarMotion.exitTween(110))
                    },
                    label = "oceanHorizonCompactTab",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) { (tab, mode) ->
                    when (tab) {
                        NowPlayingTab.PLAYING -> if (mode == NowPlayingDisplayMode.ALBUM) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                // 大幅透亮留白区完整呈现海平高清剧照（播放器主页下支持上滑下一首/下拉上一首，经典主页支持下拉收起）
                                AlbumVerticalSwipeContainer(
                                    enabled = allowVerticalSwipeTrack,
                                    hasQueue = playback.queue.isNotEmpty(),
                                    onPrev = onPrev,
                                    onNext = onNext,
                                    translateContent = false,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .then(pullDownDismissModifier),
                                ) {}

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text(
                                            text = song?.title ?: "未选择歌曲",
                                            color = sp.inkPrimary,
                                            fontSize = 21.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = (-0.4).sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        NowPlayingArtistAlbumText(
                                            song = song,
                                            onOpenArtist = onOpenArtist,
                                            onOpenAlbum = onOpenAlbum,
                                            fontSize = 13.sp,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        NowPlayingQualityRouteBadges(
                                            quality = shownQuality,
                                            decision = decision,
                                            isBypassAudition = playback.isSpatialBypassAudition,
                                            onOpenQualityPicker = onOpenQualityPicker,
                                            onOpenSpatial = onOpenSpatial,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ThemeTopIconCircle(
                                            icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            contentDescription = "喜欢",
                                            tint = if (isLiked) Color(0xFFFF5C5C) else (if (sp.isLight) sp.inkPrimary else Color.White.copy(alpha = 0.86f)),
                                            bg = oceanActionCircleBg,
                                            onClick = onToggleFavorite,
                                        )
                                        ThemeTopIconCircle(
                                            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                            contentDescription = "加入歌单",
                                            tint = if (sp.isLight) sp.inkPrimary else Color.White.copy(alpha = 0.86f),
                                            bg = oceanActionCircleBg,
                                            onClick = onAddToPlaylist,
                                        )
                                    }
                                }

                                Spacer(Modifier.height(4.dp))
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = 8.dp),
                            ) {
                                // 歌词页紧凑顶部歌名 + 歌手 + 红心（释放全屏最大高度给大歌词）
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text(
                                            text = song?.title ?: "未选择歌曲",
                                            color = sp.inkPrimary,
                                            fontSize = 19.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = (-0.3).sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .tactileClickable(pressedScale = 0.98f, haptic = true) {
                                                    onSelectDisplayMode(NowPlayingDisplayMode.ALBUM)
                                                },
                                        )
                                        NowPlayingArtistAlbumText(
                                            song = song,
                                            onOpenArtist = onOpenArtist,
                                            onOpenAlbum = onOpenAlbum,
                                            fontSize = 12.5.sp,
                                        )
                                        NowPlayingQualityRouteBadges(
                                            quality = shownQuality,
                                            decision = decision,
                                            isBypassAudition = playback.isSpatialBypassAudition,
                                            onOpenQualityPicker = onOpenQualityPicker,
                                            onOpenSpatial = onOpenSpatial,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ThemeTopIconCircle(
                                            icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            contentDescription = "喜欢",
                                            tint = if (isLiked) Color(0xFFFF5C5C) else (if (sp.isLight) sp.inkPrimary else Color.White.copy(alpha = 0.86f)),
                                            bg = oceanActionCircleBg,
                                            onClick = onToggleFavorite,
                                        )
                                        ThemeTopIconCircle(
                                            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                            contentDescription = "加入歌单",
                                            tint = if (sp.isLight) sp.inkPrimary else Color.White.copy(alpha = 0.86f),
                                            bg = oceanActionCircleBg,
                                            onClick = onAddToPlaylist,
                                        )
                                    }
                                }

                                Spacer(Modifier.height(8.dp))

                                ThemeLyricsViewport(
                                    lyrics = playback.lyrics,
                                    lyricIndexFlow = lyricIndexFlow,
                                    onSeekToLine = onSeek,
                                    activeColor = sp.inkPrimary,
                                    inactiveColor = if (sp.isLight) sp.lyricInactive else Color.White.copy(alpha = 0.44f),
                                    activeFontSize = 24.sp,
                                    inactiveFontSize = 17.sp,
                                    activeLineHeight = 32.sp,
                                    inactiveLineHeight = 24.sp,
                                    itemSpacing = 14.dp,
                                    topPadding = 12.dp,
                                    bottomPadding = 44.dp,
                                    enableDepthBlur = lyricBlurEnabled,
                                    nearBlurRadius = 2.0.dp,
                                    farBlurRadius = 4.8.dp,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        NowPlayingTab.QUEUE -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = 8.dp),
                            ) {
                                ThemeSubPaneHeader(
                                    title = "播放队列",
                                    subtitle = "共 ${playback.queue.size} 首",
                                    onBackToLyrics = { onSelectTab(NowPlayingTab.PLAYING) },
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    QueuePanel(
                                        playback = playback,
                                        favoriteSongMids = favoriteSongMids,
                                        onSelectIndex = onSelectQueueIndex,
                                        onToggleFavorite = onToggleSongFavorite,
                                        onAddToPlaylist = onAddSongToPlaylist,
                                        onRemoveAt = onRemoveQueueAt,
                                        onClose = { onSelectTab(NowPlayingTab.PLAYING) },
                                        showHeader = false,
                                        contentPadding = 0.dp,
                                        bottomPadding = 12.dp,
                                    )
                                }
                            }
                        }

                        NowPlayingTab.COMMENTS -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = 8.dp),
                            ) {
                                ThemeSubPaneHeader(
                                    title = "歌曲热评",
                                    subtitle = song?.title.orEmpty(),
                                    onRefresh = onRefreshComments,
                                    onBackToLyrics = { onSelectTab(NowPlayingTab.PLAYING) },
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    StageCommentsPane(
                                        comments = ui.songComments,
                                        isLoading = ui.isLoadingComments,
                                        error = ui.commentsError,
                                        onRefresh = onRefreshComments,
                                        horizontalPadding = 0.dp,
                                        bottomPadding = 12.dp,
                                    )
                                }
                            }
                        }

                        NowPlayingTab.SIMILAR -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = 8.dp),
                            ) {
                                ThemeSubPaneHeader(
                                    title = "相似歌曲",
                                    subtitle = if (ui.similarSongs.isNotEmpty()) "${ui.similarSongs.size} 首同风格推荐" else song?.title.orEmpty(),
                                    onBackToLyrics = { onSelectTab(NowPlayingTab.PLAYING) },
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    StageSimilarSongsPane(
                                        songs = ui.similarSongs,
                                        isLoading = ui.isLoadingSimilarSongs,
                                        error = ui.similarSongsError,
                                        currentSongMid = song?.mid,
                                        isPlaying = playback.isPlaying,
                                        favoriteSongMids = favoriteSongMids,
                                        onPlaySong = onPlaySimilarSong,
                                        onToggleFavorite = onToggleSongFavorite,
                                        onAddToPlaylist = onAddSongToPlaylist,
                                        horizontalPadding = 0.dp,
                                        bottomPadding = 12.dp,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                // 底部全宽细轨白点进度条
                SlimLineProgressScrubber(
                    progressFlow = progressFlow,
                    fallbackDurationMs = playback.durationMs,
                    onSeek = onSeek,
                    showRemainingNegative = false,
                    showAlwaysThumb = true,
                )

                Spacer(Modifier.height(4.dp))

                // 5 键大触控居中主控排（统一 40/46/54/46/40 阶梯，中心升级 54dp 纯白高对比实体圆钮）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val repeatIcon = when (playback.repeatMode) {
                        RepeatMode.LIST -> Icons.Rounded.Repeat
                        RepeatMode.SINGLE -> Icons.Rounded.RepeatOne
                        RepeatMode.SHUFFLE -> Icons.Rounded.Shuffle
                    }
                    Icon(
                        imageVector = repeatIcon,
                        contentDescription = playback.repeatMode.label,
                        tint = if (playback.repeatMode != RepeatMode.LIST) {
                            if (sp.isLight) CarColors.AccentGreen else Color.White
                        } else {
                            if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.68f)
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onCycleRepeat)
                            .padding(9.dp),
                    )
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "上一首",
                        tint = sp.inkPrimary,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onPrev)
                            .padding(8.dp),
                    )
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(oceanPlayBtnBg)
                            .tactileClickable(pressedScale = 0.86f, haptic = true, onClick = onTogglePlay),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (playback.isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.4.dp, color = oceanPlayBtnFg)
                        } else {
                            Icon(
                                imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "播放/暂停",
                                tint = oceanPlayBtnFg,
                                modifier = Modifier.size(31.dp),
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "下一首",
                        tint = sp.inkPrimary,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onNext)
                            .padding(8.dp),
                    )
                    val queueActive = activeTab == NowPlayingTab.QUEUE
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (queueActive) (if (sp.isLight) sp.pillBgStrong else Color.White.copy(alpha = 0.24f)) else Color.Transparent)
                            .tactileClickable(pressedScale = 0.88f, haptic = true) {
                                onSelectTab(if (queueActive) NowPlayingTab.PLAYING else NowPlayingTab.QUEUE)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = "播放队列",
                            tint = if (queueActive) sp.inkPrimary else (if (sp.isLight) sp.inkSecondary else Color.White.copy(alpha = 0.82f)),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // 底部横向悬浮玻璃工具胶囊（严格 44dp 高，替代右侧竖胶囊释放横向宽度）
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Row(
                        modifier = Modifier
                            .height(PlayerChromeTokens.SideRailWidth)
                            .clip(RoundedCornerShape(999.dp))
                            .background(oceanCapsuleBg)
                            .border(0.75.dp, oceanCapsuleBorder, RoundedCornerShape(999.dp))
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ThemeVerticalCapsuleIcon(
                            icon = Icons.Rounded.FormatQuote,
                            contentDescription = "同步歌词",
                            selected = activeTab == NowPlayingTab.PLAYING,
                            onClick = { onSelectTab(NowPlayingTab.PLAYING) },
                        )
                        ThemeVerticalCapsuleIcon(
                            icon = Icons.Rounded.SurroundSound,
                            contentDescription = "全景声",
                            statusDotColor = oceanSpatialDotColor,
                            onClick = onOpenSpatial,
                        )
                        ThemeVerticalCapsuleIcon(
                            icon = Icons.Rounded.ChatBubbleOutline,
                            contentDescription = "热评",
                            selected = activeTab == NowPlayingTab.COMMENTS,
                            onClick = { onSelectTab(if (activeTab == NowPlayingTab.COMMENTS) NowPlayingTab.PLAYING else NowPlayingTab.COMMENTS) },
                        )
                        ThemeVerticalCapsuleIcon(
                            icon = Icons.Rounded.AutoAwesome,
                            contentDescription = "相似歌曲",
                            selected = activeTab == NowPlayingTab.SIMILAR,
                            onClick = { onSelectTab(if (activeTab == NowPlayingTab.SIMILAR) NowPlayingTab.PLAYING else NowPlayingTab.SIMILAR) },
                        )
                    }
                }
            }
        } else {
        // 左侧全高剧照封面与三向平滑溶图（有桌面左侧栏时严格绕开左侧栏并补左缘羽化，保证侧栏图标清晰可读）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = leftRailClearance),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.62f)
                    .align(Alignment.CenterStart)
                    .then(pullDownDismissModifier),
                contentAlignment = Alignment.Center,
            ) {
                val cover = song?.coverUrl.orEmpty()
                if (cover.isNotBlank()) {
                    CarCoverImage(
                        url = cover,
                        decodeSizeDp = 520.dp,
                        contentDescription = song?.title,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Rounded.Album, contentDescription = null, tint = if (sp.isLight) sp.inkMuted.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.22f), modifier = Modifier.size(110.dp))
                }
            }

            // 三向平滑溶图（横屏大屏恒定保持左侧剧照溶海 + 右侧全歌词双栏，取消宽屏纯歌词模式）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val c = ambientColorState.value
                        val deepSea = when {
                            sp.isLight && isFixedLightBg -> DesktopFixedLightColor
                            sp.isLight -> lerp(c, appSpec.backdropBase, 0.86f)
                            isFixedDarkBg -> DesktopFixedDarkColor
                            else -> lerp(c, Color(0xFF0E1B2B), 0.56f)
                        }
                        val abyss = when {
                            sp.isLight && isFixedLightBg -> DesktopFixedLightColor
                            sp.isLight -> appSpec.backdropBottom
                            isFixedDarkBg -> DesktopFixedDarkColor
                            else -> lerp(c, Color(0xFF09121F), 0.72f)
                        }
                        drawRect(
                            brush = Brush.horizontalGradient(
                                0.00f to Color.Transparent,
                                (if (isSubPane) 0.28f else 0.32f) to Color.Transparent,
                                (if (isSubPane) 0.45f else 0.49f) to deepSea.copy(alpha = if (isSubPane) 0.90f else 0.80f),
                                (if (isSubPane) 0.54f else 0.60f) to deepSea.copy(alpha = if (isSubPane) 0.96f else 1f),
                                1.00f to abyss,
                            )
                        )
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.00f to deepSea.copy(alpha = if (sp.isLight) 0.70f else 0.62f),
                                0.18f to Color.Transparent,
                                0.74f to Color.Transparent,
                                1.00f to abyss.copy(alpha = if (sp.isLight) 0.96f else 0.92f),
                            )
                        )
                        if (leftRailClearance > 0.dp) {
                            val featherW = 28.dp.toPx().coerceAtMost(size.width * 0.10f)
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(
                                        deepSea,
                                        deepSea.copy(alpha = 0.55f),
                                        Color.Transparent,
                                    ),
                                    startX = 0f,
                                    endX = featherW,
                                ),
                                size = Size(featherW, size.height),
                            )
                        }
                    },
            )
        }

        // 顶部居中极简下拉收起把手（嵌入汽水首页时改为左上「发现音乐」压屏窗入口，与其余 3 套皮肤统一位置）
        if (!isEmbeddedHome) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(LocalStageTopSafeInsets.current)
                    .padding(horizontal = 24.dp, vertical = 8.dp)
                    .then(pullDownDismissModifier),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .height(22.dp)
                        .width(140.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClose,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(grabberWidth)
                            .height(4.5.dp)
                            .clip(CircleShape)
                            .background(grabberColor),
                    )
                }
            }
        } else if (onOpenHomeDrawer != null) {
            EmbeddedHomeExplorePill(
                isRadioMode = playback.isRadioMode,
                compact = false,
                onClick = onOpenHomeDrawer,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(LocalStageTopSafeInsets.current)
                    .padding(start = 32.dp + leftRailClearance, top = 16.dp),
            )
        }

        // 海平沉浸横屏右栏头部 + 同步歌词面板（大屏已自带全歌词与左溶图大封面，取消纯歌词切换胶囊）
        val oceanLyricsPanel: @Composable () -> Unit = {
            Column(modifier = Modifier.fillMaxSize()) {
                Text(
                    text = song?.title ?: "未选择歌曲",
                    color = sp.inkPrimary,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(5.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    NowPlayingArtistAlbumText(
                        song = song,
                        onOpenArtist = onOpenArtist,
                        onOpenAlbum = onOpenAlbum,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    NowPlayingQualityRouteBadges(
                        quality = shownQuality,
                        decision = decision,
                        isBypassAudition = playback.isSpatialBypassAudition,
                        onOpenQualityPicker = onOpenQualityPicker,
                        onOpenSpatial = onOpenSpatial,
                    )
                }

                Spacer(Modifier.height(14.dp))

                ThemeLyricsViewport(
                    lyrics = playback.lyrics,
                    lyricIndexFlow = lyricIndexFlow,
                    onSeekToLine = onSeek,
                    activeColor = sp.inkPrimary,
                    inactiveColor = if (sp.isLight) sp.lyricInactive else Color.White.copy(alpha = 0.44f),
                    activeFontSize = 31.sp,
                    inactiveFontSize = 24.sp,
                    activeLineHeight = 42.sp,
                    inactiveLineHeight = 34.sp,
                    itemSpacing = 20.dp,
                    topPadding = 22.dp,
                    bottomPadding = 72.dp,
                    enableDepthBlur = lyricBlurEnabled,
                    nearBlurRadius = 2.5.dp,
                    farBlurRadius = 6.2.dp,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 主内容区（右半栏全歌词 / 队列 / 热评 / 相似平滑切换，不抢占全屏下拉关闭手势）
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxSize()
                .windowInsetsPadding(LocalStageTopSafeInsets.current)
                .padding(
                    end = 88.dp,
                    top = 42.dp,
                    bottom = 92.dp,
                ),
        ) {
            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    fadeIn(CarMotion.enterTween(180)) togetherWith fadeOut(CarMotion.exitTween(110))
                },
                label = "oceanHorizonRightTab",
                modifier = Modifier.fillMaxSize(),
            ) { tab ->
                when (tab) {
                    NowPlayingTab.PLAYING -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            // 左侧剧照区域仅在播放器主页且开关开启时支持上滑下一首 / 下拉上一首，不干扰右侧歌词与经典主页下拉收起
                            if (allowVerticalSwipeTrack) {
                                AlbumVerticalSwipeContainer(
                                    enabled = true,
                                    hasQueue = playback.queue.isNotEmpty(),
                                    onPrev = onPrev,
                                    onNext = onNext,
                                    translateContent = false,
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .fillMaxHeight()
                                        .fillMaxWidth(0.48f),
                                ) {}
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .fillMaxWidth(0.52f)
                                    .padding(start = 12.dp),
                            ) {
                                oceanLyricsPanel()
                            }
                        }
                    }

                    NowPlayingTab.QUEUE -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .fillMaxWidth(0.52f)
                                    .padding(start = 12.dp),
                            ) {
                                ThemeSubPaneHeader(
                                    title = "播放队列",
                                    subtitle = buildString {
                                        append("共 ${playback.queue.size} 首")
                                        if (playback.preloadedNextSongTitle.isNotBlank()) {
                                            append(" · 下一首：${playback.preloadedNextSongTitle}")
                                        }
                                    },
                                    badgeText = if (playback.preloadedNextSongMid.isNotBlank()) "已预加载下首" else "",
                                    onBackToLyrics = { onSelectTab(NowPlayingTab.PLAYING) },
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    QueuePanel(
                                        playback = playback,
                                        favoriteSongMids = favoriteSongMids,
                                        onSelectIndex = onSelectQueueIndex,
                                        onToggleFavorite = onToggleSongFavorite,
                                        onAddToPlaylist = onAddSongToPlaylist,
                                        onRemoveAt = onRemoveQueueAt,
                                        onClose = { onSelectTab(NowPlayingTab.PLAYING) },
                                        showHeader = false,
                                        contentPadding = 0.dp,
                                        bottomPadding = 16.dp,
                                    )
                                }
                            }
                        }
                    }

                    NowPlayingTab.COMMENTS -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .fillMaxWidth(0.52f)
                                    .padding(start = 12.dp),
                            ) {
                                ThemeSubPaneHeader(
                                    title = "歌曲热评",
                                    subtitle = song?.let { "${it.title} · ${it.artists}" }.orEmpty(),
                                    onRefresh = onRefreshComments,
                                    onBackToLyrics = { onSelectTab(NowPlayingTab.PLAYING) },
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    StageCommentsPane(
                                        comments = ui.songComments,
                                        isLoading = ui.isLoadingComments,
                                        error = ui.commentsError,
                                        onRefresh = onRefreshComments,
                                        horizontalPadding = 0.dp,
                                        bottomPadding = 16.dp,
                                    )
                                }
                            }
                        }
                    }

                    NowPlayingTab.SIMILAR -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .fillMaxWidth(0.52f)
                                    .padding(start = 12.dp),
                            ) {
                                ThemeSubPaneHeader(
                                    title = "相似歌曲",
                                    subtitle = if (ui.similarSongs.isNotEmpty()) "为你推荐 ${ui.similarSongs.size} 首同风格曲目" else song?.title.orEmpty(),
                                    onBackToLyrics = { onSelectTab(NowPlayingTab.PLAYING) },
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    StageSimilarSongsPane(
                                        songs = ui.similarSongs,
                                        isLoading = ui.isLoadingSimilarSongs,
                                        error = ui.similarSongsError,
                                        currentSongMid = song?.mid,
                                        isPlaying = playback.isPlaying,
                                        favoriteSongMids = favoriteSongMids,
                                        onPlaySong = onPlaySimilarSong,
                                        onToggleFavorite = onToggleSongFavorite,
                                        onAddToPlaylist = onAddSongToPlaylist,
                                        horizontalPadding = 0.dp,
                                        bottomPadding = 16.dp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 最右侧标志性竖向悬浮玻璃工具栏（严格 44dp 统一宽度：上 2 枚圆钮 + 下 6 项竖胶囊含红心喜欢）
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .windowInsetsPadding(LocalStageTopSafeInsets.current)
                .padding(end = 22.dp, top = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 上方 44×44 独立玻璃圆钮（嵌入汽水首页时隐藏收起全屏，保留切换皮肤）
            if (!isEmbeddedHome) {
                ThemeGlassCircleBtn(Icons.Rounded.KeyboardArrowDown, "收起全屏", onClose)
            }
            ThemeGlassCircleBtn(Icons.Rounded.Palette, "切换播放页皮肤", onOpenThemePicker)

            Spacer(Modifier.height(10.dp))

            // 下方 1 枚 44dp 宽竖向长胶囊收纳 6 项高频工具（喜欢与加入歌单相邻置顶 + 歌词 / 全景声 / 热评 / 相似）
            Column(
                modifier = Modifier
                    .width(PlayerChromeTokens.SideRailWidth)
                    .clip(RoundedCornerShape(999.dp))
                    .background(oceanRailBg)
                    .border(0.75.dp, oceanCapsuleBorder, RoundedCornerShape(999.dp))
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ThemeVerticalCapsuleIcon(
                    icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                    iconTint = if (isLiked) Color(0xFFFF5C5C) else (if (sp.isLight) sp.inkPrimary.copy(alpha = 0.86f) else Color.White.copy(alpha = 0.88f)),
                    onClick = onToggleFavorite,
                )
                ThemeVerticalCapsuleIcon(
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    contentDescription = "加入歌单",
                    onClick = onAddToPlaylist,
                )
                ThemeVerticalCapsuleIcon(
                    icon = Icons.Rounded.FormatQuote,
                    contentDescription = "同步歌词",
                    selected = activeTab == NowPlayingTab.PLAYING,
                    onClick = { onSelectTab(NowPlayingTab.PLAYING) },
                )
                ThemeVerticalCapsuleIcon(
                    icon = Icons.Rounded.SurroundSound,
                    contentDescription = "全景声",
                    statusDotColor = oceanSpatialDotColor,
                    onClick = onOpenSpatial,
                )
                ThemeVerticalCapsuleIcon(
                    icon = Icons.Rounded.ChatBubbleOutline,
                    contentDescription = "热评",
                    selected = activeTab == NowPlayingTab.COMMENTS,
                    onClick = {
                        onSelectTab(if (activeTab == NowPlayingTab.COMMENTS) NowPlayingTab.PLAYING else NowPlayingTab.COMMENTS)
                    },
                )
                ThemeVerticalCapsuleIcon(
                    icon = Icons.Rounded.AutoAwesome,
                    contentDescription = "相似歌曲",
                    selected = activeTab == NowPlayingTab.SIMILAR,
                    onClick = {
                        onSelectTab(if (activeTab == NowPlayingTab.SIMILAR) NowPlayingTab.PLAYING else NowPlayingTab.SIMILAR)
                    },
                )
            }
        }

        // 底部全宽极简左右分置车机栏（全子页签统一：左 5 键主控中心升级 56dp 纯白实体圆 + 右细轨常显白点进度条）
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 42.dp + leftRailClearance, end = 88.dp, bottom = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(48.dp),
        ) {
            // 左半：清晰层级 5 键主控排（44 / 48 / 56 纯白核心 / 48 / 44）
            Row(
                modifier = Modifier.weight(0.46f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val repeatIcon = when (playback.repeatMode) {
                    RepeatMode.LIST -> Icons.Rounded.Repeat
                    RepeatMode.SINGLE -> Icons.Rounded.RepeatOne
                    RepeatMode.SHUFFLE -> Icons.Rounded.Shuffle
                }
                Icon(
                    imageVector = repeatIcon,
                    contentDescription = playback.repeatMode.label,
                    tint = if (playback.repeatMode != RepeatMode.LIST) {
                        if (sp.isLight) CarColors.AccentGreen else Color.White
                    } else {
                        if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.68f)
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onCycleRepeat)
                        .padding(10.dp),
                )
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = "上一首",
                    tint = sp.inkPrimary,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onPrev)
                        .padding(8.dp),
                )
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(oceanPlayBtnBg)
                        .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onTogglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    if (playback.isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.4.dp, color = oceanPlayBtnFg)
                    } else {
                        Icon(
                            imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "播放/暂停",
                            tint = oceanPlayBtnFg,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "下一首",
                    tint = sp.inkPrimary,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onNext)
                        .padding(8.dp),
                )
                val queueActive = activeTab == NowPlayingTab.QUEUE
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(if (queueActive) (if (sp.isLight) sp.pillBgStrong else Color.White.copy(alpha = 0.24f)) else Color.Transparent)
                        .tactileClickable(pressedScale = 0.88f, haptic = true) {
                            onSelectTab(if (queueActive) NowPlayingTab.PLAYING else NowPlayingTab.QUEUE)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = "播放队列",
                        tint = if (queueActive) sp.inkPrimary else (if (sp.isLight) sp.inkSecondary else Color.White.copy(alpha = 0.78f)),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            // 右半：海平沉浸经典细轨常显白点进度条
            SlimLineProgressScrubber(
                progressFlow = progressFlow,
                fallbackDurationMs = playback.durationMs,
                onSeek = onSeek,
                showRemainingNegative = false,
                showAlwaysThumb = true,
                modifier = Modifier.weight(0.54f),
            )
        }
        }
    }
}

// ---- 主题通用小组件 ----------------------------------------------------------

@Composable
private fun ThemeTopIconCircle(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = currentStagePalette.inkPrimary,
    bg: Color = if (currentStagePalette.isLight) currentStagePalette.pillBg else Color.Black.copy(alpha = 0.28f),
    modifier: Modifier = Modifier,
) {
    val sp = currentStagePalette
    Box(
        modifier = modifier
            .size(PlayerChromeTokens.TopControlHeight)
            .clip(CircleShape)
            .background(bg)
            .then(
                if (bg != Color.Transparent) {
                    Modifier.border(0.75.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.16f), CircleShape)
                } else {
                    Modifier
                }
            )
            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ThemeGlassCircleBtn(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val sp = currentStagePalette
    val appSpec = currentAppThemeSpec
    val btnBg = when {
        !sp.isLight -> Color.White.copy(alpha = 0.18f)
        appSpec.isFrosted -> Color(0xEBFFFFFF)
        else -> Color(0xF5FFFFFF)
    }
    Box(
        modifier = Modifier
            .size(PlayerChromeTokens.SideRailWidth)
            .clip(CircleShape)
            .background(btnBg)
            .border(0.75.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.24f), CircleShape)
            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = sp.inkPrimary, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun ThemeVerticalCapsuleIcon(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean = false,
    iconTint: Color? = null,
    statusDotColor: Color? = null,
    onClick: () -> Unit,
) {
    val sp = currentStagePalette
    Box(
        modifier = Modifier
            .size(PlayerChromeTokens.TopControlHeight)
            .clip(CircleShape)
            .background(if (selected) sp.activeChipBg else Color.Transparent)
            .tactileClickable(pressedScale = 0.86f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                selected -> if (sp.isLight) sp.activeChipFg else Color(0xFF0C1A2B)
                iconTint != null -> iconTint
                sp.isLight -> sp.inkPrimary.copy(alpha = 0.84f)
                else -> Color.White.copy(alpha = 0.88f)
            },
            modifier = Modifier.size(19.dp),
        )
        if (statusDotColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 5.dp, end = 5.dp)
                    .size(5.5.dp)
                    .clip(CircleShape)
                    .background(statusDotColor),
            )
        }
    }
}

@Composable
private fun ThemeTinyPill(
    label: String,
    onClick: () -> Unit,
    tint: Color = Color.White.copy(alpha = 0.88f),
) {
    val isLightPill = currentAppThemeSpec.isLight
    Box(
        modifier = Modifier
            .height(PlayerChromeTokens.MicroTagHeight)
            .clip(RoundedCornerShape(6.dp))
            .background(if (isLightPill) Color(0x100F172A) else Color.White.copy(alpha = 0.14f))
            .border(0.5.dp, if (isLightPill) Color(0x1C0F172A) else Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
            .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClick)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

// ---- 可视化构图预览「播放页皮肤选择弹窗」（复用全站统一纯色固定头居中弹窗 CarStandardCenterModal） ----

@Composable
internal fun NowPlayingThemePickerDialog(
    currentTheme: NowPlayingTheme,
    lyricBlurEnabled: Boolean,
    onSelect: (NowPlayingTheme) -> Unit,
    onToggleLyricBlur: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    useInWindowOverlay: Boolean = false,
) {
    val spec = currentAppThemeSpec
    val palette = remember(spec) { carModalSolidPalette(spec) }
    val selectedCardBg = remember(palette) { lerp(palette.bg, CarColors.AccentGreen, 0.15f) }

    CarStandardCenterModal(
        title = "切换播放页皮肤",
        subtitle = "经典主页与播放器主页通用，点击即刻生效",
        onDismissRequest = onDismiss,
        maxWidth = 760.dp,
        maxHeight = 620.dp,
        useInWindowOverlay = useInWindowOverlay,
    ) { dismissAnimated, _ ->
        // 分组展示：4 套沉浸歌词皮肤（顶部紧贴景深模糊开关） + 4 套横屏无歌词纯享皮肤（附低耗说明）
        val themeGroups = remember {
            listOf(
                Triple("沉浸歌词皮肤", null, NowPlayingTheme.lyricThemes),
                Triple(
                    "无歌词纯享皮肤",
                    "无实时歌词切换效果，可减少切换歌词时的 CPU 占用",
                    NowPlayingTheme.pureNoLyricThemes,
                ),
            )
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isNarrowDialog = maxWidth < 520.dp
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                themeGroups.forEachIndexed { groupIdx, (groupTitle, groupDesc, groupThemes) ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = groupTitle,
                                color = CarColors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.2.sp,
                            )
                            if (!groupDesc.isNullOrBlank()) {
                                Text(
                                    text = groupDesc,
                                    color = CarColors.TextMuted,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                )
                            }
                        }

                        // 沉浸歌词景深模糊开关上置至「沉浸歌词皮肤」分组顶部（纯实底卡片，默认关闭）
                        if (groupIdx == 0) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = palette.itemBg,
                                border = BorderStroke(0.85.dp, palette.border),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                CarSwitchRow(
                                    title = "沉浸歌词景深模糊",
                                    checked = lyricBlurEnabled,
                                    onCheckedChange = onToggleLyricBlur,
                                    horizontalPadding = 14.dp,
                                    verticalPadding = 8.dp,
                                    titleFontSize = 13.5.sp,
                                    titleFontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        if (isNarrowDialog) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                groupThemes.forEach { theme ->
                                    val selected = theme == currentTheme
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (selected) selectedCardBg else palette.itemBg,
                                        border = BorderStroke(
                                            width = if (selected) 1.5.dp else 0.85.dp,
                                            color = if (selected) CarColors.AccentGreen else palette.border,
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .tactileClickable(pressedScale = 0.97f, haptic = true) {
                                                onSelect(theme)
                                                dismissAnimated()
                                            },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            NowPlayingThemeSkeletonPreview(
                                                theme = theme,
                                                modifier = Modifier
                                                    .width(106.dp)
                                                    .aspectRatio(16f / 9.8f),
                                            )
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        text = theme.title,
                                                        color = if (selected) CarColors.AccentGreen else CarColors.TextPrimary,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.Bold,
                                                    )
                                                    if (selected) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.CheckCircle,
                                                            contentDescription = "当前",
                                                            tint = CarColors.AccentGreen,
                                                            modifier = Modifier.size(16.dp),
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = theme.subtitle,
                                                    color = CarColors.TextMuted,
                                                    fontSize = 11.5.sp,
                                                    lineHeight = 15.sp,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            val rows = remember(groupThemes) { groupThemes.chunked(2) }
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                rows.forEach { rowThemes ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        rowThemes.forEach { theme ->
                                            val selected = theme == currentTheme
                                            Surface(
                                                shape = RoundedCornerShape(16.dp),
                                                color = if (selected) selectedCardBg else palette.itemBg,
                                                border = BorderStroke(
                                                    width = if (selected) 1.5.dp else 0.85.dp,
                                                    color = if (selected) CarColors.AccentGreen else palette.border,
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .tactileClickable(pressedScale = 0.97f, haptic = true) {
                                                        onSelect(theme)
                                                        dismissAnimated()
                                                    },
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(11.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    NowPlayingThemeSkeletonPreview(
                                                        theme = theme,
                                                        modifier = Modifier
                                                            .width(126.dp)
                                                            .aspectRatio(16f / 9.8f),
                                                    )
                                                    Column(
                                                        modifier = Modifier.weight(1f),
                                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Text(
                                                                text = theme.title,
                                                                color = if (selected) CarColors.AccentGreen else CarColors.TextPrimary,
                                                                fontSize = 14.5.sp,
                                                                fontWeight = FontWeight.Bold,
                                                            )
                                                            if (selected) {
                                                                Icon(
                                                                    imageVector = Icons.Rounded.CheckCircle,
                                                                    contentDescription = "当前",
                                                                    tint = CarColors.AccentGreen,
                                                                    modifier = Modifier.size(16.dp),
                                                                )
                                                            }
                                                        }
                                                        Text(
                                                            text = theme.subtitle,
                                                            color = CarColors.TextMuted,
                                                            fontSize = 11.5.sp,
                                                            lineHeight = 15.sp,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (rowThemes.size == 1) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 轻量矢量构图预览图：直观展示 8 套播放页皮肤的空间排布（供设置页直选网格与播放页皮肤弹窗共用）。 */
@Composable
internal fun NowPlayingThemeSkeletonPreview(
    theme: NowPlayingTheme,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    Canvas(
        modifier = modifier
            .clip(shape)
            .border(0.5.dp, Color.White.copy(alpha = 0.14f), shape),
    ) {
        val w = size.width
        val h = size.height
        val lineCol = Color.White.copy(alpha = 0.34f)
        val hiCol = Color.White.copy(alpha = 0.92f)

        when (theme) {
            NowPlayingTheme.CLASSIC_STAGE -> {
                drawRect(Brush.linearGradient(listOf(Color(0xFF561826), Color(0xFF1A0A10))))
                // 左侧大歌词
                drawRoundRect(lineCol, Offset(w * 0.08f, h * 0.24f), Size(w * 0.36f, h * 0.07f), CornerRadius(4f, 4f))
                drawRoundRect(hiCol, Offset(w * 0.08f, h * 0.38f), Size(w * 0.44f, h * 0.11f), CornerRadius(5f, 5f))
                drawRoundRect(lineCol, Offset(w * 0.08f, h * 0.56f), Size(w * 0.32f, h * 0.07f), CornerRadius(4f, 4f))
                // 右侧大封面
                drawRoundRect(Color(0xFFE11D48).copy(alpha = 0.72f), Offset(w * 0.60f, h * 0.16f), Size(w * 0.30f, h * 0.52f), CornerRadius(10f, 10f))
                // 底部加长主控岛
                drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(w * 0.08f, h * 0.78f), Size(w * 0.34f, h * 0.12f), CornerRadius(6f, 6f))
                drawRoundRect(Color.White.copy(alpha = 0.25f), Offset(w * 0.45f, h * 0.78f), Size(w * 0.45f, h * 0.12f), CornerRadius(6f, 6f))
            }

            NowPlayingTheme.APPLE_FROSTED -> {
                drawRect(Brush.linearGradient(listOf(Color(0xFF47444D), Color(0xFF23242B))))
                // 左大方封面 + 细轨
                drawRoundRect(Color(0xFFD6DCE8).copy(alpha = 0.80f), Offset(w * 0.09f, h * 0.14f), Size(w * 0.30f, h * 0.50f), CornerRadius(8f, 8f))
                drawRoundRect(Color.White.copy(alpha = 0.30f), Offset(w * 0.09f, h * 0.74f), Size(w * 0.30f, h * 0.04f), CornerRadius(3f, 3f))
                drawRoundRect(hiCol, Offset(w * 0.09f, h * 0.74f), Size(w * 0.12f, h * 0.04f), CornerRadius(3f, 3f))
                drawCircle(hiCol, radius = h * 0.055f, center = Offset(w * 0.24f, h * 0.87f))
                // 右粗体大歌词 + 右下切换胶囊
                drawRoundRect(lineCol, Offset(w * 0.48f, h * 0.24f), Size(w * 0.36f, h * 0.08f), CornerRadius(4f, 4f))
                drawRoundRect(hiCol, Offset(w * 0.48f, h * 0.40f), Size(w * 0.42f, h * 0.12f), CornerRadius(5f, 5f))
                drawRoundRect(lineCol, Offset(w * 0.48f, h * 0.60f), Size(w * 0.38f, h * 0.08f), CornerRadius(4f, 4f))
                drawRoundRect(Color.White.copy(alpha = 0.28f), Offset(w * 0.66f, h * 0.81f), Size(w * 0.24f, h * 0.10f), CornerRadius(99f, 99f))
            }

            NowPlayingTheme.OCEAN_HORIZON -> {
                drawRect(Brush.horizontalGradient(listOf(Color(0xFF1D4E78), Color(0xFF12273D), Color(0xFF0E2034))))
                // 顶部标题与右侧大歌词
                drawRoundRect(hiCol, Offset(w * 0.50f, h * 0.16f), Size(w * 0.26f, h * 0.09f), CornerRadius(4f, 4f))
                drawRoundRect(hiCol, Offset(w * 0.50f, h * 0.38f), Size(w * 0.32f, h * 0.11f), CornerRadius(5f, 5f))
                drawRoundRect(lineCol, Offset(w * 0.50f, h * 0.55f), Size(w * 0.28f, h * 0.08f), CornerRadius(4f, 4f))
                // 最右侧标志性竖向胶囊栏
                drawCircle(Color.White.copy(alpha = 0.28f), radius = h * 0.055f, center = Offset(w * 0.91f, h * 0.24f))
                drawRoundRect(Color.White.copy(alpha = 0.24f), Offset(w * 0.875f, h * 0.42f), Size(w * 0.07f, h * 0.38f), CornerRadius(99f, 99f))
                // 底部左控右轨
                drawCircle(hiCol, radius = h * 0.055f, center = Offset(w * 0.24f, h * 0.84f))
                drawRoundRect(Color.White.copy(alpha = 0.32f), Offset(w * 0.50f, h * 0.82f), Size(w * 0.32f, h * 0.045f), CornerRadius(3f, 3f))
                drawCircle(hiCol, radius = h * 0.045f, center = Offset(w * 0.62f, h * 0.84f))
            }

            NowPlayingTheme.SODA_CLEAN -> {
                drawRect(Brush.linearGradient(listOf(Color(0xFF2B223C), Color(0xFF12141D), Color(0xFF0A0B0F))))
                // 居中大封面 + 右大字同步歌词
                drawRoundRect(Color(0xFF6B5B95).copy(alpha = 0.78f), Offset(w * 0.10f, h * 0.14f), Size(w * 0.32f, h * 0.52f), CornerRadius(9f, 9f))
                drawRoundRect(lineCol, Offset(w * 0.50f, h * 0.22f), Size(w * 0.32f, h * 0.07f), CornerRadius(4f, 4f))
                drawRoundRect(hiCol, Offset(w * 0.50f, h * 0.36f), Size(w * 0.40f, h * 0.11f), CornerRadius(5f, 5f))
                drawRoundRect(lineCol, Offset(w * 0.50f, h * 0.53f), Size(w * 0.34f, h * 0.07f), CornerRadius(4f, 4f))
                // 底部无框轻盈细轨 + 居中对称 3 主控
                drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(w * 0.10f, h * 0.75f), Size(w * 0.80f, h * 0.035f), CornerRadius(3f, 3f))
                drawRoundRect(hiCol, Offset(w * 0.10f, h * 0.75f), Size(w * 0.34f, h * 0.035f), CornerRadius(3f, 3f))
                drawCircle(Color.White.copy(alpha = 0.70f), radius = h * 0.038f, center = Offset(w * 0.41f, h * 0.88f))
                drawCircle(hiCol, radius = h * 0.056f, center = Offset(w * 0.50f, h * 0.88f))
                drawCircle(Color.White.copy(alpha = 0.70f), radius = h * 0.038f, center = Offset(w * 0.59f, h * 0.88f))
            }

            NowPlayingTheme.COVER_FLOW_3D -> {
                drawRect(Brush.linearGradient(listOf(Color(0xFF0E2A38), Color(0xFF0B1620), Color(0xFF070C12))))
                // 3D 封面墙：左右透视侧卡 + 居中突出大主卡
                drawRoundRect(Color(0xFF3B6E8C).copy(alpha = 0.42f), Offset(w * 0.14f, h * 0.25f), Size(w * 0.14f, h * 0.34f), CornerRadius(5f, 5f))
                drawRoundRect(Color(0xFF568FB0).copy(alpha = 0.62f), Offset(w * 0.24f, h * 0.21f), Size(w * 0.16f, h * 0.40f), CornerRadius(6f, 6f))
                drawRoundRect(Color(0xFF3B6E8C).copy(alpha = 0.42f), Offset(w * 0.72f, h * 0.25f), Size(w * 0.14f, h * 0.34f), CornerRadius(5f, 5f))
                drawRoundRect(Color(0xFF6A8EAE).copy(alpha = 0.62f), Offset(w * 0.60f, h * 0.21f), Size(w * 0.16f, h * 0.40f), CornerRadius(6f, 6f))
                drawRoundRect(Color(0xFFDCEBF5).copy(alpha = 0.90f), Offset(w * 0.36f, h * 0.15f), Size(w * 0.28f, h * 0.50f), CornerRadius(8f, 8f))
                // 下方居中标题 + 悬浮药丸控台
                drawRoundRect(hiCol, Offset(w * 0.39f, h * 0.70f), Size(w * 0.22f, h * 0.055f), CornerRadius(3f, 3f))
                drawRoundRect(Color.White.copy(alpha = 0.20f), Offset(w * 0.30f, h * 0.81f), Size(w * 0.40f, h * 0.12f), CornerRadius(99f, 99f))
                drawCircle(hiCol, radius = h * 0.048f, center = Offset(w * 0.50f, h * 0.87f))
            }

            NowPlayingTheme.DARK_VINYL -> {
                drawRect(Brush.linearGradient(listOf(Color(0xFF1A1C22), Color(0xFF101218))))
                // 左侧主驾控台
                drawRoundRect(hiCol, Offset(w * 0.08f, h * 0.24f), Size(w * 0.34f, h * 0.09f), CornerRadius(4f, 4f))
                drawRoundRect(lineCol, Offset(w * 0.08f, h * 0.38f), Size(w * 0.26f, h * 0.055f), CornerRadius(3f, 3f))
                drawRoundRect(Color.White.copy(alpha = 0.26f), Offset(w * 0.08f, h * 0.54f), Size(w * 0.36f, h * 0.032f), CornerRadius(3f, 3f))
                drawRoundRect(hiCol, Offset(w * 0.08f, h * 0.54f), Size(w * 0.16f, h * 0.032f), CornerRadius(3f, 3f))
                drawCircle(hiCol, radius = h * 0.068f, center = Offset(w * 0.26f, h * 0.72f))
                drawCircle(Color.White.copy(alpha = 0.60f), radius = h * 0.036f, center = Offset(w * 0.16f, h * 0.72f))
                drawCircle(Color.White.copy(alpha = 0.60f), radius = h * 0.036f, center = Offset(w * 0.36f, h * 0.72f))
                // 右侧黑胶唱片 + 金属唱臂
                val cx = w * 0.71f
                val cy = h * 0.54f
                val r = h * 0.34f
                drawCircle(Color(0xFF0A0B0F), radius = r, center = Offset(cx, cy))
                drawCircle(Color.White.copy(alpha = 0.18f), radius = r * 0.78f, center = Offset(cx, cy), style = Stroke(1.2f))
                drawCircle(Color(0xFFD98A4E).copy(alpha = 0.85f), radius = r * 0.36f, center = Offset(cx, cy))
                drawCircle(Color(0xFFCBD5E1), radius = h * 0.05f, center = Offset(w * 0.90f, h * 0.27f))
                drawLine(Color(0xFFCBD5E1), Offset(w * 0.90f, h * 0.27f), Offset(w * 0.82f, h * 0.65f), strokeWidth = 2.4f, cap = StrokeCap.Round)
            }

            NowPlayingTheme.EXPRESSIVE_WAVE -> {
                drawRect(Brush.linearGradient(listOf(Color(0xFF191B23), Color(0xFF111319))))
                // 左侧超宽纯白主控 + 波浪条 + 底部方格
                drawRoundRect(hiCol, Offset(w * 0.11f, h * 0.22f), Size(w * 0.30f, h * 0.085f), CornerRadius(4f, 4f))
                drawRoundRect(Color.White.copy(alpha = 0.94f), Offset(w * 0.14f, h * 0.42f), Size(w * 0.24f, h * 0.14f), CornerRadius(99f, 99f))
                drawCircle(Color.White.copy(alpha = 0.26f), radius = h * 0.055f, center = Offset(w * 0.09f, h * 0.49f))
                drawCircle(Color.White.copy(alpha = 0.26f), radius = h * 0.055f, center = Offset(w * 0.43f, h * 0.49f))
                val wavePath = Path().apply {
                    moveTo(w * 0.08f, h * 0.67f)
                    cubicTo(w * 0.12f, h * 0.62f, w * 0.16f, h * 0.72f, w * 0.21f, h * 0.67f)
                }
                drawPath(wavePath, color = hiCol, style = Stroke(width = 2.2f, cap = StrokeCap.Round))
                drawLine(Color.White.copy(alpha = 0.28f), Offset(w * 0.21f, h * 0.67f), Offset(w * 0.44f, h * 0.67f), strokeWidth = 2f)
                for (i in 0..4) {
                    drawRoundRect(Color.White.copy(alpha = 0.18f), Offset(w * (0.08f + i * 0.075f), h * 0.78f), Size(w * 0.06f, h * 0.10f), CornerRadius(4f, 4f))
                }
                // 右侧大圆角方形画报封面
                val artSide = h * 0.64f
                drawRoundRect(
                    Color(0xFFE2E8F0).copy(alpha = 0.85f),
                    Offset(w * 0.57f, (h - artSide) * 0.5f),
                    Size(artSide, artSide),
                    CornerRadius(10f, 10f),
                )
                drawRoundRect(
                    Color.White.copy(alpha = 0.28f),
                    Offset(w * 0.57f, (h - artSide) * 0.5f),
                    Size(artSide, artSide),
                    CornerRadius(10f, 10f),
                    style = Stroke(1.2f),
                )
            }

            NowPlayingTheme.AIR_GALLERY -> {
                drawRect(Brush.radialGradient(listOf(Color(0xFF2B4960), Color(0xFF141B29), Color(0xFF0C1018)), center = Offset(w * 0.45f, h * 0.45f), radius = w * 0.78f))
                // 正中悬浮数字画框
                drawRoundRect(Color(0xFF7DD3FC).copy(alpha = 0.78f), Offset(w * 0.38f, h * 0.16f), Size(w * 0.24f, h * 0.44f), CornerRadius(9f, 9f))
                drawRoundRect(Color.White.copy(alpha = 0.35f), Offset(w * 0.38f, h * 0.16f), Size(w * 0.24f, h * 0.44f), CornerRadius(9f, 9f), style = Stroke(1.4f))
                drawRoundRect(hiCol, Offset(w * 0.40f, h * 0.65f), Size(w * 0.20f, h * 0.055f), CornerRadius(3f, 3f))
                // 底部极细全宽轨 + 居中白圆播放钮
                drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(w * 0.08f, h * 0.78f), Size(w * 0.84f, h * 0.025f), CornerRadius(2f, 2f))
                drawRoundRect(hiCol, Offset(w * 0.08f, h * 0.78f), Size(w * 0.26f, h * 0.025f), CornerRadius(2f, 2f))
                drawCircle(hiCol, radius = h * 0.055f, center = Offset(w * 0.50f, h * 0.89f))
            }
        }
    }
}
