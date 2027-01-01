package com.qqmusic.car.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Point
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface as ComposeSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.qqmusic.car.navi.ActivityViewCapability
import com.qqmusic.car.navi.ActivityViewHostHandle
import com.qqmusic.car.navi.CarTaskSplitGeometry
import com.qqmusic.car.navi.CarTaskSplitHostState
import com.qqmusic.car.navi.CarTaskSplitSession
import com.qqmusic.car.navi.EmbeddedMapTarget
import com.qqmusic.car.navi.FlymeMapConstants
import com.qqmusic.car.navi.FlymeNaviBridge
import com.qqmusic.car.navi.NaviLiveState
import com.qqmusic.car.navi.NaviTurnHint
import com.qqmusic.car.navi.RootMapSession
import com.qqmusic.car.ui.tactileClickable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

enum class MapHostRenderMode {
    ACTIVITY_VIEW_LIVE,
    TASK_ORGANIZER_LIVE,
    ROOT_VIRTUAL_DISPLAY_LIVE,
    UNAVAILABLE,
}

@Immutable
data class EmbeddedMapHostState(
    val renderMode: MapHostRenderMode = MapHostRenderMode.UNAVAILABLE,
    val virtualDisplayId: Int = -1,
    val targetLabel: String = "",
    val isConnecting: Boolean = false,
    val errorMessage: String = "",
) {
    val isRealMapMode: Boolean
        get() = renderMode == MapHostRenderMode.ACTIVITY_VIEW_LIVE ||
            renderMode == MapHostRenderMode.TASK_ORGANIZER_LIVE ||
            renderMode == MapHostRenderMode.ROOT_VIRTUAL_DISPLAY_LIVE

    val isLiveMapActive: Boolean
        get() = when (renderMode) {
            MapHostRenderMode.TASK_ORGANIZER_LIVE -> virtualDisplayId >= 0 && !isConnecting && errorMessage.isBlank()
            MapHostRenderMode.ACTIVITY_VIEW_LIVE,
            MapHostRenderMode.ROOT_VIRTUAL_DISPLAY_LIVE -> virtualDisplayId > 0
            MapHostRenderMode.UNAVAILABLE -> false
        }
}

@Stable
internal class EmbeddedMapHostController {
    internal var backHandler: (() -> Unit)? = null
    internal var relaunchHandler: ((Boolean) -> Unit)? = null
    internal var parkHandler: (() -> Unit)? = null
    internal var resumeHandler: (() -> Unit)? = null
    internal var restoreStatusBarHandler: (() -> Unit)? = null

    fun sendBackKey() {
        backHandler?.invoke()
    }

    fun relaunchMap(forceRestart: Boolean = false) {
        relaunchHandler?.invoke(forceRestart)
    }

    fun parkSplitMap() {
        parkHandler?.invoke()
    }

    fun resumeSplitMap() {
        resumeHandler?.invoke()
    }

    fun restoreStatusBar() {
        restoreStatusBarHandler?.invoke()
    }
}

/**
 * 真实地图底层宿主（仅运行真实原生地图，已彻底移除 WebView 瓦片地图）：
 * 1. 领克 08 特权就绪（Android 11 + priv-app）：使用原生 160dpi Activity Context 启动 `ActivityView` 直接嵌入 `com.flyme.auto.map`；
 * 2. 已授予 Root（`su`）且装有领克原车地图 / 高德车机版 / 本机高德地图：通过 `app_process64` 创建 `TRUSTED VirtualDisplay` 渲染至 `TextureView`，
 *    原生支持 60fps 单指拖动、搜索与双指捏合缩放，跨 Android 11 ~ Android 16（含 Redmi Pad Pro / HyperOS 3.0）通吃；
 * 3. 无特权/无 Root 时呈现纯净暗雾诊断引导页（支持重新检测 Root 或直接打开本机地图 App）。
 */
@Composable
internal fun EmbeddedMapHostView(
    capability: ActivityViewCapability,
    rootGranted: Boolean?,
    embeddedTarget: EmbeddedMapTarget?,
    controller: EmbeddedMapHostController,
    onRetryProbeRoot: () -> Unit,
    onStateChanged: (EmbeddedMapHostState) -> Unit,
    modifier: Modifier = Modifier,
    preferTaskOrganizerSplit: Boolean = false,
    launcherTaskId: Int = -1,
    isSplitHostParked: Boolean = false,
    touchInteractionNonceFlow: StateFlow<Int> = remember { MutableStateFlow(0) },
    naviState: NaviLiveState = NaviLiveState(),
    onRefreshCarLocation: (() -> Pair<Int, Int>?)? = null,
    onTargetSwitchFailed: ((failedTarget: EmbeddedMapTarget, reason: String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val rawActivity = remember(context) { unwrapActivity(context) }
    val nativeDpi = remember(rawActivity, context) {
        val dm = (rawActivity ?: context.applicationContext).resources.displayMetrics
        dm.densityDpi.coerceIn(160, 360)
    }

    var activityViewError by remember { mutableStateOf("") }
    var taskSplitFallbackToVd by remember { mutableStateOf(false) }
    var rootRetryNonce by remember { mutableIntStateOf(0) }
    var virtualDisplayId by remember { mutableIntStateOf(-1) }
    var rootConnecting by remember { mutableStateOf(false) }
    var rootError by remember { mutableStateOf("") }

    val renderMode = remember(
        capability,
        rootGranted,
        embeddedTarget,
        activityViewError,
        rawActivity,
        preferTaskOrganizerSplit,
        taskSplitFallbackToVd,
    ) {
        when {
            capability.canEmbedLiveMap && activityViewError.isBlank() && rawActivity != null ->
                MapHostRenderMode.ACTIVITY_VIEW_LIVE
            CarTaskSplitGeometry.shouldUseTaskOrganizerSplit(
                rootGranted = rootGranted,
                target = embeddedTarget,
                showThreeColumn = preferTaskOrganizerSplit,
                taskSplitUnavailable = taskSplitFallbackToVd,
            ) -> MapHostRenderMode.TASK_ORGANIZER_LIVE
            rootGranted == true && embeddedTarget != null ->
                MapHostRenderMode.ROOT_VIRTUAL_DISPLAY_LIVE
            else ->
                MapHostRenderMode.UNAVAILABLE
        }
    }

    val hostState = remember(renderMode, virtualDisplayId, embeddedTarget, rootConnecting, rootError) {
        EmbeddedMapHostState(
            renderMode = renderMode,
            virtualDisplayId = virtualDisplayId,
            targetLabel = when (renderMode) {
                MapHostRenderMode.ACTIVITY_VIEW_LIVE -> "领克原车地图"
                MapHostRenderMode.TASK_ORGANIZER_LIVE -> embeddedTarget?.displayLabel ?: "领克原车地图"
                MapHostRenderMode.ROOT_VIRTUAL_DISPLAY_LIVE -> embeddedTarget?.displayLabel.orEmpty()
                MapHostRenderMode.UNAVAILABLE -> ""
            },
            isConnecting = (
                renderMode == MapHostRenderMode.ROOT_VIRTUAL_DISPLAY_LIVE ||
                    renderMode == MapHostRenderMode.TASK_ORGANIZER_LIVE
                ) && rootConnecting,
            errorMessage = when (renderMode) {
                MapHostRenderMode.ROOT_VIRTUAL_DISPLAY_LIVE,
                MapHostRenderMode.TASK_ORGANIZER_LIVE -> rootError
                else -> activityViewError
            },
        )
    }

    LaunchedEffect(hostState) {
        onStateChanged(hostState)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A101C)),
    ) {
        when (renderMode) {
            MapHostRenderMode.ACTIVITY_VIEW_LIVE -> {
                if (rawActivity != null) {
                    var activeHandle by remember { mutableStateOf<ActivityViewHostHandle?>(null) }
                    val activityViewDisposed = remember { AtomicBoolean(false) }
                    val latestTarget by rememberUpdatedState(embeddedTarget)
                    var lastActivityViewTargetKey by remember { mutableStateOf("") }

                    fun buildIntentFor(t: EmbeddedMapTarget?, displayId: Int): Intent {
                        if (t == null || t.isFlymeCarMap) {
                            return FlymeNaviBridge.buildMapLaunchIntent(displayId)
                        }
                        return Intent().apply {
                            if (t.activityName.isNotBlank()) {
                                component = ComponentName(t.packageName, t.activityName)
                            } else {
                                action = Intent.ACTION_MAIN
                                addCategory(Intent.CATEGORY_LAUNCHER)
                                `package` = t.packageName
                            }
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                        }
                    }

                    // 同一 ActivityView 实例内热切（原车地图 ↔ 自带 CarPlay），零重建、零重绘桌面壳子
                    LaunchedEffect(embeddedTarget?.packageName, embeddedTarget?.activityName, virtualDisplayId) {
                        val handle = activeHandle ?: return@LaunchedEffect
                        val id = virtualDisplayId
                        if (id <= 0) return@LaunchedEffect
                        val key = "${embeddedTarget?.packageName.orEmpty()}/${embeddedTarget?.activityName.orEmpty()}"
                        if (key == lastActivityViewTargetKey) return@LaunchedEffect
                        lastActivityViewTargetKey = key
                        handle.startActivity(buildIntentFor(embeddedTarget, id)).onFailure { err ->
                            activityViewError = "切换${embeddedTarget?.displayLabel ?: "地图"}失败：${err.message}"
                        }
                    }

                    DisposableEffect(rawActivity) {
                        activityViewDisposed.set(false)
                        controller.backHandler = null
                        controller.relaunchHandler = {
                            val id = activeHandle?.virtualDisplayId ?: -1
                            if (id > 0) {
                                activeHandle?.startActivity(buildIntentFor(latestTarget, id))
                            }
                        }
                        onDispose {
                            activityViewDisposed.set(true)
                            controller.relaunchHandler = null
                            activeHandle?.release()
                            activeHandle = null
                            virtualDisplayId = -1
                        }
                    }
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = {
                            // 关键约束：必须使用原始 160dpi Activity Context，杜绝 Compose LocalDensity 缩放污染原车地图资源匹配
                            val created = ActivityViewHostHandle.create(rawActivity)
                            val handle = created.getOrNull()
                            if (handle == null) {
                                activityViewError = created.exceptionOrNull()?.message ?: "ActivityView 创建失败"
                                View(rawActivity)
                            } else {
                                activeHandle = handle
                                handle.attachCallback(
                                    onReady = { displayId ->
                                        virtualDisplayId = displayId
                                        val cur = latestTarget
                                        lastActivityViewTargetKey = "${cur?.packageName.orEmpty()}/${cur?.activityName.orEmpty()}"
                                        handle.startActivity(buildIntentFor(cur, displayId)).onFailure { err ->
                                            activityViewError = "拉起${cur?.displayLabel ?: "原车地图"}失败：${err.message}"
                                        }
                                    },
                                    onDestroyed = {
                                        virtualDisplayId = -1
                                    },
                                    onTaskRemoved = {
                                        handle.view.postDelayed({
                                            if (activityViewDisposed.get() || activeHandle !== handle) return@postDelayed
                                            val id = handle.virtualDisplayId
                                            if (id > 0) {
                                                handle.startActivity(buildIntentFor(latestTarget, id))
                                            }
                                        }, 900L)
                                    },
                                    onError = { msg ->
                                        activityViewError = msg
                                    },
                                )
                                handle.view
                            }
                        },
                    )
                }
            }

            MapHostRenderMode.TASK_ORGANIZER_LIVE -> {
                val target = embeddedTarget!!
                TaskOrganizerSplitMapHost(
                    target = target,
                    launcherTaskId = launcherTaskId,
                    isParked = isSplitHostParked,
                    touchInteractionNonceFlow = touchInteractionNonceFlow,
                    onRefreshCarLocation = onRefreshCarLocation,
                    sessionNonce = rootRetryNonce,
                    controller = controller,
                    onConnectingChanged = { connecting -> rootConnecting = connecting },
                    onDisplayIdChanged = { id -> virtualDisplayId = id },
                    onErrorChanged = { err -> rootError = err },
                    onFallbackToVirtualDisplay = {
                        rootError = ""
                        taskSplitFallbackToVd = true
                    },
                    onRetryRequested = {
                        rootError = ""
                        rootRetryNonce += 1
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            MapHostRenderMode.ROOT_VIRTUAL_DISPLAY_LIVE -> {
                val target = embeddedTarget!!
                RootVirtualDisplayMapHost(
                    target = target,
                    nativeDpi = nativeDpi,
                    isDeferred = isSplitHostParked,
                    sessionNonce = rootRetryNonce,
                    controller = controller,
                    onConnectingChanged = { connecting -> rootConnecting = connecting },
                    onVirtualDisplayChanged = { id -> virtualDisplayId = id },
                    onErrorChanged = { err -> rootError = err },
                    onTargetSwitchFailed = onTargetSwitchFailed,
                    onRetryRequested = {
                        rootError = ""
                        rootRetryNonce += 1
                    },
                    onOpenExternalMap = { launchBestAvailableMapApp(context) },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            MapHostRenderMode.UNAVAILABLE -> {
                DisposableEffect(Unit) {
                    controller.backHandler = null
                    controller.relaunchHandler = { onRetryProbeRoot() }
                    onDispose {
                        controller.relaunchHandler = null
                    }
                }
                RealMapUnavailablePlaceholder(
                    isProbingRoot = rootGranted == null,
                    rootGranted = rootGranted == true,
                    embeddedTarget = embeddedTarget,
                    activityViewError = activityViewError,
                    onRetryProbe = onRetryProbeRoot,
                    onOpenExternalMap = { launchBestAvailableMapApp(context) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/**
 * 领克 08（Android 11）主屏 `Display #0` `TaskOrganizer` 原生分屏地图宿主：
 * - 直接在主屏将 `com.flyme.auto.map` 挂入多窗口 `rootTask` 并经 `SurfaceControl.Transaction` 像素级 1:1 投射至右侧槽位；
 * - 通过 `IActivityTaskManager.setFocusedTask(mapTaskId)` 让领克 SystemUI `SmartBarController` 命中 `mIsCurNavAPP == true`，
 *   根治底部原厂 Dock 一直显示「回到桌面」的问题；
 * - 全屏弹窗、切去 CarPlay 或桌面退后台时自动 `park` 隐身，返回前台自动 `resume`；异常时自动平滑回落至 `VirtualDisplay`。
 */
@Composable
private fun TaskOrganizerSplitMapHost(
    target: EmbeddedMapTarget,
    launcherTaskId: Int,
    isParked: Boolean,
    touchInteractionNonceFlow: StateFlow<Int>,
    onRefreshCarLocation: (() -> Pair<Int, Int>?)?,
    sessionNonce: Int,
    controller: EmbeddedMapHostController,
    onConnectingChanged: (Boolean) -> Unit,
    onDisplayIdChanged: (Int) -> Unit,
    onErrorChanged: (String) -> Unit,
    onFallbackToVirtualDisplay: () -> Unit,
    onRetryRequested: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val density = LocalDensity.current
    val navBottomPx = WindowInsets.navigationBars.getBottom(density)
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val latestTarget by rememberUpdatedState(target)
    val latestIsParked by rememberUpdatedState(isParked)
    val latestImeVisible by rememberUpdatedState(isImeVisible)
    val latestFallback by rememberUpdatedState(onFallbackToVirtualDisplay)
    val latestOnRefreshCarLocation by rememberUpdatedState(onRefreshCarLocation)

    val displayAppHeight = remember(context) {
        runCatching {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            val pt = Point()
            @Suppress("DEPRECATION")
            wm?.defaultDisplay?.getSize(pt)
            pt.y
        }.getOrDefault(0)
    }

    val sessionRef = remember(sessionNonce) { AtomicReference<CarTaskSplitSession?>(null) }
    val disposedRef = remember(sessionNonce) { AtomicBoolean(false) }

    var rawScreenRect by remember(sessionNonce) { mutableStateOf<Rect?>(null) }
    val measuredRect = remember(rawScreenRect, navBottomPx, displayAppHeight, target.isFlymeCarMap) {
        val raw = rawScreenRect ?: return@remember null
        if (target.isFlymeCarMap) {
            // 领克原车高德在 values-sw1600dp 中自带 208dp（160px 原厂底栏 + 48px 留白）底边距，
            // 必须通底至物理底边（1600）并由系统层底栏自然覆于上方，否则高德二次避让会留出 160px 多余空白。
            Rect(raw.left, raw.top, raw.right, raw.bottom.coerceAtLeast(raw.top + 320))
        } else {
            val navAdjusted = (raw.bottom - navBottomPx).coerceAtLeast(raw.top + 320)
            val safeBottom = if (displayAppHeight in 320 until raw.bottom) {
                minOf(navAdjusted, displayAppHeight)
            } else {
                navAdjusted
            }
            Rect(raw.left, raw.top, raw.right, safeBottom)
        }
    }
    val latestMeasuredRect by rememberUpdatedState(measuredRect)
    // 门控首次启动：初始挂起（如首选 CarPlay）时不启动高德；一旦真正需要展示地图即永久触发一次启动，
    // 启动协程绝不再因后续 isParked 翻转（如中途切回 CarPlay/弹窗）而被 cancel 导致 sessionReady 永久卡在 false。
    var hasEverUnparked by remember(sessionNonce) { mutableStateOf(!isParked) }
    if (!isParked && !hasEverUnparked) {
        hasEverUnparked = true
    }
    var sessionReady by remember(sessionNonce) { mutableStateOf(false) }
    var isConnecting by remember(sessionNonce) { mutableStateOf(!isParked) }
    var errorText by remember(sessionNonce) { mutableStateOf("") }

    LaunchedEffect(isConnecting) { onConnectingChanged(isConnecting) }
    LaunchedEffect(errorText) { onErrorChanged(errorText) }

    DisposableEffect(sessionNonce) {
        disposedRef.set(false)
        controller.backHandler = null
        controller.relaunchHandler = { forceRestart ->
            val sess = sessionRef.get()
            if (sess != null) {
                sess.relaunchMapAsync(forceRestart = forceRestart)
            } else {
                onRetryRequested()
            }
        }
        controller.parkHandler = {
            sessionRef.get()?.parkAsync()
        }
        controller.resumeHandler = {
            sessionRef.get()?.resumeAsync()
        }
        controller.restoreStatusBarHandler = {
            sessionRef.get()?.restoreStatusBarAsync()
        }
        onDispose {
            disposedRef.set(true)
            controller.relaunchHandler = null
            controller.parkHandler = null
            controller.resumeHandler = null
            controller.restoreStatusBarHandler = null
            sessionRef.getAndSet(null)?.release()
            onDisplayIdChanged(-1)
        }
    }

    // 首次测得有效屏幕矩形且曾经取消挂起后启动主屏 TaskOrganizer 宿主：
    // 1) 冷启动首选 CarPlay 时 hasEverUnparked=false，绝不提前拉起高德；
    // 2) 一旦进入启动，不再把 isParked 作为重启 key，且交接成功后立即置 sessionReady=true，杜绝挂起取消卡死。
    LaunchedEffect(sessionNonce, measuredRect != null, hasEverUnparked) {
        val initialRect = measuredRect ?: return@LaunchedEffect
        if (!hasEverUnparked || sessionRef.get() != null || disposedRef.get()) return@LaunchedEffect

        isConnecting = true
        errorText = ""
        val result = CarTaskSplitSession.start(
            context = context.applicationContext,
            paneRect = initialRect,
            cornerRadiusPx = 0,
            target = latestTarget,
            launcherTaskId = launcherTaskId,
            forceRestartTarget = false,
            onCommitSession = { created ->
                if (disposedRef.get()) {
                    false
                } else {
                    val swapped = sessionRef.compareAndSet(null, created)
                    if (swapped && disposedRef.get()) {
                        sessionRef.compareAndSet(created, null)
                        false
                    } else {
                        swapped
                    }
                }
            },
        )
        if (disposedRef.get()) {
            sessionRef.getAndSet(null)?.release()
            return@LaunchedEffect
        }
        result.onSuccess { session ->
            session.setOnHostDiedListener {
                hostView.post {
                    if (!disposedRef.get()) {
                        sessionRef.compareAndSet(session, null)
                        sessionReady = false
                        onDisplayIdChanged(-1)
                        errorText = "主屏分屏守护进程已退出，可重试挂载或切回虚拟屏模式"
                        isConnecting = false
                    }
                }
            }
            latestMeasuredRect?.let { newestRect ->
                if (newestRect != initialRect) {
                    session.updateBoundsAsync(newestRect, cornerRadiusPx = 0)
                }
            }
            if (latestIsParked) {
                session.parkAsync()
            }
            // 会话交接完成即立刻对外就绪，绝不放在 delay 之后避免任何挂起取消造成永久未就绪
            onDisplayIdChanged(0)
            sessionReady = true
            isConnecting = false
        }.onFailure { err ->
            android.util.Log.w("TaskOrganizerMapHost", "TaskOrganizer split failed, fallback to VirtualDisplay: ${err.message}")
            onDisplayIdChanged(-1)
            isConnecting = false
            // 优先无缝回落到虚拟屏引擎，避免阻塞用户正常使用地图
            latestFallback()
        }
    }

    // 独立可取消的二次补焦 Effect：确保首帧上屏或从挂起恢复后领克 SmartBarController 收到焦点通知，取消不影响 sessionReady
    LaunchedEffect(sessionNonce, sessionReady, isParked) {
        if (!sessionReady || isParked) return@LaunchedEffect
        delay(260L)
        if (!disposedRef.get() && !latestIsParked && !latestImeVisible) {
            sessionRef.get()?.restoreStatusBarAsync()
        }
    }

    // 右侧槽位尺寸变化时实时重投射（0 重建）
    LaunchedEffect(measuredRect, sessionReady) {
        val rect = measuredRect ?: return@LaunchedEffect
        if (sessionReady) {
            sessionRef.get()?.updateBoundsAsync(rect, cornerRadiusPx = 0)
        }
    }

    // 同步全屏弹窗 / 切后台 / CarPlay 挂起与恢复态
    LaunchedEffect(isParked, sessionReady) {
        if (!sessionReady) return@LaunchedEffect
        val sess = sessionRef.get() ?: return@LaunchedEffect
        if (isParked) {
            sess.parkAsync()
        } else {
            sess.resumeAsync()
        }
    }

    // 左侧音乐交互松手或软键盘收起后，防抖 320ms 将主屏焦点还给原车高德（叶子节点直接 collectLatest，0 顶层重组）
    LaunchedEffect(touchInteractionNonceFlow, isParked, isImeVisible, sessionReady) {
        if (!sessionReady || isParked || isImeVisible) return@LaunchedEffect
        touchInteractionNonceFlow.collectLatest { nonce ->
            if (nonce <= 0) return@collectLatest
            delay(320L)
            if (!disposedRef.get() && !latestIsParked && !latestImeVisible) {
                sessionRef.get()?.restoreStatusBarAsync()
            }
        }
    }

    // 刚启动或从后台恢复后的黑屏自检自愈：
    // 在 +1.2s / +3.2s / +6.0s 密集巡检 3 次（覆盖冷启高德慢加载、SurfaceControl leash 迟到、
    // 启动瞬间误判不在前台藏黑等场景），之后每 12s 低频巡检一次。
    LaunchedEffect(sessionReady, isParked) {
        if (!sessionReady || isParked) return@LaunchedEffect
        val probeDelays = longArrayOf(1_200L, 2_000L, 2_800L)
        var probeIdx = 0
        var lastRelaunchAtMs = 0L
        var consecutiveRelaunchAttempts = 0

        while (!disposedRef.get() && !latestIsParked) {
            val waitMs = if (probeIdx < probeDelays.size) probeDelays[probeIdx] else 12_000L
            probeIdx += 1
            delay(waitMs)
            if (disposedRef.get() || latestIsParked) break
            val sess = sessionRef.get() ?: break

            val deferred = CompletableDeferred<CarTaskSplitHostState?>()
            sess.getStateAsync { st -> deferred.complete(st) }
            val st = withTimeoutOrNull(2_500L) { deferred.await() } ?: continue
            if (disposedRef.get() || latestIsParked) break
            if (!st.foreground) continue

            when {
                !st.attached -> {
                    val now = SystemClock.elapsedRealtime()
                    if (consecutiveRelaunchAttempts < 3 && now - lastRelaunchAtMs >= 5_000L) {
                        lastRelaunchAtMs = now
                        consecutiveRelaunchAttempts += 1
                        android.util.Log.w(
                            "TaskOrganizerMapHost",
                            "启动/运行巡检发现地图任务未挂载 (attempt=$consecutiveRelaunchAttempts)，自动重挂",
                        )
                        sess.relaunchMapAsync(forceRestart = false)
                    }
                }
                !st.visible || st.parked -> {
                    android.util.Log.w(
                        "TaskOrganizerMapHost",
                        "启动/运行巡检发现地图 Surface 处于隐藏态 (visible=${st.visible} parked=${st.parked} task=${st.mapTaskId})，自动唤醒显示",
                    )
                    sess.resumeAsync()
                }
                else -> {
                    consecutiveRelaunchAttempts = 0
                }
            }
        }
    }

    // 挂载就绪或从后台/全屏弹窗恢复后仅做一次高德 AIDL 断线自愈检查（不再自动/定时移动或居中原厂地图）。
    LaunchedEffect(sessionReady, isParked) {
        if (!sessionReady || isParked) return@LaunchedEffect
        delay(1_100L)
        if (!disposedRef.get() && !latestIsParked) {
            latestOnRefreshCarLocation?.invoke()
        }
    }

    val winLocScratch = remember { IntArray(2) }
    Box(
        modifier = modifier
            .onGloballyPositioned { coords ->
                val w = coords.size.width
                val h = coords.size.height
                if (w < 320 || h < 320) return@onGloballyPositioned
                hostView.getLocationOnScreen(winLocScratch)
                val posInWin = coords.positionInWindow()
                val left = (winLocScratch[0] + posInWin.x).toInt().coerceAtLeast(0)
                val top = (winLocScratch[1] + posInWin.y).toInt().coerceAtLeast(0)
                val right = left + w
                val rawBottom = top + h
                val candidate = Rect(left, top, right, rawBottom)
                if (rawScreenRect != candidate) {
                    rawScreenRect = candidate
                }
            },
    ) {
        AnimatedVisibility(
            visible = isConnecting && errorText.isBlank(),
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xD80A101C)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        color = Color(0xFF42E68A),
                        strokeWidth = 2.6.dp,
                        modifier = Modifier.size(30.dp),
                    )
                    Text(
                        text = "正在通过主屏分屏拉起${target.displayLabel}…",
                        color = Color(0xFFE5ECF8),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Display #0 原生渲染 · 自动适配原厂底栏",
                        color = Color(0xFF7D8FA9),
                        fontSize = 11.5.sp,
                    )
                }
            }
        }

        if (errorText.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xE60A101C))
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                ComposeSurface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF141C2B),
                    border = BorderStroke(0.85.dp, Color.White.copy(alpha = 0.12f)),
                    modifier = Modifier.widthIn(max = 500.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = Color(0xFFF5B041),
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "主屏分屏连接已中断",
                                color = Color(0xFFF3F6FB),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = errorText,
                            color = Color(0xFFB1BFD6),
                            fontSize = 12.sp,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MapQuickActionChip(
                                icon = Icons.Rounded.Refresh,
                                label = "重新挂载",
                                highlight = true,
                                onClick = onRetryRequested,
                            )
                            MapQuickActionChip(
                                icon = Icons.Rounded.Explore,
                                label = "切回虚拟屏模式",
                                onClick = onFallbackToVirtualDisplay,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 基于 `TextureView` + Root `app_process64` 守护进程的真实地图虚拟屏宿主：
 * - 100% 遵循 Compose 层级与上层羽化暗雾叠加，无 `SurfaceView` Z-order 穿模；
 * - 布局尺寸在左 1/3 融合态（66% 宽）与纯地图态（100% 宽）间切换时，自动调用 `resizeAsync` 让真高德实时自适应；
 * - 原始多指触摸经相对坐标重映射后通过 `FLAG_ONEWAY` 60fps 注入虚拟屏。
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
private fun RootVirtualDisplayMapHost(
    target: EmbeddedMapTarget,
    nativeDpi: Int,
    isDeferred: Boolean,
    sessionNonce: Int,
    controller: EmbeddedMapHostController,
    onConnectingChanged: (Boolean) -> Unit,
    onVirtualDisplayChanged: (Int) -> Unit,
    onErrorChanged: (String) -> Unit,
    onTargetSwitchFailed: ((failedTarget: EmbeddedMapTarget, reason: String) -> Unit)?,
    onRetryRequested: () -> Unit,
    onOpenExternalMap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val scope = rememberCoroutineScope()
    val latestTarget by rememberUpdatedState(target)
    val latestOnTargetSwitchFailed by rememberUpdatedState(onTargetSwitchFailed)

    // 首次进入桌面若处于挂起态（如首选内嵌无线 CarPlay），延迟创建虚拟屏，绝不在后台启动或 force-stop 其他高德应用
    var hasActivatedHost by remember(sessionNonce) { mutableStateOf(!isDeferred) }
    if (!isDeferred && !hasActivatedHost) {
        hasActivatedHost = true
    }

    // 会话仅绑定 sessionNonce，切地图源（自带地图 ↔ CarPlay）时复用同一 VirtualDisplay 与 TextureView，零重建、零重绘桌面壳子！
    val sessionRef = remember(sessionNonce) { AtomicReference<RootMapSession?>(null) }
    val surfaceRef = remember(sessionNonce) { AtomicReference<Surface?>(null) }
    val startJobRef = remember(sessionNonce) { AtomicReference<Job?>(null) }
    val disposedRef = remember(sessionNonce) { AtomicBoolean(false) }
    val startingRef = remember(sessionNonce) { AtomicBoolean(false) }

    var isConnecting by remember(sessionNonce) { mutableStateOf(!isDeferred) }
    var errorText by remember(sessionNonce) { mutableStateOf("") }
    var copiedNotice by remember(sessionNonce) { mutableStateOf(false) }
    var latestWidth by remember(sessionNonce) { mutableIntStateOf(0) }
    var latestHeight by remember(sessionNonce) { mutableIntStateOf(0) }
    var committedTargetKey by remember(sessionNonce) { mutableStateOf("") }

    LaunchedEffect(isConnecting) { onConnectingChanged(isConnecting) }
    LaunchedEffect(errorText) { onErrorChanged(errorText) }

    // 同一 VirtualDisplay 内毫秒级热切换前景 Activity（仅在确认切换成功后提交目标键；失败时回调上层回滚并允许重试）
    LaunchedEffect(target.packageName, target.activityName) {
        val targetKey = "${target.packageName}/${target.activityName}"
        val existing = sessionRef.get() ?: return@LaunchedEffect
        if (targetKey == committedTargetKey) return@LaunchedEffect
        existing.switchTargetAsync(target, forceRestart = false) { ok, msg ->
            hostView.post {
                if (disposedRef.get()) return@post
                if (ok) {
                    committedTargetKey = targetKey
                } else {
                    android.util.Log.w("RootVirtualDisplayMapHost", "switchTarget failed ($targetKey): $msg")
                    latestOnTargetSwitchFailed?.invoke(target, msg)
                }
            }
        }
    }

    fun releaseCurrentSession() {
        startJobRef.getAndSet(null)?.cancel()
        startingRef.set(false)
        val sess = sessionRef.getAndSet(null)
        sess?.release()
        val surf = surfaceRef.getAndSet(null)
        runCatching { surf?.release() }
        onVirtualDisplayChanged(-1)
    }

    DisposableEffect(sessionNonce) {
        disposedRef.set(false)
        controller.backHandler = {
            sessionRef.get()?.sendBackKeyAsync()
        }
        controller.relaunchHandler = { forceRestart ->
            val existing = sessionRef.get()
            if (existing != null) {
                // 对 CarPlay 目标永不 force-stop 以免断开手机会话
                val safeForce = forceRestart && !latestTarget.isCarPlay
                existing.switchTargetAsync(latestTarget, forceRestart = safeForce)
            } else {
                onRetryRequested()
            }
        }
        onDispose {
            disposedRef.set(true)
            controller.backHandler = null
            controller.relaunchHandler = null
            releaseCurrentSession()
        }
    }

    Box(modifier = modifier) {
        if (hasActivatedHost) {
            androidx.compose.runtime.key(sessionNonce) {
                AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TextureView(ctx).apply {
                        isOpaque = true
                        isFocusable = true
                        isFocusableInTouchMode = true

                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                latestWidth = width
                                latestHeight = height
                                if (disposedRef.get() || !startingRef.compareAndSet(false, true)) return
                                val surface = Surface(st)
                                surfaceRef.set(surface)
                                isConnecting = true
                                errorText = ""
                                copiedNotice = false

                                startJobRef.getAndSet(
                                    scope.launch {
                                        val initialTarget = latestTarget
                                        val result = RootMapSession.start(
                                            context = ctx.applicationContext,
                                            surface = surface,
                                            width = width,
                                            height = height,
                                            dpi = nativeDpi,
                                            target = initialTarget,
                                            forceRestartTarget = !initialTarget.isCarPlay,
                                            onCommitSession = { created ->
                                                if (disposedRef.get() || surfaceRef.get() !== surface) {
                                                    false
                                                } else {
                                                    val swapped = sessionRef.compareAndSet(null, created)
                                                    if (swapped && (disposedRef.get() || surfaceRef.get() !== surface)) {
                                                        sessionRef.compareAndSet(created, null)
                                                        false
                                                    } else {
                                                        swapped
                                                    }
                                                }
                                            },
                                        )
                                        if (disposedRef.get() || surfaceRef.get() !== surface) {
                                            sessionRef.getAndSet(null)?.release()
                                            runCatching { surface.release() }
                                            startingRef.set(false)
                                            return@launch
                                        }
                                        result.onSuccess { session ->
                                            committedTargetKey = "${initialTarget.packageName}/${initialTarget.activityName}"
                                            session.setOnHostDiedListener {
                                                post {
                                                    if (!disposedRef.get()) {
                                                        sessionRef.compareAndSet(session, null)
                                                        startingRef.set(false)
                                                        committedTargetKey = ""
                                                        onVirtualDisplayChanged(-1)
                                                        errorText = "${latestTarget.displayLabel}虚拟屏进程已意外退出，请点重试恢复"
                                                        isConnecting = false
                                                    }
                                                }
                                            }
                                            // 若握手期间容器宽度已变化（例如用户点了「收起」），立即补齐最新尺寸
                                            if (latestWidth > 0 && latestHeight > 0 &&
                                                (latestWidth != width || latestHeight != height)
                                            ) {
                                                session.resizeAsync(latestWidth, latestHeight, nativeDpi)
                                            }
                                            // 若握手期间用户已切到新目标，立即补一次零重建热切并核对成功回调
                                            val newest = latestTarget
                                            val newestKey = "${newest.packageName}/${newest.activityName}"
                                            if (newestKey != committedTargetKey) {
                                                session.switchTargetAsync(newest, forceRestart = false) { ok, msg ->
                                                    hostView.post {
                                                        if (disposedRef.get()) return@post
                                                        if (ok) {
                                                            committedTargetKey = newestKey
                                                        } else {
                                                            latestOnTargetSwitchFailed?.invoke(newest, msg)
                                                        }
                                                    }
                                                }
                                            }
                                            onVirtualDisplayChanged(session.virtualDisplayId)
                                            // 给真地图首帧渲染留出短暂缓冲，避免冷启动白屏闪烁
                                            delay(420L)
                                            if (!disposedRef.get()) {
                                                isConnecting = false
                                            }
                                        }.onFailure { err ->
                                            startingRef.set(false)
                                            surfaceRef.compareAndSet(surface, null)
                                            runCatching { surface.release() }
                                            onVirtualDisplayChanged(-1)
                                            errorText = err.message ?: "启动 ${initialTarget.displayLabel} 虚拟屏失败"
                                            isConnecting = false
                                        }
                                    },
                                )?.cancel()
                            }

                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                                latestWidth = width
                                latestHeight = height
                                sessionRef.get()?.resizeAsync(width, height, nativeDpi)
                            }

                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                // 注意：切后台仅销毁 Surface 而不 dispose 节点，严禁置 disposedRef=true 导致返前台永久黑屏！
                                releaseCurrentSession()
                                return true
                            }

                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                        }

                        setOnTouchListener { v, ev ->
                            val sess = sessionRef.get() ?: return@setOnTouchListener false
                            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                                v.parent?.requestDisallowInterceptTouchEvent(true)
                            }
                            sess.injectViewTouch(ev, v.width, v.height)
                            true
                        }
                    }
                },
                onRelease = { tv ->
                    tv.surfaceTextureListener = null
                    tv.setOnTouchListener(null)
                },
            )
            }
        }

        // 启动过渡轻遮罩
        AnimatedVisibility(
            visible = hasActivatedHost && isConnecting && errorText.isBlank(),
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(260)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xD80A101C)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        color = Color(0xFF42E68A),
                        strokeWidth = 2.6.dp,
                        modifier = Modifier.size(30.dp),
                    )
                    Text(
                        text = "正在通过 Root 虚拟屏拉起${target.displayLabel}…",
                        color = Color(0xFFE5ECF8),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "${target.packageName} · ${nativeDpi}dpi",
                        color = Color(0xFF7D8FA9),
                        fontSize = 11.5.sp,
                    )
                }
            }
        }

        // 启动失败或意外断开时的可操作诊断浮卡（不含 WebView 降级，支持重试与复制详情）
        if (errorText.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xE60A101C))
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                ComposeSurface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF141C2B),
                    border = BorderStroke(0.85.dp, Color.White.copy(alpha = 0.12f)),
                    modifier = Modifier.widthIn(max = 500.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = Color(0xFFF5B041),
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "未能启动真实${target.displayLabel}",
                                color = Color(0xFFF3F6FB),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = errorText,
                            color = Color(0xFFB1BFD6),
                            fontSize = 12.sp,
                            maxLines = 8,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MapQuickActionChip(
                                icon = Icons.Rounded.Refresh,
                                label = "重试拉起",
                                highlight = true,
                                onClick = onRetryRequested,
                            )
                            MapQuickActionChip(
                                icon = Icons.Rounded.ContentCopy,
                                label = if (copiedNotice) "已复制报错" else "复制报错",
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("root_map_error", errorText))
                                    copiedNotice = true
                                },
                            )
                            MapQuickActionChip(
                                icon = Icons.Rounded.Explore,
                                label = "独立打开地图",
                                onClick = onOpenExternalMap,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RealMapUnavailablePlaceholder(
    isProbingRoot: Boolean,
    rootGranted: Boolean,
    embeddedTarget: EmbeddedMapTarget?,
    activityViewError: String,
    onRetryProbe: () -> Unit,
    onOpenExternalMap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(Color(0xFF0A101C))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (isProbingRoot) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    color = Color(0xFF42E68A),
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(26.dp),
                )
                Text(
                    text = "正在检测 Root / 本机 ADB 通道与地图…",
                    color = Color(0xFFC5D0E4),
                    fontSize = 13.sp,
                )
            }
        } else {
            val privProbe = RootMapSession.latestPrivilegedProbe()
            val title = when {
                activityViewError.isNotBlank() -> "原车地图 ActivityView 启动受阻"
                !rootGranted -> "尚未检测到 Root / 本机 ADB 特权通道"
                embeddedTarget == null -> "未检测到可嵌入的真实地图应用"
                else -> "真实地图通道未就绪"
            }
            val detail = when {
                activityViewError.isNotBlank() -> activityViewError
                !rootGranted -> buildString {
                    append("请在车机开启本机 ADB 调试（127.0.0.1:5555）或在 Root 管理器中授权（已兼容车机 AOSP su 0 与 Magisk su -c）。")
                    if (privProbe.detail.isNotBlank()) {
                        append("\n探测详情：").append(privProbe.detail)
                    }
                }
                embeddedTarget == null -> "请先在设备上安装高德地图（com.autonavi.minimap）、高德车机版或领克原车地图。"
                else -> "点击下方按钮重新检测并拉起真实地图。"
            }
            ComposeSurface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF131B2A),
                border = BorderStroke(0.85.dp, Color.White.copy(alpha = 0.10f)),
                modifier = Modifier.widthIn(max = 460.dp),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = Color(0xFFF5B041),
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = title,
                            color = Color(0xFFF3F6FB),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        text = detail,
                        color = Color(0xFFAAB8D0),
                        fontSize = 12.sp,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MapQuickActionChip(
                            icon = Icons.Rounded.Refresh,
                            label = "重新检测并拉起",
                            highlight = true,
                            onClick = onRetryProbe,
                        )
                        if (embeddedTarget != null) {
                            MapQuickActionChip(
                                icon = Icons.Rounded.Explore,
                                label = "打开${embeddedTarget.displayLabel}",
                                onClick = onOpenExternalMap,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 实车未嵌入原车地图时的 TBT 实况浮卡与快捷直达条（仅在 UNAVAILABLE 态且安装原车地图时显示）。
 */
@Composable
internal fun MapFallbackOverlay(
    capability: ActivityViewCapability,
    naviState: NaviLiveState,
    isRealMapMode: Boolean,
    onOpenBestMapApp: () -> Unit,
    onQuickNaviAction: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (isRealMapMode || !capability.mapInstalled) return

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(end = 22.dp, top = 16.dp, bottom = 20.dp),
    ) {
        if (naviState.hasActiveTbt) {
            ComposeSurface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xCC0E1523),
                border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.10f)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .tactileClickable(pressedScale = 0.97f, haptic = true, onClick = onOpenBestMapApp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = iconForTurn(naviState.turnHint),
                        contentDescription = null,
                        tint = Color(0xFF42E68A),
                        modifier = Modifier.size(22.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${naviState.formattedDistance} ${naviState.roadName}".trim(),
                            color = Color(0xFFF3F6FB),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (naviState.formattedEtaSummary.isNotBlank()) {
                            Text(
                                text = naviState.formattedEtaSummary,
                                color = Color(0xFF8C9BB5),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        ComposeSurface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xC40D1320),
            border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.09f)),
            modifier = Modifier.align(Alignment.BottomEnd),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MapQuickActionChip(
                    icon = Icons.Rounded.MyLocation,
                    label = "原车地图",
                    highlight = true,
                    onClick = onOpenBestMapApp,
                )
                MapQuickActionChip(
                    icon = Icons.Rounded.Home,
                    label = "回家",
                    onClick = { onQuickNaviAction(FlymeMapConstants.PAGE_GO_HOME) },
                )
                MapQuickActionChip(
                    icon = Icons.Rounded.Business,
                    label = "公司",
                    onClick = { onQuickNaviAction(FlymeMapConstants.PAGE_GO_COMPANY) },
                )
                MapQuickActionChip(
                    icon = Icons.Rounded.EvStation,
                    label = "充电",
                    onClick = { onQuickNaviAction(FlymeMapConstants.PAGE_CHARGER) },
                )
            }
        }
    }
}

@Composable
private fun MapQuickActionChip(
    icon: ImageVector,
    label: String,
    highlight: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .background(
                if (highlight) Color.White.copy(alpha = 0.12f) else Color.Transparent,
                RoundedCornerShape(10.dp),
            )
            .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (highlight) Color(0xFFF3F6FB) else Color(0xFFB3BED2),
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            color = if (highlight) Color(0xFFF3F6FB) else Color(0xFFB3BED2),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

internal fun launchBestAvailableMapApp(context: Context): Boolean {
    if (FlymeNaviBridge.launchOriginalMapFullscreen(context)) return true
    val target = RootMapSession.resolveBestMapTarget(context)
    if (target != null) {
        val intent = context.packageManager.getLaunchIntentForPackage(target.packageName)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) return true
        }
    }
    return false
}

private fun iconForTurn(hint: NaviTurnHint): ImageVector = when (hint) {
    NaviTurnHint.LEFT, NaviTurnHint.SLIGHT_LEFT -> Icons.Rounded.TurnLeft
    NaviTurnHint.RIGHT, NaviTurnHint.SLIGHT_RIGHT -> Icons.Rounded.TurnRight
    NaviTurnHint.UTURN -> Icons.Rounded.UTurnLeft
    NaviTurnHint.DESTINATION -> Icons.Rounded.Flag
    NaviTurnHint.STRAIGHT, NaviTurnHint.ROUNDABOUT -> Icons.Rounded.ArrowUpward
}

internal fun unwrapActivity(context: Context): Activity? {
    var cur: Context? = context
    while (cur is ContextWrapper) {
        if (cur is Activity) return cur
        cur = cur.baseContext
    }
    return cur as? Activity
}
