package com.qqmusic.car.carplay.navi

import android.content.Context
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import com.qqmusic.car.navi.PrivilegedRoute
import com.qqmusic.car.navi.PrivilegedShellBridge
import com.qqmusic.car.navi.RootMapHandshakeRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID

/**
 * 纯逻辑 VHAL 导航属性增量去重与独立心跳规划器（纯 JVM 可测）：
 * - TBT 与 Lane 分别独立记录最近一次成功写入时间，避免每秒距离变化刷掉 Lane 的 4 秒保活计时；
 * - 严格按照宿主 `propMask` 过滤可写属性，缺少 `MASK_LANE` 时绝不伪造车道写入成功或缓存假字节。
 */
internal class HudVhalPushPlanner(
    private val heartbeatIntervalMs: Long = 4_000L,
) {
    data class PushPlan(
        val sendTbt: ByteArray?,
        val sendEta: ByteArray?,
        val sendLane: ByteArray?,
        val encodedTbt: ByteArray,
        val encodedEta: ByteArray,
        val encodedLane: ByteArray,
        val laneUnsupported: Boolean,
        val needTbtRefresh: Boolean,
        val needLaneRefresh: Boolean,
    ) {
        val hasAnyPayload: Boolean
            get() = sendTbt != null || sendEta != null || sendLane != null
    }

    @Volatile
    var lastTbtBytes: ByteArray? = null
        private set

    @Volatile
    var lastEtaBytes: ByteArray? = null
        private set

    @Volatile
    var lastLaneBytes: ByteArray? = null
        private set

    @Volatile
    var lastTbtPushElapsedMs: Long = 0L
        private set

    @Volatile
    var lastLanePushElapsedMs: Long = 0L
        private set

    fun plan(
        tbt: ByteArray,
        eta: ByteArray,
        lane: ByteArray,
        propMask: Int,
        hasPushedActive: Boolean,
        nowElapsedMs: Long,
        snapshotHasLanes: Boolean,
    ): PushPlan {
        val canWriteTbt = (propMask and LynkHudBridgeContract.MASK_TBT) != 0
        val canWriteEta = (propMask and LynkHudBridgeContract.MASK_ETA) != 0
        val canWriteLane = (propMask and LynkHudBridgeContract.MASK_LANE) != 0

        val needTbtRefresh = hasPushedActive &&
            canWriteTbt &&
            (lastTbtPushElapsedMs == 0L || (nowElapsedMs - lastTbtPushElapsedMs) >= heartbeatIntervalMs)
        val needLaneRefresh = hasPushedActive &&
            canWriteLane &&
            (lastLanePushElapsedMs == 0L || (nowElapsedMs - lastLanePushElapsedMs) >= heartbeatIntervalMs)

        val sendTbt = if (canWriteTbt && (needTbtRefresh || lastTbtBytes?.contentEquals(tbt) != true)) tbt else null
        val sendEta = if (canWriteEta && lastEtaBytes?.contentEquals(eta) != true) eta else null
        val sendLane = if (canWriteLane && (needLaneRefresh || lastLaneBytes?.contentEquals(lane) != true)) lane else null

        return PushPlan(
            sendTbt = sendTbt,
            sendEta = sendEta,
            sendLane = sendLane,
            encodedTbt = tbt,
            encodedEta = eta,
            encodedLane = lane,
            laneUnsupported = !canWriteLane && snapshotHasLanes,
            needTbtRefresh = needTbtRefresh,
            needLaneRefresh = needLaneRefresh,
        )
    }

    fun recordSuccess(plan: PushPlan, nowElapsedMs: Long) {
        if (plan.sendTbt != null) {
            lastTbtBytes = plan.encodedTbt
            lastTbtPushElapsedMs = nowElapsedMs
        }
        if (plan.sendEta != null) {
            lastEtaBytes = plan.encodedEta
        }
        if (plan.sendLane != null) {
            lastLaneBytes = plan.encodedLane
            lastLanePushElapsedMs = nowElapsedMs
        }
    }

    fun reset() {
        lastTbtBytes = null
        lastEtaBytes = null
        lastLaneBytes = null
        lastTbtPushElapsedMs = 0L
        lastLanePushElapsedMs = 0L
    }
}

/**
 * 单路串行 conflated 异步消费者：
 * - 新任务到达时仅覆盖尚未开始执行的排队项，绝不 `cancel()` 正在进行的进程启动、握手或 Binder 写入；
 * - 消费完成后自动拉取期间积压的最新项继续执行，彻底杜绝高频导航更新导致首连永久中断或漏登记 `hasPushedActive`。
 */
internal class SerialConflatedWorker<T>(
    private val scope: CoroutineScope,
    private val consumer: suspend (T) -> Unit,
) {
    private val channel = Channel<T>(Channel.CONFLATED)
    private val lock = Any()

    @Volatile
    private var workerJob: Job? = null

    fun submit(item: T) {
        ensureStarted()
        channel.trySend(item)
    }

    private fun ensureStarted() {
        if (workerJob?.isActive == true) return
        synchronized(lock) {
            if (workerJob?.isActive == true) return
            workerJob = scope.launch {
                for (item in channel) {
                    consumer(item)
                }
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            workerJob?.cancel()
            workerJob = null
        }
    }
}

/**
 * 领克 08 AR-HUD & 液晶仪表 VHAL 导航桥接客户端：
 * - 按需懒加载拉起 `LynkHudBridgeHostMain`（`UID 1000`），长连接复用、自动重连；
 * - 对相同的 TBT/ETA/Lane 字节做增量去重，避免高频刷写车机 VHAL；
 * - 严格追踪是否曾向 HUD 推送过活跃导航，未推送过时绝不误发清屏包打扰原生高德导航。
 */
internal class LynkHudBridgeClient(
    private val context: Context,
    private val log: (String) -> Unit = {},
) {
    private data class HostSession(
        val binder: IBinder,
        @Suppress("unused")
        val clientAliveBinder: Binder, // 强引用防止 GC 误触发远端 linkToDeath 自动退出
        val suProcess: java.lang.Process?,
        val vhalReady: Boolean,
        val propMask: Int,
        val detail: String,
    )

    private val opMutex = Mutex()

    @Volatile
    private var session: HostSession? = null

    @Volatile
    private var hasPushedActive: Boolean = false

    @Volatile
    private var hasActiveClusterShare: Boolean = false

    private val pushPlanner = HudVhalPushPlanner(heartbeatIntervalMs = HEARTBEAT_REFRESH_INTERVAL_MS)

    val isReady: Boolean
        get() = session?.let { it.vhalReady && it.binder.isBinderAlive } == true

    val propMask: Int
        get() = session?.propMask ?: 0

    val supportsLaneProp: Boolean
        get() = (propMask and LynkHudBridgeContract.MASK_LANE) != 0

    fun statusDetail(): String = session?.detail ?: "尚未初始化 HUD 桥接"

    /**
     * 探测并预热 HUD 桥接进程，返回 `(就绪, 状态说明)`。
     */
    suspend fun ensureConnected(): Pair<Boolean, String> = opMutex.withLock {
        ensureConnectedLocked()
    }

    private suspend fun ensureConnectedLocked(): Pair<Boolean, String> {
        session?.let { cur ->
            if (cur.binder.isBinderAlive) {
                if (cur.vhalReady) return true to cur.detail
                val retryPing = withContext(Dispatchers.IO) { transactPing(cur.binder) }
                if (retryPing.first) {
                    val updated = cur.copy(
                        vhalReady = true,
                        propMask = retryPing.second,
                        detail = retryPing.third,
                    )
                    session = updated
                    resetByteCache()
                    log("[HUD] HUD VHAL 桥接重试就绪: mask=0x${retryPing.second.toString(16)} ${retryPing.third}")
                    return true to retryPing.third
                }
                return false to retryPing.third
            }
            // 旧宿主已死亡：立刻清空陈旧去重缓存，确保新宿主首次全量下发
            session = null
            resetByteCache()
        }
        val started = startHostInternal()
        return if (started != null) {
            session = started
            resetByteCache()
            started.vhalReady to started.detail
        } else {
            false to "未能连接领克 AR-HUD VHAL 宿主进程"
        }
    }

    /**
     * 主动清空增量字节去重缓存（用于用户热切换 HUD 卡片模板 `naviAppType` 时强制立即重推）。
     */
    fun invalidateByteCache() {
        resetByteCache()
    }

    /**
     * 推送最新 CarPlay 导航快照至 AR-HUD & 液晶仪表（完整操作级串行化 + 自动增量去重）。
     * @param stillValid 在完成宿主持久连接后二次核对当前会话与用户开关是否仍期望本次推送，防止旧开启操作在关闭后复活。
     */
    suspend fun pushSnapshot(
        snapshot: CarPlayHudSnapshot,
        naviAppType: Int = LynkIpcpNaviProto.NAVI_APP_TYPE_NATIVE_FULL,
        stillValid: () -> Boolean = { true },
    ): Pair<Boolean, String> = opMutex.withLock {
        if (!stillValid()) return@withLock true to "stale_skipped"
        if (!snapshot.active) {
            return@withLock clearNavigationLocked("snapshot_inactive", force = false)
        }
        val (ready, detail) = ensureConnectedLocked()
        if (!stillValid()) return@withLock true to "stale_after_connect"
        if (!ready) return@withLock false to detail
        val host = session ?: return@withLock false to "HUD 桥接会话丢失"

        val (tbt, eta, lane) = LynkIpcpNaviProto.encodeSnapshot(snapshot, naviAppType = naviAppType)
        val nowElapsed = SystemClock.elapsedRealtime()
        val plan = pushPlanner.plan(
            tbt = tbt,
            eta = eta,
            lane = lane,
            propMask = host.propMask,
            hasPushedActive = hasPushedActive,
            nowElapsedMs = nowElapsed,
            snapshotHasLanes = snapshot.laneArrows.isNotEmpty(),
        )
        if (!plan.hasAnyPayload) {
            return@withLock true to if (plan.laneUnsupported) "unchanged_no_lane_prop" else "unchanged"
        }

        val res = withContext(Dispatchers.IO) {
            transactPush(host.binder, plan.sendTbt, plan.sendEta, plan.sendLane)
        }
        if (res.first) {
            hasPushedActive = true
            pushPlanner.recordSuccess(plan, nowElapsed)
            if (plan.laneUnsupported) {
                return@withLock true to "OK_NO_LANE_PROP"
            }
        } else {
            // 部分写入可能已经生效，保守登记清理责任并在宿主失活时重置会话
            if (host.binder.isBinderAlive) {
                hasPushedActive = true
                resetByteCache()
            } else {
                session = null
                hasPushedActive = false
                resetByteCache()
            }
        }
        res
    }

    /**
     * 切换领克 08 12.3" 液晶仪表盘地图投屏 VHAL 状态（完整操作级串行化）：
     * - `enable = true`：在 `stillValid()` 复核仍有效后通知 Master 芯片打开外部地图图层；
     * - `enable = false`：归还 12.3" 仪表盘给原厂界面（仅曾开启或 `force = true` 时下发，避免误扰原厂高德）。
     */
    suspend fun setClusterScreenShare(
        enable: Boolean,
        reason: String,
        force: Boolean = false,
        stillValid: () -> Boolean = { true },
    ): Pair<Boolean, String> = opMutex.withLock {
        if (enable && !stillValid()) {
            return@withLock true to "stale_skipped"
        }
        if (!enable && !force && !hasActiveClusterShare) {
            return@withLock true to "skip_not_active"
        }
        if (enable) {
            val (ready, detail) = ensureConnectedLocked()
            if (!stillValid()) return@withLock true to "stale_after_connect"
            if (!ready) return@withLock false to detail
        }
        val host = session
        if (host == null || !host.binder.isBinderAlive || !host.vhalReady) {
            if (!enable) {
                hasActiveClusterShare = false
                return@withLock true to "host_not_running"
            }
            return@withLock false to "HUD 桥接会话不可用"
        }
        val res = withContext(Dispatchers.IO) {
            transactSetClusterScreenShare(host.binder, enable)
        }
        if (res.first) {
            hasActiveClusterShare = enable
        } else if (!host.binder.isBinderAlive) {
            session = null
            hasActiveClusterShare = false
            resetByteCache()
        }
        log("[ClusterMap] VHAL 仪表投屏开关 enable=$enable ($reason): ok=${res.first} ${res.second}")
        res
    }

    /**
     * 清空 AR-HUD & 仪表盘上由 CarPlay 写入的导航指引（完整操作级串行化）。
     * @param force 即使之前未记录过活跃推送也强制发清空（用于测试收尾）。
     */
    suspend fun clearNavigation(reason: String, force: Boolean = false): Pair<Boolean, String> = opMutex.withLock {
        clearNavigationLocked(reason, force)
    }

    private suspend fun clearNavigationLocked(reason: String, force: Boolean): Pair<Boolean, String> {
        if (!force && !hasPushedActive) {
            resetByteCache()
            return true to "skip_not_active"
        }
        val host = session
        if (host == null || !host.binder.isBinderAlive || !host.vhalReady) {
            hasPushedActive = false
            resetByteCache()
            return true to "host_not_running"
        }
        val res = withContext(Dispatchers.IO) {
            transactClear(host.binder)
        }
        if (res.first || !host.binder.isBinderAlive) {
            hasPushedActive = false
            if (!host.binder.isBinderAlive) session = null
        }
        resetByteCache()
        log("[HUD] 清空 CarPlay AR-HUD 导航 ($reason): ok=${res.first} ${res.second}")
        return res
    }

    suspend fun releaseLockedAndStop() {
        opMutex.withLock {
            if (hasActiveClusterShare) {
                val host = session
                if (host != null && host.binder.isBinderAlive && host.vhalReady) {
                    withContext(Dispatchers.IO) { transactSetClusterScreenShare(host.binder, false) }
                }
                hasActiveClusterShare = false
            }
            if (hasPushedActive) {
                clearNavigationLocked("client_release", force = false)
            }
            releaseHostOnly()
        }
    }

    fun release() {
        releaseHostOnly()
    }

    private fun releaseHostOnly() {
        val cur = session
        session = null
        hasPushedActive = false
        hasActiveClusterShare = false
        resetByteCache()
        if (cur != null) {
            val data = Parcel.obtain()
            try {
                data.writeInterfaceToken(LynkHudBridgeContract.DESCRIPTOR)
                cur.binder.transact(LynkHudBridgeContract.TX_RELEASE, data, null, IBinder.FLAG_ONEWAY)
            } catch (_: Throwable) {
            } finally {
                data.recycle()
            }
            cur.suProcess?.let { proc ->
                Thread {
                    runCatching {
                        Thread.sleep(300L)
                        if (proc.isAlive) proc.destroy()
                    }
                }.apply { isDaemon = true }.start()
            }
        }
    }

    private fun resetByteCache() {
        pushPlanner.reset()
    }

    companion object {
        private const val HEARTBEAT_REFRESH_INTERVAL_MS = 4_000L
    }

    private suspend fun startHostInternal(): HostSession? = withContext(Dispatchers.IO) {
        val apkPath = context.applicationInfo.sourceDir ?: return@withContext null
        val authority = "${context.packageName}.rootmap"
        val userId = Process.myUid() / 100000
        val appProcessBin = if (File("/system/bin/app_process64").exists()) {
            "/system/bin/app_process64"
        } else {
            "/system/bin/app_process"
        }
        val launchCandidates = PrivilegedShellBridge.resolveLaunchOrder(context)
        if (launchCandidates.isEmpty()) {
            log("[HUD] 未检测到可用系统桥接通道（su / 本机 ADB），跳过 HUD 推送")
            return@withContext null
        }

        val targetUid = Process.SYSTEM_UID
        var hostBinder: IBinder? = null
        var aliveBinder: Binder? = null
        var activeSuProc: java.lang.Process? = null
        val errors = ArrayList<String>()

        for (candidate in launchCandidates) {
            val token = UUID.randomUUID().toString().replace("-", "")
            val ticket = RootMapHandshakeRegistry.registerPending(token)
            val shellCmd =
                "exec /system/bin/env CLASSPATH=${PrivilegedShellBridge.shellSingleQuote(apkPath)} " +
                    "$appProcessBin /system/bin ${LynkHudBridgeHostMain::class.java.name} '$authority' '$token' '$userId'"

            if (candidate.route == PrivilegedRoute.LOCAL_ADB) {
                val adbDeferred = async(Dispatchers.IO) {
                    PrivilegedShellBridge.startAdbDetachedHost(
                        context = context,
                        apkPath = apkPath,
                        appProcessBin = appProcessBin,
                        mainClassName = LynkHudBridgeHostMain::class.java.name,
                        authority = authority,
                        token = token,
                        userId = userId,
                        targetUid = targetUid,
                    )
                }
                val binder = try {
                    withTimeoutOrNull(8_000L) { ticket.deferred.await() }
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
                val adbRes = withTimeoutOrNull(1_500L) { adbDeferred.await() }
                errors += "ADB超时(${adbRes?.getOrNull()?.trim().orEmpty()})"
            } else {
                val suProc = try {
                    PrivilegedShellBridge.startSuHostProcess(candidate, shellCmd, targetUid = targetUid)
                } catch (err: Throwable) {
                    RootMapHandshakeRegistry.cancelPending(token)
                    errors += "${candidate.route.storageValue}(${err.message})"
                    continue
                }
                val outBuf = StringBuilder()
                Thread {
                    runCatching {
                        suProc.inputStream.bufferedReader().useLines { lines ->
                            lines.forEach { line ->
                                synchronized(outBuf) {
                                    if (outBuf.length < 800) outBuf.appendLine(line)
                                }
                            }
                        }
                    }
                }.apply { isDaemon = true }.start()

                val binder = try {
                    withTimeoutOrNull(8_000L) { ticket.deferred.await() }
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
                val detail = synchronized(outBuf) { outBuf.toString().trim() }
                errors += "${candidate.route.storageValue}超时($detail)"
            }
        }

        val bound = hostBinder
        val alive = aliveBinder
        if (bound == null || alive == null) {
            log("[HUD] ⚠️ HUD VHAL 桥接宿主启动失败: ${errors.joinToString(" | ")}")
            return@withContext null
        }

        val ping = transactPing(bound)
        log("[HUD] HUD VHAL 桥接已就绪: ready=${ping.first} mask=0x${ping.second.toString(16)} ${ping.third}")
        HostSession(
            binder = bound,
            clientAliveBinder = alive,
            suProcess = activeSuProc,
            vhalReady = ping.first,
            propMask = ping.second,
            detail = ping.third,
        )
    }

    private fun transactPing(binder: IBinder): Triple<Boolean, Int, String> {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(LynkHudBridgeContract.DESCRIPTOR)
            binder.transact(LynkHudBridgeContract.TX_PING, data, reply, 0)
            reply.readException()
            val ready = reply.readInt() != 0
            val mask = reply.readInt()
            val detail = reply.readString().orEmpty()
            Triple(ready, mask, detail)
        } catch (t: Throwable) {
            Triple(false, 0, t.message ?: "ping failed")
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun transactPush(
        binder: IBinder,
        tbt: ByteArray?,
        eta: ByteArray?,
        lane: ByteArray?,
    ): Pair<Boolean, String> {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(LynkHudBridgeContract.DESCRIPTOR)
            data.writeByteArray(tbt)
            data.writeByteArray(eta)
            data.writeByteArray(lane)
            binder.transact(LynkHudBridgeContract.TX_PUSH_NAVI_BUNDLE, data, reply, 0)
            reply.readException()
            val ok = reply.readInt() != 0
            val detail = reply.readString().orEmpty()
            ok to detail
        } catch (t: Throwable) {
            false to (t.message ?: "push failed")
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun transactClear(binder: IBinder): Pair<Boolean, String> {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(LynkHudBridgeContract.DESCRIPTOR)
            binder.transact(LynkHudBridgeContract.TX_CLEAR_NAVI, data, reply, 0)
            reply.readException()
            val ok = reply.readInt() != 0
            val detail = reply.readString().orEmpty()
            ok to detail
        } catch (t: Throwable) {
            false to (t.message ?: "clear failed")
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun transactSetClusterScreenShare(binder: IBinder, enable: Boolean): Pair<Boolean, String> {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(LynkHudBridgeContract.DESCRIPTOR)
            data.writeInt(if (enable) 1 else 0)
            binder.transact(LynkHudBridgeContract.TX_SET_CLUSTER_SCREEN_SHARE, data, reply, 0)
            reply.readException()
            val ok = reply.readInt() != 0
            val detail = reply.readString().orEmpty()
            ok to detail
        } catch (t: Throwable) {
            false to (t.message ?: "setClusterScreenShare failed")
        } finally {
            reply.recycle()
            data.recycle()
        }
    }
}
