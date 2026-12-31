package com.qqmusic.car.navi

import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Immutable
data class EmbeddedMapTarget(
    val packageName: String,
    val activityName: String,
    val displayLabel: String,
    val isFlymeCarMap: Boolean,
    val isCarPlay: Boolean = false,
)

/**
 * App 侧 Root 虚拟屏真地图客户端：
 * - 自动探测设备已授予的 Root (`su`) 能力与最佳地图目标（领克 08 原车地图优先，其次本机高德地图）；
 * - 拉起 `RootDisplayHostMain` 完成 Binder 握手、绑定 `Surface`、将真地图启动至虚拟屏，并实现 60fps 异步多指触摸透传。
 */
class RootMapSession private constructor(
    private val hostBinder: IBinder,
    @Suppress("unused")
    private val clientAliveBinder: Binder, // 强引用防止 GC 导致 Root 端 linkToDeath 误触发
    private val suProcess: java.lang.Process?,
    initialTarget: EmbeddedMapTarget,
    val virtualDisplayId: Int,
    initialWidth: Int,
    initialHeight: Int,
) {
    @Volatile
    var currentTarget: EmbeddedMapTarget = initialTarget
        private set

    val target: EmbeddedMapTarget
        get() = currentTarget
    @Volatile
    private var released: Boolean = false

    @Volatile
    private var vdWidth: Int = initialWidth.coerceAtLeast(320)

    @Volatile
    private var vdHeight: Int = initialHeight.coerceAtLeast(320)

    private val controlExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "RootMapControl").apply { isDaemon = true }
    }

    // 复用主线程触控透传缓冲，消除 60fps 滑动每帧分配 PointerProperties / PointerCoords 对象
    private var cachedPointerCount = 0
    private var cachedPointerProps = emptyArray<MotionEvent.PointerProperties>()
    private var cachedPointerCoords = emptyArray<MotionEvent.PointerCoords>()

    private var deathRecipient: IBinder.DeathRecipient? = null

    fun setOnHostDiedListener(onDied: () -> Unit) {
        if (released) return
        val recipient = IBinder.DeathRecipient {
            if (!released) {
                onDied()
            }
        }
        deathRecipient = recipient
        runCatching { hostBinder.linkToDeath(recipient, 0) }
    }

    fun updateSurface(surface: Surface?, width: Int, height: Int, dpi: Int): Boolean {
        if (released) return false
        val w = width.coerceAtLeast(320)
        val h = height.coerceAtLeast(320)
        vdWidth = w
        vdHeight = h
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(RootMapIpcContract.DESCRIPTOR)
            if (surface != null) {
                data.writeInt(1)
                surface.writeToParcel(data, 0)
            } else {
                data.writeInt(0)
            }
            data.writeInt(w)
            data.writeInt(h)
            data.writeInt(dpi)
            hostBinder.transact(RootMapIpcContract.TX_ATTACH_SURFACE, data, reply, 0)
            reply.readException()
            reply.readInt() > 0
        } catch (err: Throwable) {
            Log.w(TAG, "updateSurface failed: ${err.message}")
            false
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    fun resizeAsync(width: Int, height: Int, dpi: Int) {
        if (released) return
        val w = width.coerceAtLeast(320)
        val h = height.coerceAtLeast(320)
        vdWidth = w
        vdHeight = h
        runCatching {
            controlExecutor.execute { resize(w, h, dpi) }
        }
    }

    fun resize(width: Int, height: Int, dpi: Int) {
        if (released) return
        val w = width.coerceAtLeast(320)
        val h = height.coerceAtLeast(320)
        vdWidth = w
        vdHeight = h
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(RootMapIpcContract.DESCRIPTOR)
            data.writeInt(w)
            data.writeInt(h)
            data.writeInt(dpi)
            hostBinder.transact(RootMapIpcContract.TX_RESIZE, data, reply, 0)
            reply.readException()
        } catch (err: Throwable) {
            Log.w(TAG, "resize failed: ${err.message}")
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    /** 在不销毁虚拟屏的前提下，直接热切虚拟屏内的前台应用（自带地图 ↔ CarPlay 零重绘切换）。 */
    fun switchTargetAsync(
        newTarget: EmbeddedMapTarget,
        forceRestart: Boolean = false,
        onDone: ((Boolean, String) -> Unit)? = null,
    ) {
        if (released) {
            onDone?.invoke(false, "会话已释放")
            return
        }
        currentTarget = newTarget
        runCatching {
            controlExecutor.execute {
                val (ok, msg) = launchTargetFor(newTarget, forceRestart)
                onDone?.invoke(ok, msg)
            }
        }.onFailure { err ->
            onDone?.invoke(false, err.message ?: "切换失败")
        }
    }

    fun launchTargetAsync(forceRestart: Boolean = false, onDone: ((Boolean, String) -> Unit)? = null) {
        if (released) return
        val active = currentTarget
        runCatching {
            controlExecutor.execute {
                val (ok, msg) = launchTargetFor(active, forceRestart)
                onDone?.invoke(ok, msg)
            }
        }
    }

    fun launchTarget(forceRestart: Boolean = false): Pair<Boolean, String> =
        launchTargetFor(currentTarget, forceRestart)

    private fun launchTargetFor(
        activeTarget: EmbeddedMapTarget,
        forceRestart: Boolean,
    ): Pair<Boolean, String> {
        if (released) return false to "会话已释放"
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(RootMapIpcContract.DESCRIPTOR)
            data.writeString(activeTarget.packageName)
            data.writeString(activeTarget.activityName)
            data.writeInt(if (forceRestart) 1 else 0)
            hostBinder.transact(RootMapIpcContract.TX_LAUNCH_TARGET, data, reply, 0)
            reply.readException()
            val ok = reply.readInt() != 0
            val msg = reply.readString().orEmpty()
            ok to msg
        } catch (err: Throwable) {
            false to (err.message ?: "launchTarget error")
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    /**
     * 将 TextureView 接收到的原始触摸事件精准重映射为以虚拟屏 `(0, 0)` 为原点的纯净 `MotionEvent`，
     * 消除 TextureView 在右侧偏移时 `rawX/rawY` 错位，并通过 `FLAG_ONEWAY` 60fps 异步透传（支持单指拖动与双指捏合缩放）。
     */
    fun injectViewTouch(event: MotionEvent, viewWidth: Int, viewHeight: Int) {
        if (released) return
        val pointerCount = event.pointerCount.coerceAtLeast(1)
        if (cachedPointerCount != pointerCount) {
            cachedPointerCount = pointerCount
            cachedPointerProps = Array(pointerCount) { MotionEvent.PointerProperties() }
            cachedPointerCoords = Array(pointerCount) { MotionEvent.PointerCoords() }
        }
        val props = cachedPointerProps
        val coords = cachedPointerCoords
        for (idx in 0 until pointerCount) {
            event.getPointerProperties(idx, props[idx])
            val pc = coords[idx]
            event.getPointerCoords(idx, pc)
            pc.x = mapCoordinate(event.getX(idx), viewWidth, vdWidth)
            pc.y = mapCoordinate(event.getY(idx), viewHeight, vdHeight)
        }
        val mapped = MotionEvent.obtain(
            event.downTime,
            event.eventTime,
            event.action,
            pointerCount,
            props,
            coords,
            event.metaState,
            event.buttonState,
            event.xPrecision,
            event.yPrecision,
            event.deviceId,
            event.edgeFlags,
            InputDevice.SOURCE_TOUCHSCREEN,
            event.flags,
        )
        try {
            injectTouch(mapped)
        } finally {
            mapped.recycle()
        }
    }

    /** 60fps 异步非阻塞多指触控透传（支持单指拖动、点击与双指捏合缩放）。 */
    fun injectTouch(event: MotionEvent) {
        if (released) return
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(RootMapIpcContract.DESCRIPTOR)
            event.writeToParcel(data, 0)
            hostBinder.transact(RootMapIpcContract.TX_INJECT_MOTION, data, null, IBinder.FLAG_ONEWAY)
        } catch (_: Throwable) {
        } finally {
            data.recycle()
        }
    }

    fun sendBackKeyAsync() {
        if (released) return
        runCatching { controlExecutor.execute { sendBackKey() } }
    }

    fun sendBackKey() {
        if (released) return
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(RootMapIpcContract.DESCRIPTOR)
            hostBinder.transact(RootMapIpcContract.TX_SEND_BACK, data, reply, 0)
            reply.readException()
        } catch (_: Throwable) {
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    fun release() {
        if (released) return
        released = true
        deathRecipient?.let { rec ->
            runCatching { hostBinder.unlinkToDeath(rec, 0) }
        }
        deathRecipient = null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(RootMapIpcContract.DESCRIPTOR)
            hostBinder.transact(RootMapIpcContract.TX_RELEASE, data, reply, IBinder.FLAG_ONEWAY)
        } catch (_: Throwable) {
        } finally {
            reply.recycle()
            data.recycle()
        }
        runCatching { controlExecutor.shutdownNow() }
        runCatching { suProcess?.destroy() }
    }

    companion object {
        private const val TAG = "RootMapSession"
        private const val AMAP_AUTO_PACKAGE = "com.autonavi.amapauto"
        private const val AMAP_PACKAGE = "com.autonavi.minimap"

        internal fun mapCoordinate(localCoord: Float, viewSpan: Int, vdSpan: Int): Float {
            if (vdSpan <= 1) return 0f
            val scale = if (viewSpan > 0) vdSpan.toFloat() / viewSpan.toFloat() else 1f
            return (localCoord * scale).coerceIn(0f, (vdSpan - 1).toFloat())
        }

        fun resolveBestMapTarget(context: Context): EmbeddedMapTarget? {
            // 1. 优先领克 08 原车地图
            if (FlymeNaviBridge.isMapInstalled(context)) {
                return EmbeddedMapTarget(
                    packageName = FlymeMapConstants.MAP_PACKAGE,
                    activityName = FlymeMapConstants.MAP_MAIN_ACTIVITY,
                    displayLabel = "领克原车地图",
                    isFlymeCarMap = true,
                )
            }
            // 2. 次选高德车机版 / 本机高德地图
            resolvePackageLauncherTarget(context, AMAP_AUTO_PACKAGE, "高德车机版")?.let { return it }
            resolvePackageLauncherTarget(context, AMAP_PACKAGE, "高德地图")?.let { return it }
            return null
        }

        internal fun resolvePackageLauncherTarget(
            context: Context,
            packageName: String,
            label: String,
        ): EmbeddedMapTarget? {
            val pm = context.packageManager
            val queryIntent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(packageName)
            val ai = runCatching { pm.resolveActivity(queryIntent, 0)?.activityInfo }.getOrNull()
            if (ai != null) {
                return EmbeddedMapTarget(
                    packageName = ai.packageName,
                    activityName = ai.name,
                    displayLabel = label,
                    isFlymeCarMap = false,
                )
            }
            val launchComp = runCatching { pm.getLaunchIntentForPackage(packageName)?.component }.getOrNull()
            if (launchComp != null) {
                return EmbeddedMapTarget(
                    packageName = launchComp.packageName,
                    activityName = launchComp.className,
                    displayLabel = label,
                    isFlymeCarMap = false,
                )
            }
            return null
        }

        /**
         * 轻量检测本应用当前是否已具备虚拟屏启动特权（自动双通道探测，带 8 秒短期缓存）：
         * 1. 本地多路径 `su`（同时兼容领克车机 AOSP `su 0 /system/bin/sh -c` 与平板 Magisk/KernelSU `su -c`）；
         * 2. 本机回环 ADB（`127.0.0.1:5555`，覆盖车机限制普通 App 直接 `exec su` 但开放本地 ADB 的场景）。
         */
        fun isRootGrantedSync(
            context: Context? = null,
            forceRefresh: Boolean = false,
        ): Boolean = PrivilegedShellBridge.probeAccessSync(
            context = context,
            forceRefresh = forceRefresh,
        ).granted

        fun latestPrivilegedProbe(): PrivilegedAccessProbe = PrivilegedShellBridge.latestProbe()

        suspend fun start(
            context: Context,
            surface: Surface,
            width: Int,
            height: Int,
            dpi: Int,
            target: EmbeddedMapTarget,
            forceRestartTarget: Boolean = true,
            onCommitSession: ((RootMapSession) -> Boolean)? = null,
        ): Result<RootMapSession> = withContext(Dispatchers.IO) {
            runCatching {
                val apkPath = context.applicationInfo.sourceDir
                    ?: error("无法获取应用 APK 路径")
                val authority = "${context.packageName}.rootmap"
                val userId = Process.myUid() / 100000
                val appProcessBin = if (java.io.File("/system/bin/app_process64").exists()) {
                    "/system/bin/app_process64"
                } else {
                    "/system/bin/app_process"
                }

                val launchCandidates = PrivilegedShellBridge.resolveLaunchOrder(context)
                if (launchCandidates.isEmpty()) {
                    val detail = PrivilegedShellBridge.latestProbe().detail
                    error(
                        if (detail.isNotBlank()) {
                            "未检测到可用 Root 或本机 ADB 通道：$detail"
                        } else {
                            "未检测到可用 Root (su 0 / su -c) 或本机 ADB (127.0.0.1:5555)"
                        },
                    )
                }

                var hostBinder: IBinder? = null
                var aliveBinder: Binder? = null
                var activeSuProc: java.lang.Process? = null
                val attemptErrors = ArrayList<String>(launchCandidates.size)

                val targetUid = PrivilegedShellBridge.preferredHostUid()

                try {
                    for (candidate in launchCandidates) {
                        val token = UUID.randomUUID().toString().replace("-", "")
                        val ticket = RootMapHandshakeRegistry.registerPending(token)
                        val shellCmd =
                            "exec /system/bin/env CLASSPATH=${PrivilegedShellBridge.shellSingleQuote(apkPath)} $appProcessBin /system/bin ${RootDisplayHostMain::class.java.name} '$authority' '$token' '$userId'"

                        if (candidate.route == PrivilegedRoute.LOCAL_ADB) {
                            // 并发发起 ADB 后台启动并立即等待 Binder 握手：即使 dadb 读流延迟也不误杀已成功握手的进程！
                            val adbDeferred = async(Dispatchers.IO) {
                                PrivilegedShellBridge.startAdbDetachedHost(
                                    context = context,
                                    apkPath = apkPath,
                                    appProcessBin = appProcessBin,
                                    mainClassName = RootDisplayHostMain::class.java.name,
                                    authority = authority,
                                    token = token,
                                    userId = userId,
                                    targetUid = targetUid,
                                )
                            }
                            val binder = try {
                                withTimeoutOrNull(7_000L) { ticket.deferred.await() }
                            } catch (ce: CancellationException) {
                                RootMapHandshakeRegistry.cancelPending(token)
                                throw ce
                            }
                            if (binder != null) {
                                hostBinder = binder
                                aliveBinder = ticket.clientAliveBinder
                                activeSuProc = null
                                PrivilegedShellBridge.markRouteSucceeded(context, PrivilegedRoute.LOCAL_ADB)
                                break
                            }
                            RootMapHandshakeRegistry.cancelPending(token)
                            val adbResult = withTimeoutOrNull(1_500L) { adbDeferred.await() }
                            val launchInfo = when {
                                adbResult == null -> "ADB命令未返回"
                                adbResult.isFailure -> adbResult.exceptionOrNull()?.message ?: "ADB连接失败"
                                else -> adbResult.getOrNull().orEmpty().trim()
                            }
                            val logTail = if (launchInfo.contains("QQMAP_EXITED") || launchInfo.contains("QQMAP_STARTED")) {
                                PrivilegedShellBridge.readAdbHostLogTail(context)
                            } else {
                                ""
                            }
                            val merged = buildString {
                                append("ADB握手超时")
                                if (launchInfo.isNotBlank()) append(" [").append(launchInfo.take(220)).append(']')
                                if (logTail.isNotBlank() && !launchInfo.contains(logTail.take(24))) {
                                    append(" log=").append(logTail.take(320))
                                }
                            }
                            attemptErrors += merged
                        } else {
                            val suProc = try {
                                PrivilegedShellBridge.startSuHostProcess(candidate, shellCmd, targetUid = targetUid)
                            } catch (err: Throwable) {
                                RootMapHandshakeRegistry.cancelPending(token)
                                attemptErrors += "${candidate.route.storageValue}(${err.message ?: "启动失败"})"
                                continue
                            }

                            // 持续吸干全部输出至 EOF（仅留前 16 行排障），防止关闭管道触发 SIGPIPE 杀掉守护进程
                            val errBuf = StringBuilder()
                            Thread {
                                runCatching {
                                    var saved = 0
                                    suProc.inputStream.bufferedReader().useLines { lines ->
                                        lines.forEach { line ->
                                            if (saved < 16) {
                                                saved++
                                                synchronized(errBuf) {
                                                    if (errBuf.length < 900) errBuf.appendLine(line)
                                                }
                                            }
                                        }
                                    }
                                }
                            }.apply { isDaemon = true }.start()

                            val binder = try {
                                withTimeoutOrNull(6_000L) { ticket.deferred.await() }
                            } catch (ce: CancellationException) {
                                RootMapHandshakeRegistry.cancelPending(token)
                                runCatching { suProc.destroyForcibly() }
                                throw ce
                            }
                            if (binder != null) {
                                hostBinder = binder
                                aliveBinder = ticket.clientAliveBinder
                                activeSuProc = suProc
                                PrivilegedShellBridge.markRouteSucceeded(context, candidate.route, candidate.suBinary)
                                break
                            }
                            RootMapHandshakeRegistry.cancelPending(token)
                            runCatching { suProc.destroyForcibly() }
                            val detail = synchronized(errBuf) { errBuf.toString().trim() }
                            attemptErrors += "${candidate.route.storageValue}握手超时${if (detail.isNotBlank()) "($detail)" else ""}"
                        }
                    }

                    val boundHost = hostBinder ?: error(
                        "虚拟屏守护进程握手失败：${attemptErrors.joinToString(" | ").ifBlank { "请确认已授权 Root 或开启本机 ADB (127.0.0.1:5555)" }}",
                    )
                    val boundAlive = aliveBinder ?: error("握手令牌无效")

                    val safeW = width.coerceAtLeast(320)
                    val safeH = height.coerceAtLeast(320)
                    // 绑定 Surface 创建 VirtualDisplay
                    val vdResult = attachSurfaceSync(boundHost, surface, safeW, safeH, dpi)
                    val vdId = vdResult.first
                    if (vdId <= 0) {
                        // 务必通知已握手的远端守护进程优雅自毁，避免重复点击重试时残留多个孤儿 app_process64
                        sendReleaseOneWay(boundHost)
                        runCatching { activeSuProc?.destroyForcibly() }
                        error(vdResult.second.ifBlank { "创建虚拟屏失败" })
                    }

                    val session = RootMapSession(
                        hostBinder = boundHost,
                        clientAliveBinder = boundAlive,
                        suProcess = activeSuProc,
                        initialTarget = target,
                        virtualDisplayId = vdId,
                        initialWidth = safeW,
                        initialHeight = safeH,
                    )

                    val (launched, launchMsg) = session.launchTarget(forceRestart = forceRestartTarget)
                    if (!launched) {
                        Log.w(TAG, "launchTarget warning: $launchMsg")
                    }
                    // 在切回主线程前完成原子所有权交接，彻底消除 withContext 取消窗口导致的远端孤儿进程泄漏
                    if (onCommitSession != null && !onCommitSession(session)) {
                        session.release()
                        throw CancellationException("Map host disposed before session handoff")
                    }
                    session
                } catch (ce: CancellationException) {
                    hostBinder?.let { sendReleaseOneWay(it) }
                    runCatching { activeSuProc?.destroyForcibly() }
                    throw ce
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
            }
        }

        private fun sendReleaseOneWay(hostBinder: IBinder) {
            val data = Parcel.obtain()
            try {
                data.writeInterfaceToken(RootMapIpcContract.DESCRIPTOR)
                hostBinder.transact(RootMapIpcContract.TX_RELEASE, data, null, IBinder.FLAG_ONEWAY)
            } catch (_: Throwable) {
            } finally {
                data.recycle()
            }
        }

        private fun attachSurfaceSync(
            hostBinder: IBinder,
            surface: Surface,
            width: Int,
            height: Int,
            dpi: Int,
        ): Pair<Int, String> {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            return try {
                data.writeInterfaceToken(RootMapIpcContract.DESCRIPTOR)
                data.writeInt(1)
                surface.writeToParcel(data, 0)
                data.writeInt(width)
                data.writeInt(height)
                data.writeInt(dpi)
                hostBinder.transact(RootMapIpcContract.TX_ATTACH_SURFACE, data, reply, 0)
                reply.readException()
                val id = reply.readInt()
                val msg = reply.readString().orEmpty()
                id to msg
            } catch (err: Throwable) {
                -1 to (err.message ?: "attachSurface error")
            } finally {
                reply.recycle()
                data.recycle()
            }
        }
    }
}
