package com.qqmusic.car.carplay.hid

import kotlin.math.roundToInt

/**
 * Apple CarPlay USB HID Consumer Control 媒体控制按键位掩码（匹配 [CarPlayHidTouch.CONSUMER_CONTROL_DESCRIPTOR]）。
 */
enum class CarPlayMediaKey(val bitMask: Int, val label: String) {
    NEXT_TRACK(0x01, "下一首"),
    PREV_TRACK(0x02, "上一首"),
    PLAY_PAUSE(0x04, "播放/暂停"),
    PLAY(0x08, "播放"),
    PAUSE(0x10, "暂停"),
}

/**
 * Standard Apple CarPlay USB HID descriptors & report builders:
 * 1. Single-Touch Absolute Digitizer (uuid = "1", 5-byte report)
 * 2. Consumer Control Media Keys (uuid = "2", 1-byte report: Next / Prev / PlayPause / Play / Pause)
 *
 * Logical range: 0..4095 for both X and Y (12-bit precision -> sub-pixel accuracy on 1626x1440 & 2560x1440).
 * Touch report layout (5 bytes, no Report ID):
 *   byte 0: bit 0 = Tip Switch (touch down), bit 1 = In Range, bits 2..7 = padding (0)
 *   byte 1..2: uint16 LE X (0..4095)
 *   byte 3..4: uint16 LE Y (0..4095)
 */
object CarPlayHidTouch {
    const val LOGICAL_MAX = 4095

    /**
     * 标准 USB HID Consumer Control 媒体按键描述符（1 字节无 Report ID）：
     * - bit 0 (0x01): Scan Next Track (0xB5)
     * - bit 1 (0x02): Scan Previous Track (0xB6)
     * - bit 2 (0x04): Play/Pause (0xCD)
     * - bit 3 (0x08): Play (0xB0)
     * - bit 4 (0x10): Pause (0xB1)
     * - bits 5..7: Constant padding
     */
    val CONSUMER_CONTROL_DESCRIPTOR: ByteArray = byteArrayOf(
        0x05, 0x0C,             // Usage Page (Consumer)
        0x09, 0x01,             // Usage (Consumer Control)
        0xA1.toByte(), 0x01,    // Collection (Application)
        0x15, 0x00,             //   Logical Minimum (0)
        0x25, 0x01,             //   Logical Maximum (1)
        0x75, 0x01,             //   Report Size (1)
        0x95.toByte(), 0x05,    //   Report Count (5)
        0x09, 0xB5.toByte(),    //   Usage (Scan Next Track)     -> bit 0 (0x01)
        0x09, 0xB6.toByte(),    //   Usage (Scan Previous Track) -> bit 1 (0x02)
        0x09, 0xCD.toByte(),    //   Usage (Play/Pause)          -> bit 2 (0x04)
        0x09, 0xB0.toByte(),    //   Usage (Play)                -> bit 3 (0x08)
        0x09, 0xB1.toByte(),    //   Usage (Pause)               -> bit 4 (0x10)
        0x81.toByte(), 0x02,    //   Input (Data, Variable, Absolute)
        0x75, 0x03,             //   Report Size (3)
        0x95.toByte(), 0x01,    //   Report Count (1)
        0x81.toByte(), 0x01,    //   Input (Constant) -> pads flags byte to 8 bits
        0xC0.toByte(),          // End Collection
    )

    val TOUCHSCREEN_DESCRIPTOR: ByteArray = byteArrayOf(
        0x05, 0x0D, // Usage Page (Digitizer)
        0x09, 0x04, // Usage (Touch Screen)
        0xA1.toByte(), 0x01, // Collection (Application)
        0x09, 0x22, //   Usage (Finger)
        0xA1.toByte(), 0x02, //   Collection (Logical)
        0x09, 0x42, //     Usage (Tip Switch)
        0x09, 0x32, //     Usage (In Range)
        0x15, 0x00, //     Logical Minimum (0)
        0x25, 0x01, //     Logical Maximum (1)
        0x75, 0x01, //     Report Size (1)
        0x95.toByte(), 0x02, //     Report Count (2)
        0x81.toByte(), 0x02, //     Input (Data, Variable, Absolute)
        0x75, 0x06, //     Report Size (6)
        0x95.toByte(), 0x01, //     Report Count (1)
        0x81.toByte(), 0x01, //     Input (Constant) -> pads flags byte to 8 bits
        0x05, 0x01, //     Usage Page (Generic Desktop)
        0x09, 0x30, //     Usage (X)
        0x09, 0x31, //     Usage (Y)
        0x15, 0x00, //     Logical Minimum (0)
        0x26, 0xFF.toByte(), 0x0F, // Logical Maximum (4095)
        0x75, 0x10, //     Report Size (16)
        0x95.toByte(), 0x02, //     Report Count (2)
        0x81.toByte(), 0x02, //     Input (Data, Variable, Absolute)
        0xC0.toByte(), //   End Collection
        0xC0.toByte(), // End Collection
    )

    fun buildReport(normX: Float, normY: Float, pressed: Boolean): ByteArray {
        val x = (normX.coerceIn(0f, 1f) * LOGICAL_MAX).roundToInt().coerceIn(0, LOGICAL_MAX)
        val y = (normY.coerceIn(0f, 1f) * LOGICAL_MAX).roundToInt().coerceIn(0, LOGICAL_MAX)
        val flags = if (pressed) 0x03 else 0x00 // TipSwitch(bit0) + InRange(bit1)
        return byteArrayOf(
            flags.toByte(),
            (x and 0xFF).toByte(),
            ((x ushr 8) and 0xFF).toByte(),
            (y and 0xFF).toByte(),
            ((y ushr 8) and 0xFF).toByte(),
        )
    }

    fun buildReportFromView(
        xPx: Float,
        yPx: Float,
        viewWidth: Int,
        viewHeight: Int,
        pressed: Boolean,
    ): ByteArray {
        val nx = if (viewWidth > 0) xPx / viewWidth.toFloat() else 0f
        val ny = if (viewHeight > 0) yPx / viewHeight.toFloat() else 0f
        return buildReport(nx, ny, pressed)
    }

    /** 构造 1 字节 USB HID Consumer Control 按键报告（`mask = 0` 为全键抬起释放）。 */
    fun buildConsumerReport(mask: Int): ByteArray = byteArrayOf((mask and 0x1F).toByte())

    fun buildConsumerReport(key: CarPlayMediaKey, pressed: Boolean): ByteArray =
        buildConsumerReport(if (pressed) key.bitMask else 0)
}
