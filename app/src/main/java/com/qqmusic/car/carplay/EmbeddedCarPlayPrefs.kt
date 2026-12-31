package com.qqmusic.car.carplay

import android.content.Context
import androidx.compose.runtime.Immutable
import com.qqmusic.car.carplay.audio.AudioRoutingConfig
import com.qqmusic.car.carplay.audio.MusicCoexistPolicy
import com.qqmusic.car.carplay.audio.NaviAudioRoute
import com.qqmusic.car.carplay.navi.ClusterDisplayTarget
import com.qqmusic.car.carplay.navi.ClusterMapUrlMode
import com.qqmusic.car.carplay.navi.HudNaviCardStyle
import com.qqmusic.car.carplay.rtsp.DisplayPreset
import java.security.SecureRandom

/**
 * 内嵌无线 CarPlay 持久化配置。
 */
@Immutable
data class EmbeddedCarPlayConfig(
    /** 总开关：默认关闭，零后台开销；配置通过后才会在桌面地图区开放切换能力。 */
    val enabled: Boolean = false,
    /** 进入车机桌面时自动后台启动 5GHz 无线通道与蓝牙 iAP2 自动守候。 */
    val autoConnectOnLauncherStart: Boolean = true,
    /** 指定自动回连的已配对 iPhone 蓝牙 MAC；空字符串表示自动匹配首个支持 iAP2 的已配对 iPhone。 */
    val targetPhoneMac: String = "",
    /** 投屏画布分辨率模式：默认三栏安全区 1632×1344（1:1 避让顶部状态栏与底部原厂空调栏，完整露出 CarPlay Dock）。 */
    val displayPreset: DisplayPreset = DisplayPreset.SPLIT_1632x1344,
    /** 导航播报输出总线（默认领克主驾头枕 bus1_system_sound_out）。 */
    val naviAudioRoute: NaviAudioRoute = NaviAudioRoute.HEADREST_NAVI_BUS1,
    /** 导航播报与车机音乐共存策略（默认零打断纯混音）。 */
    val musicCoexistPolicy: MusicCoexistPolicy = MusicCoexistPolicy.PURE_MIX_NO_DUCK,
    /** 是否允许 CarPlay 播放媒体音乐（默认开启：连上 CarPlay 放歌即响并自动暂停 QQ 音乐；关闭则保持 QQ 音乐优先，切换免重连秒生效）。 */
    val allowCarPlayMediaPlayback: Boolean = true,
    /** 当允许 CarPlay 媒体音频时，是否接入开源 SAF 7.1.2 全景声并直通 bus3_system_sound_out。 */
    val routeCarPlayMediaToSaf712: Boolean = true,
    /** 5GHz 热点信道（领克 08 实测 149 信道稳定）。 */
    val apChannel: Int = 149,
    /** 是否共享车机移动网络（默认开启）：开启时优先复用/拉起带 DHCP+NAT 的 5GHz 车载有网热点；关闭时仅本地投屏，手机走自身蜂窝流量。 */
    val shareHeadUnitInternet: Boolean = true,
    /** 是否将 CarPlay 导航指引（转向箭头/距离/路名/ETA/车道线）同步到领克 08 AR-HUD 与液晶仪表（默认开启）。 */
    val syncNaviToHud: Boolean = true,
    /** AR-HUD 与仪表导航卡片模板风格（默认 0 原生完整卡片，可一键切换 1 CarPlay 原厂样式对比实车效果）。 */
    val hudNaviCardStyle: HudNaviCardStyle = HudNaviCardStyle.NATIVE_FULL,
    /** 实验性功能（默认关闭）：向 iPhone 声明第二块 1920×720 仪表地图副屏（AltScreen），并将实时地图投屏到 12.3" 液晶仪表。 */
    val experimentalClusterMapEnabled: Boolean = false,
    /** 实验性功能：12.3" 仪表盘目标外部显示通道（默认自动首选 Display 10→11，可手动锁定）。 */
    val experimentalClusterDisplayTarget: ClusterDisplayTarget = ClusterDisplayTarget.AUTO,
    /** 实验性功能：12.3" 仪表盘 CarPlay 副屏视图 URL 模式（默认纯实时地图）。 */
    val experimentalClusterUrlMode: ClusterMapUrlMode = ClusterMapUrlMode.MAP_ONLY,
) {
    fun toAudioRoutingConfig(): AudioRoutingConfig = AudioRoutingConfig(
        naviRoute = naviAudioRoute,
        musicPolicy = musicCoexistPolicy,
        keepHeadUnitMainAudio = !allowCarPlayMediaPlayback,
        allowCarPlayMediaPlayback = allowCarPlayMediaPlayback,
        routeCarPlayMediaToSaf712 = routeCarPlayMediaToSaf712,
    )
}

object EmbeddedCarPlayPrefs {
    private const val PREFS_NAME = "qqmusic_car_embedded_carplay"
    private const val KEY_ENABLED = "cp_enabled"
    private const val KEY_AUTO_CONNECT = "cp_auto_connect_on_launcher"
    private const val KEY_TARGET_PHONE_MAC = "cp_target_phone_mac"
    private const val KEY_DISPLAY_PRESET = "cp_display_preset"
    private const val KEY_NAVI_ROUTE = "cp_navi_audio_route"
    private const val KEY_MUSIC_POLICY = "cp_music_coexist_policy"
    private const val KEY_ALLOW_MEDIA = "cp_allow_cp_media_playback"
    private const val KEY_MEDIA_SAF_712 = "cp_media_saf_712"
    private const val KEY_AP_CHANNEL = "cp_ap_channel"
    private const val KEY_SHARE_HEADUNIT_INTERNET = "cp_share_headunit_internet"
    private const val KEY_SYNC_NAVI_TO_HUD = "cp_sync_navi_to_hud"
    private const val KEY_HUD_NAVI_CARD_STYLE = "cp_hud_navi_card_style"
    private const val KEY_EXP_CLUSTER_MAP_ENABLED = "cp_exp_cluster_map_enabled"
    private const val KEY_EXP_CLUSTER_DISPLAY_TARGET = "cp_exp_cluster_display_target"
    private const val KEY_EXP_CLUSTER_URL_MODE = "cp_exp_cluster_url_mode"
    private const val KEY_AP_SSID = "cp_ap_ssid"
    private const val KEY_AP_PASS = "cp_ap_passphrase"
    private const val KEY_DISPLAY_SCHEMA_VER = "cp_display_schema_ver"
    private const val CURRENT_DISPLAY_SCHEMA_VER = 2
    private const val KEY_MEDIA_PREF_SCHEMA_VER = "cp_media_pref_schema_ver"
    private const val CURRENT_MEDIA_PREF_SCHEMA_VER = 2

    fun load(context: Context): EmbeddedCarPlayConfig {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedSchema = prefs.getInt(KEY_DISPLAY_SCHEMA_VER, 1)
        val presetName = prefs.getString(KEY_DISPLAY_PRESET, null)
        val preset = if (savedSchema < CURRENT_DISPLAY_SCHEMA_VER && presetName == DisplayPreset.SPLIT_1632x1440.name) {
            prefs.edit()
                .putString(KEY_DISPLAY_PRESET, DisplayPreset.SPLIT_1632x1344.name)
                .putInt(KEY_DISPLAY_SCHEMA_VER, CURRENT_DISPLAY_SCHEMA_VER)
                .apply()
            DisplayPreset.SPLIT_1632x1344
        } else {
            DisplayPreset.entries.firstOrNull { it.name == presetName } ?: DisplayPreset.SPLIT_1632x1344
        }
        val mediaSchema = prefs.getInt(KEY_MEDIA_PREF_SCHEMA_VER, 1)
        val allowMedia = if (mediaSchema < CURRENT_MEDIA_PREF_SCHEMA_VER) {
            // v2.2.1 起默认开启「允许 CarPlay 播放媒体音乐」，仅在首次跨版本升级时平滑迁移为开启，后续严格尊重用户手动开关
            prefs.edit()
                .putBoolean(KEY_ALLOW_MEDIA, true)
                .putInt(KEY_MEDIA_PREF_SCHEMA_VER, CURRENT_MEDIA_PREF_SCHEMA_VER)
                .apply()
            true
        } else {
            prefs.getBoolean(KEY_ALLOW_MEDIA, true)
        }
        return EmbeddedCarPlayConfig(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            autoConnectOnLauncherStart = prefs.getBoolean(KEY_AUTO_CONNECT, true),
            targetPhoneMac = prefs.getString(KEY_TARGET_PHONE_MAC, "").orEmpty(),
            displayPreset = preset,
            naviAudioRoute = NaviAudioRoute.fromStorage(prefs.getString(KEY_NAVI_ROUTE, null)),
            musicCoexistPolicy = MusicCoexistPolicy.fromStorage(prefs.getString(KEY_MUSIC_POLICY, null)),
            allowCarPlayMediaPlayback = allowMedia,
            routeCarPlayMediaToSaf712 = prefs.getBoolean(KEY_MEDIA_SAF_712, true),
            apChannel = prefs.getInt(KEY_AP_CHANNEL, 149).coerceIn(36, 165),
            shareHeadUnitInternet = prefs.getBoolean(KEY_SHARE_HEADUNIT_INTERNET, true),
            syncNaviToHud = prefs.getBoolean(KEY_SYNC_NAVI_TO_HUD, true),
            hudNaviCardStyle = HudNaviCardStyle.fromStorage(prefs.getString(KEY_HUD_NAVI_CARD_STYLE, null)),
            experimentalClusterMapEnabled = prefs.getBoolean(KEY_EXP_CLUSTER_MAP_ENABLED, false),
            experimentalClusterDisplayTarget = ClusterDisplayTarget.fromStorage(
                prefs.getString(KEY_EXP_CLUSTER_DISPLAY_TARGET, null),
            ),
            experimentalClusterUrlMode = ClusterMapUrlMode.fromStorage(
                prefs.getString(KEY_EXP_CLUSTER_URL_MODE, null),
            ),
        )
    }

    fun save(context: Context, config: EmbeddedCarPlayConfig) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, config.enabled)
            .putBoolean(KEY_AUTO_CONNECT, config.autoConnectOnLauncherStart)
            .putString(KEY_TARGET_PHONE_MAC, config.targetPhoneMac)
            .putString(KEY_DISPLAY_PRESET, config.displayPreset.name)
            .putString(KEY_NAVI_ROUTE, config.naviAudioRoute.storageValue)
            .putString(KEY_MUSIC_POLICY, config.musicCoexistPolicy.storageValue)
            .putBoolean(KEY_ALLOW_MEDIA, config.allowCarPlayMediaPlayback)
            .putBoolean(KEY_MEDIA_SAF_712, config.routeCarPlayMediaToSaf712)
            .putInt(KEY_AP_CHANNEL, config.apChannel)
            .putBoolean(KEY_SHARE_HEADUNIT_INTERNET, config.shareHeadUnitInternet)
            .putBoolean(KEY_SYNC_NAVI_TO_HUD, config.syncNaviToHud)
            .putString(KEY_HUD_NAVI_CARD_STYLE, config.hudNaviCardStyle.storageValue)
            .putBoolean(KEY_EXP_CLUSTER_MAP_ENABLED, config.experimentalClusterMapEnabled)
            .putString(KEY_EXP_CLUSTER_DISPLAY_TARGET, config.experimentalClusterDisplayTarget.storageValue)
            .putString(KEY_EXP_CLUSTER_URL_MODE, config.experimentalClusterUrlMode.storageValue)
            .putInt(KEY_DISPLAY_SCHEMA_VER, CURRENT_DISPLAY_SCHEMA_VER)
            .putInt(KEY_MEDIA_PREF_SCHEMA_VER, CURRENT_MEDIA_PREF_SCHEMA_VER)
            .apply()
    }

    fun getOrCreateApCredentials(context: Context): Pair<String, String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedSsid = prefs.getString(KEY_AP_SSID, null)?.takeIf { it.isNotBlank() }
        val savedPass = prefs.getString(KEY_AP_PASS, null)?.takeIf { it.length >= 12 }
        if (savedSsid != null && savedPass != null) {
            return savedSsid to savedPass
        }
        val rng = SecureRandom()
        val suffix = (1000 + rng.nextInt(9000)).toString()
        val ssid = savedSsid ?: "LynkCarPlay_$suffix"
        val pass = savedPass ?: generateRandomPassphrase(rng, 16)
        prefs.edit()
            .putString(KEY_AP_SSID, ssid)
            .putString(KEY_AP_PASS, pass)
            .apply()
        return ssid to pass
    }

    private fun generateRandomPassphrase(rng: SecureRandom, length: Int): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789"
        return buildString(length) {
            repeat(length) {
                append(alphabet[rng.nextInt(alphabet.length)])
            }
        }
    }
}
