package com.qqmusic.car.carplay.navi

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * 领克 08 AR-HUD / 液晶仪表导航卡片模板风格（对应 `IpcpProtobuf.NaviTBTInfo.naviAppType`）。
 */
enum class HudNaviCardStyle(
    val storageValue: String,
    val naviAppType: Int,
    val shortLabel: String,
    val description: String,
) {
    NATIVE_FULL(
        storageValue = "native_full",
        naviAppType = 0,
        shortLabel = "原生完整卡片 (0) · 推荐",
        description = "以领克原生导航模板下发（naviAppType=0），实测支持明暗复合车道箭头、标准间距排版，且可与原车高德后台巡航红绿灯共存",
    ),
    CARPLAY_OEM(
        storageValue = "carplay_oem",
        naviAppType = 1,
        shortLabel = "CarPlay 原厂样式 (1)",
        description = "以领克原厂 CarPlay 精简模板下发（naviAppType=1），实测领克 08 仪表会降级为纯白单向车道箭头并可能隐藏原车巡航红绿灯，仅作对比备选",
    ),
    ;

    companion object {
        fun fromStorage(raw: String?): HudNaviCardStyle =
            entries.firstOrNull { it.storageValue == raw } ?: NATIVE_FULL
    }
}

/**
 * 实验性功能：12.3" 液晶仪表盘 CarPlay 实时地图目标外部显示通道。
 */
enum class ClusterDisplayTarget(
    val storageValue: String,
    val preferredDisplayId: Int?,
    val shortLabel: String,
) {
    AUTO("auto", null, "自动首选 (10→11)"),
    DISPLAY_10("display_10", 10, "Display 10"),
    DISPLAY_11("display_11", 11, "Display 11"),
    ;

    companion object {
        fun fromStorage(raw: String?): ClusterDisplayTarget =
            entries.firstOrNull { it.storageValue == raw } ?: AUTO
    }
}

/**
 * 实验性功能：Apple CarPlay AltScreen（12.3" 仪表盘副屏）地图视图 URL 模式。
 */
enum class ClusterMapUrlMode(
    val storageValue: String,
    val initialUrl: String,
    val shortLabel: String,
    val description: String,
) {
    MAP_ONLY(
        storageValue = "map_only",
        initialUrl = "maps:/car/instrumentcluster/map",
        shortLabel = "纯实时地图",
        description = "对应领克 carplay.ini 默认值（maps:/car/instrumentcluster/map），仅展示沉浸式实时导航地图画面",
    ),
    FULL_CLUSTER(
        storageValue = "full_cluster",
        initialUrl = "maps:/car/instrumentcluster",
        shortLabel = "地图 + 指引卡片",
        description = "完整仪表视图（maps:/car/instrumentcluster），同时展示实时地图与苹果仪表盘转向指引卡片",
    ),
    ;

    companion object {
        fun fromStorage(raw: String?): ClusterMapUrlMode =
            entries.firstOrNull { it.storageValue == raw } ?: MAP_ONLY
    }
}

/**
 * 领克 08（DX11）Master 芯片 AR-HUD 与 12.3" 液晶仪表 IPCP Protobuf 零依赖线编码器。
 * 字段编号与线类型 1:1 对齐领克 `ECarXClusterService` `ecarx.cluster.protobuf.ipcp.nano.IpcpProtobuf`：
 * - `VENDOR_NAVI_TBT_INFO`             = `561017982` (`0x2170747E`)
 * - `VENDOR_NAVI_ETA_INFO`             = `561017984` (`0x21707480`)
 * - `VENDOR_NAVI_LANE_INFO`            = `561017985` (`0x21707481`)
 * - `VENDOR_PROJECTION_SCREEN_REQ`     = `561018172` (`0x2170753C`)
 * - `VENDOR_PROJECTION_SCREEN_INFO`    = `561018173` (`0x2170753D`)
 * - `VENDOR_FUNC_PROJECTION_EXCLUSION` = `557872607`
 * - `SETTING_FUNC_DIM_DISPLAY_MODE`    = `557872294`
 */
object LynkIpcpNaviProto {
    const val PROP_VENDOR_NAVI_TBT_INFO = 561_017_982          // 0x2170747E
    const val PROP_VENDOR_NAVI_ETA_INFO = 561_017_984          // 0x21707480
    const val PROP_VENDOR_NAVI_LANE_INFO = 561_017_985         // 0x21707481
    const val PROP_VENDOR_PROJECTION_SCREEN_REQ = 561_018_172  // 0x2170753C
    const val PROP_VENDOR_PROJECTION_SCREEN_INFO = 561_018_173 // 0x2170753D
    const val PROP_VENDOR_FUNC_PROJECTION_EXCLUSION = 557_872_607
    const val PROP_SETTING_FUNC_DIM_DISPLAY_MODE = 557_872_294

    /** 对齐领克原厂高德/百度原生完整卡片样式 */
    const val NAVI_APP_TYPE_NATIVE_FULL = 0

    /** 对齐 `IPCPFormat.formatNaviMapType("com.ecarx.carplay".hashCode()) == 1` */
    const val NAVI_APP_TYPE_CARPLAY = 1

    /** 对齐 `CustomNaviShare.setIPCPDimScreenShare` 的 `VENDOR_FUNC_PROJECTION_EXCLUSION` 取值 */
    const val PROJECTION_EXCLUSION_ENABLE = 1
    const val PROJECTION_EXCLUSION_DISABLE = 2

    /** 对齐领克原厂 `NaviWrapper.kt` 中 `GuidingInfoModel.setRoadType(7)` */
    const val ROAD_TYPE_CARPLAY_DEFAULT = 7

    private const val WIRE_VARINT = 0
    private const val WIRE_FIXED64 = 1
    private const val WIRE_LENGTH_DELIMITED = 2

    /**
     * 编码 `IpcpProtobuf.NaviTBTInfo`（全部 17 个字段按 Nano Protobuf `writeTo` 顺序完整写出）。
     */
    fun encodeNaviTbtInfo(
        naviStatus: Int,
        tbtArrow: Int,
        tbtDist: Int,
        tbtDistUnit: Int,
        roadName: String,
        roadType: Int = ROAD_TYPE_CARPLAY_DEFAULT,
        guidePointType: Int = 0,
        guideEnterLgt: Double = -1.0,
        guideEnterLat: Double = -1.0,
        guideExitLgt: Double = -1.0,
        guideExitLat: Double = -1.0,
        naviAppType: Int = NAVI_APP_TYPE_CARPLAY,
        roadImgStatus: Int = 0,
        trafficLightStatus: Int = 0,
        crossManeuverId: Int = 0,
        lightCountDown: Int = 0,
        waitRoundCount: Int = 0,
    ): ByteArray {
        val out = ByteArrayOutputStream(96)
        writeInt32(out, 1, naviStatus)
        writeInt32(out, 2, tbtArrow)
        writeInt32(out, 3, tbtDist)
        writeInt32(out, 4, tbtDistUnit)
        writeString(out, 5, roadName)
        writeInt32(out, 6, roadType)
        writeInt32(out, 7, guidePointType)
        writeDouble(out, 8, guideEnterLgt)
        writeDouble(out, 9, guideEnterLat)
        writeDouble(out, 10, guideExitLgt)
        writeDouble(out, 11, guideExitLat)
        writeInt32(out, 12, naviAppType)
        writeInt32(out, 13, roadImgStatus)
        writeInt32(out, 14, trafficLightStatus)
        writeInt32(out, 15, crossManeuverId)
        writeInt32(out, 16, lightCountDown)
        writeInt32(out, 17, waitRoundCount)
        return out.toByteArray()
    }

    /** 编码清空态 `NaviTBTInfo`（退出导航/CarPlay 断连时干净撤掉 AR-HUD 与仪表指引）。 */
    fun encodeClearNaviTbtInfo(): ByteArray = encodeNaviTbtInfo(
        naviStatus = 0,
        tbtArrow = 0,
        tbtDist = 0,
        tbtDistUnit = 0,
        roadName = "",
        roadType = 0,
        guideEnterLgt = 0.0,
        guideEnterLat = 0.0,
        guideExitLgt = 0.0,
        guideExitLat = 0.0,
        naviAppType = 0,
    )

    /**
     * 编码 `IpcpProtobuf.NaviETAInfo`（全部 10 个字段按 Nano Protobuf `writeTo` 顺序完整写出）。
     */
    fun encodeNaviEtaInfo(
        etaDist: Int,
        etaDistUnit: Int,
        etaTimeMin: Int,
        etaTimeString: String,
        aimLgt: Double = 0.0,
        aimLat: Double = 0.0,
        nextServiceName: String = "",
        nextServiceType: Int = 0,
        nextServiceDist: Int = 0,
        nextServiceDistUnit: Int = 0,
    ): ByteArray {
        val out = ByteArrayOutputStream(64)
        writeInt32(out, 1, etaDist)
        writeInt32(out, 2, etaDistUnit)
        writeInt32(out, 3, etaTimeMin)
        writeString(out, 4, etaTimeString)
        writeDouble(out, 5, aimLgt)
        writeDouble(out, 6, aimLat)
        writeString(out, 7, nextServiceName)
        writeInt32(out, 8, nextServiceType)
        writeInt32(out, 9, nextServiceDist)
        writeInt32(out, 10, nextServiceDistUnit)
        return out.toByteArray()
    }

    /** 编码清空态 `NaviETAInfo`。 */
    fun encodeClearNaviEtaInfo(): ByteArray = encodeNaviEtaInfo(
        etaDist = 0,
        etaDistUnit = 0,
        etaTimeMin = 0,
        etaTimeString = "",
    )

    /**
     * 编码 `IpcpProtobuf.NaviLaneInfo`（严格对齐 Nano Protobuf 非 packed repeated int32 写法）。
     */
    fun encodeNaviLaneInfo(laneArrows: List<Int>): ByteArray {
        val out = ByteArrayOutputStream(8 + laneArrows.size * 3)
        writeInt32(out, 1, laneArrows.size)
        for (arrow in laneArrows) {
            writeInt32(out, 2, arrow)
        }
        return out.toByteArray()
    }

    /** 编码清空态 `NaviLaneInfo`。 */
    fun encodeClearNaviLaneInfo(): ByteArray = encodeNaviLaneInfo(emptyList())

    /**
     * 编码 `IpcpProtobuf.ScreenShareReq`（1:1 对齐领克 `CustomNaviShare.setIPCPDimScreenShare`）：
     * - `type`: 1 = 控制指令 (`Cmd`)，0 = 查询 (`Query`)
     * - `command`: 1 = 开启仪表地图投屏 (`Start`)，0 = 关闭并归还原厂仪表 (`Stop`)
     * - `position`: 0 = 默认居中地图区
     * - `source`: 0 = 导航地图源 (`Map`)
     * - `userOpt`: 0
     */
    fun encodeScreenShareReq(
        enable: Boolean,
        type: Int = 1,
        position: Int = 0,
        source: Int = 0,
        userOpt: Int = 0,
    ): ByteArray {
        val out = ByteArrayOutputStream(16)
        writeInt32(out, 1, type)
        writeInt32(out, 2, if (enable) 1 else 0)
        writeInt32(out, 3, position)
        writeInt32(out, 4, source)
        writeInt32(out, 5, userOpt)
        return out.toByteArray()
    }

    /** 将 [CarPlayHudSnapshot] 转为 `(tbtBytes, etaBytes, laneBytes)` 三元组。 */
    fun encodeSnapshot(
        snapshot: CarPlayHudSnapshot,
        naviAppType: Int = NAVI_APP_TYPE_CARPLAY,
    ): Triple<ByteArray, ByteArray, ByteArray> {
        if (!snapshot.active) {
            return Triple(
                encodeClearNaviTbtInfo(),
                encodeClearNaviEtaInfo(),
                encodeClearNaviLaneInfo(),
            )
        }
        val tbtBytes = encodeNaviTbtInfo(
            naviStatus = snapshot.naviStatus,
            tbtArrow = snapshot.tbtArrowId,
            tbtDist = snapshot.nextTurnDistValue,
            tbtDistUnit = snapshot.nextTurnDistUnit,
            roadName = snapshot.nextRoadName.ifBlank { snapshot.currentRoadName },
            naviAppType = naviAppType,
        )
        val (etaDist, etaUnit) = CarPlayTbtMapper.formatNaviDistance(snapshot.remainDistanceMeters)
        val etaBytes = encodeNaviEtaInfo(
            etaDist = etaDist,
            etaDistUnit = etaUnit,
            etaTimeMin = (snapshot.remainTimeSeconds / 60).coerceAtLeast(0),
            etaTimeString = snapshot.etaTimeString,
        )
        val laneBytes = encodeNaviLaneInfo(snapshot.laneArrows)
        return Triple(tbtBytes, etaBytes, laneBytes)
    }

    private fun writeTag(out: ByteArrayOutputStream, fieldNumber: Int, wireType: Int) {
        writeRawVarint32(out, (fieldNumber shl 3) or wireType)
    }

    private fun writeInt32(out: ByteArrayOutputStream, fieldNumber: Int, value: Int) {
        writeTag(out, fieldNumber, WIRE_VARINT)
        if (value >= 0) {
            writeRawVarint32(out, value)
        } else {
            // Protobuf int32 负数按 64 位二进制补码 10 字节 varint 编码
            writeRawVarint64(out, value.toLong())
        }
    }

    private fun writeDouble(out: ByteArrayOutputStream, fieldNumber: Int, value: Double) {
        writeTag(out, fieldNumber, WIRE_FIXED64)
        val bits = java.lang.Double.doubleToRawLongBits(value)
        for (shift in 0 until 64 step 8) {
            out.write(((bits ushr shift) and 0xFFL).toInt())
        }
    }

    private fun writeString(out: ByteArrayOutputStream, fieldNumber: Int, value: String) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        writeTag(out, fieldNumber, WIRE_LENGTH_DELIMITED)
        writeRawVarint32(out, bytes.size)
        if (bytes.isNotEmpty()) {
            out.write(bytes)
        }
    }

    private fun writeRawVarint32(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while ((v and 0x7F.inv()) != 0) {
            out.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        out.write(v and 0x7F)
    }

    private fun writeRawVarint64(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while ((v and 0x7FL.inv()) != 0L) {
            out.write(((v and 0x7FL) or 0x80L).toInt())
            v = v ushr 7
        }
        out.write((v and 0x7FL).toInt())
    }
}
