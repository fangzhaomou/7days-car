package com.qqmusic.car.carplay.navi

import androidx.compose.runtime.Immutable

/**
 * Apple iAP2 RouteGuidanceState (0x5201 param 0x01)，对齐领克原厂 `CpRouteGuidanceInfo`。
 */
enum class CarPlayRouteGuidanceState(val raw: Int) {
    NO_ROUTE(0),
    ROUTE_SET(1),
    ARRIVED(2),
    LOADING(3),
    LOCATING(4),
    REROUTING(5),
    PROCEED_TO_ROUTE(6);

    val isGuiding: Boolean
        get() = this == ROUTE_SET || this == REROUTING || this == PROCEED_TO_ROUTE || this == LOADING || this == LOCATING

    companion object {
        fun fromRaw(raw: Int): CarPlayRouteGuidanceState? = entries.firstOrNull { it.raw == raw }
    }
}

/**
 * Apple iAP2 RouteGuidance 距离显示单位 (0x5201 param 0x09 / 0x0C, 0x5202 param 0x07)。
 */
enum class CarPlayDistanceUnit(val raw: Int, val ipcpUnitLabel: String) {
    KM(0, "km"),
    MILES(1, "miles"),
    METERS(2, "m"),
    YARDS(3, "yards"),
    FEET(4, "ft");

    companion object {
        fun fromRaw(raw: Int): CarPlayDistanceUnit? = entries.firstOrNull { it.raw == raw }
    }
}

/**
 * Apple iAP2 `0x5201 RouteGuidanceUpdate` 增量帧模型。
 */
data class CarPlayRouteGuidanceUpdate(
    val componentIds: List<Int> = emptyList(),
    val guidanceState: CarPlayRouteGuidanceState? = null,
    val maneuverState: Int? = null,
    val currentRoadName: String? = null,
    val destinationName: String? = null,
    val estimatedTimeOfArrivalSec: Long? = null,
    val timeRemainingSec: Long? = null,
    val distanceRemainingMeters: Long? = null,
    val distanceRemainingDisplayString: String? = null,
    val distanceRemainingDisplayUnit: CarPlayDistanceUnit? = null,
    val distanceToNextManeuverMeters: Long? = null,
    val distanceToNextManeuverDisplayString: String? = null,
    val distanceToNextManeuverDisplayUnit: CarPlayDistanceUnit? = null,
    val currentManeuverIndices: List<Int>? = null,
    val maneuverCount: Int? = null,
    val guidanceShownInApp: Boolean? = null,
    val currentLaneGuidanceIndex: Int? = null,
    val laneGuidanceTotalCount: Int? = null,
    val laneGuidanceShownInApp: Boolean? = null,
    val sourceName: String? = null,
    val sourceSupportsRouteGuidance: Boolean? = null,
) {
    val hasAnyField: Boolean
        get() = guidanceState != null ||
            maneuverState != null ||
            currentRoadName != null ||
            destinationName != null ||
            estimatedTimeOfArrivalSec != null ||
            timeRemainingSec != null ||
            distanceRemainingMeters != null ||
            distanceRemainingDisplayString != null ||
            distanceRemainingDisplayUnit != null ||
            distanceToNextManeuverMeters != null ||
            distanceToNextManeuverDisplayString != null ||
            distanceToNextManeuverDisplayUnit != null ||
            currentManeuverIndices != null ||
            maneuverCount != null ||
            guidanceShownInApp != null ||
            currentLaneGuidanceIndex != null ||
            laneGuidanceTotalCount != null ||
            laneGuidanceShownInApp != null ||
            sourceName != null ||
            sourceSupportsRouteGuidance != null
}

/**
 * Apple iAP2 `0x5202 RouteGuidanceManeuverUpdate` 转向动作详情模型。
 */
data class CarPlayManeuverUpdate(
    val componentIds: List<Int> = emptyList(),
    val index: Int = -1,
    val description: String = "",
    val maneuverType: Int = -1,
    val afterManeuverRoadName: String = "",
    val distanceBetweenManeuverMeters: Long = 0L,
    val distanceBetweenManeuverDisplayString: String = "",
    val distanceBetweenManeuverDisplayUnit: CarPlayDistanceUnit? = null,
    val drivingSide: Int = 0, // 0 = 右行(中国左舵)，1 = 左行(英日右舵)
    val junctionType: Int = 0,
)

/**
 * Apple iAP2 `0x5204 LaneGuidanceInformation` 内部单条车道信息（子 TLV 0x0002）。
 */
data class CarPlayLaneInfo(
    val index: Int = 0,
    /** -1 = 未显式下发, 0 = NotGood, 1 = Good, 2 = Preferred */
    val status: Int = 0,
    /** 车道允许方向角度列表（有符号 int16，0°=直行，-90°=左转，+90°=右转，±180°=掉头） */
    val angles: List<Int> = emptyList(),
    /** 推荐高亮方向角度（可选） */
    val highlightAngle: Int? = null,
) {
    companion object {
        const val STATUS_UNSPECIFIED = -1
    }
}

/**
 * Apple iAP2 `0x5204 LaneGuidanceInformation` 完整帧模型。
 */
data class CarPlayLaneGuidanceUpdate(
    val componentId: Int = 0,
    val index: Int = -1,
    val lanes: List<CarPlayLaneInfo> = emptyList(),
    val description: String = "",
)

/**
 * 汇总后可推送给领克 08 AR-HUD 与 12.3" 液晶仪表的强不可变导航快照。
 */
@Immutable
data class CarPlayHudSnapshot(
    /** true 表示 CarPlay 正在活动导航；false 表示非导航/已结束（需清空 HUD）。 */
    val active: Boolean = false,
    /** IPCP NaviTBTInfo.naviStatus: 0=未导航, 1=导航中, 2=偏航重算 */
    val naviStatus: Int = 0,
    /** 领克仪表/HUD TBT 转向图标 ID（102..206，0 表示无） */
    val tbtArrowId: Int = 0,
    /** 距下个路口显示距离定点数（对齐 IPCPFormat：米原值，公里×10，英里×100） */
    val nextTurnDistValue: Int = 0,
    /** 距下个路口距离单位编码（0=m, 1=km(×10), 2=yard, 3=mile(×100), 4=ft, 5=km(×100)） */
    val nextTurnDistUnit: Int = 0,
    /** 距下个路口米数（便于日志与诊断展示） */
    val nextTurnMeters: Int = 0,
    /** 下一个进入道路名或动作描述 */
    val nextRoadName: String = "",
    /** 当前所在道路名 */
    val currentRoadName: String = "",
    /** 总剩余距离（米） */
    val remainDistanceMeters: Int = 0,
    /** 总剩余时间（秒） */
    val remainTimeSeconds: Int = 0,
    /** 到达时间显示字符串（如 `14:35 到达`） */
    val etaTimeString: String = "",
    /** 领克标准车道箭头图标 ID 数组（左到右，空列表表示不显示车道线） */
    val laneArrows: List<Int> = emptyList(),
    /** 来源地图名称（如 Apple Maps / 高德地图 / 百度地图） */
    val sourceName: String = "",
    /** 原始 Apple ManeuverType (0..53) */
    val appleManeuverType: Int = -1,
    /** 是否属于左行区域（英国/日本等，中国大陆为 false） */
    val leftHandTraffic: Boolean = false,
    /** 当前激活的转向动作索引（诊断日志用） */
    val activeManeuverIndex: Int = -1,
    /** 当前激活的车道组索引（诊断日志用） */
    val activeLaneGuidanceIndex: Int = -1,
    /** 最近一次车道被清空的原因标签（诊断日志用） */
    val laneClearReason: String = "",
) {
    /** 供日志去重使用的精确诊断键（包含实际车道 ID 列表、动作/车道索引与清理原因）。 */
    fun toDiagnosticLogKey(): String =
        "$active|$naviStatus|$tbtArrowId|$nextTurnDistValue/$nextTurnDistUnit|$nextRoadName|" +
            "manIdx=$activeManeuverIndex|laneIdx=$activeLaneGuidanceIndex|lanes=$laneArrows|clear=$laneClearReason"

    /** 便于设置页与日志展示的简短导航摘要。 */
    fun toBriefSummary(): String {
        if (!active) return "待命中（CarPlay 未在导航）"
        val distText = when (nextTurnDistUnit) {
            0 -> "${nextTurnDistValue}m"
            1 -> "${nextTurnDistValue / 10}.${nextTurnDistValue % 10}km"
            5 -> "${nextTurnDistValue / 100}.${(nextTurnDistValue % 100).toString().padStart(2, '0')}km"
            2 -> "${nextTurnDistValue}yd"
            3 -> "${nextTurnDistValue / 100}.${(nextTurnDistValue % 100).toString().padStart(2, '0')}mi"
            4 -> "${nextTurnDistValue}ft"
            else -> "${nextTurnMeters}m"
        }
        val road = nextRoadName.ifBlank { currentRoadName.ifBlank { "前方路口" } }
        val src = sourceName.ifBlank { "CarPlay" }
        val laneTag = if (laneArrows.isNotEmpty()) " · ${laneArrows.size}车道" else ""
        val etaTag = if (etaTimeString.isNotBlank()) " · $etaTimeString" else ""
        return "[$src] $distText → $road (TBT=$tbtArrowId$laneTag$etaTag)"
    }
}
