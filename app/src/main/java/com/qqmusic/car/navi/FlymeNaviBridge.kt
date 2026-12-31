package com.qqmusic.car.navi

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import androidx.compose.runtime.Immutable
import com.ecarx.navi.widget.NaviWidgetData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object FlymeMapConstants {
    const val MAP_PACKAGE = "com.flyme.auto.map"
    const val MAP_MAIN_ACTIVITY = "com.ecarx.navi.MainActivity"
    const val FLYME_LAUNCHER_PACKAGE = "com.flyme.auto.launcher"
    const val FLYME_LAUNCHER_ACTIVITY = "com.flyme.auto.launcher.main.LauncherActivity"
    const val ACTION_WIDGET_SERVICE = "ecarx.intent.action.widget_service"
    const val ACTION_FLYME_MAP_SERVICE = "com.ecarx.navi.service.FlymeMapService"
    const val DESCRIPTOR_WIDGET_SERVICE = "com.ecarx.navi.widget.INaviWidgetService"
    const val DESCRIPTOR_WIDGET_CALLBACK = "com.ecarx.navi.widget.INaviWidgetCallback"
    const val DESCRIPTOR_FLYME_MAP_SERVICE = "com.ecarx.navi.IFlymeMapService"
    const val DESCRIPTOR_FLYME_MAP_CALLBACK = "com.ecarx.navi.IFlymeMapCallback"

    // NaviWidgetService.openMapPage 页面指令常量（来自原车地图 NaviWidgetService.handleOpenMapPage）
    const val PAGE_SEARCH = 202
    const val PAGE_COLLECTION = 205
    const val PAGE_CHARGER = 206
    const val PAGE_OIL = 207
    const val PAGE_GO_HOME = 400
    const val PAGE_GO_COMPANY = 401

    // NaviWidgetService.obtainNaviStatus 返回值
    const val NAVI_STATUS_CRUISE = 102
    const val NAVI_STATUS_GUIDANCE = 103
}

enum class NaviTurnHint(val label: String) {
    STRAIGHT("直行"),
    LEFT("左转"),
    RIGHT("右转"),
    SLIGHT_LEFT("向左前方"),
    SLIGHT_RIGHT("向右前方"),
    UTURN("掉头"),
    ROUNDABOUT("环岛"),
    DESTINATION("目的地"),
    ;

    companion object {
        /** 高德 GBL 常见 IconType / ManeuverId 轻量语义映射（未命中默认直行）。 */
        fun fromManeuverId(id: Long): NaviTurnHint = when (id.toInt()) {
            2, 20 -> LEFT
            3, 21 -> RIGHT
            4, 6 -> SLIGHT_LEFT
            5, 7 -> SLIGHT_RIGHT
            8, 19 -> UTURN
            11, 12, 17, 18 -> ROUNDABOUT
            15 -> DESTINATION
            else -> STRAIGHT
        }
    }
}

@Immutable
data class NaviLaneChip(
    val isOptimal: Boolean,
    val isBack: Boolean,
    val rawRes: String = "",
)

@Immutable
data class NaviLiveState(
    val widgetBound: Boolean = false,
    val mapServiceBound: Boolean = false,
    val isGuiding: Boolean = false,
    val roadName: String = "",
    val distanceText: String = "",
    val distanceUnit: String = "",
    val maneuverId: Long = 0L,
    val turnHint: NaviTurnHint = NaviTurnHint.STRAIGHT,
    val remainDistance: String = "",
    val remainTime: String = "",
    val arrivalTime: String = "",
    val lanes: List<NaviLaneChip> = emptyList(),
    /** L2 红绿灯状态码（对齐原厂 InteractionHelper：1/2/3=红, 4/5/6=绿, 8=黄, 0/7=无）。 */
    val trafficLightStatus: Int = 0,
    val trafficLightCountdownSec: Int = 0,
    val trafficLightDir: Int = 0,
    val trafficLightWaitRounds: Int = 0,
    val currentMapPage: String = "",
    /** 车标在原车高德 `csd_map_view` 窗口内的实时像素坐标（来自 `IFlymeMapService.getCarLocation` / `IFlymeMapCallback`）。 */
    val carLocationX: Int = -1,
    val carLocationY: Int = -1,
    val lastError: String = "",
    val updatedAtMs: Long = 0L,
) {
    val hasActiveTbt: Boolean
        get() = isGuiding && (roadName.isNotBlank() || distanceText.isNotBlank())

    val formattedDistance: String
        get() = buildString {
            if (distanceText.isNotBlank()) append(distanceText)
            if (distanceUnit.isNotBlank()) append(" ").append(distanceUnit)
        }.trim()

    val formattedEtaSummary: String
        get() = listOfNotNull(
            remainDistance.takeIf { it.isNotBlank() }?.let { "剩余 $it" },
            remainTime.takeIf { it.isNotBlank() },
            arrivalTime.takeIf { it.isNotBlank() }?.let { "$it 到达" },
        ).joinToString(" · ")
}

/**
 * 领克 08 原车地图（`com.flyme.auto.map`）双 AIDL 桥接客户端：
 * - `NaviWidgetService`：订阅实时 TBT 导航数据（转向、路名、车道、ETA）及快捷导航跳转（回家/去公司/搜充电站/搜地点）；
 * - `FlymeMapService`：通知桌面遮挡避让（`onWidgetChanged`）、点击 Home 复位（`onClickHome`）与页面查询。
 */
class FlymeNaviBridge(context: Context) {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(NaviLiveState())
    val state: StateFlow<NaviLiveState> = _state.asStateFlow()

    @Volatile
    private var widgetBinder: IBinder? = null

    @Volatile
    private var mapServiceBinder: IBinder? = null

    private val isBoundWidget = AtomicBoolean(false)
    private val isBoundMapService = AtomicBoolean(false)
    private val isBroadcastRegistered = AtomicBoolean(false)
    private val started = AtomicBoolean(false)

    // 跨进程 Binder 握手查询在单线程后台执行，避免在主线程 onServiceConnected 同步阻塞
    private val ipcExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "FlymeNaviIpc").apply { isDaemon = true }
    }

    @Volatile
    private var lastRebindMapAtMs: Long = 0L

    @Volatile
    private var lastRebindWidgetAtMs: Long = 0L

    /** 兼容监听高德车机标准广播中的红绿灯倒计时 / 转向 / 路段剩余距离（零开销、无权限依赖）。 */
    private val standardNaviReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val extras = intent?.extras ?: return
            val keyType = extras.getInt("KEY_TYPE", -1)
            // 10001 = 引导信息更新, 13011/10066/自定义扩展 = 红绿灯倒计时
            val lightStatus = when {
                extras.containsKey("TRAFFIC_LIGHT_STATUS") -> extras.getInt("TRAFFIC_LIGHT_STATUS", 0)
                extras.containsKey("trafficLightStatus") -> extras.getInt("trafficLightStatus", 0)
                else -> -1
            }
            val lightCountdown = when {
                extras.containsKey("LIGHT_COUNT_DOWN") -> extras.getInt("LIGHT_COUNT_DOWN", 0)
                extras.containsKey("TRAFFIC_LIGHT_COUNTDOWN") -> extras.getInt("TRAFFIC_LIGHT_COUNTDOWN", 0)
                extras.containsKey("lightCountDown") -> extras.getInt("lightCountDown", 0)
                else -> -1
            }
            val lightDir = extras.getInt("CROSS_MANEUVER_ID", extras.getInt("crossManeuverId", 0))
            val waitRounds = extras.getInt("WAIT_ROUND_COUNT", extras.getInt("waitRoundCount", 0))

            if (lightStatus >= 0 || lightCountdown >= 0) {
                _state.update { prev ->
                    prev.copy(
                        trafficLightStatus = if (lightStatus >= 0) lightStatus else prev.trafficLightStatus,
                        trafficLightCountdownSec = if (lightCountdown >= 0) lightCountdown else prev.trafficLightCountdownSec,
                        trafficLightDir = lightDir,
                        trafficLightWaitRounds = waitRounds,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                }
            } else if (keyType == 10001) {
                val segRemain = extras.getInt("SEG_REMAIN_DIS", -1)
                val nextRoad = extras.getString("NEXT_ROAD_NAME").orEmpty()
                if (segRemain >= 0 && !_state.value.widgetBound) {
                    _state.update { prev ->
                        prev.copy(
                            isGuiding = true,
                            roadName = nextRoad.ifBlank { prev.roadName },
                            distanceText = segRemain.toString(),
                            distanceUnit = "米",
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    }
                }
            }
        }
    }

    private val widgetCallbackBinder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(FlymeMapConstants.DESCRIPTOR_WIDGET_CALLBACK)
                return true
            }
            if (code == 1) {
                return runCatching {
                    data.enforceInterface(FlymeMapConstants.DESCRIPTOR_WIDGET_CALLBACK)
                    val widgetData = if (data.readInt() != 0) {
                        NaviWidgetData.CREATOR.createFromParcel(data)
                    } else {
                        null
                    }
                    reply?.writeNoException()
                    if (widgetData != null) {
                        applyWidgetData(widgetData)
                    }
                    true
                }.getOrElse { err ->
                    Log.w(TAG, "Decode NaviWidgetData failed: ${err.message}")
                    reply?.writeNoException()
                    true
                }
            }
            return super.onTransact(code, data, reply, flags)
        }
    }

    private val widgetConn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            widgetBinder = service
            if (service == null) return
            runCatching {
                ipcExecutor.execute {
                    if (widgetBinder !== service) return@execute
                    val regOk = registerWidgetListener(service)
                    val status = queryNaviStatus(service)
                    _state.update {
                        it.copy(
                            widgetBound = true,
                            isGuiding = status == FlymeMapConstants.NAVI_STATUS_GUIDANCE,
                            lastError = if (regOk) "" else "registerListener 失败",
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    }
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            widgetBinder = null
            _state.update { it.copy(widgetBound = false) }
        }

        override fun onBindingDied(name: ComponentName?) {
            widgetBinder = null
            _state.update { it.copy(widgetBound = false) }
            rebindWidgetService(force = true)
        }
    }

    private val mapCallbackBinder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(FlymeMapConstants.DESCRIPTOR_FLYME_MAP_CALLBACK)
                return true
            }
            return when (code) {
                1 -> runCatching {
                    data.enforceInterface(FlymeMapConstants.DESCRIPTOR_FLYME_MAP_CALLBACK)
                    data.readInt()
                    reply?.writeNoException()
                    true
                }.getOrElse {
                    reply?.writeNoException()
                    true
                }

                2 -> runCatching {
                    data.enforceInterface(FlymeMapConstants.DESCRIPTOR_FLYME_MAP_CALLBACK)
                    data.readInt()
                    reply?.writeNoException()
                    true
                }.getOrElse {
                    reply?.writeNoException()
                    true
                }

                3 -> runCatching {
                    data.enforceInterface(FlymeMapConstants.DESCRIPTOR_FLYME_MAP_CALLBACK)
                    val page = data.readString().orEmpty()
                    reply?.writeNoException()
                    _state.update { prev ->
                        if (prev.currentMapPage == page) prev
                        else prev.copy(currentMapPage = page, updatedAtMs = System.currentTimeMillis())
                    }
                    true
                }.getOrElse {
                    reply?.writeNoException()
                    true
                }

                4 -> runCatching {
                    data.enforceInterface(FlymeMapConstants.DESCRIPTOR_FLYME_MAP_CALLBACK)
                    data.readInt()
                    reply?.writeNoException()
                    true
                }.getOrElse {
                    reply?.writeNoException()
                    true
                }

                5 -> runCatching {
                    data.enforceInterface(FlymeMapConstants.DESCRIPTOR_FLYME_MAP_CALLBACK)
                    val x = data.readInt()
                    val y = data.readInt()
                    reply?.writeNoException()
                    if (x > 0 && y > 0) {
                        _state.update { prev ->
                            if (prev.carLocationX == x && prev.carLocationY == y) prev
                            else prev.copy(
                                carLocationX = x,
                                carLocationY = y,
                                updatedAtMs = System.currentTimeMillis(),
                            )
                        }
                    }
                    true
                }.getOrElse {
                    reply?.writeNoException()
                    true
                }

                6 -> runCatching {
                    data.enforceInterface(FlymeMapConstants.DESCRIPTOR_FLYME_MAP_CALLBACK)
                    data.readFloat()
                    reply?.writeNoException()
                    true
                }.getOrElse {
                    reply?.writeNoException()
                    true
                }

                7 -> runCatching {
                    data.enforceInterface(FlymeMapConstants.DESCRIPTOR_FLYME_MAP_CALLBACK)
                    data.readInt()
                    val x = data.readInt()
                    val y = data.readInt()
                    data.readFloat()
                    reply?.writeNoException()
                    if (x > 0 && y > 0) {
                        _state.update { prev ->
                            if (prev.carLocationX == x && prev.carLocationY == y) prev
                            else prev.copy(
                                carLocationX = x,
                                carLocationY = y,
                                updatedAtMs = System.currentTimeMillis(),
                            )
                        }
                    }
                    true
                }.getOrElse {
                    reply?.writeNoException()
                    true
                }

                8 -> runCatching {
                    data.enforceInterface(FlymeMapConstants.DESCRIPTOR_FLYME_MAP_CALLBACK)
                    data.readInt()
                    reply?.writeNoException()
                    true
                }.getOrElse {
                    reply?.writeNoException()
                    true
                }

                9 -> runCatching {
                    data.enforceInterface(FlymeMapConstants.DESCRIPTOR_FLYME_MAP_CALLBACK)
                    reply?.writeNoException()
                    true
                }.getOrElse {
                    reply?.writeNoException()
                    true
                }

                else -> super.onTransact(code, data, reply, flags)
            }
        }
    }

    private val mapServiceConn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            mapServiceBinder = service
            if (service == null) return
            runCatching {
                ipcExecutor.execute {
                    if (mapServiceBinder !== service) return@execute
                    registerMapCallback(service)
                    val page = queryMapPage(service).orEmpty()
                    val loc = queryCarLocation(service)
                    _state.update { prev ->
                        prev.copy(
                            mapServiceBound = true,
                            currentMapPage = page.ifBlank { prev.currentMapPage },
                            carLocationX = loc?.first ?: prev.carLocationX,
                            carLocationY = loc?.second ?: prev.carLocationY,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    }
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            mapServiceBinder = null
            _state.update { it.copy(mapServiceBound = false) }
        }

        override fun onBindingDied(name: ComponentName?) {
            mapServiceBinder = null
            _state.update { it.copy(mapServiceBound = false) }
            rebindMapService(force = true)
        }
    }

    fun start() {
        started.set(true)
        if (isBroadcastRegistered.compareAndSet(false, true)) {
            runCatching {
                val filter = IntentFilter().apply {
                    addAction("AUTONAVI_STANDARD_BROADCAST_SEND")
                    addAction("com.geely.map.BROAD_NAVI_POINT_DETAIL")
                }
                if (Build.VERSION.SDK_INT >= 33) {
                    appContext.registerReceiver(standardNaviReceiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    appContext.registerReceiver(standardNaviReceiver, filter)
                }
            }.onFailure { isBroadcastRegistered.set(false) }
        }
        if (!isMapInstalled(appContext)) return
        if (isBoundWidget.compareAndSet(false, true)) {
            val intent = Intent(FlymeMapConstants.ACTION_WIDGET_SERVICE).apply {
                setPackage(FlymeMapConstants.MAP_PACKAGE)
            }
            val ok = runCatching {
                appContext.bindService(intent, widgetConn, Context.BIND_AUTO_CREATE)
            }.getOrDefault(false)
            if (!ok) {
                isBoundWidget.set(false)
                _state.update { it.copy(widgetBound = false, lastError = "无法绑定 NaviWidgetService") }
            }
        }
        if (isBoundMapService.compareAndSet(false, true)) {
            val intent = Intent(FlymeMapConstants.ACTION_FLYME_MAP_SERVICE).apply {
                setPackage(FlymeMapConstants.MAP_PACKAGE)
            }
            val ok = runCatching {
                appContext.bindService(intent, mapServiceConn, Context.BIND_AUTO_CREATE)
            }.getOrDefault(false)
            if (!ok) {
                isBoundMapService.set(false)
                _state.update { it.copy(mapServiceBound = false) }
            }
        }
    }

    fun stop() {
        started.set(false)
        widgetBinder?.let { unregisterWidgetListener(it) }
        widgetBinder = null
        if (isBoundWidget.compareAndSet(true, false)) {
            runCatching { appContext.unbindService(widgetConn) }
        }
        mapServiceBinder?.let { unregisterMapCallback(it) }
        mapServiceBinder = null
        if (isBoundMapService.compareAndSet(true, false)) {
            runCatching { appContext.unbindService(mapServiceConn) }
        }
        if (isBroadcastRegistered.compareAndSet(true, false)) {
            runCatching { appContext.unregisterReceiver(standardNaviReceiver) }
        }
        _state.update { it.copy(widgetBound = false, mapServiceBound = false) }
    }

    fun openMapPage(pageType: Int): Boolean {
        val binder = widgetBinder ?: return false
        return transactUnit(
            binder = binder,
            descriptor = FlymeMapConstants.DESCRIPTOR_WIDGET_SERVICE,
            code = 2, // openMapPage
        ) { data ->
            data.writeInt(pageType)
        }
    }

    fun notifyClickHome(displayId: Int = 0): Boolean {
        val binder = mapServiceBinder ?: return false
        return transactUnit(
            binder = binder,
            descriptor = FlymeMapConstants.DESCRIPTOR_FLYME_MAP_SERVICE,
            code = 11, // onClickHome
        ) { data ->
            data.writeInt(displayId)
        }
    }

    /** 主动查询原车高德当前页面与车标窗口像素坐标，刷新 `state` 供分屏居中检测使用；断线时自动触发重连。 */
    fun refreshCarLocation(): Pair<Int, Int>? {
        val binder = mapServiceBinder
        if (binder == null || !binder.isBinderAlive) {
            rebindMapService(force = false)
            rebindWidgetService(force = false)
            return null
        }
        val page = queryMapPage(binder)
        val loc = queryCarLocation(binder)
        if (loc == null && !binder.isBinderAlive) {
            mapServiceBinder = null
            _state.update { it.copy(mapServiceBound = false) }
            rebindMapService(force = false)
            return null
        }
        _state.update { prev ->
            prev.copy(
                currentMapPage = page?.takeIf { it.isNotBlank() } ?: prev.currentMapPage,
                carLocationX = loc?.first ?: prev.carLocationX,
                carLocationY = loc?.second ?: prev.carLocationY,
                updatedAtMs = System.currentTimeMillis(),
            )
        }
        return loc
    }

    private fun rebindMapService(force: Boolean) {
        if (!started.get() || !isMapInstalled(appContext)) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastRebindMapAtMs < 2_000L) return
        lastRebindMapAtMs = now
        if (isBoundMapService.compareAndSet(true, false)) {
            runCatching { appContext.unbindService(mapServiceConn) }
        }
        if (isBoundMapService.compareAndSet(false, true)) {
            val intent = Intent(FlymeMapConstants.ACTION_FLYME_MAP_SERVICE).apply {
                setPackage(FlymeMapConstants.MAP_PACKAGE)
            }
            val ok = runCatching {
                appContext.bindService(intent, mapServiceConn, Context.BIND_AUTO_CREATE)
            }.getOrDefault(false)
            if (!ok) {
                isBoundMapService.set(false)
            }
        }
    }

    private fun rebindWidgetService(force: Boolean) {
        if (!started.get() || !isMapInstalled(appContext)) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastRebindWidgetAtMs < 2_000L) return
        lastRebindWidgetAtMs = now
        if (isBoundWidget.compareAndSet(true, false)) {
            runCatching { appContext.unbindService(widgetConn) }
        }
        if (isBoundWidget.compareAndSet(false, true)) {
            val intent = Intent(FlymeMapConstants.ACTION_WIDGET_SERVICE).apply {
                setPackage(FlymeMapConstants.MAP_PACKAGE)
            }
            val ok = runCatching {
                appContext.bindService(intent, widgetConn, Context.BIND_AUTO_CREATE)
            }.getOrDefault(false)
            if (!ok) {
                isBoundWidget.set(false)
            }
        }
    }

    private fun applyWidgetData(widgetData: NaviWidgetData) {
        val tbt = widgetData.tbtData
        _state.update { prev ->
            if (tbt != null) {
                val lanes = tbt.laneList.orEmpty().map {
                    NaviLaneChip(
                        isOptimal = it.isOptimal,
                        isBack = it.isBack,
                        rawRes = it.laneRes.orEmpty(),
                    )
                }
                val road = tbt.roadName?.trim().orEmpty().ifBlank { prev.roadName }
                val dist = tbt.distance?.trim().orEmpty().ifBlank { prev.distanceText }
                val unit = tbt.distanceUnit?.trim().orEmpty().ifBlank { prev.distanceUnit }
                val mId = if (tbt.maneuverId != 0L) tbt.maneuverId else prev.maneuverId
                prev.copy(
                    isGuiding = true,
                    roadName = road,
                    distanceText = dist,
                    distanceUnit = unit,
                    maneuverId = mId,
                    turnHint = NaviTurnHint.fromManeuverId(mId),
                    remainDistance = tbt.lastDistance?.trim().orEmpty().ifBlank { prev.remainDistance },
                    remainTime = tbt.lastTime?.trim().orEmpty().ifBlank { prev.remainTime },
                    arrivalTime = tbt.arrivalTime?.trim().orEmpty().ifBlank { prev.arrivalTime },
                    lanes = if (lanes.isNotEmpty()) lanes else prev.lanes,
                    updatedAtMs = System.currentTimeMillis(),
                )
            } else {
                // 非 TBT 回调（如结束导航/状态切换）
                val guiding = when (widgetData.type) {
                    FlymeMapConstants.NAVI_STATUS_CRUISE -> false
                    FlymeMapConstants.NAVI_STATUS_GUIDANCE -> true
                    else -> prev.isGuiding
                }
                prev.copy(
                    isGuiding = guiding,
                    updatedAtMs = System.currentTimeMillis(),
                )
            }
        }
    }

    private fun registerWidgetListener(binder: IBinder): Boolean = transactUnit(
        binder = binder,
        descriptor = FlymeMapConstants.DESCRIPTOR_WIDGET_SERVICE,
        code = 1,
    ) { data ->
        data.writeStrongBinder(widgetCallbackBinder)
    }

    private fun unregisterWidgetListener(binder: IBinder): Boolean = transactUnit(
        binder = binder,
        descriptor = FlymeMapConstants.DESCRIPTOR_WIDGET_SERVICE,
        code = 6,
    ) { data ->
        data.writeStrongBinder(widgetCallbackBinder)
    }

    private fun queryNaviStatus(binder: IBinder): Int {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(FlymeMapConstants.DESCRIPTOR_WIDGET_SERVICE)
            binder.transact(4, data, reply, 0)
            reply.readException()
            reply.readInt()
        } catch (_: Throwable) {
            -1
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun registerMapCallback(binder: IBinder): Boolean = transactUnit(
        binder = binder,
        descriptor = FlymeMapConstants.DESCRIPTOR_FLYME_MAP_SERVICE,
        code = 1, // registerMapCallback
    ) { data ->
        data.writeStrongBinder(mapCallbackBinder)
    }

    private fun unregisterMapCallback(binder: IBinder): Boolean = transactUnit(
        binder = binder,
        descriptor = FlymeMapConstants.DESCRIPTOR_FLYME_MAP_SERVICE,
        code = 2, // unregisterMapCallback
    ) { data ->
        data.writeStrongBinder(mapCallbackBinder)
    }

    private fun queryMapPage(binder: IBinder): String? {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(FlymeMapConstants.DESCRIPTOR_FLYME_MAP_SERVICE)
            binder.transact(6, data, reply, 0)
            reply.readException()
            reply.readString()
        } catch (_: Throwable) {
            null
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun queryCarLocation(binder: IBinder): Pair<Int, Int>? {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(FlymeMapConstants.DESCRIPTOR_FLYME_MAP_SERVICE)
            binder.transact(7, data, reply, 0)
            reply.readException()
            val arr = reply.createIntArray()
            if (arr != null && arr.size >= 2 && arr[0] > 0 && arr[1] > 0) {
                arr[0] to arr[1]
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun transactUnit(
        binder: IBinder,
        descriptor: String,
        code: Int,
        writeArgs: (Parcel) -> Unit = {},
    ): Boolean {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(descriptor)
            writeArgs(data)
            val ok = binder.transact(code, data, reply, 0)
            reply.readException()
            ok
        } catch (err: Throwable) {
            Log.w(TAG, "Binder transact($descriptor#$code) failed: ${err.message}")
            false
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    companion object {
        private const val TAG = "FlymeNaviBridge"

        fun isMapInstalled(context: Context): Boolean = runCatching {
            context.packageManager.getPackageInfo(FlymeMapConstants.MAP_PACKAGE, 0)
            true
        }.getOrDefault(false)

        fun buildMapLaunchIntent(virtualDisplayId: Int = -1): Intent = Intent().apply {
            component = ComponentName(FlymeMapConstants.MAP_PACKAGE, FlymeMapConstants.MAP_MAIN_ACTIVITY)
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (virtualDisplayId > 0) {
                putExtra("virtual_display_id", virtualDisplayId)
            }
        }

        fun launchOriginalMapFullscreen(context: Context): Boolean = runCatching {
            context.startActivity(buildMapLaunchIntent())
            true
        }.getOrDefault(false)

        /**
         * 阶段 0 一次性只读探针：验证当前用户下能否零权限绑定 `NaviWidgetService` 与 `FlymeMapService`。
         */
        fun probeServicesSync(context: Context, timeoutMs: Long = 2200L): MapServiceProbeResult {
            val appCtx = context.applicationContext
            if (!isMapInstalled(appCtx)) {
                return MapServiceProbeResult(
                    mapInstalled = false,
                    widgetReachable = false,
                    widgetDetail = "未安装 com.flyme.auto.map",
                    mapServiceReachable = false,
                    mapServiceDetail = "未安装 com.flyme.auto.map",
                )
            }

            val widgetLatch = CountDownLatch(1)
            var widgetOk = false
            var widgetDetail = "连接超时或被系统拒绝"
            val wConn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    if (service != null) {
                        val status = runCatching {
                            val d = Parcel.obtain()
                            val r = Parcel.obtain()
                            try {
                                d.writeInterfaceToken(FlymeMapConstants.DESCRIPTOR_WIDGET_SERVICE)
                                service.transact(4, d, r, 0)
                                r.readException()
                                r.readInt()
                            } finally {
                                r.recycle()
                                d.recycle()
                            }
                        }.getOrNull()
                        widgetOk = true
                        widgetDetail = when (status) {
                            FlymeMapConstants.NAVI_STATUS_GUIDANCE -> "连通（当前状态：导航中 103）"
                            FlymeMapConstants.NAVI_STATUS_CRUISE -> "连通（当前状态：巡航中 102）"
                            else -> "连通（obtainNaviStatus=$status）"
                        }
                    }
                    widgetLatch.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName?) = Unit
            }
            val boundW = runCatching {
                appCtx.bindService(
                    Intent(FlymeMapConstants.ACTION_WIDGET_SERVICE).setPackage(FlymeMapConstants.MAP_PACKAGE),
                    wConn,
                    Context.BIND_AUTO_CREATE,
                )
            }.getOrElse {
                widgetDetail = "绑定异常：${it.javaClass.simpleName}: ${it.message}"
                false
            }
            if (boundW) {
                widgetLatch.await(timeoutMs, TimeUnit.MILLISECONDS)
                runCatching { appCtx.unbindService(wConn) }
            }

            val mapLatch = CountDownLatch(1)
            var mapOk = false
            var mapDetail = "连接超时或被系统拒绝"
            val mConn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    if (service != null) {
                        val page = runCatching {
                            val d = Parcel.obtain()
                            val r = Parcel.obtain()
                            try {
                                d.writeInterfaceToken(FlymeMapConstants.DESCRIPTOR_FLYME_MAP_SERVICE)
                                service.transact(6, d, r, 0)
                                r.readException()
                                r.readString()
                            } finally {
                                r.recycle()
                                d.recycle()
                            }
                        }.getOrNull()
                        mapOk = true
                        mapDetail = "连通（当前页：${page?.ifBlank { "未知" } ?: "空"}）"
                    }
                    mapLatch.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName?) = Unit
            }
            val boundM = runCatching {
                appCtx.bindService(
                    Intent(FlymeMapConstants.ACTION_FLYME_MAP_SERVICE).setPackage(FlymeMapConstants.MAP_PACKAGE),
                    mConn,
                    Context.BIND_AUTO_CREATE,
                )
            }.getOrElse {
                mapDetail = "绑定异常：${it.javaClass.simpleName}: ${it.message}"
                false
            }
            if (boundM) {
                mapLatch.await(timeoutMs, TimeUnit.MILLISECONDS)
                runCatching { appCtx.unbindService(mConn) }
            }

            return MapServiceProbeResult(
                mapInstalled = true,
                widgetReachable = widgetOk,
                widgetDetail = widgetDetail,
                mapServiceReachable = mapOk,
                mapServiceDetail = mapDetail,
            )
        }
    }
}

@Immutable
data class MapServiceProbeResult(
    val mapInstalled: Boolean,
    val widgetReachable: Boolean,
    val widgetDetail: String,
    val mapServiceReachable: Boolean,
    val mapServiceDetail: String,
)
