package com.qqmusic.car.navi

import android.content.Context
import android.graphics.Rect
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.Executors

/**
 * 领克 08 主屏 `TaskOrganizer` 宿主实时状态快照（由 `TX_GET_STATE` 返回，供客户端首屏黑屏复核与自愈使用）。
 */
data class CarTaskSplitHostState(
    val attached: Boolean,
    val mapTaskId: Int,
    val parked: Boolean,
    val foreground: Boolean,
    val visible: Boolean,
)

/**
 * 领克 08（Android 11 / API 30）主屏 `Display #0` `TaskOrganizer` 原生分屏客户端会话。
 * - 不直接引用任何 `android.window.*` Hidden API，完全通过 Binder 与特权进程 `CarTaskSplitHostMain` 通信；
 * - 负责启动并握手特权宿主、同步右侧地图槽位绝对屏幕像素矩形、响应全屏弹窗/退后台的 `park`/`resume`、
 *   以及在左侧音乐交互结束后恢复主屏焦点至高德以消除底栏「回到桌面」。
 */
class CarTaskSplitSession private constructor(
    private val hostBinder: IBinder,
    @Suppress("unused")
    private val clientAliveBinder: Binder, // 强引用防止 GC 误触发远端 linkToDeath 自动还原
    private val suProcess: java.lang.Process?,
    val mapTaskId: Int,
) {
    @Volatile
    private var released: Boolean = false

    @Volatile
    private var isParked: Boolean = false

    @Volatile
    private var lastBoundsKey: String = ""

    private val controlExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "CarTaskSplitControl").apply { isDaemon = true }
    }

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

    fun updateBoundsAsync(paneRect: Rect, cornerRadiusPx: Int = 0) {
        if (released || paneRect.width() < 240 || paneRect.height() < 240) return
        val key = "${paneRect.left},${paneRect.top},${paneRect.right},${paneRect.bottom},$cornerRadiusPx"
        if (key == lastBoundsKey) return
        lastBoundsKey = key
        val copy = Rect(paneRect)
        runCatching {
            controlExecutor.execute {
                if (released) return@execute
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                try {
                    data.writeInterfaceToken(CarTaskSplitIpcContract.DESCRIPTOR)
                    data.writeInt(copy.left)
                    data.writeInt(copy.top)
                    data.writeInt(copy.right)
                    data.writeInt(copy.bottom)
                    data.writeInt(cornerRadiusPx)
                    hostBinder.transact(CarTaskSplitIpcContract.TX_UPDATE_BOUNDS, data, reply, 0)
                    reply.readException()
                } catch (err: Throwable) {
                    Log.w(TAG, "updateBounds failed: ${err.message}")
                } finally {
                    reply.recycle()
                    data.recycle()
                }
            }
        }
    }

    fun parkAsync() {
        if (released || isParked) return
        isParked = true
        runCatching {
            controlExecutor.execute {
                if (released) return@execute
                transactNoArgs(CarTaskSplitIpcContract.TX_PARK, "park")
            }
        }
    }

    fun resumeAsync() {
        if (released) return
        isParked = false
        runCatching {
            controlExecutor.execute {
                if (released) return@execute
                transactNoArgs(CarTaskSplitIpcContract.TX_RESUME, "resume")
            }
        }
    }

    fun restoreStatusBarAsync() {
        if (released || isParked) return
        runCatching {
            controlExecutor.execute {
                if (released || isParked) return@execute
                transactNoArgs(CarTaskSplitIpcContract.TX_RESTORE_STATUS_BAR, "restoreStatusBar")
            }
        }
    }

    fun getStateAsync(onResult: (CarTaskSplitHostState?) -> Unit) {
        if (released) {
            onResult(null)
            return
        }
        runCatching {
            controlExecutor.execute {
                if (released) {
                    onResult(null)
                    return@execute
                }
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                try {
                    data.writeInterfaceToken(CarTaskSplitIpcContract.DESCRIPTOR)
                    hostBinder.transact(CarTaskSplitIpcContract.TX_GET_STATE, data, reply, 0)
                    reply.readException()
                    val attached = reply.readInt() != 0
                    val mapTaskId = reply.readInt()
                    val parked = reply.readInt() != 0
                    val foreground = reply.readInt() != 0
                    val visible = if (reply.dataAvail() >= 4) reply.readInt() != 0 else attached && !parked
                    onResult(
                        CarTaskSplitHostState(
                            attached = attached,
                            mapTaskId = mapTaskId,
                            parked = parked,
                            foreground = foreground,
                            visible = visible,
                        ),
                    )
                } catch (err: Throwable) {
                    Log.w(TAG, "getState failed: ${err.message}")
                    onResult(null)
                } finally {
                    reply.recycle()
                    data.recycle()
                }
            }
        }.onFailure {
            onResult(null)
        }
    }

    fun relaunchMapAsync(forceRestart: Boolean = false, onDone: ((Boolean, String) -> Unit)? = null) {
        if (released) {
            onDone?.invoke(false, "会话已释放")
            return
        }
        isParked = false
        runCatching {
            controlExecutor.execute {
                if (released) {
                    onDone?.invoke(false, "会话已释放")
                    return@execute
                }
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                try {
                    data.writeInterfaceToken(CarTaskSplitIpcContract.DESCRIPTOR)
                    data.writeInt(if (forceRestart) 1 else 0)
                    hostBinder.transact(CarTaskSplitIpcContract.TX_RELAUNCH_MAP, data, reply, 0)
                    reply.readException()
                    val ok = reply.readInt() != 0
                    reply.readInt() // mapTaskId
                    val msg = reply.readString().orEmpty()
                    onDone?.invoke(ok, msg)
                } catch (err: Throwable) {
                    onDone?.invoke(false, err.message ?: "relaunchMap error")
                } finally {
                    reply.recycle()
                    data.recycle()
                }
            }
        }
    }

    fun release() {
        if (released) return
        released = true
        deathRecipient?.let { rec ->
            runCatching { hostBinder.unlinkToDeath(rec, 0) }
        }
        deathRecipient = null
        sendReleaseOneWay(hostBinder)
        runCatching { controlExecutor.shutdownNow() }
        // 注意：不要立即 destroyForcibly，给远端宿主留出 ~150ms 执行 unregisterOrganizer 还原系统任务栈，
        // 宿主处理完 TX_RELEASE 后会立即自退出；仅在后台线程兜底清理进程句柄。
        val proc = suProcess
        if (proc != null) {
            Thread {
                runCatching {
                    Thread.sleep(350L)
                    if (proc.isAlive) proc.destroy()
                }
            }.apply { isDaemon = true }.start()
        }
    }

    private fun transactNoArgs(code: Int, label: String) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(CarTaskSplitIpcContract.DESCRIPTOR)
            hostBinder.transact(code, data, reply, 0)
            reply.readException()
        } catch (err: Throwable) {
            Log.w(TAG, "$label failed: ${err.message}")
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    companion object {
        private const val TAG = "CarTaskSplitSession"

        suspend fun start(
            context: Context,
            paneRect: Rect,
            cornerRadiusPx: Int,
            target: EmbeddedMapTarget,
            launcherTaskId: Int,
            forceRestartTarget: Boolean = false,
            onCommitSession: ((CarTaskSplitSession) -> Boolean)? = null,
        ): Result<CarTaskSplitSession> = withContext(Dispatchers.IO) {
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
                            "未检测到可用特权通道：$detail"
                        } else {
                            "未检测到可用 Root (su 1000) 或本机 ADB 通道"
                        },
                    )
                }

                // TaskOrganizer 强依赖 UID 1000 (system) 具备 MANAGE_ACTIVITY_STACKS 与 setFocusedTask 权限
                val targetUid = Process.SYSTEM_UID
                var hostBinder: IBinder? = null
                var aliveBinder: Binder? = null
                var activeSuProc: java.lang.Process? = null
                val attemptErrors = ArrayList<String>(launchCandidates.size)

                try {
                    for (candidate in launchCandidates) {
                        val token = UUID.randomUUID().toString().replace("-", "")
                        val ticket = RootMapHandshakeRegistry.registerPending(token)
                        val shellCmd =
                            "exec /system/bin/env CLASSPATH=${PrivilegedShellBridge.shellSingleQuote(apkPath)} $appProcessBin /system/bin ${CarTaskSplitHostMain::class.java.name} '$authority' '$token' '$userId'"

                        if (candidate.route == PrivilegedRoute.LOCAL_ADB) {
                            val adbDeferred = async(Dispatchers.IO) {
                                PrivilegedShellBridge.startAdbDetachedHost(
                                    context = context,
                                    apkPath = apkPath,
                                    appProcessBin = appProcessBin,
                                    mainClassName = CarTaskSplitHostMain::class.java.name,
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
                            attemptErrors += "ADB握手超时${if (launchInfo.isNotBlank()) " [$launchInfo]" else ""}"
                        } else {
                            val suProc = try {
                                PrivilegedShellBridge.startSuHostProcess(candidate, shellCmd, targetUid = targetUid)
                            } catch (err: Throwable) {
                                RootMapHandshakeRegistry.cancelPending(token)
                                attemptErrors += "${candidate.route.storageValue}(${err.message ?: "启动失败"})"
                                continue
                            }

                            // 持续吸干子进程全部输出至 EOF（仅缓存前 20 行诊断），绝不提前关闭管道以免触发 SIGPIPE 杀掉宿主！
                            val errBuf = StringBuilder()
                            Thread {
                                runCatching {
                                    var saved = 0
                                    suProc.inputStream.bufferedReader().useLines { lines ->
                                        lines.forEach { line ->
                                            if (saved < 20) {
                                                saved++
                                                synchronized(errBuf) {
                                                    if (errBuf.length < 1000) errBuf.appendLine(line)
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
                        "主屏分屏宿主握手失败：${attemptErrors.joinToString(" | ").ifBlank { "特权通道不可用" }}",
                    )
                    val boundAlive = aliveBinder ?: error("主屏分屏握手令牌无效")

                    val attachRes = configureAndAttachSync(
                        hostBinder = boundHost,
                        paneRect = paneRect,
                        cornerRadiusPx = cornerRadiusPx,
                        target = target,
                        launcherTaskId = launcherTaskId,
                        launcherPackage = context.packageName,
                        forceRestart = forceRestartTarget,
                    )
                    if (!attachRes.first) {
                        sendReleaseOneWay(boundHost)
                        runCatching { activeSuProc?.destroyForcibly() }
                        error(attachRes.third.ifBlank { "主屏 TaskOrganizer 挂载地图失败" })
                    }

                    val session = CarTaskSplitSession(
                        hostBinder = boundHost,
                        clientAliveBinder = boundAlive,
                        suProcess = activeSuProc,
                        mapTaskId = attachRes.second,
                    ).apply {
                        lastBoundsKey = "${paneRect.left},${paneRect.top},${paneRect.right},${paneRect.bottom},$cornerRadiusPx"
                    }
                    // 在切回主线程前完成原子所有权交接，彻底消除 withContext 取消窗口导致的远端孤儿进程泄漏
                    if (onCommitSession != null && !onCommitSession(session)) {
                        session.release()
                        throw CancellationException("Split map host disposed before session handoff")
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

        private fun configureAndAttachSync(
            hostBinder: IBinder,
            paneRect: Rect,
            cornerRadiusPx: Int,
            target: EmbeddedMapTarget,
            launcherTaskId: Int,
            launcherPackage: String,
            forceRestart: Boolean,
        ): Triple<Boolean, Int, String> {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            return try {
                data.writeInterfaceToken(CarTaskSplitIpcContract.DESCRIPTOR)
                data.writeInt(paneRect.left)
                data.writeInt(paneRect.top)
                data.writeInt(paneRect.right)
                data.writeInt(paneRect.bottom)
                data.writeInt(cornerRadiusPx)
                data.writeString(target.packageName)
                data.writeString(target.activityName)
                data.writeInt(launcherTaskId)
                data.writeString(launcherPackage)
                data.writeInt(if (forceRestart) 1 else 0)
                hostBinder.transact(CarTaskSplitIpcContract.TX_CONFIGURE_AND_ATTACH, data, reply, 0)
                reply.readException()
                val ok = reply.readInt() != 0
                val mapTaskId = reply.readInt()
                val msg = reply.readString().orEmpty()
                Triple(ok, mapTaskId, msg)
            } catch (err: Throwable) {
                Triple(false, -1, err.message ?: "configureAndAttach error")
            } finally {
                reply.recycle()
                data.recycle()
            }
        }

        private fun sendReleaseOneWay(hostBinder: IBinder) {
            val data = Parcel.obtain()
            try {
                data.writeInterfaceToken(CarTaskSplitIpcContract.DESCRIPTOR)
                hostBinder.transact(CarTaskSplitIpcContract.TX_RELEASE, data, null, IBinder.FLAG_ONEWAY)
            } catch (_: Throwable) {
            } finally {
                data.recycle()
            }
        }
    }
}
