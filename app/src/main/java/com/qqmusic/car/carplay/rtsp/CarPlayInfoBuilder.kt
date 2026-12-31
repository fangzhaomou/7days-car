package com.qqmusic.car.carplay.rtsp

import com.qqmusic.car.BuildConfig
import com.qqmusic.car.carplay.audio.CarPlayAudioFormats
import com.qqmusic.car.carplay.hid.CarPlayHidTouch
import com.qqmusic.car.carplay.protocol.BinaryPlist

enum class DisplayPreset(
    val label: String,
    val widthPx: Int,
    val heightPx: Int,
    val widthPhysicalMm: Int,
    val heightPhysicalMm: Int,
) {
    SPLIT_1632x1344(
        label = "1632×1344 (三栏安全区推荐)",
        widthPx = 1632, // 16-pixel macroblock aligned (16 * 102)
        heightPx = 1344, // 16-pixel macroblock aligned (16 * 84), exact match for 1600 - 96(top) - 160(bottom)
        widthPhysicalMm = 210,
        heightPhysicalMm = 173,
    ),
    SPLIT_1632x1440(
        label = "1632×1440 (三栏全高)",
        widthPx = 1632,
        heightPx = 1440,
        widthPhysicalMm = 210,
        heightPhysicalMm = 186,
    ),
    FULL_2560x1440(
        label = "2560×1440 (原厂全屏)",
        widthPx = 2560,
        heightPx = 1440,
        widthPhysicalMm = 330,
        heightPhysicalMm = 186,
    ),
}

/**
 * Builds Apple CarPlay `GET /info` response dictionary (bplist00) strictly compliant with
 * Apple CarPlay AIS (bluetoothIDs, displays, audioFormats, audioLatencies, hidDevices, modes).
 */
object CarPlayInfoBuilder {
    const val MAIN_DISPLAY_UUID = "e5f7a68d-7b0f-4305-984b-974f677a150b"
    // Instrument cluster secondary display UUID (1920x720)
    const val ALT_DISPLAY_UUID = "e5f7a68d-7b0f-4305-984b-b051a776f479"
    const val ALT_DISPLAY_WIDTH_PX = 1920
    const val ALT_DISPLAY_HEIGHT_PX = 720
    const val ALT_DISPLAY_WIDTH_PHYSICAL_MM = 244
    const val ALT_DISPLAY_HEIGHT_PHYSICAL_MM = 92
    const val ALT_DISPLAY_MAX_FPS = 30
    const val ALT_DISPLAY_DEFAULT_URL = "maps:/car/instrumentcluster/map"
    const val TOUCHSCREEN_HID_UUID = "1"
    const val MEDIA_HID_UUID = "2"

    // Wireless CarPlay feature capability bitmask
    const val OEM_CARPLAY_FEATURES = 0x0000_0061_0404_0280L

    // Apple CarPlay AIS resource transfer constraints:
    // 100 = Anytime, 500 = UserInitiated, 1000 = Never.
    const val CONSTRAINT_ANYTIME = 100
    const val CONSTRAINT_USER_INITIATED = 500
    const val CONSTRAINT_NEVER = 1000

    // Apple CarPlay AIS appearance enums:
    // appearanceMode: 0 = Light, 1 = Dark; appearanceSetting: 0 = Automatic (head-unit controlled).
    const val APPEARANCE_MODE_LIGHT = 0
    const val APPEARANCE_MODE_DARK = 1
    const val APPEARANCE_SETTING_AUTOMATIC = 0

    fun appearanceModeFor(nightMode: Boolean): Int =
        if (nightMode) APPEARANCE_MODE_DARK else APPEARANCE_MODE_LIGHT

    private const val FMT_PCM_VOICE_IN_OUT = CarPlayAudioFormats.MASK_VOICE_PCM_16 // 0x54
    private const val FMT_PCM_COMPAT_OUT = CarPlayAudioFormats.MASK_COMPAT_PCM_16
    private const val FMT_WIRELESS_DEFAULT_IN = CarPlayAudioFormats.MASK_WIRELESS_DEFAULT_IO // 0x30000050
    private const val FMT_WIRELESS_DEFAULT_OUT = CarPlayAudioFormats.MASK_WIRELESS_DEFAULT_OUT // 0x7000CC50
    private const val FMT_WIRELESS_MEDIA_OUT = CarPlayAudioFormats.MASK_WIRELESS_MEDIA_OUT // 0x00C08800
    private const val FMT_WIRELESS_NAVI_ALT_OUT = CarPlayAudioFormats.MASK_WIRELESS_NAVI_ALT_OUT // 0x4000CC00
    private const val FMT_WIRELESS_TELEPHONY_IO = CarPlayAudioFormats.MASK_WIRELESS_TELEPHONY_IO // 0x70000154
    private const val FMT_WIRELESS_SPEECH_IO = CarPlayAudioFormats.MASK_WIRELESS_SPEECH_IO // 0x20000040

    fun buildInfoMap(
        preset: DisplayPreset,
        deviceMac: String,
        bluetoothMac: String,
        pairingUuid: String,
        @Suppress("UNUSED_PARAMETER") ed25519PubKey32: ByteArray,
        accessoryName: String = "领克 08",
        sourceVersion: String = "475.8.2",
        nightMode: Boolean = false,
        keepHeadUnitMainAudio: Boolean = true,
        opusUplinkSupported: Boolean = true,
        altScreenEnabled: Boolean = false,
        altScreenInitialUrl: String = ALT_DISPLAY_DEFAULT_URL,
    ): Map<String, Any> {
        // Main display descriptor with UI & map appearance settings
        val appearanceMode = appearanceModeFor(nightMode)
        val mainDisplay = linkedMapOf<String, Any>(
            "uuid" to MAIN_DISPLAY_UUID,
            "type" to 110,
            "maxFPS" to 60,
            "widthPixels" to preset.widthPx,
            "heightPixels" to preset.heightPx,
            "widthPhysical" to preset.widthPhysicalMm,
            "heightPhysical" to preset.heightPhysicalMm,
            "features" to 0x08, // HiFiTouch (carplay.ini: HiFiTouch=YES, LoFiTouch=NO, Knob=NO)
            "primaryInputDevice" to 1, // Touchscreen
            "uiAppearanceMode" to appearanceMode,
            "uiAppearanceSetting" to APPEARANCE_SETTING_AUTOMATIC,
            "mapAppearanceMode" to appearanceMode,
            "mapAppearanceSetting" to APPEARANCE_SETTING_AUTOMATIC,
        )

        val displays = ArrayList<Map<String, Any>>(2).apply {
            add(mainDisplay)
            if (altScreenEnabled) {
                add(buildAltScreenDisplayDict(appearanceMode = appearanceMode, initialUrl = altScreenInitialUrl))
            }
        }

        val touchHid = linkedMapOf<String, Any>(
            "uuid" to TOUCHSCREEN_HID_UUID,
            "name" to "TouchScreen",
            "displayUUID" to MAIN_DISPLAY_UUID,
            "hidProductID" to 0x2023,
            "hidVendorID" to 0x1A98,
            "hidCountryCode" to 0,
            "hidDescriptor" to CarPlayHidTouch.TOUCHSCREEN_DESCRIPTOR,
        )

        val consumerHid = linkedMapOf<String, Any>(
            "uuid" to MEDIA_HID_UUID,
            "name" to "ConsumerControl",
            "displayUUID" to MAIN_DISPLAY_UUID,
            "hidProductID" to 0x2024,
            "hidVendorID" to 0x1A98,
            "hidCountryCode" to 0,
            "hidDescriptor" to CarPlayHidTouch.CONSUMER_CONTROL_DESCRIPTOR,
        )

        // 若精简车机 ROM 裁剪了 OPUS 编码器，双向流的上行输入仅宣告 PCM 兜底；
        // 纯下行导航 (type=101 AltAudio & type=100 alert) 仅用 Android 10+ 必选 OPUS 解码器，始终保留 OPUS 48k。
        val defaultInputMask = if (opusUplinkSupported) {
            FMT_WIRELESS_DEFAULT_IN
        } else {
            CarPlayAudioFormats.PCM_16K_16B_MONO or CarPlayAudioFormats.PCM_24K_16B_MONO
        }
        val telephonyInputMask = if (opusUplinkSupported) {
            FMT_WIRELESS_TELEPHONY_IO
        } else {
            FMT_PCM_VOICE_IN_OUT or CarPlayAudioFormats.PCM_32K_16B_MONO
        }
        val speechInputMask = if (opusUplinkSupported) {
            FMT_WIRELESS_SPEECH_IO
        } else {
            CarPlayAudioFormats.PCM_24K_16B_MONO
        }

        // 无线 CarPlay 音频格式协商表：
        // 导航/提示音(type=101 AltAudio & type=100 alert) 与语音优先声明 OPUS，
        // 无线媒体音乐走 type=102 (MainHighAudio UDP+controlPort, AAC-LC 48k) 或 type=100 media。
        val audioFormats = listOf(
            linkedMapOf<String, Any>(
                "type" to 100,
                "audioType" to "compatibility",
                "audioInputFormats" to FMT_PCM_VOICE_IN_OUT,
                "audioOutputFormats" to FMT_PCM_COMPAT_OUT,
            ),
            linkedMapOf<String, Any>(
                "type" to 100,
                "audioType" to "default",
                "audioInputFormats" to defaultInputMask,
                "audioOutputFormats" to FMT_WIRELESS_DEFAULT_OUT,
            ),
            linkedMapOf<String, Any>(
                "type" to 100,
                "audioType" to "media",
                "audioInputFormats" to 0L,
                "audioOutputFormats" to FMT_WIRELESS_MEDIA_OUT,
            ),
            linkedMapOf<String, Any>(
                "type" to 100,
                "audioType" to "alert",
                "audioInputFormats" to 0L,
                "audioOutputFormats" to FMT_WIRELESS_NAVI_ALT_OUT,
            ),
            linkedMapOf<String, Any>(
                "type" to 100,
                "audioType" to "telephony",
                "audioInputFormats" to telephonyInputMask,
                "audioOutputFormats" to if (opusUplinkSupported) FMT_WIRELESS_TELEPHONY_IO else telephonyInputMask,
            ),
            linkedMapOf<String, Any>(
                "type" to 100,
                "audioType" to "speechRecognition",
                "audioInputFormats" to speechInputMask,
                "audioOutputFormats" to if (opusUplinkSupported) FMT_WIRELESS_SPEECH_IO else speechInputMask,
            ),
            linkedMapOf<String, Any>(
                "type" to 102,
                "audioType" to "media",
                "audioInputFormats" to 0L,
                "audioOutputFormats" to FMT_WIRELESS_MEDIA_OUT,
            ),
            linkedMapOf<String, Any>(
                "type" to 101,
                "audioType" to "compatibility",
                "audioInputFormats" to 0L,
                "audioOutputFormats" to FMT_WIRELESS_NAVI_ALT_OUT,
            ),
            linkedMapOf<String, Any>(
                "type" to 101,
                "audioType" to "default",
                "audioInputFormats" to 0L,
                "audioOutputFormats" to FMT_WIRELESS_NAVI_ALT_OUT,
            ),
        )

        // 对齐原厂 AirPlayInfoArrayAddAudioLatency：覆盖每个 (type, audioType) 声明的 16k/24k/44.1k/48k 参数
        val audioLatencies = listOf(
            latencyEntry(100, "default", sr = 16000, ss = 16, ch = 1, inUs = 60000, outUs = 35000),
            latencyEntry(100, "default", sr = 24000, ss = 16, ch = 1, inUs = 60000, outUs = 35000),
            latencyEntry(100, "default", sr = 44100, ss = 16, ch = 1, inUs = null, outUs = 35000),
            latencyEntry(100, "default", sr = 44100, ss = 16, ch = 2, inUs = null, outUs = 35000),
            latencyEntry(100, "default", sr = 48000, ss = 16, ch = 1, inUs = null, outUs = 35000),
            latencyEntry(100, "default", sr = 48000, ss = 16, ch = 2, inUs = null, outUs = 35000),
            latencyEntry(100, "media", sr = 44100, ss = 16, ch = 2, inUs = null, outUs = 35000),
            latencyEntry(100, "media", sr = 48000, ss = 16, ch = 2, inUs = null, outUs = 35000),
            latencyEntry(102, "media", sr = 44100, ss = 16, ch = 2, inUs = null, outUs = 35000),
            latencyEntry(102, "media", sr = 48000, ss = 16, ch = 2, inUs = null, outUs = 35000),
            latencyEntry(100, "alert", sr = 44100, ss = 16, ch = 1, inUs = null, outUs = 35000),
            latencyEntry(100, "alert", sr = 44100, ss = 16, ch = 2, inUs = null, outUs = 35000),
            latencyEntry(100, "alert", sr = 48000, ss = 16, ch = 1, inUs = null, outUs = 35000),
            latencyEntry(100, "alert", sr = 48000, ss = 16, ch = 2, inUs = null, outUs = 35000),
            latencyEntry(100, "telephony", sr = 16000, ss = 16, ch = 1, inUs = 60000, outUs = 35000),
            latencyEntry(100, "telephony", sr = 24000, ss = 16, ch = 1, inUs = 60000, outUs = 35000),
            latencyEntry(100, "telephony", sr = 48000, ss = 16, ch = 1, inUs = 60000, outUs = 35000),
            latencyEntry(100, "speechRecognition", sr = 24000, ss = 16, ch = 1, inUs = 60000, outUs = 35000),
            latencyEntry(101, "default", sr = 44100, ss = 16, ch = 1, inUs = null, outUs = 35000),
            latencyEntry(101, "default", sr = 44100, ss = 16, ch = 2, inUs = null, outUs = 35000),
            latencyEntry(101, "default", sr = 48000, ss = 16, ch = 1, inUs = null, outUs = 35000),
            latencyEntry(101, "default", sr = 48000, ss = 16, ch = 2, inUs = null, outUs = 35000),
        )

        // When keepHeadUnitMainAudio=true:
        // - MainAudio (resourceID=2) keeps permanentEntity=2 (Accessory) so connecting CarPlay never interrupts
        //   head-unit QQ Music;
        // - borrowConstraint MUST be Anytime(100) (NEVER 1000!) and takeConstraint UserInitiated(500),
        //   so Apple Maps / Amap / Baidu Maps navigation alerts, Siri & calls can always use AltAudio(101)
        //   or borrow MainAudio(100 alert/default) to play through the headrest bus instead of iPhone speaker!
        // - MainAudio ownership is authoritatively declared via initialPermanentEntity without injecting a
        //   contradictory Accessory Take entry into resources when keepHeadUnitMainAudio=false.
        val mainAudioInitialOwner = if (keepHeadUnitMainAudio) 2 else 1
        val mainAudioTakeConstraint = if (keepHeadUnitMainAudio) CONSTRAINT_USER_INITIATED else CONSTRAINT_ANYTIME
        val mainAudioBorrowConstraint = CONSTRAINT_ANYTIME
        val initialResources = listOf(
            linkedMapOf<String, Any>(
                "resourceID" to 1,
                "transferType" to 1,
                "transferPriority" to 100,
                "takeConstraint" to CONSTRAINT_ANYTIME,
                "borrowConstraint" to CONSTRAINT_ANYTIME,
            ),
        )
        val modes = linkedMapOf<String, Any>(
            "appStates" to listOf(
                linkedMapOf("appStateID" to 2, "state" to false),
                linkedMapOf("appStateID" to 1, "speechMode" to -1),
                linkedMapOf("appStateID" to 3, "state" to false),
            ),
            "resources" to initialResources,
            "initialPermanentEntity" to listOf(
                linkedMapOf(
                    "resourceID" to 1,
                    "permanentEntity" to 1, // Controller (iPhone) owns MainScreen -> immediate video
                    "takeConstraint" to CONSTRAINT_ANYTIME,
                    "borrowConstraint" to CONSTRAINT_ANYTIME,
                ),
                linkedMapOf(
                    "resourceID" to 2,
                    "permanentEntity" to mainAudioInitialOwner, // 2=Accessory(head unit music stays intact), 1=Controller
                    "takeConstraint" to mainAudioTakeConstraint,
                    "borrowConstraint" to mainAudioBorrowConstraint,
                ),
            ),
        )

        val macUpper = deviceMac.uppercase()
        val btUpper = bluetoothMac.uppercase()
        return linkedMapOf(
            "audioFormats" to audioFormats,
            "audioLatencies" to audioLatencies,
            "bluetoothIDs" to listOf(btUpper),
            "deviceID" to macUpper,
            "displays" to displays,
            "features" to OEM_CARPLAY_FEATURES,
            "firmwareRevision" to "1.0.0",
            "hardwareRevision" to "HW1.0",
            "hidDevices" to listOf(touchHid, consumerHid),
            "keepAliveLowPower" to true,
            "keepAliveSendStatsAsBody" to true,
            "limitedUI" to false,
            "limitedUIElements" to emptyList<String>(),
            "manufacturer" to BuildConfig.CARPLAY_MANUFACTURER.ifBlank { "Qitian" },
            "model" to BuildConfig.CARPLAY_MODEL.ifBlank { "CarHeadUnit" },
            "modes" to modes,
            "name" to accessoryName,
            "nightMode" to nightMode,
            "oemIconVisible" to false,
            "OSInfo" to "Android R",
            "pi" to pairingUuid,
            "protocolVersion" to "1.0",
            "rightHandDrive" to false,
            "sourceVersion" to sourceVersion,
            "statusFlags" to 0x4,
        )
    }

    private fun latencyEntry(
        type: Int,
        audioType: String,
        sr: Int,
        ss: Int,
        ch: Int,
        inUs: Int?,
        outUs: Int?,
    ): Map<String, Any> {
        val m = linkedMapOf<String, Any>(
            "type" to type,
            "audioType" to audioType,
            "sr" to sr,
            "ss" to ss,
            "ch" to ch,
        )
        if (inUs != null) m["inputLatencyMicros"] = inUs
        if (outUs != null) m["outputLatencyMicros"] = outUs
        return m
    }

    /**
     * 构造仪表副屏（AltScreen）描述字典（含安全可视区、UI 与地图外观属性）。
     */
    fun buildAltScreenDisplayDict(
        appearanceMode: Int,
        initialUrl: String = ALT_DISPLAY_DEFAULT_URL,
        widthPx: Int = ALT_DISPLAY_WIDTH_PX,
        heightPx: Int = ALT_DISPLAY_HEIGHT_PX,
        widthPhysicalMm: Int = ALT_DISPLAY_WIDTH_PHYSICAL_MM,
        heightPhysicalMm: Int = ALT_DISPLAY_HEIGHT_PHYSICAL_MM,
        maxFps: Int = ALT_DISPLAY_MAX_FPS,
    ): Map<String, Any> {
        val safeArea = linkedMapOf<String, Any>(
            "widthPixels" to widthPx,
            "heightPixels" to heightPx,
            "originXPixels" to 0,
            "originYPixels" to 0,
            "drawUIOutsideSafeArea" to true,
        )
        val viewArea = linkedMapOf<String, Any>(
            "widthPixels" to widthPx,
            "heightPixels" to heightPx,
            "originXPixels" to 0,
            "originYPixels" to 0,
            "safeArea" to safeArea,
        )
        return linkedMapOf(
            "uuid" to ALT_DISPLAY_UUID,
            "type" to 111,
            "maxFPS" to maxFps,
            "widthPixels" to widthPx,
            "heightPixels" to heightPx,
            "widthPhysical" to widthPhysicalMm,
            "heightPhysical" to heightPhysicalMm,
            "initialURL" to initialUrl.ifBlank { ALT_DISPLAY_DEFAULT_URL },
            "viewAreas" to listOf(viewArea),
            "initialViewArea" to 0,
            "uiAppearanceMode" to appearanceMode,
            "uiAppearanceSetting" to APPEARANCE_SETTING_AUTOMATIC,
            "mapAppearanceMode" to appearanceMode,
            "mapAppearanceSetting" to APPEARANCE_SETTING_AUTOMATIC,
        )
    }

    fun buildInfoPlist(
        preset: DisplayPreset,
        deviceMac: String,
        bluetoothMac: String,
        pairingUuid: String,
        ed25519PubKey32: ByteArray,
        accessoryName: String = "领克 08",
        sourceVersion: String = "475.8.2",
        nightMode: Boolean = false,
        keepHeadUnitMainAudio: Boolean = true,
        opusUplinkSupported: Boolean = true,
        altScreenEnabled: Boolean = false,
        altScreenInitialUrl: String = ALT_DISPLAY_DEFAULT_URL,
    ): ByteArray = BinaryPlist.encode(
        buildInfoMap(
            preset = preset,
            deviceMac = deviceMac,
            bluetoothMac = bluetoothMac,
            pairingUuid = pairingUuid,
            ed25519PubKey32 = ed25519PubKey32,
            accessoryName = accessoryName,
            sourceVersion = sourceVersion,
            nightMode = nightMode,
            keepHeadUnitMainAudio = keepHeadUnitMainAudio,
            opusUplinkSupported = opusUplinkSupported,
            altScreenEnabled = altScreenEnabled,
            altScreenInitialUrl = altScreenInitialUrl,
        ),
    )
}
