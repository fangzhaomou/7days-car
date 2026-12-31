package com.qqmusic.car.navi

import android.content.Context
import android.os.Build
import android.os.Process as AndroidProcess
import android.util.Log
import androidx.compose.runtime.Immutable
import com.qqmusic.car.data.AppUpdater
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 车机 / 平板高权限命令执行路由（参考盯盯车多通道回落机制）：
 * - [SU_AOSP]：车机常见 AOSP `/system/xbin/su` 语法（`su 0 /system/bin/sh -c <cmd>`）；
 * - [SU_GNU]：平板 Magisk / KernelSU 语法（`su -c <cmd>`）；
 * - [LOCAL_ADB]：本机回环 ADB（`127.0.0.1:5555`，复用到 `AppUpdater` 内置 `dadb` 与持久化密钥对），
 *   解决部分车机 SELinux 限制普通 App 直接 `exec su` 但开放本机 ADB 调试的场景。
 */
enum class PrivilegedRoute(val storageValue: String, val label: String) {
    SU_AOSP("su_aosp", "本地 su (AOSP 0 sh -c)"),
    SU_GNU("su_gnu", "本地 su (-c)"),
    LOCAL_ADB("adb", "本机 ADB (127.0.0.1:5555)"),
    NONE("none", "未就绪");

    val isSuRoute: Boolean
        get() = this == SU_AOSP || this == SU_GNU

    companion object {
        fun fromStorage(raw: String?): PrivilegedRoute =
            entries.firstOrNull { it.storageValue == raw } ?: NONE
    }
}

@Immutable
data class PrivilegedAccessProbe(
    val granted: Boolean = false,
    val route: PrivilegedRoute = PrivilegedRoute.NONE,
    val suBinary: String = "",
    val uid: Int = -1,
    val detail: String = "",
)

/**
 * 统一特权执行与探测桥接（多路径/双语法 `su` ↔ 本机回环 ADB `127.0.0.1:5555` 自动回落与路由记忆）。
 */
internal object PrivilegedShellBridge {
    private const val TAG = "PrivilegedShellBridge"
    private const val PREFS_NAME = "qqmusic_car_launcher_exp"
    private const val KEY_LAST_ROUTE = "last_privileged_route"
    private const val KEY_LAST_SU_BIN = "last_privileged_su_bin"
    private const val PROBE_CACHE_MS = 8_000L

    internal val SU_CANDIDATE_PATHS = listOf(
        "/system/xbin/su",
        "/system/bin/su",
        "/sbin/su",
        "su",
    )

    internal const val ADB_UID_PROBE_SCRIPT =
        "u=\$(id -u 2>/dev/null); " +
            "if [ \"\$u\" = \"0\" ]; then echo 'OK_UID=0'; " +
            "elif [ \"\$u\" = \"2000\" ]; then " +
            "if [ -x /system/xbin/su ] && /system/xbin/su 0 /system/bin/id -u 2>/dev/null | grep -q '^0\$'; then echo 'OK_UID=0_VIA_XBIN_SU0'; " +
            "elif [ -x /system/bin/su ] && /system/bin/su 0 /system/bin/id -u 2>/dev/null | grep -q '^0\$'; then echo 'OK_UID=0_VIA_BIN_SU0'; " +
            "elif command -v su >/dev/null 2>&1 && su 0 /system/bin/id -u 2>/dev/null | grep -q '^0\$'; then echo 'OK_UID=0_VIA_SU0'; " +
            "elif command -v su >/dev/null 2>&1 && su -c 'id -u' 2>/dev/null | grep -q '^0\$'; then echo 'OK_UID=0_VIA_SUC'; " +
            "else echo 'OK_UID=2000'; fi; " +
            "else echo \"BAD_UID=\$u\"; fi"

    @Volatile
    private var cachedProbeTimeMs: Long = 0L

    @Volatile
    private var cachedProbe: PrivilegedAccessProbe = PrivilegedAccessProbe()

    fun latestProbe(): PrivilegedAccessProbe = cachedProbe

    /**
     * 选择虚拟屏守护进程的目标 UID：
     * - Android 11 及以下 (API <= 30)：`DisplayManagerService.validatePackageName` 强校验 `packageName ∈ getPackagesForUid(callingUid)`，
     *   而 `UID 0` 在 Android 11 无任何注册包名；切为 `UID 1000 (system)` 既拥有真实系统包名 `"android"`，又具备全部显示/触控/跨用户权限；
     * - Android 12+ (API >= 31)：沿用 `UID 0 (root)`（平板等新系统已验证通过）。
     */
    internal fun preferredHostUid(sdkInt: Int = Build.VERSION.SDK_INT): Int =
        if (sdkInt <= Build.VERSION_CODES.R) AndroidProcess.SYSTEM_UID else 0

    /** 根据目标路由与二进制路径构造精确的 `ProcessBuilder` 参数列表（同时兼容 AOSP 与 Magisk/KernelSU）。 */
    internal fun buildSuArgv(
        suBinary: String,
        route: PrivilegedRoute,
        command: String,
        useAbsoluteSh: Boolean = true,
        targetUid: Int = 0,
    ): List<String> = when (route) {
        PrivilegedRoute.SU_AOSP -> listOf(
            suBinary,
            targetUid.toString(),
            if (useAbsoluteSh) "/system/bin/sh" else "sh",
            "-c",
            command,
        )
        else -> if (targetUid != 0) {
            listOf(suBinary, targetUid.toString(), "-c", command)
        } else {
            listOf(suBinary, "-c", command)
        }
    }

    /** Shell 单引号安全转义（用于嵌套在 `/system/bin/sh -c '...'` 内部）。 */
    internal fun shellSingleQuote(raw: String): String =
        "'" + raw.replace("'", "'\\''") + "'"

    /** 解析本机 ADB 探测输出，返回 `(是否可用, 等效最高 UID)`。 */
    internal fun parseAdbProbeOutput(raw: String): Pair<Boolean, Int> {
        val text = raw.trim()
        return when {
            text.contains("OK_UID=0") -> true to 0
            text.contains("OK_UID=2000") -> true to 2000
            else -> false to -1
        }
    }

    /**
     * 构造通过本机回环 ADB (`127.0.0.1:5555`) 后台常驻拉起 `app_process` 的防 SIGHUP 脚本（对齐盯盯车无 `-c` 位置参数写法）：
     * - 直接通过 `/system/bin/env CLASSPATH=... <app_process> /system/bin <mainClass> ...` 执行，彻底避免 `setsid` / `su 0` 嵌套 `sh -c` 的选项冲突；
     * - 当 ADB 会话为 `uid=2000 (shell)` 时，自动检测并前缀 `su 0`（兼容 `/system/xbin/su`、`/system/bin/su`、`su`）；
     * - 自动处理 `/data/local/tmp` 日志文件被旧 root 创建导致 shell 不可写的问题（自动回落 `/dev/null`）；
     * - 通过 `trap '' HUP` + `setsid`/`nohup` + 后台 `&` 彻底脱离 ADB 短连接，等待 0.35s 探测存活并回传首段日志。
     */
    internal fun buildAdbBackgroundLaunchCommand(
        apkPath: String,
        appProcessBin: String,
        mainClassName: String,
        authority: String,
        token: String,
        userId: Int,
        targetUid: Int = preferredHostUid(),
        logPath: String = "/data/local/tmp/qqmusic-rootmap.log",
    ): String {
        val quotedLog = shellSingleQuote(logPath)
        val quotedClasspath = shellSingleQuote("CLASSPATH=$apkPath")
        val quotedBin = shellSingleQuote(appProcessBin)
        val quotedMain = shellSingleQuote(mainClassName)
        val quotedAuth = shellSingleQuote(authority)
        val quotedToken = shellSingleQuote(token)
        val targetUidStr = targetUid.toString()
        return buildString {
            append("qq_log=").append(quotedLog).append("; ")
            append("if [ -e \"\$qq_log\" ] && [ ! -w \"\$qq_log\" ]; then qq_log=/dev/null; fi; ")
            append("set --; ")
            append("qq_u=\$(id -u 2>/dev/null); ")
            append("if [ \"\$qq_u\" != \"").append(targetUidStr).append("\" ]; then ")
            append("if [ -x /system/xbin/su ] && /system/xbin/su ").append(targetUidStr).append(" /system/bin/id -u 2>/dev/null | grep -q '^").append(targetUidStr).append("\$'; then set -- /system/xbin/su ").append(targetUidStr).append("; ")
            append("elif [ -x /system/bin/su ] && /system/bin/su ").append(targetUidStr).append(" /system/bin/id -u 2>/dev/null | grep -q '^").append(targetUidStr).append("\$'; then set -- /system/bin/su ").append(targetUidStr).append("; ")
            append("elif command -v su >/dev/null 2>&1 && su ").append(targetUidStr).append(" /system/bin/id -u 2>/dev/null | grep -q '^").append(targetUidStr).append("\$'; then set -- su ").append(targetUidStr).append("; ")
            append("fi; ")
            append("fi; ")
            append("trap '' HUP; ")
            append("if [ -x /system/bin/setsid ]; then set -- /system/bin/setsid \"\$@\"; else set -- nohup \"\$@\"; fi; ")
            append("\"\$@\" /system/bin/env ").append(quotedClasspath)
            append(' ').append(quotedBin)
            append(" /system/bin ").append(quotedMain)
            append(' ').append(quotedAuth)
            append(' ').append(quotedToken)
            append(' ').append(userId)
            append(" </dev/null >\"\$qq_log\" 2>&1 & ")
            append("qq_pid=\$!; sleep 0.35; ")
            append("if kill -0 \$qq_pid 2>/dev/null; then echo \"QQMAP_STARTED pid=\$qq_pid uid=\$qq_u target=").append(targetUidStr).append("\"; ")
            append("else echo \"QQMAP_EXITED uid=\$qq_u target=").append(targetUidStr).append("\"; [ \"\$qq_log\" != /dev/null ] && tail -n 16 \"\$qq_log\" 2>/dev/null; fi")
        }
    }

    /** 构造本机 ADB 内执行单条短命令（若 uid=2000 且可用 su 0 则自动提权执行）。 */
    internal fun buildAdbQuickCommand(command: String): String {
        val quoted = shellSingleQuote(command)
        return "if [ \"\$(id -u 2>/dev/null)\" = \"2000\" ]; then " +
            "if [ -x /system/xbin/su ] && /system/xbin/su 0 /system/bin/sh -c 'id -u' 2>/dev/null | grep -q '^0\$'; then /system/xbin/su 0 /system/bin/sh -c $quoted; " +
            "elif [ -x /system/bin/su ] && /system/bin/su 0 /system/bin/sh -c 'id -u' 2>/dev/null | grep -q '^0\$'; then /system/bin/su 0 /system/bin/sh -c $quoted; " +
            "elif command -v su >/dev/null 2>&1 && su 0 /system/bin/sh -c 'id -u' 2>/dev/null | grep -q '^0\$'; then su 0 /system/bin/sh -c $quoted; " +
            "else /system/bin/sh -c $quoted; fi; " +
            "else /system/bin/sh -c $quoted; fi"
    }

    /**
     * 探测当前设备的特权可用状态（自动尝试记住的历史通道 → 本地多路径/双语法 `su` ↔ 本机 ADB `127.0.0.1:5555`）。
     */
    fun probeAccessSync(
        context: Context? = null,
        forceRefresh: Boolean = false,
    ): PrivilegedAccessProbe {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedProbeTimeMs > 0L && now - cachedProbeTimeMs < PROBE_CACHE_MS) {
            // 若之前无 Context 未测过 ADB 且本次有 Context 且此前失败，则补测一次
            if (cachedProbe.granted || context == null) {
                return cachedProbe
            }
        }

        val appCtx = context?.applicationContext
        val rememberedRoute = readRememberedRoute(appCtx)
        val rememberedSuBin = readRememberedSuBin(appCtx)

        val result = if (rememberedRoute == PrivilegedRoute.LOCAL_ADB && appCtx != null) {
            val adbProbe = probeLocalAdbSync(appCtx)
            if (adbProbe.granted) {
                adbProbe
            } else {
                val suProbe = probeLocalSuSync(rememberedSuBin)
                if (suProbe.granted) suProbe else mergeFailedProbes(suProbe, adbProbe)
            }
        } else {
            val suProbe = probeLocalSuSync(rememberedSuBin)
            if (suProbe.granted) {
                suProbe
            } else if (appCtx != null) {
                val adbProbe = probeLocalAdbSync(appCtx)
                if (adbProbe.granted) adbProbe else mergeFailedProbes(suProbe, adbProbe)
            } else {
                suProbe
            }
        }

        if (result.granted) {
            saveRememberedRoute(appCtx, result.route, result.suBinary)
        }
        cachedProbe = result
        cachedProbeTimeMs = now
        return result
    }

    fun probeLocalSuSync(preferredSuBin: String = ""): PrivilegedAccessProbe {
        val candidates = buildList {
            if (preferredSuBin.isNotBlank()) add(preferredSuBin)
            for (p in SU_CANDIDATE_PATHS) {
                if (p !in this) add(p)
            }
        }
        val errors = ArrayList<String>(4)
        for (bin in candidates) {
            if (bin.startsWith("/") && !File(bin).canExecute()) {
                continue
            }
            // 1. 优先尝试 AOSP 车机语法：su 0 /system/bin/sh -c id（兼容领克 08 等系统自带 su）
            val aospRes = runDirectProcess(
                argv = buildSuArgv(bin, PrivilegedRoute.SU_AOSP, "id", useAbsoluteSh = true),
                timeoutMs = 1_800L,
            )
            if (aospRes.first == 0 && aospRes.second.contains("uid=0")) {
                return PrivilegedAccessProbe(
                    granted = true,
                    route = PrivilegedRoute.SU_AOSP,
                    suBinary = bin,
                    uid = 0,
                    detail = "$bin 0 sh -c -> ${aospRes.second.lineSequence().firstOrNull().orEmpty()}",
                )
            }
            // 2. 尝试 Magisk / KernelSU 语法：su -c id
            val gnuRes = runDirectProcess(
                argv = buildSuArgv(bin, PrivilegedRoute.SU_GNU, "id"),
                timeoutMs = 1_800L,
            )
            if (gnuRes.first == 0 && gnuRes.second.contains("uid=0")) {
                return PrivilegedAccessProbe(
                    granted = true,
                    route = PrivilegedRoute.SU_GNU,
                    suBinary = bin,
                    uid = 0,
                    detail = "$bin -c -> ${gnuRes.second.lineSequence().firstOrNull().orEmpty()}",
                )
            }
            val msg = (gnuRes.second.ifBlank { aospRes.second }).lineSequence().firstOrNull().orEmpty().take(72)
            errors += "$bin(aosp=${aospRes.first},gnu=${gnuRes.first}${if (msg.isNotBlank()) ":$msg" else ""})"
        }
        val summary = if (errors.isEmpty()) {
            "未检测到可执行的 su（/system/xbin/su、/system/bin/su、/sbin/su）"
        } else {
            "SU 直连失败：${errors.take(2).joinToString("; ")}"
        }
        return PrivilegedAccessProbe(granted = false, route = PrivilegedRoute.NONE, detail = summary)
    }

    fun probeLocalAdbSync(context: Context): PrivilegedAccessProbe {
        val res = AppUpdater.runLocalAdbShell(
            context = context.applicationContext,
            command = ADB_UID_PROBE_SCRIPT,
            timeoutMs = 3_500L,
        )
        if (res.isFailure) {
            val err = res.exceptionOrNull()?.message.orEmpty().ifBlank { "127.0.0.1:5555 未连通" }
            return PrivilegedAccessProbe(
                granted = false,
                route = PrivilegedRoute.NONE,
                detail = "本机 ADB 不可用：$err",
            )
        }
        val raw = res.getOrNull().orEmpty().trim()
        val (ok, uid) = parseAdbProbeOutput(raw)
        if (!ok) {
            return PrivilegedAccessProbe(
                granted = false,
                route = PrivilegedRoute.NONE,
                detail = "本机 ADB 返回异常身份：$raw",
            )
        }
        val modeDesc = when {
            raw.contains("VIA_") -> "ADB(127.0.0.1:5555) + su 0 -> uid=0"
            uid == 0 -> "ADB(127.0.0.1:5555) -> uid=0 (adbd root)"
            else -> "ADB(127.0.0.1:5555) -> uid=2000 (shell)"
        }
        return PrivilegedAccessProbe(
            granted = true,
            route = PrivilegedRoute.LOCAL_ADB,
            uid = uid,
            detail = modeDesc,
        )
    }

    /** 以最优可用通道执行单条短命令（用于 CarPlay 探测等轻量读取，车机/平板通用）。 */
    fun runQuickCommand(
        context: Context? = null,
        command: String,
        timeoutMs: Long = 1_500L,
    ): String {
        val probe = probeAccessSync(context = context, forceRefresh = false)
        if (!probe.granted) return ""
        return when (probe.route) {
            PrivilegedRoute.SU_AOSP, PrivilegedRoute.SU_GNU -> {
                val bin = probe.suBinary.ifBlank { "su" }
                val res = runDirectProcess(
                    argv = buildSuArgv(bin, probe.route, command, useAbsoluteSh = true),
                    timeoutMs = timeoutMs,
                )
                if (res.first == 0) res.second.trim() else ""
            }
            PrivilegedRoute.LOCAL_ADB -> {
                val appCtx = context?.applicationContext ?: return ""
                AppUpdater.runLocalAdbShell(
                    context = appCtx,
                    command = buildAdbQuickCommand(command),
                    timeoutMs = timeoutMs.coerceAtLeast(2_000L),
                ).getOrDefault("").trim()
            }
            PrivilegedRoute.NONE -> ""
        }
    }

    /** 按记忆路由与回落顺序返回候选启动方案列表（先首选，后备选）。 */
    fun resolveLaunchOrder(context: Context): List<PrivilegedAccessProbe> {
        val appCtx = context.applicationContext
        val primary = probeAccessSync(appCtx, forceRefresh = false)
        val ordered = ArrayList<PrivilegedAccessProbe>(2)
        if (primary.granted) {
            ordered += primary
            if (primary.route == PrivilegedRoute.LOCAL_ADB) {
                val suBackup = probeLocalSuSync(readRememberedSuBin(appCtx))
                if (suBackup.granted) ordered += suBackup
            } else {
                ordered += PrivilegedAccessProbe(
                    granted = true,
                    route = PrivilegedRoute.LOCAL_ADB,
                    detail = "本机 ADB 回落通道",
                )
            }
            return ordered
        }
        // 即使预探测未命中，也在启动时再试一次强制刷新（处理用户刚刚同意授权/刚开 ADB）
        val refreshed = probeAccessSync(appCtx, forceRefresh = true)
        if (refreshed.granted) {
            ordered += refreshed
        }
        return ordered
    }

    /** 使用本地 `su` 通道拉起常驻进程（支持 AOSP `su <uid> /system/bin/sh -c` 与 GNU `su [<uid>] -c`）。 */
    fun startSuHostProcess(
        probe: PrivilegedAccessProbe,
        innerShellCmd: String,
        targetUid: Int = preferredHostUid(),
    ): Process {
        val bin = probe.suBinary.ifBlank { "su" }
        val route = if (probe.route.isSuRoute) probe.route else PrivilegedRoute.SU_AOSP
        val argv = buildSuArgv(bin, route, innerShellCmd, useAbsoluteSh = true, targetUid = targetUid)
        Log.i(TAG, "Starting host via ${route.storageValue}: bin=$bin targetUid=$targetUid")
        return ProcessBuilder(argv)
            .redirectErrorStream(true)
            .start()
    }

    /** 使用本机回环 ADB (`127.0.0.1:5555`) 以防 SIGHUP 后台方式拉起常驻宿主进程。 */
    fun startAdbDetachedHost(
        context: Context,
        apkPath: String,
        appProcessBin: String,
        mainClassName: String,
        authority: String,
        token: String,
        userId: Int,
        targetUid: Int = preferredHostUid(),
    ): Result<String> {
        val cmd = buildAdbBackgroundLaunchCommand(
            apkPath = apkPath,
            appProcessBin = appProcessBin,
            mainClassName = mainClassName,
            authority = authority,
            token = token,
            userId = userId,
            targetUid = targetUid,
        )
        Log.i(TAG, "Starting host via local ADB 127.0.0.1:5555 targetUid=$targetUid")
        return AppUpdater.runLocalAdbShell(
            context = context.applicationContext,
            command = cmd,
            timeoutMs = 5_000L,
        )
    }

    /** 握手超时后读取 ADB 宿主日志尾部用于诊断具体异常堆栈。 */
    fun readAdbHostLogTail(context: Context): String = AppUpdater.runLocalAdbShell(
        context = context.applicationContext,
        command = "tail -n 16 /data/local/tmp/qqmusic-rootmap.log 2>/dev/null",
        timeoutMs = 2_000L,
    ).getOrDefault("").trim()

    fun markRouteSucceeded(context: Context?, route: PrivilegedRoute, suBinary: String = "") {
        if (route == PrivilegedRoute.NONE) return
        saveRememberedRoute(context?.applicationContext, route, suBinary)
        cachedProbe = cachedProbe.copy(granted = true, route = route, suBinary = suBinary.ifBlank { cachedProbe.suBinary })
        cachedProbeTimeMs = System.currentTimeMillis()
    }

    private fun mergeFailedProbes(suProbe: PrivilegedAccessProbe, adbProbe: PrivilegedAccessProbe): PrivilegedAccessProbe {
        val combined = buildString {
            if (suProbe.detail.isNotBlank()) append(suProbe.detail)
            if (adbProbe.detail.isNotBlank()) {
                if (isNotEmpty()) append("；")
                append(adbProbe.detail)
            }
        }
        return PrivilegedAccessProbe(
            granted = false,
            route = PrivilegedRoute.NONE,
            detail = combined,
        )
    }

    private fun runDirectProcess(argv: List<String>, timeoutMs: Long): Pair<Int, String> = runCatching {
        val proc = ProcessBuilder(argv)
            .redirectErrorStream(true)
            .start()
        val outBuf = StringBuilder(256)
        // 异步实时吸干输出流（上限 64KB），彻底消除子进程输出超管道缓冲区导致 waitFor 死锁
        val drainer = Thread {
            runCatching {
                proc.inputStream.bufferedReader().use { reader ->
                    val chunk = CharArray(1024)
                    while (true) {
                        val n = reader.read(chunk)
                        if (n < 0) break
                        synchronized(outBuf) {
                            val remain = 65_536 - outBuf.length
                            if (remain > 0) {
                                outBuf.append(chunk, 0, minOf(n, remain))
                            }
                        }
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        try {
            val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                runCatching { drainer.join(150L) }
                -2 to "timeout"
            } else {
                runCatching { drainer.join(300L) }
                val text = synchronized(outBuf) { outBuf.toString().trim() }
                proc.exitValue() to text
            }
        } finally {
            runCatching { proc.inputStream.close() }
            runCatching { proc.outputStream.close() }
            runCatching { proc.errorStream.close() }
        }
    }.getOrElse { err ->
        -1 to (err.message ?: err.javaClass.simpleName)
    }

    private fun readRememberedRoute(appCtx: Context?): PrivilegedRoute {
        if (appCtx == null) return PrivilegedRoute.NONE
        val raw = runCatching {
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_ROUTE, null)
        }.getOrNull()
        return PrivilegedRoute.fromStorage(raw)
    }

    private fun readRememberedSuBin(appCtx: Context?): String {
        if (appCtx == null) return ""
        return runCatching {
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_SU_BIN, "")
                .orEmpty()
        }.getOrDefault("")
    }

    private fun saveRememberedRoute(appCtx: Context?, route: PrivilegedRoute, suBinary: String) {
        if (appCtx == null || route == PrivilegedRoute.NONE) return
        runCatching {
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_ROUTE, route.storageValue)
                .apply {
                    if (suBinary.isNotBlank()) {
                        putString(KEY_LAST_SU_BIN, suBinary)
                    }
                }
                .apply()
        }
    }
}
