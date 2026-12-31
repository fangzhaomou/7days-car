package com.qqmusic.car.spatial

import android.media.AudioFormat
import androidx.compose.runtime.Immutable
import android.os.Build

/**
 * 领克 / 吉利车机车型声学档案（对照吉听实车兼容矩阵，覆盖 21 款车型 + 通用兜底）。
 */
@Immutable
data class VehicleProfile(
    val id: String,
    val title: String,
    val speakerCount: Int? = null,
    val maxLayout: SpatialLayout? = null,
    val platformHint: String = "",
)

/**
 * 实车专属多声道音频总线路由策略（用于 AudioTrack / ExoPlayer `setPreferredDevice` 定向绑定）。
 */
@Immutable
data class VehicleBusRouteSpec(
    val id: String,
    val busAddress: String,
    val preferredEncoding: Int = AudioFormat.ENCODING_PCM_16BIT,
    val maxLayout: SpatialLayout = SpatialLayout.SURROUND_7_1_4,
    val mediaFallbackAddress: String = "",
    val stereoCompatibilityOnly: Boolean = false,
)

/**
 * 车型硬件指纹识别、专属全景声音频总线匹配与非座舱总线过滤。
 */
object VehicleProfileRegistry {

    const val AUTO_ID = ""

    private val LYNK_07_2026_INCREMENTALS = setOf(
        "eng.jenkin.20260705.130326",
        "eng.jenkin.20261001.060235",
    )
    private val LYNK_08_2026_INCREMENTALS = setOf(
        "eng.jenkin.20260705.130508",
        "eng.jenkin.20260806.030855",
        "eng.jenkin.20261001.060049",
    )
    private val STARSHINE8_STEREO_ONLY_INCREMENTALS = setOf(
        "263131",
        "263132",
        "263251",
    )

    val profiles: List<VehicleProfile> = listOf(
        VehicleProfile("lynk-08", "领克 08（23 / 25 款）", 23, SpatialLayout.SURROUND_7_1_4, "SE1000 · bus3_system_sound_out"),
        VehicleProfile("lynk-08-2026", "领克 08（26 款）", 23, SpatialLayout.SURROUND_7_1_4, "pikes_p177 · BUS21_DOLBY"),
        VehicleProfile("lynk-07", "领克 07（24 款）", 23, SpatialLayout.SURROUND_7_1_2, "SE1000 · bus3_system_sound_out"),
        VehicleProfile("lynk-07-2026", "领克 07（26 款）", 23, SpatialLayout.SURROUND_7_1_4, "pikes_p177 · BUS21_DOLBY"),
        VehicleProfile("lynk-10-em-p", "领克 10 EM-P", 23, SpatialLayout.SURROUND_7_1_4, "pikes_p177 · BUS21_DOLBY"),
        VehicleProfile("lynk-10-ev", "领克 10 EV", 23, SpatialLayout.SURROUND_7_1_4, "pikes_p177 · BUS21_DOLBY"),
        VehicleProfile("lynk-900", "领克 900", 23, SpatialLayout.SURROUND_7_1_4, "Flyme Auto · 7.1.4"),
        VehicleProfile("lynk-z20", "领克 Z20", 14, SpatialLayout.SURROUND_7_1, "Flyme Auto · 7.1 上限"),
        VehicleProfile("geely-galaxy-e5-23-speaker", "银河 E5（23 扬声器）", 23, SpatialLayout.SURROUND_7_1_4, "antora1000 · bus3"),
        VehicleProfile("geely-galaxy-e5-2024", "银河 E5（常规配置）", null, SpatialLayout.SURROUND_7_1, "antora1000 · bus3"),
        VehicleProfile("geely-galaxy-e8-23-speaker", "银河 E8（23 扬声器）", 23, SpatialLayout.SURROUND_7_1_4, "23 扬全景声"),
        VehicleProfile("geely-galaxy-l6-2024", "银河 L6（原有方案）", null, null, "按硬件掩码自适应"),
        VehicleProfile("geely-galaxy-l6-g733", "银河 L6（G733 车机）", null, null, "G733 · 按硬件自适应"),
        VehicleProfile("geely-galaxy-l7", "银河 L7", null, null, "G636 · 按硬件自适应"),
        VehicleProfile("geely-galaxy-m7-2026", "银河 M7（26 款）", null, SpatialLayout.SURROUND_7_1, "antora1000 · bus3"),
        VehicleProfile("geely-8", "星耀 8", 23, SpatialLayout.SURROUND_7_1_4, "P171 · bus3 / 兼容模式"),
        VehicleProfile("geely-galaxy-a7-16-speaker", "银河 A7（16 扬声器）", 16, SpatialLayout.SURROUND_7_1, "antora1000 · 7.1 上限"),
        VehicleProfile("geely-galaxy-a7-adas-p181-e04", "银河 A7 智驾版", null, SpatialLayout.SURROUND_7_1, "P181-E04 · 7.1 上限"),
        VehicleProfile("geely-galaxy-starship7", "银河星舰 7", null, null, "按硬件掩码自适应"),
        VehicleProfile("geely-galaxy-xingyuan-2026", "吉利星愿（26 款）", null, null, "按硬件掩码自适应"),
        VehicleProfile("other", "通用 / 其他设备", null, null, "按本机 AudioTrack 能力自适应"),
    )

    private val profileById: Map<String, VehicleProfile> = profiles.associateBy { it.id }

    fun findById(id: String): VehicleProfile? = profileById[id]

    fun defaultOtherProfile(): VehicleProfile = profileById.getValue("other")

    /**
     * 按硬件三元组 (Build.MODEL, Build.DEVICE, Build.PRODUCT) 精确匹配实车车型 ID；
     * 非白名单设备（如平板/手机）返回空串。
     */
    fun detectVehicleId(
        model: String = Build.MODEL.orEmpty(),
        device: String = Build.DEVICE.orEmpty(),
        product: String = Build.PRODUCT.orEmpty(),
    ): String = when {
        model == "se1000_dx11_slave" && device == "se1000_dx11_slave" && product == "se1000_dx11_slave_car" -> "lynk-08"
        model == "se1000_ds11_slave" && device == "se1000_ds11_slave" && product == "se1000_ds11_slave_car" -> "lynk-07"
        model == "DX11-A1" && device == "pikes_p177" && product == "DHU065L" -> "lynk-08-2026"
        model == "DS11-A1" && device == "pikes_p177" && product == "DHU064L" -> "lynk-07-2026"
        model == "E371-A1" && device == "pikes_p177" && product == "DHU061L" -> "lynk-10-em-p"
        model == "E371-A2" && device == "pikes_p177" && product == "DHU067L" -> "lynk-10-ev"
        model == "FX12-A2-E04" && device == "antora1000_e245" && product == "DHU656G" -> "geely-galaxy-m7-2026"
        model == "P171-A1" && device == "antora1000_e245" && product == "DHU680G" -> "geely-8"
        model == "se1000_p171_slave" && device == "se1000_p171_slave" && product == "se1000_p171_slave_car" -> "geely-8"
        model == "P181-E04" -> "geely-galaxy-a7-16-speaker"
        model == "E245" -> "geely-galaxy-e5-23-speaker"
        model == "G733" -> "geely-galaxy-l6-g733"
        model == "G636" -> "geely-galaxy-l7"
        else -> ""
    }

    /** 检查手动选择的车型是否与当前车机已知硬件指纹冲突（仅提示不阻断）。 */
    fun checkVehicleMismatch(
        selectedId: String,
        model: String = Build.MODEL.orEmpty(),
        device: String = Build.DEVICE.orEmpty(),
        product: String = Build.PRODUCT.orEmpty(),
    ): String {
        if (selectedId.isBlank() || selectedId == "other") return ""
        val tokens = listOf(model, device, product.removeSuffix("_car"))
        val expectedIds: Set<String>? = tokens.firstNotNullOfOrNull { token ->
            when (token) {
                "se1000_dx11_slave" -> setOf("lynk-08")
                "se1000_ds11_slave" -> setOf("lynk-07")
                "DX11-A1" -> setOf("lynk-08-2026")
                "DS11-A1" -> setOf("lynk-07-2026")
                "E371-A1" -> setOf("lynk-10-em-p")
                "E371-A2" -> setOf("lynk-10-ev")
                "P171-A1", "se1000_p171_slave" -> setOf("geely-8")
                "FX12-A2-E04" -> setOf("geely-galaxy-m7-2026")
                "P181-E04" -> setOf("geely-galaxy-a7-adas-p181-e04", "geely-galaxy-a7-16-speaker")
                "E245" -> setOf("geely-galaxy-e5-2024", "geely-galaxy-e5-23-speaker")
                "G733" -> setOf("geely-galaxy-l6-g733")
                "G636" -> setOf("geely-galaxy-l7")
                else -> null
            }
        }
        if (expectedIds != null && selectedId !in expectedIds) {
            val detectedTitle = findById(expectedIds.first())?.title ?: expectedIds.first()
            return "当前车机硬件指纹对应「$detectedTitle」，与手动所选车型不一致，建议切回自动识别"
        }
        return ""
    }

    /**
     * 解析当前车型的专属多声道物理音频总线（用于 AudioTrack / ExoPlayer setPreferredDevice）。
     */
    fun resolveBusRouteSpec(
        vehicleId: String,
        model: String = Build.MODEL.orEmpty(),
        device: String = Build.DEVICE.orEmpty(),
        product: String = Build.PRODUCT.orEmpty(),
        sdkInt: Int = Build.VERSION.SDK_INT,
        incremental: String = Build.VERSION.INCREMENTAL.orEmpty(),
    ): VehicleBusRouteSpec? {
        // 1. 领克 08（23 / 25 款 SE1000）→ bus3_system_sound_out
        if (vehicleId == "lynk-08") {
            return VehicleBusRouteSpec(
                id = "verified-lynk08-bus3",
                busAddress = "bus3_system_sound_out",
                preferredEncoding = AudioFormat.ENCODING_PCM_16BIT,
                maxLayout = SpatialLayout.SURROUND_7_1_4,
                mediaFallbackAddress = "bus0_media_out",
            )
        }

        // 2. pikes_p177 新平台（26 款领克 08 / 07 / 10 EM-P / 10 EV）→ BUS21_DOLBY
        if (vehicleId == "lynk-08-2026" &&
            (model == "DX11-A1" || device == "pikes_p177" || LYNK_08_2026_INCREMENTALS.contains(incremental) || sdkInt >= 32)
        ) {
            return VehicleBusRouteSpec(
                id = "lynk08-2026-bus21",
                busAddress = "BUS21_DOLBY",
                preferredEncoding = AudioFormat.ENCODING_PCM_16BIT,
                maxLayout = SpatialLayout.SURROUND_7_1_4,
                mediaFallbackAddress = "BUS00_MEDIA",
            )
        }
        if (vehicleId == "lynk-07-2026" &&
            (model == "DS11-A1" || device == "pikes_p177" || LYNK_07_2026_INCREMENTALS.contains(incremental) || sdkInt >= 32)
        ) {
            return VehicleBusRouteSpec(
                id = "lynk07-2026-bus21",
                busAddress = "BUS21_DOLBY",
                preferredEncoding = AudioFormat.ENCODING_PCM_16BIT,
                maxLayout = SpatialLayout.SURROUND_7_1_4,
                mediaFallbackAddress = "BUS00_MEDIA",
            )
        }
        if (vehicleId == "lynk-10-em-p" || vehicleId == "lynk-10-ev") {
            return VehicleBusRouteSpec(
                id = "$vehicleId-bus21",
                busAddress = "BUS21_DOLBY",
                preferredEncoding = AudioFormat.ENCODING_PCM_16BIT,
                maxLayout = SpatialLayout.SURROUND_7_1_4,
                mediaFallbackAddress = "BUS00_MEDIA",
            )
        }

        // 3. 领克 07（24 款 SE1000）→ bus3_system_sound_out (7.1.2)
        if (vehicleId == "lynk-07") {
            return VehicleBusRouteSpec(
                id = "lynk07-2024-bus3",
                busAddress = "bus3_system_sound_out",
                preferredEncoding = AudioFormat.ENCODING_PCM_16BIT,
                maxLayout = SpatialLayout.SURROUND_7_1_2,
                mediaFallbackAddress = "bus0_media_out",
            )
        }

        // 4. 星耀 8 旧版 SE1000 立体声兼容固件
        if (vehicleId == "geely-8" &&
            model == "se1000_p171_slave" &&
            sdkInt == 30 &&
            incremental in STARSHINE8_STEREO_ONLY_INCREMENTALS
        ) {
            return VehicleBusRouteSpec(
                id = "stereo-compatibility:starshine8-p171",
                busAddress = "bus0_media_out",
                preferredEncoding = AudioFormat.ENCODING_PCM_16BIT,
                maxLayout = SpatialLayout.STEREO_SPATIAL,
                mediaFallbackAddress = "bus0_media_out",
                stereoCompatibilityOnly = true,
            )
        }

        // 5. antora1000_e245 平台（星耀 8 / 银河 M7 / A7 / E5）→ bus3_system_sound_out (PCM_FLOAT)
        if (vehicleId == "geely-galaxy-m7-2026" ||
            (vehicleId == "geely-8" && (model == "P171-A1" || device == "antora1000_e245")) ||
            vehicleId == "geely-galaxy-a7-adas-p181-e04" ||
            vehicleId == "geely-galaxy-a7-16-speaker" ||
            vehicleId == "geely-galaxy-e5-2024" ||
            vehicleId == "geely-galaxy-e5-23-speaker"
        ) {
            val cap = if (vehicleId == "geely-galaxy-e5-23-speaker") {
                SpatialLayout.SURROUND_7_1_4
            } else {
                SpatialLayout.SURROUND_7_1
            }
            return VehicleBusRouteSpec(
                id = "$vehicleId-bus3",
                busAddress = "bus3_system_sound_out",
                preferredEncoding = AudioFormat.ENCODING_PCM_FLOAT,
                maxLayout = cap,
                mediaFallbackAddress = "bus0_media_out",
            )
        }

        return null
    }

    /** 过滤掉车外喇叭 / 导航播报 / 通话 / 提示音等非音乐座舱音频总线。 */
    fun isCabinMusicBusAddress(address: String): Boolean {
        val lower = address.lowercase()
        val excluded = listOf(
            "outside", "exterior", "out_side", "navigation", "navi",
            "call", "phone", "voice", "alarm", "notification",
            "emergency", "safety", "beep", "ring", "system_sound",
        )
        return excluded.none { lower.contains(it) }
    }

    /** 未知新车型自动发现：名称含 dolby / spatial / atmos / wanos 且属于座舱音乐总线。 */
    fun isAutoDiscoverableSpatialBus(address: String): Boolean {
        if (!isCabinMusicBusAddress(address)) return false
        val lower = address.lowercase()
        return listOf("dolby", "spatial", "atmos", "wanos").any { lower.contains(it) }
    }

    /** 宽松识别领克实车硬件特征（覆盖未知小改款固件，避免误判普通手机/平板）。 */
    fun isLynkDeviceFingerprint(
        brand: String = Build.BRAND.orEmpty(),
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        model: String = Build.MODEL.orEmpty(),
        device: String = Build.DEVICE.orEmpty(),
        product: String = Build.PRODUCT.orEmpty(),
    ): Boolean {
        if (detectVehicleId(model, device, product).startsWith("lynk")) return true
        val fp = "$brand $manufacturer $model $device $product".lowercase()
        return fp.contains("lynk") || fp.contains("se1000_dx11") || fp.contains("se1000_ds11") ||
            fp.contains("pikes_p177") || fp.contains("dhu065l") || fp.contains("dhu064l")
    }

    /** 判断某布局是否被车型最大布局允许。 */
    fun isLayoutAllowedForVehicle(layout: SpatialLayout, maxLayout: SpatialLayout?): Boolean {
        if (maxLayout == null) return true
        if (!layout.isDiscreteMultichannel) return true
        return when (maxLayout) {
            SpatialLayout.STEREO_SPATIAL -> !layout.isDiscreteMultichannel
            SpatialLayout.SURROUND_5_1 -> layout == SpatialLayout.SURROUND_5_1
            SpatialLayout.SURROUND_5_1_2 -> layout == SpatialLayout.SURROUND_5_1 || layout == SpatialLayout.SURROUND_5_1_2
            SpatialLayout.SURROUND_7_1 -> layout == SpatialLayout.SURROUND_5_1 || layout == SpatialLayout.SURROUND_7_1
            SpatialLayout.SURROUND_5_1_4 -> layout == SpatialLayout.SURROUND_5_1 ||
                layout == SpatialLayout.SURROUND_5_1_2 ||
                layout == SpatialLayout.SURROUND_5_1_4
            SpatialLayout.SURROUND_7_1_2 -> layout == SpatialLayout.SURROUND_5_1 ||
                layout == SpatialLayout.SURROUND_5_1_2 ||
                layout == SpatialLayout.SURROUND_7_1 ||
                layout == SpatialLayout.SURROUND_7_1_2
            SpatialLayout.SURROUND_7_1_4 -> true
            SpatialLayout.OFF, SpatialLayout.AUTO -> true
        }
    }
}
