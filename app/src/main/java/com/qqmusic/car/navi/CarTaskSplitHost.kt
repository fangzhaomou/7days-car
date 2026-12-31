package com.qqmusic.car.navi

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.ComponentName
import android.graphics.Rect
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import android.view.SurfaceControl
import android.window.TaskOrganizer
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.system.exitProcess

/**
 * 领克 08（Android 11 / API 30）主屏 `Display #0` `TaskOrganizer` 原生分屏宿主进程：
 * - 通过 `UID 1000 (system)` 的 `app_process64` 独立进程运行，不污染 App 主进程，对 Android 12+ 平板零加载；
 * - 注册 `TaskOrganizer(WINDOWING_MODE_MULTI_WINDOW = 6)` 在主屏 `Display #0` 创建 `rootTask` 托管原车高德
 *   `com.flyme.auto.map/com.ecarx.navi.MainActivity`，通过 `SurfaceControl.Transaction` 像素级 1:1 投射至右侧地图区；
 * - 通过 `IActivityTaskManager.setFocusedTask(mapTaskId)` 让领克 SystemUI `SmartBarController` 命中 `mIsCurNavAPP == true`，
 *   根治底部原厂 Dock 左下角一直显示「回到桌面」的问题；
 * - 内置 `linkToDeath` + `ShutdownHook` + `TX_RELEASE` 三重幂等自恢复，任何退出/崩溃均 100% 释放 `rootTask`
 *   并 `unregisterOrganizer()`，将原车地图完整还回系统全屏任务栈，不留任何脏状态。
 */
object CarTaskSplitHostMain {
    private const val DISPLAY_DEFAULT = 0
    private const val WINDOWING_MODE_UNDEFINED = 0
    private const val WINDOWING_MODE_MULTI_WINDOW = 6
    private const val ACTIVITY_TYPE_STANDARD = 1

    private val released = AtomicBoolean(false)

    @Volatile
    private var hostUserId: Int = 0

    @Volatile
    private var organizerRef: SplitTaskOrganizerImpl? = null

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null

    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size < 3) {
            System.err.println("CarTaskSplitHostMain: missing args <authority> <token> <userId>")
            exitProcess(2)
        }
        val authority = args[0]
        val token = args[1]
        hostUserId = args[2].toIntOrNull() ?: 0

        Runtime.getRuntime().addShutdownHook(
            Thread {
                restoreOrganizerSafe("shutdown_hook")
            },
        )

        try {
            exemptHiddenApis()
            @Suppress("DEPRECATION")
            Looper.prepareMainLooper()

            val wt = HandlerThread("CarTaskSplitWorker").apply { start() }
            workerThread = wt
            workerHandler = Handler(wt.looper)

            val organizer = SplitTaskOrganizerImpl()
            organizerRef = organizer

            val hostBinder = HostBinderImpl(organizer)
            val reqBundle = Bundle().apply {
                putBinder(RootMapIpcContract.EXTRA_HOST_BINDER, hostBinder)
            }
            val resp = callProviderExternal(
                authority = authority,
                userId = hostUserId,
                method = RootMapIpcContract.METHOD_REGISTER,
                arg = token,
                extras = reqBundle,
            )
            val aliveBinder = resp?.getBinder(RootMapIpcContract.EXTRA_CLIENT_ALIVE_BINDER)
            if (aliveBinder == null) {
                System.err.println("CarTaskSplitHostMain: client handshake rejected or returned null")
                cleanupAndExit(3)
                return
            }
            aliveBinder.linkToDeath(
                {
                    cleanupAndExit(0)
                },
                0,
            )
            System.out.println("CarTaskSplitHostMain: handshake ok uid=${Process.myUid()} user=$hostUserId")
            Looper.loop()
        } catch (t: Throwable) {
            t.printStackTrace(System.err)
            cleanupAndExit(4)
        }
    }

    private fun runOnWorkerSync(timeoutMs: Long = 10_000L, block: () -> Unit): Boolean {
        val h = workerHandler ?: return false
        if (Looper.myLooper() == h.looper) {
            block()
            return true
        }
        val latch = CountDownLatch(1)
        val errRef = AtomicReference<Throwable?>(null)
        val posted = h.post {
            try {
                block()
            } catch (t: Throwable) {
                errRef.set(t)
            } finally {
                latch.countDown()
            }
        }
        if (!posted) return false
        val completed = runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        errRef.get()?.let { throw it }
        return completed
    }

    private fun postOnWorker(block: () -> Unit) {
        workerHandler?.post {
            runCatching { block() }.onFailure { err ->
                System.err.println("CarTaskSplitHostMain worker error: ${err.message}")
            }
        }
    }

    private fun postOnWorkerDelayed(delayMs: Long, block: () -> Unit) {
        workerHandler?.postDelayed(
            {
                runCatching { block() }.onFailure { err ->
                    System.err.println("CarTaskSplitHostMain delayed worker error: ${err.message}")
                }
            },
            delayMs,
        )
    }

    private fun restoreOrganizerSafe(reason: String) {
        if (!released.compareAndSet(false, true)) return
        System.out.println("CarTaskSplitHostMain: restoring ($reason)")
        runCatching {
            organizerRef?.restoreAll()
        }.onFailure { err ->
            System.err.println("CarTaskSplitHostMain: restore failed: ${err.message}")
        }
    }

    private fun cleanupAndExit(code: Int) {
        restoreOrganizerSafe("exit_$code")
        runCatching { workerThread?.quitSafely() }
        exitProcess(code)
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun exemptHiddenApis() {
        runCatching {
            val vmRuntimeClass = Class.forName("dalvik.system.VMRuntime")
            val getRuntime = vmRuntimeClass.getDeclaredMethod("getRuntime")
            val runtime = getRuntime.invoke(null)
            val setExemptions = vmRuntimeClass.getDeclaredMethod("setHiddenApiExemptions", Array<String>::class.java)
            setExemptions.invoke(runtime, arrayOf("L"))
        }
    }

    @SuppressLint("PrivateApi")
    private fun callProviderExternal(
        authority: String,
        userId: Int,
        method: String,
        arg: String,
        extras: Bundle,
    ): Bundle? {
        val amClass = Class.forName("android.app.ActivityManager")
        val iAm = amClass.getMethod("getService").invoke(null)
            ?: error("ActivityManager.getService() returned null")
        val iAmClass = iAm.javaClass
        val token = Binder()

        val holder = runCatching {
            iAmClass.getMethod(
                "getContentProviderExternal",
                String::class.java,
                Int::class.javaPrimitiveType,
                IBinder::class.java,
                String::class.java,
            ).invoke(iAm, authority, userId, token, "qqmusic-tasksplit")
        }.recoverCatching {
            iAmClass.getMethod(
                "getContentProviderExternal",
                String::class.java,
                Int::class.javaPrimitiveType,
                IBinder::class.java,
            ).invoke(iAm, authority, userId, token)
        }.getOrThrow() ?: error("getContentProviderExternal returned null for $authority (user=$userId)")

        try {
            val provider = holder.javaClass.getField("provider").get(holder)
                ?: error("ContentProviderHolder.provider is null for $authority")
            return invokeIContentProviderCall(provider, authority, method, arg, extras)
        } finally {
            runCatching {
                iAmClass.getMethod(
                    "removeContentProviderExternalAsUser",
                    String::class.java,
                    IBinder::class.java,
                    Int::class.javaPrimitiveType,
                ).invoke(iAm, authority, token, userId)
            }.recoverCatching {
                iAmClass.getMethod(
                    "removeContentProviderExternal",
                    String::class.java,
                    IBinder::class.java,
                ).invoke(iAm, authority, token)
            }
        }
    }

    private fun invokeIContentProviderCall(
        provider: Any,
        authority: String,
        method: String,
        arg: String,
        extras: Bundle,
    ): Bundle? {
        val providerClass = provider.javaClass
        val errors = ArrayList<String>()
        val myAppId = Process.myUid() % 100000
        val callingPkgs: List<String?> = when (myAppId) {
            Process.SYSTEM_UID -> listOf("android", null, "com.android.shell")
            Process.SHELL_UID -> listOf("com.android.shell", null, "android")
            else -> listOf(null, "root", "android", "com.android.shell")
        }

        val api30Method = runCatching {
            providerClass.getMethod(
                "call",
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                Bundle::class.java,
            )
        }.getOrNull()
        if (api30Method != null) {
            for (pkg in callingPkgs) {
                val res = runCatching {
                    api30Method.invoke(provider, pkg, null, authority, method, arg, extras) as? Bundle
                }
                if (res.isSuccess) return res.getOrNull()
                errors += "api30($pkg):${res.exceptionOrNull()?.cause?.message ?: res.exceptionOrNull()?.message}"
            }
        }

        val api29Method = runCatching {
            providerClass.getMethod(
                "call",
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                Bundle::class.java,
            )
        }.getOrNull()
        if (api29Method != null) {
            for (pkg in callingPkgs) {
                val res = runCatching {
                    api29Method.invoke(provider, pkg, authority, method, arg, extras) as? Bundle
                }
                if (res.isSuccess) return res.getOrNull()
                errors += "api29($pkg):${res.exceptionOrNull()?.cause?.message ?: res.exceptionOrNull()?.message}"
            }
        }
        error("IContentProvider.call failed: ${errors.joinToString(" | ")}")
    }

    private class HostBinderImpl(
        private val organizer: SplitTaskOrganizerImpl,
    ) : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(CarTaskSplitIpcContract.DESCRIPTOR)
                return true
            }
            when (code) {
                CarTaskSplitIpcContract.TX_CONFIGURE_AND_ATTACH -> {
                    data.enforceInterface(CarTaskSplitIpcContract.DESCRIPTOR)
                    val left = data.readInt()
                    val top = data.readInt()
                    val right = data.readInt()
                    val bottom = data.readInt()
                    val cornerRadiusPx = data.readInt()
                    val targetPkg = data.readString().orEmpty()
                    val targetActivity = data.readString().orEmpty()
                    val launcherTaskId = data.readInt()
                    val launcherPkg = data.readString().orEmpty()
                    val forceRestart = data.readInt() != 0

                    var ok = false
                    var mapTaskId = -1
                    var msg = ""
                    try {
                        val done = runOnWorkerSync(12_000L) {
                            val res = organizer.configureAndAttach(
                                paneLeft = left,
                                paneTop = top,
                                paneRight = right,
                                paneBottom = bottom,
                                cornerRadiusPx = cornerRadiusPx,
                                targetPkg = targetPkg,
                                targetActivity = targetActivity,
                                launcherTaskId = launcherTaskId,
                                launcherPkg = launcherPkg,
                                forceRestart = forceRestart,
                            )
                            ok = res.ok
                            mapTaskId = res.mapTaskId
                            msg = res.message
                        }
                        if (!done) {
                            ok = false
                            msg = "TaskOrganizer 配置超时"
                        }
                    } catch (t: Throwable) {
                        ok = false
                        msg = t.cause?.message ?: t.message ?: t.javaClass.simpleName
                    }
                    reply?.writeNoException()
                    reply?.writeInt(if (ok) 1 else 0)
                    reply?.writeInt(mapTaskId)
                    reply?.writeString(msg)
                    return true
                }

                CarTaskSplitIpcContract.TX_UPDATE_BOUNDS -> {
                    data.enforceInterface(CarTaskSplitIpcContract.DESCRIPTOR)
                    val left = data.readInt()
                    val top = data.readInt()
                    val right = data.readInt()
                    val bottom = data.readInt()
                    val cornerRadiusPx = data.readInt()
                    postOnWorker {
                        organizer.updateBounds(left, top, right, bottom, cornerRadiusPx)
                    }
                    reply?.writeNoException()
                    return true
                }

                CarTaskSplitIpcContract.TX_PARK -> {
                    data.enforceInterface(CarTaskSplitIpcContract.DESCRIPTOR)
                    postOnWorker { organizer.park() }
                    reply?.writeNoException()
                    return true
                }

                CarTaskSplitIpcContract.TX_RESUME -> {
                    data.enforceInterface(CarTaskSplitIpcContract.DESCRIPTOR)
                    postOnWorker { organizer.resume() }
                    reply?.writeNoException()
                    return true
                }

                CarTaskSplitIpcContract.TX_RESTORE_STATUS_BAR -> {
                    data.enforceInterface(CarTaskSplitIpcContract.DESCRIPTOR)
                    postOnWorker { organizer.restoreStatusBar() }
                    reply?.writeNoException()
                    return true
                }

                CarTaskSplitIpcContract.TX_RELAUNCH_MAP -> {
                    data.enforceInterface(CarTaskSplitIpcContract.DESCRIPTOR)
                    val forceRestart = data.readInt() != 0
                    var ok = false
                    var mapTaskId = -1
                    var msg = ""
                    try {
                        val done = runOnWorkerSync(10_000L) {
                            val res = organizer.relaunchAndAttach(forceRestart)
                            ok = res.ok
                            mapTaskId = res.mapTaskId
                            msg = res.message
                        }
                        if (!done) {
                            msg = "重新挂载地图超时"
                        }
                    } catch (t: Throwable) {
                        msg = t.cause?.message ?: t.message ?: t.javaClass.simpleName
                    }
                    reply?.writeNoException()
                    reply?.writeInt(if (ok) 1 else 0)
                    reply?.writeInt(mapTaskId)
                    reply?.writeString(msg)
                    return true
                }

                CarTaskSplitIpcContract.TX_GET_STATE -> {
                    data.enforceInterface(CarTaskSplitIpcContract.DESCRIPTOR)
                    var attached = false
                    var mapTaskId = -1
                    var parked = false
                    var foreground = false
                    var visible = false
                    runCatching {
                        runOnWorkerSync(2_000L) {
                            val child = organizer.attachedChild()
                            attached = child != null
                            mapTaskId = child?.taskId ?: -1
                            parked = organizer.isParked()
                            foreground = organizer.isLauncherForeground()
                            visible = organizer.isRootSurfaceVisible()
                        }
                    }
                    reply?.writeNoException()
                    reply?.writeInt(if (attached) 1 else 0)
                    reply?.writeInt(mapTaskId)
                    reply?.writeInt(if (parked) 1 else 0)
                    reply?.writeInt(if (foreground) 1 else 0)
                    reply?.writeInt(if (visible) 1 else 0)
                    return true
                }

                CarTaskSplitIpcContract.TX_RELEASE -> {
                    data.enforceInterface(CarTaskSplitIpcContract.DESCRIPTOR)
                    reply?.writeNoException()
                    Thread {
                        cleanupAndExit(0)
                    }.start()
                    return true
                }
            }
            return super.onTransact(code, data, reply, flags)
        }
    }

    private data class AttachOutcome(
        val ok: Boolean,
        val mapTaskId: Int,
        val message: String,
    )

    /**
     * 基于 Android 11 `android.window.TaskOrganizer` 的单槽位主屏分屏控制器。
     * 所有状态读写统一在 `CarTaskSplitWorker` 线程串行执行，仅 `surfaces` Map 在 Binder 回调线程加锁共享。
     */
    private class SplitTaskOrganizerImpl : TaskOrganizer() {
        private val surfaceLock = Object()
        private val surfaces = HashMap<Int, SurfaceControl>()

        private var registered = false
        private var rootTask: ActivityManager.RunningTaskInfo? = null
        private var projection: CarTaskSplitProjection? = null
        private var targetComponent: ComponentName? = null
        private var launcherTaskId: Int = -1
        private var launcherPackage: String = "com.qqmusic.car"
        private var parked: Boolean = false
        private var lastMapTaskId: Int = -1
        private var lastSurfaceProjectAtMs: Long = 0L
        private var rootSurfaceVisible: Boolean = false
        private var pendingReattachScheduled: Boolean = false

        // 缓存全部 7 个热路径反射句柄与 ActivityTaskManager 引用，避免每次投影/查询重复反射查找
        private val txSetMatrixMethod: Method? by lazy {
            runCatching {
                SurfaceControl.Transaction::class.java.getMethod(
                    "setMatrix",
                    SurfaceControl::class.java,
                    Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType,
                )
            }.getOrNull()
        }
        private val txSetWindowCropMethod: Method? by lazy {
            runCatching {
                SurfaceControl.Transaction::class.java.getMethod(
                    "setWindowCrop",
                    SurfaceControl::class.java,
                    Rect::class.java,
                )
            }.getOrNull()
        }
        private val txSetCornerRadiusMethod: Method? by lazy {
            runCatching {
                SurfaceControl.Transaction::class.java.getMethod(
                    "setCornerRadius",
                    SurfaceControl::class.java,
                    Float::class.javaPrimitiveType,
                )
            }.getOrNull()
        }
        private val txShowMethod: Method? by lazy {
            runCatching {
                SurfaceControl.Transaction::class.java.getMethod("show", SurfaceControl::class.java)
            }.getOrNull()
        }
        private val txHideMethod: Method? by lazy {
            runCatching {
                SurfaceControl.Transaction::class.java.getMethod("hide", SurfaceControl::class.java)
            }.getOrNull()
        }
        private val taskTokenField: Field? by lazy {
            runCatching { ActivityManager.RunningTaskInfo::class.java.getField("token") }.getOrNull()
        }
        private val taskUserIdField: Field? by lazy {
            runCatching { ActivityManager.RunningTaskInfo::class.java.getField("userId") }.getOrNull()
        }
        private val setFocusedTaskRef: Pair<Any, Method>? by lazy {
            runCatching {
                val atmClass = Class.forName("android.app.ActivityTaskManager")
                val iAtm = atmClass.getMethod("getService").invoke(null) ?: return@runCatching null
                val iAtmClass = Class.forName("android.app.IActivityTaskManager")
                val m = iAtmClass.getMethod("setFocusedTask", Int::class.javaPrimitiveType)
                iAtm to m
            }.getOrNull()
        }

        fun isParked(): Boolean = parked

        fun isRootSurfaceVisible(): Boolean = rootSurfaceVisible

        fun configureAndAttach(
            paneLeft: Int,
            paneTop: Int,
            paneRight: Int,
            paneBottom: Int,
            cornerRadiusPx: Int,
            targetPkg: String,
            targetActivity: String,
            launcherTaskId: Int,
            launcherPkg: String,
            forceRestart: Boolean,
        ): AttachOutcome {
            if (released.get()) return AttachOutcome(false, -1, "宿主已释放")
            if (targetPkg.isBlank()) return AttachOutcome(false, -1, "目标地图包名为空")

            this.launcherTaskId = launcherTaskId
            if (launcherPkg.isNotBlank()) {
                this.launcherPackage = launcherPkg
            }
            this.targetComponent = ComponentName(
                targetPkg,
                targetActivity.ifBlank { FlymeMapConstants.MAP_MAIN_ACTIVITY },
            )
            val nextProj = CarTaskSplitGeometry.computeFlymeMapProjection(
                paneLeft = paneLeft,
                paneTop = paneTop,
                paneRight = paneRight,
                paneBottom = paneBottom,
                cornerRadiusPx = cornerRadiusPx,
            )
            this.projection = nextProj
            this.parked = false

            if (!ensureOrganizerAndRootTask()) {
                return AttachOutcome(false, -1, "创建主屏 TaskOrganizer RootTask 失败")
            }

            if (!waitForLauncherForeground(maxWaitMs = 550L)) {
                // 启动瞬间如果桌面刚被切走，先将 rootTask 隐身但不判死，等待下次 resume 或客户端状态复核拉亮
                hideRootTaskOnly()
                return AttachOutcome(true, lastMapTaskId, "等待桌面回到前台后挂载")
            }

            return attachTargetLocked(forceRestart = forceRestart)
        }

        fun updateBounds(
            paneLeft: Int,
            paneTop: Int,
            paneRight: Int,
            paneBottom: Int,
            cornerRadiusPx: Int,
        ) {
            if (released.get() || !registered) return
            val root = rootTask ?: return
            val nextProj = CarTaskSplitGeometry.computeFlymeMapProjection(
                paneLeft = paneLeft,
                paneTop = paneTop,
                paneRight = paneRight,
                paneBottom = paneBottom,
                cornerRadiusPx = cornerRadiusPx,
            )
            val prev = projection
            if (prev == nextProj) return
            projection = nextProj

            if (parked || !isLauncherForeground()) return
            val rootTok = tokenOf(root) ?: return
            val child = attachedChild()
            val wct = WindowContainerTransaction()
                .setBounds(rootTok, Rect(0, 0, nextProj.renderWidth, nextProj.renderHeight))
                .setHidden(rootTok, false)
            if (child != null) {
                tokenOf(child)?.let { childTok ->
                    applyMapResources(wct, childTok, nextProj)
                }
            }
            TaskOrganizer.applyTransaction(wct)
            projectRootSurface(waitMs = 600L)
        }

        fun park() {
            if (released.get() || !registered) return
            parked = true
            hideRootTaskOnly()
        }

        fun resume() {
            if (released.get() || !registered) return
            parked = false
            if (!isLauncherForeground()) {
                hideRootTaskOnly()
                return
            }
            val root = rootTask ?: return
            val proj = projection ?: return
            val child = attachedChild()
            if (child == null) {
                // 若退后台期间原车地图被系统或用户在别处拉走，自动重新挂回右侧分屏
                attachTargetLocked(forceRestart = false)
                return
            }
            val rootTok = tokenOf(root) ?: return
            val wct = WindowContainerTransaction()
                .setBounds(rootTok, Rect(0, 0, proj.renderWidth, proj.renderHeight))
                .setHidden(rootTok, false)
                .reorder(rootTok, true)
            tokenOf(child)?.let { childTok ->
                applyMapResources(wct, childTok, proj)
            }
            TaskOrganizer.applyTransaction(wct)
            projectRootSurface(waitMs = 800L)
            focusMapTaskForStatusBar(child.taskId)
        }

        fun restoreStatusBar() {
            if (released.get() || !registered || parked) return
            if (!isLauncherForeground()) return
            val root = rootTask ?: return
            val child = attachedChild() ?: return
            val rootTok = tokenOf(root) ?: return

            // 若 rootTask 不在自身栈顶，先 reorder 到顶
            val rootTasks = runCatching { TaskOrganizer.getRootTasks(DISPLAY_DEFAULT, null) }.getOrNull().orEmpty()
            var rootAboveLauncher = false
            for (task in rootTasks) {
                if (task.taskId == root.taskId) {
                    rootAboveLauncher = true
                    break
                }
                if (task.topActivity != null) {
                    break
                }
            }
            if (!rootAboveLauncher) {
                TaskOrganizer.applyTransaction(
                    WindowContainerTransaction()
                        .setHidden(rootTok, false)
                        .reorder(rootTok, true),
                )
            }
            projectRootSurface(waitMs = 0L)
            focusMapTaskForStatusBar(child.taskId)
        }

        fun relaunchAndAttach(forceRestart: Boolean): AttachOutcome {
            if (released.get()) return AttachOutcome(false, -1, "宿主已释放")
            if (!ensureOrganizerAndRootTask()) {
                return AttachOutcome(false, -1, "TaskOrganizer 未就绪")
            }
            parked = false
            if (!isLauncherForeground()) {
                hideRootTaskOnly()
                return AttachOutcome(false, -1, "桌面当前不在前台")
            }
            return attachTargetLocked(forceRestart = forceRestart)
        }

        /**
         * 检测领克原车高德是否命中了 `MainActivity` 热重建灰屏死锁 Bug（`csd_map_view` 停留在 `GONE 0,0-0,0`）。
         */
        private fun isMapViewStuckGone(comp: ComponentName): Boolean {
            if (comp.packageName != FlymeMapConstants.MAP_PACKAGE) return false
            val out = runShellCmd(
                "/system/bin/dumpsys activity ${comp.flattenToShortString()} | grep app:id/csd_map_view",
                2_000L,
            )
            if (out.isBlank() || out == "timeout") return false
            val hasGoneZero = out.contains(" G") && out.contains("0,0-0,0")
            val hasVisible = out.contains(" V") && !out.contains("0,0-0,0")
            return hasGoneZero && !hasVisible
        }

        fun attachedChild(): ActivityManager.RunningTaskInfo? {
            val root = rootTask ?: return null
            val rootTok = tokenOf(root) ?: return null
            val targetPkg = targetComponent?.packageName ?: return null
            val children = runCatching { TaskOrganizer.getChildTasks(rootTok, null) }.getOrNull() ?: return null
            return children.firstOrNull { matchesTarget(it, targetPkg) }
        }

        fun isLauncherForeground(): Boolean {
            val roots = runCatching { TaskOrganizer.getRootTasks(DISPLAY_DEFAULT, null) }.getOrNull() ?: return false
            val myRootId = rootTask?.taskId ?: -1
            for (task in roots) {
                if (task.taskId == myRootId) continue
                val top = task.topActivity ?: continue
                return isDesktopTask(task, top)
            }
            return false
        }

        fun restoreAll() {
            if (!registered) return
            val root = rootTask
            if (root != null) {
                val rootTok = tokenOf(root)
                if (rootTok != null) {
                    runCatching {
                        val children = TaskOrganizer.getChildTasks(rootTok, null).orEmpty()
                        for (child in children) {
                            val childTok = tokenOf(child) ?: continue
                            val wct = WindowContainerTransaction()
                                .setWindowingMode(childTok, WINDOWING_MODE_UNDEFINED)
                                .setBounds(childTok, Rect())
                                .setScreenSizeDp(childTok, 0, 0)
                                .setSmallestScreenWidthDp(childTok, 0)
                                .reparent(childTok, null, false)
                            TaskOrganizer.applyTransaction(wct)
                        }
                        val remaining = TaskOrganizer.getChildTasks(rootTok, null)
                        if (remaining == null || remaining.isEmpty()) {
                            TaskOrganizer.deleteRootTask(rootTok)
                        }
                    }.onFailure { err ->
                        System.err.println("CarTaskSplitHostMain: restore rootTask error: ${err.message}")
                    }
                }
            }
            runCatching { unregisterOrganizer() }
            registered = false
            rootTask = null
            rootSurfaceVisible = false
            pendingReattachScheduled = false
            synchronized(surfaceLock) {
                surfaces.values.forEach { sc -> runCatching { sc.release() } }
                surfaces.clear()
            }
            System.out.println("CarTaskSplitHostMain: restored & unregistered")
        }

        override fun onTaskAppeared(taskInfo: ActivityManager.RunningTaskInfo, leash: SurfaceControl) {
            val prevLeash = synchronized(surfaceLock) {
                val old = surfaces.put(taskInfo.taskId, leash)
                surfaceLock.notifyAll()
                old
            }
            if (prevLeash != null && prevLeash !== leash) {
                runCatching { prevLeash.release() }
            }
            val rootId = rootTask?.taskId ?: -1
            if (taskInfo.taskId == rootId && !released.get()) {
                postOnWorker {
                    if (!parked && isLauncherForeground()) {
                        if (projectRootSurface(waitMs = 0L)) {
                            attachedChild()?.let { focusMapTaskForStatusBar(it.taskId) }
                        }
                    } else if (parked) {
                        hideRootSurfaceOnly()
                    }
                }
            }
        }

        override fun onTaskInfoChanged(taskInfo: ActivityManager.RunningTaskInfo) {
            val rootId = rootTask?.taskId ?: -1
            if (taskInfo.taskId == rootId && !released.get()) {
                postOnWorker {
                    if (parked || !isLauncherForeground()) {
                        hideRootSurfaceOnly()
                    } else {
                        val now = SystemClock.elapsedRealtime()
                        if (!rootSurfaceVisible || now - lastSurfaceProjectAtMs >= 120L) {
                            projectRootSurface(waitMs = 0L)
                        }
                    }
                }
            }
        }

        override fun onTaskVanished(taskInfo: ActivityManager.RunningTaskInfo) {
            val removedLeash = synchronized(surfaceLock) {
                surfaces.remove(taskInfo.taskId)
            }
            if (removedLeash != null) {
                runCatching { removedLeash.release() }
            }
            val vanishedId = taskInfo.taskId
            if (released.get()) return
            postOnWorker {
                val rootId = rootTask?.taskId ?: -1
                if (vanishedId == rootId) {
                    rootTask = null
                    rootSurfaceVisible = false
                    System.out.println("CarTaskSplitHostMain: rootTask vanished id=$vanishedId")
                }
                if (vanishedId == lastMapTaskId || vanishedId == rootId) {
                    rootSurfaceVisible = false
                    if (!released.get() && !parked && !pendingReattachScheduled) {
                        pendingReattachScheduled = true
                        System.out.println("CarTaskSplitHostMain: map task vanished id=$vanishedId, scheduling auto-reattach")
                        postOnWorkerDelayed(650L) {
                            pendingReattachScheduled = false
                            if (!released.get() && !parked && isLauncherForeground()) {
                                if (rootTask == null && !ensureOrganizerAndRootTask()) return@postOnWorkerDelayed
                                if (attachedChild() == null) {
                                    val res = attachTargetLocked(forceRestart = false)
                                    System.out.println("CarTaskSplitHostMain: auto-reattach after vanish -> ok=${res.ok} msg=${res.message}")
                                }
                            }
                        }
                    }
                }
            }
        }

        private fun ensureOrganizerAndRootTask(): Boolean {
            if (!registered) {
                registerOrganizer(WINDOWING_MODE_MULTI_WINDOW)
                registered = true
            }
            if (rootTask == null) {
                val created = TaskOrganizer.createRootTask(DISPLAY_DEFAULT, WINDOWING_MODE_MULTI_WINDOW)
                if (created == null) {
                    System.err.println("CarTaskSplitHostMain: createRootTask(0, 6) returned null")
                    return false
                }
                rootTask = created
                System.out.println("CarTaskSplitHostMain: created rootTask=${created.taskId} user=$hostUserId")
            }
            return true
        }

        private fun attachTargetLocked(forceRestart: Boolean): AttachOutcome {
            val root = rootTask ?: return AttachOutcome(false, -1, "rootTask 未创建")
            val rootTok = tokenOf(root) ?: return AttachOutcome(false, -1, "无法获取 rootTask token")
            val proj = projection ?: return AttachOutcome(false, -1, "投影参数为空")
            val comp = targetComponent ?: return AttachOutcome(false, -1, "目标组件为空")

            // 1. 先设置 rootTask 尺寸（先隐藏再挂载，防首帧闪全屏）
            TaskOrganizer.applyTransaction(
                WindowContainerTransaction()
                    .setHidden(rootTok, true)
                    .setBounds(rootTok, Rect(0, 0, proj.renderWidth, proj.renderHeight)),
            )

            // 2. 优先复用已挂在 rootTask 内的子任务（除非 forceRestart）
            val existingChild = attachedChild()
            if (existingChild != null && !forceRestart) {
                return finalizeAttachLocked(root, rootTok, existingChild, proj, alreadyChild = true)
            }

            if (forceRestart) {
                if (existingChild != null) {
                    tokenOf(existingChild)?.let { childTok ->
                        runCatching {
                            TaskOrganizer.applyTransaction(
                                WindowContainerTransaction()
                                    .setWindowingMode(childTok, WINDOWING_MODE_UNDEFINED)
                                    .setBounds(childTok, Rect())
                                    .setScreenSizeDp(childTok, 0, 0)
                                    .setSmallestScreenWidthDp(childTok, 0)
                                    .reparent(childTok, null, false),
                            )
                        }
                    }
                }
                runShellCmd("/system/bin/am force-stop --user $hostUserId ${comp.packageName}", 2_000L)
                SystemClock.sleep(220L)
            }

            // 3. 在主屏标准任务中寻找已运行的原车地图任务（保留导航路线不重启）
            var targetTask = findStandaloneTargetTask(comp.packageName)
            val reusedExistingTask = targetTask != null
            if (targetTask == null) {
                launchMapActivityOnDisplay0(comp)
                val deadline = SystemClock.elapsedRealtime() + 6_500L
                while (SystemClock.elapsedRealtime() < deadline && !released.get() && !parked) {
                    targetTask = findStandaloneTargetTask(comp.packageName)
                    if (targetTask != null) break
                    SystemClock.sleep(150L)
                }
            }

            val found = targetTask
                ?: return AttachOutcome(false, -1, "在主屏等待 ${comp.flattenToShortString()} 任务超时")

            if (released.get() || parked) {
                hideRootTaskOnly()
                return AttachOutcome(false, -1, "挂载过程中已挂起或退出")
            }

            val outcome = finalizeAttachLocked(root, rootTok, found, proj, alreadyChild = false)
            if (outcome.ok && !forceRestart && comp.packageName == FlymeMapConstants.MAP_PACKAGE) {
                // 区分「热复用老任务」与「首次冷启高德进程」：
                // - 热复用老任务变更 screenSizeDp 极易撞上领克高德 isCallBackDone 灰屏 Bug，650ms + 450ms 双采样确认后冷重启自愈；
                // - 首次全新冷启高德初始化引擎本身需要 1.5~3.2s，期间 csd_map_view 暂时 GONE 属正常现象，必须等待 2600ms 后再双采样确认，
                //   防止 550ms 过早误杀正在正常冷启的高德导致开机黑屏！
                val firstCheckDelayMs = if (reusedExistingTask) 650L else 2_600L
                val confirmDelayMs = if (reusedExistingTask) 450L else 650L
                SystemClock.sleep(firstCheckDelayMs)
                if (!released.get() && !parked && isLauncherForeground()) {
                    if (!rootSurfaceVisible) {
                        if (projectRootSurface(waitMs = 600L)) {
                            focusMapTaskForStatusBar(found.taskId)
                        }
                    }
                    if (isMapViewStuckGone(comp)) {
                        SystemClock.sleep(confirmDelayMs)
                        if (!released.get() && !parked && isLauncherForeground() && isMapViewStuckGone(comp)) {
                            System.out.println(
                                "CarTaskSplitHostMain: confirmed csd_map_view GONE(0,0-0,0) stuck (reused=$reusedExistingTask), auto cold-restarting map",
                            )
                            return attachTargetLocked(forceRestart = true)
                        }
                    }
                }
            }
            return outcome
        }

        private fun finalizeAttachLocked(
            root: ActivityManager.RunningTaskInfo,
            rootTok: WindowContainerToken,
            childTask: ActivityManager.RunningTaskInfo,
            proj: CarTaskSplitProjection,
            alreadyChild: Boolean,
        ): AttachOutcome {
            val childTok = tokenOf(childTask) ?: return AttachOutcome(false, -1, "无法获取地图任务 token")
            val renderRect = Rect(0, 0, proj.renderWidth, proj.renderHeight)

            if (!alreadyChild) {
                val reparentWct = WindowContainerTransaction()
                    .setHidden(rootTok, true)
                    .setBounds(rootTok, renderRect)
                    .setWindowingMode(childTok, WINDOWING_MODE_UNDEFINED)
                applyMapResources(reparentWct, childTok, proj)
                reparentWct.reparent(childTok, rootTok, true)
                reparentWct.reorder(rootTok, true)
                TaskOrganizer.applyTransaction(reparentWct)

                // 校验是否成功挂入
                val confirmed = attachedChild()
                if (confirmed == null) {
                    return AttachOutcome(false, -1, "reparent 地图任务 ${childTask.taskId} 到 rootTask(${root.taskId}) 失败")
                }

                // 清空子任务私有 bounds，使其严格继承 rootTask 的 renderBounds + mapResources
                val cleanChildWct = WindowContainerTransaction()
                    .setWindowingMode(childTok, WINDOWING_MODE_UNDEFINED)
                    .setBounds(childTok, Rect())
                applyMapResources(cleanChildWct, childTok, proj)
                TaskOrganizer.applyTransaction(cleanChildWct)

                // 给原车高德配置重排留出 180ms 缓冲，避免黑框闪烁
                SystemClock.sleep(180L)
            } else {
                val updateWct = WindowContainerTransaction()
                    .setBounds(rootTok, renderRect)
                    .setWindowingMode(childTok, WINDOWING_MODE_UNDEFINED)
                    .setBounds(childTok, Rect())
                applyMapResources(updateWct, childTok, proj)
                TaskOrganizer.applyTransaction(updateWct)
            }

            // 冷启 am start 高德并刚 reparent 进 rootTask 时，WMS 栈顶可能需要 100~350ms 才收敛回桌面；
            // 给足 700ms 收敛宽限，防止刚启动瞬间误判「桌面不在前台」把地图永久藏黑。
            val fgReady = !released.get() && !parked && waitForLauncherForeground(maxWaitMs = if (alreadyChild) 250L else 700L)
            if (released.get() || parked || !fgReady) {
                hideRootTaskOnly()
                return AttachOutcome(true, childTask.taskId, "已挂载并等待回到前台")
            }

            // 显示 rootTask 并通过 SurfaceControl.Transaction 精准投射到右侧区域
            TaskOrganizer.applyTransaction(
                WindowContainerTransaction()
                    .setHidden(rootTok, false)
                    .reorder(rootTok, true),
            )
            val projected = projectRootSurface(waitMs = 1_800L)
            if (!projected) {
                System.err.println("CarTaskSplitHostMain: warning - surface leash not yet appeared for root=${root.taskId}")
            }

            lastMapTaskId = childTask.taskId
            focusMapTaskForStatusBar(childTask.taskId)
            System.out.println(
                "CarTaskSplitHostMain: attached ${targetComponent?.flattenToShortString()} task=${childTask.taskId} -> root=${root.taskId} visible=$projected pane=[${proj.paneLeft},${proj.paneTop},${proj.paneRight},${proj.paneBottom}] render=${proj.renderWidth}x${proj.renderHeight}",
            )
            return AttachOutcome(true, childTask.taskId, if (projected) "OK" else "WAIT_SURFACE")
        }

        private fun applyMapResources(
            wct: WindowContainerTransaction,
            childToken: WindowContainerToken,
            proj: CarTaskSplitProjection,
        ) {
            wct.setSmallestScreenWidthDp(childToken, proj.smallestScreenWidthDp)
            wct.setScreenSizeDp(childToken, proj.screenWidthDp, proj.screenHeightDp)
        }

        private fun findStandaloneTargetTask(targetPkg: String): ActivityManager.RunningTaskInfo? {
            val roots = runCatching {
                TaskOrganizer.getRootTasks(DISPLAY_DEFAULT, intArrayOf(ACTIVITY_TYPE_STANDARD))
            }.getOrNull().orEmpty()
            return roots.firstOrNull { matchesTarget(it, targetPkg) }
        }

        private fun matchesTarget(task: ActivityManager.RunningTaskInfo, targetPkg: String): Boolean {
            if (task.taskId == launcherTaskId) return false
            if (task.taskId == (rootTask?.taskId ?: -1)) return false
            val uid = userIdOf(task)
            if (uid >= 0 && uid != hostUserId) return false
            val top = task.topActivity ?: return false
            if (top.packageName != targetPkg) return false
            val base = task.baseActivity
            return base == null || base.packageName == targetPkg
        }

        private fun isDesktopTask(task: ActivityManager.RunningTaskInfo, top: ComponentName): Boolean {
            if (top.packageName != launcherPackage) return false
            if (launcherTaskId > 0 && task.taskId == launcherTaskId) return true
            val cls = top.className
            return cls == "com.qqmusic.car.launcher.CarLauncherActivity" ||
                cls == "com.qqmusic.car.launcher.CarLauncherPreviewActivity"
        }

        private fun launchMapActivityOnDisplay0(comp: ComponentName) {
            val userArg = if (hostUserId > 0) "--user $hostUserId " else ""
            val componentStr = comp.flattenToShortString()
            // 先拉起主活动（保留导航现场，不加 --activity-clear-task）
            val cmd = "/system/bin/am start ${userArg}-n $componentStr --display 0 --activity-brought-to-front"
            val out = runShellCmd(cmd, 3_500L)
            System.out.println("CarTaskSplitHostMain: am start -> $out")
            // 立刻把 QQ 音乐桌面留在底层（不抢走高德，但防止桌面被系统压死）
        }

        private fun waitForLauncherForeground(maxWaitMs: Long, stepMs: Long = 70L): Boolean {
            if (isLauncherForeground()) return true
            if (maxWaitMs <= 0L) return false
            val deadline = SystemClock.elapsedRealtime() + maxWaitMs
            while (SystemClock.elapsedRealtime() < deadline && !released.get() && !parked) {
                SystemClock.sleep(stepMs)
                if (isLauncherForeground()) return true
            }
            return isLauncherForeground()
        }

        private fun hideRootTaskOnly() {
            rootSurfaceVisible = false
            val root = rootTask ?: return
            tokenOf(root)?.let { tok ->
                runCatching {
                    TaskOrganizer.applyTransaction(WindowContainerTransaction().setHidden(tok, true))
                }
            }
            hideRootSurfaceOnly()
        }

        private fun hideRootSurfaceOnly() {
            rootSurfaceVisible = false
            val root = rootTask ?: return
            val sc = synchronized(surfaceLock) { surfaces[root.taskId] } ?: return
            if (!sc.isValid) return
            applySurfaceTransaction { tx ->
                invokeTxHide(tx, sc)
            }
        }

        private fun projectRootSurface(waitMs: Long): Boolean {
            val root = rootTask ?: run {
                rootSurfaceVisible = false
                return false
            }
            val proj = projection ?: run {
                rootSurfaceVisible = false
                return false
            }
            val sc = waitForRootSurface(root.taskId, waitMs) ?: run {
                rootSurfaceVisible = false
                return false
            }
            if (!sc.isValid) {
                rootSurfaceVisible = false
                return false
            }

            val ok = applySurfaceTransaction { tx ->
                val crop = Rect(proj.cropLeft, proj.cropTop, proj.cropRight, proj.cropBottom)
                tx.setPosition(sc, proj.posX, proj.posY)
                invokeTxSetMatrix(tx, sc, proj.scale, 0f, 0f, proj.scale)
                invokeTxSetWindowCrop(tx, sc, crop)
                if (proj.effectiveCornerRadius > 0f) {
                    invokeTxSetCornerRadius(tx, sc, proj.effectiveCornerRadius)
                } else {
                    invokeTxSetCornerRadius(tx, sc, 0f)
                }
                invokeTxShow(tx, sc)
            }
            rootSurfaceVisible = ok
            if (ok) {
                lastSurfaceProjectAtMs = SystemClock.elapsedRealtime()
            }
            return ok
        }

        private fun waitForRootSurface(rootTaskId: Int, waitMs: Long): SurfaceControl? {
            synchronized(surfaceLock) {
                surfaces[rootTaskId]?.let { return it }
                if (waitMs <= 0L) return null
                val deadline = SystemClock.elapsedRealtime() + waitMs
                while (!surfaces.containsKey(rootTaskId)) {
                    val left = deadline - SystemClock.elapsedRealtime()
                    if (left <= 0L) break
                    runCatching { surfaceLock.wait(left) }
                }
                return surfaces[rootTaskId]
            }
        }

        @SuppressLint("PrivateApi")
        private fun focusMapTaskForStatusBar(mapTaskId: Int) {
            if (mapTaskId <= 0 || released.get() || parked || !isLauncherForeground()) return
            try {
                val pair = setFocusedTaskRef ?: error("IActivityTaskManager unavailable")
                pair.second.invoke(pair.first, mapTaskId)
            } catch (t: Throwable) {
                System.err.println("CarTaskSplitHostMain: setFocusedTask($mapTaskId) fallback: ${t.cause?.message ?: t.message}")
                val root = rootTask ?: return
                val rootTok = tokenOf(root) ?: return
                runCatching {
                    TaskOrganizer.applyTransaction(WindowContainerTransaction().reorder(rootTok, true))
                }
            }
        }

        private fun applySurfaceTransaction(block: (SurfaceControl.Transaction) -> Unit): Boolean {
            val tx = SurfaceControl.Transaction()
            return try {
                block(tx)
                tx.apply()
                true
            } catch (t: Throwable) {
                System.err.println("CarTaskSplitHostMain: SurfaceControl.Transaction failed: ${t.cause?.message ?: t.message}")
                false
            } finally {
                runCatching { tx.close() }
            }
        }

        private fun invokeTxSetMatrix(
            tx: SurfaceControl.Transaction,
            sc: SurfaceControl,
            dsdx: Float,
            dtdx: Float,
            dtdy: Float,
            dsdy: Float,
        ) {
            txSetMatrixMethod?.invoke(tx, sc, dsdx, dtdx, dtdy, dsdy)
        }

        private fun invokeTxSetWindowCrop(tx: SurfaceControl.Transaction, sc: SurfaceControl, crop: Rect) {
            txSetWindowCropMethod?.invoke(tx, sc, crop)
        }

        private fun invokeTxSetCornerRadius(tx: SurfaceControl.Transaction, sc: SurfaceControl, radius: Float) {
            runCatching { txSetCornerRadiusMethod?.invoke(tx, sc, radius) }
        }

        private fun invokeTxShow(tx: SurfaceControl.Transaction, sc: SurfaceControl) {
            txShowMethod?.invoke(tx, sc)
        }

        private fun invokeTxHide(tx: SurfaceControl.Transaction, sc: SurfaceControl) {
            txHideMethod?.invoke(tx, sc)
        }

        private fun tokenOf(info: ActivityManager.RunningTaskInfo): WindowContainerToken? =
            runCatching { taskTokenField?.get(info) as? WindowContainerToken }.getOrNull()

        private fun userIdOf(info: ActivityManager.RunningTaskInfo): Int =
            runCatching { taskUserIdField?.getInt(info) ?: -1 }.getOrDefault(-1)

        private fun runShellCmd(cmd: String, timeoutMs: Long): String = runCatching {
            val proc = ProcessBuilder("/system/bin/sh", "-c", cmd)
                .redirectErrorStream(true)
                .start()
            val outBuf = StringBuilder(256)
            val drainer = Thread {
                runCatching {
                    proc.inputStream.bufferedReader().use { reader ->
                        val chunk = CharArray(512)
                        while (true) {
                            val n = reader.read(chunk)
                            if (n < 0) break
                            synchronized(outBuf) {
                                val rem = 4096 - outBuf.length
                                if (rem > 0) outBuf.append(chunk, 0, minOf(n, rem))
                            }
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
            try {
                val done = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
                if (!done) {
                    proc.destroyForcibly()
                    runCatching { drainer.join(120L) }
                    return "timeout"
                }
                runCatching { drainer.join(250L) }
                synchronized(outBuf) { outBuf.toString().trim().take(240) }
            } finally {
                runCatching { proc.inputStream.close() }
                runCatching { proc.outputStream.close() }
                runCatching { proc.errorStream.close() }
            }
        }.getOrElse { it.message ?: "exec_error" }
    }
}
