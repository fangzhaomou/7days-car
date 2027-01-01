package com.qqmusic.car.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.util.LruCache
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.concurrent.atomic.AtomicLong
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.util.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import com.qqmusic.car.cache.AppMemoryCacheRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 物理按压微反馈（零 Modifier.composed 重组开销，基于 Compose 1.7 IndicationNodeFactory）：
 * - 列表滑动期间 0 重组、0 离屏硬件层、0 额外 State 分配；
 * - 仅在手指按下时驱动 GPU Draw 阶段矩阵缩放，抬手/取消立即回弹。
 */
private data class TactileScaleIndication(
    private val pressedScale: Float,
    private val haptic: Boolean,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        TactileScaleNode(interactionSource, pressedScale, haptic)
}

private class TactileScaleNode(
    private val interactionSource: InteractionSource,
    private val pressedScale: Float,
    private val haptic: Boolean,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    // 懒分配 Animatable：列表高速滑动期间 0 动画对象分配，仅在手指真实按下时才初始化
    private var scaleAnim: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>? = null
    private var collectJob: Job? = null
    private var animJob: Job? = null

    private fun obtainAnim(): Animatable<Float, androidx.compose.animation.core.AnimationVector1D> =
        scaleAnim ?: Animatable(1f).also { scaleAnim = it }

    override fun onAttach() {
        collectJob = coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        animJob?.cancel()
                        animJob = coroutineScope.launch {
                            // 70ms 滑动消抖：列表/画廊手指触摸准备滑屏时若在 70ms 内被滚动接管 Cancel，
                            // 直接取消且 0 Animatable 分配、0 无效重绘帧；真实点击与按压保持完整阻尼手感。
                            kotlinx.coroutines.delay(70L)
                            val anim = obtainAnim()
                            anim.animateTo(pressedScale, CarMotion.pressTween())
                        }
                    }

                    is PressInteraction.Release -> {
                        if (haptic) {
                            runCatching {
                                currentValueOf(LocalView)
                                    .performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                        }
                        animJob?.cancel()
                        val anim = scaleAnim ?: return@collect
                        if (anim.value == 1f) return@collect
                        animJob = coroutineScope.launch {
                            anim.animateTo(1f, CarMotion.pressTween())
                        }
                    }

                    is PressInteraction.Cancel -> {
                        animJob?.cancel()
                        val anim = scaleAnim ?: return@collect
                        if (anim.value == 1f) return@collect
                        animJob = coroutineScope.launch {
                            anim.animateTo(1f, CarMotion.pressTween())
                        }
                    }
                }
            }
        }
    }

    override fun onDetach() {
        animJob?.cancel()
        animJob = null
        collectJob?.cancel()
        collectJob = null
    }

    override fun ContentDrawScope.draw() {
        val s = scaleAnim?.value ?: 1f
        if (s != 1f) {
            scale(scaleX = s, scaleY = s, pivot = center) {
                this@draw.drawContent()
            }
        } else {
            drawContent()
        }
    }
}

fun Modifier.tactileClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.968f,
    haptic: Boolean = false,
    onClick: () -> Unit,
): Modifier = this.clickable(
    interactionSource = null,
    indication = TactileScaleIndication(pressedScale = pressedScale, haptic = haptic),
    enabled = enabled,
    onClick = onClick,
)

/**
 * 封面解码统一 3 档标准像素分桶（128 / 320 / 512px）：
 * - 同一首歌在列表行、播控岛、音频卡片、主页网格与全屏播放页之间大幅提升 Coil 内存缓存 Key 复用率，
 *   避免同一张图因细碎尺寸差异重复拉起多线程解码与上传 GPU 纹理。
 */
internal fun resolveCoverDecodeBucketPx(
    decodeSizeDp: Dp,
    density: Float,
    maxDecodePx: Int = 576,
): Int {
    val capPx = maxDecodePx.coerceIn(128, 640)
    val rawPx = (decodeSizeDp.value * density.coerceAtLeast(1f)).toInt().coerceAtLeast(64)
    val bucket = when {
        rawPx <= 160 -> 128
        rawPx <= 384 -> 320
        else -> 512
    }
    return bucket.coerceAtMost(capPx)
}

internal fun normalizeCarCoverUrl(url: String, targetPx: Int): String =
    if (targetPx <= 448 && url.contains("/T002R500x500M000")) {
        url.replace("/T002R500x500M000", "/T002R300x300M000")
    } else {
        url
    }

/**
 * 空闲后台错峰预热屏外封面至 Coil GPU HARDWARE 显存池（内存+GPU 换滑屏零 CPU 尖峰）：
 * - 使用与 [CarCoverImage] 100% 一致的 URL 归一化与标准像素桶 Key，保证滑入视口 100% 命中显存；
 * - 若检测到用户正在滑屏（[isBusyProvider] 为 true），立即退让暂停入队，彻底杜绝预热解码线程与 120Hz 滑屏主线程抢核！
 */
internal suspend fun preloadCarCoversToGpu(
    context: android.content.Context,
    urls: List<String>,
    bucketPx: Int = 320,
    maxCount: Int = 20,
    staggerMs: Long = 50L,
    isBusyProvider: () -> Boolean = { false },
) {
    if (urls.isEmpty()) return
    val loader = context.imageLoader
    val seen = HashSet<String>(minOf(urls.size, maxCount) * 2)
    var count = 0
    for (i in urls.indices) {
        if (count >= maxCount) break
        while (isBusyProvider()) {
            kotlinx.coroutines.delay(180L)
        }
        val raw = urls[i]
        if (raw.isBlank()) continue
        val effectiveUrl = normalizeCarCoverUrl(raw, bucketPx)
        if (!seen.add(effectiveUrl)) continue
        val req = ImageRequest.Builder(context)
            .data(effectiveUrl)
            .memoryCacheKey("$effectiveUrl#hw_$bucketPx")
            .size(bucketPx, bucketPx)
            .precision(Precision.INEXACT)
            .allowHardware(true)
            .crossfade(false)
            .build()
        loader.enqueue(req)
        count++
        if (staggerMs > 0L) kotlinx.coroutines.delay(staggerMs)
    }
}

/**
 * 车机高性能封面图组件（优先 Hardware Bitmap + 3 档显式尺寸分桶缓存键）：
 * - 通过 [resolveCoverDecodeBucketPx] 统一为 `128 / 320 / 512px` 三档分桶并写入显式 `memoryCacheKey`，
 *   确保预热与展示复用同一缓存桶，且各尺寸与 24px 软件取色彼此隔离；
 * - 设置 `allowHardware(true)` 优先请求硬件 Bitmap（实际结果视 Coil、图片格式与设备能力而定）；
 * - 默认关闭列表 crossfade，避免高速滑屏时几十张卡片持续透明混合重绘。
 */
@Composable
fun CarCoverImage(
    url: String,
    decodeSizeDp: Dp,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    crossfadeMs: Int = 0,
    maxDecodePx: Int = 576,
    placeholderColor: Color = Color.Unspecified,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val targetPx = remember(decodeSizeDp, density, maxDecodePx) {
        resolveCoverDecodeBucketPx(decodeSizeDp, density, maxDecodePx)
    }
    val effectiveUrl = remember(url, targetPx) {
        normalizeCarCoverUrl(url, targetPx)
    }
    val request = remember(effectiveUrl, targetPx, crossfadeMs) {
        ImageRequest.Builder(context)
            .data(effectiveUrl)
            .memoryCacheKey("$effectiveUrl#hw_$targetPx")
            .size(targetPx, targetPx)
            .precision(Precision.INEXACT)
            .allowHardware(true)
            .apply {
                if (crossfadeMs > 0) crossfade(crossfadeMs) else crossfade(false)
            }
            .build()
    }
    // 使用 Coil 原生 ColorPainter 占位：仅在未命中显存/加载前绘制占位底色，加载完毕后每帧仅提交单次 TextureOp（消除背后冗余 FillRectOp）
    val placeholderPainter = remember(placeholderColor) {
        if (placeholderColor != Color.Unspecified) ColorPainter(placeholderColor) else null
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        placeholder = placeholderPainter,
        error = placeholderPainter,
        contentScale = contentScale,
        modifier = modifier,
    )
}

/** 封面主氛围色进程级 LRU 缓存（扩容至 256 槽并接入统一内存缓存注册表，切回已播曲目 0ms 直接命中零重解码）。 */
private val ambientColorLruCache: LruCache<String, Color> = LruCache<String, Color>(256).also { cache ->
    AppMemoryCacheRegistry.register(
        name = "ambient_color_lru",
        isImageCache = true,
        trimToFraction = { frac -> cache.trimToSize((cache.size() * frac).toInt().coerceAtLeast(32)) },
        clearAll = { cache.evictAll() },
    )
}

/**
 * 零外部依赖的封面离散目标氛围取色器：
 * - 先查进程级 LRU 缓存，未命中时仅解码 24×24 极小缩略图在 IO 线程聚类取色；
 * - 返回离散目标色 State<Color>，供异步背景纹理烘焙层实现「每次切歌仅烘焙 1 张纹理 + GPU alpha 淡入」。
 */
@Composable
fun rememberCoverAmbientTargetColor(
    coverUrl: String?,
    fallback: Color = CarColors.BgAmbientIdle,
): State<Color> {
    val context = LocalContext.current
    val normalizedUrl = remember(coverUrl) {
        coverUrl?.let { u ->
            if (u.contains("/T002R500x500M000")) u.replace("/T002R500x500M000", "/T002R300x300M000") else u
        }
    }
    // 切歌时不先回退到深黑 fallback，保留上一首主色直至新曲取色就绪，收敛为单段跨色过渡
    val extractedState = remember {
        val cached = normalizedUrl?.takeIf { it.isNotBlank() }?.let { ambientColorLruCache.get(it) }
        mutableStateOf(cached ?: fallback)
    }

    LaunchedEffect(normalizedUrl, fallback) {
        if (normalizedUrl.isNullOrBlank()) {
            extractedState.value = fallback
            return@LaunchedEffect
        }
        ambientColorLruCache.get(normalizedUrl)?.let { hit ->
            extractedState.value = hit
            return@LaunchedEffect
        }
        val extractedColor: Color? = withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(context)
                    .data(normalizedUrl)
                    .size(24, 24)
                    .precision(Precision.INEXACT)
                    .allowHardware(false)
                    // 彻底禁用 Coil 内存缓存读写：避免 24px 软件采样图与硬件封面共享/替换内存缓存键
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .build()
                val res = context.imageLoader.execute(req)
                val bmp = ((res as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                bmp?.let { extractAtmosphericColor(it, fallback) }
            }.getOrNull()
        }
        if (extractedColor != null) {
            // 仅缓存真实提取成功的封面氛围色，弱网/失败回退色不污染缓存
            ambientColorLruCache.put(normalizedUrl, extractedColor)
            extractedState.value = extractedColor
        } else {
            extractedState.value = fallback
        }
    }
    return extractedState
}

/**
 * 零外部依赖的封面动态氛围取色器（平滑插值版，复用已有 [targetColorState]，杜绝同一页面并发两次取色解码）。
 */
@Composable
fun rememberCoverAmbientColor(
    targetColorState: State<Color>,
): State<Color> = animateColorAsState(
    targetValue = targetColorState.value,
    animationSpec = tween(durationMillis = 180, easing = CarMotion.EaseOut),
    label = "coverAmbientColor",
)

@Composable
fun rememberCoverAmbientColor(
    coverUrl: String?,
    fallback: Color = CarColors.BgAmbientIdle,
): State<Color> {
    val targetState = rememberCoverAmbientTargetColor(coverUrl = coverUrl, fallback = fallback)
    return rememberCoverAmbientColor(targetColorState = targetState)
}

private fun extractAtmosphericColor(bmp: Bitmap, fallback: Color): Color {
    val w = bmp.width.coerceAtLeast(1)
    val h = bmp.height.coerceAtLeast(1)
    var bestScore = -1f
    var bestR = 0f
    var bestG = 0f
    var bestB = 0f
    var avgR = 0f
    var avgG = 0f
    var avgB = 0f
    var count = 0

    // 12 色相桶加权聚类，寻找视觉上最饱满、非灰暗的主氛围色
    val hueSumR = FloatArray(12)
    val hueSumG = FloatArray(12)
    val hueSumB = FloatArray(12)
    val hueWeight = FloatArray(12)

    val stepX = (w / 16).coerceAtLeast(1)
    val stepY = (h / 16).coerceAtLeast(1)
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val px = bmp.getPixel(x, y)
            val r = ((px shr 16) and 0xFF) / 255f
            val g = ((px shr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            avgR += r; avgG += g; avgB += b; count++

            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val delta = maxC - minC
            val lum = 0.5f * (maxC + minC)
            val sat = if (delta < 1e-4f) 0f else delta / (1f - kotlin.math.abs(2f * lum - 1f)).coerceAtLeast(0.01f)

            if (sat > 0.16f && lum in 0.14f..0.84f) {
                var hue = when {
                    delta < 1e-4f -> 0f
                    maxC == r -> ((g - b) / delta) % 6f
                    maxC == g -> ((b - r) / delta) + 2f
                    else -> ((r - g) / delta) + 4f
                } * 60f
                if (hue < 0f) hue += 360f
                val bucket = ((hue / 30f).toInt()).coerceIn(0, 11)
                val wgt = (0.35f + sat * 1.4f) * (1f - kotlin.math.abs(lum - 0.48f))
                hueSumR[bucket] += r * wgt
                hueSumG[bucket] += g * wgt
                hueSumB[bucket] += b * wgt
                hueWeight[bucket] += wgt
            }
            x += stepX
        }
        y += stepY
    }

    for (i in 0 until 12) {
        if (hueWeight[i] > bestScore) {
            bestScore = hueWeight[i]
            if (hueWeight[i] > 0f) {
                bestR = hueSumR[i] / hueWeight[i]
                bestG = hueSumG[i] / hueWeight[i]
                bestB = hueSumB[i] / hueWeight[i]
            }
        }
    }

    if (bestScore <= 0.1f) {
        if (count <= 0) return fallback
        bestR = avgR / count
        bestG = avgG / count
        bestB = avgB / count
    }

    // 约束成深邃优雅的氛围发光色（明度 0.28..0.46，不过亮刺眼也不发灰）
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV(
        (bestR * 255f).toInt().coerceIn(0, 255),
        (bestG * 255f).toInt().coerceIn(0, 255),
        (bestB * 255f).toInt().coerceIn(0, 255),
        hsv,
    )
    hsv[1] = hsv[1].coerceIn(0.32f, 0.72f)
    hsv[2] = hsv[2].coerceIn(0.34f, 0.56f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/**
 * 分层黑曜石玻璃容器（Apple §12 Materials & Depth）：
 * - 顶部微弱高光细边（模拟曲面玻璃折射），取代厚重深蓝边框；
 * - 可叠加柔和的顶部封面氛围径向光晕。
 */
@Composable
fun CockpitGlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    containerColor: Color = CarColors.BgPanel,
    ambientGlow: Color? = null,
    ambientAlpha: Float = 0.28f,
    content: @Composable BoxScope.() -> Unit,
) {
    val rimBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.13f),
                Color.White.copy(alpha = 0.04f),
                Color.White.copy(alpha = 0.02f),
            )
        )
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .then(
                if (ambientGlow != null) {
                    Modifier.background(
                        Brush.radialGradient(
                            colors = listOf(
                                ambientGlow.copy(alpha = ambientAlpha),
                                ambientGlow.copy(alpha = ambientAlpha * 0.35f),
                                Color.Transparent,
                            ),
                            center = Offset(300f, 120f),
                            radius = 780f,
                        )
                    )
                } else {
                    Modifier
                }
            )
            .border(width = 1.dp, brush = rimBrush, shape = shape),
        content = content,
    )
}

/**
 * 磨砂玻璃胶囊切换按钮（取代厚边框 M3 FilterChip）。
 */
@Composable
fun FrostedPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = CarColors.AccentGreen,
    icon: ImageVector? = null,
    badgeText: String? = null,
    badgeColor: Color = accent,
    enabled: Boolean = true,
) {
    val spec = currentAppThemeSpec
    val bgColor by animateColorAsState(
        targetValue = when {
            selected -> accent
            else -> spec.glassFill
        },
        animationSpec = tween(180, easing = CarMotion.EaseOut),
        label = "pillBg",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            !enabled -> CarColors.TextMuted.copy(alpha = 0.5f)
            selected -> Color(0xFF042211)
            else -> CarColors.TextSecondary
        },
        animationSpec = tween(180, easing = CarMotion.EaseOut),
        label = "pillFg",
    )
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = if (selected) null else BorderStroke(0.85.dp, spec.borderSubtle),
        modifier = modifier
            .height(36.dp)
            .tactileClickable(enabled = enabled, pressedScale = 0.955f, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = label,
                color = contentColor,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!badgeText.isNullOrBlank()) {
                Text(
                    text = badgeText,
                    color = if (selected) Color(0xFF042211).copy(alpha = 0.8f) else badgeColor,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Sonner 风格底部悬浮轻提示胶囊（Emil Kowalski 招牌非阻塞反馈）：
 * - 从 scale(0.96) + 轻微上滑优雅进场，更快速度退场；
 * - 绝不阻塞下层任何触控交互。
 */
@Composable
fun SonnerFloatingToast(
    message: String,
    modifier: Modifier = Modifier,
) {
    val visible = message.isNotBlank()
    var lastMessage by remember { mutableStateOf("") }
    if (visible) lastMessage = message

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(CarMotion.enterTween(220)) +
            scaleIn(initialScale = 0.96f, animationSpec = CarMotion.enterTween(220)) +
            slideInVertically(animationSpec = CarMotion.enterTween(240)) { it / 2 },
        exit = fadeOut(CarMotion.exitTween(140)) +
            scaleOut(targetScale = 0.96f, animationSpec = CarMotion.exitTween(140)) +
            slideOutVertically(animationSpec = CarMotion.exitTween(150)) { it / 2 },
        modifier = modifier,
    ) {
        val spec = currentAppThemeSpec
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = spec.toastBg,
            border = BorderStroke(0.85.dp, spec.toastBorder),
            shadowElevation = if (spec.isLight) 8.dp else 0.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(CarColors.AccentGreen),
                )
                Text(
                    text = lastMessage,
                    color = CarColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 极简 3 柱播放状态指示器（零无限动画、0 VSync 空转）：
 * - 彻底取消 60/120Hz InfiniteTransition，避免播放音乐时后台强迫全屏 120fps 合成白烧 CPU；
 * - 播放态呈现错落跃动的高对比三柱，暂停态收敛为低平静驻三柱，静止画面真正实现 0fps 零耗电。
 */
@Composable
fun LiveAudioBars(
    isPlaying: Boolean,
    color: Color = CarColors.AccentGreen,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(width = 16.dp, height = 16.dp)) {
        val barW = size.width * 0.22f
        val gap = (size.width - barW * 3f) / 2f
        val cr = CornerRadius(barW * 0.5f, barW * 0.5f)
        val r0 = if (isPlaying) 0.58f else 0.30f
        val r1 = if (isPlaying) 0.94f else 0.46f
        val r2 = if (isPlaying) 0.72f else 0.30f
        val h0 = (size.height * r0).coerceAtLeast(3f)
        val h1 = (size.height * r1).coerceAtLeast(3f)
        val h2 = (size.height * r2).coerceAtLeast(3f)
        drawRoundRect(color = color, topLeft = Offset(0f, size.height - h0), size = Size(barW, h0), cornerRadius = cr)
        drawRoundRect(color = color, topLeft = Offset(barW + gap, size.height - h1), size = Size(barW, h1), cornerRadius = cr)
        drawRoundRect(color = color, topLeft = Offset(2f * (barW + gap), size.height - h2), size = Size(barW, h2), cornerRadius = cr)
    }
}

/**
 * 跨 Dialog 窗口透传主页面等比缩放密度的 CompositionLocal：
 * Android Compose 的 Dialog / AlertDialog 会启动独立 Window 并通过 ProvideAndroidCompositionLocals
 * 将 LocalDensity 重置回系统原生密度，导致 2.5K/3K 高分车机与平板上弹窗相对主页面缩水一半。
 * 通过该 Local 在所有弹窗根节点重新注入主画布 scaledDensity，保证弹窗与主界面比例 100% 一致。
 */
internal val LocalCarAdaptiveDensity = staticCompositionLocalOf<Density?> { null }

/** 车机桌面模式下隐藏底部系统导航栏（含三键虚拟导航条），保留边缘手势呼出，子弹窗同步继承防止闪现。 */
internal val LocalHideSystemNavigationBar = staticCompositionLocalOf { false }

/**
 * Activity 根画布全局弹窗 Portal 状态：
 * 在 Android 14~16 / HyperOS（尤其是多窗口/分屏态）中，系统独立 `Dialog` 子窗口会被 WMS 强制按 `mAppBounds`
 * 裁切顶部状态栏与底部导航栏区域，导致遮罩上下留出空隙；挂载在 Activity 最顶层根 `Box` 的全局 Portal 直接渲染在
 * 主窗口 `frame=[0,0][W,H]` 内，实现像素级 100% 顶底全铺满、横跨三栏音乐与地图、零新建窗口闪屏且不触发三键闪现。
 */
@Stable
internal class CarGlobalModalEntry(
    val id: Long,
    density: Density,
    appThemeSpec: AppThemeSpec,
    hideNavBar: Boolean,
    dismissOnBackPress: Boolean,
    dismissOnClickOutside: Boolean,
    clearSystemDim: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit,
) {
    var density by mutableStateOf(density)
    var appThemeSpec by mutableStateOf(appThemeSpec)
    var hideNavBar by mutableStateOf(hideNavBar)
    var dismissOnBackPress by mutableStateOf(dismissOnBackPress)
    var dismissOnClickOutside by mutableStateOf(dismissOnClickOutside)
    var clearSystemDim by mutableStateOf(clearSystemDim)
    var onDismissRequest by mutableStateOf(onDismissRequest)
    var content by mutableStateOf(content)
}

@Stable
internal class CarGlobalModalHostState {
    private val nextId = AtomicLong(1L)
    val entries = mutableStateListOf<CarGlobalModalEntry>()

    fun allocateId(): Long = nextId.getAndIncrement()

    fun upsert(entry: CarGlobalModalEntry) {
        if (entries.none { it.id == entry.id }) {
            entries.add(entry)
        }
    }

    fun remove(id: Long) {
        entries.removeAll { it.id == id }
    }
}

internal val LocalGlobalModalHost = staticCompositionLocalOf<CarGlobalModalHostState?> { null }

/**
 * 挂载于 `MainActivity` / `CarLauncherActivity` 根容器最顶层的全出血弹窗覆盖层（严格 0px 顶底留缝）。
 */
@Composable
internal fun GlobalModalHostOverlay(host: CarGlobalModalHostState) {
    val entries = host.entries
    if (entries.isEmpty()) return

    val topEntry = entries.lastOrNull()
    if (topEntry != null) {
        BackHandler(enabled = topEntry.dismissOnBackPress) {
            topEntry.onDismissRequest()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        entries.forEach { entry ->
            key(entry.id) {
                CompositionLocalProvider(
                    LocalDensity provides entry.density,
                    LocalCarAdaptiveDensity provides entry.density,
                    LocalAppThemeSpec provides entry.appThemeSpec,
                    LocalHideSystemNavigationBar provides entry.hideNavBar,
                ) {
                    if (entry.clearSystemDim) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            entry.content()
                        }
                    } else {
                        val fallbackScrim = if (entry.appThemeSpec.isLight) {
                            Color(0xFF0F172A).copy(alpha = 0.24f)
                        } else {
                            Color.Black.copy(alpha = 0.56f)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(fallbackScrim)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {
                                        if (entry.dismissOnClickOutside) {
                                            entry.onDismissRequest()
                                        }
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier.imePadding(),
                                contentAlignment = Alignment.Center,
                            ) {
                                entry.content()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CarScaledDialog(
    onDismissRequest: () -> Unit,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    clearSystemDim: Boolean = false,
    content: @Composable () -> Unit,
) {
    val adaptiveDensity = LocalCarAdaptiveDensity.current ?: LocalDensity.current
    val appThemeSpec = LocalAppThemeSpec.current
    val hideNavBar = LocalHideSystemNavigationBar.current
    val globalHost = LocalGlobalModalHost.current
    if (globalHost != null) {
        val entry = remember(globalHost) {
            CarGlobalModalEntry(
                id = globalHost.allocateId(),
                density = adaptiveDensity,
                appThemeSpec = appThemeSpec,
                hideNavBar = hideNavBar,
                dismissOnBackPress = dismissOnBackPress,
                dismissOnClickOutside = dismissOnClickOutside,
                clearSystemDim = clearSystemDim,
                onDismissRequest = onDismissRequest,
                content = content,
            )
        }
        SideEffect {
            if (entry.density != adaptiveDensity) entry.density = adaptiveDensity
            if (entry.appThemeSpec != appThemeSpec) entry.appThemeSpec = appThemeSpec
            if (entry.hideNavBar != hideNavBar) entry.hideNavBar = hideNavBar
            if (entry.dismissOnBackPress != dismissOnBackPress) entry.dismissOnBackPress = dismissOnBackPress
            if (entry.dismissOnClickOutside != dismissOnClickOutside) entry.dismissOnClickOutside = dismissOnClickOutside
            if (entry.clearSystemDim != clearSystemDim) entry.clearSystemDim = clearSystemDim
            entry.onDismissRequest = onDismissRequest
            entry.content = content
        }
        DisposableEffect(globalHost, entry) {
            globalHost.upsert(entry)
            onDispose {
                globalHost.remove(entry.id)
            }
        }
        return
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = dismissOnBackPress,
            dismissOnClickOutside = dismissOnClickOutside,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow, clearSystemDim, hideNavBar, appThemeSpec.isLight) {
            dialogWindow?.let { window ->
                // 禁用系统默认 Dialog 窗体进出场动画，避免 Android 11 车机首尾帧闪黑/跳动
                window.setWindowAnimations(0)
                // 100% 边到边穿透顶部状态栏与底部导航栏，确保无全局宿主兜底态同样零露缝
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                )
                window.addFlags(
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                        WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
                )
                @Suppress("DEPRECATION")
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    @Suppress("DEPRECATION")
                    window.isStatusBarContrastEnforced = false
                    window.isNavigationBarContrastEnforced = false
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    window.attributes = window.attributes.apply {
                        fitInsetsTypes = 0
                        fitInsetsSides = 0
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    }
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                if (clearSystemDim) {
                    // 自绘暗幕弹窗关闭系统 FLAG_DIM_BEHIND，彻底杜绝双重暗幕与退场硬闪
                    window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    window.setDimAmount(0f)
                }
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = appThemeSpec.isLight
                    isAppearanceLightNavigationBars = appThemeSpec.isLight
                    if (hideNavBar) {
                        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        hide(WindowInsetsCompat.Type.navigationBars())
                    }
                }
            }
            onDispose {}
        }
        CompositionLocalProvider(
            LocalDensity provides adaptiveDensity,
            LocalAppThemeSpec provides appThemeSpec,
            LocalHideSystemNavigationBar provides hideNavBar,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                content()
            }
        }
    }
}

/**
 * 轻量原生 GPU 硬件圆角描边（替代卡片高频使用的 `Modifier.border(RoundedCornerShape)`）：
 * - 通过 `drawWithCache` 缓存圆角半径与 Stroke，直接下发单条 Skia 原生 `drawRoundRect` 分析型抗锯齿描边，
 *   减少双圆角差集 Path 描边引发的额外 StencilAttachment 分配与软光栅开销。
 */
internal fun Modifier.fastRoundRectBorder(
    width: Dp,
    color: Color,
    radius: Dp,
): Modifier = drawWithCache {
    val strokePx = width.toPx()
    val half = strokePx * 0.5f
    val r = (radius.toPx() - half).coerceAtLeast(0f)
    val cr = CornerRadius(r, r)
    val topLeft = Offset(half, half)
    val rectSize = Size(
        (size.width - strokePx).coerceAtLeast(0f),
        (size.height - strokePx).coerceAtLeast(0f),
    )
    val stroke = Stroke(width = strokePx)
    onDrawWithContent {
        drawContent()
        drawRoundRect(
            color = color,
            topLeft = topLeft,
            size = rectSize,
            cornerRadius = cr,
            style = stroke,
        )
    }
}

/**
 * 统一「1:1 向下滑动关闭」弹窗作用域：
 * - `pullHandleModifier` 挂在顶部拉手条/标题区，任意向下拖动 1:1 跟手平移并支持高速下甩飞出关闭；
 * - 外层已自动挂载 `NestedScrollConnection`，内部 `LazyColumn` / `verticalScroll` 滚动到顶后继续向下拉即可无缝拖走关闭；
 * - 仅监听竖向位移，绝不抢占内部横向滑块（如 `CarPropertySlider`）或横向滚动栏；
 * - `isDraggingProvider` 延迟到顶部 `PullDismissGrabber` 叶子读取，避免拖拽态切换触发整棵压屏窗树重组。
 */
@Stable
internal class PullDismissScope(
    val pullHandleModifier: Modifier,
    val isDraggingProvider: () -> Boolean,
    val dismissAnimated: () -> Unit,
    val isEnterSettled: Boolean = true,
    val isCoveredByUpperSheet: Boolean = false,
)

/**
 * 统一极简苹果风下拉关闭把手条（轻点亦可关闭，拖拽时优雅加宽提亮；被上层叠卡覆盖时柔和淡出避免双横杠重影）。
 */
@Composable
internal fun PullDismissGrabber(
    scope: PullDismissScope,
    modifier: Modifier = Modifier,
) {
    val isLight = currentAppThemeSpec.isLight
    val dragging = scope.isDraggingProvider()
    val barWidth by animateDpAsState(
        targetValue = if (dragging) 54.dp else 40.dp,
        animationSpec = CarMotion.enterTween(140),
        label = "pullGrabberW",
    )
    val barAlpha by animateFloatAsState(
        targetValue = if (scope.isCoveredByUpperSheet) 0f else 1f,
        animationSpec = CarMotion.enterTween(160),
        label = "pullGrabberAlpha",
    )
    val barColor by animateColorAsState(
        targetValue = if (isLight) {
            Color(0xFF0F172A).copy(alpha = if (dragging) 0.52f else 0.20f)
        } else {
            Color.White.copy(alpha = if (dragging) 0.84f else 0.30f)
        },
        animationSpec = CarMotion.enterTween(140),
        label = "pullGrabberCol",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(scope.pullHandleModifier)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = scope.dismissAnimated,
            )
            .padding(top = 8.dp, bottom = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(barWidth)
                .height(4.dp)
                .graphicsLayer { alpha = barAlpha }
                .clip(CircleShape)
                .background(barColor),
        )
    }
}

/**
 * 全站唯一标准压屏窗内容脚手架（搭配 [CarStackedBottomSheetLayer] 统一使用）：
 * - 统一顶部居中苹果风拖拽抓手条 [PullDismissGrabber]（拖拽实时加宽提亮，轻点可关闭）；
 * - 统一标题（可选副标题）+ 右上标准圆形关闭钮，整块顶栏自带 1:1 跟手下拉手势；
 * - 后续所有新压屏窗直接复用本组件 + [CarStackedBottomSheetLayer]，即可天然保证全站高度、圆角、景深与防误触手感 100% 一致。
 */
@Composable
internal fun CarStandardBottomSheetScaffold(
    title: String,
    pullScope: PullDismissScope,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val spec = currentAppThemeSpec
    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(pullScope.pullHandleModifier),
        ) {
            PullDismissGrabber(scope = pullScope)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 14.dp, top = 2.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        color = CarColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            color = CarColors.TextMuted,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(PlayerChromeTokens.TopControlHeight)
                        .clip(CircleShape)
                        .background(spec.glassFillStrong)
                        .border(0.75.dp, spec.borderSubtle, CircleShape)
                        .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = pullScope.dismissAnimated),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = CarColors.TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        HorizontalDivider(color = spec.dividerFaint, thickness = 0.75.dp)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            content = content,
        )
    }
}

/**
 * 100% 不透明实底氛围压屏窗底板（drawWithCache 缓存 GPU Gradient Shader，拖动/滚动 0 Brush 对象分配）：
 * - 先以纯黑曜石实底封死底层，再叠加 100% 不透明的封面/主题深邃氛围渐变与柔和顶部微光。
 */
internal fun Modifier.opaqueAmbientSheetBackground(
    ambientColorState: State<Color>,
    nowPlayingTheme: NowPlayingTheme,
    isFromNowPlaying: Boolean,
    appThemeSpec: AppThemeSpec = ObsidianDarkThemeSpec,
    stageBackgroundOverride: StageBackgroundOverride = StageBackgroundOverride.NONE,
): Modifier = drawWithCache {
    if (appThemeSpec.isLight || stageBackgroundOverride == StageBackgroundOverride.FIXED_LIGHT) {
        return@drawWithCache onDrawBehind { drawFixedLightStageBackdrop() }
    }
    if (stageBackgroundOverride == StageBackgroundOverride.FIXED_DARK) {
        return@drawWithCache onDrawBehind { drawFixedDarkStageBackdrop() }
    }
    val c = ambientColorState.value.copy(alpha = 1f)
    val primaryBrush: Brush
    val glowBrush: Brush
    val glowRadius: Float
    if (isFromNowPlaying) {
        when (nowPlayingTheme) {
            NowPlayingTheme.OCEAN_HORIZON -> {
                val top = lerp(c, Color(0xFF0E1D2E), 0.72f).copy(alpha = 1f)
                val bot = lerp(c, Color(0xFF070F1A), 0.86f).copy(alpha = 1f)
                primaryBrush = Brush.verticalGradient(listOf(top, bot))
                glowRadius = size.maxDimension * 0.55f
                glowBrush = Brush.radialGradient(
                    colors = listOf(c.copy(alpha = 0.20f), Color.Transparent),
                    center = Offset(size.width * 0.22f, 0f),
                    radius = glowRadius,
                )
            }
            NowPlayingTheme.APPLE_FROSTED -> {
                val top = lerp(c, Color(0xFF28272E), 0.78f).copy(alpha = 1f)
                val mid = lerp(c, Color(0xFF1A1B22), 0.84f).copy(alpha = 1f)
                val bot = lerp(c, Color(0xFF121319), 0.90f).copy(alpha = 1f)
                primaryBrush = Brush.linearGradient(
                    colors = listOf(top, mid, bot),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                glowRadius = size.maxDimension * 0.50f
                glowBrush = Brush.radialGradient(
                    colors = listOf(c.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(size.width * 0.24f, 0f),
                    radius = glowRadius,
                )
            }
            NowPlayingTheme.COVER_FLOW_3D -> {
                val top = lerp(c, Color(0xFF0E1A26), 0.78f).copy(alpha = 1f)
                primaryBrush = Brush.verticalGradient(listOf(top, Color(0xFF070C12)))
                glowRadius = size.maxDimension * 0.56f
                glowBrush = Brush.radialGradient(
                    colors = listOf(lerp(c, Color(0xFF1F4B63), 0.40f).copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(size.width * 0.24f, 0f),
                    radius = glowRadius,
                )
            }
            NowPlayingTheme.DARK_VINYL -> {
                val top = lerp(c, Color(0xFF17181E), 0.86f).copy(alpha = 1f)
                primaryBrush = Brush.verticalGradient(listOf(top, Color(0xFF0B0C10)))
                glowRadius = size.maxDimension * 0.52f
                glowBrush = Brush.radialGradient(
                    colors = listOf(lerp(c, Color(0xFFB58A4A), 0.45f).copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(size.width * 0.26f, 0f),
                    radius = glowRadius,
                )
            }
            NowPlayingTheme.EXPRESSIVE_WAVE -> {
                val top = lerp(c, Color(0xFF191B24), 0.88f).copy(alpha = 1f)
                primaryBrush = Brush.verticalGradient(listOf(top, Color(0xFF0E0F15)))
                glowRadius = size.maxDimension * 0.50f
                glowBrush = Brush.radialGradient(
                    colors = listOf(c.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(size.width * 0.20f, 0f),
                    radius = glowRadius,
                )
            }
            NowPlayingTheme.AIR_GALLERY -> {
                val top = lerp(c, Color(0xFF101927), 0.78f).copy(alpha = 1f)
                primaryBrush = Brush.verticalGradient(listOf(top, Color(0xFF090E17)))
                glowRadius = size.maxDimension * 0.58f
                glowBrush = Brush.radialGradient(
                    colors = listOf(lerp(c, Color(0xFF5D92B4), 0.50f).copy(alpha = 0.24f), Color.Transparent),
                    center = Offset(size.width * 0.22f, 0f),
                    radius = glowRadius,
                )
            }
            NowPlayingTheme.CLASSIC_STAGE,
            NowPlayingTheme.SODA_CLEAN -> {
                val top = lerp(c, Color(0xFF1E1018), 0.62f).copy(alpha = 1f)
                val mid = lerp(c, Color(0xFF150C12), 0.76f).copy(alpha = 1f)
                val bot = lerp(c, Color(0xFF0E080C), 0.88f).copy(alpha = 1f)
                primaryBrush = Brush.verticalGradient(listOf(top, mid, bot))
                glowRadius = size.maxDimension * 0.52f
                glowBrush = Brush.radialGradient(
                    colors = listOf(c.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(size.width * 0.16f, 0f),
                    radius = glowRadius,
                )
            }
        }
    } else if (appThemeSpec.isFrosted) {
        val top = lerp(c, appThemeSpec.sheetOpaqueTop, 0.88f).copy(alpha = 1f)
        val mid = appThemeSpec.sheetOpaqueMid.copy(alpha = 1f)
        val bot = appThemeSpec.sheetOpaqueBottom.copy(alpha = 1f)
        primaryBrush = Brush.linearGradient(
            colors = listOf(top, mid, bot),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        glowRadius = size.maxDimension * 0.56f
        glowBrush = Brush.radialGradient(
            colors = listOf(
                lerp(c, appThemeSpec.backdropMistPrimary, 0.60f).copy(alpha = 0.18f),
                Color.Transparent,
            ),
            center = Offset(size.width * 0.20f, 0f),
            radius = glowRadius,
        )
    } else {
        val top = lerp(c, appThemeSpec.sheetOpaqueTop, 0.86f).copy(alpha = 1f)
        val bot = appThemeSpec.sheetOpaqueBottom.copy(alpha = 1f)
        primaryBrush = Brush.verticalGradient(listOf(top, bot))
        glowRadius = size.maxDimension * 0.50f
        glowBrush = Brush.radialGradient(
            colors = listOf(c.copy(alpha = 0.16f), Color.Transparent),
            center = Offset(size.width * 0.18f, 0f),
            radius = glowRadius,
        )
    }
    // primaryBrush 全部色标 alpha == 1f（100% 不透明），无需先画一遍冗余整屏 baseFill；
    // glowBrush 圆心在 y = 0，仅绘制有效半径内的顶部区域，避免对下方全透明像素白做整屏 Alpha 混合。
    val glowDrawHeight = glowRadius.coerceAtMost(size.height)
    onDrawBehind {
        drawRect(primaryBrush)
        if (glowDrawHeight > 0.5f) {
            drawRect(brush = glowBrush, size = Size(size.width, glowDrawHeight))
        }
    }
}

/**
 * iOS 18 风格「固定直抵顶部安全区 × 多层物理叠加」底部弹窗层（用于内容较多的专辑 / 歌手 / 全景声面板）：
 * - 无论内容多少，容器一律固定拉满至靠近屏幕最顶部（单层距顶 ~22dp，双层顶层距顶 ~36dp），绝不因内容少而缩半高；
 * - 顶角大圆角（28dp）+ 底边贴齐屏幕底缘 + 顶部高光冰霜描边；
 * - 支持 1:1 实时叠层物理联动：当上方叠加 L2 弹窗时，底层 L1 自动按 L2 展开/拖拽进度实时缩至 scaleX = 0.935、
 *   上浮露出 ~18dp 圆角玻璃顶边并柔暗；下滑拖走 L2 时 L1 1:1 弹性回弹至 1.0；
 * - 顶部拉手/顶栏及内部列表滑到顶后 1:1 跟手下滑关闭，点击顶部露出暗幕或横屏两侧遮罩也可快速收起。
 */
/** 标记当前压屏窗容器是否需要自动避让系统状态栏与底部手势栏（全屏/三栏为 true，独立浮窗内为 false）。 */
internal val LocalEdgeToEdgeSheetInsets = staticCompositionLocalOf { true }

/** 标记当前压屏窗内容区应避让的横向物理边缘安全区（例如三栏音乐在最右时避让 End，中间时为 0）。 */
internal val LocalEdgeToEdgeSheetHorizontalInsets = staticCompositionLocalOf { WindowInsets(0, 0, 0, 0) }

/** 当上层桌面弹卡（如 CarPlay 设备管理面板）展示时，临时暂停下层音乐区全部 BackHandler，保证返回键优先关闭上层弹卡。 */
internal val LocalSuppressInnerBackHandler = staticCompositionLocalOf { false }

@Composable
internal fun CarStackedBottomSheetLayer(
    stackIndex: Int,
    isTopLayer: Boolean,
    ambientColorState: State<Color>,
    nowPlayingTheme: NowPlayingTheme,
    isFromNowPlaying: Boolean,
    aboveProgressProvider: () -> Float,
    onProgressChanged: (Float) -> Unit,
    onDismissRequest: () -> Unit,
    isNestedInDirectSheet: Boolean = false,
    isSuspended: Boolean = false,
    content: @Composable BoxScope.(PullDismissScope, Boolean) -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val latestOnDismiss by rememberUpdatedState(onDismissRequest)
    val latestOnProgress by rememberUpdatedState(onProgressChanged)

    var viewportHeightPx by remember { mutableFloatStateOf(with(density) { 800.dp.toPx() }) }
    val offsetY = remember { Animatable(with(density) { 900.dp.toPx() }) }
    var hasEntered by remember { mutableStateOf(false) }
    var enterSettled by remember { mutableStateOf(false) }
    var enterAnimJob by remember { mutableStateOf<Job?>(null) }
    // 不在压屏窗顶层解包读取 isDraggingState，由顶部拉手叶子按需读取，杜绝触顶滑动触发整棵内容树重组
    val isDraggingState = remember { mutableStateOf(false) }
    var isDismissing by remember { mutableStateOf(false) }
    val dismissThresholdPct = LocalSheetDismissThresholdPct.current
    val latestDismissPct by rememberUpdatedState(dismissThresholdPct)
    val maxUpRubberPx = with(density) { 14.dp.toPx() }
    val behindLiftPx = with(density) { 5.dp.toPx() }

    // 进场丝滑上推至顶（250ms 动画期间先呈现轻盈顶栏与骨架，动画完全落位后再通知重内容分批挂载）；
    // 任意拖拽起手可 0 延迟取消 enterAnimJob 打断入场动画，并通过 finally + 回弹收尾 + snapshotFlow 三重保障确保回到顶后必触发 enterSettled。
    LaunchedEffect(Unit) {
        if (!hasEntered) {
            hasEntered = true
            offsetY.snapTo(viewportHeightPx.coerceAtLeast(with(density) { 420.dp.toPx() }))
            enterAnimJob = launch {
                try {
                    offsetY.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 250, easing = CarMotion.EaseOut),
                    )
                } finally {
                    if (!isDismissing && !isDraggingState.value && offsetY.value <= 1f) {
                        enterSettled = true
                    }
                }
            }
        }
    }

    // 通过 snapshotFlow + distinctUntilChanged 在协程中订阅位移，彻底消除进场与拖动 250ms 内每帧触发压屏窗整棵子树重组！
    LaunchedEffect(Unit) {
        snapshotFlow {
            val h = viewportHeightPx.coerceAtLeast(1f)
            val off = offsetY.value
            val p = (1f - (off / h)).coerceIn(0f, 1f)
            Pair(p, hasEntered && !isDismissing && !isDraggingState.value && off <= 1f)
        }.distinctUntilChanged().collect { (openProgress, settledAtTop) ->
            latestOnProgress(openProgress)
            if (settledAtTop && !enterSettled) {
                enterSettled = true
            }
        }
    }

    val triggerDismiss: (Float) -> Unit = { velocityY ->
        if (!isDismissing) {
            isDismissing = true
            isDraggingState.value = false
            coroutineScope.launch {
                val target = viewportHeightPx.coerceAtLeast(offsetY.value + 320f)
                val duration = if (velocityY > 1300f) 160 else 220
                offsetY.animateTo(
                    targetValue = target,
                    animationSpec = tween(durationMillis = duration, easing = CarMotion.EaseOut),
                )
                latestOnProgress(0f)
                latestOnDismiss()
            }
        }
    }

    // 退场期间保持 BackHandler 启用并消费连按返回事件（防止 160~220ms 退场间隙穿透到下层窗口）；挂起态或上层桌面弹卡打开时暂停。
    val suppressInnerBack = LocalSuppressInnerBackHandler.current
    BackHandler(enabled = !isSuspended && !suppressInnerBack && isTopLayer) {
        triggerDismiss(0f)
    }

    val settleDrag: (Float) -> Unit = { velocityY ->
        isDraggingState.value = false
        val shouldClose = SheetPullDismissConfig.shouldDismiss(
            offsetPx = offsetY.value,
            velocityYPxPerSec = velocityY,
            viewportHeightPx = viewportHeightPx,
            density = density,
            pct = latestDismissPct,
        )
        if (shouldClose) {
            triggerDismiss(velocityY)
        } else if (!isDismissing) {
            coroutineScope.launch {
                try {
                    offsetY.animateTo(
                        targetValue = 0f,
                        animationSpec = CarMotion.snappySpring(),
                    )
                } finally {
                    if (!isDismissing && offsetY.value <= 1f) {
                        enterSettled = true
                    }
                }
            }
        }
    }

    val pullHandleModifier = remember(isTopLayer, isSuspended, dismissThresholdPct) {
        Modifier.pointerInput(isTopLayer, isSuspended, dismissThresholdPct) {
            if (!isTopLayer || isSuspended) return@pointerInput
            val velocityTracker = VelocityTracker()
            detectVerticalDragGestures(
                onDragStart = {
                    if (isDismissing) return@detectVerticalDragGestures
                    enterAnimJob?.cancel()
                    isDraggingState.value = true
                    velocityTracker.resetTracking()
                },
                onVerticalDrag = { change, dragAmount ->
                    if (isDismissing) return@detectVerticalDragGestures
                    change.consume()
                    velocityTracker.addPosition(
                        change.uptimeMillis,
                        Offset(change.position.x, change.position.y + offsetY.value),
                    )
                    val nextRaw = offsetY.value + dragAmount
                    val clamped = if (nextRaw < 0f) {
                        (nextRaw * 0.18f).coerceAtLeast(-maxUpRubberPx)
                    } else {
                        nextRaw
                    }
                    coroutineScope.launch { offsetY.snapTo(clamped) }
                },
                onDragEnd = {
                    settleDrag(velocityTracker.calculateVelocity().y)
                },
                onDragCancel = {
                    settleDrag(0f)
                },
            )
        }
    }

    val nestedPullConnection = remember(isTopLayer, isSuspended, dismissThresholdPct) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!isTopLayer || isSuspended || isDismissing || source != NestedScrollSource.UserInput) return Offset.Zero
                if (offsetY.value > 0.5f && available.y < 0f) {
                    enterAnimJob?.cancel()
                    val next = (offsetY.value + available.y).coerceAtLeast(0f)
                    val consumedY = next - offsetY.value
                    if (next <= 0.5f && isDraggingState.value) {
                        isDraggingState.value = false
                    }
                    coroutineScope.launch { offsetY.snapTo(next) }
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!isTopLayer || isSuspended || isDismissing || source != NestedScrollSource.UserInput) return Offset.Zero
                if (available.y > 0.5f) {
                    enterAnimJob?.cancel()
                    val next = (offsetY.value + available.y).coerceAtLeast(0f)
                    if (next > 0.5f && !isDraggingState.value) {
                        isDraggingState.value = true
                    }
                    coroutineScope.launch { offsetY.snapTo(next) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!isTopLayer || isSuspended) return Velocity.Zero
                if (offsetY.value > 0.5f) {
                    settleDrag(available.y)
                    return available
                }
                if (isDraggingState.value) {
                    isDraggingState.value = false
                }
                if (hasEntered && !isDismissing && !enterSettled) {
                    enterSettled = true
                }
                return Velocity.Zero
            }
        }
    }

    val pullScope = remember(pullHandleModifier, isTopLayer, enterSettled) {
        PullDismissScope(
            pullHandleModifier = pullHandleModifier,
            isDraggingProvider = { isDraggingState.value },
            dismissAnimated = { triggerDismiss(0f) },
            isEnterSettled = enterSettled,
            isCoveredByUpperSheet = !isTopLayer,
        )
    }

    // 四角对称 28dp 圆角优先走 Android HWUI 硬件 Outline.setRoundRect，减少非对称圆角路径裁剪与软光栅；
    // 容器底部向下多延伸 28dp 藏于视口外，无论静止、上拉橡皮筋（14dp）还是叠层缩放，底部圆角均不可见。
    val sheetCornerDp = 28.dp
    val sheetShape = remember { RoundedCornerShape(sheetCornerDp) }
    val appThemeSpec = currentAppThemeSpec
    val applyEdgeInsets = LocalEdgeToEdgeSheetInsets.current
    val horizontalEdgeInsets = LocalEdgeToEdgeSheetHorizontalInsets.current
    val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
    val statusTopInsetDp = if (applyEdgeInsets) {
        WindowInsets.statusBars.union(WindowInsets.displayCutout).asPaddingValues().calculateTopPadding()
    } else {
        0.dp
    }
    val navBottomInsetDp = if (applyEdgeInsets) {
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    } else {
        0.dp
    }
    val horizontalPad = if (applyEdgeInsets) horizontalEdgeInsets.asPaddingValues() else androidx.compose.foundation.layout.PaddingValues(0.dp)
    val startSafeInsetDp = horizontalPad.calculateStartPadding(layoutDirection)
    val endSafeInsetDp = horizontalPad.calculateEndPadding(layoutDirection)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { if (it.height > 0) viewportHeightPx = it.height.toFloat() },
    ) {
        val isCompact = maxWidth < 600.dp
        // 压屏窗顶缘全站统一高度标准：
        // - 常规全屏宿主：L1 为「状态栏 + 10.dp」，L2 叠加为「状态栏 + 26.dp」（固定 16.dp 叠卡露顶）；
        // - 嵌套在桌面 L1 压屏窗内（外层已距状态栏 10.dp 且 statusTopInsetDp = 0.dp）：
        //   首层即作为 L2 距外层顶边 16.dp（屏幕绝对位置严格对齐「状态栏 + 26.dp」，零像素偏差）。
        val topInset = statusTopInsetDp + when {
            isNestedInDirectSheet -> 16.dp + 16.dp * stackIndex.coerceIn(0, 1)
            else -> 10.dp + 16.dp * stackIndex.coerceIn(0, 2)
        }

        // 独立暗幕遮罩（亮色使用轻透柔和灰雾，暗色保持沉稳景深遮罩；
        // 压屏窗 100% 贴顶静止且无上层缩放时，仅混合顶部露出条带，避免在实底压屏窗背后白做整屏 Alpha 混合）
        if (stackIndex == 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val h = viewportHeightPx.coerceAtLeast(1f)
                        val off = offsetY.value
                        val p = (1f - (off / h)).coerceIn(0f, 1f)
                        if (p <= 0.002f) return@drawBehind
                        val scrimColor = if (appThemeSpec.isLight) {
                            Color.Black.copy(alpha = 0.045f * p)
                        } else {
                            Color.Black.copy(alpha = 0.42f * p)
                        }
                        val sheetCoversLower = off <= 0.5f && (isTopLayer || aboveProgressProvider() <= 0.002f)
                        if (sheetCoversLower) {
                            val exposedH = (topInset.toPx() + sheetCornerDp.toPx() + 4.dp.toPx()).coerceAtMost(size.height)
                            drawRect(color = scrimColor, size = Size(size.width, exposedH))
                        } else {
                            drawRect(color = scrimColor)
                        }
                    }
                    .then(
                        if (isTopLayer) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { triggerDismiss(0f) },
                            )
                        } else {
                            Modifier
                        }
                    ),
            )
        } else if (isTopLayer) {
            // L2 顶层点击上方露出的 L1 顶边或顶部区域即可收起 L2 回到 L1
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { triggerDismiss(0f) },
                    ),
            )
        }

        // 压屏窗主体：全尺寸左右 100% 满宽贴边 + 底缘全出血贴底（零底部黑边）+ 100% 不透明实底
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = topInset)
                .fillMaxWidth()
                .fillMaxHeight()
                .layout { measurable, constraints ->
                    val bleedPx = sheetCornerDp.roundToPx()
                    val expandedH = constraints.maxHeight + bleedPx
                    val placeable = measurable.measure(
                        constraints.copy(minHeight = expandedH, maxHeight = expandedH),
                    )
                    layout(placeable.width, constraints.maxHeight) {
                        placeable.place(0, 0)
                    }
                }
                .graphicsLayer {
                    val cover = if (isTopLayer) 0f else aboveProgressProvider().coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    scaleX = lerp(1f, 0.935f, cover)
                    scaleY = lerp(1f, 0.985f, cover)
                    translationY = offsetY.value - behindLiftPx * cover
                    // 全屏级大压屏窗靠景深压暗幕布 + 顶部高光边框线建立层次，关闭昂贵的动态 2.5K 阴影 FBO
                    shadowElevation = 0f
                    shape = sheetShape
                    clip = true
                }
                .nestedScroll(nestedPullConnection),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isTopLayer, isSuspended, dismissThresholdPct) {
                        // 1) 兜底承接所有未被子列表/滑块/顶部拉手消费的竖直下拉手势：刚打开入场中、转圈加载中、骨架屏、空态及静态空白区均可 0 延迟 1:1 下拉关闭；
                        // 2) 作为顶层 PointerInput 节点天然拦截 hit-test 防止点击穿透到后方遮罩，且绝不在 Main pass 误消费子按钮或列表手势，亦不产生虚假无障碍节点。
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (!isTopLayer || isSuspended || isDismissing) return@awaitEachGesture
                            val touchSlop = viewConfiguration.touchSlop
                            val velocityTracker = VelocityTracker()
                            val startAbsX = down.position.x
                            val startAbsY = down.position.y + offsetY.value
                            var dragAnchorAbsY = startAbsY
                            var dragStartOffsetY = offsetY.value
                            var draggingDown = false

                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break

                                    if (!change.pressed) {
                                        if (draggingDown) {
                                            draggingDown = false
                                            change.consume()
                                            settleDrag(velocityTracker.calculateVelocity().y)
                                        }
                                        break
                                    }

                                    if (!draggingDown) {
                                        // 已被子滚动列表、顶栏拉手或横向滑块消费，直接退让绝不抢占
                                        if (change.isConsumed) break
                                        val curAbsX = change.position.x
                                        val curAbsY = change.position.y + offsetY.value
                                        val totalDx = curAbsX - startAbsX
                                        val totalDy = curAbsY - startAbsY
                                        if (totalDy > touchSlop && totalDy > abs(totalDx) * 1.15f) {
                                            draggingDown = true
                                            enterAnimJob?.cancel()
                                            isDraggingState.value = true
                                            dragAnchorAbsY = curAbsY
                                            dragStartOffsetY = offsetY.value
                                            velocityTracker.resetTracking()
                                            velocityTracker.addPosition(change.uptimeMillis, Offset(curAbsX, curAbsY))
                                            change.consume()
                                        } else if (abs(totalDx) > touchSlop * 1.15f && abs(totalDx) > abs(totalDy)) {
                                            break
                                        }
                                    } else {
                                        if (isDismissing) {
                                            draggingDown = false
                                            break
                                        }
                                        val curAbsX = change.position.x
                                        val curAbsY = change.position.y + offsetY.value
                                        change.consume()
                                        velocityTracker.addPosition(change.uptimeMillis, Offset(curAbsX, curAbsY))
                                        val nextRaw = dragStartOffsetY + (curAbsY - dragAnchorAbsY)
                                        val clamped = if (nextRaw < 0f) {
                                            (nextRaw * 0.18f).coerceAtLeast(-maxUpRubberPx)
                                        } else {
                                            nextRaw
                                        }
                                        coroutineScope.launch { offsetY.snapTo(clamped) }
                                    }
                                }
                            } finally {
                                if (draggingDown) {
                                    draggingDown = false
                                    settleDrag(0f)
                                }
                            }
                        }
                    }
                    .then(
                        if (!isTopLayer || isSuspended) Modifier.clearAndSetSemantics {} else Modifier
                    )
                    .opaqueAmbientSheetBackground(
                        ambientColorState = ambientColorState,
                        nowPlayingTheme = nowPlayingTheme,
                        isFromNowPlaying = isFromNowPlaying,
                        appThemeSpec = appThemeSpec,
                        stageBackgroundOverride = LocalStageBackgroundOverride.current,
                    )
                    .then(
                        if (appThemeSpec.isLight) {
                            // 仅绘制顶部 28dp 圆弧与顶缘细线（原生 GPU 几何图元，0 SW Path Mask 软光栅）
                            Modifier.drawWithCache {
                                val strokePx = 0.85.dp.toPx()
                                val half = strokePx * 0.5f
                                val r = sheetCornerDp.toPx().coerceAtMost(size.width * 0.5f)
                                val d = (r - half) * 2f
                                val stroke = Stroke(width = strokePx)
                                val borderColor = Color(0x1E0F172A)
                                onDrawWithContent {
                                    drawContent()
                                    drawArc(
                                        color = borderColor,
                                        startAngle = 180f,
                                        sweepAngle = 90f,
                                        useCenter = false,
                                        topLeft = Offset(half, half),
                                        size = Size(d, d),
                                        style = stroke,
                                    )
                                    drawLine(
                                        color = borderColor,
                                        start = Offset(r, half),
                                        end = Offset(size.width - r, half),
                                        strokeWidth = strokePx,
                                    )
                                    drawArc(
                                        color = borderColor,
                                        startAngle = 270f,
                                        sweepAngle = 90f,
                                        useCenter = false,
                                        topLeft = Offset(size.width - r * 2f + half, half),
                                        size = Size(d, d),
                                        style = stroke,
                                    )
                                }
                            }
                        } else {
                            Modifier
                        }
                    )
                    .padding(
                        start = startSafeInsetDp,
                        end = endSafeInsetDp,
                        bottom = navBottomInsetDp + sheetCornerDp,
                    ),
            ) {
                content(pullScope, isCompact)

                // 被上层压屏窗覆盖时施加柔和压暗蒙版（零重组，清晰衬托顶边高光与前后纸牌层次）
                if (!isTopLayer) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawBehind {
                                val cover = aboveProgressProvider().coerceIn(0f, 1f)
                                if (cover > 0.005f) {
                                    val coverColor = if (appThemeSpec.isLight) {
                                        Color.Black.copy(alpha = 0.06f * cover)
                                    } else {
                                        Color.Black.copy(alpha = 0.44f * cover)
                                    }
                                    drawRect(coverColor)
                                }
                            },
                    )
                }
            }
        }
    }
}

/**
 * 居中悬浮弹窗宿主（用于音质/母带、主题选择、加歌单、新建歌单、车型选择等轻内容弹窗）：
 * - 纯净居中悬浮卡片，**无顶部拉手条、无下滑关闭手势**；
 * - 四周均匀单层深色遮罩，**点击任意遮罩空白处直接优雅缩淡关闭**；
 * - 支持 `useInWindowOverlay = true`（挂在根布局时直接同 Activity Window 渲染，零新建 Dialog Window，
 *   彻底杜绝 Android 11 / Flyme Auto 车机创建与销毁独立窗口引发的整屏闪屏）；
 * - 常规 `useInWindowOverlay = false` 走 `CarScaledDialog(clearSystemDim = true)`，同步关闭系统窗口动画与双重暗幕。
 */
@Composable
internal fun CarCenteredGlassModal(
    onDismissRequest: () -> Unit,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    useInWindowOverlay: Boolean = false,
    content: @Composable BoxScope.(dismissAnimated: () -> Unit) -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val latestOnDismiss by rememberUpdatedState(onDismissRequest)
    val enterAnim = remember { Animatable(0f) }
    var isDismissing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        enterAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 160, easing = CarMotion.EaseOut),
        )
    }

    val dismissAnimated: () -> Unit = {
        if (!isDismissing) {
            isDismissing = true
            coroutineScope.launch {
                enterAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 120, easing = CarMotion.EaseOut),
                )
                latestOnDismiss()
            }
        }
    }

    val isLightModal = currentAppThemeSpec.isLight
    val modalBody: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val scrim = if (isLightModal) {
                        Color(0xFF0F172A).copy(alpha = 0.24f * enterAnim.value)
                    } else {
                        Color.Black.copy(alpha = 0.56f * enterAnim.value)
                    }
                    drawRect(scrim)
                }
                .then(
                    if (dismissOnClickOutside) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = dismissAnimated,
                        )
                    } else {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                    }
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .imePadding()
                    .graphicsLayer {
                        val p = enterAnim.value
                        val scale = lerp(0.96f, 1f, p)
                        scaleX = scale
                        scaleY = scale
                        alpha = p.coerceIn(0f, 1f)
                    },
                contentAlignment = Alignment.Center,
            ) {
                content(dismissAnimated)
            }
        }
    }

    val hasGlobalModalHost = LocalGlobalModalHost.current != null
    if (useInWindowOverlay && !hasGlobalModalHost) {
        BackHandler(enabled = dismissOnBackPress && !isDismissing) {
            dismissAnimated()
        }
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            modalBody()
        }
    } else {
        CarScaledDialog(
            onDismissRequest = { dismissAnimated() },
            dismissOnBackPress = dismissOnBackPress,
            dismissOnClickOutside = dismissOnClickOutside,
            clearSystemDim = true,
        ) {
            modalBody()
        }
    }
}

/**
 * 全站居中弹窗统一纯色实底色板（100% 不透明实底 + 零透明硬件阴影，根治车机 Android 11 闪屏）：
 * - 黑曜石暗夜：#151821 深曜石实底 + #1D212D 选项卡片实底 + #222735 控件实底
 * - 暗夜雾面磨砂：#232732 深烟灰实底 + #2C313E 选项卡片实底 + #303645 控件实底
 */
@Immutable
internal data class CarModalSolidPalette(
    val bg: Color,
    val border: Color,
    val divider: Color,
    val itemBg: Color,
    val controlBg: Color,
)

internal fun carModalSolidPalette(spec: AppThemeSpec): CarModalSolidPalette = when {
    spec.isLight -> CarModalSolidPalette(
        bg = Color(0xFFFFFFFF),
        border = Color(0x1C0F172A),
        divider = Color(0x120F172A),
        itemBg = Color(0xFFF3F6FB),
        controlBg = Color(0xFFE9EEF6),
    )
    spec.isFrosted -> CarModalSolidPalette(
        bg = Color(0xFF232732),
        border = Color.White.copy(alpha = 0.11f),
        divider = Color.White.copy(alpha = 0.08f),
        itemBg = Color(0xFF2C313E),
        controlBg = Color(0xFF303645),
    )
    else -> CarModalSolidPalette(
        bg = Color(0xFF151821),
        border = Color.White.copy(alpha = 0.14f),
        divider = Color.White.copy(alpha = 0.09f),
        itemBg = Color(0xFF1D212D),
        controlBg = Color(0xFF222735),
    )
}

/**
 * 全站统一居中纯色实底弹窗标准骨架（切换音质、切换播放页皮肤、界面主题、主页模式、音质顺位、登录、更新共用）：
 * - 100% 不透明纯色实底 + `shadowElevation = 0.dp` + 26dp 圆角 + 1dp 细边框（杜绝车机闪屏）；
 * - 顶部 Header（标题 + 副标题 + 右上 36dp 实底圆钮 + 发丝分隔线）与可选 `stickySubHeader` **严格吸顶不滚动**；
 * - 仅中部内容区独立滚动（默认 `scrollableBody = true`），内容再长也不影响顶部 Header 与底部 Footer；
 * - 支持 `useInWindowOverlay = true`（挂在根布局或全屏舞台时同 Activity Window 渲染，零新建 Dialog Window）。
 */
@Composable
internal fun CarStandardCenterModal(
    title: String,
    onDismissRequest: () -> Unit,
    subtitle: String? = null,
    subtitleContent: (@Composable () -> Unit)? = null,
    maxWidth: Dp = 720.dp,
    compactMaxWidth: Dp = maxWidth,
    maxHeight: Dp = 620.dp,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    showCloseButton: Boolean = true,
    useInWindowOverlay: Boolean = false,
    scrollableBody: Boolean = true,
    stickySubHeader: (@Composable () -> Unit)? = null,
    footer: (@Composable (dismissAnimated: () -> Unit) -> Unit)? = null,
    content: @Composable ColumnScope.(dismissAnimated: () -> Unit, isCompactModal: Boolean) -> Unit,
) {
    val spec = currentAppThemeSpec
    val palette = remember(spec) { carModalSolidPalette(spec) }
    val shape = RoundedCornerShape(26.dp)

    CarCenteredGlassModal(
        onDismissRequest = onDismissRequest,
        dismissOnBackPress = dismissOnBackPress,
        dismissOnClickOutside = dismissOnClickOutside,
        useInWindowOverlay = useInWindowOverlay,
    ) { dismissAnimated ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                .padding(horizontal = 20.dp, vertical = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            val viewportWidth = this@BoxWithConstraints.maxWidth
            val isCompactModal = viewportWidth < 600.dp
            val resolvedMaxWidth = if (isCompactModal) compactMaxWidth else maxWidth
            val hPad = if (isCompactModal) 18.dp else 24.dp
            val vPad = if (isCompactModal) 16.dp else 20.dp

            Surface(
                shape = shape,
                color = palette.bg,
                border = BorderStroke(1.dp, palette.border),
                shadowElevation = 0.dp,
                modifier = Modifier
                    .widthIn(max = resolvedMaxWidth)
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .clip(shape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // 1. 固定吸顶 Header（滚动内容时始终保持纹丝不动）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = hPad, end = hPad, top = vPad, bottom = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = title,
                                color = CarColors.TextPrimary,
                                fontSize = if (isCompactModal) 18.5.sp else 20.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (subtitleContent != null) {
                                subtitleContent()
                            } else if (!subtitle.isNullOrBlank()) {
                                Text(
                                    text = subtitle,
                                    color = CarColors.TextMuted,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                )
                            }
                        }
                        if (showCloseButton) {
                            Spacer(Modifier.width(12.dp))
                            Box(
                                modifier = Modifier
                                    .size(PlayerChromeTokens.TopControlHeight)
                                    .clip(CircleShape)
                                    .background(palette.controlBg)
                                    .border(
                                        0.75.dp,
                                        if (spec.isLight) Color(0x180F172A) else Color.White.copy(alpha = 0.14f),
                                        CircleShape,
                                    )
                                    .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = dismissAnimated),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "关闭",
                                    tint = if (spec.isLight) Color(0xFF334155) else Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    // 可选固定二级子头（如顺位切换分段条 / 登录方式切换条，同样固定不随正文滚走）
                    if (stickySubHeader != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = hPad, end = hPad, bottom = 12.dp),
                        ) {
                            stickySubHeader()
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.75.dp)
                            .background(palette.divider),
                    )

                    // 2. 中部独立滚动内容区（仅此处滚动，彻底与顶部 Header 和底部 Footer 隔离）
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .then(
                                if (scrollableBody) {
                                    Modifier.verticalScroll(rememberScrollState())
                                } else {
                                    Modifier
                                }
                            )
                            .padding(
                                start = hPad,
                                end = hPad,
                                top = 14.dp,
                                bottom = if (footer != null) 14.dp else vPad,
                            ),
                        verticalArrangement = Arrangement.spacedBy(if (isCompactModal) 12.dp else 14.dp),
                    ) {
                        content(dismissAnimated, isCompactModal)
                    }

                    // 3. 可选固定吸底 Footer
                    if (footer != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.75.dp)
                                .background(palette.divider),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad, vertical = 12.dp),
                        ) {
                            footer(dismissAnimated)
                        }
                    }
                }
            }
        }
    }
}

internal val LocalModalDismissAnimated = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * 统一自适应等比缩放高定居中确认/选择弹窗（100% 实底色防车机闪屏，固定标题与底栏，点击遮罩层直接关闭）。
 */
@Composable
internal fun CarScaledAlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    maxWidth: Dp = 560.dp,
) {
    val spec = currentAppThemeSpec
    val palette = remember(spec) { carModalSolidPalette(spec) }
    val shape = RoundedCornerShape(26.dp)
    CarCenteredGlassModal(onDismissRequest = onDismissRequest) { dismissAnimated ->
        CompositionLocalProvider(LocalModalDismissAnimated provides dismissAnimated) {
            Surface(
                shape = shape,
                color = palette.bg,
                border = BorderStroke(1.dp, palette.border),
                shadowElevation = 0.dp,
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                    .padding(horizontal = 24.dp, vertical = 20.dp)
                    .widthIn(max = maxWidth)
                    .fillMaxWidth()
                    .heightIn(max = 640.dp)
                    .clip(shape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        title()
                    }
                    Box(modifier = Modifier.weight(1f, fill = false)) {
                        text()
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}
