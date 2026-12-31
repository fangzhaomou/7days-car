package com.qqmusic.car.carplay.navi

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.Immutable

/**
 * 车机检出的非主屏外部显示设备信息（如领克 08 的 `Display 10` / `Display 11` 1920×720 仪表通道）。
 */
@Immutable
data class ClusterDisplayInfo(
    val displayId: Int,
    val name: String,
    val width: Int,
    val height: Int,
    val isPresentation: Boolean,
) {
    val summaryLabel: String
        get() = "Display $displayId (${width}×${height})"
}

/**
 * 领克 08 12.3" 液晶仪表盘 CarPlay 实时导航地图（实验性功能）独立窗口渲染控制器：
 * - 在目标外部 Display（`Display 10` / `Display 11`, `1920×720`）上创建无焦点、不可触摸、全屏硬件加速的 [Presentation]；
 * - 将内置 [SurfaceView] 的 [Surface] 零拷贝交给独立的 `clusterVideoDecoder` 硬解出画；
 * - 同时提供 6 秒安全测试卡（[showTestPattern]）用于实车一键确认目标通道，以及随时安全撤窗回收资源，绝不抢占中控主屏焦点。
 */
internal class LynkClusterMapController(
    private val context: Context,
    private val log: (String) -> Unit,
    private val onSurfaceAvailable: (Surface, Int) -> Unit,
    private val onSurfaceDestroyed: (Surface) -> Unit,
    private val onStatusChanged: (active: Boolean, status: String) -> Unit,
    private val onDisplayLost: (displayId: Int) -> Unit = {},
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var presentation: ClusterMapPresentation? = null
    private var activeDisplayId: Int = -1
    private var activeSurface: Surface? = null
    private var activeWindowToken: Long = 0L
    private var displayListenerRegistered: Boolean = false

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) {
            if (activeDisplayId == displayId && presentation != null) {
                log("[ClusterMap] ⚠️ 目标外部屏幕 Display $displayId 已被系统移除，自动撤下仪表投屏窗口")
                dismissOnMainLocked("display_removed_$displayId")
                onDisplayLost(displayId)
            }
        }
    }

    /** 排除本应用自己创建的地图虚拟屏（VirtualDisplay），避免误把主屏地图虚拟屏识别为 12.3" 仪表盘。 */
    private fun isAppVirtualDisplay(display: Display): Boolean {
        val name = display.name.orEmpty()
        if (name.contains("QQMusic", ignoreCase = true) ||
            name.contains("RootMap", ignoreCase = true) ||
            name.contains("EmbeddedMap", ignoreCase = true)
        ) {
            return true
        }
        return false
    }

    /**
     * 只读探测当前车机所有候选非主屏外部显示通道（排除本应用创建的地图虚拟屏）。
     */
    fun probeExternalDisplays(): List<ClusterDisplayInfo> {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return emptyList()
        return dm.displays
            .filter { it.displayId != Display.DEFAULT_DISPLAY && !isAppVirtualDisplay(it) }
            .map { d ->
                val mode = d.mode
                val w = mode?.physicalWidth ?: 0
                val h = mode?.physicalHeight ?: 0
                val isPres = (d.flags and Display.FLAG_PRESENTATION) != 0
                ClusterDisplayInfo(
                    displayId = d.displayId,
                    name = d.name.orEmpty(),
                    width = w,
                    height = h,
                    isPresentation = isPres,
                )
            }
            .sortedBy { it.displayId }
    }

    /**
     * 按用户目标偏好挑选最匹配的 12.3" 液晶仪表外部 Display：
     * - 手动指定 `Display 10` / `Display 11` 未命中时直接返回 `null`（绝不悄悄改投到其它屏幕）；
     * - `AUTO` 模式仅匹配符合仪表预期的物理外部屏（1920×720 Display 10→11 或带 `FLAG_PRESENTATION` 的外部屏），绝不盲选任意虚拟屏。
     */
    fun resolveTargetDisplay(target: ClusterDisplayTarget): Display? {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return null
        val external = dm.displays.filter { it.displayId != Display.DEFAULT_DISPLAY && !isAppVirtualDisplay(it) }
        if (external.isEmpty()) return null

        val preferredId = target.preferredDisplayId
        if (preferredId != null) {
            return external.firstOrNull { it.displayId == preferredId }
        }
        val exact1920x720 = external
            .filter { d -> d.mode?.physicalWidth == 1920 && d.mode?.physicalHeight == 720 }
            .sortedBy { it.displayId }
        if (exact1920x720.isNotEmpty()) {
            return exact1920x720.firstOrNull { it.displayId == 10 }
                ?: exact1920x720.firstOrNull { it.displayId == 11 }
                ?: exact1920x720.first()
        }
        return external.firstOrNull { (it.flags and Display.FLAG_PRESENTATION) != 0 }
    }

    /**
     * 在主线程挂起 CarPlay 实时地图投屏窗口到目标仪表 Display，并通过 [onResult] 回传挂载结果。
     */
    fun showForVideoStream(
        target: ClusterDisplayTarget,
        onResult: ((ok: Boolean, displayId: Int, detail: String) -> Unit)? = null,
    ) {
        runOnMain {
            val res = showInternal(target = target, testBannerText = null)
            onResult?.invoke(res.first, activeDisplayId, res.second)
        }
    }

    /**
     * 在主线程展示仪表通道测试卡（不依赖 iPhone 连接，实车 6 秒验证 Display 10/11 归属与 VHAL 投屏切换）。
     */
    fun showTestPattern(target: ClusterDisplayTarget, onResult: (ok: Boolean, detail: String) -> Unit) {
        runOnMain {
            val res = showInternal(
                target = target,
                testBannerText = "七天 · 12.3\" 仪表盘实时地图通道自测",
            )
            onResult(res.first, res.second)
        }
    }

    /**
     * 立即安全撤下仪表投屏窗口并解绑 Surface。
     */
    fun dismiss(reason: String) {
        runOnMain {
            dismissOnMainLocked(reason)
        }
    }

    private fun showInternal(
        target: ClusterDisplayTarget,
        testBannerText: String?,
    ): Pair<Boolean, String> {
        val display = resolveTargetDisplay(target)
        if (display == null) {
            val targetHint = target.preferredDisplayId?.let { "指定的 Display $it 当前不可用" }
                ?: "未检测到符合条件的外部仪表显示通道（请确认车机存在 Display 10/11）"
            log("[ClusterMap] ⚠️ $targetHint")
            onStatusChanged(false, targetHint)
            return false to targetHint
        }

        val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
        if (!canOverlay) {
            val msg = "缺少悬浮窗权限（SYSTEM_ALERT_WINDOW），请先在设置中授予悬浮窗权限后再启用仪表投屏"
            log("[ClusterMap] ⚠️ $msg")
            onStatusChanged(false, msg)
            return false to msg
        }

        // 若已在目标 Display 上展示且模式一致，直接复用
        val existing = presentation
        if (existing != null && existing.isShowing && activeDisplayId == display.displayId && testBannerText == null) {
            existing.setTestOverlayText(null)
            val surf = activeSurface
            if (surf != null && surf.isValid) {
                onSurfaceAvailable(surf, display.displayId)
            }
            val msg = "已在 Display ${display.displayId} (${display.mode?.physicalWidth}×${display.mode?.physicalHeight}) 挂载仪表画布"
            onStatusChanged(true, msg)
            return true to msg
        }

        dismissOnMainLocked("recreate_on_display_${display.displayId}")
        ensureDisplayListenerRegistered()
        val myToken = ++activeWindowToken

        return try {
            val pres = ClusterMapPresentation(
                outerContext = context.applicationContext,
                targetDisplay = display,
                initialBanner = testBannerText,
                onSurfaceReady = { surface ->
                    if (activeWindowToken != myToken) return@ClusterMapPresentation
                    activeSurface = surface
                    log("[ClusterMap] ✅ Display ${display.displayId} 仪表 Surface 已就绪")
                    onSurfaceAvailable(surface, display.displayId)
                },
                onSurfaceGone = { surface ->
                    if (activeWindowToken != myToken) {
                        // 旧窗口延迟回调绝不干扰当前已重建的新窗口 Surface
                        return@ClusterMapPresentation
                    }
                    if (activeSurface === surface) {
                        activeSurface = null
                    }
                    log("[ClusterMap] Display ${display.displayId} 仪表 Surface 已销毁")
                    onSurfaceDestroyed(surface)
                },
            )
            pres.show()
            presentation = pres
            activeDisplayId = display.displayId
            val w = display.mode?.physicalWidth ?: 0
            val h = display.mode?.physicalHeight ?: 0
            val msg = if (testBannerText != null) {
                "已在 Display ${display.displayId} (${w}×${h}) 显示通道测试卡"
            } else {
                "已挂载 CarPlay 实时地图画布至 Display ${display.displayId} (${w}×${h})"
            }
            log("[ClusterMap] ✅ $msg")
            onStatusChanged(true, msg)
            true to msg
        } catch (t: Throwable) {
            val msg = "挂载仪表窗口至 Display ${display.displayId} 失败: ${t.javaClass.simpleName}: ${t.message}"
            log("[ClusterMap] ❌ $msg")
            dismissOnMainLocked("show_failed")
            onStatusChanged(false, msg)
            false to msg
        }
    }

    private fun ensureDisplayListenerRegistered() {
        if (displayListenerRegistered) return
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return
        runCatching {
            dm.registerDisplayListener(displayListener, mainHandler)
            displayListenerRegistered = true
        }
    }

    private fun unregisterDisplayListenerLocked() {
        if (!displayListenerRegistered) return
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return
        runCatching { dm.unregisterDisplayListener(displayListener) }
        displayListenerRegistered = false
    }

    private fun dismissOnMainLocked(reason: String) {
        activeWindowToken++
        val oldSurface = activeSurface
        activeSurface = null
        if (oldSurface != null) {
            runCatching { onSurfaceDestroyed(oldSurface) }
        }
        val pres = presentation
        presentation = null
        val oldId = activeDisplayId
        activeDisplayId = -1
        unregisterDisplayListenerLocked()
        if (pres != null) {
            runCatching { pres.dismiss() }
            log("[ClusterMap] 已撤下 Display $oldId 仪表投屏窗口 ($reason)")
            onStatusChanged(false, "")
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private class ClusterMapPresentation(
        outerContext: Context,
        private val targetDisplay: Display,
        private val initialBanner: String?,
        private val onSurfaceReady: (Surface) -> Unit,
        private val onSurfaceGone: (Surface) -> Unit,
    ) : Presentation(outerContext, targetDisplay) {
        private var surfaceView: SurfaceView? = null
        private var bannerContainer: LinearLayout? = null
        private var bannerTitle: TextView? = null
        private var bannerSubtitle: TextView? = null

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            window?.apply {
                val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
                }
                setType(type)
                addFlags(
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                )
                setFormat(PixelFormat.OPAQUE)
                setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                )
            }

            val root = FrameLayout(context).apply {
                setBackgroundColor(Color.BLACK)
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
            }

            val sv = SurfaceView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
                holder.addCallback(
                    object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            val s = holder.surface
                            if (s != null && s.isValid) {
                                onSurfaceReady(s)
                            }
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            val s = holder.surface
                            if (s != null && s.isValid) {
                                onSurfaceReady(s)
                            }
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            val s = holder.surface
                            if (s != null) {
                                onSurfaceGone(s)
                            }
                        }
                    },
                )
            }
            surfaceView = sv
            root.addView(sv)

            val targetDisplayId = targetDisplay.displayId
            val w = targetDisplay.mode?.physicalWidth ?: 1920
            val h = targetDisplay.mode?.physicalHeight ?: 720
            val titleView = TextView(context).apply {
                setTextColor(Color.WHITE)
                textSize = 30f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }
            val subView = TextView(context).apply {
                setTextColor(Color.parseColor("#93C5FD"))
                textSize = 18f
                gravity = Gravity.CENTER
                text = "Display $targetDisplayId · ${w}×${h} · 6 秒后自动归还原厂仪表"
            }
            val overlay = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#E60B1220"))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
                addView(titleView)
                addView(subView)
            }
            bannerTitle = titleView
            bannerSubtitle = subView
            bannerContainer = overlay
            root.addView(overlay)
            setTestOverlayText(initialBanner)

            setContentView(root)
        }

        fun setTestOverlayText(text: String?) {
            val container = bannerContainer ?: return
            if (text.isNullOrBlank()) {
                container.visibility = View.GONE
            } else {
                bannerTitle?.text = text
                container.visibility = View.VISIBLE
            }
        }
    }
}
