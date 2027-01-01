package com.qqmusic.car.carplay

import com.qqmusic.car.carplay.iap2.CarPlayIap2OverWifiSession
import com.qqmusic.car.carplay.iap2.Iap2Codec
import com.qqmusic.car.carplay.iap2.Iap2MfiProvider
import com.qqmusic.car.carplay.navi.CarPlayDistanceUnit
import com.qqmusic.car.carplay.navi.CarPlayHudSnapshot
import com.qqmusic.car.carplay.navi.CarPlayLaneGuidanceUpdate
import com.qqmusic.car.carplay.navi.CarPlayLaneInfo
import com.qqmusic.car.carplay.navi.CarPlayManeuverUpdate
import com.qqmusic.car.carplay.navi.CarPlayNavigationStateAssembler
import com.qqmusic.car.carplay.navi.CarPlayRouteGuidanceState
import com.qqmusic.car.carplay.navi.CarPlayRouteGuidanceUpdate
import com.qqmusic.car.carplay.navi.CarPlayTbtMapper
import com.qqmusic.car.carplay.navi.ClusterDisplayTarget
import com.qqmusic.car.carplay.navi.ClusterMapUrlMode
import com.qqmusic.car.carplay.navi.HudNaviCardStyle
import com.qqmusic.car.carplay.navi.LynkIpcpNaviProto
import com.qqmusic.car.carplay.protocol.BinaryPlist
import com.qqmusic.car.carplay.rtsp.CarPlayEventChannel
import com.qqmusic.car.carplay.rtsp.CarPlayInfoBuilder
import com.qqmusic.car.carplay.rtsp.DisplayPreset
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class CarPlayNavigationHudTest {

    @Test
    fun iap2IdentificationDeclaresRouteGuidanceComponentAndMessages() {
        val raw = Iap2Codec.buildCarPlayNowPlayingIdentification(
            accessoryName = "领克 08",
            enableRouteGuidance = true,
        )
        val msgs = Iap2Codec.decodeControlMessages(raw)
        assertEquals(1, msgs.size)
        val ident = msgs[0]
        assertEquals(Iap2Codec.MSG_IDENTIFICATION_INFORMATION, ident.messageId)

        val msgSent = ident.params.first { it.id == 0x0006 }.value
        val sentIds = (0 until msgSent.size step 2).map { idx ->
            ((msgSent[idx].toInt() and 0xFF) shl 8) or (msgSent[idx + 1].toInt() and 0xFF)
        }
        assertTrue(sentIds.contains(Iap2Codec.MSG_START_NOW_PLAYING_UPDATES))
        assertTrue(sentIds.contains(Iap2Codec.MSG_START_ROUTE_GUIDANCE_UPDATES))
        assertTrue(sentIds.contains(Iap2Codec.MSG_STOP_ROUTE_GUIDANCE_UPDATES))

        val msgRecv = ident.params.first { it.id == 0x0007 }.value
        val recvIds = (0 until msgRecv.size step 2).map { idx ->
            ((msgRecv[idx].toInt() and 0xFF) shl 8) or (msgRecv[idx + 1].toInt() and 0xFF)
        }
        assertTrue(recvIds.contains(Iap2Codec.MSG_NOW_PLAYING_UPDATE))
        assertTrue(recvIds.contains(Iap2Codec.MSG_ROUTE_GUIDANCE_UPDATE))
        assertTrue(recvIds.contains(Iap2Codec.MSG_ROUTE_GUIDANCE_MANEUVER_UPDATE))
        assertTrue(recvIds.contains(Iap2Codec.MSG_LANE_GUIDANCE_INFORMATION))

        val rgComp = ident.params.firstOrNull { it.id == 0x001E }
        assertNotNull("必须包含 0x001E RouteGuidanceDisplayComponent", rgComp)
        val sub = Iap2Codec.decodeTlvs(rgComp!!.value, 0, rgComp.value.size)
        assertEquals(Iap2Codec.DEFAULT_ROUTE_GUIDANCE_COMPONENT_ID, Iap2Codec.decodeU16(sub.first { it.id == 0x0000 }.value))
        assertEquals("navi1", Iap2Codec.decodeUtf8Z(sub.first { it.id == 0x0001 }.value))
        assertEquals(24, Iap2Codec.decodeU16(sub.first { it.id == 0x0004 }.value))
    }

    @Test
    fun iap2RouteGuidanceManeuverAndLaneMessagesParseAccurately() {
        val rgRaw = Iap2Codec.encodeControlMessage(
            Iap2Codec.MSG_ROUTE_GUIDANCE_UPDATE,
            Iap2Codec.encodeTlvU16(0x0000, 1),
            Iap2Codec.encodeTlvU8(0x0001, CarPlayRouteGuidanceState.ROUTE_SET.raw),
            Iap2Codec.encodeTlvUtf8Z(0x0003, "延安路"),
            Iap2Codec.encodeTlvUtf8Z(0x0004, "中央车站"),
            Iap2Codec.encodeTlv(0x0006, byteArrayOf(0, 0, 0, 0, 0, 0, 0x03, 0x84.toByte())), // 900s
            Iap2Codec.encodeTlvU32(0x0007, 12_500),
            Iap2Codec.encodeTlvU32(0x000A, 350),
            Iap2Codec.encodeTlvUtf8Z(0x000B, "350"),
            Iap2Codec.encodeTlvU8(0x000C, CarPlayDistanceUnit.METERS.raw),
            Iap2Codec.encodeTlvU16(0x000D, 0),
            Iap2Codec.encodeTlvU16(0x000D, 1),
            Iap2Codec.encodeTlvU16(0x0010, 0),
            Iap2Codec.encodeTlvU8(0x0012, 1),
            Iap2Codec.encodeTlvUtf8Z(0x0013, "高德地图"),
            Iap2Codec.encodeTlvU8(0x0014, 1),
        )
        val rg = Iap2Codec.parseRouteGuidanceUpdate(Iap2Codec.decodeControlMessages(rgRaw).first())
        assertEquals(CarPlayRouteGuidanceState.ROUTE_SET, rg.guidanceState)
        assertEquals("延安路", rg.currentRoadName)
        assertEquals("中央车站", rg.destinationName)
        assertEquals(900L, rg.timeRemainingSec)
        assertEquals(12_500L, rg.distanceRemainingMeters)
        assertEquals(350L, rg.distanceToNextManeuverMeters)
        assertEquals("350", rg.distanceToNextManeuverDisplayString)
        assertEquals(CarPlayDistanceUnit.METERS, rg.distanceToNextManeuverDisplayUnit)
        assertEquals(listOf(0, 1), rg.currentManeuverIndices)
        assertEquals(0, rg.currentLaneGuidanceIndex)
        assertEquals(true, rg.laneGuidanceShownInApp)
        assertEquals("高德地图", rg.sourceName)

        val manRaw = Iap2Codec.encodeControlMessage(
            Iap2Codec.MSG_ROUTE_GUIDANCE_MANEUVER_UPDATE,
            Iap2Codec.encodeTlvU16(0x0000, 1),
            Iap2Codec.encodeTlvU16(0x0001, 0),
            Iap2Codec.encodeTlvUtf8Z(0x0002, "前方左转"),
            Iap2Codec.encodeTlvU8(0x0003, 1), // LEFT_TURN
            Iap2Codec.encodeTlvUtf8Z(0x0004, "西湖大道"),
            Iap2Codec.encodeTlvU8(0x0008, 0), // RightHandTraffic (中国左舵)
        )
        val man = Iap2Codec.parseRouteGuidanceManeuverUpdate(Iap2Codec.decodeControlMessages(manRaw).first())
        assertEquals(0, man.index)
        assertEquals(1, man.maneuverType)
        assertEquals("西湖大道", man.afterManeuverRoadName)
        assertEquals("前方左转", man.description)

        // Lane 0: 左转+直行，左转高亮 (-90° = 0xFFA6, 0° = 0x0000)
        val lane0 = Iap2Codec.encodeTlvGroup(
            0x0002,
            Iap2Codec.encodeTlvU16(0x0000, 0),
            Iap2Codec.encodeTlvU8(0x0001, 2), // Preferred
            Iap2Codec.encodeTlvU16(0x0002, (-90) and 0xFFFF),
            Iap2Codec.encodeTlvU16(0x0002, 0),
            Iap2Codec.encodeTlvU16(0x0003, (-90) and 0xFFFF),
        )
        // Lane 1: 直行，非推荐
        val lane1 = Iap2Codec.encodeTlvGroup(
            0x0002,
            Iap2Codec.encodeTlvU16(0x0000, 1),
            Iap2Codec.encodeTlvU8(0x0001, 0), // NotGood
            Iap2Codec.encodeTlvU16(0x0002, 0),
        )
        val laneRaw = Iap2Codec.encodeControlMessage(
            Iap2Codec.MSG_LANE_GUIDANCE_INFORMATION,
            Iap2Codec.encodeTlvU16(0x0000, 1),
            Iap2Codec.encodeTlvU16(0x0001, 0),
            lane0,
            lane1,
        )
        val laneUpdate = Iap2Codec.parseLaneGuidanceInformation(Iap2Codec.decodeControlMessages(laneRaw).first())
        assertEquals(0, laneUpdate.index)
        assertEquals(2, laneUpdate.lanes.size)
        assertEquals(listOf(-90, 0), laneUpdate.lanes[0].angles)
        assertEquals(-90, laneUpdate.lanes[0].highlightAngle)
        assertEquals(31, CarPlayTbtMapper.mapLaneIconId(laneUpdate.lanes[0])) // 左+直，亮左 = 31
        assertEquals(0, CarPlayTbtMapper.mapLaneIconId(laneUpdate.lanes[1]))  // 直行暗 = 0
    }

    @Test
    fun tbtAndLaneMapperMatchLynkOemSpec() {
        // 中国左舵 (leftHandTraffic = false) vs 左行地区 (leftHandTraffic = true)
        assertEquals(102, CarPlayTbtMapper.mapManeuverType(1, leftHandTraffic = false))
        assertEquals(103, CarPlayTbtMapper.mapManeuverType(2, leftHandTraffic = false))
        assertEquals(108, CarPlayTbtMapper.mapManeuverType(4, leftHandTraffic = false))
        assertEquals(119, CarPlayTbtMapper.mapManeuverType(4, leftHandTraffic = true))
        assertEquals(111, CarPlayTbtMapper.mapManeuverType(6, leftHandTraffic = false))
        assertEquals(117, CarPlayTbtMapper.mapManeuverType(6, leftHandTraffic = true))
        assertEquals(121, CarPlayTbtMapper.mapManeuverType(28, leftHandTraffic = false))
        assertEquals(131, CarPlayTbtMapper.mapManeuverType(28, leftHandTraffic = true))
        assertEquals(206, CarPlayTbtMapper.mapManeuverType(53, leftHandTraffic = false))
        assertEquals(0, CarPlayTbtMapper.mapManeuverType(999, leftHandTraffic = false))

        // 车道组合检查
        assertEquals(16, CarPlayTbtMapper.mapLaneIconId(CarPlayLaneInfo(0, 2, listOf(-90), -90))) // 亮左
        assertEquals(15, CarPlayTbtMapper.mapLaneIconId(CarPlayLaneInfo(0, 2, listOf(0), 0)))     // 亮直
        assertEquals(18, CarPlayTbtMapper.mapLaneIconId(CarPlayLaneInfo(0, 1, listOf(90), 90)))   // 亮右
        assertEquals(20, CarPlayTbtMapper.mapLaneIconId(CarPlayLaneInfo(0, 2, listOf(180), 180))) // 亮掉头
        assertEquals(32, CarPlayTbtMapper.mapLaneIconId(CarPlayLaneInfo(0, 2, listOf(0, 90), 0))) // 右+直亮直
        assertEquals(37, CarPlayTbtMapper.mapLaneIconId(CarPlayLaneInfo(0, 2, listOf(-90, 0, 90), -90))) // 左+右+直亮左
        assertEquals(36, CarPlayTbtMapper.mapLaneIconId(CarPlayLaneInfo(0, 2, listOf(-90, 0, 90, 180), 0))) // 四向亮直降级为原厂白名单 左+右+直亮直 = 36
        assertEquals(73, CarPlayTbtMapper.mapLaneIconId(CarPlayLaneInfo(0, 2, listOf(-90, 0, 90, 180), 180))) // 四向亮掉头降级为原厂白名单 左+直+掉头亮掉头 = 73
        // 回归验证：±30° / ±45° 稍向左/稍向右岔道必须识别为左/右转，不能错判为直行；且 secondaryAngles 不含 primaryAngle 时正确合并
        assertEquals(16, CarPlayTbtMapper.mapLaneIconId(CarPlayLaneInfo(0, 2, listOf(-45), -45))) // 左前方亮左
        assertEquals(18, CarPlayTbtMapper.mapLaneIconId(CarPlayLaneInfo(0, 2, listOf(45), 45)))   // 右前方亮右
        assertEquals(33, CarPlayTbtMapper.mapLaneIconId(CarPlayLaneInfo(0, 2, listOf(0), 45)))    // 直行+右前方(仅在highlightAngle)，亮右 = 33
        assertEquals(4, CarPlayTbtMapper.mapLaneIconId(CarPlayLaneInfo(0, 0, listOf(0), 45)))     // 明确 status=0 NotGood -> 暗色直+右 = 4
        assertEquals(
            32,
            CarPlayTbtMapper.mapLaneIconId(CarPlayLaneInfo(0, CarPlayLaneInfo.STATUS_UNSPECIFIED, listOf(0, 90), 0)),
        ) // 省略 status TLV 但下发 highlightAngle=0 -> 正确点亮直行 (右+直亮直 = 32)
        // 混合可变车道组：区分推荐亮可变 (62) 与非推荐暗可变 (55)，全空组仍返回空列表
        assertEquals(
            listOf(1, 62, 15, 15, 55),
            CarPlayTbtMapper.mapLaneGroupIconIds(
                listOf(
                    CarPlayLaneInfo(0, 0, listOf(-90)),
                    CarPlayLaneInfo(1, 2, emptyList()),
                    CarPlayLaneInfo(2, 2, listOf(0), 0),
                    CarPlayLaneInfo(3, 2, listOf(0), 0),
                    CarPlayLaneInfo(4, 0, listOf(360)),
                ),
            ),
        )
        assertTrue(
            CarPlayTbtMapper.mapLaneGroupIconIds(listOf(CarPlayLaneInfo(0, 0, emptyList()))).isEmpty(),
        )

        // 距离编码对齐 IPCPFormat
        assertEquals(350 to 0, CarPlayTbtMapper.formatNaviDistance(350))
        assertEquals(15 to 1, CarPlayTbtMapper.formatNaviDistance(1_480))
        assertEquals(20 to 1, CarPlayTbtMapper.formatNaviDistance(1_960))
        assertEquals(12 to 1, CarPlayTbtMapper.formatDisplayDistanceOrFallback("1.2", CarPlayDistanceUnit.KM, 1200))
        assertEquals(125 to 5, CarPlayTbtMapper.formatDisplayDistanceOrFallback("1.25", CarPlayDistanceUnit.KM, 1250))
        assertEquals(250 to 0, CarPlayTbtMapper.formatDisplayDistanceOrFallback("250", CarPlayDistanceUnit.METERS, 250))
    }

    @Test
    fun ipcpProtobufEncodesAllFieldsMatchingNanoWireFormat() {
        val snap = CarPlayHudSnapshot(
            active = true,
            naviStatus = 1,
            tbtArrowId = 102,
            nextTurnDistValue = 350,
            nextTurnDistUnit = 0,
            nextTurnMeters = 350,
            nextRoadName = "西湖大道",
            remainDistanceMeters = 8_600,
            remainTimeSeconds = 900,
            etaTimeString = "14:35 到达",
            laneArrows = listOf(16, 0, 3),
            sourceName = "高德地图",
        )
        val (tbtBytes, etaBytes, laneBytes) = LynkIpcpNaviProto.encodeSnapshot(snap)

        val tbtFields = decodeProtoWire(tbtBytes)
        assertEquals(1L, tbtFields[1]?.single())    // naviStatus = 1
        assertEquals(102L, tbtFields[2]?.single())  // tbtArrow = 102
        assertEquals(350L, tbtFields[3]?.single())  // tbtDist = 350
        assertEquals(0L, tbtFields[4]?.single())    // tbtDistUnit = 0 (m)
        assertEquals("西湖大道", tbtFields[5]?.single())
        assertEquals(7L, tbtFields[6]?.single())    // roadType = 7
        assertEquals(-1.0, tbtFields[8]?.single())  // guideEnterLgt = -1.0
        assertEquals(1L, tbtFields[12]?.single())   // naviAppType = 1 (CarPlay)
        assertEquals(0L, tbtFields[17]?.single())   // waitRoundCount = 0

        val etaFields = decodeProtoWire(etaBytes)
        assertEquals(86L, etaFields[1]?.single())   // 8.6 km -> 86
        assertEquals(1L, etaFields[2]?.single())    // km
        assertEquals(15L, etaFields[3]?.single())   // 15 min
        assertEquals("14:35 到达", etaFields[4]?.single())

        val laneFields = decodeProtoWire(laneBytes)
        assertEquals(3L, laneFields[1]?.single())
        assertEquals(listOf(16L, 0L, 3L), laneFields[2])

        val clearTbt = decodeProtoWire(LynkIpcpNaviProto.encodeClearNaviTbtInfo())
        assertEquals(0L, clearTbt[1]?.single())
        assertEquals(0L, clearTbt[2]?.single())
        assertEquals("", clearTbt[5]?.single())
    }

    @Test
    fun assemblerHandlesOutOfOrderAndIncrementalUpdatesAndClear() {
        val fixedNow = 1_700_000_000_000L
        val assembler = CarPlayNavigationStateAssembler(nowMillisProvider = { fixedNow })

        // 尚未活跃时 reset 返回 null，避免误清空原厂高德
        assertNull(assembler.reset())

        // 1. 先收到 0x5201（此时尚未收到 0x5202 maneuver #0）-> 等待 maneuver 避免闪空箭头
        val first = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                guidanceState = CarPlayRouteGuidanceState.ROUTE_SET,
                currentRoadName = "延安路",
                distanceToNextManeuverMeters = 400,
                distanceRemainingMeters = 5_000,
                timeRemainingSec = 600,
                currentManeuverIndices = listOf(0),
                currentLaneGuidanceIndex = 0,
                laneGuidanceShownInApp = true,
                sourceName = "Apple Maps",
            ),
        )
        assertNull(first)

        // 2. 0x5202 到达并命中 maneuver #0 -> 立刻生成有效快照
        val snap1 = assembler.onManeuverUpdate(
            CarPlayManeuverUpdate(
                index = 0,
                maneuverType = 2, // RIGHT_TURN -> 103
                afterManeuverRoadName = "解放路",
            ),
        )
        assertNotNull(snap1)
        assertTrue(snap1!!.active)
        assertEquals(103, snap1.tbtArrowId)
        assertEquals(400, snap1.nextTurnDistValue)
        assertEquals("解放路", snap1.nextRoadName)

        // 3. 0x5204 车道到达 -> 自动合并进当前快照
        val snap2 = assembler.onLaneGuidanceUpdate(
            CarPlayLaneGuidanceUpdate(
                index = 0,
                lanes = listOf(
                    CarPlayLaneInfo(0, 0, listOf(0)),
                    CarPlayLaneInfo(1, 2, listOf(90), 90),
                ),
            ),
        )
        assertNotNull(snap2)
        assertEquals(listOf(0, 18), snap2!!.laneArrows)

        // 4. 增量 0x5201 只更新距离 120m -> 保留路名、图标与车道
        val snap3 = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                distanceToNextManeuverMeters = 120,
                distanceToNextManeuverDisplayString = "120",
                distanceToNextManeuverDisplayUnit = CarPlayDistanceUnit.METERS,
            ),
        )
        assertNotNull(snap3)
        assertEquals(120, snap3!!.nextTurnDistValue)
        assertEquals("解放路", snap3.nextRoadName)
        assertEquals(103, snap3.tbtArrowId)
        assertEquals(listOf(0, 18), snap3.laneArrows)

        // 4b. 仅更新米数（不带 displayString）-> 自动清掉旧 displayString，防止距离卡死
        val snap3b = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(distanceToNextManeuverMeters = 80),
        )
        assertNotNull(snap3b)
        assertEquals(80, snap3b!!.nextTurnDistValue)
        assertEquals(0, snap3b.nextTurnDistUnit)

        // 4c. App 明确隐藏车道线 (laneGuidanceShownInApp = false) -> 立刻收起旧车道，不再强显
        val snapHiddenLane = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(laneGuidanceShownInApp = false),
        )
        assertNotNull(snapHiddenLane)
        assertTrue("laneGuidanceShownInApp=false 必须清空旧车道线", snapHiddenLane!!.laneArrows.isEmpty())

        // 4d. 恢复显示后，普通路名/状态/同动作索引增量帧及携带 totalCount>0 省略索引的增量帧，均必须保留车道不误清；
        //     仅在 laneGuidanceTotalCount=0 或真正过路口切换动作距离跳远时清空
        val snapRestoredLane = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                guidanceState = CarPlayRouteGuidanceState.ROUTE_SET,
                currentLaneGuidanceIndex = 0,
                laneGuidanceShownInApp = true,
            ),
        )
        assertEquals(listOf(0, 18), snapRestoredLane!!.laneArrows)
        val snapRoadNameDelta = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                guidanceState = CarPlayRouteGuidanceState.ROUTE_SET,
                currentRoadName = "解放路高架",
                currentManeuverIndices = listOf(0),
                distanceToNextManeuverMeters = 1_500,
                sourceName = "高德地图",
            ),
        )
        assertEquals("普通路名/同状态增量帧绝不能误清正在显示的车道", listOf(0, 18), snapRoadNameDelta!!.laneArrows)
        val snapDeltaWithTotalCount = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                distanceToNextManeuverMeters = 1_200,
                laneGuidanceTotalCount = 1,
            ),
        )
        assertEquals("携带 laneGuidanceTotalCount>0 的常规增量帧不得误杀正在显示的车道", listOf(0, 18), snapDeltaWithTotalCount!!.laneArrows)
        val snapClearedByZeroTotal = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                distanceToNextManeuverMeters = 1_100,
                laneGuidanceTotalCount = 0,
            ),
        )
        assertTrue("laneGuidanceTotalCount=0 必须清空旧车道", snapClearedByZeroTotal!!.laneArrows.isEmpty())

        // 5. 到达目的地 / 退出导航 -> 输出清空快照
        val cleared = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(guidanceState = CarPlayRouteGuidanceState.NO_ROUTE),
        )
        assertNotNull(cleared)
        assertFalse(cleared!!.active)
        assertEquals(0, cleared.naviStatus)
    }

    @Test
    fun iap2WifiSessionSubscribesAndDispatchesRouteGuidanceEndToEnd() {
        val sentMessages = ArrayList<Pair<String, List<Iap2Codec.ControlMessage>>>()
        val receivedRg = ArrayList<CarPlayRouteGuidanceUpdate>()
        val receivedMan = ArrayList<CarPlayManeuverUpdate>()
        val receivedLane = ArrayList<CarPlayLaneGuidanceUpdate>()

        val fakeMfi = object : Iap2MfiProvider {
            override fun readCertificate(): ByteArray = byteArrayOf(0x30, 0x82.toByte(), 0x01, 0x00)
            override fun readCertSerial(): ByteArray = "SER123".toByteArray()
            override fun signChallenge(challenge: ByteArray): ByteArray = ByteArray(64) { 0x5A }
        }

        val session = CarPlayIap2OverWifiSession(
            accessoryNameProvider = { "领克 08" },
            btMacProvider = { "AA:BB:CC:DD:EE:FF" },
            sendRaw = { bytes, tag, _ ->
                val pkt = Iap2Codec.decodeLinkPacket(bytes)
                val msgs = if (pkt != null && pkt.sessionId == Iap2Codec.SESSION_ID_CONTROL) {
                    Iap2Codec.decodeControlMessages(pkt.payload)
                } else {
                    emptyList()
                }
                sentMessages.add(tag to msgs)
            },
            onNowPlayingDelta = {},
            onArtworkReceived = { _, _ -> },
            enableRouteGuidanceProvider = { true },
            onRouteGuidanceUpdate = { receivedRg.add(it) },
            onRouteGuidanceManeuverUpdate = { receivedMan.add(it) },
            onLaneGuidanceUpdate = { receivedLane.add(it) },
            mfiProvider = fakeMfi,
        )

        var peerSeq = 1
        fun feedControl(vararg payloads: ByteArray) {
            for (p in payloads) {
                val frame = Iap2Codec.encodeLinkPacket(
                    control = Iap2Codec.CTRL_ACK,
                    seq = peerSeq++,
                    ack = 0x20,
                    sessionId = Iap2Codec.SESSION_ID_CONTROL,
                    payload = p,
                )
                session.onIncomingData(frame)
            }
        }

        session.start(forceRestart = true)
        session.onIncomingData(Iap2Codec.DETECT_MAGIC)
        // SYN+ACK
        session.onIncomingData(
            Iap2Codec.encodeLinkPacket(
                control = Iap2Codec.CTRL_SYN or Iap2Codec.CTRL_ACK,
                seq = 0,
                ack = 0x20,
                sessionId = 0,
            ),
        )
        // iOS Control v2 顺序：先 0x1D00/0x1D02 识别，再 0xAA05 认证通过
        feedControl(
            Iap2Codec.encodeControlMessage(Iap2Codec.MSG_START_IDENTIFICATION),
            Iap2Codec.encodeControlMessage(Iap2Codec.MSG_IDENTIFICATION_ACCEPTED),
            Iap2Codec.encodeControlMessage(Iap2Codec.MSG_AUTH_SUCCEEDED),
        )

        val allSentIds = sentMessages.flatMap { it.second }.map { it.messageId }
        assertTrue("应发送 0x5000 NowPlaying", allSentIds.contains(Iap2Codec.MSG_START_NOW_PLAYING_UPDATES))
        assertTrue("应同步发送 0x5200 StartRouteGuidanceUpdates", allSentIds.contains(Iap2Codec.MSG_START_ROUTE_GUIDANCE_UPDATES))

        // 注入 0x5201 / 0x5202 / 0x5204
        feedControl(
            Iap2Codec.encodeControlMessage(
                Iap2Codec.MSG_ROUTE_GUIDANCE_UPDATE,
                Iap2Codec.encodeTlvU8(0x0001, 1),
                Iap2Codec.encodeTlvU32(0x000A, 220),
                Iap2Codec.encodeTlvU16(0x000D, 0),
            ),
            Iap2Codec.encodeControlMessage(
                Iap2Codec.MSG_ROUTE_GUIDANCE_MANEUVER_UPDATE,
                Iap2Codec.encodeTlvU16(0x0001, 0),
                Iap2Codec.encodeTlvU8(0x0003, 1),
                Iap2Codec.encodeTlvUtf8Z(0x0004, "莫干山路"),
            ),
            Iap2Codec.encodeControlMessage(
                Iap2Codec.MSG_LANE_GUIDANCE_INFORMATION,
                Iap2Codec.encodeTlvU16(0x0001, 0),
                Iap2Codec.encodeTlvGroup(
                    0x0002,
                    Iap2Codec.encodeTlvU16(0x0000, 0),
                    Iap2Codec.encodeTlvU8(0x0001, 2),
                    Iap2Codec.encodeTlvU16(0x0002, (-90) and 0xFFFF),
                ),
            ),
        )

        assertEquals(1, receivedRg.size)
        assertEquals(220L, receivedRg[0].distanceToNextManeuverMeters)
        assertEquals(1, receivedMan.size)
        assertEquals("莫干山路", receivedMan[0].afterManeuverRoadName)
        assertEquals(1, receivedLane.size)
        assertEquals(1, receivedLane[0].lanes.size)

        // 运行期热关闭 RouteGuidance -> 应发 0x5203
        assertTrue(session.setRouteGuidanceEnabled(false))
        val afterStopIds = sentMessages.flatMap { it.second }.map { it.messageId }
        assertTrue(afterStopIds.contains(Iap2Codec.MSG_STOP_ROUTE_GUIDANCE_UPDATES))
    }

    @Test
    fun naviAppTypeSwitchAndScreenShareReqMatchLynkOemSpec() {
        val snap = CarPlayHudSnapshot(
            active = true,
            naviStatus = 1,
            tbtArrowId = 102,
            nextTurnDistValue = 300,
            nextTurnDistUnit = 0,
            nextRoadName = "天目山路",
            remainDistanceMeters = 4_200,
            remainTimeSeconds = 480,
            etaTimeString = "15:10 到达",
            laneArrows = listOf(16, 0),
        )
        val (tbtNative, _, _) = LynkIpcpNaviProto.encodeSnapshot(snap, naviAppType = HudNaviCardStyle.NATIVE_FULL.naviAppType)
        val (tbtOem, _, _) = LynkIpcpNaviProto.encodeSnapshot(snap, naviAppType = HudNaviCardStyle.CARPLAY_OEM.naviAppType)
        assertEquals(0L, decodeProtoWire(tbtNative)[12]?.single())
        assertEquals(1L, decodeProtoWire(tbtOem)[12]?.single())
        assertEquals(HudNaviCardStyle.NATIVE_FULL, HudNaviCardStyle.fromStorage(null))
        assertEquals(HudNaviCardStyle.CARPLAY_OEM, HudNaviCardStyle.fromStorage("carplay_oem"))

        // 校验 ScreenShareReq(enable=true/false) 全部 5 字段严格匹配 CustomNaviShare.setIPCPDimScreenShare
        val reqStart = decodeProtoWire(LynkIpcpNaviProto.encodeScreenShareReq(enable = true))
        assertEquals(1L, reqStart[1]?.single()) // type = 1 (Cmd)
        assertEquals(1L, reqStart[2]?.single()) // command = 1 (Start)
        assertEquals(0L, reqStart[3]?.single()) // position = 0
        assertEquals(0L, reqStart[4]?.single()) // source = 0 (Map)
        assertEquals(0L, reqStart[5]?.single()) // userOpt = 0

        val reqStop = decodeProtoWire(LynkIpcpNaviProto.encodeScreenShareReq(enable = false))
        assertEquals(1L, reqStop[1]?.single())
        assertEquals(0L, reqStop[2]?.single()) // command = 0 (Stop)
        assertEquals(0L, reqStop[3]?.single())
        assertEquals(0L, reqStop[4]?.single())
        assertEquals(0L, reqStop[5]?.single())
    }

    @Test
    fun altScreenClusterMapDefaultsOffAndBuildsExactOemDisplayDictWhenEnabled() {
        // 1. 实验性开关必须默认关闭，防止影响主屏稳定
        val defaultCfg = EmbeddedCarPlayConfig()
        assertFalse("12.3\" 仪表盘实时地图实验开关必须默认关闭", defaultCfg.experimentalClusterMapEnabled)
        assertEquals(HudNaviCardStyle.NATIVE_FULL, defaultCfg.hudNaviCardStyle)
        assertEquals(ClusterDisplayTarget.AUTO, defaultCfg.experimentalClusterDisplayTarget)
        assertEquals(ClusterMapUrlMode.MAP_ONLY, defaultCfg.experimentalClusterUrlMode)

        val pubKey = ByteArray(32) { it.toByte() }
        val plistDefault = CarPlayInfoBuilder.buildInfoPlist(
            preset = DisplayPreset.SPLIT_1632x1344,
            deviceMac = "aa:bb:cc:dd:ee:ff",
            bluetoothMac = "11:22:33:44:55:66",
            pairingUuid = "12345678-1234-1234-1234-1234567890ab",
            ed25519PubKey32 = pubKey,
            nightMode = true,
        )
        val plistAltOff = CarPlayInfoBuilder.buildInfoPlist(
            preset = DisplayPreset.SPLIT_1632x1344,
            deviceMac = "aa:bb:cc:dd:ee:ff",
            bluetoothMac = "11:22:33:44:55:66",
            pairingUuid = "12345678-1234-1234-1234-1234567890ab",
            ed25519PubKey32 = pubKey,
            nightMode = true,
            altScreenEnabled = false,
        )
        assertArrayEquals("关闭实验开关时 /info 必须 100% 字节级不变", plistDefault, plistAltOff)

        // 2. 开启实验开关后 /info 包含领克原厂 1920×720 AltScreen 定义与 viewAreas/safeArea
        val plistAltOn = CarPlayInfoBuilder.buildInfoPlist(
            preset = DisplayPreset.SPLIT_1632x1344,
            deviceMac = "aa:bb:cc:dd:ee:ff",
            bluetoothMac = "11:22:33:44:55:66",
            pairingUuid = "12345678-1234-1234-1234-1234567890ab",
            ed25519PubKey32 = pubKey,
            nightMode = true,
            altScreenEnabled = true,
            altScreenInitialUrl = ClusterMapUrlMode.MAP_ONLY.initialUrl,
        )
        val decoded = BinaryPlist.decodeDict(plistAltOn)
        assertNotNull(decoded)
        @Suppress("UNCHECKED_CAST")
        val displays = decoded!!["displays"] as List<Map<String, Any?>>
        assertEquals(2, displays.size)
        assertEquals(CarPlayInfoBuilder.MAIN_DISPLAY_UUID, displays[0]["uuid"])
        val alt = displays[1]
        assertEquals(CarPlayInfoBuilder.ALT_DISPLAY_UUID, alt["uuid"])
        assertEquals(111L, (alt["type"] as Number).toLong())
        assertEquals(1920L, (alt["widthPixels"] as Number).toLong())
        assertEquals(720L, (alt["heightPixels"] as Number).toLong())
        assertEquals(30L, (alt["maxFPS"] as Number).toLong())
        assertEquals("maps:/car/instrumentcluster/map", alt["initialURL"])
        assertEquals(1L, (alt["mapAppearanceMode"] as Number).toLong())
        @Suppress("UNCHECKED_CAST")
        val viewAreas = alt["viewAreas"] as List<Map<String, Any?>>
        assertEquals(1, viewAreas.size)
        @Suppress("UNCHECKED_CAST")
        val safeArea = viewAreas[0]["safeArea"] as Map<String, Any?>
        assertEquals(1920L, (safeArea["widthPixels"] as Number).toLong())
        assertEquals(720L, (safeArea["heightPixels"] as Number).toLong())
        assertEquals(true, safeArea["drawUIOutsideSafeArea"])

        // 3. stopUI 指令格式校验
        val stopUi = CarPlayEventChannel.buildStopUiMap()
        assertEquals("stopUI", stopUi["type"])
        @Suppress("UNCHECKED_CAST")
        val stopParams = stopUi["params"] as Map<String, Any?>
        assertEquals(CarPlayInfoBuilder.ALT_DISPLAY_UUID, stopParams["uuid"])
    }

    @Test
    fun assemblerNeverCarriesOverStaleManeuverArrowOrMisalignedLanesAndRecoversAfterArrived() {
        var nowMs = 1_700_000_000_000L
        val assembler = CarPlayNavigationStateAssembler(nowMillisProvider = { nowMs })

        // 1. 建立路口 #0（左转 102）+ 剩余 600 秒
        assembler.onManeuverUpdate(CarPlayManeuverUpdate(index = 0, maneuverType = 1, afterManeuverRoadName = "西湖大道"))
        val turn0 = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                guidanceState = CarPlayRouteGuidanceState.ROUTE_SET,
                distanceToNextManeuverMeters = 100,
                timeRemainingSec = 600,
                currentManeuverIndices = listOf(0),
            ),
        )
        assertNotNull(turn0)
        assertTrue(turn0!!.active)
        assertEquals(102, turn0.tbtArrowId)

        // 2. 过路口进入 maneuver #1，但 0x5202 尚未到达：对齐领克原厂 CpNaviApiImpl 静默等待（return null），
        // 既不将旧左转错配给新路口 600m，也不发 naviStatus=0 导致仪表导航卡片闪退重启
        val pendingTurn1 = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                distanceToNextManeuverMeters = 600,
                currentManeuverIndices = listOf(1),
            ),
        )
        assertNull("新路口 0x5202 乱序晚到时应静默等待，不误发 naviStatus=0 清屏闪退", pendingTurn1)

        // 3. 随后 maneuver #1（右转 103）到达：立刻恢复正确右转箭头，且 120 秒后纯距离更新 ETA 剩余时间按锚点扣减不向后漂移
        nowMs += 120_000L
        val turn1 = assembler.onManeuverUpdate(CarPlayManeuverUpdate(index = 1, maneuverType = 2, afterManeuverRoadName = "延安路"))
        assertNotNull(turn1)
        assertTrue(turn1!!.active)
        assertEquals(103, turn1.tbtArrowId)
        assertEquals(480, turn1.remainTimeSeconds)

        // 4. 3 条车道中第 2 条无有效角度（status=0 暗可变车道）：原位填领克原厂暗可变车道图标 55，绝不误标亮白 62 或错位
        assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                currentLaneGuidanceIndex = 1,
                laneGuidanceShownInApp = true,
            ),
        )
        val variableLaneSnap = assembler.onLaneGuidanceUpdate(
            CarPlayLaneGuidanceUpdate(
                index = 1,
                lanes = listOf(
                    CarPlayLaneInfo(0, 0, listOf(-90)),
                    CarPlayLaneInfo(1, 0, emptyList()), // 非推荐可变车道槽位
                    CarPlayLaneInfo(2, 2, listOf(90), 90),
                ),
            ),
        )
        assertNotNull(variableLaneSnap)
        assertEquals("混合车道中非推荐可变槽位必须原位填暗可变图标 55 保持总槽位对齐", listOf(1, 55, 18), variableLaneSnap!!.laneArrows)

        // 5. ARRIVED 清屏后，下一次第三方导航省略 guidanceState 直接发距离与动作索引仍可正常建立 HUD 快照
        val arrived = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(guidanceState = CarPlayRouteGuidanceState.ARRIVED),
        )
        assertNotNull(arrived)
        assertFalse(arrived!!.active)

        assembler.onManeuverUpdate(CarPlayManeuverUpdate(index = 0, maneuverType = 1, afterManeuverRoadName = "天目山路"))
        val nextTrip = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                distanceToNextManeuverMeters = 500,
                currentManeuverIndices = listOf(0),
            ),
        )
        assertNotNull("ARRIVED 清屏后应回到空闲态以支持下次省略 guidanceState 的导航", nextTrip)
        assertTrue(nextTrip!!.active)
        assertEquals(102, nextTrip.tbtArrowId)
    }

    @Test
    fun iap2LinkRstClearsRouteGuidanceAndCanSendGuardPreventsFakeSubscribe() {
        var canSend = false
        val sentIds = ArrayList<Int>()
        val resetReasons = ArrayList<String>()
        val fakeMfi = object : Iap2MfiProvider {
            override fun readCertificate(): ByteArray = byteArrayOf(0x30, 0x82.toByte(), 0x01, 0x00)
            override fun readCertSerial(): ByteArray = "SER123".toByteArray()
            override fun signChallenge(challenge: ByteArray): ByteArray = ByteArray(64) { 0x5A }
        }
        val session = CarPlayIap2OverWifiSession(
            accessoryNameProvider = { "领克 08" },
            btMacProvider = { "AA:BB:CC:DD:EE:FF" },
            sendRaw = { bytes, _, _ ->
                val pkt = Iap2Codec.decodeLinkPacket(bytes)
                if (pkt != null && pkt.sessionId == Iap2Codec.SESSION_ID_CONTROL) {
                    sentIds.addAll(Iap2Codec.decodeControlMessages(pkt.payload).map { it.messageId })
                }
            },
            onNowPlayingDelta = {},
            onArtworkReceived = { _, _ -> },
            enableRouteGuidanceProvider = { true },
            canSendProvider = { canSend },
            onRouteGuidanceSessionReset = { reason -> resetReasons.add(reason) },
            mfiProvider = fakeMfi,
        )

        var peerSeq = 1
        fun feedControl(payload: ByteArray) {
            session.onIncomingData(
                Iap2Codec.encodeLinkPacket(
                    control = Iap2Codec.CTRL_ACK,
                    seq = peerSeq++,
                    ack = 0x20,
                    sessionId = Iap2Codec.SESSION_ID_CONTROL,
                    payload = payload,
                ),
            )
        }

        session.start(forceRestart = true)
        session.onIncomingData(Iap2Codec.DETECT_MAGIC)
        session.onIncomingData(
            Iap2Codec.encodeLinkPacket(control = Iap2Codec.CTRL_SYN or Iap2Codec.CTRL_ACK, seq = 0, ack = 0x20, sessionId = 0),
        )
        // 事件通道尚未连通时完成识别与认证：不应假标记已订阅 0x5200
        feedControl(Iap2Codec.encodeControlMessage(Iap2Codec.MSG_IDENTIFICATION_ACCEPTED))
        feedControl(Iap2Codec.encodeControlMessage(Iap2Codec.MSG_AUTH_SUCCEEDED))
        assertFalse(sentIds.contains(Iap2Codec.MSG_START_ROUTE_GUIDANCE_UPDATES))
        assertFalse(session.setRouteGuidanceEnabled(true))

        // 事件通道恢复后自动补发 0x5200
        canSend = true
        assertTrue(session.syncRouteGuidanceSubscriptionIfReady())
        assertTrue(sentIds.contains(Iap2Codec.MSG_START_ROUTE_GUIDANCE_UPDATES))

        // 收到 Link RST 必须回调清理 HUD 导航会话
        session.onIncomingData(
            Iap2Codec.encodeLinkPacket(control = Iap2Codec.CTRL_RST, seq = peerSeq++, ack = 0x20, sessionId = 0),
        )
        assertTrue(resetReasons.contains("iap2_link_rst"))
    }

    @Test
    fun laneMapperUsesLynkOemSingleHighlightWhitelistAndDisambiguatesGoodVsPreferred() {
        // 1. 领克 08 原厂高德 LaneInfoResUtil 白名单（完全不包含 17/19/21/22/24/26/27/56/58/59 及 90..94）
        val lynkOemWhitelist = setOf(
            0, 1, 2, 3, 4, 5, 6, 7, 9, 11,
            15, 16, 18, 20,
            30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 43, 44,
            49, 50, 51, 52, 55, 62,
            71, 72, 73, 74, 75, 76, 77, 78, 79, 80, 81,
        )
        val forbiddenBaiduIds = setOf(17, 19, 21, 22, 24, 26, 27, 56, 58, 59, 90, 91, 92, 93, 94)

        // 2. 复合车道缺失 highlightAngle 时，结合当前 maneuverType 推算唯一原厂单向高亮 ID（绝不落入 17/19/21/22）
        val rightStraightNoHighlight = CarPlayLaneInfo(0, 2, listOf(0, 90), null)
        assertEquals(32, CarPlayTbtMapper.mapLaneIconId(rightStraightNoHighlight, maneuverType = 3)) // 直行 -> 右+直亮直 (32)
        assertEquals(33, CarPlayTbtMapper.mapLaneIconId(rightStraightNoHighlight, maneuverType = 2)) // 右转 -> 右+直亮右 (33)

        val leftStraightNoHighlight = CarPlayLaneInfo(0, 2, listOf(-90, 0), null)
        assertEquals(30, CarPlayTbtMapper.mapLaneIconId(leftStraightNoHighlight, maneuverType = 3)) // 直行 -> 左+直亮直 (30)
        assertEquals(31, CarPlayTbtMapper.mapLaneIconId(leftStraightNoHighlight, maneuverType = 1)) // 左转 -> 左+直亮左 (31)

        val threeWayNoHighlight = CarPlayLaneInfo(0, 2, listOf(-90, 0, 90), null)
        assertEquals(36, CarPlayTbtMapper.mapLaneIconId(threeWayNoHighlight, maneuverType = 3)) // 直行 -> 左+右+直亮直 (36)
        assertEquals(37, CarPlayTbtMapper.mapLaneIconId(threeWayNoHighlight, maneuverType = 1)) // 左转 -> 左+右+直亮左 (37)
        assertEquals(38, CarPlayTbtMapper.mapLaneIconId(threeWayNoHighlight, maneuverType = 2)) // 右转 -> 左+右+直亮右 (38)

        val leftUturnNoHighlight = CarPlayLaneInfo(0, 2, listOf(-90, 180), null)
        assertEquals(44, CarPlayTbtMapper.mapLaneIconId(leftUturnNoHighlight, maneuverType = 4)) // 掉头 -> 左+掉头亮掉头 (44)
        assertEquals(43, CarPlayTbtMapper.mapLaneIconId(leftUturnNoHighlight, maneuverType = 1)) // 左转 -> 左+掉头亮左 (43)

        // 3. 整组同时存在 Preferred(2) 与 Good(1) 消歧：不带 highlightAngle 的 Good(1) 不误高亮
        val mixedStatusLanes = listOf(
            CarPlayLaneInfo(0, 0, listOf(-90)),                 // NotGood -> 暗左 (1)
            CarPlayLaneInfo(1, 1, listOf(0)),                   // Good 无高亮角（同组有 Preferred）-> 暗直 (0)
            CarPlayLaneInfo(2, 1, listOf(0, 90), highlightAngle = 90), // Good 显式高亮右 -> 右+直亮右 (33)
            CarPlayLaneInfo(3, 2, listOf(90), highlightAngle = 90),    // Preferred -> 亮右 (18)
        )
        assertEquals(
            listOf(1, 0, 33, 18),
            CarPlayTbtMapper.mapLaneGroupIconIds(mixedStatusLanes, maneuverType = 2),
        )

        // 4. 全组无 Preferred(2) 只有 Good(1) 时，Good(1) 正常作为推荐车道标亮
        val goodOnlyLanes = listOf(
            CarPlayLaneInfo(0, 0, listOf(-90)),
            CarPlayLaneInfo(1, 1, listOf(0)),
            CarPlayLaneInfo(2, 1, listOf(0, 90)),
        )
        assertEquals(
            listOf(1, 15, 32),
            CarPlayTbtMapper.mapLaneGroupIconIds(goodOnlyLanes, maneuverType = 3),
        )

        // 5. 穷举全部 15 种非空方向子集 × 4 种状态 × 5 种高亮角 × 5 种转向动作：100% 落在领克原厂高德白名单，绝无百度扩展 ID
        val dirs = listOf(-90, 90, 0, 180)
        val statuses = listOf(CarPlayLaneInfo.STATUS_UNSPECIFIED, 0, 1, 2)
        val highlights = listOf<Int?>(null, -90, 90, 0, 180)
        val maneuvers = listOf(-1, 1, 2, 3, 4)
        for (mask in 1..15) {
            val angs = dirs.filterIndexed { idx, _ -> (mask and (1 shl idx)) != 0 }
            for (st in statuses) {
                for (hi in highlights) {
                    for (man in maneuvers) {
                        val id = CarPlayTbtMapper.mapLaneIconId(
                            CarPlayLaneInfo(0, st, angs, hi),
                            maneuverType = man,
                        )
                        assertFalse("禁止输出领克 08 原厂高德不支持的百度扩展 ID: $id", id in forbiddenBaiduIds)
                        assertTrue("映射输出 $id 必须属于领克 08 原厂高德白名单", id in lynkOemWhitelist)
                    }
                }
            }
        }
    }

    @Test
    fun assemblerPreservesActiveLanesAcrossDeltaUpdatesAndClearsAfterPassingJunction() {
        val assembler = CarPlayNavigationStateAssembler(nowMillisProvider = { 1_700_000_000_000L })

        // 1. 同一段直路（4.9km 进入疏港公路，maneuver #0）：包含复合车道且未给 highlightAngle -> 结合 maneuver=3 正确落到 32
        assembler.onManeuverUpdate(
            CarPlayManeuverUpdate(
                index = 0,
                maneuverType = 3, // STRAIGHT_AHEAD -> 109
                afterManeuverRoadName = "进入 疏港公路",
            ),
        )
        assembler.onLaneGuidanceUpdate(
            CarPlayLaneGuidanceUpdate(
                index = 1,
                lanes = listOf(
                    CarPlayLaneInfo(0, 0, listOf(-90, 180)), // 暗左+掉头 -> 11
                    CarPlayLaneInfo(1, 2, listOf(0), 0),     // 亮直 -> 15
                    CarPlayLaneInfo(2, 2, listOf(0), 0),     // 亮直 -> 15
                    CarPlayLaneInfo(3, 2, listOf(0, 90)),    // 无 highlightAngle 推荐直+右 -> 结合直行动作落到原厂单亮 32（绝不是 19）
                ),
            ),
        )
        val junction1 = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                guidanceState = CarPlayRouteGuidanceState.ROUTE_SET,
                distanceToNextManeuverMeters = 450,
                currentManeuverIndices = listOf(0),
                currentLaneGuidanceIndex = 1,
                laneGuidanceTotalCount = 2,
                laneGuidanceShownInApp = true,
                sourceName = "高德地图",
            ),
        )
        assertEquals(listOf(11, 15, 15, 32), junction1!!.laneArrows)

        // 2. 携带 laneGuidanceTotalCount>0 但省略 currentLaneGuidanceIndex 的常规增量帧：绝不秒清正在显示的车道
        val deltaWithTotal = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                distanceToNextManeuverMeters = 320,
                laneGuidanceTotalCount = 2,
                currentRoadName = "疏港公路",
            ),
        )
        assertEquals("常规增量帧带 totalCount>0 不得误清正在显示的车道", listOf(11, 15, 15, 32), deltaWithTotal!!.laneArrows)

        // 3. 正在显示 laneIdx=1 时，预推下一段 0x5204(idx=0)：不得清掉当前激活的 idx=1 缓存
        assembler.onLaneGuidanceUpdate(
            CarPlayLaneGuidanceUpdate(
                index = 0,
                lanes = listOf(CarPlayLaneInfo(0, 2, listOf(-90), -90)),
            ),
        )
        val afterPrefetchZero = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(distanceToNextManeuverMeters = 240),
        )
        assertEquals("预推 0x5204(idx=0) 不得破坏当前展示中的 idx=1", listOf(11, 15, 15, 32), afterPrefetchZero!!.laneArrows)

        // 4. App 瞬时隐藏 shownInApp=false 后很快切回 shownInApp=true（不重发 laneIdx）：保留索引并秒恢复
        val hidden = assembler.onRouteGuidanceUpdate(CarPlayRouteGuidanceUpdate(laneGuidanceShownInApp = false))
        assertTrue(hidden!!.laneArrows.isEmpty())
        val shownAgain = assembler.onRouteGuidanceUpdate(CarPlayRouteGuidanceUpdate(laneGuidanceShownInApp = true))
        assertEquals("shownInApp 恢复 true 应立即恢复当前车道", listOf(11, 15, 15, 32), shownAgain!!.laneArrows)

        // 5. 路口前 120m 细化 maneuver #0 -> #1（距离继续缩短为 100m，未过路口）：保留当前车道不闪灭
        assembler.onManeuverUpdate(CarPlayManeuverUpdate(index = 1, maneuverType = 3, afterManeuverRoadName = "疏港公路"))
        val refinedManeuver = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                distanceToNextManeuverMeters = 100,
                currentManeuverIndices = listOf(1),
            ),
        )
        assertEquals("路口前距离缩短时的动作细化不得闪清车道", listOf(11, 15, 15, 32), refinedManeuver!!.laneArrows)

        // 6. 真正驶过路口：动作切换 maneuver #1 -> #2（拆成先切动作、后报距离骤增 100m -> 900m 两帧，即使沿用 shownInApp=true）-> 立刻清旧车道防粘连
        assembler.onManeuverUpdate(CarPlayManeuverUpdate(index = 2, maneuverType = 2, afterManeuverRoadName = "环城东路"))
        val maneuverSwitchOnly = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(currentManeuverIndices = listOf(2)),
        )
        assertNotNull(maneuverSwitchOnly)
        val passedJunction = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                distanceToNextManeuverMeters = 900,
                laneGuidanceShownInApp = true,
            ),
        )
        assertTrue("通过路口后动作切换且距离骤增必须清除旧车道（即使拆两帧且沿用 shownInApp=true）", passedJunction!!.laneArrows.isEmpty())

        // 7. 显式 laneGuidanceTotalCount=0 同样必须彻底清空
        val restored = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                currentLaneGuidanceIndex = 0,
                laneGuidanceTotalCount = 1,
                laneGuidanceShownInApp = true,
            ),
        )
        assertEquals(listOf(16), restored!!.laneArrows)
        val clearedByZeroTotal = assembler.onRouteGuidanceUpdate(
            CarPlayRouteGuidanceUpdate(
                distanceToNextManeuverMeters = 800,
                laneGuidanceTotalCount = 0,
            ),
        )
        assertTrue("laneGuidanceTotalCount=0 必须清空旧车道", clearedByZeroTotal!!.laneArrows.isEmpty())
    }

    /** 独立微型 Protobuf wire 解码器，用于校验 Nano Protobuf 编码输出字节与字段号 100% 匹配。 */
    private fun decodeProtoWire(bytes: ByteArray): Map<Int, List<Any>> {
        val out = LinkedHashMap<Int, MutableList<Any>>()
        var pos = 0
        fun readVarint64(): Long {
            var shift = 0
            var res = 0L
            while (pos < bytes.size) {
                val b = bytes[pos++].toInt() and 0xFF
                res = res or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) break
                shift += 7
            }
            return res
        }
        while (pos < bytes.size) {
            val tag = readVarint64().toInt()
            val fieldNum = tag ushr 3
            val wireType = tag and 0x07
            val value: Any = when (wireType) {
                0 -> readVarint64()
                1 -> {
                    var bits = 0L
                    for (i in 0 until 8) {
                        bits = bits or ((bytes[pos++].toLong() and 0xFFL) shl (i * 8))
                    }
                    java.lang.Double.longBitsToDouble(bits)
                }
                2 -> {
                    val len = readVarint64().toInt()
                    val s = String(bytes, pos, len, StandardCharsets.UTF_8)
                    pos += len
                    s
                }
                else -> error("Unexpected wire type $wireType")
            }
            out.getOrPut(fieldNum) { ArrayList() }.add(value)
        }
        return out
    }
}
