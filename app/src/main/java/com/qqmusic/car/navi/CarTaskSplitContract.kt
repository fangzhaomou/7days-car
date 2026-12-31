package com.qqmusic.car.navi

import android.os.Build
import android.os.IBinder
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 领克 08（Android 11 / API 30）主屏 `Display #0` `TaskOrganizer` 分屏宿主 IPC 契约。
 * - 复用 `RootMapBinderProvider`（仅接受 UID 0/1000/2000 + 一次性 UUID `token`）完成安全握手；
 * - 本文件不引用任何 `android.window.*` Hidden API，可在 Android 11~16 及 JVM 单元测试安全加载。
 */
internal object CarTaskSplitIpcContract {
    const val DESCRIPTOR = "com.qqmusic.car.navi.ICarTaskSplitHost"

    const val TX_CONFIGURE_AND_ATTACH = IBinder.FIRST_CALL_TRANSACTION + 0
    const val TX_UPDATE_BOUNDS = IBinder.FIRST_CALL_TRANSACTION + 1
    const val TX_PARK = IBinder.FIRST_CALL_TRANSACTION + 2
    const val TX_RESUME = IBinder.FIRST_CALL_TRANSACTION + 3
    const val TX_RESTORE_STATUS_BAR = IBinder.FIRST_CALL_TRANSACTION + 4
    const val TX_RELAUNCH_MAP = IBinder.FIRST_CALL_TRANSACTION + 5
    const val TX_GET_STATE = IBinder.FIRST_CALL_TRANSACTION + 6
    const val TX_RELEASE = IBinder.FIRST_CALL_TRANSACTION + 7
}

/**
 * 主屏 `TaskOrganizer` 地图投影几何参数（纯数值不可变结构，便于单测验证且无 Android `Rect` 运行时依赖）。
 */
internal data class CarTaskSplitProjection(
    val paneLeft: Int,
    val paneTop: Int,
    val paneRight: Int,
    val paneBottom: Int,
    val renderWidth: Int,
    val renderHeight: Int,
    val screenWidthDp: Int,
    val screenHeightDp: Int,
    val smallestScreenWidthDp: Int,
    val isCompact: Boolean,
    val scale: Float,
    val posX: Float,
    val posY: Float,
    val cropLeft: Int,
    val cropTop: Int,
    val cropRight: Int,
    val cropBottom: Int,
    val effectiveCornerRadius: Float,
) {
    val paneWidth: Int get() = (paneRight - paneLeft).coerceAtLeast(0)
    val paneHeight: Int get() = (paneBottom - paneTop).coerceAtLeast(0)
}

/**
 * 领克 08 主屏 `TaskOrganizer` 路由策略与原车高德（`com.flyme.auto.map/com.ecarx.navi.MainActivity`）
 * 渲染尺寸/投影矩阵计算。
 */
internal object CarTaskSplitGeometry {
    private const val DISPLAY_WIDTH = 2560
    private const val DISPLAY_APP_HEIGHT = 1440
    private const val DISPLAY_FULL_HEIGHT = 1600
    private const val COMPACT_WIDTH_THRESHOLD = 1071L

    /**
     * 判断当前设备与场景是否启用主屏 `TaskOrganizer` 原生分屏引擎：
     * - 仅在 Android 11（领克 08, API 30）+ 已授权特权通道 + 领克原车地图 + 三栏分屏模式启用；
     * - 平板（Android 12~16）、非领克地图、全屏模式 1（需 Compose 浮卡叠在地图上）继续走现有 `VirtualDisplay` 引擎，零破坏；
     * - 若主屏 `TaskOrganizer` 发生异常不可用（`taskSplitUnavailable = true`），自动平滑回落至 `VirtualDisplay`。
     */
    fun shouldUseTaskOrganizerSplit(
        sdkInt: Int = Build.VERSION.SDK_INT,
        rootGranted: Boolean?,
        target: EmbeddedMapTarget?,
        showThreeColumn: Boolean,
        taskSplitUnavailable: Boolean = false,
    ): Boolean = sdkInt == Build.VERSION_CODES.R &&
        rootGranted == true &&
        target?.isFlymeCarMap == true &&
        showThreeColumn &&
        !taskSplitUnavailable

    /**
     * 按领克原车高德（`com.ecarx.navi.MainActivity`）窗口特性计算 `rootTask` 渲染帧与 `SurfaceControl` 投影：
     * - 领克原车高德在 `values-sw1600dp` 中已内置 `app_tool_bar_marin_bottom = 208dp`（原厂 160px 底栏 + 48px 呼吸留白），
     *   因此正常三栏宽屏直接通底至 `DISPLAY_FULL_HEIGHT (1600)`（如 `1626 × 1600`、`scale = 1.0f`），由系统层底栏自然覆在最上方，
     *   避免扣减底栏后高德再次扣减 208dp 导致底部工具条与比例尺悬空 160px；
     * - 通过 `wideMapDp = 2500 + round(renderW * 59 / 2560)` 触发原车高德自适应宽屏资源，避免面板/按钮超界；
     * - 窄屏紧凑态（`paneW * 1600 < paneH * 1071`）：启用紧凑 `1750dp / sw1000dp` 资源档位；
     * - 自动按比例计算 `SurfaceControl` 居中 `posX/posY`、`setMatrix(scale)`、`setWindowCrop` 与补偿缩放后的 `cornerRadius`。
     */
    fun computeFlymeMapProjection(
        paneLeft: Int,
        paneTop: Int,
        paneRight: Int,
        paneBottom: Int,
        cornerRadiusPx: Int = 0,
    ): CarTaskSplitProjection {
        val safeLeft = paneLeft.coerceAtLeast(0)
        val safeTop = paneTop.coerceAtLeast(0)
        val safeRight = paneRight.coerceAtLeast(safeLeft + 320)
        val safeBottom = paneBottom.coerceAtLeast(safeTop + 320)
        val paneW = safeRight - safeLeft
        val paneH = safeBottom - safeTop

        val isCompact = paneW.toLong() * DISPLAY_FULL_HEIGHT.toLong() < paneH.toLong() * COMPACT_WIDTH_THRESHOLD
        val renderH = if (isCompact) {
            DISPLAY_FULL_HEIGHT
        } else {
            min(DISPLAY_FULL_HEIGHT, ((paneH.toFloat() * DISPLAY_WIDTH.toFloat()) / paneW.toFloat()).roundToInt())
                .coerceAtLeast(320)
        }
        val renderW = min(DISPLAY_WIDTH, ((paneW.toFloat() * renderH.toFloat()) / paneH.toFloat()).roundToInt())
            .coerceAtLeast(320)

        val wideMapDp = 2500 + ((renderW.toFloat() * 59f) / DISPLAY_WIDTH.toFloat()).roundToInt()
        val screenWidthDp = if (isCompact) 1750 else wideMapDp
        val screenHeightDp = renderH
        val smallestScreenWidthDp = if (isCompact) 1000 else 0

        val scale = min(paneW.toFloat() / renderW.toFloat(), paneH.toFloat() / renderH.toFloat())
            .coerceAtLeast(0.05f)
        val paneCenterX = (safeLeft + safeRight) * 0.5f
        val paneCenterY = (safeTop + safeBottom) * 0.5f
        val posX = paneCenterX - (renderW * 0.5f) * scale
        val posY = paneCenterY - (renderH * 0.5f) * scale
        val effectiveCornerRadius = if (cornerRadiusPx > 0) cornerRadiusPx.toFloat() / scale else 0f

        return CarTaskSplitProjection(
            paneLeft = safeLeft,
            paneTop = safeTop,
            paneRight = safeRight,
            paneBottom = safeBottom,
            renderWidth = renderW,
            renderHeight = renderH,
            screenWidthDp = screenWidthDp,
            screenHeightDp = screenHeightDp,
            smallestScreenWidthDp = smallestScreenWidthDp,
            isCompact = isCompact,
            scale = scale,
            posX = posX,
            posY = posY,
            cropLeft = 0,
            cropTop = 0,
            cropRight = renderW,
            cropBottom = renderH,
            effectiveCornerRadius = effectiveCornerRadius,
        )
    }
}
