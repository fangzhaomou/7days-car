package com.qqmusic.car.perf

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.Immutable
import coil.imageLoader
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/**
 * 本进程实时性能快照（@Immutable 保障仅由悬浮窗与设置页看板局部订阅，绝不触发主界面重组）。
 */
@Immutable
data class AppPerfSnapshot(
    /** 占整机多核总算力的百分比（0..100），与车机系统监控面板口径一致。 */
    val cpuTotalPct: Float = 0f,
    /** 单核等效占用百分比（0..cpuCores*100），与 adb shell top 口径一致。 */
    val cpuSingleCorePct: Float = 0f,
    val peakCpuTotalPct: Float = 0f,
    val peakCpuSingleCorePct: Float = 0f,
    val cpuCores: Int = 8,
    /** 最近 1 秒内真实渲染提交帧数；画面静止无刷新时为 0（代表零空转）。 */
    val activeFps: Int = 0,
    val targetRefreshHz: Int = 60,
    val minActiveFps: Int = 0,
    /** 最近 1 秒最大端到端单帧耗时（ms，CPU + RenderThread GPU 总计）。 */
    val maxFrameMs: Float = 0f,
    /** 最近 1 秒平均单帧耗时（ms）。 */
    val avgFrameMs: Float = 0f,
    /** 最近 1 秒平均 GPU 耗时（ms，API 31+ 为真实 FrameMetrics.GPU_DURATION，旧版本为渲染提交耗时）。 */
    val avgGpuMs: Float = 0f,
    /** 最近 1 秒峰值 GPU 耗时（ms）。 */
    val maxGpuMs: Float = 0f,
    /** 会话历史 GPU 峰值耗时（ms）。 */
    val peakGpuMs: Float = 0f,
    /** 最近一次活跃刷新时的平均 GPU 耗时（ms，画面静止时保留参考）。 */
    val lastActiveGpuMs: Float = 0f,
    /** true 表示采用 API 31+ 真实 FrameMetrics.GPU_DURATION；false 表示旧系统回退为 SYNC+COMMAND_ISSUE+SWAP 提交耗时。 */
    val isTrueGpuDuration: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    /** 本进程真实 GPU 图形/显存占用（MB）；-1f 表示车机内核/ROM 未向应用上报显存统计。 */
    val graphicsMemMb: Float = -1f,
    val peakFrameMs: Float = 0f,
    /** 累计掉帧/卡顿帧计数（单帧耗时超过 1.5 倍刷新周期）。 */
    val jankFrames: Int = 0,
    /** 进程总实际物理内存 PSS（MB，每 4 秒低频采集避免本身耗 CPU）。 */
    val totalPssMb: Float = 0f,
    val javaHeapUsedMb: Float = 0f,
    val javaHeapMaxMb: Float = 0f,
    val nativeHeapMb: Float = 0f,
    val imageCacheMb: Float = 0f,
    val imageCacheMaxMb: Float = 0f,
    val threadCount: Int = 0,
    /** 最近 36 秒整机 CPU 采样曲线（用于悬浮窗实时折线图）。 */
    val cpuHistory: List<Float> = emptyList(),
    /** 最近 36 秒最大帧耗时曲线（ms）。 */
    val frameMsHistory: List<Float> = emptyList(),
    /** 最近 36 秒 GPU 渲染耗时曲线（ms）。 */
    val gpuMsHistory: List<Float> = emptyList(),
    val sampleCount: Int = 0,
) {
    val isIdleFrame: Boolean
        get() = activeFps == 0
}

/**
 * 零权限、超低自耗的本进程实时性能监控引擎：
 * - CPU：使用系统公开 API `Process.getElapsedCpuTime()` 计算进程真实 `utime+stime` 增量；
 * - 渲染/GPU：使用 `Window.OnFrameMetricsAvailableListener` 在后台 HandlerThread 被动采集真实硬件帧耗时
 *   与 GPU RenderThread 提交耗时，界面静止时 0 VSync 唤醒、0 额外功耗；
 * - 内存：Java/Native Heap 与 Coil GPU 纹理内存缓存纳秒级读取，较重的 `Debug.getMemoryInfo(PSS)` 降频至每 4 秒一次；
 * - 生命周期：仅在「悬浮窗开启」或「设置页打开」时运行，关闭后自动注销监听与停表，日常听歌 0% 额外开销。
 */
class AppPerfMonitor(context: Context) {
    private val appContext = context.applicationContext
    /** 全部磁盘/proc/Binder 采样迁至 Dispatchers.IO，绝不占用 Dispatchers.Default 计算池。 */
    private val scopeErrorHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("AppPerfMonitor", "Uncaught coroutine exception in AppPerfMonitor", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + scopeErrorHandler)
    private val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    private val _state = MutableStateFlow(AppPerfSnapshot(cpuCores = cpuCores))
    val state: StateFlow<AppPerfSnapshot> = _state.asStateFlow()

    private val frameLock = Any()
    private val stateLock = Any()
    private var winFrameCount = 0
    private var winFrameSumNs = 0L
    private var winFrameMaxNs = 0L
    private var winGpuSumNs = 0L
    private var winGpuMaxNs = 0L
    private var winJankCount = 0
    @Volatile private var lastMetricUsedTrueGpuDuration = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    private var totalJankFrames = 0
    private var peakCpuTotal = 0f
    private var peakCpuSingle = 0f
    private var peakFrameMs = 0f
    private var peakGpuMs = 0f
    private var lastActiveGpuMs = 0f
    private var minActiveFps = Int.MAX_VALUE
    @Volatile private var targetRefreshHz = 60
    private var lastTotalPssMb = 0f
    private var lastGraphicsMemMb = -1f
    private var lastAmGraphicsKb = 0L
    private var sampleSeq = 0
    private val reusableMemInfo = Debug.MemoryInfo()
    private val statScratchBuf = ByteArray(256)

    private val cpuRing = ArrayDeque<Float>(HISTORY_LIMIT)
    private val frameRing = ArrayDeque<Float>(HISTORY_LIMIT)
    private val gpuRing = ArrayDeque<Float>(HISTORY_LIMIT)

    private var windowRef: WeakReference<Window>? = null
    private var frameThread: HandlerThread? = null
    private var frameHandler: Handler? = null
    @Volatile private var listenerAttached = false

    private val foregroundOwnerIds = HashSet<Int>()
    private val settingsOwnerIds = HashSet<Int>()
    @Volatile private var foreground = true
    @Volatile private var overlayVisible = false
    @Volatile private var overlayMini = false
    @Volatile private var settingsVisible = false
    private var lastThreadCount = 0
    private var sampleJob: Job? = null

    internal val isForegroundActive: Boolean
        get() = foreground

    internal val isSettingsActive: Boolean
        get() = settingsVisible

    private val frameMetricsListener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        val totalNs = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        if (totalNs <= 0L) return@OnFrameMetricsAvailableListener
        val gpuNs: Long
        val usedTrueGpu: Boolean
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val rawGpuNs = metrics.getMetric(FrameMetrics.GPU_DURATION)
            if (rawGpuNs >= 0L) {
                gpuNs = rawGpuNs
                usedTrueGpu = true
            } else {
                val syncNs = metrics.getMetric(FrameMetrics.SYNC_DURATION).coerceAtLeast(0L)
                val gpuIssueNs = metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION).coerceAtLeast(0L)
                val swapNs = metrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION).coerceAtLeast(0L)
                gpuNs = syncNs + gpuIssueNs + swapNs
                usedTrueGpu = false
            }
        } else {
            val syncNs = metrics.getMetric(FrameMetrics.SYNC_DURATION).coerceAtLeast(0L)
            val gpuIssueNs = metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION).coerceAtLeast(0L)
            val swapNs = metrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION).coerceAtLeast(0L)
            gpuNs = syncNs + gpuIssueNs + swapNs
            usedTrueGpu = false
        }
        lastMetricUsedTrueGpuDuration = usedTrueGpu

        val isJank = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val deadlineNs = metrics.getMetric(FrameMetrics.DEADLINE)
            if (deadlineNs > 0L) {
                totalNs > deadlineNs
            } else {
                val frameBudgetNs = (1_000_000_000L / targetRefreshHz.coerceIn(30, 144))
                totalNs > (frameBudgetNs * 3L) / 2L
            }
        } else {
            val frameBudgetNs = (1_000_000_000L / targetRefreshHz.coerceIn(30, 144))
            totalNs > (frameBudgetNs * 3L) / 2L
        }

        synchronized(frameLock) {
            winFrameCount++
            winFrameSumNs += totalNs
            if (totalNs > winFrameMaxNs) winFrameMaxNs = totalNs
            winGpuSumNs += gpuNs
            if (gpuNs > winGpuMaxNs) winGpuMaxNs = gpuNs
            if (isJank) winJankCount++
        }
    }

    /**
     * 按 Activity 实例身份引用计数维护前台态（彻底根治跨 Activity 跳转竞态）：
     * - MainActivity -> CarLauncherPreviewActivity 切换时，新页面先 onStart、旧页面后 onStop；
     * - 只有当所有已注册 Activity 均退出前台（集合清空）时才置为后台停采，绝不会被旧页面 onStop 误杀！
     */
    fun setForeground(isForeground: Boolean, owner: Any? = null) {
        synchronized(stateLock) {
            val nextForeground = if (owner != null) {
                val id = System.identityHashCode(owner)
                if (isForeground) {
                    foregroundOwnerIds.add(id)
                } else {
                    foregroundOwnerIds.remove(id)
                }
                foregroundOwnerIds.isNotEmpty()
            } else {
                if (!isForeground) foregroundOwnerIds.clear()
                isForeground
            }
            if (foreground == nextForeground) {
                if (nextForeground) updateRunningStateLocked()
                return
            }
            foreground = nextForeground
            updateRunningStateLocked()
        }
    }

    fun attachWindow(window: Window?) {
        synchronized(stateLock) {
            val prev = windowRef?.get()
            if (prev === window) {
                updateRunningStateLocked()
                return
            }
            detachListenerFromLocked(prev)
            windowRef = window?.let(::WeakReference)
            if (window != null) {
                targetRefreshHz = detectRefreshHz(window)
            }
            updateRunningStateLocked()
        }
    }

    /** 仅当当前绑定窗口与传入窗口一致时才解绑，防止旧 Activity onDispose/onCleared 误删新前台 Activity 窗口监听。 */
    fun detachWindow(window: Window?) {
        if (window == null) return
        synchronized(stateLock) {
            val cur = windowRef?.get()
            if (cur === window) {
                detachListenerFromLocked(cur)
                windowRef = null
                updateRunningStateLocked()
            }
        }
    }

    fun setOverlayVisible(visible: Boolean) {
        synchronized(stateLock) {
            if (overlayVisible == visible) return
            overlayVisible = visible
            updateRunningStateLocked()
        }
    }

    fun setOverlayMini(mini: Boolean) {
        overlayMini = mini
    }

    fun setSettingsVisible(visible: Boolean, owner: Any? = null) {
        synchronized(stateLock) {
            val nextVisible = if (owner != null) {
                val id = System.identityHashCode(owner)
                if (visible) settingsOwnerIds.add(id) else settingsOwnerIds.remove(id)
                settingsOwnerIds.isNotEmpty()
            } else {
                if (!visible) settingsOwnerIds.clear()
                visible
            }
            if (settingsVisible == nextVisible) return
            settingsVisible = nextVisible
            updateRunningStateLocked()
        }
    }

    fun resetPeaks() {
        synchronized(frameLock) {
            winJankCount = 0
        }
        synchronized(stateLock) {
            val cur = _state.value
            totalJankFrames = 0
            peakCpuTotal = cur.cpuTotalPct
            peakCpuSingle = cur.cpuSingleCorePct
            peakFrameMs = cur.maxFrameMs
            peakGpuMs = cur.maxGpuMs
            lastActiveGpuMs = cur.avgGpuMs
            minActiveFps = if (cur.activeFps > 0) cur.activeFps else Int.MAX_VALUE
            _state.value = cur.copy(
                peakCpuTotalPct = peakCpuTotal,
                peakCpuSingleCorePct = peakCpuSingle,
                peakFrameMs = peakFrameMs,
                peakGpuMs = peakGpuMs,
                lastActiveGpuMs = lastActiveGpuMs,
                minActiveFps = if (minActiveFps == Int.MAX_VALUE) 0 else minActiveFps,
                jankFrames = 0,
            )
        }
    }

    fun release() {
        synchronized(stateLock) {
            sampleJob?.cancel()
            sampleJob = null
            detachListenerFromLocked(windowRef?.get())
            windowRef = null
            stopFrameThreadLocked()
        }
        scope.cancel()
    }

    private fun updateRunningStateLocked() {
        val shouldRun = foreground && (overlayVisible || settingsVisible)
        if (shouldRun) {
            attachListenerIfNeededLocked()
            startSamplingIfNeededLocked()
        } else {
            sampleJob?.cancel()
            sampleJob = null
            detachListenerFromLocked(windowRef?.get())
            // 关闭监控或退后台后立即退出 HandlerThread，确保零常驻后台线程
            stopFrameThreadLocked()
        }
    }

    private fun stopFrameThreadLocked() {
        frameThread?.quitSafely()
        frameThread = null
        frameHandler = null
    }

    private fun attachListenerIfNeededLocked() {
        if (listenerAttached) return
        val window = windowRef?.get() ?: return
        targetRefreshHz = detectRefreshHz(window)
        if (frameThread == null) {
            val thread = HandlerThread("qqcar-perf-frames", Process.THREAD_PRIORITY_BACKGROUND)
            thread.start()
            frameThread = thread
            frameHandler = Handler(thread.looper)
        }
        val handler = frameHandler ?: return
        runCatching {
            window.addOnFrameMetricsAvailableListener(frameMetricsListener, handler)
            listenerAttached = true
        }
    }

    private fun detachListenerFromLocked(window: Window?) {
        if (!listenerAttached) return
        listenerAttached = false
        if (window != null) {
            runCatching { window.removeOnFrameMetricsAvailableListener(frameMetricsListener) }
        }
    }

    private fun detectRefreshHz(window: Window): Int {
        return runCatching {
            val rate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.context.display?.refreshRate ?: 60f
            } else {
                @Suppress("DEPRECATION")
                window.windowManager.defaultDisplay?.refreshRate ?: 60f
            }
            rate.roundToInt().coerceIn(30, 144)
        }.getOrDefault(60)
    }

    private fun startSamplingIfNeededLocked() {
        if (sampleJob?.isActive == true) return
        sampleJob = scope.launch {
            var lastCpuMs = Process.getElapsedCpuTime()
            var lastWallMs = SystemClock.elapsedRealtime()
            // 首次打开立刻推送一份内存与缓存快照，避免首秒全 0 空白
            emitSample(cpuSinglePct = 0f, deltaWallMs = 0L, forcePss = true)

            while (isActive) {
                delay(SAMPLE_INTERVAL_MS)
                val nowCpuMs = Process.getElapsedCpuTime()
                val nowWallMs = SystemClock.elapsedRealtime()
                val deltaWall = (nowWallMs - lastWallMs).coerceAtLeast(1L)
                val deltaCpu = (nowCpuMs - lastCpuMs).coerceAtLeast(0L)
                lastCpuMs = nowCpuMs
                lastWallMs = nowWallMs

                val singleCorePct = (deltaCpu.toFloat() / deltaWall.toFloat() * 100f)
                    .coerceIn(0f, cpuCores * 100f)
                emitSample(cpuSinglePct = singleCorePct, deltaWallMs = deltaWall, forcePss = false)
            }
        }
    }

    private fun emitSample(cpuSinglePct: Float, deltaWallMs: Long, forcePss: Boolean) {
        val totalPct = (cpuSinglePct / cpuCores.toFloat()).coerceIn(0f, 100f)

        val fCount: Int
        val fSumNs: Long
        val fMaxNs: Long
        val fGpuNs: Long
        val fGpuMaxNs: Long
        val fJank: Int
        synchronized(frameLock) {
            fCount = winFrameCount
            fSumNs = winFrameSumNs
            fMaxNs = winFrameMaxNs
            fGpuNs = winGpuSumNs
            fGpuMaxNs = winGpuMaxNs
            fJank = winJankCount
            winFrameCount = 0
            winFrameSumNs = 0L
            winFrameMaxNs = 0L
            winGpuSumNs = 0L
            winGpuMaxNs = 0L
            winJankCount = 0
        }

        // FPS 按真实采样间隔归一化，避免调度抖动导致 1.2s 窗口被直接当作 1.0s 虚报帧率
        val clampedFps = if (fCount > 0 && deltaWallMs > 0L) {
            ((fCount.toFloat() * 1000f) / deltaWallMs.toFloat()).roundToInt().coerceIn(1, targetRefreshHz)
        } else if (fCount > 0) {
            fCount.coerceAtMost(targetRefreshHz)
        } else {
            0
        }
        val avgFrameMs = if (fCount > 0) (fSumNs.toFloat() / fCount / 1_000_000f) else 0f
        val maxFrameMs = if (fCount > 0) (fMaxNs.toFloat() / 1_000_000f) else 0f
        val avgGpuMs = if (fCount > 0) (fGpuNs.toFloat() / fCount / 1_000_000f) else 0f
        val maxGpuMs = if (fCount > 0) (fGpuMaxNs.toFloat() / 1_000_000f) else 0f

        val rt = Runtime.getRuntime()
        val javaUsedMb = ((rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)) / MB
        val javaMaxMb = rt.maxMemory().coerceAtLeast(1L) / MB
        val nativeHeapMb = Debug.getNativeHeapAllocatedSize().coerceAtLeast(0L) / MB

        val detailedMode = settingsVisible || !overlayMini

        val pssInterval = if (detailedMode) 5 else 10
        val seqNow = sampleSeq
        if (forcePss || seqNow % pssInterval == 0) {
            runCatching {
                Debug.getMemoryInfo(reusableMemInfo)
                lastTotalPssMb = reusableMemInfo.totalPss / 1024f
                var gfxKb = reusableMemInfo.getMemoryStat("summary.graphics")?.toLongOrNull() ?: 0L

                if (gfxKb <= 0L && (forcePss || seqNow % 15 == 0)) {
                    val amGfx = readActivityManagerGraphicsKb()
                    if (amGfx > 0L) lastAmGraphicsKb = amGfx
                }
                if (lastAmGraphicsKb > gfxKb) {
                    gfxKb = lastAmGraphicsKb
                }
                if (gfxKb <= 0L && (forcePss || seqNow % 30 == 0)) {
                    val smapsGfx = readSmapsGraphicsKb()
                    if (smapsGfx > 0L) {
                        gfxKb = smapsGfx
                        lastAmGraphicsKb = smapsGfx
                    }
                }
                lastGraphicsMemMb = if (gfxKb > 0L) gfxKb / 1024f else -1f
            }.onFailure {
                lastTotalPssMb = javaUsedMb + nativeHeapMb
            }
        }
        sampleSeq = seqNow + 1

        val imgCache = if (detailedMode) appContext.imageLoader.memoryCache else null
        val imgUsedMb = (imgCache?.size ?: 0).toFloat() / MB
        val imgMaxMb = (imgCache?.maxSize ?: 0).toFloat() / MB

        if (detailedMode || lastThreadCount == 0 || sampleSeq % 10 == 0) {
            lastThreadCount = readProcessThreadCount()
        }
        val threads = lastThreadCount

        synchronized(stateLock) {
            if (totalPct > peakCpuTotal) peakCpuTotal = totalPct
            if (cpuSinglePct > peakCpuSingle) peakCpuSingle = cpuSinglePct
            totalJankFrames += fJank
            if (clampedFps > 0 && clampedFps < minActiveFps) minActiveFps = clampedFps
            if (maxFrameMs > peakFrameMs) peakFrameMs = maxFrameMs
            if (maxGpuMs > peakGpuMs) peakGpuMs = maxGpuMs
            if (fCount > 0 && avgGpuMs > 0f) lastActiveGpuMs = avgGpuMs

            if (cpuRing.size >= HISTORY_LIMIT) cpuRing.removeFirst()
            cpuRing.addLast(totalPct)
            if (frameRing.size >= HISTORY_LIMIT) frameRing.removeFirst()
            frameRing.addLast(maxFrameMs)
            if (gpuRing.size >= HISTORY_LIMIT) gpuRing.removeFirst()
            gpuRing.addLast(maxGpuMs)

            val prevSnapshot = _state.value
            _state.value = AppPerfSnapshot(
                cpuTotalPct = totalPct,
                cpuSingleCorePct = cpuSinglePct,
                peakCpuTotalPct = peakCpuTotal,
                peakCpuSingleCorePct = peakCpuSingle,
                cpuCores = cpuCores,
                activeFps = clampedFps,
                targetRefreshHz = targetRefreshHz,
                minActiveFps = if (minActiveFps == Int.MAX_VALUE) 0 else minActiveFps,
                maxFrameMs = maxFrameMs,
                avgFrameMs = avgFrameMs,
                avgGpuMs = avgGpuMs,
                maxGpuMs = maxGpuMs,
                peakGpuMs = peakGpuMs,
                lastActiveGpuMs = lastActiveGpuMs,
                isTrueGpuDuration = lastMetricUsedTrueGpuDuration,
                graphicsMemMb = lastGraphicsMemMb,
                peakFrameMs = peakFrameMs,
                jankFrames = totalJankFrames,
                // 保留系统 Debug.getMemoryInfo 真实 PSS 原始采样值，仅在尚未成功采样时回退估算
                totalPssMb = if (lastTotalPssMb > 0f) lastTotalPssMb else (javaUsedMb + nativeHeapMb),
                javaHeapUsedMb = javaUsedMb,
                javaHeapMaxMb = javaMaxMb,
                nativeHeapMb = nativeHeapMb,
                imageCacheMb = imgUsedMb,
                imageCacheMaxMb = imgMaxMb,
                threadCount = threads,
                cpuHistory = if (detailedMode) cpuRing.toList() else prevSnapshot.cpuHistory,
                frameMsHistory = if (detailedMode) frameRing.toList() else prevSnapshot.frameMsHistory,
                gpuMsHistory = if (detailedMode) gpuRing.toList() else prevSnapshot.gpuMsHistory,
                sampleCount = sampleSeq,
            )
        }
    }

    /** 经由 system_server 查询 memtrack HAL（弥补 Mali 车机本地 Debug.getMemoryInfo 读不到 EGL/GL mtrack 的问题）。 */
    private fun readActivityManagerGraphicsKb(): Long {
        return runCatching {
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return 0L
            val infos = am.getProcessMemoryInfo(intArrayOf(Process.myPid()))
            val mem = infos.firstOrNull() ?: return 0L
            mem.getMemoryStat("summary.graphics")?.toLongOrNull() ?: 0L
        }.getOrDefault(0L)
    }

    /** 兜底扫描 /proc/self/smaps 中的 Mali / DMA-BUF / Gralloc / KGSL 图形设备映射段（零 lowercase 临时串分配）。 */
    private fun readSmapsGraphicsKb(): Long {
        return runCatching {
            var totalKb = 0L
            var inGraphicsVma = false
            File("/proc/self/smaps").bufferedReader(bufferSize = 8192).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) continue
                    val first = line[0]
                    if ((first in '0'..'9' || first in 'a'..'f') && line.indexOf('-') > 0) {
                        inGraphicsVma = line.contains("/dev/mali", ignoreCase = true) ||
                            line.contains("dmabuf", ignoreCase = true) ||
                            line.contains("dma_buf", ignoreCase = true) ||
                            line.contains("gralloc", ignoreCase = true) ||
                            line.contains("/dev/kgsl", ignoreCase = true) ||
                            line.contains("/dev/pvr", ignoreCase = true) ||
                            line.contains("gpu_mem", ignoreCase = true)
                    } else if (inGraphicsVma && line.startsWith("Pss:")) {
                        var idx = 4
                        val len = line.length
                        while (idx < len && line[idx] == ' ') idx++
                        var kb = 0L
                        while (idx < len) {
                            val ch = line[idx]
                            if (ch in '0'..'9') {
                                kb = kb * 10L + (ch - '0')
                                idx++
                            } else {
                                break
                            }
                        }
                        totalKb += kb
                    }
                }
            }
            totalKb
        }.getOrDefault(0L)
    }

    /** 零 String/List 分配解析 /proc/self/stat 第 20 字段（num_threads），耗时 <0.03ms。 */
    private fun readProcessThreadCount(): Int {
        return runCatching {
            val len = File("/proc/self/stat").inputStream().use { ins ->
                ins.read(statScratchBuf)
            }
            if (len <= 0) return@runCatching null
            var rparen = -1
            for (i in len - 1 downTo 0) {
                if (statScratchBuf[i].toInt() == ')'.code) {
                    rparen = i
                    break
                }
            }
            if (rparen < 0 || rparen + 2 >= len) return@runCatching null
            var pos = rparen + 2
            var fieldIdx = 0
            while (pos < len && fieldIdx < 17) {
                while (pos < len && statScratchBuf[pos].toInt() == ' '.code) pos++
                while (pos < len && statScratchBuf[pos].toInt() != ' '.code) pos++
                fieldIdx++
            }
            while (pos < len && statScratchBuf[pos].toInt() == ' '.code) pos++
            var count = 0
            while (pos < len) {
                val c = statScratchBuf[pos].toInt()
                if (c in '0'.code..'9'.code) {
                    count = count * 10 + (c - '0'.code)
                    pos++
                } else {
                    break
                }
            }
            count.takeIf { it > 0 }
        }.getOrNull() ?: Thread.activeCount()
    }

    companion object {
        private const val SAMPLE_INTERVAL_MS = 1_000L
        private const val HISTORY_LIMIT = 36
        private const val MB = 1024f * 1024f
    }
}
