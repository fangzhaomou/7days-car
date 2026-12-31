package com.qqmusic.car.carplay.iap2

import com.qqmusic.car.BuildConfig
import com.qqmusic.car.carplay.audio.CarPlayNowPlayingDelta
import com.qqmusic.car.carplay.audio.CarPlayPlaybackStatus
import com.qqmusic.car.carplay.navi.CarPlayDistanceUnit
import com.qqmusic.car.carplay.navi.CarPlayLaneGuidanceUpdate
import com.qqmusic.car.carplay.navi.CarPlayLaneInfo
import com.qqmusic.car.carplay.navi.CarPlayManeuverUpdate
import com.qqmusic.car.carplay.navi.CarPlayRouteGuidanceState
import com.qqmusic.car.carplay.navi.CarPlayRouteGuidanceUpdate
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Apple iAP2 Link Layer + Control Session (Session 1) codec.
 *
 * Frame parameters and TLV layouts strictly match the verified Lynk & Co 08 (DX11)
 * wireless CarPlay handshake captured from onboard btsnoop_hci.log.
 */
object Iap2Codec {
    // 6-byte iAP2 initialization / detect sequence
    val DETECT_MAGIC: ByteArray = byteArrayOf(
        0xFF.toByte(), 0x55, 0x02, 0x00, 0xEE.toByte(), 0x10
    )

    const val CTRL_SYN = 0x80
    const val CTRL_ACK = 0x40
    const val CTRL_EAK = 0x20
    const val CTRL_RST = 0x10
    const val CTRL_SLP = 0x08

    // Control Session Message IDs
    const val MSG_START_IDENTIFICATION = 0x1D00
    const val MSG_IDENTIFICATION_INFORMATION = 0x1D01
    const val MSG_IDENTIFICATION_ACCEPTED = 0x1D02
    const val MSG_IDENTIFICATION_REJECTED = 0x1D03

    const val MSG_REQ_AUTH_CERT = 0xAA00
    const val MSG_AUTH_CERT = 0xAA01
    const val MSG_REQ_AUTH_CHALLENGE = 0xAA02
    const val MSG_AUTH_CHALLENGE_RESPONSE = 0xAA03
    const val MSG_AUTH_FAILED = 0xAA04
    const val MSG_AUTH_SUCCEEDED = 0xAA05
    const val MSG_AUTH_CERT_SERIAL = 0xAA06

    const val SESSION_ID_CONTROL = 1
    const val SESSION_ID_FILE_TRANSFER = 2
    const val SESSION_TYPE_CONTROL = 0
    const val SESSION_TYPE_FILE_TRANSFER = 1

    // File Transfer Session (Session 2) Control Flags (verified against OEM CLinkFileTransfer::handleMessage)
    const val FT_FLAG_DATA = 0x00
    const val FT_FLAG_START = 0x01
    const val FT_FLAG_CANCEL = 0x02
    const val FT_FLAG_SETUP = 0x04
    const val FT_FLAG_SUCCESS = 0x05
    const val FT_FLAG_FAILURE = 0x06
    const val FT_FLAG_LAST_DATA = 0x40
    const val FT_FLAG_FIRST_DATA = 0x80
    const val FT_FLAG_FIRST_AND_ONLY = 0xC0

    // Wireless CarPlay Wi-Fi Information Sharing (observed on iOS + Lynk & Co 08)
    const val MSG_CARPLAY_WIFI_REQUEST = 0x4300
    const val MSG_CARPLAY_WIFI_RESPONSE = 0x4301

    // NowPlaying Updates (iAP2-over-Wi-Fi inside CarPlay session; verified against OEM CNowPlayingUpdate)
    const val MSG_START_NOW_PLAYING_UPDATES = 0x5000
    const val MSG_NOW_PLAYING_UPDATE = 0x5001
    const val MSG_STOP_NOW_PLAYING_UPDATES = 0x5002
    const val MSG_SET_NOW_PLAYING_INFO = 0x5003

    // RouteGuidance / TBT / LaneGuidance Updates (verified against Lynk & Co 08 OEM CNaviUpdate)
    const val MSG_START_ROUTE_GUIDANCE_UPDATES = 0x5200
    const val MSG_ROUTE_GUIDANCE_UPDATE = 0x5201
    const val MSG_ROUTE_GUIDANCE_MANEUVER_UPDATE = 0x5202
    const val MSG_STOP_ROUTE_GUIDANCE_UPDATES = 0x5203
    const val MSG_LANE_GUIDANCE_INFORMATION = 0x5204
    const val DEFAULT_ROUTE_GUIDANCE_COMPONENT_ID = 0x0001

    data class LinkPacket(
        val control: Int,
        val seq: Int,
        val ack: Int,
        val sessionId: Int,
        val payload: ByteArray,
    ) {
        val isSyn: Boolean get() = (control and CTRL_SYN) != 0
        val isAck: Boolean get() = (control and CTRL_ACK) != 0
        val isRst: Boolean get() = (control and CTRL_RST) != 0
    }

    data class ControlMessage(
        val messageId: Int,
        val params: List<TlvParam>,
    )

    data class TlvParam(
        val id: Int,
        val value: ByteArray,
    )

    /**
     * Two's complement 8-bit checksum: (-(sum of bytes)) & 0xFF.
     */
    fun checksum(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Byte {
        var sum = 0
        for (i in offset until offset + length) {
            sum = (sum + (data[i].toInt() and 0xFF)) and 0xFF
        }
        return ((-sum) and 0xFF).toByte()
    }

    /**
     * Encodes an iAP2 Link Layer packet (FF 5A ...).
     * When payload is non-empty, appends the 1-byte payload checksum as required by iAP2 spec.
     */
    fun encodeLinkPacket(
        control: Int,
        seq: Int,
        ack: Int,
        sessionId: Int,
        payload: ByteArray = ByteArray(0),
    ): ByteArray {
        val totalLen = if (payload.isEmpty()) 9 else 9 + payload.size + 1
        val out = ByteArray(totalLen)
        out[0] = 0xFF.toByte()
        out[1] = 0x5A
        out[2] = ((totalLen ushr 8) and 0xFF).toByte()
        out[3] = (totalLen and 0xFF).toByte()
        out[4] = (control and 0xFF).toByte()
        out[5] = (seq and 0xFF).toByte()
        out[6] = (ack and 0xFF).toByte()
        out[7] = (sessionId and 0xFF).toByte()
        out[8] = checksum(out, 0, 8)
        if (payload.isNotEmpty()) {
            System.arraycopy(payload, 0, out, 9, payload.size)
            out[9 + payload.size] = checksum(payload, 0, payload.size)
        }
        return out
    }

    /**
     * Builds the 23-byte iAP2 Link SYN packet matching Lynk & Co 08 (Control Session id=1, type=0, ver=2).
     */
    fun encodeSynPacket(initialSeq: Int): ByteArray {
        val payload = byteArrayOf(
            0x01, // Link Version = 1
            0x05, // Max Outstanding Packets = 5
            0x10, 0x00, // Max Received Packet Length = 4096
            0x05, 0xDC.toByte(), // Retransmission Timeout = 1500ms
            0x02, 0x26, // Cumulative Ack Timeout = 550ms
            0x1E, // Max Retransmissions = 30
            0x01, // Max Cumulative Acks = 1
            0x01, // Session Identifier = 1
            0x00, // Session Type = 0 (Control Session)
            0x02, // Session Version = 2
        )
        return encodeLinkPacket(
            control = CTRL_SYN,
            seq = initialSeq,
            ack = 0,
            sessionId = 0,
            payload = payload,
        )
    }

    /**
     * Builds the 26-byte iAP2 Link SYN packet for CarPlay iAP2-over-Wi-Fi:
     * - Session 1: Control Session (type=0, ver=2)
     * - Session 2: File Transfer Session (type=1, ver=2, aligned with Lynk & Co 08 OEM CiAP2StackCore::enableFileTransfer)
     */
    fun encodeSynPacketWithFileTransfer(initialSeq: Int): ByteArray {
        val payload = byteArrayOf(
            0x01, // Link Version = 1
            0x05, // Max Outstanding Packets = 5
            0x10, 0x00, // Max Received Packet Length = 4096
            0x05, 0xDC.toByte(), // Retransmission Timeout = 1500ms
            0x02, 0x26, // Cumulative Ack Timeout = 550ms
            0x1E, // Max Retransmissions = 30
            0x01, // Max Cumulative Acks = 1
            SESSION_ID_CONTROL.toByte(), SESSION_TYPE_CONTROL.toByte(), 0x02, // Session 1: Control v2
            SESSION_ID_FILE_TRANSFER.toByte(), SESSION_TYPE_FILE_TRANSFER.toByte(), 0x02, // Session 2: FileTransfer v2
        )
        return encodeLinkPacket(
            control = CTRL_SYN,
            seq = initialSeq,
            ack = 0,
            sessionId = 0,
            payload = payload,
        )
    }

    fun encodeAckPacket(seq: Int, ack: Int): ByteArray =
        encodeLinkPacket(control = CTRL_ACK, seq = seq, ack = ack, sessionId = 0)

    fun decodeLinkPacket(raw: ByteArray): LinkPacket? {
        if (raw.size < 9) return null
        if ((raw[0].toInt() and 0xFF) != 0xFF || (raw[1].toInt() and 0xFF) != 0x5A) return null
        val pktLen = ((raw[2].toInt() and 0xFF) shl 8) or (raw[3].toInt() and 0xFF)
        if (pktLen < 9 || pktLen > raw.size) return null
        if (checksum(raw, 0, 8) != raw[8]) return null
        val payload = if (pktLen > 9) {
            val pLen = pktLen - 10
            if (pLen < 0) return null
            val p = raw.copyOfRange(9, 9 + pLen)
            if (checksum(p) != raw[9 + pLen]) return null
            p
        } else {
            ByteArray(0)
        }
        return LinkPacket(
            control = raw[4].toInt() and 0xFF,
            seq = raw[5].toInt() and 0xFF,
            ack = raw[6].toInt() and 0xFF,
            sessionId = raw[7].toInt() and 0xFF,
            payload = payload,
        )
    }

    fun encodeTlv(id: Int, value: ByteArray): ByteArray {
        val len = 4 + value.size
        val out = ByteArray(len)
        out[0] = ((len ushr 8) and 0xFF).toByte()
        out[1] = (len and 0xFF).toByte()
        out[2] = ((id ushr 8) and 0xFF).toByte()
        out[3] = (id and 0xFF).toByte()
        if (value.isNotEmpty()) {
            System.arraycopy(value, 0, out, 4, value.size)
        }
        return out
    }

    fun encodeTlvUtf8Z(id: Int, text: String): ByteArray {
        val utf8 = text.toByteArray(StandardCharsets.UTF_8)
        val z = ByteArray(utf8.size + 1)
        System.arraycopy(utf8, 0, z, 0, utf8.size)
        z[utf8.size] = 0
        return encodeTlv(id, z)
    }

    fun encodeTlvU16(id: Int, v: Int): ByteArray =
        encodeTlv(id, byteArrayOf(((v ushr 8) and 0xFF).toByte(), (v and 0xFF).toByte()))

    fun encodeTlvU32(id: Int, v: Int): ByteArray =
        encodeTlv(
            id,
            byteArrayOf(
                ((v ushr 24) and 0xFF).toByte(),
                ((v ushr 16) and 0xFF).toByte(),
                ((v ushr 8) and 0xFF).toByte(),
                (v and 0xFF).toByte(),
            ),
        )

    fun encodeTlvU8(id: Int, v: Int): ByteArray =
        encodeTlv(id, byteArrayOf((v and 0xFF).toByte()))

    fun encodeTlvEmpty(id: Int): ByteArray = encodeTlv(id, ByteArray(0))

    fun encodeTlvGroup(id: Int, vararg children: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        children.forEach { baos.write(it) }
        return encodeTlv(id, baos.toByteArray())
    }

    /**
     * Encodes an iAP2 Control Session message (`40 40 <len16> <msgId16> <params...>`).
     */
    fun encodeControlMessage(messageId: Int, vararg tlvs: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        tlvs.forEach { body.write(it) }
        val params = body.toByteArray()
        val totalLen = 6 + params.size
        val out = ByteArray(totalLen)
        out[0] = 0x40
        out[1] = 0x40
        out[2] = ((totalLen ushr 8) and 0xFF).toByte()
        out[3] = (totalLen and 0xFF).toByte()
        out[4] = ((messageId ushr 8) and 0xFF).toByte()
        out[5] = (messageId and 0xFF).toByte()
        if (params.isNotEmpty()) {
            System.arraycopy(params, 0, out, 6, params.size)
        }
        return out
    }

    /**
     * Decodes one or more iAP2 Control Session messages from a LinkPacket payload.
     */
    fun decodeControlMessages(payload: ByteArray): List<ControlMessage> {
        val list = mutableListOf<ControlMessage>()
        var off = 0
        while (off + 6 <= payload.size) {
            if (payload[off] != 0x40.toByte() || payload[off + 1] != 0x40.toByte()) break
            val mLen = ((payload[off + 2].toInt() and 0xFF) shl 8) or (payload[off + 3].toInt() and 0xFF)
            val mId = ((payload[off + 4].toInt() and 0xFF) shl 8) or (payload[off + 5].toInt() and 0xFF)
            if (mLen < 6 || off + mLen > payload.size) break
            val params = decodeTlvs(payload, off + 6, off + mLen)
            list.add(ControlMessage(mId, params))
            off += mLen
        }
        return list
    }

    fun decodeTlvs(buf: ByteArray, start: Int, end: Int): List<TlvParam> {
        val out = mutableListOf<TlvParam>()
        var i = start
        while (i + 4 <= end) {
            val pLen = ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            val pId = ((buf[i + 2].toInt() and 0xFF) shl 8) or (buf[i + 3].toInt() and 0xFF)
            if (pLen < 4 || i + pLen > end) break
            out.add(TlvParam(pId, buf.copyOfRange(i + 4, i + pLen)))
            i += pLen
        }
        return out
    }

    const val PLACEHOLDER_SERIAL_NUMBER = "00000000"
    const val PLACEHOLDER_PRODUCT_PLAN_UID = "0000000000000000"
    const val PLACEHOLDER_MODEL = "CarHeadUnit"
    const val PLACEHOLDER_MANUFACTURER = "Qitian"
    const val PLACEHOLDER_VEHICLE_MAKE = "Generic"
    const val PLACEHOLDER_FIRMWARE_VERSION = "1.0.0"

    /**
     * Builds 0x1D01 IdentificationInformation for wireless CarPlay Bluetooth discovery.
     */
    fun buildIdentificationInformation(
        accessoryName: String,
        btMacBytes: ByteArray,
        serialNumber: String = BuildConfig.CARPLAY_ACCESSORY_SERIAL.ifBlank { PLACEHOLDER_SERIAL_NUMBER },
        ppuid: String = BuildConfig.CARPLAY_PRODUCT_PLAN_UID.ifBlank { PLACEHOLDER_PRODUCT_PLAN_UID },
        modelIdentifier: String = BuildConfig.CARPLAY_MODEL.ifBlank { PLACEHOLDER_MODEL },
        manufacturer: String = BuildConfig.CARPLAY_MANUFACTURER.ifBlank { PLACEHOLDER_MANUFACTURER },
        vehicleMake: String = BuildConfig.CARPLAY_VEHICLE_MAKE.ifBlank { PLACEHOLDER_VEHICLE_MAKE },
        firmwareVersion: String = BuildConfig.CARPLAY_FIRMWARE_VERSION.ifBlank { PLACEHOLDER_FIRMWARE_VERSION },
    ): ByteArray {
        val msgSent = byteArrayOf(0xAA.toByte(), 0x06, 0x43, 0x01) // [0xAA06, 0x4301]
        val msgRecv = byteArrayOf(0x43, 0x00) // [0x4300]

        val btComponent = encodeTlvGroup(
            0x0011,
            encodeTlvU16(0x0000, 0x1234),
            encodeTlvUtf8Z(0x0001, accessoryName),
            encodeTlvEmpty(0x0002), // TransportSupportsiAP2Connection
            encodeTlv(0x0003, btMacBytes),
        )

        val vehicleComponent = encodeTlvGroup(
            0x0014,
            encodeTlvU16(0x0000, 0x1236),
            encodeTlvUtf8Z(0x0001, "Vehicle Info"),
            encodeTlvU8(0x0002, 0x02), // Electric
            encodeTlvUtf8Z(0x0006, vehicleMake),
        )

        val wirelessCarPlayComponent = encodeTlvGroup(
            0x0018,
            encodeTlvU16(0x0000, 0x1235),
            encodeTlvUtf8Z(0x0001, accessoryName),
            encodeTlvEmpty(0x0002),
            encodeTlvEmpty(0x0004),
        )

        return encodeControlMessage(
            MSG_IDENTIFICATION_INFORMATION,
            encodeTlvUtf8Z(0x0000, accessoryName),
            encodeTlvUtf8Z(0x0001, modelIdentifier),
            encodeTlvUtf8Z(0x0002, manufacturer),
            encodeTlvUtf8Z(0x0003, serialNumber),
            encodeTlvUtf8Z(0x0004, firmwareVersion),
            encodeTlvUtf8Z(0x0005, "HW1.0"),
            encodeTlv(0x0006, msgSent),
            encodeTlv(0x0007, msgRecv),
            encodeTlvU8(0x0008, 0x00), // PowerProvidingCapability = None
            encodeTlvU16(0x0009, 0x0000), // MaxCurrentDrawn = 0
            encodeTlvUtf8Z(0x000C, "zh"),
            encodeTlvUtf8Z(0x000D, "zh"),
            btComponent,
            vehicleComponent,
            wirelessCarPlayComponent,
            encodeTlvUtf8Z(0x0022, ppuid),
        )
    }

    /**
     * Builds 0x4301 Wireless CarPlay Wi-Fi + AirPlay credential handoff message.
     */
    fun buildCarPlayWifiResponse(
        ssid: String,
        passphrase: String,
        channel: Int,
        ipv6LinkLocal: String,
        securityType: Int = 0x03, // WPA2/WPA3 Personal
        rtspPort: Int = 7000,
        bssidLowercase: String,
        pairingUuid: String,
        srcvers: String = "475.8.2",
    ): ByteArray {
        val wifiGroup = encodeTlvGroup(
            0x0001,
            encodeTlvUtf8Z(0x0000, ssid),
            encodeTlvUtf8Z(0x0001, passphrase),
            encodeTlvU8(0x0002, channel),
            encodeTlvUtf8Z(0x0003, ipv6LinkLocal),
            encodeTlvU8(0x0004, securityType),
        )
        return encodeControlMessage(
            MSG_CARPLAY_WIFI_RESPONSE,
            wifiGroup,
            encodeTlvU32(0x0002, rtspPort),
            encodeTlvUtf8Z(0x0003, bssidLowercase.lowercase()),
            encodeTlvUtf8Z(0x0004, pairingUuid),
            encodeTlvUtf8Z(0x0005, srcvers),
        )
    }

    /**
     * Builds 0x1D01 IdentificationInformation specifically for CarPlay iAP2-over-Wi-Fi tunnel
     * (NowPlaying + RouteGuidance/TBT/LaneGuidance).
     * Kept strictly separate from Bluetooth [buildIdentificationInformation] so BT handoff remains untouched.
     */
    fun buildCarPlayNowPlayingIdentification(
        accessoryName: String,
        btMacBytes: ByteArray = byteArrayOf(0, 0, 0, 0, 0, 0),
        serialNumber: String = BuildConfig.CARPLAY_ACCESSORY_SERIAL.ifBlank { PLACEHOLDER_SERIAL_NUMBER },
        ppuid: String = BuildConfig.CARPLAY_PRODUCT_PLAN_UID.ifBlank { PLACEHOLDER_PRODUCT_PLAN_UID },
        enableRouteGuidance: Boolean = true,
        modelIdentifier: String = BuildConfig.CARPLAY_MODEL.ifBlank { PLACEHOLDER_MODEL },
        manufacturer: String = BuildConfig.CARPLAY_MANUFACTURER.ifBlank { PLACEHOLDER_MANUFACTURER },
        vehicleMake: String = BuildConfig.CARPLAY_VEHICLE_MAKE.ifBlank { PLACEHOLDER_VEHICLE_MAKE },
        firmwareVersion: String = BuildConfig.CARPLAY_FIRMWARE_VERSION.ifBlank { PLACEHOLDER_FIRMWARE_VERSION },
    ): ByteArray {
        // msgSent: [0xAA06, 0x5000, 0x5002, 0x5003] + optional [0x5200, 0x5203]
        val msgSent = if (enableRouteGuidance) {
            byteArrayOf(
                0xAA.toByte(), 0x06,
                0x50, 0x00,
                0x50, 0x02,
                0x50, 0x03,
                0x52, 0x00,
                0x52, 0x03,
            )
        } else {
            byteArrayOf(
                0xAA.toByte(), 0x06,
                0x50, 0x00,
                0x50, 0x02,
                0x50, 0x03,
            )
        }
        // msgRecv: [0x5001] + optional [0x5201, 0x5202, 0x5204]
        val msgRecv = if (enableRouteGuidance) {
            byteArrayOf(
                0x50, 0x01,
                0x52, 0x01,
                0x52, 0x02,
                0x52, 0x04,
            )
        } else {
            byteArrayOf(0x50, 0x01)
        }

        val vehicleComponent = encodeTlvGroup(
            0x0014,
            encodeTlvU16(0x0000, 0x1236),
            encodeTlvUtf8Z(0x0001, "Vehicle Info"),
            encodeTlvU8(0x0002, 0x02), // Electric
            encodeTlvUtf8Z(0x0006, vehicleMake),
        )

        val wirelessCarPlayComponent = encodeTlvGroup(
            0x0018,
            encodeTlvU16(0x0000, 0x1235),
            encodeTlvUtf8Z(0x0001, accessoryName),
            encodeTlvEmpty(0x0002), // TransportSupportsiAP2Connection
            encodeTlvEmpty(0x0004), // TransportSupportsCarPlay
        )

        // RouteGuidanceDisplayComponent (TLV 0x001E):
        // 0x0000 ComponentIdentifier (u16), 0x0001 ComponentName ("navi1"), 0x0004 MaxAfterManeuverRoadNameLength (u16)
        val routeGuidanceComponent = encodeTlvGroup(
            0x001E,
            encodeTlvU16(0x0000, DEFAULT_ROUTE_GUIDANCE_COMPONENT_ID),
            encodeTlvUtf8Z(0x0001, "navi1"),
            encodeTlvU16(0x0004, 24),
        )

        val tlvs = mutableListOf(
            encodeTlvUtf8Z(0x0000, accessoryName),
            encodeTlvUtf8Z(0x0001, modelIdentifier),
            encodeTlvUtf8Z(0x0002, manufacturer),
            encodeTlvUtf8Z(0x0003, serialNumber),
            encodeTlvUtf8Z(0x0004, firmwareVersion),
            encodeTlvUtf8Z(0x0005, "HW1.0"),
            encodeTlv(0x0006, msgSent),
            encodeTlv(0x0007, msgRecv),
            encodeTlvU8(0x0008, 0x00), // PowerProvidingCapability = None
            encodeTlvU16(0x0009, 0x0000), // MaxCurrentDrawn = 0
            encodeTlvUtf8Z(0x000C, "zh"),
            encodeTlvUtf8Z(0x000D, "zh"),
        )
        if (btMacBytes.size == 6 && btMacBytes.any { it.toInt() != 0 }) {
            tlvs.add(
                encodeTlvGroup(
                    0x0011,
                    encodeTlvU16(0x0000, 0x1234),
                    encodeTlvUtf8Z(0x0001, accessoryName),
                    encodeTlvEmpty(0x0002),
                    encodeTlv(0x0003, btMacBytes),
                ),
            )
        }
        tlvs.add(vehicleComponent)
        tlvs.add(wirelessCarPlayComponent)
        if (enableRouteGuidance) {
            tlvs.add(routeGuidanceComponent)
        }
        tlvs.add(encodeTlvUtf8Z(0x0022, ppuid))
        return encodeControlMessage(MSG_IDENTIFICATION_INFORMATION, *tlvs.toTypedArray())
    }

    /**
     * Builds 0x5000 StartNowPlayingUpdates requesting full track metadata, playback status/progress,
     * source App name/bundleId, and Session 2 album artwork file transfer.
     */
    fun buildStartNowPlayingUpdates(): ByteArray {
        val mediaItemGroup = encodeTlvGroup(
            0x0000,
            encodeTlvEmpty(0x0000), // PersistentIdentifier (uint64)
            encodeTlvEmpty(0x0001), // Title (utf8)
            encodeTlvEmpty(0x0004), // PlaybackDurationInMilliseconds (uint32)
            encodeTlvEmpty(0x0006), // AlbumTitle (utf8)
            encodeTlvEmpty(0x0007), // AlbumArtist (utf8)
            encodeTlvEmpty(0x000C), // Artist (utf8)
            encodeTlvEmpty(0x000E), // Genre (utf8)
            encodeTlvEmpty(0x001A), // ArtworkFileTransferIdentifier (uint8)
        )
        val playbackGroup = encodeTlvGroup(
            0x0001,
            encodeTlvEmpty(0x0000), // PlaybackStatus (uint8)
            encodeTlvEmpty(0x0001), // ElapsedTimeInMilliseconds (uint32)
            encodeTlvEmpty(0x0002), // PlaybackQueueIndex (uint32)
            encodeTlvEmpty(0x0003), // PlaybackQueueCount (uint32)
            encodeTlvEmpty(0x0005), // PlaybackShuffleMode (uint8)
            encodeTlvEmpty(0x0006), // PlaybackRepeatMode (uint8)
            encodeTlvEmpty(0x0007), // PlaybackAppName (utf8)
            encodeTlvEmpty(0x000E), // SetElapsedTimeAvailable (bool)
            encodeTlvEmpty(0x0010), // PlaybackAppBundleID (utf8)
        )
        return encodeControlMessage(MSG_START_NOW_PLAYING_UPDATES, mediaItemGroup, playbackGroup)
    }

    /** Builds 0x5002 StopNowPlayingUpdates. */
    fun buildStopNowPlayingUpdates(): ByteArray = encodeControlMessage(MSG_STOP_NOW_PLAYING_UPDATES)

    /** Builds 0x5003 SetNowPlayingInformation (TLV 0x0000 = ElapsedTimeInMilliseconds uint32). */
    fun buildSetNowPlayingElapsedTime(elapsedMs: Long): ByteArray {
        val clamped = elapsedMs.coerceIn(0L, 0xFFFF_FFFFL).toInt()
        return encodeControlMessage(
            MSG_SET_NOW_PLAYING_INFO,
            encodeTlvU32(0x0000, clamped),
        )
    }

    /**
     * Builds 0x5200 StartRouteGuidanceUpdates strictly matching Lynk & Co 08 OEM
     * `CNaviUpdate::startNaviRouteGuidanceUpdate`:
     * - 0x0000: ComponentIdentifier (uint16)
     * - 0x0001 / 0x0002 / 0x0003: Empty capability flags requesting Maneuver + LaneGuidance + Source updates
     */
    fun buildStartRouteGuidanceUpdates(componentId: Int = DEFAULT_ROUTE_GUIDANCE_COMPONENT_ID): ByteArray =
        encodeControlMessage(
            MSG_START_ROUTE_GUIDANCE_UPDATES,
            encodeTlvU16(0x0000, componentId),
            encodeTlvEmpty(0x0001),
            encodeTlvEmpty(0x0002),
            encodeTlvEmpty(0x0003),
        )

    /** Builds 0x5203 StopRouteGuidanceUpdates (0x0000 = ComponentIdentifier uint16). */
    fun buildStopRouteGuidanceUpdates(componentId: Int = DEFAULT_ROUTE_GUIDANCE_COMPONENT_ID): ByteArray =
        encodeControlMessage(
            MSG_STOP_ROUTE_GUIDANCE_UPDATES,
            encodeTlvU16(0x0000, componentId),
        )

    /**
     * Parses 0x5201 RouteGuidanceUpdate strictly matching OEM `CNaviUpdate::handleNaviRouteGuidanceUpdate` (0x00..0x14).
     */
    fun parseRouteGuidanceUpdate(msg: ControlMessage): CarPlayRouteGuidanceUpdate {
        if (msg.messageId != MSG_ROUTE_GUIDANCE_UPDATE) return CarPlayRouteGuidanceUpdate()

        val componentIds = ArrayList<Int>(2)
        var guidanceState: CarPlayRouteGuidanceState? = null
        var maneuverState: Int? = null
        var currentRoadName: String? = null
        var destinationName: String? = null
        var etaSec: Long? = null
        var timeRemainingSec: Long? = null
        var distanceRemainingMeters: Long? = null
        var distanceRemainingDisplayString: String? = null
        var distanceRemainingDisplayUnit: CarPlayDistanceUnit? = null
        var distToNextMeters: Long? = null
        var distToNextDisplayString: String? = null
        var distToNextDisplayUnit: CarPlayDistanceUnit? = null
        var maneuverIndices: MutableList<Int>? = null
        var maneuverCount: Int? = null
        var guidanceShownInApp: Boolean? = null
        var currentLaneIdx: Int? = null
        var laneTotalCount: Int? = null
        var laneShownInApp: Boolean? = null
        var sourceName: String? = null
        var sourceSupportsRg: Boolean? = null

        for (p in msg.params) {
            when (p.id) {
                0x0000 -> decodeU16(p.value)?.let { componentIds.add(it) }
                0x0001 -> decodeU8(p.value)?.let { guidanceState = CarPlayRouteGuidanceState.fromRaw(it) }
                0x0002 -> decodeU8(p.value)?.let { maneuverState = it }
                0x0003 -> currentRoadName = decodeUtf8Z(p.value)
                0x0004 -> destinationName = decodeUtf8Z(p.value)
                0x0005 -> decodeU64(p.value)?.let { etaSec = it }
                0x0006 -> decodeU64(p.value)?.let { timeRemainingSec = it }
                0x0007 -> decodeU32(p.value)?.let { distanceRemainingMeters = it }
                0x0008 -> distanceRemainingDisplayString = decodeUtf8Z(p.value)
                0x0009 -> decodeU8(p.value)?.let { distanceRemainingDisplayUnit = CarPlayDistanceUnit.fromRaw(it) }
                0x000A -> decodeU32(p.value)?.let { distToNextMeters = it }
                0x000B -> distToNextDisplayString = decodeUtf8Z(p.value)
                0x000C -> decodeU8(p.value)?.let { distToNextDisplayUnit = CarPlayDistanceUnit.fromRaw(it) }
                0x000D -> decodeU16(p.value)?.let { idx ->
                    val list = maneuverIndices ?: ArrayList<Int>(2).also { maneuverIndices = it }
                    list.add(idx)
                }
                0x000E -> decodeU16(p.value)?.let { maneuverCount = it }
                0x000F -> decodeU8(p.value)?.let { guidanceShownInApp = it != 0 }
                0x0010 -> decodeU16(p.value)?.let { currentLaneIdx = it }
                0x0011 -> decodeU16(p.value)?.let { laneTotalCount = it }
                0x0012 -> decodeU8(p.value)?.let { laneShownInApp = it != 0 }
                0x0013 -> sourceName = decodeUtf8Z(p.value)
                0x0014 -> decodeU8(p.value)?.let { sourceSupportsRg = it != 0 }
            }
        }

        return CarPlayRouteGuidanceUpdate(
            componentIds = componentIds,
            guidanceState = guidanceState,
            maneuverState = maneuverState,
            currentRoadName = currentRoadName,
            destinationName = destinationName,
            estimatedTimeOfArrivalSec = etaSec,
            timeRemainingSec = timeRemainingSec,
            distanceRemainingMeters = distanceRemainingMeters,
            distanceRemainingDisplayString = distanceRemainingDisplayString,
            distanceRemainingDisplayUnit = distanceRemainingDisplayUnit,
            distanceToNextManeuverMeters = distToNextMeters,
            distanceToNextManeuverDisplayString = distToNextDisplayString,
            distanceToNextManeuverDisplayUnit = distToNextDisplayUnit,
            currentManeuverIndices = maneuverIndices,
            maneuverCount = maneuverCount,
            guidanceShownInApp = guidanceShownInApp,
            currentLaneGuidanceIndex = currentLaneIdx,
            laneGuidanceTotalCount = laneTotalCount,
            laneGuidanceShownInApp = laneShownInApp,
            sourceName = sourceName,
            sourceSupportsRouteGuidance = sourceSupportsRg,
        )
    }

    /**
     * Parses 0x5202 RouteGuidanceManeuverUpdate strictly matching OEM
     * `CNaviUpdate::handleNaviRouteGuidanceManeuverUpdate` (0x00..0x0B).
     */
    fun parseRouteGuidanceManeuverUpdate(msg: ControlMessage): CarPlayManeuverUpdate {
        if (msg.messageId != MSG_ROUTE_GUIDANCE_MANEUVER_UPDATE) return CarPlayManeuverUpdate()

        val componentIds = ArrayList<Int>(2)
        var index = -1
        var description = ""
        var maneuverType = -1
        var afterManeuverRoadName = ""
        var distanceBetweenMeters = 0L
        var distanceBetweenDisplayStr = ""
        var distanceBetweenUnit: CarPlayDistanceUnit? = null
        var drivingSide = 0
        var junctionType = 0

        for (p in msg.params) {
            when (p.id) {
                0x0000 -> decodeU16(p.value)?.let { componentIds.add(it) }
                0x0001 -> decodeU16(p.value)?.let { index = it }
                0x0002 -> description = decodeUtf8Z(p.value)
                0x0003 -> decodeU8(p.value)?.let { maneuverType = it }
                0x0004 -> afterManeuverRoadName = decodeUtf8Z(p.value)
                0x0005 -> decodeU32(p.value)?.let { distanceBetweenMeters = it }
                0x0006 -> distanceBetweenDisplayStr = decodeUtf8Z(p.value)
                0x0007 -> decodeU8(p.value)?.let { distanceBetweenUnit = CarPlayDistanceUnit.fromRaw(it) }
                0x0008 -> decodeU8(p.value)?.let { drivingSide = it }
                0x0009 -> decodeU8(p.value)?.let { junctionType = it }
            }
        }

        return CarPlayManeuverUpdate(
            componentIds = componentIds,
            index = index,
            description = description,
            maneuverType = maneuverType,
            afterManeuverRoadName = afterManeuverRoadName,
            distanceBetweenManeuverMeters = distanceBetweenMeters,
            distanceBetweenManeuverDisplayString = distanceBetweenDisplayStr,
            distanceBetweenManeuverDisplayUnit = distanceBetweenUnit,
            drivingSide = drivingSide,
            junctionType = junctionType,
        )
    }

    /**
     * Parses 0x5204 LaneGuidanceInformation strictly matching OEM
     * `CNaviUpdate::handleLaneGuidanceInformationUpdate` + `handleLaneInfo`.
     */
    fun parseLaneGuidanceInformation(msg: ControlMessage): CarPlayLaneGuidanceUpdate {
        if (msg.messageId != MSG_LANE_GUIDANCE_INFORMATION) return CarPlayLaneGuidanceUpdate()

        var componentId = 0
        var laneGuidanceIndex = -1
        var description = ""
        val lanes = ArrayList<CarPlayLaneInfo>()

        for (p in msg.params) {
            when (p.id) {
                0x0000 -> decodeU16(p.value)?.let { componentId = it }
                0x0001 -> decodeU16(p.value)?.let { laneGuidanceIndex = it }
                0x0002 -> {
                    val subs = decodeTlvs(p.value, 0, p.value.size)
                    var laneIdx = lanes.size
                    var laneStatus = CarPlayLaneInfo.STATUS_UNSPECIFIED
                    val angles = ArrayList<Int>(4)
                    var highlightAngle: Int? = null
                    for (sub in subs) {
                        when (sub.id) {
                            0x0000 -> decodeU16(sub.value)?.let { laneIdx = it }
                            0x0001 -> decodeU8(sub.value)?.let { laneStatus = it }
                            0x0002 -> decodeS16(sub.value)?.let { angles.add(it) }
                            0x0003 -> decodeS16(sub.value)?.let { highlightAngle = it }
                        }
                    }
                    lanes.add(
                        CarPlayLaneInfo(
                            index = laneIdx,
                            status = laneStatus,
                            angles = angles,
                            highlightAngle = highlightAngle,
                        ),
                    )
                }
                0x0003 -> description = decodeUtf8Z(p.value)
            }
        }

        return CarPlayLaneGuidanceUpdate(
            componentId = componentId,
            index = laneGuidanceIndex,
            lanes = lanes,
            description = description,
        )
    }

    /**
     * Parses 0x5001 NowPlayingUpdate incremental TLV groups:
     * - Group 0x0000 MediaItemAttributes: 0x00/0x01/0x04/0x06/0x07/0x0C/0x0E/0x1A
     * - Group 0x0001 PlaybackAttributes:  0x00/0x01/0x02/0x03/0x05/0x06/0x07/0x0E/0x10
     */
    fun parseNowPlayingUpdate(msg: ControlMessage): CarPlayNowPlayingDelta {
        if (msg.messageId != MSG_NOW_PLAYING_UPDATE) return CarPlayNowPlayingDelta()

        var persistentId: Long? = null
        var title: String? = null
        var artist: String? = null
        var albumTitle: String? = null
        var albumArtist: String? = null
        var genre: String? = null
        var durationMs: Long? = null
        var artworkTransferId: Int? = null

        var playbackStatus: CarPlayPlaybackStatus? = null
        var elapsedMs: Long? = null
        var queueIndex: Int? = null
        var queueCount: Int? = null
        var shuffleMode: Int? = null
        var repeatMode: Int? = null
        var appName: String? = null
        var appBundleId: String? = null
        var setElapsedTimeAvailable: Boolean? = null

        for (group in msg.params) {
            when (group.id) {
                0x0000 -> {
                    val subs = decodeTlvs(group.value, 0, group.value.size)
                    for (sub in subs) {
                        when (sub.id) {
                            0x0000 -> decodeU64(sub.value)?.let { persistentId = it }
                            0x0001 -> title = decodeUtf8Z(sub.value)
                            0x0004 -> decodeU32(sub.value)?.let { durationMs = it }
                            0x0006 -> albumTitle = decodeUtf8Z(sub.value)
                            0x0007 -> albumArtist = decodeUtf8Z(sub.value)
                            0x000C -> artist = decodeUtf8Z(sub.value)
                            0x000E -> genre = decodeUtf8Z(sub.value)
                            0x001A -> decodeU8(sub.value)?.let { artworkTransferId = it }
                        }
                    }
                }

                0x0001 -> {
                    val subs = decodeTlvs(group.value, 0, group.value.size)
                    for (sub in subs) {
                        when (sub.id) {
                            0x0000 -> decodeU8(sub.value)?.let { playbackStatus = CarPlayPlaybackStatus.fromRaw(it) }
                            0x0001 -> decodeU32(sub.value)?.let { elapsedMs = it }
                            0x0002 -> decodeU32(sub.value)?.let { queueIndex = it.toInt() }
                            0x0003 -> decodeU32(sub.value)?.let { queueCount = it.toInt() }
                            0x0005 -> decodeU8(sub.value)?.let { shuffleMode = it }
                            0x0006 -> decodeU8(sub.value)?.let { repeatMode = it }
                            0x0007 -> appName = decodeUtf8Z(sub.value)
                            0x000E -> decodeU8(sub.value)?.let { setElapsedTimeAvailable = it != 0 }
                            0x0010 -> appBundleId = decodeUtf8Z(sub.value)
                        }
                    }
                }
            }
        }

        return CarPlayNowPlayingDelta(
            persistentId = persistentId,
            title = title,
            artist = artist,
            albumTitle = albumTitle,
            albumArtist = albumArtist,
            genre = genre,
            durationMs = durationMs,
            artworkTransferId = artworkTransferId,
            playbackStatus = playbackStatus,
            elapsedMs = elapsedMs,
            queueIndex = queueIndex,
            queueCount = queueCount,
            shuffleMode = shuffleMode,
            repeatMode = repeatMode,
            appName = appName,
            appBundleId = appBundleId,
            setElapsedTimeAvailable = setElapsedTimeAvailable,
        )
    }

    fun decodeUtf8Z(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        var end = bytes.size
        while (end > 0 && bytes[end - 1].toInt() == 0) {
            end--
        }
        return if (end <= 0) "" else String(bytes, 0, end, StandardCharsets.UTF_8)
    }

    fun decodeU8(bytes: ByteArray): Int? =
        if (bytes.isNotEmpty()) bytes[0].toInt() and 0xFF else null

    fun decodeU16(bytes: ByteArray): Int? {
        if (bytes.size < 2) return null
        return ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
    }

    fun decodeS16(bytes: ByteArray): Int? {
        val u16 = decodeU16(bytes) ?: return null
        return u16.toShort().toInt()
    }

    fun decodeU32(bytes: ByteArray): Long? {
        if (bytes.size < 4) return null
        return ((bytes[0].toLong() and 0xFFL) shl 24) or
            ((bytes[1].toLong() and 0xFFL) shl 16) or
            ((bytes[2].toLong() and 0xFFL) shl 8) or
            (bytes[3].toLong() and 0xFFL)
    }

    fun decodeU64(bytes: ByteArray): Long? {
        if (bytes.size < 8) return null
        var v = 0L
        for (i in 0 until 8) {
            v = (v shl 8) or (bytes[i].toLong() and 0xFFL)
        }
        return v
    }

    fun parseMacBytes(mac: String): ByteArray {
        val parts = mac.trim().split(":")
        if (parts.size != 6) return byteArrayOf(0, 0, 0, 0, 0, 0)
        return ByteArray(6) { idx -> parts[idx].toInt(16).toByte() }
    }

    fun msgName(id: Int): String = when (id) {
        MSG_START_IDENTIFICATION -> "StartIdentification(0x1D00)"
        MSG_IDENTIFICATION_INFORMATION -> "IdentificationInformation(0x1D01)"
        MSG_IDENTIFICATION_ACCEPTED -> "IdentificationAccepted(0x1D02)"
        MSG_IDENTIFICATION_REJECTED -> "IdentificationRejected(0x1D03)"
        MSG_REQ_AUTH_CERT -> "RequestAuthCert(0xAA00)"
        MSG_AUTH_CERT -> "AuthCert(0xAA01)"
        MSG_REQ_AUTH_CHALLENGE -> "RequestAuthChallenge(0xAA02)"
        MSG_AUTH_CHALLENGE_RESPONSE -> "AuthChallengeResponse(0xAA03)"
        MSG_AUTH_FAILED -> "AuthFailed(0xAA04)"
        MSG_AUTH_SUCCEEDED -> "AuthSucceeded(0xAA05)"
        MSG_AUTH_CERT_SERIAL -> "AuthCertSerial(0xAA06)"
        MSG_CARPLAY_WIFI_REQUEST -> "CarPlayWiFiRequest(0x4300)"
        MSG_CARPLAY_WIFI_RESPONSE -> "CarPlayWiFiResponse(0x4301)"
        MSG_START_NOW_PLAYING_UPDATES -> "StartNowPlayingUpdates(0x5000)"
        MSG_NOW_PLAYING_UPDATE -> "NowPlayingUpdate(0x5001)"
        MSG_STOP_NOW_PLAYING_UPDATES -> "StopNowPlayingUpdates(0x5002)"
        MSG_SET_NOW_PLAYING_INFO -> "SetNowPlayingInformation(0x5003)"
        MSG_START_ROUTE_GUIDANCE_UPDATES -> "StartRouteGuidanceUpdates(0x5200)"
        MSG_ROUTE_GUIDANCE_UPDATE -> "RouteGuidanceUpdate(0x5201)"
        MSG_ROUTE_GUIDANCE_MANEUVER_UPDATE -> "RouteGuidanceManeuverUpdate(0x5202)"
        MSG_STOP_ROUTE_GUIDANCE_UPDATES -> "StopRouteGuidanceUpdates(0x5203)"
        MSG_LANE_GUIDANCE_INFORMATION -> "LaneGuidanceInformation(0x5204)"
        else -> "Msg(0x${id.toString(16).uppercase().padStart(4, '0')})"
    }
}
