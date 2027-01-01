package com.qqmusic.car.carplay.navi

import android.annotation.SuppressLint
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.Process
import com.qqmusic.car.navi.RootMapIpcContract
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.system.exitProcess

/**
 * 领克 08（Android 11 / API 30）AR-HUD & 液晶仪表 VHAL 导航桥接独立守护进程：
 * - 以 `UID 1000 (system)` 运行于 `app_process64`，通过 `ServiceManager.getService("car_service")`
 *   直连 `android.car.ICar` → `ICarProperty`（不走 `Context.bindService`，避免独立 `app_process` 被 AMS 拒绝）
 *   写入 `VENDOR_NAVI_TBT_INFO` / `VENDOR_NAVI_ETA_INFO` / `VENDOR_NAVI_LANE_INFO`；
 * - 完全不注册 `TaskOrganizer`、不干预任何窗口或地图任务栈，在「自带地图」与「内嵌无线 CarPlay」任意模式下均独立可靠运行；
 * - 内置 `linkToDeath` + `ShutdownHook` 自动清屏保护：若已向 HUD 推送过导航，客户端意外退出时自动下发 `naviStatus=0`
 *   清空 AR-HUD 与仪表残影，绝不干扰原生车机导航。
 */
object LynkHudBridgeHostMain {
    private val released = AtomicBoolean(false)
    private val hasActiveHudPush = AtomicBoolean(false)
    private val hasActiveClusterShare = AtomicBoolean(false)

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null

    @Volatile
    private var vhalWriterRef: CarVhalNaviWriter? = null

    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size < 3) {
            System.err.println("LynkHudBridgeHostMain: missing args <authority> <token> <userId>")
            exitProcess(2)
        }
        val authority = args[0]
        val token = args[1]
        val userId = args[2].toIntOrNull() ?: 0

        Runtime.getRuntime().addShutdownHook(
            Thread {
                clearAndShutdownSafe("shutdown_hook")
            },
        )

        try {
            exemptHiddenApis()
            if (Looper.getMainLooper() == null) {
                @Suppress("DEPRECATION")
                Looper.prepareMainLooper()
            }

            val wt = HandlerThread("LynkHudVhalWorker").apply { start() }
            workerThread = wt
            workerHandler = Handler(wt.looper)

            val writer = CarVhalNaviWriter()
            vhalWriterRef = writer
            runOnWorkerSync(timeoutMs = 8_000L) {
                writer.init()
            }

            val hostBinder = HostBinderImpl(writer)
            val reqBundle = Bundle().apply {
                putBinder(RootMapIpcContract.EXTRA_HOST_BINDER, hostBinder)
            }
            val resp = callProviderExternal(
                authority = authority,
                userId = userId,
                method = RootMapIpcContract.METHOD_REGISTER,
                arg = token,
                extras = reqBundle,
            )
            val aliveBinder = resp?.getBinder(RootMapIpcContract.EXTRA_CLIENT_ALIVE_BINDER)
            if (aliveBinder == null) {
                System.err.println("LynkHudBridgeHostMain: client handshake rejected or returned null")
                cleanupAndExit(3)
                return
            }
            aliveBinder.linkToDeath(
                {
                    cleanupAndExit(0)
                },
                0,
            )
            System.out.println(
                "LynkHudBridgeHostMain: handshake ok uid=${Process.myUid()} user=$userId " +
                    "ready=${writer.isReady} mask=0x${writer.propMask.toString(16)} detail=${writer.statusDetail}",
            )
            Looper.loop()
        } catch (t: Throwable) {
            t.printStackTrace(System.err)
            cleanupAndExit(4)
        }
    }

    private fun runOnWorkerSync(timeoutMs: Long = 5_000L, block: () -> Unit): Boolean {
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

    private fun clearAndShutdownSafe(reason: String) {
        if (!released.compareAndSet(false, true)) return
        System.out.println(
            "LynkHudBridgeHostMain: closing ($reason, activePush=${hasActiveHudPush.get()}, " +
                "activeClusterShare=${hasActiveClusterShare.get()})",
        )
        // 先撤掉工作线程队列中尚未执行的过期写入，再在同一 VHAL 工作线程上串行完成解除投屏、清屏与断连
        runCatching { workerHandler?.removeCallbacksAndMessages(null) }
        val cleanupAction = {
            runCatching {
                val writer = vhalWriterRef
                if (writer != null && hasActiveClusterShare.get()) {
                    writer.setClusterScreenShare(false, allowDuringRelease = true)
                }
                if (writer != null && hasActiveHudPush.get()) {
                    writer.clearNavigation(allowDuringRelease = true)
                }
                writer?.disconnect()
            }
        }
        val ranOnWorker = runCatching {
            runOnWorkerSync(timeoutMs = 2_500L) { cleanupAction() }
        }.getOrDefault(false)
        if (!ranOnWorker) {
            cleanupAction()
        }
    }

    private fun cleanupAndExit(code: Int) {
        clearAndShutdownSafe("exit_$code")
        runCatching { workerThread?.quitSafely() }
        exitProcess(code)
    }

    /**
     * 通过 `ServiceManager.getService("car_service")` 直连 `android.car.ICar` → `ICarProperty`。
     * 不走 `Context.bindService`（独立 `app_process64` 不在 AMS 进程表会被拒绝），
     * 不依赖任何编译期 Car SDK jar，非领克/非车机设备会优雅降级报告不支持。
     */
    private class CarVhalNaviWriter {
        companion object {
            private const val LISTENER_DESCRIPTOR =
                "android.car.hardware.property.ICarPropertyEventListener"
        }

        @Volatile
        var isReady: Boolean = false
            private set

        @Volatile
        var propMask: Int = 0
            private set

        @Volatile
        var statusDetail: String = "未初始化"
            private set

        private var propBinder: IBinder? = null
        private var iCarPropertyObj: Any? = null
        private var setPropertyMethod: Method? = null
        private var carPropertyValueCtor: Constructor<*>? = null
        private var eventListenerBinder: Binder? = null
        private var eventListenerObj: Any? = null

        private val propDeathRecipient = IBinder.DeathRecipient {
            System.err.println("LynkHudBridgeHostMain: car_service property binder died")
            isReady = false
            propBinder = null
            iCarPropertyObj = null
            setPropertyMethod = null
        }

        private class NoOpPropertyEventListenerBinder : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                return when (code) {
                    INTERFACE_TRANSACTION -> {
                        reply?.writeString(LISTENER_DESCRIPTOR)
                        true
                    }

                    1 -> { // TRANSACTION_onEvent (oneway)
                        data.enforceInterface(LISTENER_DESCRIPTOR)
                        true
                    }

                    else -> super.onTransact(code, data, reply, flags)
                }
            }
        }

        @SuppressLint("PrivateApi")
        fun init() {
            try {
                val smClass = Class.forName("android.os.ServiceManager")
                val carBinder = smClass.getMethod("getService", String::class.java)
                    .invoke(null, "car_service") as? IBinder
                if (carBinder == null) {
                    statusDetail = "ServiceManager.getService(car_service) 返回 null（非 Android Automotive 车机）"
                    isReady = false
                    return
                }

                val iCarStubClass = Class.forName("android.car.ICar\$Stub")
                val iCar = iCarStubClass.getMethod("asInterface", IBinder::class.java)
                    .invoke(null, carBinder)
                    ?: run {
                        statusDetail = "ICar.Stub.asInterface 返回 null"
                        isReady = false
                        return
                    }

                val pBinder = iCar.javaClass.getMethod("getCarService", String::class.java)
                    .invoke(iCar, "property") as? IBinder
                if (pBinder == null) {
                    statusDetail = "ICar.getCarService(property) 返回 null"
                    isReady = false
                    return
                }

                val iCarPropStubClass = Class.forName("android.car.hardware.property.ICarProperty\$Stub")
                val iCarProp = iCarPropStubClass.getMethod("asInterface", IBinder::class.java)
                    .invoke(null, pBinder)
                    ?: run {
                        statusDetail = "ICarProperty.Stub.asInterface 返回 null"
                        isReady = false
                        return
                    }

                val carPropValClass = Class.forName("android.car.hardware.CarPropertyValue")
                val propValCtor = carPropValClass.getConstructor(
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Any::class.java,
                )

                val listenerInterfaceClass = Class.forName(LISTENER_DESCRIPTOR)
                val listenerStubClass = Class.forName("$LISTENER_DESCRIPTOR\$Stub")
                val localListenerBinder = NoOpPropertyEventListenerBinder()
                val listenerProxy = listenerStubClass.getMethod("asInterface", IBinder::class.java)
                    .invoke(null, localListenerBinder)
                    ?: run {
                        statusDetail = "ICarPropertyEventListener.Stub.asInterface 返回 null"
                        isReady = false
                        return
                    }

                val setProp = iCarProp.javaClass.getMethod(
                    "setProperty",
                    carPropValClass,
                    listenerInterfaceClass,
                )

                val configs = iCarProp.javaClass.getMethod("getPropertyList").invoke(iCarProp) as? List<*>
                var mask = 0
                if (configs != null) {
                    for (cfg in configs) {
                        if (cfg == null) continue
                        val propId = runCatching {
                            cfg.javaClass.getMethod("getPropertyId").invoke(cfg) as? Int
                        }.getOrNull() ?: continue
                        val writable = isWritableConfig(cfg)
                        if (!writable) continue
                        when (propId) {
                            LynkIpcpNaviProto.PROP_VENDOR_NAVI_TBT_INFO -> mask = mask or LynkHudBridgeContract.MASK_TBT
                            LynkIpcpNaviProto.PROP_VENDOR_NAVI_ETA_INFO -> mask = mask or LynkHudBridgeContract.MASK_ETA
                            LynkIpcpNaviProto.PROP_VENDOR_NAVI_LANE_INFO -> mask = mask or LynkHudBridgeContract.MASK_LANE
                            LynkIpcpNaviProto.PROP_VENDOR_PROJECTION_SCREEN_REQ ->
                                mask = mask or LynkHudBridgeContract.MASK_SCREEN_SHARE_REQ
                            LynkIpcpNaviProto.PROP_VENDOR_FUNC_PROJECTION_EXCLUSION ->
                                mask = mask or LynkHudBridgeContract.MASK_PROJECTION_EXCLUSION
                        }
                    }
                }

                runCatching { pBinder.linkToDeath(propDeathRecipient, 0) }
                propBinder = pBinder
                iCarPropertyObj = iCarProp
                setPropertyMethod = setProp
                carPropertyValueCtor = propValCtor
                eventListenerBinder = localListenerBinder
                eventListenerObj = listenerProxy
                propMask = mask
                isReady = (mask and LynkHudBridgeContract.MASK_TBT) != 0
                statusDetail = if (isReady) {
                    "VHAL 就绪 (TBT=${(mask and LynkHudBridgeContract.MASK_TBT) != 0}, " +
                        "ETA=${(mask and LynkHudBridgeContract.MASK_ETA) != 0}, " +
                        "LANE=${(mask and LynkHudBridgeContract.MASK_LANE) != 0}, " +
                        "DIM_SHARE=${(mask and LynkHudBridgeContract.MASK_SCREEN_SHARE_REQ) != 0}, " +
                        "totalProps=${configs?.size ?: 0})"
                } else {
                    "未检测到领克 VENDOR_NAVI_TBT_INFO 可写属性 (mask=0x${mask.toString(16)}, totalProps=${configs?.size ?: 0})"
                }
            } catch (t: Throwable) {
                val cause = t.cause ?: t
                isReady = false
                propMask = 0
                statusDetail = "初始化 VHAL 异常: ${cause.javaClass.simpleName}: ${cause.message}"
            }
        }

        private fun isWritableConfig(configObj: Any?): Boolean {
            if (configObj == null) return false
            return runCatching {
                val access = configObj.javaClass.getMethod("getAccess").invoke(configObj) as? Int ?: 0
                access == 2 || access == 3
            }.getOrDefault(false)
        }

        fun pushBundle(
            tbtBytes: ByteArray?,
            etaBytes: ByteArray?,
            laneBytes: ByteArray?,
            markActiveOnWrite: Boolean = true,
            allowDuringRelease: Boolean = false,
        ): Pair<Boolean, String> {
            if (!allowDuringRelease && released.get()) return false to "host_releasing"
            if (!isReady || propBinder?.isBinderAlive != true) {
                init()
                if (!isReady) return false to statusDetail
            }
            val iCarProp = iCarPropertyObj ?: return false to "ICarProperty 为空"
            val setProp = setPropertyMethod ?: return false to "setProperty 方法为空"
            val ctor = carPropertyValueCtor ?: return false to "CarPropertyValue 构造器为空"
            val listener = eventListenerObj ?: return false to "ICarPropertyEventListener 为空"
            val errs = ArrayList<String>()
            var writtenMask = 0
            var skippedMask = 0

            if (tbtBytes != null) {
                if ((propMask and LynkHudBridgeContract.MASK_TBT) != 0) {
                    runCatching {
                        val propVal = ctor.newInstance(LynkIpcpNaviProto.PROP_VENDOR_NAVI_TBT_INFO, 0, tbtBytes)
                        setProp.invoke(iCarProp, propVal, listener)
                        writtenMask = writtenMask or LynkHudBridgeContract.MASK_TBT
                    }.onFailure { err ->
                        val cause = err.cause ?: err
                        errs += "TBT:${cause.javaClass.simpleName}:${cause.message}"
                    }
                } else {
                    skippedMask = skippedMask or LynkHudBridgeContract.MASK_TBT
                }
            }
            if (etaBytes != null) {
                if ((propMask and LynkHudBridgeContract.MASK_ETA) != 0) {
                    runCatching {
                        val propVal = ctor.newInstance(LynkIpcpNaviProto.PROP_VENDOR_NAVI_ETA_INFO, 0, etaBytes)
                        setProp.invoke(iCarProp, propVal, listener)
                        writtenMask = writtenMask or LynkHudBridgeContract.MASK_ETA
                    }.onFailure { err ->
                        val cause = err.cause ?: err
                        errs += "ETA:${cause.javaClass.simpleName}:${cause.message}"
                    }
                } else {
                    skippedMask = skippedMask or LynkHudBridgeContract.MASK_ETA
                }
            }
            if (laneBytes != null) {
                if ((propMask and LynkHudBridgeContract.MASK_LANE) != 0) {
                    runCatching {
                        val propVal = ctor.newInstance(LynkIpcpNaviProto.PROP_VENDOR_NAVI_LANE_INFO, 0, laneBytes)
                        setProp.invoke(iCarProp, propVal, listener)
                        writtenMask = writtenMask or LynkHudBridgeContract.MASK_LANE
                    }.onFailure { err ->
                        val cause = err.cause ?: err
                        errs += "LANE:${cause.javaClass.simpleName}:${cause.message}"
                    }
                } else {
                    skippedMask = skippedMask or LynkHudBridgeContract.MASK_LANE
                }
            }

            // 只要本次活跃写入有任意一个导航属性成功触达车机，即立刻登记清理责任（防止部分写入成功却在异常退出时漏清屏）
            if (markActiveOnWrite && writtenMask != 0) {
                val firstPush = !hasActiveHudPush.getAndSet(true)
                if (firstPush && errs.isEmpty()) {
                    System.out.println(
                        "LynkHudBridgeHostMain: pushBundle OK " +
                            "(tbt=${tbtBytes?.size ?: -1}B, eta=${etaBytes?.size ?: -1}B, lane=${laneBytes?.size ?: -1}B, " +
                            "written=0x${writtenMask.toString(16)}, skipped=0x${skippedMask.toString(16)})",
                    )
                }
            }
            return when {
                errs.isNotEmpty() -> {
                    val msg = errs.joinToString("; ")
                    System.err.println("LynkHudBridgeHostMain: pushBundle failed: $msg")
                    false to msg
                }
                writtenMask == 0 && skippedMask != 0 -> {
                    false to "no_writable_prop(skipped=0x${skippedMask.toString(16)})"
                }
                skippedMask != 0 -> {
                    true to "OK_PARTIAL(written=0x${writtenMask.toString(16)},skipped=0x${skippedMask.toString(16)})"
                }
                else -> {
                    true to "OK"
                }
            }
        }

        fun clearNavigation(allowDuringRelease: Boolean = false): Pair<Boolean, String> {
            if (!isReady) {
                hasActiveHudPush.set(false)
                return false to statusDetail
            }
            val res = pushBundle(
                tbtBytes = LynkIpcpNaviProto.encodeClearNaviTbtInfo(),
                etaBytes = LynkIpcpNaviProto.encodeClearNaviEtaInfo(),
                laneBytes = LynkIpcpNaviProto.encodeClearNaviLaneInfo(),
                markActiveOnWrite = false,
                allowDuringRelease = allowDuringRelease,
            )
            // 仅在清屏成功（或底层 VHAL 已失效）时才解除清理责任标记，失败保留待重试或退出兜底
            if (res.first || !isReady || propBinder?.isBinderAlive != true) {
                hasActiveHudPush.set(false)
            }
            System.out.println("LynkHudBridgeHostMain: clearNavigation -> ok=${res.first} ${res.second}")
            return res
        }

        /**
         * 1:1 对齐领克 `CustomNaviShare.setIPCPDimScreenShare(enable)`：
         * 1. 写入 `VENDOR_PROJECTION_SCREEN_REQ (561018172)`：`ScreenShareReq(type=1, cmd=1/0, pos=0, src=0)`；
         * 2. 写入 `VENDOR_FUNC_PROJECTION_EXCLUSION (557872607)`：`1` (开启投屏) / `2` (关闭投屏归还原厂仪表)；
         * 3. 可选通知 SiEngine `android.view.Rpmsg`（反射存在时尝试，不存在或报错静默忽略）。
         */
        @SuppressLint("PrivateApi")
        fun setClusterScreenShare(
            enable: Boolean,
            allowDuringRelease: Boolean = false,
        ): Pair<Boolean, String> {
            if (!allowDuringRelease && released.get()) return false to "host_releasing"
            if (!isReady || propBinder?.isBinderAlive != true) {
                init()
                if (!isReady) {
                    if (!enable) hasActiveClusterShare.set(false)
                    return false to statusDetail
                }
            }
            val iCarProp = iCarPropertyObj ?: return false to "ICarProperty 为空"
            val setProp = setPropertyMethod ?: return false to "setProperty 方法为空"
            val ctor = carPropertyValueCtor ?: return false to "CarPropertyValue 构造器为空"
            val listener = eventListenerObj ?: return false to "ICarPropertyEventListener 为空"

            val hasReq = (propMask and LynkHudBridgeContract.MASK_SCREEN_SHARE_REQ) != 0
            val hasExcl = (propMask and LynkHudBridgeContract.MASK_PROJECTION_EXCLUSION) != 0
            if (!hasReq && !hasExcl) {
                if (!enable) hasActiveClusterShare.set(false)
                return false to "未检测到领克仪表投屏可写属性 (mask=0x${propMask.toString(16)})"
            }

            val errs = ArrayList<String>()
            var reqWritten = false
            var exclWritten = false
            if (hasReq) {
                runCatching {
                    val reqBytes = LynkIpcpNaviProto.encodeScreenShareReq(enable = enable)
                    val propVal = ctor.newInstance(LynkIpcpNaviProto.PROP_VENDOR_PROJECTION_SCREEN_REQ, 0, reqBytes)
                    setProp.invoke(iCarProp, propVal, listener)
                    reqWritten = true
                }.onFailure { err ->
                    val cause = err.cause ?: err
                    errs += "SHARE_REQ:${cause.javaClass.simpleName}:${cause.message}"
                }
            }
            if (hasExcl) {
                runCatching {
                    val exclVal = if (enable) {
                        LynkIpcpNaviProto.PROJECTION_EXCLUSION_ENABLE
                    } else {
                        LynkIpcpNaviProto.PROJECTION_EXCLUSION_DISABLE
                    }
                    val propVal = ctor.newInstance(LynkIpcpNaviProto.PROP_VENDOR_FUNC_PROJECTION_EXCLUSION, 0, exclVal)
                    setProp.invoke(iCarProp, propVal, listener)
                    exclWritten = true
                }.onFailure { err ->
                    val cause = err.cause ?: err
                    errs += "EXCL:${cause.javaClass.simpleName}:${cause.message}"
                }
            }

            // 开启投屏发生部分写入失败时，立即尝试回滚已生效的另一项属性，防止仪表滞留在半开启态
            if (enable && errs.isNotEmpty() && (reqWritten || exclWritten)) {
                var rollbackOk = true
                if (reqWritten) {
                    rollbackOk = runCatching {
                        val rollbackReq = LynkIpcpNaviProto.encodeScreenShareReq(enable = false)
                        val propVal = ctor.newInstance(LynkIpcpNaviProto.PROP_VENDOR_PROJECTION_SCREEN_REQ, 0, rollbackReq)
                        setProp.invoke(iCarProp, propVal, listener)
                        true
                    }.getOrDefault(false) && rollbackOk
                }
                if (exclWritten) {
                    rollbackOk = runCatching {
                        val propVal = ctor.newInstance(
                            LynkIpcpNaviProto.PROP_VENDOR_FUNC_PROJECTION_EXCLUSION,
                            0,
                            LynkIpcpNaviProto.PROJECTION_EXCLUSION_DISABLE,
                        )
                        setProp.invoke(iCarProp, propVal, listener)
                        true
                    }.getOrDefault(false) && rollbackOk
                }
                if (!rollbackOk) {
                    hasActiveClusterShare.set(true)
                }
                val msg = errs.joinToString("; ")
                System.err.println("LynkHudBridgeHostMain: setClusterScreenShare(true) partial failed (rollbackOk=$rollbackOk): $msg")
                return false to msg
            }

            // 尽力同步 SiEngine Rpmsg 通道（CustomNaviShare.siEngineRpMsg(true)），非强制项
            if (errs.isEmpty() || !enable) {
                runCatching {
                    val rpmsgCls = Class.forName("android.view.Rpmsg")
                    val blockCls = Class.forName("android.view.Rpmsg\$SeRpmBlock")
                    val rpmsg = rpmsgCls.getDeclaredConstructor().newInstance()
                    rpmsgCls.getMethod("init").invoke(rpmsg)
                    val block = blockCls.getConstructor(
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                    ).newInstance(3, if (enable) 1 else 2, 2)
                    rpmsgCls.getMethod("rpmsgSend", blockCls, Boolean::class.javaPrimitiveType)
                        .invoke(rpmsg, block, true)
                }
            }

            return if (errs.isEmpty()) {
                hasActiveClusterShare.set(enable)
                System.out.println(
                    "LynkHudBridgeHostMain: setClusterScreenShare($enable) OK (req=$hasReq, excl=$hasExcl)",
                )
                true to "OK(req=$hasReq,excl=$hasExcl)"
            } else {
                // 关闭失败时仅当 VHAL 已失效才复位，否则保留清理标记待下次重试或退出清屏
                if (!enable && (!isReady || propBinder?.isBinderAlive != true)) {
                    hasActiveClusterShare.set(false)
                }
                val msg = errs.joinToString("; ")
                System.err.println("LynkHudBridgeHostMain: setClusterScreenShare($enable) failed: $msg")
                false to msg
            }
        }

        fun disconnect() {
            runCatching { propBinder?.unlinkToDeath(propDeathRecipient, 0) }
            propBinder = null
            iCarPropertyObj = null
            setPropertyMethod = null
            carPropertyValueCtor = null
            eventListenerBinder = null
            eventListenerObj = null
            isReady = false
        }
    }

    private class HostBinderImpl(
        private val writer: CarVhalNaviWriter,
    ) : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(LynkHudBridgeContract.DESCRIPTOR)
                return true
            }
            return when (code) {
                LynkHudBridgeContract.TX_PING -> {
                    data.enforceInterface(LynkHudBridgeContract.DESCRIPTOR)
                    if (!writer.isReady) {
                        runOnWorkerSync(timeoutMs = 4_000L) { writer.init() }
                    }
                    reply?.writeNoException()
                    reply?.writeInt(if (writer.isReady) 1 else 0)
                    reply?.writeInt(writer.propMask)
                    reply?.writeString(writer.statusDetail)
                    true
                }

                LynkHudBridgeContract.TX_PUSH_NAVI_BUNDLE -> {
                    data.enforceInterface(LynkHudBridgeContract.DESCRIPTOR)
                    val tbt = data.createByteArray()
                    val eta = data.createByteArray()
                    val lane = data.createByteArray()
                    if (released.get()) {
                        reply?.writeNoException()
                        reply?.writeInt(0)
                        reply?.writeString("host_releasing")
                        return true
                    }
                    val resRef = AtomicReference(false to "worker timeout")
                    runOnWorkerSync(timeoutMs = 3_000L) {
                        resRef.set(writer.pushBundle(tbt, eta, lane))
                    }
                    val (ok, detail) = resRef.get()
                    reply?.writeNoException()
                    reply?.writeInt(if (ok) 1 else 0)
                    reply?.writeString(detail)
                    true
                }

                LynkHudBridgeContract.TX_CLEAR_NAVI -> {
                    data.enforceInterface(LynkHudBridgeContract.DESCRIPTOR)
                    if (released.get()) {
                        reply?.writeNoException()
                        reply?.writeInt(1)
                        reply?.writeString("host_releasing")
                        return true
                    }
                    val resRef = AtomicReference(false to "worker timeout")
                    runOnWorkerSync(timeoutMs = 3_000L) {
                        resRef.set(writer.clearNavigation())
                    }
                    val (ok, detail) = resRef.get()
                    reply?.writeNoException()
                    reply?.writeInt(if (ok) 1 else 0)
                    reply?.writeString(detail)
                    true
                }

                LynkHudBridgeContract.TX_RELEASE -> {
                    data.enforceInterface(LynkHudBridgeContract.DESCRIPTOR)
                    Thread {
                        cleanupAndExit(0)
                    }.start()
                    true
                }

                LynkHudBridgeContract.TX_SET_CLUSTER_SCREEN_SHARE -> {
                    data.enforceInterface(LynkHudBridgeContract.DESCRIPTOR)
                    val enable = data.readInt() != 0
                    if (released.get()) {
                        reply?.writeNoException()
                        reply?.writeInt(if (enable) 0 else 1)
                        reply?.writeString("host_releasing")
                        return true
                    }
                    val resRef = AtomicReference(false to "worker timeout")
                    runOnWorkerSync(timeoutMs = 3_000L) {
                        resRef.set(writer.setClusterScreenShare(enable))
                    }
                    val (ok, detail) = resRef.get()
                    reply?.writeNoException()
                    reply?.writeInt(if (ok) 1 else 0)
                    reply?.writeString(detail)
                    true
                }

                else -> super.onTransact(code, data, reply, flags)
            }
        }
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
            ).invoke(iAm, authority, userId, token, "qqmusic-hudbridge")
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
}
