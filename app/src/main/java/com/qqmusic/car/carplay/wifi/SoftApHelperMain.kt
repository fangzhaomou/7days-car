package com.qqmusic.car.carplay.wifi

import android.annotation.SuppressLint
import android.os.IBinder
import java.net.Inet4Address
import java.net.NetworkInterface
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 通过 UID 1000 (`app_process`) 管理领克 08 (Android 11 / API 30) 5GHz `wlan1` 无线 CarPlay 热点：
 * 1) 支持「共享车机网络（默认开启）」：优先零打断复用已开启的 5GHz 有网车载热点，否则通过 Android 11
 *    `ITetheringConnector.startTethering(TETHERING_WIFI)` 拉起完整带 DHCP + NAT 上行车机 5G 流量的 5GHz 热点；
 *    若个别固件拒绝 `startTethering`，自动回落 `IWifiManager.startTetheredHotspot` + `ITetheringConnector.tether("wlan1")`；
 * 2) 支持「仅本地 CarPlay 通道（关闭网络共享）」：直调 `IWifiManager.startTetheredHotspot(SoftApConfiguration)`，
 *    SSID 绝不带字面双引号，且手机继续使用自身蜂窝数据；
 * 3) 所有热点密码绝不打印明文，仅在需要回传复用系统热点凭据时通过单行 `CRED_B64=` 结构化输出，由调用方脱敏消费。
 */
object SoftApHelperMain {
    private const val SECURITY_TYPE_WPA2_PSK = 1
    private const val SECURITY_TYPE_WPA3_SAE_TRANSITION = 2
    private const val BAND_2GHZ = 1
    private const val BAND_5GHZ = 2
    private const val WIFI_AP_STATE_DISABLED = 11
    private const val WIFI_AP_STATE_ENABLED = 13
    private const val TETHERING_WIFI = 0
    private const val CONNECTIVITY_SCOPE_GLOBAL = 1
    private const val TETHER_ERROR_NO_ERROR = 0

    private data class ParsedSoftApCfg(
        val ssid: String,
        val passphrase: String,
        val band: Int,
        val channel: Int,
        val securityType: Int,
        val autoShutdownEnabled: Boolean = true,
    ) {
        val hasValidCredentials: Boolean
            get() = ssid.isNotBlank() && !ssid.contains('"') && passphrase.length >= 8

        val isWpa2Compatible: Boolean
            get() = securityType == SECURITY_TYPE_WPA2_PSK || securityType == SECURITY_TYPE_WPA3_SAE_TRANSITION

        val includes5Ghz: Boolean
            get() = (band and BAND_5GHZ) != 0 || channel >= 36

        val isPure5Ghz: Boolean
            get() = (band == BAND_5GHZ) || (channel >= 36 && (band and BAND_2GHZ) == 0)
    }

    /**
     * 独立内部类隔离 Android 11 `IIntResultListener.Stub`，避免未加载 Tethering 框架时触发类校验异常。
     */
    private class TetherResultListener(
        private val latch: CountDownLatch,
        private val resultCode: AtomicInteger,
    ) : android.net.IIntResultListener.Stub() {
        override fun onResult(code: Int) {
            resultCode.set(code)
            latch.countDown()
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        if (args.isEmpty()) {
            println("ERR usage: start <ssid> <passphrase> [channel] [shareNet:1|0] [forceRestart:0|1] | stop | status")
            return
        }
        try {
            exemptHiddenApis()
            val smClass = Class.forName("android.os.ServiceManager")
            val getService = smClass.getMethod("getService", String::class.java)
            val wifiBinder = getService.invoke(null, "wifi") as? IBinder
                ?: error("wifi binder service is null")

            val wifiStubClass = Class.forName("android.net.wifi.IWifiManager\$Stub")
            val wifiMgr = wifiStubClass.getMethod("asInterface", IBinder::class.java).invoke(null, wifiBinder)
                ?: error("IWifiManager is null")
            val tetheringConnector = acquireTetheringConnector(getService)

            when (args[0]) {
                "start" -> {
                    val fallbackSsid = args.getOrNull(1) ?: "LynkCarPlay_5G"
                    val fallbackPass = args.getOrNull(2) ?: "LynkCarPlay2026"
                    val channel = args.getOrNull(3)?.toIntOrNull() ?: 149
                    val shareNet = (args.getOrNull(4) ?: "1") != "0"
                    val forceRestart = (args.getOrNull(5) ?: "0") == "1"

                    if (shareNet) {
                        handleStartWithInternetSharing(
                            wifiMgr = wifiMgr,
                            tetheringConnector = tetheringConnector,
                            fallbackSsid = fallbackSsid,
                            fallbackPass = fallbackPass,
                            preferredChannel = channel,
                            forceRestart = forceRestart,
                        )
                    } else {
                        handleStartLocalApOnly(
                            wifiMgr = wifiMgr,
                            tetheringConnector = tetheringConnector,
                            ssid = fallbackSsid,
                            pass = fallbackPass,
                            channel = channel,
                        )
                    }
                }

                "stop" -> {
                    if (tetheringConnector != null) {
                        runCatching { invokeStopTethering(tetheringConnector) }
                    }
                    val stopMethod = wifiMgr.javaClass.getMethod("stopSoftAp")
                    val ok = runCatching { (stopMethod.invoke(wifiMgr) as? Boolean) == true }.getOrDefault(false)
                    waitDisabled(wifiMgr, maxWaitMs = 2_500L)
                    val disabled = queryApState(wifiMgr) == WIFI_AP_STATE_DISABLED
                    println(if (ok || disabled) "OK stopped" else "ERR stopSoftAp returned false")
                }

                "status" -> {
                    val state = queryApState(wifiMgr)
                    val ipv4 = readInterfaceIpv4("wlan1") ?: "none"
                    println("OK state=$state ipv4=$ipv4")
                }

                else -> println("ERR unknown action: ${args[0]}")
            }
        } catch (t: Throwable) {
            println("ERR ${t.javaClass.simpleName}: ${t.message}")
            t.printStackTrace(System.out)
        }
    }

    private fun handleStartWithInternetSharing(
        wifiMgr: Any,
        tetheringConnector: Any?,
        fallbackSsid: String,
        fallbackPass: String,
        preferredChannel: Int,
        forceRestart: Boolean,
    ) {
        val existingCfg = readSystemSoftApConfig(wifiMgr)
        val curState = queryApState(wifiMgr)

        // Tier 1: 优先零打断复用车机已开启且已有 IPv4 网关、兼容 WPA2-PSK 的 5GHz 有网系统热点
        if (!forceRestart && curState == WIFI_AP_STATE_ENABLED && existingCfg != null &&
            existingCfg.hasValidCredentials && existingCfg.isWpa2Compatible
        ) {
            val curIpv4 = readInterfaceIpv4("wlan1")
            if (curIpv4 != null && existingCfg.includes5Ghz) {
                // 若原系统热点仍开启了默认 10 分钟无客户端自动关停，静默把持久化配置关闭超时（不打断当前在线热点）
                if (existingCfg.autoShutdownEnabled) {
                    val keepAliveCfg = buildSoftApConfig(
                        ssid = existingCfg.ssid,
                        pass = existingCfg.passphrase,
                        channel = existingCfg.channel.takeIf { it >= 36 } ?: preferredChannel,
                        exactChannel = existingCfg.channel >= 36,
                        securityType = existingCfg.securityType,
                    )
                    writeSystemSoftApConfig(wifiMgr, keepAliveCfg)
                }
                emitSuccess(
                    mode = "tethered_reused",
                    ssid = existingCfg.ssid,
                    passphrase = existingCfg.passphrase,
                    channel = existingCfg.channel.takeIf { it >= 36 } ?: preferredChannel,
                    ipv4 = curIpv4,
                    shareNet = true,
                )
                return
            }
        }

        // 选择要拉起的有网热点凭据：若车机原本配置了合法系统热点名/密码，保留原名原密码让车内其他设备也无感连网！
        val useExistingCreds = existingCfg != null &&
            existingCfg.hasValidCredentials &&
            !existingCfg.ssid.startsWith("LynkCarPlay_")
        val targetSsid = if (useExistingCreds) existingCfg!!.ssid else fallbackSsid
        val targetPass = if (useExistingCreds) existingCfg!!.passphrase else fallbackPass
        val targetSecurity = if (useExistingCreds && existingCfg!!.securityType == SECURITY_TYPE_WPA3_SAE_TRANSITION) {
            SECURITY_TYPE_WPA2_PSK // 保持 WPA2-PSK 兼容 CarPlay 0x4301 securityType=0x03 与全代 iPhone
        } else {
            SECURITY_TYPE_WPA2_PSK
        }

        // Tier 2: 通过 Android 11 ITetheringConnector.startTethering(TETHERING_WIFI) 走完整 IpServer (DHCP + NAT 车机 5G)
        if (tetheringConnector != null) {
            stopTetheringAndAp(wifiMgr, tetheringConnector, maxWaitMs = 2_500L)

            val desiredCfgExact = buildSoftApConfig(targetSsid, targetPass, preferredChannel, exactChannel = true, securityType = targetSecurity)
            var savedCfg = writeSystemSoftApConfig(wifiMgr, desiredCfgExact)
            if (!savedCfg) {
                val desiredCfgBand = buildSoftApConfig(targetSsid, targetPass, preferredChannel, exactChannel = false, securityType = targetSecurity)
                savedCfg = writeSystemSoftApConfig(wifiMgr, desiredCfgBand)
            }

            val tetherCode = invokeStartTethering(tetheringConnector)
            val enabledAndIpv4 = waitEnabledAndOptionalIpv4(wifiMgr, maxWaitMs = 4_500L, requireIpv4Ms = 3_500L)
            if (enabledAndIpv4.first) {
                // 若写入系统配置被固件拒绝，反读真实生效的热点凭据，杜绝 0x4301 与 hostapd 实际密码/SSID 错配
                val actualCfg = if (!savedCfg) readSystemSoftApConfig(wifiMgr)?.takeIf { it.hasValidCredentials } else null
                val effSsid = actualCfg?.ssid ?: targetSsid
                val effPass = actualCfg?.passphrase ?: targetPass
                val mode = when {
                    enabledAndIpv4.second != null && (useExistingCreds || actualCfg != null) -> "tethered_sys"
                    enabledAndIpv4.second != null -> "tethered_custom"
                    else -> "tethered_starting"
                }
                emitSuccess(
                    mode = mode,
                    ssid = effSsid,
                    passphrase = effPass,
                    channel = preferredChannel,
                    ipv4 = enabledAndIpv4.second,
                    shareNet = enabledAndIpv4.second != null || tetherCode == TETHER_ERROR_NO_ERROR,
                )
                return
            }

            // 若精确信道导致 startTethering 未拉起，放宽至 5GHz 全频段重试一次
            stopTetheringAndAp(wifiMgr, tetheringConnector, maxWaitMs = 2_000L)
            val desiredCfgBand = buildSoftApConfig(targetSsid, targetPass, preferredChannel, exactChannel = false, securityType = targetSecurity)
            val savedRetry = writeSystemSoftApConfig(wifiMgr, desiredCfgBand)
            val retryCode = invokeStartTethering(tetheringConnector)
            val retryResult = waitEnabledAndOptionalIpv4(wifiMgr, maxWaitMs = 4_000L, requireIpv4Ms = 3_000L)
            if (retryResult.first) {
                val actualCfg = if (!savedRetry) readSystemSoftApConfig(wifiMgr)?.takeIf { it.hasValidCredentials } else null
                val effSsid = actualCfg?.ssid ?: targetSsid
                val effPass = actualCfg?.passphrase ?: targetPass
                val mode = if (retryResult.second != null) {
                    if (useExistingCreds || actualCfg != null) "tethered_sys" else "tethered_custom"
                } else {
                    "tethered_starting"
                }
                emitSuccess(
                    mode = mode,
                    ssid = effSsid,
                    passphrase = effPass,
                    channel = preferredChannel,
                    ipv4 = retryResult.second,
                    shareNet = retryResult.second != null || retryCode == TETHER_ERROR_NO_ERROR,
                )
                return
            }
        }

        // Tier 3: 二级兜底 —— 先用实车验证过的 startTetheredHotspot 拉起精确 5GHz wlan1，再调用 ITetheringConnector.tether("wlan1") 挂载 DHCP+NAT
        stopTetheringAndAp(wifiMgr, tetheringConnector, maxWaitMs = 3_000L)
        val apStarted = startDirectSoftAp(wifiMgr, targetSsid, targetPass, preferredChannel)
        if (!apStarted) {
            println("ERR startTetheredHotspot returned false")
            return
        }
        waitApEnabled(wifiMgr, maxWaitMs = 3_500L)
        var attachedTether = false
        if (tetheringConnector != null) {
            val code = invokeTetherIface(tetheringConnector, "wlan1")
            attachedTether = (code == TETHER_ERROR_NO_ERROR)
        }
        val ipv4 = waitForWlan1Ipv4(maxWaitMs = if (attachedTether) 3_000L else 1_500L)
        val mode = if (ipv4 != null) "tethered_attached" else "local_ap_fallback"
        emitSuccess(
            mode = mode,
            ssid = targetSsid,
            passphrase = targetPass,
            channel = preferredChannel,
            ipv4 = ipv4,
            shareNet = ipv4 != null,
        )
    }

    private fun handleStartLocalApOnly(
        wifiMgr: Any,
        tetheringConnector: Any?,
        ssid: String,
        pass: String,
        channel: Int,
    ) {
        stopTetheringAndAp(wifiMgr, tetheringConnector, maxWaitMs = 3_500L)
        val ok = startDirectSoftAp(wifiMgr, ssid, pass, channel)
        if (!ok) {
            println("ERR startTetheredHotspot returned false")
            return
        }
        waitApEnabled(wifiMgr, maxWaitMs = 3_000L)
        val ipv4 = readInterfaceIpv4("wlan1")
        emitSuccess(
            mode = "local_ap",
            ssid = ssid,
            passphrase = pass,
            channel = channel,
            ipv4 = ipv4,
            shareNet = false,
        )
    }

    private fun startDirectSoftAp(wifiMgr: Any, ssid: String, pass: String, channel: Int): Boolean {
        val startMethod = wifiMgr.javaClass.getMethod(
            "startTetheredHotspot",
            Class.forName("android.net.wifi.SoftApConfiguration"),
        )
        // 第 1 次：精确 5GHz 信道（如 149）
        var ok = invokeStart(wifiMgr, startMethod, buildSoftApConfig(ssid, pass, channel, exactChannel = true))
        if (!ok) {
            stopAndWaitDisabled(wifiMgr, maxWaitMs = 2_000L)
            // 第 2 次：放宽为 5GHz 全频段（避开个别固件临时 DFS/信道冲突）
            ok = invokeStart(wifiMgr, startMethod, buildSoftApConfig(ssid, pass, channel, exactChannel = false))
        }
        if (!ok) {
            Thread.sleep(600)
            ok = invokeStart(wifiMgr, startMethod, buildSoftApConfig(ssid, pass, channel, exactChannel = true))
        }
        return ok
    }

    private fun emitSuccess(
        mode: String,
        ssid: String,
        passphrase: String,
        channel: Int,
        ipv4: String?,
        shareNet: Boolean,
    ) {
        println(
            "OK started mode=$mode ssid=$ssid ch=$channel ipv4=${ipv4 ?: "none"} shareNet=${if (shareNet) 1 else 0}",
        )
        val payload = "$ssid\n$passphrase".toByteArray(StandardCharsets.UTF_8)
        val b64 = Base64.getEncoder().encodeToString(payload)
        println("CRED_B64=$b64")
    }

    private fun acquireTetheringConnector(getService: java.lang.reflect.Method): Any? {
        return runCatching {
            // 确认 Android 11 Tethering 模块接口与回调类均可用
            Class.forName("android.net.IIntResultListener\$Stub")
            val binder = getService.invoke(null, "tethering") as? IBinder ?: return null
            val stubCls = Class.forName("android.net.ITetheringConnector\$Stub")
            stubCls.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        }.getOrNull()
    }

    private fun buildTetheringRequestParcel(): Any {
        val cls = Class.forName("android.net.TetheringRequestParcel")
        val parcel = cls.getDeclaredConstructor().newInstance()
        runCatching { cls.getField("tetheringType").setInt(parcel, TETHERING_WIFI) }
        runCatching { cls.getField("localIPv4Address").set(parcel, null) }
        runCatching { cls.getField("staticClientAddress").set(parcel, null) }
        runCatching { cls.getField("exemptFromEntitlementCheck").setBoolean(parcel, true) }
        runCatching { cls.getField("showProvisioningUi").setBoolean(parcel, false) }
        runCatching { cls.getField("connectivityScope").setInt(parcel, CONNECTIVITY_SCOPE_GLOBAL) }
        return parcel
    }

    private fun invokeStartTethering(connector: Any): Int {
        return runCatching {
            val req = buildTetheringRequestParcel()
            val latch = CountDownLatch(1)
            val code = AtomicInteger(-1)
            val listener = TetherResultListener(latch, code)
            val methods = connector.javaClass.methods.filter { it.name == "startTethering" }
            val m4 = methods.firstOrNull { it.parameterTypes.size == 4 }
            val m3 = methods.firstOrNull { it.parameterTypes.size == 3 }
            when {
                m4 != null -> m4.invoke(connector, req, "android", null, listener)
                m3 != null -> m3.invoke(connector, req, "android", listener)
                else -> return -2
            }
            latch.await(4_500L, TimeUnit.MILLISECONDS)
            code.get()
        }.getOrDefault(-3)
    }

    private fun invokeTetherIface(connector: Any, iface: String): Int {
        return runCatching {
            val latch = CountDownLatch(1)
            val code = AtomicInteger(-1)
            val listener = TetherResultListener(latch, code)
            val methods = connector.javaClass.methods.filter { it.name == "tether" }
            val m4 = methods.firstOrNull { it.parameterTypes.size == 4 }
            val m3 = methods.firstOrNull { it.parameterTypes.size == 3 }
            when {
                m4 != null -> m4.invoke(connector, iface, "android", null, listener)
                m3 != null -> m3.invoke(connector, iface, "android", listener)
                else -> return -2
            }
            latch.await(3_000L, TimeUnit.MILLISECONDS)
            code.get()
        }.getOrDefault(-3)
    }

    private fun invokeStopTethering(connector: Any): Int {
        return runCatching {
            val latch = CountDownLatch(1)
            val code = AtomicInteger(-1)
            val listener = TetherResultListener(latch, code)
            val methods = connector.javaClass.methods.filter { it.name == "stopTethering" }
            val m4 = methods.firstOrNull { it.parameterTypes.size == 4 }
            val m3 = methods.firstOrNull { it.parameterTypes.size == 3 }
            when {
                m4 != null -> m4.invoke(connector, TETHERING_WIFI, "android", null, listener)
                m3 != null -> m3.invoke(connector, TETHERING_WIFI, "android", listener)
                else -> return -2
            }
            latch.await(2_500L, TimeUnit.MILLISECONDS)
            code.get()
        }.getOrDefault(-3)
    }

    private fun readSystemSoftApConfig(wifiMgr: Any): ParsedSoftApCfg? {
        val rawCfg = runCatching {
            wifiMgr.javaClass.getMethod("getSoftApConfiguration").invoke(wifiMgr)
        }.recoverCatching {
            wifiMgr.javaClass.getMethod("getSoftApConfiguration", String::class.java).invoke(wifiMgr, "android")
        }.recoverCatching {
            wifiMgr.javaClass.getMethod("getSoftApConfiguration", String::class.java, String::class.java)
                .invoke(wifiMgr, "android", null)
        }.getOrNull() ?: return null

        val ssid = runCatching { (rawCfg.javaClass.getMethod("getSsid").invoke(rawCfg) as? String).orEmpty() }
            .getOrDefault("")
            .trim()
            .removeSurrounding("\"")
        val pass = runCatching { (rawCfg.javaClass.getMethod("getPassphrase").invoke(rawCfg) as? String).orEmpty() }
            .getOrDefault("")
        val band = runCatching { (rawCfg.javaClass.getMethod("getBand").invoke(rawCfg) as? Int) ?: 0 }.getOrDefault(0)
        val ch = runCatching { (rawCfg.javaClass.getMethod("getChannel").invoke(rawCfg) as? Int) ?: 0 }.getOrDefault(0)
        val sec = runCatching { (rawCfg.javaClass.getMethod("getSecurityType").invoke(rawCfg) as? Int) ?: 0 }.getOrDefault(0)
        val autoShutdown = runCatching {
            (rawCfg.javaClass.getMethod("isAutoShutdownEnabled").invoke(rawCfg) as? Boolean) ?: true
        }.getOrDefault(true)
        return ParsedSoftApCfg(
            ssid = ssid,
            passphrase = pass,
            band = band,
            channel = ch,
            securityType = sec,
            autoShutdownEnabled = autoShutdown,
        )
    }

    private fun writeSystemSoftApConfig(wifiMgr: Any, cfg: Any): Boolean {
        val cfgCls = Class.forName("android.net.wifi.SoftApConfiguration")
        return runCatching {
            (wifiMgr.javaClass.getMethod("setSoftApConfiguration", cfgCls, String::class.java)
                .invoke(wifiMgr, cfg, "android") as? Boolean) == true
        }.recoverCatching {
            (wifiMgr.javaClass.getMethod("setSoftApConfiguration", cfgCls)
                .invoke(wifiMgr, cfg) as? Boolean) == true
        }.getOrDefault(false)
    }

    private fun stopTetheringAndAp(wifiMgr: Any, tetheringConnector: Any?, maxWaitMs: Long) {
        if (tetheringConnector != null && queryApState(wifiMgr) != WIFI_AP_STATE_DISABLED) {
            runCatching { invokeStopTethering(tetheringConnector) }
        }
        stopAndWaitDisabled(wifiMgr, maxWaitMs)
    }

    private fun waitApEnabled(wifiMgr: Any, maxWaitMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            if (queryApState(wifiMgr) == WIFI_AP_STATE_ENABLED) return true
            Thread.sleep(150)
        }
        return queryApState(wifiMgr) == WIFI_AP_STATE_ENABLED
    }

    private fun waitEnabledAndOptionalIpv4(
        wifiMgr: Any,
        maxWaitMs: Long,
        requireIpv4Ms: Long,
    ): Pair<Boolean, String?> {
        val start = System.currentTimeMillis()
        val deadline = start + maxWaitMs
        var enabled = false
        while (System.currentTimeMillis() < deadline) {
            if (queryApState(wifiMgr) == WIFI_AP_STATE_ENABLED) {
                enabled = true
                val ipv4 = readInterfaceIpv4("wlan1")
                if (ipv4 != null) return true to ipv4
                if (System.currentTimeMillis() - start >= requireIpv4Ms) {
                    return true to null
                }
            }
            Thread.sleep(200)
        }
        return enabled to readInterfaceIpv4("wlan1")
    }

    private fun waitForWlan1Ipv4(maxWaitMs: Long): String? {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            readInterfaceIpv4("wlan1")?.let { return it }
            Thread.sleep(200)
        }
        return readInterfaceIpv4("wlan1")
    }

    private fun readInterfaceIpv4(ifaceName: String): String? {
        return runCatching {
            val nif = NetworkInterface.getByName(ifaceName) ?: return null
            if (!nif.isUp) return null
            val addrs = nif.inetAddresses
            while (addrs.hasMoreElements()) {
                val a = addrs.nextElement()
                if (a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress) {
                    return a.hostAddress
                }
            }
            null
        }.getOrNull()
    }

    private fun invokeStart(wifiMgr: Any, startMethod: java.lang.reflect.Method, cfg: Any): Boolean {
        return runCatching { (startMethod.invoke(wifiMgr, cfg) as? Boolean) == true }.getOrDefault(false)
    }

    private fun queryApState(wifiMgr: Any): Int {
        return runCatching {
            (wifiMgr.javaClass.getMethod("getWifiApEnabledState").invoke(wifiMgr) as? Int) ?: -1
        }.getOrDefault(-1)
    }

    private fun stopAndWaitDisabled(wifiMgr: Any, maxWaitMs: Long) {
        val cur = queryApState(wifiMgr)
        if (cur != WIFI_AP_STATE_DISABLED) {
            runCatching { wifiMgr.javaClass.getMethod("stopSoftAp").invoke(wifiMgr) }
            waitDisabled(wifiMgr, maxWaitMs)
            Thread.sleep(250)
        }
    }

    private fun waitDisabled(wifiMgr: Any, maxWaitMs: Long) {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            if (queryApState(wifiMgr) == WIFI_AP_STATE_DISABLED) return
            Thread.sleep(150)
        }
    }

    private fun buildSoftApConfig(
        ssid: String,
        pass: String,
        channel: Int,
        exactChannel: Boolean,
        securityType: Int = SECURITY_TYPE_WPA2_PSK,
    ): Any {
        val builderCls = Class.forName("android.net.wifi.SoftApConfiguration\$Builder")
        val builder = builderCls.getDeclaredConstructor().newInstance()
        builderCls.getMethod("setSsid", String::class.java).invoke(builder, ssid)
        builderCls.getMethod("setPassphrase", String::class.java, Int::class.javaPrimitiveType)
            .invoke(builder, pass, securityType)
        if (exactChannel) {
            try {
                builderCls.getMethod("setChannel", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    .invoke(builder, channel, BAND_5GHZ)
            } catch (_: Throwable) {
                builderCls.getMethod("setBand", Int::class.javaPrimitiveType).invoke(builder, BAND_5GHZ)
            }
        } else {
            builderCls.getMethod("setBand", Int::class.javaPrimitiveType).invoke(builder, BAND_5GHZ)
        }
        runCatching {
            builderCls.getMethod("setHiddenSsid", Boolean::class.javaPrimitiveType).invoke(builder, false)
        }
        // 关闭 Android 11 默认 10 分钟无客户端自动关停（AutoShutdownEnabled=true），避免停车片刻后再次上车热点已死
        runCatching {
            builderCls.getMethod("setAutoShutdownEnabled", Boolean::class.javaPrimitiveType).invoke(builder, false)
        }
        runCatching {
            builderCls.getMethod("setShutdownTimeoutMillis", Long::class.javaPrimitiveType).invoke(builder, 0L)
        }
        return builderCls.getMethod("build").invoke(builder)!!
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun exemptHiddenApis() {
        runCatching {
            val vmRuntimeClass = Class.forName("dalvik.system.VMRuntime")
            val runtime = vmRuntimeClass.getDeclaredMethod("getRuntime").invoke(null)
            vmRuntimeClass.getDeclaredMethod("setHiddenApiExemptions", Array<String>::class.java)
                .invoke(runtime, arrayOf("L"))
        }
    }
}
