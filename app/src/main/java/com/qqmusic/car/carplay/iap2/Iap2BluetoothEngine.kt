package com.qqmusic.car.carplay.iap2

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.qqmusic.car.carplay.mfi.MfiCoprocessor
import com.qqmusic.car.carplay.shell.CarPlayShellHelper
import com.qqmusic.car.carplay.wifi.SoftApInfo
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class BondedPhone(
    val name: String,
    val address: String,
    val hasIap2Uuid: Boolean,
    val isAclConnected: Boolean = false,
)

enum class Iap2Stage(val label: String) {
    IDLE("未启动"),
    LISTENING("自动待命（等待 iPhone 靠近）"),
    CONNECTING("蓝牙 RFCOMM 建连中"),
    DETECT_SYN("iAP2 链路握手 (Detect/SYN)"),
    IDENTIFIED("身份声明已接受 (0x1D02)"),
    MFI_AUTHED("硬件 MFi 3.0 认证通过 (0xAA05)"),
    WIFI_HANDOFF_SENT("已下发 5GHz Wi-Fi 凭据 (0x4301)"),
    ERROR("连接异常（自动重试中）"),
}

/**
 * 蓝牙经典 RFCOMM + iAP2 无线 CarPlay 握手引擎（支持自动待命、上车 ACL 秒连与定时回连）。
 */
class Iap2BluetoothEngine(
    private val context: Context,
    private val pairingUuid: String,
    private val rtspPort: Int,
    private val wifiInfoProvider: () -> SoftApInfo?,
    private val log: (String) -> Unit,
    private val onStageChange: (Iap2Stage) -> Unit,
    private val onRemoteDeviceChanged: (mac: String, name: String) -> Unit = { _, _ -> },
    private val onPhoneNearby: () -> Unit = {},
    private val onBluetoothReady: () -> Unit = {},
) {
    companion object {
        val UUID_IAP2_DEV: UUID = UUID.fromString("00000000-deca-fade-deca-deafdecacafe")
        val UUID_IAP2_ACC: UUID = UUID.fromString("00000000-deca-fade-deca-deafdecacaff")

        /** Android Automotive BluetoothProfile.A2DP_SINK (隐藏常量值 11)。 */
        private const val PROFILE_A2DP_SINK = 11

        /** Android Automotive BluetoothProfile.HEADSET_CLIENT / HFP Client (隐藏常量值 16)。 */
        private const val PROFILE_HEADSET_CLIENT = 16

        /**
         * 规范化蓝牙 MAC 字符串（兼容 `AA:BB:CC:DD:EE:FF`、`AA-BB-CC-DD-EE-FF`、`aabbccddeeff`），
         * 非法格式返回 null。
         */
        fun normalizeBluetoothMac(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val hex = raw.trim().replace(":", "").replace("-", "").uppercase()
            if (hex.length != 12 || !hex.all { it in '0'..'9' || it in 'A'..'F' }) return null
            return (0 until 12 step 2).joinToString(":") { hex.substring(it, it + 2) }
        }
    }

    private val running = AtomicBoolean(false)
    private val workersStarted = AtomicBoolean(false)
    private val watcherActive = AtomicBoolean(false)
    private val workerGeneration = AtomicInteger(0)
    private val sessionActive = AtomicBoolean(false)
    /** Wi-Fi CarPlay 已在线时暂停主动 RFCOMM 重连空转，断连后立即恢复。 */
    private val carPlayWifiConnected = AtomicBoolean(false)
    private val workerLock = Any()
    private var serverSocket: BluetoothServerSocket? = null
    @Volatile
    private var activeSocket: BluetoothSocket? = null
    private var aclReceiver: BroadcastReceiver? = null
    private var btStateReceiver: BroadcastReceiver? = null
    @Volatile
    private var pinnedTargetMac: String? = null
    @Volatile
    private var targetMacForRetry: String? = null
    private val blockedMacUntilMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val wakeupLock = Object()

    private var txSeq = 0x8A
    private var rxAck = 0

    fun setCarPlayWifiConnected(connected: Boolean) {
        val prev = carPlayWifiConnected.getAndSet(connected)
        if (prev && !connected) {
            triggerImmediateRetry()
        }
    }

    /**
     * 响应无线 CarPlay 建连与 iPhone `disableBluetooth` 指令：
     * 仅断开当前已连 CarPlay 的 iPhone 在车机侧的经典蓝牙 HFP Client (16) 与 A2DP Sink (11) 音频链路，
     * 保留蓝牙配对绑定且不关闭蓝牙开关，避免来电/微信语音时车机蓝牙 HFP 与 CarPlay 抢占通话与麦克风通道。
     */
    @SuppressLint("MissingPermission")
    fun disconnectAudioProfilesForCarPlay(targetMac: String? = null) {
        if (!hasBluetoothPermission()) return
        val adapter = runCatching { BluetoothAdapter.getDefaultAdapter() }.getOrNull() ?: return
        if (!adapter.isEnabled) return

        val wantedMac = normalizeBluetoothMac(targetMac)
            ?: normalizeBluetoothMac(pinnedTargetMac)
            ?: normalizeBluetoothMac(targetMacForRetry)
        val bonded = runCatching { adapter.bondedDevices.orEmpty().toList() }.getOrDefault(emptyList())
        val targetDevice: BluetoothDevice? = when {
            wantedMac != null -> bonded.firstOrNull { it.address.equals(wantedMac, ignoreCase = true) }
                ?: runCatching { adapter.getRemoteDevice(wantedMac) }.getOrNull()
            else -> bonded.firstOrNull { dev ->
                val isIap2 = dev.uuids.orEmpty().any { UUID_IAP2_DEV == it.uuid }
                val connected = runCatching {
                    val m = BluetoothDevice::class.java.getMethod("isConnected")
                    (m.invoke(dev) as? Boolean) == true
                }.getOrDefault(false)
                isIap2 && connected
            }
        }
        if (targetDevice == null) {
            log("[iAP2] disableBluetooth 未找到需释放蓝牙音频的已连接 iPhone (target=${targetMac ?: "-"})")
            return
        }

        val profilesToDisconnect = listOf(
            PROFILE_HEADSET_CLIENT to "HFP-Client",
            PROFILE_A2DP_SINK to "A2DP-Sink",
        )
        for ((profileId, profileName) in profilesToDisconnect) {
            runCatching {
                adapter.getProfileProxy(
                    context.applicationContext,
                    object : BluetoothProfile.ServiceListener {
                        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                            try {
                                val connectedDevices = runCatching { proxy.connectedDevices }.getOrDefault(emptyList())
                                val matched = connectedDevices.firstOrNull {
                                    it.address.equals(targetDevice.address, ignoreCase = true)
                                }
                                if (matched != null) {
                                    val disconnectMethod = proxy.javaClass.methods.firstOrNull { m ->
                                        m.name == "disconnect" &&
                                            m.parameterTypes.size == 1 &&
                                            m.parameterTypes[0] == BluetoothDevice::class.java
                                    }
                                    val ok = disconnectMethod?.let { m ->
                                        runCatching { m.invoke(proxy, matched) as? Boolean ?: true }.getOrDefault(false)
                                    } ?: false
                                    log(
                                        "[iAP2] ✅ 已请求断开 CarPlay 设备经典蓝牙 $profileName " +
                                            "(${matched.name ?: matched.address}, ok=$ok，保留配对)",
                                    )
                                }
                            } catch (t: Throwable) {
                                log("[iAP2] 断开经典蓝牙 $profileName 异常: ${t.message}")
                            } finally {
                                runCatching { adapter.closeProfileProxy(profile, proxy) }
                            }
                        }

                        override fun onServiceDisconnected(profile: Int) = Unit
                    },
                    profileId,
                )
            }
        }
    }

    fun hasBluetoothPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun listBondedDevices(): List<BondedPhone> {
        if (!hasBluetoothPermission()) return emptyList()
        return runCatching {
            val adapter = BluetoothAdapter.getDefaultAdapter() ?: return emptyList()
            if (!adapter.isEnabled) return emptyList()
            adapter.bondedDevices.orEmpty().map { d ->
                val hasIap2 = d.uuids.orEmpty().any { UUID_IAP2_DEV == it.uuid }
                val aclConnected = runCatching {
                    val m = BluetoothDevice::class.java.getMethod("isConnected")
                    (m.invoke(d) as? Boolean) == true
                }.getOrDefault(false)
                BondedPhone(
                    name = d.name ?: d.address,
                    address = d.address,
                    hasIap2Uuid = hasIap2,
                    isAclConnected = aclConnected,
                )
            }.sortedWith(
                compareByDescending<BondedPhone> { it.isAclConnected }
                    .thenByDescending { it.hasIap2Uuid }
                    .thenBy { it.name.lowercase() },
            )
        }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    fun isBluetoothOn(): Boolean {
        if (!hasBluetoothPermission()) return false
        return runCatching { BluetoothAdapter.getDefaultAdapter()?.isEnabled == true }.getOrDefault(false)
    }

    /** 判断蓝牙守候是否已处于健康运行态（引擎在线 + 蓝牙开启 + RFCOMM 监听/回连线程均已拉起）。 */
    fun isHealthyRunning(): Boolean = running.get() && workersStarted.get() && isBluetoothOn()

    @SuppressLint("MissingPermission")
    fun localBtAddress(): String {
        if (hasBluetoothPermission()) {
            val adapter = BluetoothAdapter.getDefaultAdapter()
            val addr = runCatching { adapter?.address }.getOrNull()
            if (!addr.isNullOrBlank() && addr != "02:00:00:00:00:00") return addr
        }
        val res = CarPlayShellHelper.runAsRoot(
            context,
            "grep -m1 '^Address = ' /data/misc/bluedroid/bt_config.conf | awk '{print \$3}'",
            timeoutSec = 3,
        )
        return res.stdout.trim().takeIf { it.length == 17 } ?: "02:00:00:00:00:02"
    }

    @SuppressLint("MissingPermission")
    fun localBtName(): String {
        if (!hasBluetoothPermission()) return "领克 08"
        return runCatching { BluetoothAdapter.getDefaultAdapter()?.name }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "领克 08"
    }

    fun triggerImmediateRetry() {
        blockedMacUntilMs.clear()
        if (running.get() && !workersStarted.get() && isBluetoothOn()) {
            Thread({ ensureBluetoothWorkersRunning(reason = "手动触发重连") }, "iap2-bt-recover").start()
            return
        }
        synchronized(wakeupLock) { wakeupLock.notifyAll() }
    }

    fun clearBlockedDevices() {
        blockedMacUntilMs.clear()
    }

    /**
     * 在保持蓝牙服务运行的前提下切换至另一台已配对 iPhone：
     * 立即断开旧 RFCOMM 会话、将旧 MAC 加入短时防回抢冷却、解除新 MAC 冷却并立即发起新连接。
     */
    fun switchTargetDevice(
        newTargetMac: String,
        cooldownOldMac: String?,
        cooldownMs: Long = 25_000L,
    ) {
        val normNew = newTargetMac.uppercase()
        blockedMacUntilMs.remove(normNew)
        if (!cooldownOldMac.isNullOrBlank() && !cooldownOldMac.equals(newTargetMac, ignoreCase = true) && cooldownMs > 0L) {
            blockedMacUntilMs[cooldownOldMac.uppercase()] = System.currentTimeMillis() + cooldownMs
            log("[BT] 已将旧设备 $cooldownOldMac 加入 ${cooldownMs / 1000}s 冷却，准备连接 $newTargetMac")
        }
        pinnedTargetMac = newTargetMac
        targetMacForRetry = newTargetMac
        runCatching { activeSocket?.close() }
        activeSocket = null
        sessionActive.set(false)
        if (running.get() && !workersStarted.get() && isBluetoothOn()) {
            Thread({ ensureBluetoothWorkersRunning(reason = "切换设备唤醒蓝牙守候") }, "iap2-bt-switch").start()
        } else {
            synchronized(wakeupLock) { wakeupLock.notifyAll() }
        }
    }

    private fun isMacBlocked(mac: String?): Boolean {
        if (mac.isNullOrBlank()) return false
        val key = mac.uppercase()
        val until = blockedMacUntilMs[key] ?: return false
        if (System.currentTimeMillis() < until) return true
        blockedMacUntilMs.remove(key)
        return false
    }

    @SuppressLint("MissingPermission")
    fun start(targetMac: String?) {
        stop()
        if (!hasBluetoothPermission()) {
            log("[BT] ❌ 缺少 BLUETOOTH_CONNECT 权限，请授权蓝牙权限")
            onStageChange(Iap2Stage.ERROR)
            return
        }
        pinnedTargetMac = targetMac?.takeIf { it.isNotBlank() }
        targetMacForRetry = pinnedTargetMac
        running.set(true)
        onStageChange(Iap2Stage.LISTENING)
        registerBtStateReceiver()

        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null || !adapter.isEnabled) {
            log("[BT] ⏳ 车机蓝牙尚未就绪，已进入等待蓝牙开启自动守候模式（就绪后自动拉起 iAP2 监听）")
            startBluetoothReadyWatcher()
            return
        }

        ensureBluetoothWorkersRunning(reason = "启动守候")
    }

    @SuppressLint("MissingPermission")
    private fun ensureBluetoothWorkersRunning(reason: String) {
        val gen: Int
        val adapter: BluetoothAdapter
        synchronized(workerLock) {
            if (!running.get() || workersStarted.get()) return
            val bt = BluetoothAdapter.getDefaultAdapter()
            if (bt == null || !bt.isEnabled) return
            adapter = bt

            val resolvedTarget = pinnedTargetMac
                ?: targetMacForRetry?.takeIf { it.isNotBlank() }
                ?: listBondedDevices().firstOrNull { it.hasIap2Uuid }?.address
                ?: listBondedDevices().firstOrNull()?.address
            targetMacForRetry = resolvedTarget

            workersStarted.set(true)
            gen = workerGeneration.incrementAndGet()
            onStageChange(Iap2Stage.LISTENING)
            registerAclReceiver()
        }

        log("[BT] ✅ 蓝牙守候引擎已激活 ($reason, gen=$gen, target=${targetMacForRetry ?: "自动匹配"})")
        runCatching { onBluetoothReady() }

        // 1. Passive SDP server (`..caff`)
        Thread({
            try {
                val srv = adapter.listenUsingRfcommWithServiceRecord("LynkCarPlay_iAP2", UUID_IAP2_ACC)
                synchronized(workerLock) {
                    if (!running.get() || workerGeneration.get() != gen) {
                        runCatching { srv.close() }
                        return@Thread
                    }
                    serverSocket = srv
                }
                log("[BT] 已注册 iAP2 Accessory SDP (..caff)，自动待命中")
                while (running.get() && workerGeneration.get() == gen) {
                    val accepted = srv.accept()
                    if (!running.get() || workerGeneration.get() != gen) {
                        runCatching { accepted.close() }
                        break
                    }
                    val remoteName = runCatching { accepted.remoteDevice?.name }.getOrNull().orEmpty()
                    val remoteAddr = runCatching { accepted.remoteDevice?.address }.getOrNull().orEmpty()
                    if (isMacBlocked(remoteAddr)) {
                        log("[BT] 忽略冷却中旧设备被动 RFCOMM 连入: $remoteName ($remoteAddr)")
                        runCatching { accepted.close() }
                        continue
                    }
                    log("[BT] 收到 iPhone 主动连入 RFCOMM: $remoteName ($remoteAddr)")
                    if (remoteAddr.isNotBlank() || remoteName.isNotBlank()) {
                        onRemoteDeviceChanged(remoteAddr, remoteName.ifBlank { remoteAddr })
                    }
                    runCatching { onPhoneNearby() }
                    if (sessionActive.compareAndSet(false, true)) {
                        runSession(accepted, initiateDetect = true)
                    } else {
                        runCatching { accepted.close() }
                    }
                }
            } catch (t: Throwable) {
                if (running.get() && workerGeneration.get() == gen) {
                    log("[BT] 被动监听结束: ${t.message}")
                    if (!isBluetoothOn()) {
                        pauseBluetoothWorkersForBtOff()
                    }
                }
            }
        }, "iap2-bt-server-$gen").start()

        // 2. Active auto-connect loop (always started so switching targetMac works immediately)
        Thread({
            var attempt = 0
            var lastTriedMac: String? = null
            while (running.get() && workerGeneration.get() == gen) {
                if (!isBluetoothOn()) {
                    pauseBluetoothWorkersForBtOff()
                    break
                }
                if (carPlayWifiConnected.get()) {
                    attempt = 0
                    waitWakeup(10_000L)
                    continue
                }
                val mac = targetMacForRetry ?: run {
                    // 刚冷启蓝牙时 bondedDevices 可能延迟几百毫秒才完整加载，空时动态补查一次
                    val bonded = listBondedDevices()
                    val discovered = pinnedTargetMac
                        ?: bonded.firstOrNull { it.hasIap2Uuid }?.address
                        ?: bonded.firstOrNull()?.address
                    if (!discovered.isNullOrBlank()) {
                        targetMacForRetry = discovered
                    }
                    discovered
                }
                if (mac.isNullOrBlank() || sessionActive.get() || isMacBlocked(mac)) {
                    waitWakeup(5000L)
                    continue
                }
                if (!mac.equals(lastTriedMac, ignoreCase = true)) {
                    attempt = 0
                    lastTriedMac = mac
                }
                attempt++
                try {
                    val dev: BluetoothDevice = adapter.getRemoteDevice(mac)
                    val devName = runCatching { dev.name }.getOrNull().orEmpty().ifBlank { mac }
                    if (attempt == 1) {
                        onStageChange(Iap2Stage.CONNECTING)
                        log("[BT] 正在主动连接 $devName ($mac) iAP2 RFCOMM (..cafe) ...")
                    }
                    runCatching { adapter.cancelDiscovery() }
                    val sock = dev.createRfcommSocketToServiceRecord(UUID_IAP2_DEV)
                    sock.connect()
                    if (!running.get() || workerGeneration.get() != gen || !mac.equals(targetMacForRetry, ignoreCase = true)) {
                        runCatching { sock.close() }
                        continue
                    }
                    if (sessionActive.compareAndSet(false, true)) {
                        onRemoteDeviceChanged(mac, devName)
                        log("[BT] ✅ RFCOMM 连接已建立！(第 $attempt 次尝试, 设备=$devName)")
                        runCatching { onPhoneNearby() }
                        runSession(sock, initiateDetect = true)
                        attempt = 0
                    } else {
                        runCatching { sock.close() }
                    }
                } catch (t: Throwable) {
                    if (!running.get() || workerGeneration.get() != gen) break
                    if (!isBluetoothOn()) {
                        pauseBluetoothWorkersForBtOff()
                        break
                    }
                    if (attempt <= 2 || attempt % 5 == 0) {
                        log("[BT] 暂未搜到 iPhone (第 $attempt 次: ${t.message})，后台静默守候中")
                    }
                    onStageChange(Iap2Stage.LISTENING)
                    // 指数退避（6s -> 15s -> 30s -> 60s），ACL 连接广播或手动重连可立即唤醒
                    val backoffMs = when {
                        attempt <= 2 -> 6_000L
                        attempt <= 5 -> 15_000L
                        attempt <= 10 -> 30_000L
                        else -> 60_000L
                    }
                    waitWakeup(backoffMs)
                }
            }
        }, "iap2-bt-autoconnect-$gen").start()
    }

    /**
     * 轻量轮询守候：防止车机冷启动/STR 唤醒时 `ACTION_STATE_CHANGED` 广播漏发或早于注册，
     * 一旦蓝牙变为开启态即自动拉起 RFCOMM / ACL 守候线程并退出本轮询。
     */
    private fun startBluetoothReadyWatcher() {
        if (!watcherActive.compareAndSet(false, true)) return
        Thread({
            try {
                while (running.get() && !workersStarted.get()) {
                    if (isBluetoothOn()) {
                        ensureBluetoothWorkersRunning(reason = "检测到车机蓝牙已开启")
                        return@Thread
                    }
                    waitWakeup(3_000L)
                }
            } finally {
                watcherActive.set(false)
            }
        }, "iap2-bt-wait-on").start()
    }

    private fun pauseBluetoothWorkersForBtOff() {
        val shouldWatch: Boolean
        synchronized(workerLock) {
            if (!workersStarted.getAndSet(false)) return
            workerGeneration.incrementAndGet()
            sessionActive.set(false)
            unregisterAclReceiver()
            runCatching { activeSocket?.close() }
            activeSocket = null
            runCatching { serverSocket?.close() }
            serverSocket = null
            shouldWatch = running.get()
        }
        synchronized(wakeupLock) { wakeupLock.notifyAll() }
        if (shouldWatch) {
            onStageChange(Iap2Stage.LISTENING)
            log("[BT] 车机蓝牙已暂停，保留状态监听待蓝牙重新开启后自动恢复守候")
            startBluetoothReadyWatcher()
        }
    }

    fun stop() {
        running.set(false)
        synchronized(workerLock) {
            workersStarted.set(false)
            workerGeneration.incrementAndGet()
            sessionActive.set(false)
            unregisterBtStateReceiver()
            unregisterAclReceiver()
            runCatching { activeSocket?.close() }
            activeSocket = null
            runCatching { serverSocket?.close() }
            serverSocket = null
        }
        synchronized(wakeupLock) { wakeupLock.notifyAll() }
        onStageChange(Iap2Stage.IDLE)
    }

    private fun registerBtStateReceiver() {
        unregisterBtStateReceiver()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (!running.get()) return
                when (state) {
                    BluetoothAdapter.STATE_ON -> {
                        log("[BT] 收到蓝牙状态广播 STATE_ON -> 自动拉起 iAP2 无线守候")
                        Thread({ ensureBluetoothWorkersRunning(reason = "蓝牙状态广播 STATE_ON") }, "iap2-bt-on").start()
                    }
                    BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                        Thread({ pauseBluetoothWorkersForBtOff() }, "iap2-bt-off").start()
                    }
                }
            }
        }
        btStateReceiver = receiver
        runCatching {
            val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
        }
    }

    private fun unregisterBtStateReceiver() {
        val r = btStateReceiver ?: return
        btStateReceiver = null
        runCatching { context.unregisterReceiver(r) }
    }

    @SuppressLint("MissingPermission")
    private fun registerAclReceiver() {
        unregisterAclReceiver()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
                val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                } ?: return
                val mac = dev.address ?: return
                if (isMacBlocked(mac)) return
                val name = runCatching { dev.name }.getOrNull().orEmpty().ifBlank { mac }
                log("[BT] 检测到经典蓝牙 ACL 连入: $name ($mac) -> 立即触发 iAP2 握手！")
                val pinned = pinnedTargetMac
                val matchesTarget = pinned.isNullOrBlank() || mac.equals(pinned, ignoreCase = true)
                if (matchesTarget && !sessionActive.get()) {
                    targetMacForRetry = mac
                    onRemoteDeviceChanged(mac, name)
                    runCatching { onPhoneNearby() }
                    synchronized(wakeupLock) { wakeupLock.notifyAll() }
                }
            }
        }
        aclReceiver = receiver
        runCatching {
            val filter = IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
        }
    }

    private fun unregisterAclReceiver() {
        val r = aclReceiver ?: return
        aclReceiver = null
        runCatching { context.unregisterReceiver(r) }
    }

    private fun waitWakeup(ms: Long) {
        synchronized(wakeupLock) {
            runCatching { wakeupLock.wait(ms) }
        }
    }

    private fun runSession(sock: BluetoothSocket, initiateDetect: Boolean) {
        activeSocket = sock
        txSeq = 0x8A
        rxAck = 0
        try {
            val input = sock.inputStream
            val output = sock.outputStream

            onStageChange(Iap2Stage.DETECT_SYN)
            if (initiateDetect) {
                log("[iAP2] TX Detect Magic (FF 55 02 00 EE 10)")
                output.write(Iap2Codec.DETECT_MAGIC)
                output.flush()
            }

            val buf = ByteArray(4096)
            val stream = ByteArrayOutputStream()
            var detectDone = false
            var synSent = false

            while (running.get() && sock.isConnected) {
                val n = input.read(buf)
                if (n <= 0) break
                stream.write(buf, 0, n)
                var data = stream.toByteArray()

                if (!detectDone) {
                    val idx = indexOfSubarray(data, Iap2Codec.DETECT_MAGIC)
                    if (idx >= 0) {
                        log("[iAP2] RX Detect Magic OK")
                        detectDone = true
                        data = data.copyOfRange(idx + Iap2Codec.DETECT_MAGIC.size, data.size)
                        stream.reset()
                        stream.write(data)
                        if (!synSent) {
                            val syn = Iap2Codec.encodeSynPacket(txSeq)
                            log("[iAP2] TX Link SYN (seq=$txSeq, len=${syn.size}, sess1=Control/v2)")
                            output.write(syn)
                            output.flush()
                            synSent = true
                        }
                    } else if (data.size > 64) {
                        data = data.copyOfRange(data.size - 16, data.size)
                        stream.reset()
                        stream.write(data)
                    }
                }

                while (detectDone) {
                    val cur = stream.toByteArray()
                    val syncIdx = indexOfSync(cur)
                    if (syncIdx < 0) {
                        if (cur.size > 2) {
                            stream.reset()
                            stream.write(cur, cur.size - 1, 1)
                        }
                        break
                    }
                    if (syncIdx > 0) {
                        val trimmed = cur.copyOfRange(syncIdx, cur.size)
                        stream.reset()
                        stream.write(trimmed)
                        continue
                    }
                    if (cur.size < 9) break
                    val pktLen = ((cur[2].toInt() and 0xFF) shl 8) or (cur[3].toInt() and 0xFF)
                    if (pktLen < 9 || pktLen > 8192) {
                        stream.reset()
                        stream.write(cur, 2, cur.size - 2)
                        continue
                    }
                    if (cur.size < pktLen) break

                    val rawPkt = cur.copyOfRange(0, pktLen)
                    val remaining = cur.copyOfRange(pktLen, cur.size)
                    stream.reset()
                    if (remaining.isNotEmpty()) stream.write(remaining)

                    val pkt = Iap2Codec.decodeLinkPacket(rawPkt)
                    if (pkt == null) {
                        log("[iAP2] 丢弃校验失败帧 len=$pktLen")
                        continue
                    }
                    handleLinkPacket(pkt, output)
                }
            }
        } catch (t: Throwable) {
            if (running.get()) {
                log("[iAP2] 蓝牙会话断开: ${t.message}")
            }
        } finally {
            runCatching { sock.close() }
            if (activeSocket === sock) {
                activeSocket = null
                sessionActive.set(false)
            }
        }
    }

    private fun handleLinkPacket(pkt: Iap2Codec.LinkPacket, output: OutputStream) {
        if (pkt.isSyn && pkt.isAck) {
            rxAck = pkt.seq
            log("[iAP2] RX Link SYN+ACK (peerSeq=${pkt.seq}) -> TX ACK")
            sendAck(output)
            return
        }
        if (pkt.isRst) {
            log("[iAP2] RX Link RST")
            return
        }
        if (pkt.payload.isEmpty()) return

        rxAck = pkt.seq
        sendAck(output)

        val msgs = Iap2Codec.decodeControlMessages(pkt.payload)
        for (msg in msgs) {
            log("[iAP2] RX ${Iap2Codec.msgName(msg.messageId)} params=${msg.params.size}")
            handleControlMessage(msg, output)
        }
    }

    private fun handleControlMessage(msg: Iap2Codec.ControlMessage, output: OutputStream) {
        when (msg.messageId) {
            Iap2Codec.MSG_START_IDENTIFICATION -> {
                val btMac = localBtAddress()
                val name = localBtName()
                val ident = Iap2Codec.buildIdentificationInformation(
                    accessoryName = name,
                    btMacBytes = Iap2Codec.parseMacBytes(btMac),
                )
                log("[iAP2] TX IdentificationInformation (0x1D01) name=$name mac=$btMac len=${ident.size}B")
                sendControlPayload(output, ident)
            }

            Iap2Codec.MSG_IDENTIFICATION_ACCEPTED -> {
                log("[iAP2] ✅ 身份声明已通过 (0x1D02)！")
                onStageChange(Iap2Stage.IDENTIFIED)
            }

            Iap2Codec.MSG_IDENTIFICATION_REJECTED -> {
                log("[iAP2] ❌ 身份声明被拒绝 (0x1D03)，params=${msg.params.map { "0x${it.id.toString(16)}" }}")
                onStageChange(Iap2Stage.ERROR)
            }

            Iap2Codec.MSG_REQ_AUTH_CERT -> {
                val wantsSerial = msg.params.any { it.id == 0x0000 }
                if (wantsSerial) {
                    val serial = MfiCoprocessor.readCertSerial()
                    if (serial == null) {
                        log("[MFi] ❌ 读取硬件证书序列号失败")
                        onStageChange(Iap2Stage.ERROR)
                        return
                    }
                    val resp = Iap2Codec.encodeControlMessage(
                        Iap2Codec.MSG_AUTH_CERT_SERIAL,
                        Iap2Codec.encodeTlv(0x0000, serial),
                    )
                    log("[MFi] TX AuthCertSerial (0xAA06, ${serial.size}B)")
                    sendControlPayload(output, resp)
                } else {
                    val cert = MfiCoprocessor.readCertificate()
                    if (cert == null) {
                        log("[MFi] ❌ 读取硬件证书失败")
                        onStageChange(Iap2Stage.ERROR)
                        return
                    }
                    val resp = Iap2Codec.encodeControlMessage(
                        Iap2Codec.MSG_AUTH_CERT,
                        Iap2Codec.encodeTlv(0x0000, cert),
                    )
                    log("[MFi] TX AuthCert (0xAA01, ${cert.size}B)")
                    sendControlPayload(output, resp)
                }
            }

            Iap2Codec.MSG_REQ_AUTH_CHALLENGE -> {
                val challenge = msg.params.firstOrNull { it.id == 0x0000 }?.value ?: return
                val t0 = System.currentTimeMillis()
                val sig = MfiCoprocessor.signChallenge(challenge)
                val elapsed = System.currentTimeMillis() - t0
                if (sig == null) {
                    log("[MFi] ❌ CP 3.0 硬件签名失败")
                    onStageChange(Iap2Stage.ERROR)
                    return
                }
                val resp = Iap2Codec.encodeControlMessage(
                    Iap2Codec.MSG_AUTH_CHALLENGE_RESPONSE,
                    Iap2Codec.encodeTlv(0x0000, sig),
                )
                log("[MFi] TX AuthChallengeResponse (0xAA03, ${sig.size}B, ${elapsed}ms)")
                sendControlPayload(output, resp)
            }

            Iap2Codec.MSG_AUTH_SUCCEEDED -> {
                log("[MFi] ✅ 硬件 MFi 3.0 认证通过 (0xAA05)！")
                onStageChange(Iap2Stage.MFI_AUTHED)
            }

            Iap2Codec.MSG_AUTH_FAILED -> {
                log("[MFi] ❌ 认证失败 (0xAA04)")
                onStageChange(Iap2Stage.ERROR)
            }

            Iap2Codec.MSG_CARPLAY_WIFI_REQUEST -> {
                val wifi = wifiInfoProvider()
                if (wifi == null || wifi.ipv6LinkLocal.isNullOrBlank()) {
                    log("[iAP2] ❌ 收到 0x4300，但 5GHz wlan1 尚未就绪")
                    onStageChange(Iap2Stage.ERROR)
                    return
                }
                val resp = Iap2Codec.buildCarPlayWifiResponse(
                    ssid = wifi.ssid,
                    passphrase = wifi.passphrase,
                    channel = wifi.channel,
                    ipv6LinkLocal = wifi.ipv6LinkLocal,
                    securityType = 0x03,
                    rtspPort = rtspPort,
                    bssidLowercase = wifi.bssid,
                    pairingUuid = pairingUuid,
                    srcvers = "475.8.2",
                )
                log("[iAP2] >>> TX CarPlayWiFiResponse (0x4301): ssid=${wifi.ssid} ch=${wifi.channel} ipv6=${wifi.ipv6LinkLocal} port=$rtspPort <<<")
                sendControlPayload(output, resp)
                onStageChange(Iap2Stage.WIFI_HANDOFF_SENT)
            }
        }
    }

    private fun sendAck(output: OutputStream) {
        output.write(Iap2Codec.encodeAckPacket(seq = txSeq, ack = rxAck))
        output.flush()
    }

    private fun sendControlPayload(output: OutputStream, controlPayload: ByteArray) {
        txSeq = (txSeq + 1) and 0xFF
        val pkt = Iap2Codec.encodeLinkPacket(
            control = Iap2Codec.CTRL_ACK,
            seq = txSeq,
            ack = rxAck,
            sessionId = 1,
            payload = controlPayload,
        )
        output.write(pkt)
        output.flush()
    }

    private fun indexOfSubarray(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun indexOfSync(buf: ByteArray): Int {
        for (i in 0 until buf.size - 1) {
            if ((buf[i].toInt() and 0xFF) == 0xFF && (buf[i + 1].toInt() and 0xFF) == 0x5A) return i
        }
        return -1
    }
}
