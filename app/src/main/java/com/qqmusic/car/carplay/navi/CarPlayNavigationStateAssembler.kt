package com.qqmusic.car.carplay.navi

import java.util.LinkedHashMap
import kotlin.math.abs

/**
 * CarPlay iAP2 导航三路增量消息 (`0x5201` 路由指引 + `0x5202` 转向动作 + `0x5204` 车道指引) 状态汇聚器：
 * - 正确处理 iOS 增量更新（单帧只更新距离时保留当前路名、转向索引、来源地图名）；
 * - 兼容 `0x5202` / `0x5204` 晚于 `0x5201` 到达的乱序场景：新动作或新车道命中当前索引时立即重算并输出新快照；
 * - 严格分离“当前正在展示的车道组”与“待激活批次缓存”，绑定车道归属动作，避免动作刚切换就拿新动作误重算旧车道；
 * - 同时支持“先切动作后报距离”和“先距离跃升后切动作”两种过路口帧序及短距连续路口清理；
 * - 偏航重算/加载期间隔离旧路线缓存并阻止展示旧车道，允许预加载新路线车道并在恢复 `ROUTE_SET` 后展示；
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
    private var lastResolvedManeuver: CarPlayManeuverUpdate? = null

    private var currentLaneGuidanceIndex: Int = -1
    private var laneGuidanceTotalCount: Int = -1
    private var laneGuidanceShownInApp: Boolean? = null
    private var activeLaneGuidance: CarPlayLaneGuidanceUpdate? = null
    private var laneBoundManeuverIndex: Int = -1
    private var laneBoundManeuverType: Int = -1
    private var laneConfirmedAtDistanceMeters: Long = -1L
    private var lastLaneClearReason: String = ""

    private var routeGuidanceFrameSeq: Long = 0L
    private var pendingManeuverJumpClear: Boolean = false
    private var pendingManeuverJumpBaseMeters: Long = -1L
    private var pendingManeuverJumpDeadlineSeq: Long = 0L
    private var recentDistanceJumpSeq: Long = 0L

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

        routeGuidanceFrameSeq += 1L
        val nowMs = nowMillisProvider()
        val wasTransientState = isTransientGuidanceState(guidanceState)
        update.guidanceState?.let { guidanceState = it }
        val isTransientState = isTransientGuidanceState(guidanceState)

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

        // 进入偏航重算/加载/定位暂态时，彻底隔离并清空旧路线车道缓存；
        // 但同帧或暂态期间收到的新路线预加载车道索引允许暂存，待恢复 ROUTE_SET 时直接呈现。
        if (!wasTransientState && isTransientState) {
            clearLaneStateLocked(clearCache = true, reason = "transient_${guidanceState.name.lowercase()}")
            clearJumpTrackersLocked()
        }

        // 记录“距离先跃升、动作后切换”的短窗观测：同帧未切动作且未显式续订车道时，若出现过路口特征距离跃升，记下帧号
        val sameFrameDistanceJump = update.distanceToNextManeuverMeters != null &&
            isJunctionDistanceJump(prevDistanceToNextMeters, update.distanceToNextManeuverMeters)
        if (!maneuverChanged &&
            !pendingManeuverJumpClear &&
            update.currentLaneGuidanceIndex == null &&
            sameFrameDistanceJump
        ) {
            recentDistanceJumpSeq = routeGuidanceFrameSeq
        }

        val hasUnconsumedRecentJump = recentDistanceJumpSeq > 0L &&
            (routeGuidanceFrameSeq - recentDistanceJumpSeq) <= RECENT_JUMP_FRAME_WINDOW

        // 判断“动作切换 + 过路口距离跃升”（同时支持同帧、先切动作后报距离、先距离跃升后切动作、短距离连续路口）
        var passedJunctionOnManeuverChange = false
        if (update.currentLaneGuidanceIndex != null || update.laneGuidanceTotalCount == 0 || isTransientState) {
            clearJumpTrackersLocked()
        } else if (maneuverChanged) {
            when {
                sameFrameDistanceJump -> {
                    passedJunctionOnManeuverChange = true
                    clearJumpTrackersLocked()
                }
                hasUnconsumedRecentJump -> {
                    passedJunctionOnManeuverChange = true
                    clearJumpTrackersLocked()
                }
                update.distanceToNextManeuverMeters == null -> {
                    // 先切动作、距离在后续帧到达：以切换前最后一帧距离为基准，容忍微抖等待最多 3 帧
                    pendingManeuverJumpClear = true
                    pendingManeuverJumpBaseMeters = prevDistanceToNextMeters
                    pendingManeuverJumpDeadlineSeq = routeGuidanceFrameSeq + PENDING_JUMP_WAIT_FRAMES
                }
                else -> {
                    // 动作切换且同帧已给出新距离，但并非过路口跃升（如路口前动作细化、距离继续缩短）
                    clearJumpTrackersLocked()
                }
            }
        } else if (pendingManeuverJumpClear) {
            val newDist = update.distanceToNextManeuverMeters
            if (newDist != null) {
                if (isJunctionDistanceJump(pendingManeuverJumpBaseMeters, newDist)) {
                    passedJunctionOnManeuverChange = true
                    clearJumpTrackersLocked()
                } else {
                    val dropFromBase = if (pendingManeuverJumpBaseMeters >= 0L) {
                        pendingManeuverJumpBaseMeters - newDist
                    } else {
                        Long.MAX_VALUE
                    }
                    // 轻微定位修正/抖动不提前取消等待；仅明确持续接近或超过等待窗口才取消
                    val isSmallJitter = pendingManeuverJumpBaseMeters >= 0L &&
                        abs(newDist - pendingManeuverJumpBaseMeters) <= JITTER_TOLERANCE_METERS &&
                        routeGuidanceFrameSeq <= pendingManeuverJumpDeadlineSeq
                    if (!isSmallJitter || dropFromBase > JITTER_TOLERANCE_METERS) {
                        clearJumpTrackersLocked()
                    }
                }
            } else if (routeGuidanceFrameSeq > pendingManeuverJumpDeadlineSeq) {
                clearJumpTrackersLocked()
            }
        }

        // 记录/刷新车道总数元数据
        val incomingTotalCount = update.laneGuidanceTotalCount
        if (incomingTotalCount != null) {
            laneGuidanceTotalCount = incomingTotalCount
        }

        val prevLaneIndex = currentLaneGuidanceIndex
        // 同 maneuver 长直路经过多个中间路口时：若距离上次明确确认车道已前进 >=400m 且距下个转向动作仍 >400m，
        // 此时收到携带车道总数元数据却不再续订 currentLaneGuidanceIndex / shownInApp=true 的帧，判定已离开中间路口并清旧车道
        val passedIntermediateJunctionSameManeuver = !maneuverChanged &&
            !isTransientState &&
            currentLaneGuidanceIndex >= 0 &&
            update.currentLaneGuidanceIndex == null &&
            update.laneGuidanceShownInApp != true &&
            incomingTotalCount != null &&
            incomingTotalCount > 0 &&
            update.distanceToNextManeuverMeters != null &&
            laneConfirmedAtDistanceMeters > 0L &&
            update.distanceToNextManeuverMeters > INTERMEDIATE_JUNCTION_FAR_TURN_METERS &&
            (laneConfirmedAtDistanceMeters - update.distanceToNextManeuverMeters) >= INTERMEDIATE_JUNCTION_TRAVEL_METERS

        // 判断车道总数缩减导致旧索引越界失效
        val laneIndexOutOfRangeByTotal = incomingTotalCount != null &&
            incomingTotalCount > 0 &&
            update.currentLaneGuidanceIndex == null &&
            currentLaneGuidanceIndex >= incomingTotalCount

        when {
            incomingTotalCount == 0 -> {
                clearLaneStateLocked(clearCache = true, reason = "total_count_zero")
            }
            update.currentLaneGuidanceIndex != null -> {
                val newLaneIdx = update.currentLaneGuidanceIndex
                if (laneGuidanceTotalCount > 0 && newLaneIdx >= laneGuidanceTotalCount) {
                    clearLaneStateLocked(clearCache = false, reason = "index_out_of_range")
                } else {
                    val isNewLaneIndex = newLaneIdx != prevLaneIndex
                    currentLaneGuidanceIndex = newLaneIdx
                    // 相同索引省略 shownInApp 时严格继承原显隐态（不会将已隐藏 false 误翻为显示）；
                    // 切换到新索引且省略 shownInApp 时才自动解除隐藏。
                    laneGuidanceShownInApp = when (update.laneGuidanceShownInApp) {
                        false -> false
                        true -> true
                        null -> if (isNewLaneIndex && laneGuidanceShownInApp == false) null else laneGuidanceShownInApp
                    }
                    // 手机显式激活/续订该索引时，从收件箱提交最新缓存到 activeLaneGuidance
                    val cached = laneGuidances[newLaneIdx]
                    if (cached != null) {
                        activeLaneGuidance = cached
                    } else if (isNewLaneIndex) {
                        activeLaneGuidance = null
                    }
                    bindLaneToCurrentManeuverLocked()
                    if (distanceToNextManeuverMeters >= 0L) {
                        laneConfirmedAtDistanceMeters = distanceToNextManeuverMeters
                    }
                    lastLaneClearReason = ""
                }
            }
            passedJunctionOnManeuverChange -> {
                clearLaneStateLocked(clearCache = false, reason = "maneuver_junction_jump")
            }
            laneIndexOutOfRangeByTotal -> {
                clearLaneStateLocked(clearCache = false, reason = "total_count_shrunk")
            }
            passedIntermediateJunctionSameManeuver -> {
                clearLaneStateLocked(clearCache = false, reason = "same_maneuver_intermediate_junction")
            }
            update.laneGuidanceShownInApp == false -> {
                laneGuidanceShownInApp = false
                lastLaneClearReason = "shown_in_app_false"
            }
            update.laneGuidanceShownInApp == true -> {
                laneGuidanceShownInApp = true
                if (distanceToNextManeuverMeters >= 0L) {
                    laneConfirmedAtDistanceMeters = distanceToNextManeuverMeters
                }
                lastLaneClearReason = ""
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
            // 预推下一段动作索引 0 时，保留当前正在使用的非 0 索引动作，防止主箭头复用旧值却丢失 maneuverType 与路名
            val activeKey = currentManeuverIndex
            val activeCached = if (activeKey > 0) maneuvers[activeKey] else null
            maneuvers.clear()
            if (activeCached != null) {
                maneuvers[activeKey] = activeCached
            }
        }
        if (maneuvers.size >= MAX_CACHED_ITEMS && !maneuvers.containsKey(maneuver.index)) {
            val oldest = maneuvers.keys.firstOrNull { it != currentManeuverIndex } ?: maneuvers.keys.firstOrNull()
            if (oldest != null) maneuvers.remove(oldest)
        }
        maneuvers[maneuver.index] = maneuver
        if (laneBoundManeuverIndex == maneuver.index && laneBoundManeuverType < 0 && maneuver.maneuverType >= 0) {
            laneBoundManeuverType = maneuver.maneuverType
        }
        if (guidanceState.isGuiding && currentManeuverIndex == maneuver.index) {
            return rebuildSnapshotLocked()
        }
        return null
    }

    /**
     * 处理 `0x5204 LaneGuidanceInformation` 帧；将待激活缓存与正在展示的车道组分离，避免乱序或预推索引 0 误伤现有车道。
     */
    fun onLaneGuidanceUpdate(laneGuidance: CarPlayLaneGuidanceUpdate): CarPlayHudSnapshot? = synchronized(lock) {
        if (laneGuidance.index < 0) return null
        if (laneGuidances.size >= MAX_CACHED_ITEMS && !laneGuidances.containsKey(laneGuidance.index)) {
            val oldest = laneGuidances.keys.firstOrNull { it != currentLaneGuidanceIndex } ?: laneGuidances.keys.firstOrNull()
            if (oldest != null) laneGuidances.remove(oldest)
        }
        laneGuidances[laneGuidance.index] = laneGuidance

        if (currentLaneGuidanceIndex != laneGuidance.index) {
            return null
        }

        // 若正在展示索引 0 的已确认车道且未处于动作切换待确认期，再次收到内容不同的 index=0 视为下一批预推，
        // 仅暂存至 laneGuidances[0]，待 0x5201 显式续订 currentLaneGuidanceIndex=0 时再切换，不提前篡改当前车道。
        val isPrefetchOverwriteOfActiveZero = laneGuidance.index == 0 &&
            activeLaneGuidance != null &&
            !pendingManeuverJumpClear &&
            !isTransientGuidanceState(guidanceState) &&
            laneBoundManeuverIndex == currentManeuverIndex
        if (isPrefetchOverwriteOfActiveZero) {
            return null
        }

        // 命中当前等待展示或动作切换后的新车道组：提交生效并取消旧路口过境清理挂起
        activeLaneGuidance = laneGuidance
        if (pendingManeuverJumpClear) {
            clearJumpTrackersLocked()
        }
        bindLaneToCurrentManeuverLocked()
        if (distanceToNextManeuverMeters >= 0L) {
            laneConfirmedAtDistanceMeters = distanceToNextManeuverMeters
        }
        lastLaneClearReason = ""

        if (guidanceState.isGuiding && !isTransientGuidanceState(guidanceState)) {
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

        val isTransientState = isTransientGuidanceState(guidanceState)
        val cachedManeuver = if (currentManeuverIndex >= 0) maneuvers[currentManeuverIndex] else null
        val sameResolvedManeuver = currentManeuverIndex >= 0 && currentManeuverIndex == lastResolvedManeuverIndex
        val effectiveManeuver = cachedManeuver ?: if (sameResolvedManeuver) lastResolvedManeuver else null
        val leftHandTraffic = effectiveManeuver?.drivingSide == 1

        // 提前算出本帧允许显示的车道集合：这样即使正在等待新 0x5202 到达，也能立刻下发明确的“撤销旧车道”更新
        val effectiveLaneArrows = computeEffectiveLaneArrowsLocked(
            isTransientState = isTransientState,
            currentManeuverType = effectiveManeuver?.maneuverType ?: -1,
        )

        val tbtArrowId = if (effectiveManeuver != null && effectiveManeuver.maneuverType >= 0) {
            val mapped = CarPlayTbtMapper.mapManeuverType(effectiveManeuver.maneuverType, leftHandTraffic = leftHandTraffic)
            if (mapped > 0) {
                lastResolvedManeuverIndex = currentManeuverIndex
                lastResolvedManeuver = effectiveManeuver
                mapped
            } else {
                // 未知转向类型绝不伪造直行或沿用上一路口箭头：若此前有活跃指引则清屏
                val wasActive = latestSnapshot.active
                lastResolvedManeuverIndex = -1
                lastResolvedManeuver = null
                latestSnapshot = CarPlayHudSnapshot()
                return if (wasActive) latestSnapshot else null
            }
        } else {
            // 仅允许同一 maneuverIndex 的增量帧复用历史箭头；
            // 路口切换后若新 0x5202 尚未到达（正常乱序窗口通常为数十毫秒）：
            // - 若本帧已明确撤销了上一帧仍在显示的车道（如 totalCount=0 / shownInApp=false / 过路口 / 重算），
            //   立即发出仅清空车道的快照更新（保持原 TBT 卡片不闪退），绝不吞掉撤销车道指令！
            // - 否则静默等待新 0x5202 到达后原子刷新。
            if (sameResolvedManeuver && latestSnapshot.active && latestSnapshot.tbtArrowId > 0) {
                latestSnapshot.tbtArrowId
            } else if (guidanceState == CarPlayRouteGuidanceState.REROUTING) {
                lastResolvedManeuverIndex = -1
                lastResolvedManeuver = null
                109
            } else {
                lastResolvedManeuverIndex = -1
                lastResolvedManeuver = null
                if (latestSnapshot.active && latestSnapshot.laneArrows.isNotEmpty() && effectiveLaneArrows.isEmpty()) {
                    val laneClearedSnap = latestSnapshot.copy(
                        laneArrows = emptyList(),
                        activeLaneGuidanceIndex = -1,
                        laneClearReason = lastLaneClearReason.ifBlank { "lane_revoked_while_waiting_maneuver" },
                    )
                    latestSnapshot = laneClearedSnap
                    return laneClearedSnap
                }
                return null
            }
        }

        val nextRoad = when {
            effectiveManeuver != null && effectiveManeuver.afterManeuverRoadName.isNotBlank() ->
                effectiveManeuver.afterManeuverRoadName
            effectiveManeuver != null && effectiveManeuver.description.isNotBlank() ->
                effectiveManeuver.description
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
            laneArrows = effectiveLaneArrows,
            sourceName = sourceName,
            appleManeuverType = effectiveManeuver?.maneuverType ?: -1,
            leftHandTraffic = leftHandTraffic,
            activeManeuverIndex = currentManeuverIndex,
            activeLaneGuidanceIndex = if (effectiveLaneArrows.isNotEmpty()) currentLaneGuidanceIndex else -1,
            laneClearReason = if (effectiveLaneArrows.isEmpty()) lastLaneClearReason else "",
        )
        latestSnapshot = snap
        return snap
    }

    private fun computeEffectiveLaneArrowsLocked(
        isTransientState: Boolean,
        currentManeuverType: Int,
    ): List<Int> {
        if (isTransientState) return emptyList()
        if (currentLaneGuidanceIndex < 0 || laneGuidanceShownInApp == false) return emptyList()
        val laneUpdate = activeLaneGuidance ?: laneGuidances[currentLaneGuidanceIndex]?.also { activeLaneGuidance = it }
        if (laneUpdate == null || laneUpdate.lanes.isEmpty()) return emptyList()

        // 动作已切换到新路口、但旧车道尚未续订或清理时，沿用旧车道确认时绑定的动作类型，绝不拿新动作重算旧车道高亮！
        val laneManeuverType = if (laneBoundManeuverIndex >= 0 && laneBoundManeuverIndex != currentManeuverIndex) {
            laneBoundManeuverType
        } else {
            if (currentManeuverType >= 0) {
                laneBoundManeuverIndex = currentManeuverIndex
                laneBoundManeuverType = currentManeuverType
                currentManeuverType
            } else {
                laneBoundManeuverType
            }
        }
        return CarPlayTbtMapper.mapLaneGroupIconIds(
            lanes = laneUpdate.lanes,
            maneuverType = laneManeuverType,
        )
    }

    private fun bindLaneToCurrentManeuverLocked() {
        laneBoundManeuverIndex = currentManeuverIndex
        laneBoundManeuverType = resolveManeuverTypeForIndexLocked(currentManeuverIndex)
    }

    private fun resolveManeuverTypeForIndexLocked(maneuverIndex: Int): Int {
        if (maneuverIndex < 0) return -1
        maneuvers[maneuverIndex]?.let { if (it.maneuverType >= 0) return it.maneuverType }
        if (maneuverIndex == lastResolvedManeuverIndex) {
            lastResolvedManeuver?.let { if (it.maneuverType >= 0) return it.maneuverType }
        }
        return -1
    }

    private fun clearLaneStateLocked(clearCache: Boolean, reason: String) {
        currentLaneGuidanceIndex = -1
        laneGuidanceShownInApp = false
        activeLaneGuidance = null
        laneBoundManeuverIndex = -1
        laneBoundManeuverType = -1
        laneConfirmedAtDistanceMeters = -1L
        lastLaneClearReason = reason
        if (clearCache) {
            laneGuidanceTotalCount = -1
            laneGuidances.clear()
        }
    }

    private fun clearJumpTrackersLocked() {
        pendingManeuverJumpClear = false
        pendingManeuverJumpBaseMeters = -1L
        pendingManeuverJumpDeadlineSeq = 0L
        recentDistanceJumpSeq = 0L
    }

    private fun isTransientGuidanceState(state: CarPlayRouteGuidanceState): Boolean =
        state == CarPlayRouteGuidanceState.REROUTING ||
            state == CarPlayRouteGuidanceState.LOADING ||
            state == CarPlayRouteGuidanceState.LOCATING

    private fun isJunctionDistanceJump(fromMeters: Long, toMeters: Long): Boolean {
        if (fromMeters < 0L || toMeters < 0L) return false
        val delta = toMeters - fromMeters
        if (delta >= MANEUVER_JUMP_CLEAR_THRESHOLD_METERS) return true
        // 城市短距离连续路口（如前路口剩 <=60m，驶过后下一路口距离 70m..150m，跃升 >=40m）
        return fromMeters <= SHORT_JUNCTION_APPROACH_METERS &&
            delta >= SHORT_JUNCTION_MIN_DELTA_METERS &&
            toMeters >= SHORT_JUNCTION_MIN_NEXT_METERS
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
        lastResolvedManeuver = null
        currentLaneGuidanceIndex = -1
        laneGuidanceTotalCount = -1
        laneGuidanceShownInApp = null
        activeLaneGuidance = null
        laneBoundManeuverIndex = -1
        laneBoundManeuverType = -1
        laneConfirmedAtDistanceMeters = -1L
        lastLaneClearReason = ""
        routeGuidanceFrameSeq = 0L
        clearJumpTrackersLocked()
        sourceName = ""
        maneuvers.clear()
        laneGuidances.clear()
    }

    companion object {
        private const val MAX_CACHED_ITEMS = 64
        /** 切换转向动作且到下一转向距离跃升达到该阈值（米）时，判定已驶过旧路口并主动撤下陈旧车道。 */
        private const val MANEUVER_JUMP_CLEAR_THRESHOLD_METERS = 150L
        /** 短距离连续路口判定：旧路口已逼近 <=60m，驶过后距离回升 >=40m 且新路口距离 >=70m。 */
        private const val SHORT_JUNCTION_APPROACH_METERS = 60L
        private const val SHORT_JUNCTION_MIN_DELTA_METERS = 40L
        private const val SHORT_JUNCTION_MIN_NEXT_METERS = 70L
        /** 距离跃升与动作切换拆帧的关联窗口（帧数）与轻微定位抖动容忍（米）。 */
        private const val RECENT_JUMP_FRAME_WINDOW = 3L
        private const val PENDING_JUMP_WAIT_FRAMES = 3L
        private const val JITTER_TOLERANCE_METERS = 25L
        /** 同一 maneuver 长直路经过中间路口时，自上次确认车道前进 >=400m 且距下个转向仍 >400m 时响应元数据清理。 */
        private const val INTERMEDIATE_JUNCTION_TRAVEL_METERS = 400L
        private const val INTERMEDIATE_JUNCTION_FAR_TURN_METERS = 400L
    }
}
