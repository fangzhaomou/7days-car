package com.qqmusic.car.carplay.navi

import android.os.IBinder

/**
 * 领克 08 AR-HUD 与液晶仪表 VHAL 桥接宿主 IPC 契约。
 * - 复用 `RootMapBinderProvider`（UID 0/1000/2000 + 一次性 UUID `token`）完成安全握手；
 * - 传输 `VENDOR_NAVI_TBT_INFO` / `VENDOR_NAVI_ETA_INFO` / `VENDOR_NAVI_LANE_INFO` 导航指引，
 *   以及 `VENDOR_PROJECTION_SCREEN_REQ` / `VENDOR_FUNC_PROJECTION_EXCLUSION` 12.3" 仪表投屏控制指令。
 */
internal object LynkHudBridgeContract {
    const val DESCRIPTOR = "com.qqmusic.car.carplay.navi.ILynkHudBridgeHost"

    /** 返回 `(ready: Boolean, propMask: Int, detail: String)`，探测 CarPropertyManager 与 3 个导航属性。 */
    const val TX_PING = IBinder.FIRST_CALL_TRANSACTION + 0

    /** 写入 `(tbtBytes: ByteArray?, etaBytes: ByteArray?, laneBytes: ByteArray?)` 到 VHAL，返回 `(ok, detail)`。 */
    const val TX_PUSH_NAVI_BUNDLE = IBinder.FIRST_CALL_TRANSACTION + 1

    /** 立即清空 AR-HUD 与仪表盘上的导航状态（naviStatus = 0），返回 `(ok, detail)`。 */
    const val TX_CLEAR_NAVI = IBinder.FIRST_CALL_TRANSACTION + 2

    /** 清理并退出宿主进程（oneway）。 */
    const val TX_RELEASE = IBinder.FIRST_CALL_TRANSACTION + 3

    /** 切换领克 12.3" 液晶仪表盘地图投屏握手状态（enable: Int 1/0），返回 `(ok, detail)`。 */
    const val TX_SET_CLUSTER_SCREEN_SHARE = IBinder.FIRST_CALL_TRANSACTION + 4

    const val MASK_TBT = 1 shl 0
    const val MASK_ETA = 1 shl 1
    const val MASK_LANE = 1 shl 2
    const val MASK_SCREEN_SHARE_REQ = 1 shl 3
    const val MASK_PROJECTION_EXCLUSION = 1 shl 4
}
