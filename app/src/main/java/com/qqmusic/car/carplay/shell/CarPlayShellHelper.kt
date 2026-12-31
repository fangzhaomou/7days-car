package com.qqmusic.car.carplay.shell

import android.content.Context
import android.content.pm.PackageManager
import com.qqmusic.car.data.AppUpdater
import com.qqmusic.car.navi.PrivilegedRoute
import com.qqmusic.car.navi.PrivilegedShellBridge
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
) {
    val ok: Boolean get() = exitCode == 0
}

/**
 * 领克 08（Android 11 / User 11）无线 CarPlay 特权命令桥梁：
 * - 优先复用主工程 `PrivilegedShellBridge`（支持 AOSP su 0 / GNU su -c / 本机回环 ADB 127.0.0.1:5555 自动回落）；
 * - 仅用于可逆停用/恢复 `com.ecarx.carplay` 与 `UID 1000` 拉起无引号 5GHz SoftAP，严禁修改系统只读分区。
 */
object CarPlayShellHelper {
    const val OEM_CARPLAY_PKG = "com.ecarx.carplay"

    fun currentUserId(): Int = android.os.Process.myUid() / 100000

    fun runAsRoot(
        context: Context? = null,
        command: String,
        timeoutSec: Long = 10,
    ): ShellResult {
        val probe = PrivilegedShellBridge.probeAccessSync(context = context, forceRefresh = false)
        if (probe.granted) {
            when (probe.route) {
                PrivilegedRoute.SU_AOSP, PrivilegedRoute.SU_GNU -> {
                    val bin = probe.suBinary.ifBlank { "su" }
                    val argv = PrivilegedShellBridge.buildSuArgv(
                        suBinary = bin,
                        route = probe.route,
                        command = command,
                        useAbsoluteSh = true,
                        targetUid = 0,
                    ).toTypedArray()
                    val res = exec(argv, timeoutSec)
                    if (res.ok) return res
                }
                PrivilegedRoute.LOCAL_ADB -> {
                    val appCtx = context?.applicationContext
                    if (appCtx != null) {
                        val adbRes = AppUpdater.runLocalAdbShell(
                            context = appCtx,
                            command = PrivilegedShellBridge.buildAdbQuickCommand(command),
                            timeoutMs = (timeoutSec * 1000L).coerceAtLeast(3_000L),
                        )
                        if (adbRes.isSuccess) {
                            return ShellResult(0, adbRes.getOrDefault("").trim(), "")
                        }
                    }
                }
                PrivilegedRoute.NONE -> Unit
            }
        }

        val attempts = listOf(
            arrayOf("/system/xbin/su", "0", "/system/bin/sh", "-c", command),
            arrayOf("su", "0", "sh", "-c", command),
            arrayOf("su", "-c", command),
        )
        var last = ShellResult(-1, "", "privileged shell unavailable")
        for (argv in attempts) {
            val res = exec(argv, timeoutSec)
            if (res.ok) return res
            last = res
        }
        return last
    }

    fun runAsSystem(
        context: Context? = null,
        command: String,
        timeoutSec: Long = 12,
    ): ShellResult {
        val quoted = PrivilegedShellBridge.shellSingleQuote(command)
        val wrapped =
            "if [ -x /system/xbin/su ]; then /system/xbin/su 1000 /system/bin/sh -c $quoted; " +
                "else su 1000 /system/bin/sh -c $quoted; fi"
        val res = runAsRoot(context = context, command = wrapped, timeoutSec = timeoutSec)
        if (res.ok) return res
        return exec(arrayOf("su", "1000", "/system/bin/sh", "-c", command), timeoutSec)
    }

    /**
     * 检查当前设备是否安装了领克原厂 CarPlay (`com.ecarx.carplay`)。
     */
    fun isOemCarPlayInstalled(context: Context): Boolean {
        val viaPm = runCatching {
            context.packageManager.getPackageInfo(OEM_CARPLAY_PKG, PackageManager.MATCH_DISABLED_COMPONENTS)
            true
        }.getOrDefault(false)
        if (viaPm) return true
        val uid = currentUserId()
        val r = runAsRoot(context, "pm list packages --user $uid $OEM_CARPLAY_PKG", timeoutSec = 5)
        return r.ok && r.stdout.lineSequence().any { it.trim() == "package:$OEM_CARPLAY_PKG" }
    }

    /**
     * 检查领克原厂 `com.ecarx.carplay` 在当前用户（领克 08 为 User 11）下是否处于启用状态。
     */
    fun isOemCarPlayEnabled(context: Context? = null, userId: Int = currentUserId()): Boolean? {
        if (context != null) {
            val viaPm = runCatching {
                val appInfo = context.packageManager.getApplicationInfo(
                    OEM_CARPLAY_PKG,
                    PackageManager.MATCH_DISABLED_COMPONENTS,
                )
                appInfo.enabled
            }.getOrNull()
            if (viaPm != null) return viaPm
        }
        val r = runAsRoot(context, "pm list packages --user $userId -e $OEM_CARPLAY_PKG", timeoutSec = 5)
        if (!r.ok) return null
        return r.stdout.lineSequence().any { it.trim() == "package:$OEM_CARPLAY_PKG" }
    }

    fun isOemCarPlayRunning(context: Context? = null): Boolean {
        val r = runAsRoot(context, "pidof $OEM_CARPLAY_PKG", timeoutSec = 4)
        return r.ok && r.stdout.trim().isNotEmpty()
    }

    /**
     * 仅针对当前活跃用户可逆停用领克原生 CarPlay（不改任何系统分区，随时可 `enableOemCarPlay` 恢复）。
     */
    fun disableOemCarPlay(context: Context? = null, userId: Int = currentUserId()): ShellResult {
        return runAsRoot(
            context = context,
            command = "pm disable-user --user $userId $OEM_CARPLAY_PKG && am force-stop --user $userId $OEM_CARPLAY_PKG",
            timeoutSec = 10,
        )
    }

    /**
     * 一键恢复领克原生 CarPlay。
     */
    fun enableOemCarPlay(context: Context? = null, userId: Int = currentUserId()): ShellResult {
        return runAsRoot(
            context = context,
            command = "pm enable --user $userId $OEM_CARPLAY_PKG",
            timeoutSec = 10,
        )
    }

    private fun exec(argv: Array<String>, timeoutSec: Long): ShellResult {
        return try {
            val proc = ProcessBuilder(*argv).start()
            val outSb = StringBuilder()
            val errSb = StringBuilder()
            val tOut = Thread {
                BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                    var line: String?
                    while (br.readLine().also { line = it } != null) {
                        outSb.append(line).append('\n')
                    }
                }
            }
            val tErr = Thread {
                BufferedReader(InputStreamReader(proc.errorStream)).use { br ->
                    var line: String?
                    while (br.readLine().also { line = it } != null) {
                        errSb.append(line).append('\n')
                    }
                }
            }
            tOut.start()
            tErr.start()
            val finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return ShellResult(-2, outSb.toString().trim(), "timeout after ${timeoutSec}s")
            }
            tOut.join(1000)
            tErr.join(1000)
            ShellResult(proc.exitValue(), outSb.toString().trim(), errSb.toString().trim())
        } catch (t: Throwable) {
            ShellResult(-3, "", t.toString())
        }
    }
}
