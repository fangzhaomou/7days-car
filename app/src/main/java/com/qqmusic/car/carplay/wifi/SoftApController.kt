package com.qqmusic.car.carplay.wifi

import android.content.Context
import com.qqmusic.car.carplay.shell.CarPlayShellHelper
import com.qqmusic.car.navi.PrivilegedShellBridge
import java.io.File
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.NetworkInterface
import java.nio.charset.StandardCharsets
import java.util.Base64

data class SoftApInfo(
    val iface: String,
    val ssid: String,
    val passphrase: String,
    val channel: Int,
    val freqMhz: Int,
    val bssid: String,
    val ipv4: String?,
    val ipv6LinkLocal: String?,
    /** true 表示已通过 Android Tethering (IpServer DHCP+NAT) 共享车机 5G 移动网络。 */
    val internetShared: Boolean = false,
    /** true 表示复用了车机原本已开启的 5GHz 有网车载热点（停止 CarPlay 时不关闭原热点）。 */
    val reusedSystemHotspot: Boolean = false,
    /** 热点实际启动模式标签，用于日志与设置页诊断展示。 */
    val modeTag: String = "local_ap",
)

/**
 * 领克 08 5GHz `wlan1` 热点控制器：
 * - 通过 `UID 1000` (`app_process` + `SoftApHelperMain`) 优先走 Android 11 `ITetheringConnector` 复用或拉起
 *   带车机 5G 移动网络共享（DHCP + NAT）的 5GHz 车载热点；关闭共享开关或固件拒绝 Tethering 时平滑回落
 *   `IWifiManager.startTetheredHotspot` 纯本地 5GHz 通道；
 * - 绝不回落至会给 SSID 强加双引号的 `cmd wifi start-softap`；日志严格脱敏，绝不打印热点密码明文。
 */
class SoftApController(
    private val context: Context,
    private val log: (String) -> Unit,
) {
    @Volatile
    var activeInfo: SoftApInfo? = null
        private set

    fun start5GhzAp(
        ssid: String,
        passphrase: String,
        preferredChannel: Int = 149,
        shareHeadUnitInternet: Boolean = true,
    ): SoftApInfo? {
        val apkPath = context.applicationInfo.sourceDir
        val shareFlag = if (shareHeadUnitInternet) "1" else "0"
        log(
            "[WiFi] 正在通过 UID 1000 启动 5GHz 无线通道 (ch=$preferredChannel, " +
                "共享车机网络=${if (shareHeadUnitInternet) "开启" else "关闭"}) ...",
        )

        var res = runSoftApHelper(apkPath, ssid, passphrase, preferredChannel, shareFlag, forceRestart = false)
        var parsed = parseHelperOutput(res.stdout, res.stderr, ssid, passphrase)
        log("[WiFi] SoftApHelper exit=${res.exitCode}: ${parsed.safeSummary}")

        if (!parsed.ok) {
            // 先通过 cmd wifi stop-softap 清理残余热点状态，再重试 UID 1000 启动
            // 严禁回落至会给 SSID 强加字面双引号的 `cmd wifi start-softap`！
            log("[WiFi] 首次拉起未就绪，清理残留 SoftAP 状态后重试 ...")
            CarPlayShellHelper.runAsRoot(context, "cmd wifi stop-softap; cmd wifi force-softap-channel disabled", timeoutSec = 5)
            Thread.sleep(900)
            res = runSoftApHelper(apkPath, ssid, passphrase, preferredChannel, shareFlag, forceRestart = true)
            parsed = parseHelperOutput(res.stdout, res.stderr, ssid, passphrase)
            log("[WiFi] SoftApHelper 重试 exit=${res.exitCode}: ${parsed.safeSummary}")
        }

        // 若复用到了系统已有热点但实测运行在 2.4GHz，立即强制切到纯 5GHz 信道 149 + Tethering，确保无线 CarPlay 畅通
        if (parsed.ok && parsed.mode == "tethered_reused") {
            val probeNow = inspectInterface(
                ifaceName = "wlan1",
                ssid = parsed.effectiveSsid,
                passphrase = parsed.effectivePassphrase,
                defaultChannel = preferredChannel,
                internetSharedHint = true,
                reusedSystemHotspot = true,
                modeTag = parsed.mode,
            )
            if (probeNow != null && probeNow.freqMhz in 2400..2500) {
                log("[WiFi] 检测到原系统热点运行在 2.4GHz (${probeNow.freqMhz}MHz)，切换至 5GHz 频段重启以适配无线 CarPlay ...")
                res = runSoftApHelper(apkPath, ssid, passphrase, preferredChannel, shareFlag, forceRestart = true)
                parsed = parseHelperOutput(res.stdout, res.stderr, ssid, passphrase)
                log("[WiFi] SoftApHelper 切 5GHz exit=${res.exitCode}: ${parsed.safeSummary}")
            }
        }

        val effSsid = parsed.effectiveSsid
        val effPass = parsed.effectivePassphrase
        val reused = parsed.mode == "tethered_reused"
        val expectIpv4 = shareHeadUnitInternet && parsed.mode != "local_ap" && parsed.mode != "local_ap_fallback"

        val deadline = System.currentTimeMillis() + 7_000L
        val ipv4GraceDeadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline) {
            val info = inspectInterface(
                ifaceName = "wlan1",
                ssid = effSsid,
                passphrase = effPass,
                defaultChannel = preferredChannel,
                internetSharedHint = expectIpv4,
                reusedSystemHotspot = reused,
                modeTag = parsed.mode,
            )
            if (info != null && info.ipv6LinkLocal != null) {
                // 开启车机网络共享时，给 IpServer 留出短暂窗口等待 IPv4 网关地址就绪
                if (expectIpv4 && info.ipv4 == null && System.currentTimeMillis() < ipv4GraceDeadline) {
                    Thread.sleep(250)
                    continue
                }
                activeInfo = info
                log(
                    "[WiFi] ✅ wlan1 已就绪: ssid=${info.ssid} ch=${info.channel} (${info.freqMhz}MHz) " +
                        "bssid=${info.bssid} ipv4=${info.ipv4 ?: "无"} ipv6=${info.ipv6LinkLocal} " +
                        "net=${if (info.internetShared) "共享车机网络" else "仅本地通道"} mode=${info.modeTag}",
                )
                return info
            }
            Thread.sleep(300)
        }

        val fallback = inspectInterface(
            ifaceName = "wlan1",
            ssid = effSsid,
            passphrase = effPass,
            defaultChannel = preferredChannel,
            internetSharedHint = expectIpv4,
            reusedSystemHotspot = reused,
            modeTag = parsed.mode,
        )
        activeInfo = fallback
        if (fallback != null) {
            log("[WiFi] wlan1 已拉起但 IPv6 仍在协商: ch=${fallback.channel} ipv4=${fallback.ipv4} mode=${fallback.modeTag}")
        } else {
            log("[WiFi] ❌ 等待 wlan1 UP 超时")
        }
        return fallback
    }

    fun stopAp() {
        val current = activeInfo
        if (current?.reusedSystemHotspot == true) {
            activeInfo = null
            log("[WiFi] 当前 CarPlay 复用了车机原有车载热点 (${current.ssid})，退出时保持车载热点在线不断网")
            return
        }
        val apkPath = context.applicationInfo.sourceDir
        val cmd = "CLASSPATH=$apkPath app_process /system/bin com.qqmusic.car.carplay.wifi.SoftApHelperMain stop"
        val res = CarPlayShellHelper.runAsSystem(context, cmd, timeoutSec = 8)
        if (!res.stdout.contains("OK stopped")) {
            CarPlayShellHelper.runAsRoot(context, "cmd wifi stop-softap; cmd wifi force-softap-channel disabled")
        }
        activeInfo = null
        log("[WiFi] 5GHz 无线通道已停止")
    }

    /**
     * 通过 hostapd_cli 主动剔除当前挂在 wlan1 热点上的旧 STA（用于切换设备或断开连接时让旧 iPhone 立即退出 CarPlay）。
     * 若当前复用了用户原有的车载热点，则避免暴力踢掉车内其他乘客/平板设备，仅依靠上层 RTSP/iAP2 冷却防回抢。
     */
    fun disconnectAllStations(ifaceName: String = "wlan1") {
        if (activeInfo?.reusedSystemHotspot == true) {
            log("[WiFi] 复用系统车载热点模式下跳过全员剔除，由 RTSP/iAP2 精准断开目标手机")
            return
        }
        val listRes = CarPlayShellHelper.runAsRoot(
            context,
            "/vendor/bin/hostapd_cli -p /data/vendor/wifi/hostapd/ctrl -i $ifaceName list_sta 2>/dev/null",
            timeoutSec = 3,
        )
        if (!listRes.ok || listRes.stdout.isBlank()) return
        val macs = listRes.stdout.lineSequence()
            .map { it.trim() }
            .filter { it.length == 17 && it.count { ch -> ch == ':' } == 5 }
            .toList()
        if (macs.isEmpty()) return
        for (mac in macs) {
            CarPlayShellHelper.runAsRoot(
                context,
                "/vendor/bin/hostapd_cli -p /data/vendor/wifi/hostapd/ctrl -i $ifaceName deauthenticate $mac 2>/dev/null",
                timeoutSec = 3,
            )
            log("[WiFi] 已通知旧设备脱离 5GHz 热点: $mac")
        }
    }

    /**
     * 极轻量实时检活（毫秒级、零 Root Shell）：判断 `wlan1` 网卡当前是否仍处于 UP 状态且具备 IPv6 Link-Local 地址。
     * 用于在系统超时/休眠自动关闭 SoftAP 后，立即感知死热点并触发自动拉起，杜绝向 iPhone 下发已关停热点的凭据。
     */
    fun isHotspotAlive(ifaceName: String = "wlan1"): Boolean {
        return runCatching {
            val nif = NetworkInterface.getByName(ifaceName) ?: return false
            if (!nif.isUp) return false
            val addrs = nif.inetAddresses
            while (addrs.hasMoreElements()) {
                val a = addrs.nextElement()
                if (a is Inet6Address && a.isLinkLocalAddress) return true
            }
            false
        }.getOrDefault(false)
    }

    private fun runSoftApHelper(
        apkPath: String,
        ssid: String,
        passphrase: String,
        preferredChannel: Int,
        shareFlag: String,
        forceRestart: Boolean,
    ): com.qqmusic.car.carplay.shell.ShellResult {
        val forceFlag = if (forceRestart) "1" else "0"
        val qApk = PrivilegedShellBridge.shellSingleQuote(apkPath)
        val qSsid = PrivilegedShellBridge.shellSingleQuote(ssid)
        val qPass = PrivilegedShellBridge.shellSingleQuote(passphrase)
        val cmd =
            "CLASSPATH=$qApk app_process /system/bin com.qqmusic.car.carplay.wifi.SoftApHelperMain " +
                "start $qSsid $qPass $preferredChannel $shareFlag $forceFlag"
        return CarPlayShellHelper.runAsSystem(context, cmd, timeoutSec = 25)
    }

    internal data class HelperParseResult(
        val ok: Boolean,
        val mode: String,
        val effectiveSsid: String,
        val effectivePassphrase: String,
        val safeSummary: String,
    )

    private fun inspectInterface(
        ifaceName: String,
        ssid: String,
        passphrase: String,
        defaultChannel: Int,
        internetSharedHint: Boolean,
        reusedSystemHotspot: Boolean,
        modeTag: String,
    ): SoftApInfo? {
        val nif = runCatching { NetworkInterface.getByName(ifaceName) }.getOrNull() ?: return null
        if (!runCatching { nif.isUp }.getOrDefault(false)) return null

        var ipv4: String? = null
        var ipv6Ll: String? = null
        val addrs = nif.inetAddresses
        while (addrs.hasMoreElements()) {
            val a = addrs.nextElement()
            when {
                a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress -> ipv4 = a.hostAddress
                a is Inet6Address && a.isLinkLocalAddress -> {
                    ipv6Ll = a.hostAddress?.substringBefore('%')
                }
            }
        }

        var actualChannel = defaultChannel
        var actualFreq = 5745
        var actualBssid = readMacFromSysfs(ifaceName) ?: formatMac(nif.hardwareAddress) ?: "00:00:00:00:00:00"
        var actualSsid = ssid

        val hostapdRes = CarPlayShellHelper.runAsRoot(
            context,
            "/vendor/bin/hostapd_cli -p /data/vendor/wifi/hostapd/ctrl -i $ifaceName status 2>/dev/null",
            timeoutSec = 4,
        )
        if (hostapdRes.ok && hostapdRes.stdout.isNotBlank()) {
            for (line in hostapdRes.stdout.lineSequence()) {
                when {
                    line.startsWith("channel=") -> line.substringAfter('=').trim().toIntOrNull()?.let { actualChannel = it }
                    line.startsWith("freq=") -> line.substringAfter('=').trim().toIntOrNull()?.let { actualFreq = it }
                    line.startsWith("bssid[0]=") -> actualBssid = line.substringAfter('=').trim().lowercase()
                    line.startsWith("ssid[0]=") -> {
                        val raw = line.substringAfter('=').trim()
                        // 防止历史脏热点 SSID 带字面引号污染 0x4301 凭据
                        val clean = raw.removePrefix("\\\"").removeSuffix("\\\"").removeSurrounding("\"")
                        if (clean.isNotEmpty()) actualSsid = clean
                    }
                }
            }
        }

        // 仅当启用了 Tethering 共享且实测接口已分配可路由 IPv4 网关时，才标记 internetShared = true
        val actualInternetShared = internetSharedHint && !ipv4.isNullOrBlank()

        return SoftApInfo(
            iface = ifaceName,
            ssid = actualSsid,
            passphrase = passphrase,
            channel = actualChannel,
            freqMhz = actualFreq,
            bssid = actualBssid.lowercase(),
            ipv4 = ipv4,
            ipv6LinkLocal = ipv6Ll,
            internetShared = actualInternetShared,
            reusedSystemHotspot = reusedSystemHotspot,
            modeTag = modeTag,
        )
    }

    private fun readMacFromSysfs(iface: String): String? {
        return runCatching {
            File("/sys/class/net/$iface/address").readText().trim().lowercase().takeIf { it.length == 17 }
        }.getOrNull()
    }

    private fun formatMac(hw: ByteArray?): String? {
        if (hw == null || hw.size != 6) return null
        return hw.joinToString(":") { "%02x".format(it.toInt() and 0xFF) }
    }

    companion object {
        /**
         * 解析 `SoftApHelperMain` 输出并严格剥离 `CRED_B64=` 凭据行与任何密码明文，供单元测试直接覆盖。
         */
        internal fun parseHelperOutput(
            stdout: String,
            stderr: String,
            fallbackSsid: String,
            fallbackPassphrase: String,
        ): HelperParseResult {
            var effSsid = fallbackSsid
            var effPass = fallbackPassphrase
            var mode = "local_ap"
            var ok = false
            val summaryLines = ArrayList<String>()

            for (rawLine in stdout.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                if (line.startsWith("CRED_B64=")) {
                    val b64 = line.removePrefix("CRED_B64=").trim()
                    runCatching {
                        val decoded = String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8)
                        val sep = decoded.indexOf('\n')
                        if (sep > 0) {
                            val s = decoded.substring(0, sep).trim()
                            val p = decoded.substring(sep + 1)
                            if (s.isNotBlank() && p.length >= 8) {
                                effSsid = s
                                effPass = p
                            }
                        }
                    }
                    continue
                }
                if (line.startsWith("OK started")) {
                    ok = true
                    val tokens = line.split(' ')
                    tokens.firstOrNull { it.startsWith("mode=") }?.substringAfter("mode=")?.takeIf { it.isNotBlank() }?.let {
                        mode = it
                    }
                }
                summaryLines.add(line)
            }

            val rawSummary = summaryLines.joinToString(" | ").ifBlank { stderr.trim() }
            var safeSummary = rawSummary
            if (fallbackPassphrase.isNotEmpty()) {
                safeSummary = safeSummary.replace(fallbackPassphrase, "***")
            }
            if (effPass.isNotEmpty()) {
                safeSummary = safeSummary.replace(effPass, "***")
            }

            return HelperParseResult(
                ok = ok,
                mode = mode,
                effectiveSsid = effSsid,
                effectivePassphrase = effPass,
                safeSummary = safeSummary,
            )
        }
    }
}
