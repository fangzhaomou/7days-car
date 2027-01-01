package com.qqmusic.car.carplay.navi

import java.util.LinkedHashMap

/**
 * CarPlay iAP2 导航三路增量消息 (`0x5201` 路由指引 + `0x5202` 转向动作 + `0x5204` 车道指引) 状态汇聚器：
 * - 正确处理 iOS 增量更新（单帧只更新距离时保留当前路名、转向索引、来源地图名）；
 * - 兼容 `0x5202` / `0x5204` 晚于 `0x5201` 到达的乱序场景：新动作或新车道命中当前索引时立即重算并输出新快照；
 * - 导航结束（`NO_ROUTE` / `ARRIVED`）或断连时自动重置内部缓存并输出清空快照。
 */
class CarPlayNavigationStateAssembler(
    private val nowMillisProvider: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()

    private var guidanceState: CarPlayRouteGuidanceState = CarPlayRouteGuidanceState.NO_ROUTE
    private var currentRoadName: String = ""
    private var destinationName: String = ""
    private var estimatedTimeOfArrivalSec: Long = -1L
    private var timeRemainingSec: Long = -1L
    private var timeRemainingAnchorMs: Long = 0L
    private var distanceRemainingMeters: Long = -1L
    private var distanceToNextManeuverMeters: Long = -1L
    private var distanceToNextManeuverDisplayString: String? = null
    private var distanceToNextManeuverDisplayUnit: CarPlayDistanceUnit? = null
    private var currentManeuverIndex: Int = -1
    private var lastResolvedManeuverIndex: Int = -1
    private var currentLaneGuidanceIndex: Int = -1
    private var laneGuidanceShownInApp: Boolean? = null
    private var pendingManeuverJumpClear: Boolean = false
    private var sourceName: String = ""

    private val maneuvers = LinkedHashMap<Int, CarPlayManeuverUpdate>()
    private val laneGuidances = LinkedHashMap<Int, CarPlayLaneGuidanceUpdate>()

    private var latestSnapshot: CarPlayHudSnapshot = CarPlayHudSnapshot()

    fun currentSnapshot(): CarPlayHudSnapshot = synchronized(lock) { latestSnapshot }

    /**
     * 复位全部状态（CarPlay 断连、停服、切换设备或关闭 HUD 同步开关时调用）。
     * @return 若此前处于活跃导航态，返回清空态快照（需要下发给 HUD 清屏）；否则返回 null。
     */
    fun reset(): CarPlayHudSnapshot? = synchronized(lock) {
        val wasActive = latestSnapshot.active
        clearInternalLocked()
        latestSnapshot = CarPlayHudSnapshot()
        if (wasActive) latestSnapshot else null
    }

    /**
     * 处理 `0x5201 RouteGuidanceUpdate` 增量帧，返回本次产生的最新 HUD 快照（若状态无意义可返回 null）。
     */
    fun onRouteGuidanceUpdate(update: CarPlayRouteGuidanceUpdate): CarPlayHudSnapshot? = synchronized(lock) {
        if (!update.hasAnyField) return null

        // 若明确切入 NO_ROUTE 或 ARRIVED，立即终止本次导航、回到可建新导航的空闲态并触发 HUD 清屏
        if (update.guidanceState == CarPlayRouteGuidanceState.NO_ROUTE ||
            update.guidanceState == CarPlayRouteGuidanceState.ARRIVED
        ) {
            val wasActive = latestSnapshot.active
            clearInternalLocked()
            guidanceState = CarPlayRouteGuidanceState.NO_ROUTE
            latestSnapshot = CarPlayHudSnapshot()
            return if (wasActive) latestSnapshot else null
        }

        val nowMs = nowMillisProvider()
        update.guidanceState?.let { guidanceState = it }
        update.currentRoadName?.let { currentRoadName = it }
        update.destinationName?.let { destinationName = it }
        update.estimatedTimeOfArrivalSec?.let { estimatedTimeOfArrivalSec = it }
        update.timeRemainingSec?.let {
            timeRemainingSec = it
            timeRemainingAnchorMs = nowMs
        }
        update.distanceRemainingMeters?.let { distanceRemainingMeters = it }

        val prevDistanceToNextMeters = distanceToNextManeuverMeters
        // 防止只更新米数时被旧帧的 displayString/displayUnit 覆盖造成距离卡死
        if (update.distanceToNextManeuverMeters != null) {
            distanceToNextManeuverMeters = update.distanceToNextManeuverMeters
            if (update.distanceToNextManeuverDisplayString == null) {
                distanceToNextManeuverDisplayString = null
                distanceToNextManeuverDisplayUnit = null
            }
        }
        if (update.distanceToNextManeuverDisplayString != null) {
            distanceToNextManeuverDisplayString = update.distanceToNextManeuverDisplayString
            distanceToNextManeuverDisplayUnit = update.distanceToNextManeuverDisplayUnit
        } else if (update.distanceToNextManeuverDisplayUnit != null) {
            distanceToNextManeuverDisplayUnit = update.distanceToNextManeuverDisplayUnit
        }

        val prevManeuverIndex = currentManeuverIndex
        update.currentManeuverIndices?.let { indices ->
            currentManeuverIndex = indices.firstOrNull() ?: -1
        }
        val maneuverChanged = prevManeuverIndex >= 0 && currentManeuverIndex != prevManeuverIndex

        // 精准处理车道生命周期，防止“刚出现就秒消失”与“过完大路口长期粘连”两个极端：
        // 1) laneGuidanceTotalCount == 0 或偏航/加载重算：明确清空车道与索引；
        // 2) 收到显式 currentLaneGuidanceIndex：更新索引（遵循同帧 shownInApp，未带则自动恢复显示）；
        // 3) laneGuidanceTotalCount > 0 但省略 currentLaneGuidanceIndex 属于 iAP2 常规增量帧，绝不误清正在显示的车道！
        // 4) 驶过旧路口判定：仅当确实切换转向动作（含先切动作、后报距离的两帧拆分）且距离跃升 >150m 且未续订车道时，
        //    立刻撤下上一路口的旧车道（优先级高于沿用的 shownInApp=true）；同动作内的普通增量/定位纠偏绝不误清；
        // 5) 其余情况收到 laneGuidanceShownInApp == false 时隐藏展示但保留索引，切回 true 时秒恢复。
        val isReroutingOrLoading = update.guidanceState == CarPlayRouteGuidanceState.REROUTING ||
            update.guidanceState == CarPlayRouteGuidanceState.LOADING ||
            update.guidanceState == CarPlayRouteGuidanceState.LOCATING
        val distDeltaMeters = if (prevDistanceToNextMeters >= 0L && update.distanceToNextManeuverMeters != null) {
            update.distanceToNextManeuverMeters - prevDistanceToNextMeters
        } else {
            null
        }
        val passedJunctionOnManeuverChange = (maneuverChanged || pendingManeuverJumpClear) &&
            distDeltaMeters != null &&
            distDeltaMeters > MANEUVER_JUMP_CLEAR_THRESHOLD_METERS

        if (update.currentLaneGuidanceIndex != null || update.laneGuidanceTotalCount == 0 || isReroutingOrLoading) {
            pendingManeuverJumpClear = false
        } else if (maneuverChanged && update.distanceToNextManeuverMeters == null) {
            pendingManeuverJumpClear = true
        } else if (update.distanceToNextManeuverMeters != null) {
            pendingManeuverJumpClear = false
        }

        when {
            update.laneGuidanceTotalCount == 0 -> {
                currentLaneGuidanceIndex = -1
                laneGuidanceShownInApp = false
                laneGuidances.clear()
            }
            isReroutingOrLoading -> {
                currentLaneGuidanceIndex = -1
                laneGuidanceShownInApp = false
            }
            update.currentLaneGuidanceIndex != null -> {
                currentLaneGuidanceIndex = update.currentLaneGuidanceIndex
                laneGuidanceShownInApp = when (update.laneGuidanceShownInApp) {
                    false -> false
                    true -> true
                    null -> if (laneGuidanceShownInApp == false) null else laneGuidanceShownInApp
                }
            }
            passedJunctionOnManeuverChange -> {
                currentLaneGuidanceIndex = -1
                laneGuidanceShownInApp = false
            }
            update.laneGuidanceShownInApp == false -> {
                laneGuidanceShownInApp = false
            }
            update.laneGuidanceShownInApp == true -> {
                laneGuidanceShownInApp = true
            }
        }
        update.sourceName?.let { sourceName = it }

        // 部分第三方导航 App 可能在首帧省略 guidanceState 直接下发距离与 maneuverIndex：只要有有效转向索引即视为导航中
        if (guidanceState == CarPlayRouteGuidanceState.NO_ROUTE &&
            (currentManeuverIndex >= 0 || distanceToNextManeuverMeters > 0L)
        ) {
            guidanceState = CarPlayRouteGuidanceState.ROUTE_SET
        }

        rebuildSnapshotLocked()
    }

    /**
     * 处理 `0x5202 RouteGuidanceManeuverUpdate` 帧；若更新了当前激活的 maneuverIndex，立即触发新快照。
     */
    fun onManeuverUpdate(maneuver: CarPlayManeuverUpdate): CarPlayHudSnapshot? = synchronized(lock) {
        if (maneuver.index < 0) return null
        if (maneuver.index == 0) {
            maneuvers.clear()
        }
        if (maneuvers.size >= MAX_CACHED_ITEMS && !maneuvers.containsKey(maneuver.index)) {
            val oldest = maneuvers.keys.firstOrNull()
            if (oldest != null) maneuvers.remove(oldest)
        }
        maneuvers[maneuver.index] = maneuver
        if (guidanceState.isGuiding && currentManeuverIndex == maneuver.index) {
            return rebuildSnapshotLocked()
        }
        return null
    }

    /**
     * 处理 `0x5204 LaneGuidanceInformation` 帧；若命中当前激活的 laneIndex，立即刷新车道快照。
     */
    fun onLaneGuidanceUpdate(laneGuidance: CarPlayLaneGuidanceUpdate): CarPlayHudSnapshot? = synchronized(lock) {
        if (laneGuidance.index < 0) return null
        if (laneGuidance.index == 0) {
            // 预推下一段索引 0 时，保留当前正在展示的非 0 索引缓存，防止下一秒距离更新瞬间把车道打空
            val activeKey = currentLaneGuidanceIndex
            val activeCached = if (activeKey > 0) laneGuidances[activeKey] else null
            laneGuidances.clear()
            if (activeCached != null) {
                laneGuidances[activeKey] = activeCached
            }
        }
        if (laneGuidances.size >= MAX_CACHED_ITEMS && !laneGuidances.containsKey(laneGuidance.index)) {
            val oldest = laneGuidances.keys.firstOrNull { it != currentLaneGuidanceIndex } ?: laneGuidances.keys.firstOrNull()
            if (oldest != null) laneGuidances.remove(oldest)
        }
        laneGuidances[laneGuidance.index] = laneGuidance
        if (guidanceState.isGuiding && currentLaneGuidanceIndex == laneGuidance.index) {
            return rebuildSnapshotLocked()
        }
        return null
    }

    private fun rebuildSnapshotLocked(): CarPlayHudSnapshot? {
        if (!guidanceState.isGuiding) {
            val wasActive = latestSnapshot.active
            latestSnapshot = CarPlayHudSnapshot()
            return if (wasActive) latestSnapshot else null
        }

        val maneuver = if (currentManeuverIndex >= 0) maneuvers[currentManeuverIndex] else null
        val leftHandTraffic = maneuver?.drivingSide == 1
        val sameResolvedManeuver = currentManeuverIndex >= 0 && currentManeuverIndex == lastResolvedManeuverIndex
        val tbtArrowId = if (maneuver != null && maneuver.maneuverType >= 0) {
            val mapped = CarPlayTbtMapper.mapManeuverType(maneuver.maneuverType, leftHandTraffic = leftHandTraffic)
            if (mapped > 0) {
                lastResolvedManeuverIndex = currentManeuverIndex
                mapped
            } else {
                // 未知转向类型绝不伪造直行或沿用上一路口箭头：若此前有活跃指引则清屏
                val wasActive = latestSnapshot.active
                lastResolvedManeuverIndex = -1
                latestSnapshot = CarPlayHudSnapshot()
                return if (wasActive) latestSnapshot else null
            }
        } else {
            // 仅允许同一 maneuverIndex 的增量帧复用历史箭头；
            // 路口切换后若新 0x5202 尚未到达（正常乱序窗口通常为数十毫秒），严格对齐领克原厂 CpNaviApiImpl.updateRouteGuidance：
            // 跳过本次推送（return null）静待 0x5202 到达后原子刷新，既不将旧箭头错配给新路口距离，也不向 VHAL 误发 naviStatus=0 导致仪表卡片闪退！
            if (sameResolvedManeuver && latestSnapshot.active && latestSnapshot.tbtArrowId > 0) {
                latestSnapshot.tbtArrowId
            } else if (guidanceState == CarPlayRouteGuidanceState.REROUTING) {
                lastResolvedManeuverIndex = -1
                109
            } else {
                lastResolvedManeuverIndex = -1
                return null
            }
        }

        val nextRoad = when {
            maneuver != null && maneuver.afterManeuverRoadName.isNotBlank() -> maneuver.afterManeuverRoadName
            maneuver != null && maneuver.description.isNotBlank() -> maneuver.description
            currentRoadName.isNotBlank() -> currentRoadName
            destinationName.isNotBlank() -> destinationName
            else -> ""
        }

        val nextTurnMeters = distanceToNextManeuverMeters.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val (tbtDistVal, tbtDistUnit) = CarPlayTbtMapper.formatDisplayDistanceOrFallback(
            displayString = distanceToNextManeuverDisplayString,
            displayUnit = distanceToNextManeuverDisplayUnit,
            fallbackMeters = nextTurnMeters,
        )

        val nowMs = nowMillisProvider()
        val absEtaRemainSec = if (estimatedTimeOfArrivalSec > 0L) {
            ((estimatedTimeOfArrivalSec * 1_000L - nowMs) / 1_000L).coerceAtLeast(0L)
        } else {
            -1L
        }
        val anchoredRemainSec = if (timeRemainingSec > 0L) {
            val elapsedSec = if (timeRemainingAnchorMs > 0L) {
                ((nowMs - timeRemainingAnchorMs).coerceAtLeast(0L) / 1_000L)
            } else {
                0L
            }
            (timeRemainingSec - elapsedSec).coerceAtLeast(0L)
        } else {
            -1L
        }
        val remainSec = when {
            // 优先采用有效的绝对 ETA（不随增量距离帧向后漂移），否则使用带时间锚点扣减的剩余秒数
            absEtaRemainSec > 0L -> absEtaRemainSec.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            anchoredRemainSec > 0L -> anchoredRemainSec.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            else -> 0
        }
        val remainMeters = distanceRemainingMeters.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val etaStr = CarPlayTbtMapper.formatNaviEtaString(remainSec, nowMillis = nowMs)

        // 严格尊重 laneGuidanceShownInApp == false；混合车道结合当前转向动作映射为领克 08 原厂单向高亮白名单 ID
        val allowShowLane = laneGuidanceShownInApp != false
        val laneArrows = if (currentLaneGuidanceIndex >= 0 && allowShowLane) {
            val laneUpdate = laneGuidances[currentLaneGuidanceIndex]
            if (laneUpdate != null && laneUpdate.lanes.isNotEmpty()) {
                CarPlayTbtMapper.mapLaneGroupIconIds(
                    lanes = laneUpdate.lanes,
                    maneuverType = maneuver?.maneuverType ?: -1,
                )
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }

        val naviStatus = if (guidanceState == CarPlayRouteGuidanceState.REROUTING) 2 else 1
        val snap = CarPlayHudSnapshot(
            active = true,
            naviStatus = naviStatus,
            tbtArrowId = tbtArrowId,
            nextTurnDistValue = tbtDistVal,
            nextTurnDistUnit = tbtDistUnit,
            nextTurnMeters = nextTurnMeters,
            nextRoadName = nextRoad,
            currentRoadName = currentRoadName,
            remainDistanceMeters = remainMeters,
            remainTimeSeconds = remainSec,
            etaTimeString = etaStr,
            laneArrows = laneArrows,
            sourceName = sourceName,
            appleManeuverType = maneuver?.maneuverType ?: -1,
            leftHandTraffic = leftHandTraffic,
        )
        latestSnapshot = snap
        return snap
    }

    private fun clearInternalLocked() {
        guidanceState = CarPlayRouteGuidanceState.NO_ROUTE
        currentRoadName = ""
        destinationName = ""
        estimatedTimeOfArrivalSec = -1L
        timeRemainingSec = -1L
        timeRemainingAnchorMs = 0L
        distanceRemainingMeters = -1L
        distanceToNextManeuverMeters = -1L
        distanceToNextManeuverDisplayString = null
        distanceToNextManeuverDisplayUnit = null
        currentManeuverIndex = -1
        lastResolvedManeuverIndex = -1
        currentLaneGuidanceIndex = -1
        laneGuidanceShownInApp = null
        pendingManeuverJumpClear = false
        sourceName = ""
        maneuvers.clear()
        laneGuidances.clear()
    }

    companion object {
        private const val MAX_CACHED_ITEMS = 64
        /** 切换转向动作且到下一转向距离跃升超过该阈值（米）时，判定已驶过旧路口并主动撤下陈旧车道。 */
        private const val MANEUVER_JUMP_CLEAR_THRESHOLD_METERS = 150L
    }
}
