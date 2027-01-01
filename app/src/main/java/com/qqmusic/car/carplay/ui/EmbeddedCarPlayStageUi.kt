package com.qqmusic.car.carplay.ui

import android.annotation.SuppressLint
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.SurfaceTexture
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import com.qqmusic.car.ui.components.LocalPlaybackVisualActive
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.qqmusic.car.carplay.EmbeddedCarPlayConnectionStage
import com.qqmusic.car.carplay.EmbeddedCarPlayManager
import com.qqmusic.car.carplay.EmbeddedCarPlayUiState
import com.qqmusic.car.carplay.iap2.BondedPhone
import com.qqmusic.car.ui.CarColors
import com.qqmusic.car.ui.tactileClickable

/**
 * CarPlay 视频视口等比居中计算与有效区触摸映射（纯数学可单测）：
 * - 当视口与视频源宽高比差异 <= 5%（例如 2560×1600 大屏：1.205 vs 1.214 仅差 0.8%）时保持全铺满零黑边；
 * - 当视口与视频源宽高比差异 > 5%（例如 1700×1600 横中屏：0.743 vs 1.214 差 38.8%）时自动 Fit-Center 等比居中，
 *   并把 HID 触控坐标精确映射至视频有效显示区、过滤上下/左右黑边上的误触。
 */
internal data class CarPlayVideoViewportLayout(
    val scaleX: Float,
    val scaleY: Float,
    val offsetX: Float,
    val offsetY: Float,
    val contentWidth: Float,
    val contentHeight: Float,
    val letterboxed: Boolean,
)

internal object CarPlayVideoViewportMath {
    private const val ASPECT_TOLERANCE_RATIO = 0.05f

    fun computeLayout(
        viewWidth: Int,
        viewHeight: Int,
        sourceWidth: Int,
        sourceHeight: Int,
    ): CarPlayVideoViewportLayout {
        if (viewWidth <= 0 || viewHeight <= 0) {
            return CarPlayVideoViewportLayout(1f, 1f, 0f, 0f, 0f, 0f, letterboxed = false)
        }
        val vw = viewWidth.toFloat()
        val vh = viewHeight.toFloat()
        if (sourceWidth <= 0 || sourceHeight <= 0) {
            return CarPlayVideoViewportLayout(1f, 1f, 0f, 0f, vw, vh, letterboxed = false)
        }
        val viewAspect = vw / vh
        val sourceAspect = sourceWidth.toFloat() / sourceHeight.toFloat()
        val relDiff = abs(viewAspect - sourceAspect) / sourceAspect
        if (relDiff <= ASPECT_TOLERANCE_RATIO) {
            return CarPlayVideoViewportLayout(1f, 1f, 0f, 0f, vw, vh, letterboxed = false)
        }
        return if (viewAspect < sourceAspect) {
            // 视口更窄（典型如 1700×1600 横中屏）：宽铺满，高度等比缩小并垂直居中
            val contentW = vw
            val contentH = vw / sourceAspect
            val offY = (vh - contentH) * 0.5f
            CarPlayVideoViewportLayout(
                scaleX = 1f,
                scaleY = contentH / vh,
                offsetX = 0f,
                offsetY = offY,
                contentWidth = contentW,
                contentHeight = contentH,
                letterboxed = true,
            )
        } else {
            // 视口更宽：高铺满，宽度等比缩小并水平居中
            val contentH = vh
            val contentW = vh * sourceAspect
            val offX = (vw - contentW) * 0.5f
            CarPlayVideoViewportLayout(
                scaleX = contentW / vw,
                scaleY = 1f,
                offsetX = offX,
                offsetY = 0f,
                contentWidth = contentW,
                contentHeight = contentH,
                letterboxed = true,
            )
        }
    }

    /**
     * 将 TextureView 局部坐标映射到有效视频区坐标；
     * 若按下点落在 letterbox 黑边外则返回 null（禁止向 iPhone 转发黑边误触）；拖动/抬起时钳制在有效区内。
     */
    fun mapTouchToContent(
        x: Float,
        y: Float,
        layout: CarPlayVideoViewportLayout,
        isDown: Boolean,
    ): Pair<Float, Float>? {
        if (layout.contentWidth <= 1f || layout.contentHeight <= 1f) return null
        val localX = x - layout.offsetX
        val localY = y - layout.offsetY
        if (isDown && layout.letterboxed) {
            if (localX < 0f || localX > layout.contentWidth || localY < 0f || localY > layout.contentHeight) {
                return null
            }
        }
        return localX.coerceIn(0f, layout.contentWidth) to localY.coerceIn(0f, layout.contentHeight)
    }
}

@Immutable
private data class CarPlayVideoCanvasSlice(
    val waitingFirstFrame: Boolean = true,
    val videoStreamReady: Boolean = false,
    val sourceWidth: Int = 1632,
    val sourceHeight: Int = 1344,
)

/**
 * 内嵌无线 CarPlay 零拷贝硬解画布 + USB HID 绝对坐标触控宿主。
 * 采用 TextureView，与车机桌面 Compose 叠层、淡入淡出和羽化边界完美融合无 Z-order 穿透；
 * 窄切片订阅首帧与分辨率状态，首帧渲染后不再随 fps/日志触发 Compose 重组。
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
internal fun EmbeddedCarPlayVideoCanvas(
    isLight: Boolean = false,
    cornerRadius: Dp = 0.dp,
    backdropColor: Color = if (isLight) Color.White else Color(0xFF0A0D14),
    modifier: Modifier = Modifier,
) {
    val canvasSlice by remember {
        EmbeddedCarPlayManager.state
            .map { st ->
                val srcW = if (st.videoStats.width > 0) st.videoStats.width else st.config.displayPreset.widthPx
                val srcH = if (st.videoStats.height > 0) st.videoStats.height else st.config.displayPreset.heightPx
                CarPlayVideoCanvasSlice(
                    waitingFirstFrame = !st.videoStats.active || st.videoStats.totalFrames == 0L,
                    videoStreamReady = st.rtspSession.videoStreamReady,
                    sourceWidth = srcW,
                    sourceHeight = srcH,
                )
            }
            .distinctUntilChanged()
    }.collectAsState(initial = CarPlayVideoCanvasSlice())

    val activeSurfaceHolder = remember { arrayOfNulls<Surface>(1) }
    val cornerRadiusPx = with(LocalDensity.current) { cornerRadius.coerceAtLeast(0.dp).toPx() }
    val outlineProvider = remember { MutableRoundRectOutlineProvider() }
    val transformMatrix = remember { Matrix() }
    val touchActiveState = remember { booleanArrayOf(false) }

    val latestTouchEnabled by rememberUpdatedState(!canvasSlice.waitingFirstFrame && canvasSlice.videoStreamReady)
    val latestSourceW by rememberUpdatedState(canvasSlice.sourceWidth)
    val latestSourceH by rememberUpdatedState(canvasSlice.sourceHeight)

    DisposableEffect(Unit) {
        onDispose {
            touchActiveState[0] = false
            val prev = activeSurfaceHolder[0]
            activeSurfaceHolder[0] = null
            if (prev != null) {
                EmbeddedCarPlayManager.detachVideoSurface(prev, releaseSurface = true)
            }
        }
    }

    // 首帧护航：切入画面后若尚未解出首帧（如首次关键帧撞上 VPU Port Reconfigure 或 iPhone 处于静态桌面），
    // 按 700ms 节奏自动补发 forceKeyFrame（最多 6 次），确保秒出图永不卡死在加载层！
    val waitingFirstFrame = canvasSlice.waitingFirstFrame
    LaunchedEffect(waitingFirstFrame, canvasSlice.videoStreamReady) {
        if (!waitingFirstFrame || !canvasSlice.videoStreamReady) return@LaunchedEffect
        repeat(6) { idx ->
            delay(if (idx == 0) 350L else 750L)
            EmbeddedCarPlayManager.sendForceKeyFrame()
        }
    }

    val canvasBaseBg = backdropColor
    val loadingBg = if (isLight) Color.White else Color(0xFF070B14)
    val loadingTitleColor = if (isLight) Color(0xFF1E293B) else Color(0xFFD5DFEE)
    val refreshBtnBg = if (isLight) Color(0xFFF5F7FB) else Color.White.copy(alpha = 0.08f)
    val refreshBtnBorder = if (isLight) Color(0x1C0F172A) else Color.White.copy(alpha = 0.16f)
    val refreshBtnText = if (isLight) Color(0xFF0F172A) else Color(0xFFE2E8F0)

    fun applyAspectTransform(view: TextureView, viewW: Int, viewH: Int, srcW: Int, srcH: Int) {
        val layout = CarPlayVideoViewportMath.computeLayout(viewW, viewH, srcW, srcH)
        transformMatrix.reset()
        if (layout.letterboxed) {
            transformMatrix.setScale(layout.scaleX, layout.scaleY, viewW * 0.5f, viewH * 0.5f)
        }
        view.setTransform(transformMatrix)
    }

    // 外层不套标准 RoundedCornerShape.clip（避免 45° 对角线比 Apple Squircle 提前多裁 0.51px），
    // 统一由底层 canvasBaseBg + TextureView 0.85x 宽松粗裁 + 顶层 Apple 连续曲率遮罩精确成型。
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(canvasBaseBg),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TextureView(ctx).apply {
                    // TextureView 原生 Outline 仅支持标准圆弧，按 0.85x 做粗裁避免抢切连续曲率弧顶，
                    // 最终精确四角由上方 Apple 连续曲率（Squircle）纯色抗锯齿遮罩一步到位无缝贴合。
                    outlineProvider.radiusPx = cornerRadiusPx * 0.85f
                    this.outlineProvider = outlineProvider
                    clipToOutline = cornerRadiusPx > 0f
                    // 圆角裁切或横中屏等比居中时关闭 isOpaque，保证外角与留白区自然透出底层背景色
                    isOpaque = false
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                            applyAspectTransform(this@apply, w, h, latestSourceW, latestSourceH)
                            val old = activeSurfaceHolder[0]
                            val surf = Surface(st)
                            activeSurfaceHolder[0] = surf
                            EmbeddedCarPlayManager.attachVideoSurface(surf)
                            if (old != null && old !== surf) {
                                EmbeddedCarPlayManager.detachVideoSurface(old, releaseSurface = true)
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                            applyAspectTransform(this@apply, w, h, latestSourceW, latestSourceH)
                            EmbeddedCarPlayManager.sendForceKeyFrame()
                        }

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            touchActiveState[0] = false
                            val prev = activeSurfaceHolder[0]
                            activeSurfaceHolder[0] = null
                            if (prev != null) {
                                EmbeddedCarPlayManager.detachVideoSurface(prev, releaseSurface = true)
                            }
                            return true
                        }

                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                    }

                    setOnTouchListener { view, ev ->
                        // 首帧就绪前或视频流未就绪时严禁转发触摸至 iPhone（若中途失活则补发抬手复位）
                        if (!latestTouchEnabled) {
                            if (touchActiveState[0] &&
                                (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL)
                            ) {
                                touchActiveState[0] = false
                                EmbeddedCarPlayManager.onVideoTouch(0f, 0f, view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), false)
                            }
                            return@setOnTouchListener true
                        }
                        val layout = CarPlayVideoViewportMath.computeLayout(
                            viewWidth = view.width,
                            viewHeight = view.height,
                            sourceWidth = latestSourceW,
                            sourceHeight = latestSourceH,
                        )
                        val contentW = layout.contentWidth.roundToInt().coerceAtLeast(1)
                        val contentH = layout.contentHeight.roundToInt().coerceAtLeast(1)
                        when (ev.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                val mapped = CarPlayVideoViewportMath.mapTouchToContent(ev.x, ev.y, layout, isDown = true)
                                    ?: return@setOnTouchListener true
                                touchActiveState[0] = true
                                EmbeddedCarPlayManager.onVideoTouch(mapped.first, mapped.second, contentW, contentH, true)
                                true
                            }
                            MotionEvent.ACTION_MOVE -> {
                                if (!touchActiveState[0]) return@setOnTouchListener true
                                val mapped = CarPlayVideoViewportMath.mapTouchToContent(ev.x, ev.y, layout, isDown = false)
                                    ?: return@setOnTouchListener true
                                EmbeddedCarPlayManager.onVideoTouch(mapped.first, mapped.second, contentW, contentH, true)
                                true
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                if (!touchActiveState[0]) return@setOnTouchListener true
                                touchActiveState[0] = false
                                val mapped = CarPlayVideoViewportMath.mapTouchToContent(ev.x, ev.y, layout, isDown = false)
                                    ?: (0f to 0f)
                                EmbeddedCarPlayManager.onVideoTouch(mapped.first, mapped.second, contentW, contentH, false)
                                true
                            }
                            else -> false
                        }
                    }
                }
            },
            update = { view ->
                val wantClip = cornerRadiusPx > 0f
                val coarseRadius = cornerRadiusPx * 0.85f
                if (outlineProvider.radiusPx != coarseRadius) {
                    outlineProvider.radiusPx = coarseRadius
                    view.invalidateOutline()
                }
                if (view.clipToOutline != wantClip) {
                    view.clipToOutline = wantClip
                }
                if (view.width > 0 && view.height > 0) {
                    applyAspectTransform(view, view.width, view.height, latestSourceW, latestSourceH)
                }
            },
        )

        // 首帧解码前极短过渡态（通常 < 150ms），显式拦截遮罩区域触摸，仅放行「刷新画面」按钮
        AnimatedVisibility(
            visible = waitingFirstFrame,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(loadingBg)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        color = CarColors.AccentGreen,
                        strokeWidth = 2.4.dp,
                        modifier = Modifier.size(30.dp),
                    )
                    Text(
                        text = "正在呈现 CarPlay 画面…",
                        color = loadingTitleColor,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = refreshBtnBg,
                        border = BorderStroke(0.8.dp, refreshBtnBorder),
                        modifier = Modifier
                            .height(34.dp)
                            .tactileClickable(pressedScale = 0.94f, haptic = true) {
                                EmbeddedCarPlayManager.sendForceKeyFrame()
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = CarColors.AccentGreen,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "刷新画面",
                                color = refreshBtnText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }

        // Apple 连续曲率超椭圆（Continuous Corner / Squircle）四角反相遮罩：
        // 用与桌面完全一致的纯白/深色底色精确平滑覆盖四个外角（移除原 0.75dp 灰黑描边），
        // 彻底消除 Android 圆弧与 iOS 26 CarPlay 连续曲率圆角之间的微距弧度差与灰线缝隙。
        if (cornerRadiusPx > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        val inset = 0.5f
                        val innerPath = buildAppleContinuousRoundedRectPath(
                            left = inset,
                            top = inset,
                            right = (w - inset).coerceAtLeast(inset + 1f),
                            bottom = (h - inset).coerceAtLeast(inset + 1f),
                            radiusPx = cornerRadiusPx,
                        )
                        val outerPath = Path().apply {
                            addRect(Rect(-1.5f, -1.5f, w + 1.5f, h + 1.5f))
                        }
                        val cornerMaskPath = Path().apply {
                            op(outerPath, innerPath, PathOperation.Difference)
                        }
                        onDrawWithContent {
                            drawPath(path = cornerMaskPath, color = canvasBaseBg)
                        }
                    },
            )
        }
    }
}

/**
 * 构造近似 Apple iOS Continuous Corner（超椭圆 Squircle）的封闭路径：
 * 相比 Android 标准圆形圆弧（1.0×r 处突变起弧），在 1.28×r 处提前平滑起弧并在 45° 处保持 C1 曲率对称连续，
 * 微距贴合 iOS 26 CarPlay 卡片与底部 Dock 胶囊圆角。
 */
private fun buildAppleContinuousRoundedRectPath(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    radiusPx: Float,
): Path {
    val w = (right - left).coerceAtLeast(1f)
    val h = (bottom - top).coerceAtLeast(1f)
    val maxR = minOf(w, h) / 2.56f
    val r = radiusPx.coerceIn(0f, maxR)
    val ext = r * 1.28f
    val c1 = r * 0.72f
    val c2x = r * 0.08f
    val c2y = r * 0.476f
    val mid = r * 0.278f

    return Path().apply {
        // 顶边（左 -> 右）
        moveTo(left + ext, top)
        lineTo(right - ext, top)
        // 右上角（连续曲率两段对称三次贝塞尔）
        cubicTo(right - c1, top, right - c2y, top + c2x, right - mid, top + mid)
        cubicTo(right - c2x, top + c2y, right, top + c1, right, top + ext)
        // 右边（上 -> 下）
        lineTo(right, bottom - ext)
        // 右下角
        cubicTo(right, bottom - c1, right - c2x, bottom - c2y, right - mid, bottom - mid)
        cubicTo(right - c2y, bottom - c2x, right - c1, bottom, right - ext, bottom)
        // 底边（右 -> 左）
        lineTo(left + ext, bottom)
        // 左下角
        cubicTo(left + c1, bottom, left + c2y, bottom - c2x, left + mid, bottom - mid)
        cubicTo(left + c2x, bottom - c2y, left, bottom - c1, left, bottom - ext)
        // 左边（下 -> 上）
        lineTo(left, top + ext)
        // 左上角
        cubicTo(left, top + c1, left + c2x, top + c2y, left + mid, top + mid)
        cubicTo(left + c2y, top + c2x, left + c1, top, left + ext, top)
        close()
    }
}

private class MutableRoundRectOutlineProvider(
    @Volatile var radiusPx: Float = 0f,
) : ViewOutlineProvider() {
    override fun getOutline(view: View, outline: Outline) {
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return
        val r = radiusPx.coerceIn(0f, minOf(w, h) / 2f)
        if (r > 0f) {
            outline.setRoundRect(0, 0, w, h, r)
        } else {
            outline.setRect(0, 0, w, h)
        }
    }
}

/**
 * 首选无线 CarPlay 且尚未连接时的高质感等待连接页面：
 * - 深邃极光座舱氛围渐变 + 动态三层错峰无线脉冲波纹；
 * - 横向 4 节点极简连接进度轨道（MFi 3.0 -> 5GHz 热点 -> 蓝牙寻机 -> 画面就绪）；
 * - 简洁舒适的底部操作条：「先看自带地图」「重新连接」「设置」。
 */
@Composable
internal fun EmbeddedCarPlayWaitingStage(
    isLight: Boolean,
    state: EmbeddedCarPlayUiState,
    hasNativeMap: Boolean,
    nativeMapLabel: String,
    onSwitchToNativeMap: () -> Unit,
    onReconnect: () -> Unit,
    onOpenDeviceSwitcher: () -> Unit,
    onOpenCarPlaySettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stage = state.connectionStage
    val accentGreen = CarColors.AccentGreen
    val accentSky = Color(0xFF38BDF8)

    val bgBrush = if (isLight) {
        Brush.linearGradient(
            colors = listOf(Color(0xFFF5F8FD), Color(0xFFEAF0FA), Color(0xFFF2F6FC)),
            start = Offset(0f, 0f),
            end = Offset(1200f, 1200f),
        )
    } else {
        Brush.linearGradient(
            colors = listOf(Color(0xFF070B14), Color(0xFF0C1324), Color(0xFF080D18)),
            start = Offset(0f, 0f),
            end = Offset(1200f, 1200f),
        )
    }

    val inkPrimary = if (isLight) Color(0xFF0F172A) else Color(0xFFF4F7FC)
    val inkSecondary = if (isLight) Color(0xFF52627A) else Color(0xFF94A3B8)
    val inkMuted = if (isLight) Color(0xFF7B8AA2) else Color(0xFF64748B)
    val glassBg = if (isLight) Color(0xD9FFFFFF) else Color(0xB8111827)
    val glassBorder = if (isLight) Color(0x1A0F172A) else Color.White.copy(alpha = 0.11f)
    val primaryBtnBg = if (isLight) Color(0xFF0F172A) else Color(0xFFF4F7FC)
    val primaryBtnFg = if (isLight) Color.White else Color(0xFF0B1120)

    val isSearching = stage == EmbeddedCarPlayConnectionStage.PREPARING ||
        stage == EmbeddedCarPlayConnectionStage.SWITCHING ||
        stage == EmbeddedCarPlayConnectionStage.WAITING_PHONE ||
        stage == EmbeddedCarPlayConnectionStage.HANDSHAKING
    val animateRadar = isSearching && LocalPlaybackVisualActive.current

    // 仅在真实搜索且页面可见时驱动动画，并保留为 State 对象延迟至 GPU graphicsLayer/Canvas 阶段读取（0 Composable 60Hz CPU 重组）
    val wavePhaseState = if (animateRadar) {
        rememberInfiniteTransition(label = "carplay_waiting_pulse").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "wave_phase",
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    }
    val coreBreathState = if (animateRadar) {
        rememberInfiniteTransition(label = "carplay_core_breath").animateFloat(
            initialValue = 0.85f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "core_breath",
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0.7f) }
    }

    val pulseColor = when (stage) {
        EmbeddedCarPlayConnectionStage.ERROR -> Color(0xFFF59E0B)
        EmbeddedCarPlayConnectionStage.DISCONNECTED -> Color(0xFF94A3B8)
        EmbeddedCarPlayConnectionStage.HANDSHAKING,
        EmbeddedCarPlayConnectionStage.SWITCHING, -> accentSky
        else -> accentGreen
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgBrush)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        // 中心柔光氛围晕染（drawWithCache 缓存径向着色器，0 帧级 Brush 分配）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val center = Offset(size.width * 0.5f, size.height * 0.42f)
                    val glowRadius = size.minDimension * 0.44f
                    val glowBrush = Brush.radialGradient(
                        colors = listOf(
                            pulseColor.copy(alpha = if (isLight) 0.11f else 0.14f),
                            accentSky.copy(alpha = 0.05f),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = glowRadius.coerceAtLeast(1f),
                    )
                    onDrawBehind {
                        drawCircle(brush = glowBrush, radius = glowRadius, center = center)
                    }
                },
        )

        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // 顶部优雅状态小标
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = glassBg,
                border = BorderStroke(0.85.dp, glassBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .graphicsLayer { alpha = if (isSearching) coreBreathState.value else 0.7f }
                            .clip(CircleShape)
                            .background(pulseColor),
                    )
                    Text(
                        text = buildString {
                            append("无线 CarPlay")
                            state.softApInfo?.let { ap ->
                                append(" · 5GHz Ch${ap.channel}")
                                append(if (ap.internetShared) " · 共享车机网络" else " · 仅本地")
                            }
                            if (state.connectedDeviceName.isNotBlank()) {
                                append(" · ${state.connectedDeviceName}")
                            }
                        },
                        color = inkSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 居中三层雷达脉冲信号徽章
            Box(
                modifier = Modifier.size(156.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val baseR = 38.dp.toPx()
                    val maxR = size.minDimension / 2f - 4.dp.toPx()
                    if (isSearching) {
                        val phase = wavePhaseState.value
                        for (i in 0..2) {
                            val p = (phase + i / 3f) % 1f
                            val r = baseR + (maxR - baseR) * p
                            val alpha = ((1f - p) * (1f - p) * if (isLight) 0.42f else 0.50f).coerceIn(0f, 1f)
                            drawCircle(
                                color = pulseColor.copy(alpha = alpha),
                                radius = r,
                                center = center,
                                style = Stroke(width = 1.6.dp.toPx()),
                            )
                        }
                    } else {
                        drawCircle(
                            color = pulseColor.copy(alpha = 0.22f),
                            radius = baseR + 18.dp.toPx(),
                            center = center,
                            style = Stroke(width = 1.2.dp.toPx()),
                        )
                    }
                }

                // 中心玻璃态圆舱
                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                colors = if (isLight) {
                                    listOf(Color.White, Color(0xFFF1F5FB))
                                } else {
                                    listOf(Color(0xFF1A2538), Color(0xFF101828))
                                },
                            ),
                        )
                        .border(1.2.dp, pulseColor.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (stage == EmbeddedCarPlayConnectionStage.HANDSHAKING) {
                            Icons.Rounded.Wifi
                        } else {
                            Icons.Rounded.DirectionsCar
                        },
                        contentDescription = null,
                        tint = pulseColor,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }

            // 主标题与清晰引导文案
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (stage == EmbeddedCarPlayConnectionStage.SWITCHING && state.switchingToDeviceName.isNotBlank()) {
                        "正在切换至 ${state.switchingToDeviceName}…"
                    } else {
                        stage.title
                    },
                    color = inkPrimary,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = state.lastError.ifBlank { stage.subtitle },
                    color = inkSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 4 步极简横向链路进度条
            CarPlayFourStepRail(
                isLight = isLight,
                mfiDone = state.mfiReady,
                wifiDone = state.softApInfo != null,
                btDone = state.rtspSession.controlConnected ||
                    state.iap2Stage.ordinal >= com.qqmusic.car.carplay.iap2.Iap2Stage.MFI_AUTHED.ordinal,
                videoDone = state.isCarPlayConnected,
                activeStep = stage.stepIndex,
                accentColor = pulseColor,
                inkMuted = inkMuted,
            )

            Spacer(Modifier.height(4.dp))

            // 底部克制舒适的操作按钮栏
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasNativeMap) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = primaryBtnBg,
                        modifier = Modifier
                            .height(44.dp)
                            .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onSwitchToNativeMap),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Map,
                                contentDescription = null,
                                tint = primaryBtnFg,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "先看$nativeMapLabel",
                                color = primaryBtnFg,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = glassBg,
                    border = BorderStroke(0.9.dp, glassBorder),
                    modifier = Modifier
                        .height(44.dp)
                        .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onReconnect),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = inkPrimary,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = if (stage == EmbeddedCarPlayConnectionStage.DISCONNECTED) "重新连接" else "重连",
                            color = inkPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = glassBg,
                    border = BorderStroke(0.9.dp, glassBorder),
                    modifier = Modifier
                        .height(44.dp)
                        .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onOpenDeviceSwitcher),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = inkPrimary,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = "切换设备",
                            color = inkPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = glassBg,
                    border = BorderStroke(0.9.dp, glassBorder),
                    modifier = Modifier
                        .size(44.dp)
                        .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onOpenCarPlaySettings),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "无线 CarPlay 设置",
                            tint = inkSecondary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CarPlayFourStepRail(
    isLight: Boolean,
    mfiDone: Boolean,
    wifiDone: Boolean,
    btDone: Boolean,
    videoDone: Boolean,
    activeStep: Int,
    accentColor: Color,
    inkMuted: Color,
) {
    val steps = listOf(
        Triple("MFi 3.0", mfiDone, 1),
        Triple("5GHz 通道", wifiDone, 2),
        Triple("蓝牙握手", btDone, 3),
        Triple("画面就绪", videoDone, 4),
    )
    val trackIdle = if (isLight) Color(0x1E0F172A) else Color.White.copy(alpha = 0.12f)
    val labelActive = if (isLight) Color(0xFF1E293B) else Color(0xFFE2E8F0)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        steps.forEachIndexed { idx, (label, done, stepNum) ->
            val current = !done && activeStep == stepNum
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                done -> CarColors.AccentGreen
                                current -> accentColor.copy(alpha = 0.22f)
                                else -> trackIdle
                            },
                        )
                        .then(
                            if (current) Modifier.border(1.2.dp, accentColor, CircleShape)
                            else Modifier,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (done) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = Color(0xFF042211),
                            modifier = Modifier.size(13.dp),
                        )
                    } else if (current) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(accentColor),
                        )
                    }
                }
                Text(
                    text = label,
                    color = if (done || current) labelActive else inkMuted,
                    fontSize = 11.sp,
                    fontWeight = if (done || current) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
            if (idx < steps.lastIndex) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = 18.dp, start = 4.dp, end = 4.dp)
                        .height(1.5.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(if (done) CarColors.AccentGreen.copy(alpha = 0.7f) else trackIdle),
                )
            }
        }
    }
}

/**
 * 首选不是 CarPlay 时，**确认 CarPlay 真正连接成功后**弹出的高质感玻璃态提醒卡片：
 * 告别旧版死板黑绿胶囊，呈现精致层级、柔和呼吸绿光与舒适切入按钮。
 */
@Composable
internal fun EmbeddedCarPlayReadyBanner(
    isLight: Boolean,
    deviceName: String,
    headrestNaviActive: Boolean,
    onSwitchToCarPlay: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgBrush = if (isLight) {
        Brush.linearGradient(listOf(Color(0xFAFFFFFF), Color(0xF5F3F7FD)))
    } else {
        Brush.linearGradient(listOf(Color(0xF0131B2B), Color(0xEB0D1320)))
    }
    val borderColor = if (isLight) Color(0x1F0F172A) else Color.White.copy(alpha = 0.14f)
    val titleColor = if (isLight) Color(0xFF0F172A) else Color(0xFFF5F8FD)
    val subColor = if (isLight) Color(0xFF5B6B82) else Color(0xFF94A3B8)
    val closeBg = if (isLight) Color(0x0F0F172A) else Color.White.copy(alpha = 0.08f)
    val closeFg = if (isLight) Color(0xFF64748B) else Color(0xFF94A3B8)

    val visualActive = LocalPlaybackVisualActive.current
    val ringAlphaState = if (visualActive) {
        rememberInfiniteTransition(label = "cp_ready_glow").animateFloat(
            initialValue = 0.25f,
            targetValue = 0.72f,
            animationSpec = infiniteRepeatable(
                animation = tween(1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "ring_alpha",
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0.55f) }
    }

    val titleText = if (deviceName.isNotBlank()) "$deviceName · CarPlay 已连接" else "无线 CarPlay 已连接"
    val subText = if (headrestNaviActive) "轻点切入投屏 · 导航直通主驾头枕" else "轻点即可无缝切入 CarPlay 画面"

    Box(
        modifier = modifier
            .widthIn(max = 420.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(bgBrush)
            .border(1.dp, borderColor, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 呼吸绿光图标舱：独立 GPU graphicsLayer 控制呼吸框 alpha，整张横幅 0 重组
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CarColors.AccentGreen.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = ringAlphaState.value }
                        .border(1.dp, CarColors.AccentGreen, RoundedCornerShape(12.dp)),
                )
                Icon(
                    imageVector = Icons.Rounded.DirectionsCar,
                    contentDescription = null,
                    tint = CarColors.AccentGreen,
                    modifier = Modifier.size(20.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = titleText,
                    color = titleColor,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subText,
                    color = subColor,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 精致「切入」胶囊按钮
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color(0xFF22C55E), Color(0xFF16A34A)),
                        ),
                    )
                    .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onSwitchToCarPlay)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "切入",
                        color = Color(0xFF042211),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = Color(0xFF042211),
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            // 极简关闭按钮
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(closeBg)
                    .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "暂不切入",
                    tint = closeFg,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/**
 * 处于 CarPlay 实时画面时，停靠于地图区顶部居中安全区的超轻盈一体双槽微胶囊（绝不遮挡 CarPlay 左侧 Dock）：
 * - 左槽：「地图」0ms 切回自带地图（后台保持 CarPlay 与头枕导航不断线）；
 * - 右槽：「设备管理」轻点展开高质感设备切换 / 断开连接控制弹卡。
 */
@Composable
internal fun EmbeddedCarPlayFloatingControlBar(
    isLight: Boolean = false,
    nativeMapLabel: String,
    showNativeMapButton: Boolean,
    showDeviceControlButton: Boolean,
    devicePanelOpen: Boolean,
    onSwitchBackToMap: () -> Unit,
    onToggleDevicePanel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val barBg = if (isLight) Color(0xEBFFFFFF) else Color(0xCC0B101C)
    val barBorder = if (isLight) Color(0x1E0F172A) else Color.White.copy(alpha = 0.16f)
    val dividerColor = if (isLight) Color(0x1A0F172A) else Color.White.copy(alpha = 0.18f)
    val textColor = if (isLight) Color(0xFF0F172A) else Color(0xFFF1F5F9)
    val idleIconColor = if (isLight) Color(0xFF334155) else Color(0xFFE2E8F0)
    val activeSlotBg = if (isLight) Color(0x120F172A) else Color.White.copy(alpha = 0.14f)

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = barBg,
        border = BorderStroke(0.85.dp, barBorder),
        shadowElevation = 0.dp,
        modifier = modifier.height(33.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showNativeMapButton) {
                Row(
                    modifier = Modifier
                        .height(33.dp)
                        .clip(RoundedCornerShape(topStart = 999.dp, bottomStart = 999.dp))
                        .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onSwitchBackToMap)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Map,
                        contentDescription = null,
                        tint = CarColors.AccentGreen,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = nativeMapLabel.takeIf { it.length <= 4 } ?: "地图",
                        color = textColor,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }

            if (showNativeMapButton && showDeviceControlButton) {
                Box(
                    modifier = Modifier
                        .width(0.8.dp)
                        .height(15.dp)
                        .background(dividerColor),
                )
            }

            if (showDeviceControlButton) {
                Row(
                    modifier = Modifier
                        .height(33.dp)
                        .clip(RoundedCornerShape(topEnd = 999.dp, bottomEnd = 999.dp))
                        .background(if (devicePanelOpen) activeSlotBg else Color.Transparent)
                        .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onToggleDevicePanel)
                        .padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhoneIphone,
                        contentDescription = "切换或断开设备",
                        tint = if (devicePanelOpen) CarColors.AccentGreen else idleIconColor,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "设备",
                        color = textColor,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * CarPlay 设备切换与断开连接快捷控制卡片（用于投屏态右上角展开与等待页「切换设备」弹窗）：
 * - 清晰展示当前已连接设备 + 一键「断开当前连接」（优雅断开且不自动反弹重连）；
 * - 列出全部已配对 iPhone（带蓝牙在线 / iAP2 标识），单点一键无缝切换至另一台 iPhone；
 * - 底部快捷入口：重新连接 / 无线 CarPlay 设置。
 */
@Composable
internal fun EmbeddedCarPlayDeviceControlPanel(
    isLight: Boolean,
    state: EmbeddedCarPlayUiState,
    onDisconnectCurrent: () -> Unit,
    onSwitchToPhone: (BondedPhone) -> Unit,
    onRefreshPhones: () -> Unit,
    onReconnect: () -> Unit,
    onRequestCarPlayHome: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgBrush = if (isLight) {
        Brush.linearGradient(listOf(Color(0xFCFFFFFF), Color(0xF7F3F7FD)))
    } else {
        Brush.linearGradient(listOf(Color(0xF5121A2A), Color(0xF20C121E)))
    }
    val borderColor = if (isLight) Color(0x1E0F172A) else Color.White.copy(alpha = 0.14f)
    val inkPrimary = if (isLight) Color(0xFF0F172A) else Color(0xFFF4F7FC)
    val inkSecondary = if (isLight) Color(0xFF5A6B82) else Color(0xFF94A3B8)
    val rowBg = if (isLight) Color(0x0B0F172A) else Color.White.copy(alpha = 0.06f)
    val dividerColor = if (isLight) Color(0x140F172A) else Color.White.copy(alpha = 0.10f)
    val dangerRed = Color(0xFFEF4444)

    Box(
        modifier = modifier
            .widthIn(min = 310.dp, max = 380.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(bgBrush)
            .border(1.dp, borderColor, RoundedCornerShape(22.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // 标题头
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DirectionsCar,
                    contentDescription = null,
                    tint = CarColors.AccentGreen,
                    modifier = Modifier.size(19.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CarPlay 设备与连接",
                        color = inkPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (state.isCarPlayConnected) {
                            val res = if (state.videoStats.active) "${state.videoStats.width}×${state.videoStats.height}" else "投屏中"
                            "$res · ${state.config.naviAudioRoute.shortLabel}"
                        } else {
                            state.connectionStage.title
                        },
                        color = inkSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(rowBg)
                        .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onRefreshPhones),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新蓝牙列表",
                        tint = inkSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(rowBg)
                        .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = inkSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }

            // 当前已连接设备卡片 + 一键断开按钮
            if (state.isCarPlayConnected) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CarColors.AccentGreen.copy(alpha = if (isLight) 0.11f else 0.14f))
                        .border(0.9.dp, CarColors.AccentGreen.copy(alpha = 0.40f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CarColors.AccentGreen.copy(alpha = 0.20f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhoneIphone,
                            contentDescription = null,
                            tint = CarColors.AccentGreen,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = state.connectedDeviceName.ifBlank { "当前 iPhone" },
                            color = inkPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "已连接 CarPlay",
                            color = CarColors.AccentGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = dangerRed.copy(alpha = 0.15f),
                        border = BorderStroke(0.85.dp, dangerRed.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .height(32.dp)
                            .tactileClickable(enabled = !state.busy, pressedScale = 0.94f, haptic = true, onClick = onDisconnectCurrent),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LinkOff,
                                contentDescription = null,
                                tint = dangerRed,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "断开",
                                color = dangerRed,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            // 切换设备列表
            val otherOrAllPhones = remember(state.bondedPhones, state.isCarPlayConnected, state.connectedDeviceMac, state.connectedDeviceName) {
                state.bondedPhones.filterNot { phone ->
                    state.isCarPlayConnected && (
                        state.connectedDeviceMac.equals(phone.address, ignoreCase = true) ||
                            (state.connectedDeviceMac.isBlank() && state.connectedDeviceName.equals(phone.name, ignoreCase = true))
                        )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (state.isCarPlayConnected) "切换至其他已配对 iPhone" else "选择要连接的已配对 iPhone",
                    color = inkSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )

                if (otherOrAllPhones.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(rowBg)
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = if (state.isCarPlayConnected) {
                                "暂未发现其他已配对 iPhone（在车机系统蓝牙配对新手机后点右上刷新）"
                            } else {
                                "暂未读取到已配对 iPhone，请确认车机蓝牙已开启并完成配对"
                            },
                            color = inkSecondary,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 210.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        otherOrAllPhones.forEach { phone ->
                            val isSwitching = state.switchingToDeviceName.equals(phone.name, ignoreCase = true)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(rowBg)
                                    .border(0.75.dp, borderColor, RoundedCornerShape(13.dp))
                                    .tactileClickable(enabled = !state.busy, pressedScale = 0.98f, haptic = true) {
                                        onSwitchToPhone(phone)
                                    }
                                    .padding(horizontal = 11.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PhoneIphone,
                                    contentDescription = null,
                                    tint = if (phone.isAclConnected) CarColors.AccentGreen else inkSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = phone.name,
                                        color = inkPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val sub = buildList {
                                        if (phone.isAclConnected) add("蓝牙在线")
                                        if (phone.hasIap2Uuid) add("iAP2")
                                        if (isEmpty()) add(phone.address)
                                    }.joinToString(" · ")
                                    Text(
                                        text = sub,
                                        color = if (phone.isAclConnected) CarColors.AccentGreen else inkSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(9.dp),
                                    color = if (phone.isAclConnected) {
                                        CarColors.AccentGreen.copy(alpha = 0.18f)
                                    } else {
                                        rowBg
                                    },
                                    border = BorderStroke(
                                        0.75.dp,
                                        if (phone.isAclConnected) CarColors.AccentGreen.copy(alpha = 0.45f) else borderColor,
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        if (isSwitching) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(11.dp),
                                                strokeWidth = 1.6.dp,
                                                color = CarColors.AccentGreen,
                                            )
                                        }
                                        Text(
                                            text = when {
                                                isSwitching -> "切换中"
                                                state.isCarPlayConnected -> "切换"
                                                else -> "连接"
                                            },
                                            color = if (phone.isAclConnected) CarColors.AccentGreen else inkPrimary,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = dividerColor, thickness = 0.6.dp)

            // 底部快捷行
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = rowBg,
                    border = BorderStroke(0.75.dp, borderColor),
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .tactileClickable(enabled = !state.busy, pressedScale = 0.96f, haptic = true) {
                            if (state.isCarPlayConnected) onRequestCarPlayHome() else onReconnect()
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                    ) {
                        Icon(
                            imageVector = if (state.isCarPlayConnected) Icons.Rounded.Home else Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = inkPrimary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = if (state.isCarPlayConnected) "回 CarPlay 主页" else "重新连接",
                            color = inkPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = rowBg,
                    border = BorderStroke(0.75.dp, borderColor),
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onOpenSettings),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, tint = inkSecondary, modifier = Modifier.size(15.dp))
                        Text("CarPlay 设置", color = inkPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/**
 * 用户忽略提醒或从 CarPlay 临时切回自带地图后，仅在 CarPlay 依然确认连接在线时保留的极克制角落微标。
 * 一旦 CarPlay 断开即自动消失，未连接时绝不出现。
 */
@Composable
internal fun EmbeddedCarPlayConnectedCornerChip(
    isLight: Boolean,
    onSwitchToCarPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (isLight) Color(0xEBFFFFFF) else Color(0xCF0F172A)
    val border = if (isLight) Color(0x1C0F172A) else Color.White.copy(alpha = 0.15f)
    val fg = if (isLight) Color(0xFF0F172A) else Color(0xFFEAF0FA)

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(0.85.dp, border),
        modifier = modifier
            .height(32.dp)
            .tactileClickable(pressedScale = 0.93f, haptic = true, onClick = onSwitchToCarPlay),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(CarColors.AccentGreen),
            )
            Text(
                text = "CarPlay",
                color = fg,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}
