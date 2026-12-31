package com.qqmusic.car.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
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
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import com.qqmusic.car.cache.AppMemoryCacheRegistry
import com.qqmusic.car.data.AudioQuality
import com.qqmusic.car.data.Song
import com.qqmusic.car.player.PlaybackProgressState
import com.qqmusic.car.player.PlaybackUiState
import com.qqmusic.car.player.RepeatMode
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.SpatialSchemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin


// =================================================================================================
// 方案 A · 立体封面墙（3D Cover Flow）
// =================================================================================================

@Composable
internal fun CoverFlow3DStageContent(
    playback: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgressState>,
    ambientColorState: State<Color>,
    preferredQuality: AudioQuality,
    isLiked: Boolean,
    isWideHostScreen: Boolean,
    isEmbeddedHome: Boolean,
    leftRailClearance: Dp,
    pullDownDismissModifier: Modifier,
    onCloseStage: (() -> Unit)?,
    onOpenDrawer: () -> Unit,
    onOpenThemePicker: () -> Unit,
    onOpenQualityPicker: () -> Unit,
    onOpenSpatial: () -> Unit,
    onOpenAlbum: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenComments: () -> Unit,
    onOpenSimilar: () -> Unit,
    onOpenQueue: () -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onQuickStartRadio: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleRepeat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val song = playback.currentSong
    val shownQuality = playback.activeQuality ?: preferredQuality
    val spatialDotColor = resolveSpatialStatusDot(playback)
    val repeatIcon = resolveRepeatIcon(playback.repeatMode)
    val repeatActive = playback.repeatMode != RepeatMode.LIST
    val stageBgOverride = LocalStageBackgroundOverride.current
    val sp = currentStagePalette
    val appSpec = currentAppThemeSpec
    val iconSoftInk = if (sp.isLight) sp.inkPrimary.copy(alpha = 0.86f) else Color.White.copy(alpha = 0.86f)
    val iconSubtleInk = if (sp.isLight) sp.inkPrimary.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.84f)

    Box(
        modifier = modifier.fillMaxSize(),
    ) {
        CarStageBackdropLayer(
            darkStyle = StageBackdropStyle.COVER_FLOW_DARK,
            fallbackAmbientColor = ambientColorState.value,
            spec = appSpec,
            stageBgOverride = stageBgOverride,
            modifier = Modifier.fillMaxSize(),
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(LocalStageTopSafeInsets.current)
                .padding(start = leftRailClearance),
        ) {
            val stageWidth = maxWidth
            val isWideStage = isWideHostScreen && stageWidth >= 680.dp && stageWidth >= maxHeight * 0.96f
            val isCompactStage = stageWidth < 520.dp
            val hPad = when {
                isWideStage -> if (stageWidth >= 980.dp) 44.dp else 28.dp
                isCompactStage -> 18.dp
                else -> 26.dp
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = hPad,
                        end = hPad,
                        top = if (isWideStage) 18.dp else 12.dp,
                        bottom = if (isWideStage) 20.dp else 14.dp,
                    ),
            ) {
                NoLyricTopBar(
                    isEmbeddedHome = isEmbeddedHome,
                    isRadioMode = playback.isRadioMode,
                    compact = !isWideStage,
                    pullDownDismissModifier = pullDownDismissModifier,
                    onCloseStage = onCloseStage,
                    onOpenDrawer = onOpenDrawer,
                    onOpenThemePicker = onOpenThemePicker,
                )

                if (song == null) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .then(pullDownDismissModifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        NoLyricEmptyStage(
                            onQuickStartRadio = onQuickStartRadio,
                            onOpenDrawer = onOpenDrawer,
                        )
                    }
                } else {
                    // 中央 3D 队列立体封面墙（专注横向 1:1 拖拽翻页与点击侧方封面直达切歌，不启用上下滑切歌）
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .then(pullDownDismissModifier),
                    ) {
                        CoverFlow3DCarousel(
                            queue = playback.queue,
                            currentIndex = playback.currentIndex,
                            repeatMode = playback.repeatMode,
                            isWideStage = isWideStage,
                            stageWidth = stageWidth,
                            onPrev = onPrev,
                            onNext = onNext,
                            onSelectQueueIndex = onSelectQueueIndex,
                            isLightBackdrop = sp.isLight,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    Spacer(modifier = Modifier.height(if (isWideStage) 6.dp else 8.dp))

                    // 居中极简曲目信息与音质路由微标
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (isWideStage) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.widthIn(max = stageWidth * 0.88f),
                            ) {
                                Text(
                                    text = song.title,
                                    color = sp.inkPrimary,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.4).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                NowPlayingQualityRouteBadges(
                                    quality = shownQuality,
                                    decision = playback.spatialDecision,
                                    isBypassAudition = playback.isSpatialBypassAudition,
                                    onOpenQualityPicker = onOpenQualityPicker,
                                    onOpenSpatial = onOpenSpatial,
                                )
                            }
                        } else {
                            Text(
                                text = song.title,
                                color = sp.inkPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.3).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            NowPlayingQualityRouteBadges(
                                quality = shownQuality,
                                decision = playback.spatialDecision,
                                isBypassAudition = playback.isSpatialBypassAudition,
                                onOpenQualityPicker = onOpenQualityPicker,
                                onOpenSpatial = onOpenSpatial,
                            )
                        }

                        NoLyricArtistAlbumRow(
                            song = song,
                            onOpenArtist = { onOpenArtist(song.artists) },
                            onOpenAlbum = onOpenAlbum,
                            centered = true,
                            fontSize = if (isWideStage) 13.5.sp else 12.5.sp,
                        )
                    }

                    Spacer(modifier = Modifier.height(if (isWideStage) 12.dp else 10.dp))

                    // 轨道左右内联时间（左当前 / 右剩余 -02:58）的通透细轨进度条
                    NoLyricLinearScrubber(
                        progressFlow = progressFlow,
                        fallbackDurationMs = playback.durationMs,
                        onSeek = onSeek,
                        inlineTimestamps = isWideStage,
                        showRemainingTime = true,
                        trackHeightDp = 4.dp,
                        thumbRadiusDp = 5.5.dp,
                        filledColor = if (sp.isLight) sp.trackFill else Color.White.copy(alpha = 0.92f),
                        trackColor = if (sp.isLight) sp.trackBg else Color.White.copy(alpha = 0.16f),
                    )

                    Spacer(modifier = Modifier.height(if (isWideStage) 14.dp else 10.dp))

                    // 底部 3 段式控台：左 2 圆钮（喜欢+加歌单） | 正中悬浮 5 键大药丸 | 右 3 圆钮（全景声+热评+相似）
                    if (isWideStage) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(62.dp),
                        ) {
                            Row(
                                modifier = Modifier.align(Alignment.CenterStart),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                DarkGlassCircleButton(
                                    icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                                    tint = if (isLiked) Color(0xFFFB4B6C) else iconSoftInk,
                                    onClick = onToggleFavorite,
                                )
                                DarkGlassCircleButton(
                                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    contentDescription = "加入歌单",
                                    tint = iconSoftInk,
                                    onClick = onAddToPlaylist,
                                )
                            }

                            CoverFlowTransportPill(
                                isPlaying = playback.isPlaying,
                                isLoading = playback.isLoading,
                                repeatIcon = repeatIcon,
                                repeatActive = repeatActive,
                                repeatLabel = playback.repeatMode.label,
                                compact = false,
                                onCycleRepeat = onCycleRepeat,
                                onPrev = onPrev,
                                onTogglePlay = onTogglePlay,
                                onNext = onNext,
                                onOpenQueue = onOpenQueue,
                                modifier = Modifier.align(Alignment.Center),
                            )

                            Row(
                                modifier = Modifier.align(Alignment.CenterEnd),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                DarkGlassCircleButton(
                                    icon = Icons.Rounded.SurroundSound,
                                    contentDescription = "座舱全景声",
                                    tint = if (spatialDotColor != null) sp.inkPrimary else iconSubtleInk,
                                    statusDot = spatialDotColor,
                                    onClick = onOpenSpatial,
                                )
                                DarkGlassCircleButton(
                                    icon = Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = "热评",
                                    tint = iconSubtleInk,
                                    onClick = onOpenComments,
                                )
                                DarkGlassCircleButton(
                                    icon = Icons.Rounded.AutoAwesome,
                                    contentDescription = "相似歌曲",
                                    tint = iconSubtleInk,
                                    onClick = onOpenSimilar,
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                DarkGlassCircleButton(
                                    icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                                    tint = if (isLiked) Color(0xFFFB4B6C) else iconSoftInk,
                                    size = 40.dp,
                                    onClick = onToggleFavorite,
                                )
                                DarkGlassCircleButton(
                                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    contentDescription = "加入歌单",
                                    tint = iconSoftInk,
                                    size = 40.dp,
                                    onClick = onAddToPlaylist,
                                )
                                DarkGlassCircleButton(
                                    icon = Icons.Rounded.SurroundSound,
                                    contentDescription = "座舱全景声",
                                    tint = if (spatialDotColor != null) sp.inkPrimary else iconSubtleInk,
                                    statusDot = spatialDotColor,
                                    size = 40.dp,
                                    onClick = onOpenSpatial,
                                )
                                DarkGlassCircleButton(
                                    icon = Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = "热评",
                                    tint = iconSubtleInk,
                                    size = 40.dp,
                                    onClick = onOpenComments,
                                )
                                DarkGlassCircleButton(
                                    icon = Icons.Rounded.AutoAwesome,
                                    contentDescription = "相似歌曲",
                                    tint = iconSubtleInk,
                                    size = 40.dp,
                                    onClick = onOpenSimilar,
                                )
                            }
                            CoverFlowTransportPill(
                                isPlaying = playback.isPlaying,
                                isLoading = playback.isLoading,
                                repeatIcon = repeatIcon,
                                repeatActive = repeatActive,
                                repeatLabel = playback.repeatMode.label,
                                compact = true,
                                onCycleRepeat = onCycleRepeat,
                                onPrev = onPrev,
                                onTogglePlay = onTogglePlay,
                                onNext = onNext,
                                onOpenQueue = onOpenQueue,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 立体封面墙「空间换时间」GPU HARDWARE 预烘焙纹理内存池（容量 32 张，320×320px ≈ 13MB 显存）：
 * - 提前在后台将封面图 + 透明抗锯齿圆角 + 1px 冰霜微描边烘焙成单张 `Bitmap.Config.HARDWARE`；
 * - 翻页渲染时彻底关闭 `graphicsLayer { clip = true }` 与圆角描边光栅化，GPU 仅做普通 3D 矩形 Quad 贴图，
 *   同时切歌新进场的封面 100% 命中显存池、0 JPEG CPU 软解码。
 */
private const val COVER_FLOW_TEXTURE_PX = 320
private const val COVER_FLOW_CORNER_RATIO = 0.074f
private val coverFlowCardLruCache: LruCache<String, ImageBitmap> = LruCache<String, ImageBitmap>(32).also { cache ->
    AppMemoryCacheRegistry.register(
        name = "cover_flow_hw_textures",
        isImageCache = true,
        trimToFraction = { frac -> cache.trimToSize((cache.size() * frac).toInt().coerceAtLeast(6)) },
        clearAll = { cache.evictAll() },
    )
}

private val coverFlowDarkPlaceholderImage: ImageBitmap by lazy {
    createCoverFlowPlaceholderBitmap(COVER_FLOW_TEXTURE_PX, isLight = false).toHardwareBitmapOrSelf().asImageBitmap()
}

private val coverFlowLightPlaceholderImage: ImageBitmap by lazy {
    createCoverFlowPlaceholderBitmap(COVER_FLOW_TEXTURE_PX, isLight = true).toHardwareBitmapOrSelf().asImageBitmap()
}

private val coverFlowShadeMaskImage: ImageBitmap by lazy {
    createCoverFlowShadeMaskBitmap(64).toHardwareBitmapOrSelf().asImageBitmap()
}

private fun normalizeCoverFlowUrl(url: String): String =
    if (url.contains("/T002R500x500M000")) {
        url.replace("/T002R500x500M000", "/T002R300x300M000")
    } else {
        url
    }

private suspend fun loadOrBakeCoverFlowCard(
    context: android.content.Context,
    rawUrl: String,
): ImageBitmap? {
    val normalized = normalizeCoverFlowUrl(rawUrl)
    if (normalized.isBlank()) return null
    coverFlowCardLruCache.get(normalized)?.let { return it }
    val baked = withContext(Dispatchers.IO) {
        runCatching {
            val req = ImageRequest.Builder(context)
                .data(normalized)
                .size(COVER_FLOW_TEXTURE_PX, COVER_FLOW_TEXTURE_PX)
                .precision(Precision.INEXACT)
                .allowHardware(false)
                .build()
            val res = context.imageLoader.execute(req)
            val src = ((res as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                ?: return@runCatching null
            bakeCoverFlowRoundedCardBitmap(src, COVER_FLOW_TEXTURE_PX)
                .toHardwareBitmapOrSelf()
                .asImageBitmap()
        }.getOrNull()
    }
    if (baked != null) {
        coverFlowCardLruCache.put(normalized, baked)
    }
    return baked
}

private fun bakeCoverFlowRoundedCardBitmap(src: Bitmap, sizePx: Int): Bitmap {
    val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    val r = sizePx * COVER_FLOW_CORNER_RATIO
    val bw = src.width.coerceAtLeast(1)
    val bh = src.height.coerceAtLeast(1)
    val scale = sizePx.toFloat() / minOf(bw, bh).toFloat()
    val dx = (sizePx - bw * scale) * 0.5f
    val dy = (sizePx - bh * scale) * 0.5f

    val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val matrix = Matrix().apply {
        setScale(scale, scale)
        postTranslate(dx, dy)
    }
    shader.setLocalMatrix(matrix)

    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG)
    paint.style = AndroidPaint.Style.FILL
    paint.shader = shader
    val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
    canvas.drawRoundRect(rect, r, r, paint)
    paint.shader = null

    // 预烘焙 1px 冰霜微光描边（避免每帧 3D 透视下重复光栅化 RRect 描边）
    paint.style = AndroidPaint.Style.STROKE
    paint.strokeWidth = 1.6f
    paint.color = 0x36FFFFFF
    val inset = paint.strokeWidth * 0.5f
    canvas.drawRoundRect(
        RectF(inset, inset, sizePx - inset, sizePx - inset),
        (r - inset).coerceAtLeast(2f),
        (r - inset).coerceAtLeast(2f),
        paint,
    )
    return out
}

private fun createCoverFlowPlaceholderBitmap(sizePx: Int, isLight: Boolean): Bitmap {
    val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    val r = sizePx * COVER_FLOW_CORNER_RATIO
    val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)

    // 亮/暗自适应柔和渐变底色（避免亮色模式下无封面出现突兀纯黑方块）
    paint.style = AndroidPaint.Style.FILL
    paint.shader = LinearGradient(
        0f,
        0f,
        sizePx.toFloat(),
        sizePx.toFloat(),
        if (isLight) 0xFFECEFF4.toInt() else 0xFF1D2330.toInt(),
        if (isLight) 0xFFDCE2EC.toInt() else 0xFF121620.toInt(),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRoundRect(rect, r, r, paint)
    paint.shader = null

    // 居中微妙黑胶唱片纹路与圆心徽标（预烘焙至 HARDWARE 纹理，零运行时重绘开销）
    val cx = sizePx * 0.5f
    val cy = sizePx * 0.5f
    val discRadius = sizePx * 0.30f
    paint.style = AndroidPaint.Style.FILL
    paint.color = if (isLight) 0x160F172A else 0x24FFFFFF
    canvas.drawCircle(cx, cy, discRadius, paint)

    paint.style = AndroidPaint.Style.STROKE
    paint.strokeWidth = 1.5f
    paint.color = if (isLight) 0x240F172A else 0x2EFFFFFF
    canvas.drawCircle(cx, cy, discRadius, paint)
    canvas.drawCircle(cx, cy, discRadius * 0.68f, paint)
    canvas.drawCircle(cx, cy, discRadius * 0.34f, paint)

    paint.style = AndroidPaint.Style.FILL
    paint.color = if (isLight) 0xFFE5EAF2.toInt() else 0xFF161B26.toInt()
    canvas.drawCircle(cx, cy, discRadius * 0.22f, paint)

    paint.style = AndroidPaint.Style.STROKE
    paint.strokeWidth = 1.6f
    paint.color = if (isLight) 0x220F172A else 0x28FFFFFF
    val inset = paint.strokeWidth * 0.5f
    canvas.drawRoundRect(
        RectF(inset, inset, sizePx - inset, sizePx - inset),
        (r - inset).coerceAtLeast(2f),
        (r - inset).coerceAtLeast(2f),
        paint,
    )
    return out
}

private fun createCoverFlowShadeMaskBitmap(sizePx: Int): Bitmap {
    val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    val r = sizePx * COVER_FLOW_CORNER_RATIO
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)
    paint.style = AndroidPaint.Style.FILL
    paint.color = 0xFF000000.toInt()
    canvas.drawRoundRect(RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), r, r, paint)
    return out
}

internal data class CoverFlowLayoutMetrics(
    val sideCount: Int,
    val centerCardDp: Float,
    val stepDp: Float,
)

/**
 * 立体封面墙几何自适应算法：
 * 基于实际容器可用宽高（而非包含侧边栏的外层宽）反算主封面尺寸与卡片间距，
 * 保证最外侧可见 3D 卡片（±sideCount）连同透视旋转投影严格落在容器左右边界之内、不压侧栏也不溢出至地图区。
 */
internal fun resolveCoverFlowLayoutMetrics(
    maxWidthDp: Float,
    maxHeightDp: Float,
    isWideStage: Boolean,
): CoverFlowLayoutMetrics {
    val safeW = maxWidthDp.coerceAtLeast(160f)
    val safeH = maxHeightDp.coerceAtLeast(140f)
    val sideCount = when {
        safeW >= 900f -> 3
        safeW >= 560f -> 2
        else -> 1
    }
    val edgeMargin = if (isWideStage) 12f else 8f
    val availHalfW = (safeW * 0.5f - edgeMargin).coerceAtLeast(72f)
    val desiredStepFactor = when (sideCount) {
        3 -> 0.48f
        2 -> 0.44f
        else -> 0.40f
    }
    val k = sideCount.toFloat()
    val outerShiftFactor = k.pow(0.85f) * (1f + 0.14f * minOf(k, 1f))
    val outerScale = (1f - k * 0.132f).coerceIn(0.54f, 1f)
    val outerAngleRad = (k * 31f).coerceAtMost(55f) * (PI / 180.0)
    val outerHalfFactor = outerScale * cos(outerAngleRad).toFloat() * 0.5f
    val reachRatio = desiredStepFactor * outerShiftFactor + outerHalfFactor

    val maxCardByHeight = if (isWideStage) safeH * 0.86f else safeH * 0.80f
    val maxCardByWidth = availHalfW / reachRatio.coerceAtLeast(0.5f)
    val maxCap = if (isWideStage) 316f else 248f
    val minCap = if (isWideStage) 156f else 112f
    val centerCardDp = minOf(maxCardByHeight, maxCardByWidth, maxCap)
        .coerceAtLeast(minCap.coerceAtMost(maxCardByHeight))

    val maxAllowedStep = ((availHalfW - centerCardDp * outerHalfFactor) / outerShiftFactor.coerceAtLeast(0.5f))
        .coerceAtLeast(centerCardDp * 0.24f)
    val stepDp = minOf(centerCardDp * desiredStepFactor, maxAllowedStep)

    return CoverFlowLayoutMetrics(
        sideCount = sideCount,
        centerCardDp = centerCardDp,
        stepDp = stepDp,
    )
}

/**
 * 3D 透视队列立体封面墙（内存换 CPU · 预烘焙 HARDWARE 圆角纹理版）：
 * - 以连续浮点虚拟位置 `visualIndex` 驱动整排封面，沿真实方向丝滑平移/转身/渐亮落位；
 * - 后台错峰将队列前后 ±10 首预烘焙为自带透明抗锯齿圆角与微边的 `Bitmap.Config.HARDWARE` 存入 32 张内存池，
 *   切歌新进场卡片 100% 命中显存池、0 JPEG 软解码；
 * - 翻页彻底关闭 `clip = true`、动态 `shadowElevation` 与圆角描边光栅化，GPU 仅画 2 层普通 3D 矩形 Quad；
 * - 外层采用纯矩形硬件 `.clipToBounds()` 结合 [resolveCoverFlowLayoutMetrics] 动态几何约束，彻底杜绝左右越界溢出。
 */
@Composable
internal fun CoverFlow3DCarousel(
    queue: List<Song>,
    currentIndex: Int,
    repeatMode: RepeatMode,
    isWideStage: Boolean,
    stageWidth: Dp,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    isLightBackdrop: Boolean = false,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    BoxWithConstraints(
        modifier = modifier.clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        val layoutMetrics = remember(maxWidth, maxHeight, isWideStage) {
            resolveCoverFlowLayoutMetrics(
                maxWidthDp = maxWidth.value,
                maxHeightDp = maxHeight.value,
                isWideStage = isWideStage,
            )
        }
        val sideCount = layoutMetrics.sideCount
        // 两侧各多渲染 1 张边缘缓冲卡片，进出画廊边缘时平滑淡入淡出（由外层 clipToBounds 干净裁边）
        val renderRadius = sideCount + 1
        val canWrap = repeatMode == RepeatMode.LIST && queue.size >= renderRadius * 2 + 1

        val visualIndex = remember { Animatable(currentIndex.coerceAtLeast(0).toFloat()) }
        val queueSignature = remember(queue) {
            if (queue.isEmpty()) "" else "${queue.size}:${queue.first().mid}:${queue.last().mid}"
        }
        var lastQueueSignature by remember { mutableStateOf(queueSignature) }
        var isDragging by remember { mutableStateOf(false) }

        val latestOnPrev by rememberUpdatedState(onPrev)
        val latestOnNext by rememberUpdatedState(onNext)
        val latestCurrentIndex by rememberUpdatedState(currentIndex)
        val latestQueueSize by rememberUpdatedState(queue.size)
        val latestCanWrap by rememberUpdatedState(canWrap)

        // 静止 380ms 后后台错峰预烘焙前后 ±10 首圆角 HARDWARE 纹理进 32 张显存池，让切歌瞬间 0 JPEG 软解码
        LaunchedEffect(currentIndex, queueSignature, canWrap) {
            if (queue.isEmpty() || currentIndex !in queue.indices) return@LaunchedEffect
            delay(380L)
            val preloadOffsets = buildList {
                for (d in 1..10) {
                    add(d)
                    add(-d)
                }
            }
            val visited = hashSetOf<Int>()
            for (offset in preloadOffsets) {
                val raw = currentIndex + offset
                val idx = when {
                    raw in queue.indices -> raw
                    canWrap -> ((raw % queue.size) + queue.size) % queue.size
                    else -> -1
                }
                if (idx !in queue.indices || !visited.add(idx)) continue
                val url = queue[idx].coverUrl
                val keyUrl = normalizeCoverFlowUrl(url)
                if (keyUrl.isBlank() || coverFlowCardLruCache.get(keyUrl) != null) continue
                loadOrBakeCoverFlowCard(context, url)
                delay(45L)
            }
        }

        // 任意途径切歌（按钮 / 点侧封 / 自动播完 / 横滑松手）均通过连续虚拟轴平滑滑向目标位置
        LaunchedEffect(currentIndex, queueSignature, canWrap) {
            if (queue.isEmpty() || currentIndex !in queue.indices) return@LaunchedEffect
            val target = currentIndex.toFloat()
            if (queueSignature != lastQueueSignature) {
                lastQueueSignature = queueSignature
                visualIndex.snapTo(target)
                return@LaunchedEffect
            }
            if (isDragging) return@LaunchedEffect

            // 列表首尾环绕时走最短视觉方向（例如队尾 -> 0 向右翻 1 格而非倒飞整列）
            if (canWrap) {
                val cur = visualIndex.value
                val directDiff = target - cur
                val wrapForwardDiff = (target + queue.size) - cur
                val wrapBackwardDiff = (target - queue.size) - cur
                if (abs(wrapForwardDiff) < abs(directDiff) && abs(wrapForwardDiff) <= abs(wrapBackwardDiff)) {
                    visualIndex.snapTo(cur - queue.size)
                } else if (abs(wrapBackwardDiff) < abs(directDiff)) {
                    visualIndex.snapTo(cur + queue.size)
                }
            }

            val diff = target - visualIndex.value
            if (abs(diff) < 0.002f) {
                visualIndex.snapTo(target)
                return@LaunchedEffect
            }
            // 大跨度跳转（如在队列中直点 10 首以外）先近距离切入再顺滑落位，不猛飞空卡片
            if (abs(diff) > 4.5f) {
                visualIndex.snapTo(target - diff.sign * 2.2f)
            }
            // 使用强 EaseOut 定时长补间（280ms 精准收工，消灭弹簧 650ms 无效微移长尾）
            val durationMs = if (abs(diff) <= 1.2f) 280 else (280 + ((abs(diff) - 1f) * 60f).toInt()).coerceAtMost(420)
            visualIndex.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = durationMs, easing = CarMotion.EaseOut),
            )
        }

        // 仅在跨过整数中点（±0.5）时更新槽位锚点，整个翻页过程最多触发 1 次极轻量级锚点更新
        val anchorSlot by remember { derivedStateOf { visualIndex.value.roundToInt() } }
        val visualIndexProvider: () -> Float = remember(visualIndex) { { visualIndex.value } }

        val centerCardDp = layoutMetrics.centerCardDp.dp
        val centerCardPx = with(density) { centerCardDp.toPx() }
        val stepPx = with(density) { layoutMetrics.stepDp.dp.toPx() }
        val dragPerCardPx = (centerCardPx * 0.72f).coerceAtLeast(110f)
        val cameraDistancePx = 13.5f * density.density

        val visibleSlots = remember(queue, anchorSlot, renderRadius, canWrap) {
            if (queue.isEmpty()) {
                emptyList()
            } else {
                ((anchorSlot - renderRadius)..(anchorSlot + renderRadius)).mapNotNull { logicalSlot ->
                    val resolved = when {
                        logicalSlot in queue.indices -> logicalSlot
                        canWrap -> ((logicalSlot % queue.size) + queue.size) % queue.size
                        else -> null
                    }
                    resolved?.let { logicalSlot to it }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    // 静态单层中心柔暗底影，彻底替代 7~9 张卡片昂贵的每帧 3D shadowElevation CPU 三角剖分
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = if (isLightBackdrop) {
                                listOf(
                                    Color(0xFF0F172A).copy(alpha = 0.14f),
                                    Color(0xFF0F172A).copy(alpha = 0.05f),
                                    Color.Transparent,
                                )
                            } else {
                                listOf(
                                    Color.Black.copy(alpha = 0.48f),
                                    Color.Black.copy(alpha = 0.16f),
                                    Color.Transparent,
                                )
                            },
                            center = Offset(size.width * 0.5f, size.height * 0.56f),
                            radius = centerCardPx * 0.82f,
                        )
                    )
                }
                .pointerInput(dragPerCardPx) {
                    val velocityTracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            if (latestQueueSize <= 1) return@detectHorizontalDragGestures
                            isDragging = true
                            velocityTracker.resetTracking()
                            scope.launch { visualIndex.stop() }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            if (latestQueueSize <= 1) return@detectHorizontalDragGestures
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val deltaSlots = -dragAmount / dragPerCardPx
                            val base = visualIndex.value
                            val minAllowed = if (latestCanWrap) -Float.MAX_VALUE else 0f
                            val maxAllowed = if (latestCanWrap) Float.MAX_VALUE else (latestQueueSize - 1).coerceAtLeast(0).toFloat()
                            val rawNext = base + deltaSlots
                            // 队首/队尾边界施加柔和橡皮筋阻尼，避免硬撞停滞
                            val dampedNext = when {
                                rawNext < minAllowed -> minAllowed + (rawNext - minAllowed) * 0.28f
                                rawNext > maxAllowed -> maxAllowed + (rawNext - maxAllowed) * 0.28f
                                else -> rawNext
                            }.coerceIn(
                                (latestCurrentIndex - 1.35f),
                                (latestCurrentIndex + 1.35f),
                            )
                            scope.launch { visualIndex.snapTo(dampedNext) }
                        },
                        onDragEnd = {
                            if (!isDragging) return@detectHorizontalDragGestures
                            val vxPx = velocityTracker.calculateVelocity().x
                            val velocitySlots = (-vxPx / dragPerCardPx).coerceIn(-6f, 6f)
                            val curIdx = latestCurrentIndex
                            val delta = visualIndex.value - curIdx
                            val shouldSwitch = latestQueueSize > 1 && (
                                abs(delta) >= 0.34f ||
                                    (abs(vxPx) >= 620f && abs(delta) >= 0.10f)
                                )
                            val goNext = if (abs(delta) > 0.04f) delta > 0f else vxPx < 0f
                            val canMoveDir = when {
                                latestCanWrap -> true
                                goNext -> curIdx < latestQueueSize - 1
                                else -> curIdx > 0
                            }

                            if (shouldSwitch && canMoveDir) {
                                val expectedSlot = (curIdx + if (goNext) 1 else -1).toFloat()
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (goNext) latestOnNext() else latestOnPrev()
                                scope.launch {
                                    // 高刚度无过冲弹簧顺向落位（~240ms 干脆收工，零长尾空刷）
                                    isDragging = false
                                    visualIndex.animateTo(
                                        targetValue = expectedSlot,
                                        animationSpec = spring(
                                            dampingRatio = 0.94f,
                                            stiffness = 440f,
                                            visibilityThreshold = 0.008f,
                                        ),
                                        initialVelocity = velocitySlots * 0.45f,
                                    )
                                    // 若单曲循环等模式未改变 currentIndex，平滑归位至当前实播项
                                    delay(100)
                                    if (!isDragging && latestCurrentIndex == curIdx) {
                                        visualIndex.animateTo(
                                            targetValue = curIdx.toFloat(),
                                            animationSpec = tween(220, easing = CarMotion.EaseOut),
                                        )
                                    }
                                }
                            } else {
                                scope.launch {
                                    isDragging = false
                                    visualIndex.animateTo(
                                        targetValue = curIdx.toFloat(),
                                        animationSpec = spring(
                                            dampingRatio = 0.94f,
                                            stiffness = 460f,
                                            visibilityThreshold = 0.008f,
                                        ),
                                        initialVelocity = velocitySlots * 0.35f,
                                    )
                                }
                            }
                        },
                        onDragCancel = {
                            if (!isDragging) return@detectHorizontalDragGestures
                            scope.launch {
                                isDragging = false
                                visualIndex.animateTo(
                                    targetValue = latestCurrentIndex.toFloat(),
                                    animationSpec = tween(220, easing = CarMotion.EaseOut),
                                )
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            visibleSlots.forEach { (logicalSlot, queueIndex) ->
                key(queueIndex) {
                    val itemSong = queue[queueIndex]
                    val slotDist = abs(logicalSlot - anchorSlot)
                    val zOrder = 20f - slotDist.toFloat() - if (logicalSlot > anchorSlot) 0.01f else 0f
                    val isClickable = !(queueIndex == currentIndex && slotDist == 0)

                    CoverFlowCard(
                        coverUrl = itemSong.coverUrl,
                        title = itemSong.title,
                        logicalSlot = logicalSlot,
                        zOrder = zOrder,
                        isClickable = isClickable,
                        cardSize = centerCardDp,
                        stepPx = stepPx,
                        cameraDistancePx = cameraDistancePx,
                        sideCount = sideCount,
                        visualIndexProvider = visualIndexProvider,
                        onClick = { onSelectQueueIndex(queueIndex) },
                    )
                }
            }
        }
    }
}

/**
 * 独立隔离的 3D 封面画廊单卡组件（零 3D 裁剪、零描边重绘、预烘焙 HARDWARE 纹理直贴）：
 * - 直接从 32 张 `HARDWARE` 显存池取自带圆角与微边的封面纹理，`clip = false` 彻底消灭 3D 透视 Stencil Clip；
 * - 景深暗化叠加全局共享 64×64 圆角黑幕贴图并仅在 `graphicsLayer` 改 `alpha`，全程 0 DisplayList 重录。
 */
@Composable
private fun CoverFlowCard(
    coverUrl: String,
    title: String,
    logicalSlot: Int,
    zOrder: Float,
    isClickable: Boolean,
    cardSize: Dp,
    stepPx: Float,
    cameraDistancePx: Float,
    sideCount: Int,
    visualIndexProvider: () -> Float,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val isLightPalette = currentStagePalette.isLight
    val placeholderImage = if (isLightPalette) coverFlowLightPlaceholderImage else coverFlowDarkPlaceholderImage
    val normalizedUrl = remember(coverUrl) { normalizeCoverFlowUrl(coverUrl) }
    var bakedImage by remember(normalizedUrl, isLightPalette) {
        mutableStateOf(
            if (normalizedUrl.isBlank()) placeholderImage
            else coverFlowCardLruCache.get(normalizedUrl) ?: placeholderImage,
        )
    }
    LaunchedEffect(normalizedUrl, isLightPalette) {
        if (normalizedUrl.isBlank()) {
            bakedImage = placeholderImage
            return@LaunchedEffect
        }
        coverFlowCardLruCache.get(normalizedUrl)?.let { cached ->
            bakedImage = cached
            return@LaunchedEffect
        }
        val loaded = loadOrBakeCoverFlowCard(context, coverUrl)
        if (loaded != null) {
            bakedImage = loaded
        }
    }

    Box(
        modifier = Modifier
            .zIndex(zOrder)
            .size(cardSize)
            .graphicsLayer {
                val shift = logicalSlot - visualIndexProvider()
                val absShift = abs(shift)
                val dir = shift.sign
                translationX = if (absShift < 0.0005f) {
                    0f
                } else {
                    dir * stepPx * absShift.pow(0.85f) * (1f + 0.14f * minOf(absShift, 1f))
                }
                rotationY = (-shift * 31f).coerceIn(-55f, 55f)
                val sc = (1f - absShift * 0.132f).coerceIn(0.54f, 1f)
                scaleX = sc
                scaleY = sc
                cameraDistance = cameraDistancePx
                // 彻底关闭 clip = true（圆角已预烘焙至 HARDWARE 透明纹理，GPU 只需画普通 3D 矩形 Quad）
                clip = false
                alpha = when {
                    absShift <= sideCount - 0.10f -> 1f
                    absShift <= sideCount + 0.90f -> (1f - ((absShift - (sideCount - 0.10f)) / 1.0f)).coerceIn(0f, 1f)
                    else -> 0f
                }
            }
            .tactileClickable(
                enabled = isClickable,
                pressedScale = 0.96f,
                haptic = true,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = bakedImage,
            contentDescription = title,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )
        // 共享 64×64 圆角黑幕 HARDWARE 贴图：0 裁剪、0 DisplayList 重录，仅改 RenderNode alpha 实现景深暗化
        Image(
            bitmap = coverFlowShadeMaskImage,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val absShift = abs(logicalSlot - visualIndexProvider())
                    alpha = (absShift * 0.175f).coerceIn(0f, 0.50f)
                },
        )
    }
}

@Composable
private fun CoverFlowTransportPill(
    isPlaying: Boolean,
    isLoading: Boolean,
    repeatIcon: ImageVector,
    repeatActive: Boolean,
    repeatLabel: String,
    compact: Boolean,
    onCycleRepeat: () -> Unit,
    onPrev: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sp = currentStagePalette
    val appSpec = currentAppThemeSpec
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = when {
            !sp.isLight -> Color(0xFF151B24).copy(alpha = 0.84f)
            appSpec.isFrosted -> Color(0xF2FFFFFF)
            else -> Color(0xFFFFFFFF)
        },
        border = BorderStroke(0.75.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.16f)),
        shadowElevation = if (sp.isLight) 10.dp else 16.dp,
        modifier = modifier.height(if (compact) 56.dp else 62.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (compact) 14.dp else 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 22.dp),
        ) {
            NoLyricBareIconButton(
                icon = repeatIcon,
                contentDescription = repeatLabel,
                tint = if (repeatActive) CarColors.AccentGreen else sp.inkSecondary,
                iconSize = if (compact) 20.dp else 22.dp,
                touchSize = 40.dp,
                onClick = onCycleRepeat,
            )
            NoLyricBareIconButton(
                icon = Icons.Rounded.SkipPrevious,
                contentDescription = "上一首",
                tint = sp.inkPrimary,
                iconSize = if (compact) 26.dp else 28.dp,
                touchSize = 42.dp,
                onClick = onPrev,
            )
            WhitePlayPauseCircleButton(
                isPlaying = isPlaying,
                isLoading = isLoading,
                size = if (compact) 44.dp else 48.dp,
                iconSize = if (compact) 26.dp else 28.dp,
                onClick = onTogglePlay,
            )
            NoLyricBareIconButton(
                icon = Icons.Rounded.SkipNext,
                contentDescription = "下一首",
                tint = sp.inkPrimary,
                iconSize = if (compact) 26.dp else 28.dp,
                touchSize = 42.dp,
                onClick = onNext,
            )
            NoLyricBareIconButton(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = "播放列表",
                tint = if (sp.isLight) sp.inkPrimary.copy(alpha = 0.84f) else Color.White.copy(alpha = 0.84f),
                iconSize = if (compact) 21.dp else 23.dp,
                touchSize = 40.dp,
                onClick = onOpenQueue,
            )
        }
    }
}

