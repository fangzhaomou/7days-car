package com.qqmusic.car.spatial

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

/**
 * 车机 / 平板音频输出能力与车型识别探测（对标吉听实车总线策略）：
 * 1. 按 (Build.MODEL, Build.DEVICE, Build.PRODUCT) 精确匹配 21 款领克/吉利车型档案，并支持手动覆盖与冲突检测；
 * 2. 扫描 AudioManager 输出设备（含 Android 12+ AudioProfile），识别并锁定车机专属多声道总线
 *    （领克 08 23/25款 `bus3_system_sound_out`、26款 `BUS21_DOLBY`、未知车型自动发现 `dolby/spatial/atmos/wanos`）；
 * 3. 过滤导航/通话/车外喇叭等非座舱总线，并结合车型 `maxLayout` 上限与实测 AudioTrack 通道掩码确定可用布局；
 * 4. 生成完整实车音频诊断 JSON 报告，供一键复制排查实车功放与总线映射。
 */
object SpatialDeviceProbe {

    private val discreteCandidates = listOf(
        SpatialLayout.SURROUND_7_1_4,
        SpatialLayout.SURROUND_7_1_2,
        SpatialLayout.SURROUND_5_1_4,
        SpatialLayout.SURROUND_7_1,
        SpatialLayout.SURROUND_5_1_2,
        SpatialLayout.SURROUND_5_1,
    )

    private data class DeviceSnapshot(
        val raw: AudioDeviceInfo,
        val id: Int,
        val type: Int,
        val address: String,
        val productName: String,
        val pcm16Masks: Set<Int>,
        val pcmFloatMasks: Set<Int>,
        val allPcmMasks: Set<Int>,
        val encodings: List<Int>,
        val sampleRates: List<Int>,
        val channelCounts: List<Int>,
        val maxChannels: Int,
        val summaryLine: String,
    )

    /**
     * 冷启动零 IPC / 零 AudioTrack 极速首帧占位报告（<0.2ms）：
     * 仅基于 Build 硬件指纹与静态车型档案给出合理初值，完整 AudioManager + AudioTrack 实测在后台 IO 线程异步完成并原子刷新。
     */
    fun quickPlaceholder(manualVehicleId: String = ""): SpatialCapabilityReport {
        val model = Build.MODEL.orEmpty()
        val device = Build.DEVICE.orEmpty()
        val product = Build.PRODUCT.orEmpty()
        val detectedVehicleId = VehicleProfileRegistry.detectVehicleId(model, device, product)
        val isManual = manualVehicleId.isNotBlank()
        val effectiveVehicleId = manualVehicleId.ifBlank { detectedVehicleId }.ifBlank { "other" }
        val effectiveVehicle = VehicleProfileRegistry.findById(effectiveVehicleId)
            ?: VehicleProfileRegistry.defaultOtherProfile()
        val hwFingerprint = listOf(model, device, product)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" / ")
        return SpatialCapabilityReport(
            deviceModel = "${Build.BRAND} $model (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})",
            vehicleHint = "正在后台检测座舱多声道总线…",
            sdkInt = Build.VERSION.SDK_INT,
            maxDiscreteLayout = SpatialLayout.STEREO_SPATIAL,
            supportedLayouts = listOf(SpatialLayout.STEREO_SPATIAL),
            spatializerStatus = "后台探测中",
            outputDevices = listOf("默认音频输出 (2ch)"),
            detectedVehicleId = detectedVehicleId,
            effectiveVehicle = effectiveVehicle,
            isManualVehicleOverride = isManual,
            hardwareFingerprintSummary = hwFingerprint,
            nativeTransportLayouts = emptyList(),
            diagnosticReportJson = "",
            isProbeCompleted = false,
            verifiedPcm16Multichannel = false,
        )
    }

    fun probe(
        context: Context,
        manualVehicleId: String = "",
    ): SpatialCapabilityReport {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val rawDevices = am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()

        val model = Build.MODEL.orEmpty()
        val device = Build.DEVICE.orEmpty()
        val product = Build.PRODUCT.orEmpty()
        val incremental = Build.VERSION.INCREMENTAL.orEmpty()

        val detectedVehicleId = VehicleProfileRegistry.detectVehicleId(model, device, product)
        val isManual = manualVehicleId.isNotBlank()
        val effectiveVehicleId = manualVehicleId.ifBlank { detectedVehicleId }.ifBlank { "other" }
        val effectiveVehicle = VehicleProfileRegistry.findById(effectiveVehicleId)
            ?: VehicleProfileRegistry.defaultOtherProfile()
        val mismatchWarning = if (isManual) {
            VehicleProfileRegistry.checkVehicleMismatch(manualVehicleId, model, device, product)
        } else {
            ""
        }
        val busSpec = VehicleProfileRegistry.resolveBusRouteSpec(
            vehicleId = effectiveVehicle.id,
            model = model,
            device = device,
            product = product,
            sdkInt = Build.VERSION.SDK_INT,
            incremental = incremental,
        )

        val snapshots = ArrayList<DeviceSnapshot>()
        val reportedMasks = LinkedHashSet<Int>()
        val deviceLines = ArrayList<String>()
        var hasBusDevice = false

        rawDevices.forEach { dev ->
            val typeName = deviceTypeLabel(dev.type)
            if (dev.type == AudioDeviceInfo.TYPE_BUS) hasBusDevice = true

            val pcm16Masks = LinkedHashSet<Int>()
            val pcmFloatMasks = LinkedHashSet<Int>()
            val allMasks = LinkedHashSet<Int>()
            dev.channelMasks.forEach { m ->
                allMasks += m
                if (dev.encodings.isEmpty() || dev.encodings.contains(AudioFormat.ENCODING_PCM_16BIT)) {
                    pcm16Masks += m
                }
                if (dev.encodings.contains(AudioFormat.ENCODING_PCM_FLOAT)) {
                    pcmFloatMasks += m
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching {
                    dev.audioProfiles.forEach { profile ->
                        if (profile.format == AudioFormat.ENCODING_PCM_16BIT) {
                            profile.channelMasks.forEach { m ->
                                pcm16Masks += m
                                allMasks += m
                            }
                        } else if (profile.format == AudioFormat.ENCODING_PCM_FLOAT) {
                            profile.channelMasks.forEach { m ->
                                pcmFloatMasks += m
                                allMasks += m
                            }
                        }
                    }
                }
            }
            reportedMasks.addAll(allMasks)

            val maxCh = maxOf(
                dev.channelCounts.maxOrNull() ?: 2,
                allMasks.maxOfOrNull { Integer.bitCount(it and 0x0FFFFFFC) } ?: 2,
            )
            val addr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) dev.address.orEmpty() else ""
            val addrPart = if (addr.isNotBlank()) " [$addr]" else ""
            val maskPart = if (allMasks.isNotEmpty()) {
                " masks=${allMasks.take(6).joinToString(",") { "0x${it.toString(16)}" }}"
            } else {
                ""
            }
            val line = "$typeName · ${dev.productName}$addrPart · max=${maxCh}ch$maskPart"
            deviceLines += line
            snapshots += DeviceSnapshot(
                raw = dev,
                id = dev.id,
                type = dev.type,
                address = addr,
                productName = dev.productName?.toString().orEmpty(),
                pcm16Masks = pcm16Masks,
                pcmFloatMasks = pcmFloatMasks,
                allPcmMasks = allMasks,
                encodings = dev.encodings.toList(),
                sampleRates = dev.sampleRates.toList(),
                channelCounts = dev.channelCounts.toList(),
                maxChannels = maxCh,
                summaryLine = line,
            )
        }

        // 1. 匹配专属多声道物理音频总线（用于 setPreferredDevice）
        var targetBus: DeviceSnapshot? = null
        var targetBusReason = "default-media"
        var targetBusEncoding = AudioFormat.ENCODING_PCM_16BIT

        if (busSpec != null && !busSpec.stereoCompatibilityOnly) {
            val matched = snapshots.firstOrNull { snap ->
                snap.type == AudioDeviceInfo.TYPE_BUS &&
                    snap.address.equals(busSpec.busAddress, ignoreCase = true)
            }
            if (matched != null) {
                targetBus = matched
                targetBusReason = busSpec.id
                targetBusEncoding = busSpec.preferredEncoding
            }
        }

        // 2. 未知新车型兜底：自动发现含 dolby / spatial / atmos / wanos 的多声道座舱 TYPE_BUS
        if (targetBus == null && (busSpec == null || !busSpec.stereoCompatibilityOnly)) {
            val discovered = snapshots.firstOrNull { snap ->
                snap.type == AudioDeviceInfo.TYPE_BUS &&
                    VehicleProfileRegistry.isAutoDiscoverableSpatialBus(snap.address) &&
                    snap.allPcmMasks.any { Integer.bitCount(it and 0x0FFFFFFC) > 2 }
            }
            if (discovered != null) {
                targetBus = discovered
                targetBusReason = "discovered-spatial-bus:${discovered.address}"
                targetBusEncoding = if (discovered.pcm16Masks.any { Integer.bitCount(it and 0x0FFFFFFC) > 2 }) {
                    AudioFormat.ENCODING_PCM_16BIT
                } else {
                    AudioFormat.ENCODING_PCM_FLOAT
                }
            }
        }

        // 若目标总线明确上报了编码集合但首选编码不在其中，自动在 PCM_16BIT / PCM_FLOAT 间切到总线真实支持的编码
        if (targetBus != null) {
            val wantFloat = targetBusEncoding == AudioFormat.ENCODING_PCM_FLOAT
            val hasMultiPcm16 = targetBus.pcm16Masks.any { Integer.bitCount(it and 0x0FFFFFFC) > 2 }
            val hasMultiFloat = targetBus.pcmFloatMasks.any { Integer.bitCount(it and 0x0FFFFFFC) > 2 }
            if (wantFloat && !hasMultiFloat && hasMultiPcm16) {
                targetBusEncoding = AudioFormat.ENCODING_PCM_16BIT
            } else if (!wantFloat && !hasMultiPcm16 && hasMultiFloat) {
                targetBusEncoding = AudioFormat.ENCODING_PCM_FLOAT
            }
        }

        // 读取系统 Spatializer（API 32+）
        val spatializerText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2 && am != null) {
            runCatching {
                val sp = am.spatializer
                val level = when (sp.immersiveAudioLevel) {
                    android.media.Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_MULTICHANNEL -> "MULTICHANNEL"
                    android.media.Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_OTHER -> "OTHER"
                    android.media.Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE -> "NONE"
                    else -> "LEVEL(${sp.immersiveAudioLevel})"
                }
                "available=${sp.isAvailable}, enabled=${sp.isEnabled}, level=$level"
            }.getOrDefault("探测异常")
        } else {
            "API ${Build.VERSION.SDK_INT}（无需系统 Spatializer，直接走原生多声道 AudioTrack）"
        }

        // 综合车型上限 + 专属总线真实上报掩码 + 实际 AudioTrack 探测确定可用离散多声道布局
        val effectiveMaxCap = busSpec?.maxLayout ?: effectiveVehicle.maxLayout
        val stereoOnlyCompat = busSpec?.stereoCompatibilityOnly == true
        val busReportedMasks: Set<Int> = targetBus?.let { bus ->
            when {
                targetBusEncoding == AudioFormat.ENCODING_PCM_FLOAT && bus.pcmFloatMasks.isNotEmpty() -> bus.pcmFloatMasks
                targetBusEncoding == AudioFormat.ENCODING_PCM_16BIT && bus.pcm16Masks.isNotEmpty() -> bus.pcm16Masks
                else -> bus.allPcmMasks
            }
        } ?: emptySet()
        val probeMasks = busReportedMasks.takeIf { it.isNotEmpty() } ?: reportedMasks

        val supported = ArrayList<SpatialLayout>()
        supported += SpatialLayout.STEREO_SPATIAL

        // 先找出目标总线原生直接支持、且实测可创建 AudioTrack 的物理传输布局（对标吉听 w4.f() + y1.c()）
        val nativeTransportLayouts = ArrayList<SpatialLayout>()
        var pcm16MultichannelOk = false
        if (!stereoOnlyCompat) {
            for (layout in discreteCandidates.reversed()) {
                val exactMaskReported = probeMasks.contains(layout.channelMask)
                val allowEmptyMaskFallback = targetBus != null && busReportedMasks.isEmpty() &&
                    VehicleProfileRegistry.isLayoutAllowedForVehicle(layout, effectiveMaxCap)
                if (!exactMaskReported && !allowEmptyMaskFallback) continue
                val primaryOk = canBuildAudioTrack(
                    layout = layout,
                    preferredDevice = targetBus?.raw,
                    encoding = targetBusEncoding,
                )
                val pcm16Ok = if (targetBusEncoding == AudioFormat.ENCODING_PCM_16BIT) {
                    primaryOk
                } else {
                    canBuildAudioTrack(
                        layout = layout,
                        preferredDevice = targetBus?.raw,
                        encoding = AudioFormat.ENCODING_PCM_16BIT,
                    )
                }
                if (pcm16Ok) pcm16MultichannelOk = true
                if (primaryOk || pcm16Ok) {
                    nativeTransportLayouts += layout
                }
            }
        }
        // 若多声道总线首选为 PCM_FLOAT 但 PCM_16BIT 也实测可建轨，或者仅 PCM_16BIT 成功，保留明确探测结果
        if (targetBusEncoding == AudioFormat.ENCODING_PCM_FLOAT && nativeTransportLayouts.isEmpty() && pcm16MultichannelOk) {
            targetBusEncoding = AudioFormat.ENCODING_PCM_16BIT
        }

        var highestDiscrete = SpatialLayout.STEREO_SPATIAL
        if (!stereoOnlyCompat) {
            for (layout in discreteCandidates.reversed()) {
                if (!VehicleProfileRegistry.isLayoutAllowedForVehicle(layout, effectiveMaxCap)) {
                    continue
                }
                // 该布局可直接传输，或可零填充封装进某个已验证的更高物理传输布局（如 26 款 BUS21_DOLBY 仅报 7.1.4 时承载 5.1/7.1/5.1.4）
                val carryable = nativeTransportLayouts.any { transport ->
                    transport == layout || transport.speakers.containsAll(layout.speakers)
                }
                if (carryable) {
                    supported += layout
                    highestDiscrete = layout
                }
            }
        }

        val fingerprint = "${Build.BRAND} ${Build.MANUFACTURER} $model $device $product".lowercase()
        val vehicleHint = when {
            stereoOnlyCompat -> {
                "已识别「${effectiveVehicle.title}」（旧版固件立体声兼容）：系统媒体总线仅支持 2.0，自动锁定「2.0 空间增强」"
            }
            targetBus != null -> {
                val encStr = if (targetBusEncoding == AudioFormat.ENCODING_PCM_FLOAT) "PCM_FLOAT" else "PCM_16"
                "已识别「${effectiveVehicle.title}」并锁定全景声总线 [${targetBus.address}]（$encStr · 最高 ${highestDiscrete.shortLabel}），多声道自动定向输出"
            }
            detectedVehicleId.isNotBlank() -> {
                "已通过硬件指纹识别「${effectiveVehicle.title}」，等待实车总线就绪（预期总线：${busSpec?.busAddress ?: "自动"}）"
            }
            isManual && effectiveVehicle.id != "other" -> {
                "手动指定「${effectiveVehicle.title}」（当前设备未检测到实车 ${busSpec?.busAddress ?: "TYPE_BUS"}，本机先按 ${highestDiscrete.shortLabel} 运行）"
            }
            fingerprint.contains("lynk") || fingerprint.contains("ecarx") ||
                fingerprint.contains("flyme") || fingerprint.contains("antora") ||
                fingerprint.contains("se1000") || hasBusDevice -> {
                "检测到通用车机音频总线（领克 / Flyme Auto 兼容），支持按实车 AudioProfile 开启 5.1 ~ 7.1.4 多声道 PCM"
            }
            else -> {
                "标准 Android 立体声设备（$model）：本机推荐「2.0 空间增强」；装上领克 08 实车后将自动识别并锁定全景声总线"
            }
        }

        val diagJson = buildDiagnosticJson(
            model = model,
            device = device,
            product = product,
            incremental = incremental,
            detectedVehicleId = detectedVehicleId,
            effectiveVehicle = effectiveVehicle,
            isManual = isManual,
            targetBus = targetBus,
            targetBusReason = targetBusReason,
            targetBusEncoding = targetBusEncoding,
            highestDiscrete = highestDiscrete,
            supportedLayouts = supported,
            spatializerText = spatializerText,
            snapshots = snapshots,
        )

        val hwFingerprint = listOf(model, device, product)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" / ")

        return SpatialCapabilityReport(
            deviceModel = "${Build.BRAND} $model (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})",
            vehicleHint = vehicleHint,
            sdkInt = Build.VERSION.SDK_INT,
            maxDiscreteLayout = highestDiscrete,
            supportedLayouts = supported,
            spatializerStatus = spatializerText,
            outputDevices = deviceLines.ifEmpty { listOf("默认音频输出 (2ch)") },
            detectedVehicleId = detectedVehicleId,
            effectiveVehicle = effectiveVehicle,
            isManualVehicleOverride = isManual,
            vehicleMismatchWarning = mismatchWarning,
            preferredSpatialBusId = targetBus?.id,
            preferredSpatialBusAddress = targetBus?.address.orEmpty(),
            preferredSpatialBusReason = targetBusReason,
            preferredBusEncoding = targetBusEncoding,
            preferredBusReportedMasks = busReportedMasks,
            preferredBusProductName = targetBus?.productName.orEmpty(),
            preferredBusSampleRates = targetBus?.sampleRates.orEmpty(),
            preferredBusMaxChannels = targetBus?.maxChannels ?: highestDiscrete.channelCount.coerceAtLeast(2),
            hardwareFingerprintSummary = hwFingerprint,
            nativeTransportLayouts = nativeTransportLayouts,
            diagnosticReportJson = diagJson,
            isProbeCompleted = true,
            verifiedPcm16Multichannel = pcm16MultichannelOk,
        )
    }

    /** 按设备 ID 查找当前仍在线的 AudioDeviceInfo（用于 AudioTrack / ExoPlayer setPreferredDevice）。 */
    fun findAudioDeviceById(context: Context, deviceId: Int?): AudioDeviceInfo? {
        if (deviceId == null) return null
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.id == deviceId }
    }

    /** 将配置中的 AUTO 解析为当前设备真正可执行的目标布局。 */
    fun resolveTargetLayout(
        requested: SpatialLayout,
        report: SpatialCapabilityReport,
    ): SpatialLayout {
        return when (requested) {
            SpatialLayout.OFF -> SpatialLayout.OFF
            SpatialLayout.AUTO -> report.maxDiscreteLayout
            else -> requested
        }
    }

    /** 探测本机 AudioTrack 是否能成功打开指定声道掩码（不发声，立刻释放）。 */
    fun canBuildAudioTrack(
        layout: SpatialLayout,
        sampleRate: Int = 48_000,
        preferredDevice: AudioDeviceInfo? = null,
        encoding: Int = AudioFormat.ENCODING_PCM_16BIT,
    ): Boolean {
        if (layout.channelMask == 0) return true
        // Android 12 (API 31) 以下不支持 10/12 声道 7.1.2 / 7.1.4 顶置掩码（除非 SE1000 车机专用总线允许）
        if (layout.channelCount > 8 && Build.VERSION.SDK_INT < Build.VERSION_CODES.S && preferredDevice == null) {
            return false
        }
        val enc = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            AudioFormat.ENCODING_PCM_FLOAT
        } else {
            AudioFormat.ENCODING_PCM_16BIT
        }
        val bytesPerSample = if (enc == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
        return runCatching {
            val minBuf = AudioTrack.getMinBufferSize(sampleRate, layout.channelMask, enc)
            if (minBuf <= 0) return@runCatching false
            val format = AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setEncoding(enc)
                .setChannelMask(layout.channelMask)
                .build()
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(minBuf, layout.channelCount * bytesPerSample * 1024))
                .build()
            if (preferredDevice != null) {
                runCatching { track.setPreferredDevice(preferredDevice) }
            }
            val ok = track.state == AudioTrack.STATE_INITIALIZED
            track.release()
            ok
        }.getOrDefault(false)
    }

    private fun buildDiagnosticJson(
        model: String,
        device: String,
        product: String,
        incremental: String,
        detectedVehicleId: String,
        effectiveVehicle: VehicleProfile,
        isManual: Boolean,
        targetBus: DeviceSnapshot?,
        targetBusReason: String,
        targetBusEncoding: Int,
        highestDiscrete: SpatialLayout,
        supportedLayouts: List<SpatialLayout>,
        spatializerText: String,
        snapshots: List<DeviceSnapshot>,
    ): String {
        val root = JSONObject()
            .put("app", "qqmusic-car")
            .put("model", model)
            .put("device", device)
            .put("product", product)
            .put("sdk", Build.VERSION.SDK_INT)
            .put("androidRelease", Build.VERSION.RELEASE)
            .put("incremental", incremental)
            .put("detectedVehicleId", detectedVehicleId.ifBlank { "none" })
            .put("effectiveVehicleId", effectiveVehicle.id)
            .put("effectiveVehicleTitle", effectiveVehicle.title)
            .put("manualOverride", isManual)
            .put("maxDiscreteLayout", highestDiscrete.shortLabel)
            .put("supportedLayouts", JSONArray(supportedLayouts.map { it.shortLabel }))
            .put("spatializer", spatializerText)
            .put("preferredBusReason", targetBusReason)
            .put("preferredBusAddress", targetBus?.address.orEmpty())
            .put("preferredBusEncoding", targetBusEncoding)

        val devArr = JSONArray()
        snapshots.forEach { s ->
            devArr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("type", s.type)
                    .put("typeLabel", deviceTypeLabel(s.type))
                    .put("productName", s.productName)
                    .put("address", s.address)
                    .put("maxChannels", s.maxChannels)
                    .put("encodings", JSONArray(s.encodings))
                    .put("sampleRates", JSONArray(s.sampleRates))
                    .put("channelCounts", JSONArray(s.channelCounts))
                    .put("pcm16MasksHex", JSONArray(s.pcm16Masks.map { "0x${it.toString(16)}" }))
                    .put("pcmFloatMasksHex", JSONArray(s.pcmFloatMasks.map { "0x${it.toString(16)}" }))
                    .put("pcmMasksHex", JSONArray(s.allPcmMasks.map { "0x${it.toString(16)}" }))
            )
        }
        root.put("outputDevices", devArr)
        return root.toString(2)
    }

    private fun deviceTypeLabel(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BUS -> "车机总线(BUS)"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "内置扬声器"
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "有线耳机"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "蓝牙 A2DP"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB 音频"
        AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        AudioDeviceInfo.TYPE_AUX_LINE -> "AUX 线路"
        else -> "输出($type)"
    }
}
