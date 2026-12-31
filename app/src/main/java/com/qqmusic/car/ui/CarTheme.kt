package com.qqmusic.car.ui

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient as AndroidLinearGradient
import android.graphics.Paint as AndroidPaint
import android.graphics.RadialGradient as AndroidRadialGradient
import android.graphics.Shader as AndroidShader
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.qqmusic.car.spatial.EqLiveBadgeState
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.unit.sp
import com.qqmusic.car.cache.AppMemoryCacheRegistry
import kotlin.math.roundToInt

/**
 * 全局应用界面材质主题（共 2 套，独立于亮暗色彩模式 [AppColorMode] 与首页布局 [HomeLayoutMode]）：
 * - [OBSIDIAN_DARK]：经典纯色材质（纯粹实底 + 贴边极简导航栏 + 极细发丝线，亮暗模式均适用）；
 * - [SILKY_FROSTED_DARK]：丝滑雾面磨砂材质（柔雾分层 + 悬浮圆角胶囊导航柱 + 绸缎高光，亮暗模式均适用）。
 */
@Immutable
enum class AppVisualTheme(
    val id: String,
    val title: String,
    val subtitle: String,
) {
    OBSIDIAN_DARK(
        id = "obsidian_dark",
        title = "经典纯色",
        subtitle = "纯粹实底与极细发丝线 · 贴边极简侧栏",
    ),
    SILKY_FROSTED_DARK(
        id = "silky_frosted_dark",
        title = "丝滑雾面磨砂",
        subtitle = "柔和丝绸柔雾层次 · 悬浮圆角哑光导航柱",
    ),
    ;

    fun displayTitle(isLight: Boolean): String = when (this) {
        OBSIDIAN_DARK -> if (isLight) "雪瓷纯色" else "黑曜石纯色"
        SILKY_FROSTED_DARK -> if (isLight) "昼间雾面磨砂" else "暗夜雾面磨砂"
    }

    companion object {
        fun fromId(id: String?): AppVisualTheme = when (id) {
            // 兼容旧版「云雾陶瓷白」迁移：材质平滑归入丝滑雾面磨砂（亮暗由 AppColorMode 承接）
            "ceramic_light" -> SILKY_FROSTED_DARK
            else -> entries.firstOrNull { it.id == id } ?: OBSIDIAN_DARK
        }
    }
}

/**
 * 独立的全局亮暗外观模式（正交作用于 [AppVisualTheme] 两套材质主题）：
 * - [FOLLOW_SYSTEM]：跟随车机/系统日夜间模式自动切换（默认）；
 * - [DARK]：暗色模式（夜间低眩光座舱）；
 * - [LIGHT]：亮色模式（白天高透雪瓷/云雾，匹配白天高德地图）。
 */
@Immutable
enum class AppColorMode(
    val id: String,
    val title: String,
    val shortLabel: String,
    val subtitle: String,
) {
    FOLLOW_SYSTEM(
        id = "system",
        title = "跟随系统",
        shortLabel = "跟随系统",
        subtitle = "自动随系统/车机日夜间外观切换",
    ),
    DARK(
        id = "dark",
        title = "暗色模式",
        shortLabel = "暗色",
        subtitle = "深邃低眩光座舱 · 夜间驾驶首选",
    ),
    LIGHT(
        id = "light",
        title = "亮色模式",
        shortLabel = "亮色",
        subtitle = "昼间高透亮白 · 匹配白天亮色地图",
    ),
    ;

    fun resolveIsLight(systemInDarkTheme: Boolean): Boolean = when (this) {
        FOLLOW_SYSTEM -> !systemInDarkTheme
        DARK -> false
        LIGHT -> true
    }

    companion object {
        fun fromId(id: String?): AppColorMode =
            entries.firstOrNull { it.id == id } ?: FOLLOW_SYSTEM
    }
}

/**
 * 首页布局模式（独立于材质主题 [AppVisualTheme]，可自由与任意材质组合）：
 * - CLASSIC_HOME：经典主页模式（左侧/顶部导航 + 发现/广场/搜索/全景声/设置主舞台 + 底部悬浮播控岛）；
 * - SODA_IMMERSIVE：播放器主页模式（进入即满屏沉浸播放舞台，支持 4 套播放页皮肤，点左上角升起全宽探索压屏窗）。
 */
@Immutable
enum class HomeLayoutMode(
    val id: String,
    val title: String,
    val subtitle: String,
) {
    CLASSIC_HOME(
        id = "classic_home",
        title = "经典主页",
        subtitle = "发现与歌单主舞台 · 底部悬浮播控岛",
    ),
    SODA_IMMERSIVE(
        id = "soda_immersive",
        title = "播放器主页",
        subtitle = "进入即满屏沉浸听歌 · 压屏窗随时探索发现",
    ),
    ;

    companion object {
        fun fromId(id: String?): HomeLayoutMode =
            entries.firstOrNull { it.id == id } ?: CLASSIC_HOME
    }
}

/**
 * 跨组件全局皮肤令牌（通过 [LocalAppThemeSpec] 向下透传，切主题瞬时生效、不断音、零副作用）。
 */
@Immutable
data class AppThemeSpec(
    val theme: AppVisualTheme,
    val isFrosted: Boolean,
    val isLight: Boolean = false,
    // 整站底层氛围画布
    val backdropBase: Color,
    val backdropTop: Color,
    val backdropBottom: Color,
    val backdropMistPrimary: Color,
    val backdropMistSecondary: Color,
    // 导航栏（宽屏左侧 / 窄屏顶部）
    val navRailFloating: Boolean,
    val navRailBgTop: Color,
    val navRailBgBottom: Color,
    val navRailBorder: Color,
    val navRailStatusCutout: Color,
    val navRailItemSelectedBg: Color,
    val navRailBrandBg: Color,
    val compactNavBgTop: Color,
    val compactNavBgBottom: Color,
    val compactNavBorderTop: Color,
    val compactNavBorderBottom: Color,
    val compactNavSelectedBg: Color,
    val compactNavSelectedFg: Color,
    // 卡片、容器与微控
    val cardSurface: Color,
    val cardSurfaceTop: Color,
    val cardSurfaceBottom: Color,
    val cardSolid: Color,
    val heroCardBase: Color,
    val heroCardTop: Color,
    val heroCardMaskSolid: Color,
    val heroActionBg: Color,
    val heroActionFg: Color,
    val glassFill: Color,
    val glassFillStrong: Color,
    val segmentTrackBg: Color,
    val borderSubtle: Color,
    val dividerFaint: Color,
    val coverPlaceholderBg: Color,
    // 底部悬浮播控岛
    val dockBlockBg: Color,
    val dockBlockBorder: Color,
    val dockTransportBg: Color,
    val dockTransportFg: Color,
    val dockTransportBorder: Color,
    val dockProgressFill: Color,
    // 非播放页压屏窗 / 居中弹窗 / Toast
    val sheetOpaqueTop: Color,
    val sheetOpaqueMid: Color,
    val sheetOpaqueBottom: Color,
    val modalBgTop: Color,
    val modalBgBottom: Color,
    val modalBorderTop: Color,
    val modalBorderBottom: Color,
    val toastBg: Color,
    val toastBorder: Color,
    // 座舱全景声表面兼容层
    val spatialPanel: Color,
    val spatialElevated: Color,
    val spatialNode: Color,
    val spatialSegmentBg: Color,
    val spatialHairline: Color,
)

internal val ObsidianDarkThemeSpec = AppThemeSpec(
    theme = AppVisualTheme.OBSIDIAN_DARK,
    isFrosted = false,
    backdropBase = Color(0xFF090A0D),
    backdropTop = Color(0xFF090A0D),
    backdropBottom = Color(0xFF090A0D),
    backdropMistPrimary = Color.Transparent,
    backdropMistSecondary = Color.Transparent,
    navRailFloating = false,
    navRailBgTop = Color(0xFF0C0E13),
    navRailBgBottom = Color(0xFF0C0E13),
    navRailBorder = Color.Transparent,
    navRailStatusCutout = Color(0xFF0C0E13),
    navRailItemSelectedBg = Color.White.copy(alpha = 0.12f),
    navRailBrandBg = Color(0xFFF4F6FA),
    compactNavBgTop = Color(0x9411141C),
    compactNavBgBottom = Color(0x9411141C),
    compactNavBorderTop = Color.White.copy(alpha = 0.16f),
    compactNavBorderBottom = Color.White.copy(alpha = 0.05f),
    compactNavSelectedBg = Color(0xFFF3F4F6),
    compactNavSelectedFg = Color(0xFF0A0C10),
    cardSurface = Color(0x0DFFFFFF),
    cardSurfaceTop = Color(0x0DFFFFFF),
    cardSurfaceBottom = Color(0x0DFFFFFF),
    cardSolid = Color(0xFF181B24),
    heroCardBase = Color(0xFF15171F),
    heroCardTop = Color(0xFF15171F),
    heroCardMaskSolid = Color(0xFF15171F),
    heroActionBg = Color.White,
    heroActionFg = Color(0xFF0A0D12),
    glassFill = Color(0x0FFFFFFF),
    glassFillStrong = Color(0x1AFFFFFF),
    segmentTrackBg = Color(0x8A0B0D12),
    borderSubtle = Color(0x14FFFFFF),
    dividerFaint = Color(0x0BFFFFFF),
    coverPlaceholderBg = Color(0xFF171A24),
    dockBlockBg = Color(0xF5161922),
    dockBlockBorder = Color.White.copy(alpha = 0.11f),
    dockTransportBg = Color(0xFFF5F7FB),
    dockTransportFg = Color(0xFF0E1016),
    dockTransportBorder = Color.Transparent,
    dockProgressFill = Color(0x52FFFFFF),
    sheetOpaqueTop = Color(0xFF171A24),
    sheetOpaqueMid = Color(0xFF12151E),
    sheetOpaqueBottom = Color(0xFF0E1016),
    modalBgTop = Color(0xFF171A24),
    modalBgBottom = Color(0xFF0E1017),
    modalBorderTop = Color.White.copy(alpha = 0.24f),
    modalBorderBottom = Color.White.copy(alpha = 0.06f),
    toastBg = Color(0xF21B1E28),
    toastBorder = Color.White.copy(alpha = 0.14f),
    spatialPanel = Color(0x0DFFFFFF),
    spatialElevated = Color(0x14FFFFFF),
    spatialNode = Color(0x09FFFFFF),
    spatialSegmentBg = Color(0x4706070A),
    spatialHairline = Color(0x14FFFFFF),
)

internal val SilkyFrostedDarkThemeSpec = AppThemeSpec(
    theme = AppVisualTheme.SILKY_FROSTED_DARK,
    isFrosted = true,
    // 深石墨烟灰柔雾画布（真暗色夜用防眩光，又具明显丝绸雾面质感）
    backdropBase = Color(0xFF141820),
    backdropTop = Color(0xFF1C2029),
    backdropBottom = Color(0xFF101319),
    backdropMistPrimary = Color(0xFF2E3543),
    backdropMistSecondary = Color(0xFF242934),
    // 宽屏悬浮圆角哑光磨砂侧栏 + 柔冰蓝雾圆高亮；窄屏深烟灰磨砂药丸
    navRailFloating = true,
    navRailBgTop = Color(0xDE272C37),
    navRailBgBottom = Color(0xCE1E222B),
    navRailBorder = Color.White.copy(alpha = 0.068f),
    navRailStatusCutout = Color(0xFF20252F),
    navRailItemSelectedBg = Color(0x755E83A1),
    navRailBrandBg = Color(0xFFE5E9F0),
    compactNavBgTop = Color(0xE02A2F3B),
    compactNavBgBottom = Color(0xD421252F),
    compactNavBorderTop = Color.White.copy(alpha = 0.09f),
    compactNavBorderBottom = Color.White.copy(alpha = 0.03f),
    compactNavSelectedBg = Color(0xFFDADFE7),
    compactNavSelectedFg = Color(0xFF12151C),
    // 温润深烟灰哑光丝绸亚克力卡片（无生硬白框、柔和消融）
    cardSurface = Color(0xD4252A34),
    cardSurfaceTop = Color(0xDE2D3340),
    cardSurfaceBottom = Color(0xCC20242E),
    cardSolid = Color(0xFF272C37),
    heroCardBase = Color(0xEC262B36),
    heroCardTop = Color(0xF2303644),
    heroCardMaskSolid = Color(0xFF252A35),
    heroActionBg = Color(0xFFDDE2EA),
    heroActionFg = Color(0xFF10131A),
    glassFill = Color(0xCC2B303C),
    glassFillStrong = Color(0xE0383F4E),
    segmentTrackBg = Color(0xCC1C2029),
    borderSubtle = Color.White.copy(alpha = 0.072f),
    dividerFaint = Color.White.copy(alpha = 0.06f),
    coverPlaceholderBg = Color(0xFF282D38),
    // 底部深烟灰哑光磨砂播控岛（三连播控采用略提亮深烟灰磨砂配纯白字，统一沉稳不刺眼）
    dockBlockBg = Color(0xE8262B36),
    dockBlockBorder = Color.White.copy(alpha = 0.072f),
    dockTransportBg = Color(0xF0333946),
    dockTransportFg = Color(0xFFF5F7FA),
    dockTransportBorder = Color.White.copy(alpha = 0.088f),
    dockProgressFill = Color(0x5CFFFFFF),
    // 非播放页 100% 不透明深烟灰压屏窗与居中哑光磨砂弹窗
    sheetOpaqueTop = Color(0xFF282D38),
    sheetOpaqueMid = Color(0xFF21252F),
    sheetOpaqueBottom = Color(0xFF1A1E27),
    modalBgTop = Color(0xFF282D39),
    modalBgBottom = Color(0xFF1F232D),
    modalBorderTop = Color.White.copy(alpha = 0.12f),
    modalBorderBottom = Color.White.copy(alpha = 0.03f),
    toastBg = Color(0xF2292E3A),
    toastBorder = Color.White.copy(alpha = 0.085f),
    // 座舱全景声页同步深烟灰哑光丝绸面
    spatialPanel = Color(0xD4252A34),
    spatialElevated = Color(0xE02D3340),
    spatialNode = Color(0xC220252F),
    spatialSegmentBg = Color(0xCC1B1F28),
    spatialHairline = Color.White.copy(alpha = 0.075f),
)

/** 经典纯色 · 亮色模式（雪瓷纯白实底 + 贴边极简导航栏 + 锐利微发丝线，与白天高德纯白 100% 统一）。 */
internal val ObsidianLightThemeSpec = AppThemeSpec(
    theme = AppVisualTheme.OBSIDIAN_DARK,
    isFrosted = false,
    isLight = true,
    backdropBase = Color(0xFFFFFFFF),
    backdropTop = Color(0xFFFFFFFF),
    backdropBottom = Color(0xFFF8FAFC),
    backdropMistPrimary = Color.Transparent,
    backdropMistSecondary = Color.Transparent,
    navRailFloating = false,
    navRailBgTop = Color(0xFFFFFFFF),
    navRailBgBottom = Color(0xFFFAFBFD),
    navRailBorder = Color.Transparent,
    navRailStatusCutout = Color(0xFFFFFFFF),
    navRailItemSelectedBg = Color(0x120F172A),
    navRailBrandBg = Color(0xFF111827),
    compactNavBgTop = Color(0xFAFFFFFF),
    compactNavBgBottom = Color(0xFAFFFFFF),
    compactNavBorderTop = Color(0x160F172A),
    compactNavBorderBottom = Color(0x0C0F172A),
    compactNavSelectedBg = Color(0xFF111827),
    compactNavSelectedFg = Color(0xFFFFFFFF),
    cardSurface = Color(0xFFF6F8FB),
    cardSurfaceTop = Color(0xFFF6F8FB),
    cardSurfaceBottom = Color(0xFFF6F8FB),
    cardSolid = Color(0xFFFFFFFF),
    heroCardBase = Color(0xFFF7F9FC),
    heroCardTop = Color(0xFFF7F9FC),
    heroCardMaskSolid = Color(0xFFF7F9FC),
    heroActionBg = Color(0xFF111827),
    heroActionFg = Color(0xFFFFFFFF),
    glassFill = Color(0x0A0F172A),
    glassFillStrong = Color(0x130F172A),
    segmentTrackBg = Color(0x0E0F172A),
    borderSubtle = Color(0x140F172A),
    dividerFaint = Color(0x0F0F172A),
    coverPlaceholderBg = Color(0xFFEDF1F7),
    dockBlockBg = Color(0xFCFFFFFF),
    dockBlockBorder = Color(0x160F172A),
    dockTransportBg = Color(0xFF111827),
    dockTransportFg = Color(0xFFFFFFFF),
    dockTransportBorder = Color.Transparent,
    dockProgressFill = Color(0x2E12B854),
    sheetOpaqueTop = Color(0xFFFFFFFF),
    sheetOpaqueMid = Color(0xFFFCFDFE),
    sheetOpaqueBottom = Color(0xFFF7F9FC),
    modalBgTop = Color(0xFFFFFFFF),
    modalBgBottom = Color(0xFFFAFBFD),
    modalBorderTop = Color(0x1C0F172A),
    modalBorderBottom = Color(0x0D0F172A),
    toastBg = Color(0xFAFFFFFF),
    toastBorder = Color(0x1C0F172A),
    spatialPanel = Color(0xFFF6F8FB),
    spatialElevated = Color(0xFFFFFFFF),
    spatialNode = Color(0xFFF1F5FA),
    spatialSegmentBg = Color(0x0F0F172A),
    spatialHairline = Color(0x140F172A),
)

/** 丝滑雾面磨砂 · 亮色模式（浅云雾丝绸画布 + 悬浮圆角哑光白胶囊侧栏柱 + 柔和冰蓝选中态 + 温润纯白亚克力浮卡）。 */
internal val SilkyFrostedLightThemeSpec = AppThemeSpec(
    theme = AppVisualTheme.SILKY_FROSTED_DARK,
    isFrosted = true,
    isLight = true,
    backdropBase = Color(0xFFF4F7FB),
    backdropTop = Color(0xFFFAFBFD),
    backdropBottom = Color(0xFFEEF3F9),
    backdropMistPrimary = Color(0xFFE3ECF7),
    backdropMistSecondary = Color(0xFFEAEFF6),
    // 悬浮圆角哑光白雾侧栏柱 + 柔和冰蓝高亮选中态（与暗夜雾面磨砂材质基因 1:1 呼应）
    navRailFloating = true,
    navRailBgTop = Color(0xF2FFFFFF),
    navRailBgBottom = Color(0xE8F6F9FD),
    navRailBorder = Color(0x140F172A),
    navRailStatusCutout = Color(0xFFF8FAFD),
    navRailItemSelectedBg = Color(0x365E83A1),
    navRailBrandBg = Color(0xFF141C2B),
    compactNavBgTop = Color(0xF2FFFFFF),
    compactNavBgBottom = Color(0xE8F4F7FC),
    compactNavBorderTop = Color(0x160F172A),
    compactNavBorderBottom = Color(0x0B0F172A),
    compactNavSelectedBg = Color(0xFF141C2B),
    compactNavSelectedFg = Color(0xFFFFFFFF),
    // 温润纯白亚克力浮卡浮于极浅冷雾底板之上，自带柔和分层与丝绸光泽
    cardSurface = Color(0xEBFFFFFF),
    cardSurfaceTop = Color(0xF5FFFFFF),
    cardSurfaceBottom = Color(0xE0F6F9FD),
    cardSolid = Color(0xFFFFFFFF),
    heroCardBase = Color(0xF5FFFFFF),
    heroCardTop = Color(0xFCFFFFFF),
    heroCardMaskSolid = Color(0xFFF8FAFD),
    heroActionBg = Color(0xFF141C2B),
    heroActionFg = Color(0xFFFFFFFF),
    glassFill = Color(0xB8FFFFFF),
    glassFillStrong = Color(0xDCFFFFFF),
    segmentTrackBg = Color(0x100F172A),
    borderSubtle = Color(0x130F172A),
    dividerFaint = Color(0x0D0F172A),
    coverPlaceholderBg = Color(0xFFE8EEF5),
    dockBlockBg = Color(0xF2FFFFFF),
    dockBlockBorder = Color(0x140F172A),
    dockTransportBg = Color(0xFF161F30),
    dockTransportFg = Color(0xFFFFFFFF),
    dockTransportBorder = Color(0x140F172A),
    dockProgressFill = Color(0x3412B854),
    sheetOpaqueTop = Color(0xFFFFFFFF),
    sheetOpaqueMid = Color(0xFFFAFBFD),
    sheetOpaqueBottom = Color(0xFFF2F6FB),
    modalBgTop = Color(0xFFFFFFFF),
    modalBgBottom = Color(0xFFF6F9FC),
    modalBorderTop = Color(0x1C0F172A),
    modalBorderBottom = Color(0x0D0F172A),
    toastBg = Color(0xF5FFFFFF),
    toastBorder = Color(0x180F172A),
    spatialPanel = Color(0xEBFFFFFF),
    spatialElevated = Color(0xF7FFFFFF),
    spatialNode = Color(0xDCF3F7FC),
    spatialSegmentBg = Color(0x100F172A),
    spatialHairline = Color(0x130F172A),
)

internal fun appThemeSpecFor(theme: AppVisualTheme, isLight: Boolean = false): AppThemeSpec = when (theme) {
    AppVisualTheme.OBSIDIAN_DARK -> if (isLight) ObsidianLightThemeSpec else ObsidianDarkThemeSpec
    AppVisualTheme.SILKY_FROSTED_DARK -> if (isLight) SilkyFrostedLightThemeSpec else SilkyFrostedDarkThemeSpec
}

internal val LocalAppThemeSpec = staticCompositionLocalOf { ObsidianDarkThemeSpec }

/** 播放页「母带」徽标旁局部订阅的音乐风格与当前实际生效 EQ 状态流（传引用不收集，0 根部重组）。 */
internal val LocalEqLiveBadgeFlow = staticCompositionLocalOf<StateFlow<EqLiveBadgeState>?> { null }

/** 播放页徽标区与歌词空态局部订阅的无线 CarPlay 音源接管状态（叶子订阅，0 根部重组）。 */
@Immutable
internal data class CarPlaySourceBadgeState(
    val active: Boolean = false,
    val sourceLabel: String = "",
    val appName: String = "",
    val isPlaying: Boolean = false,
)

internal val LocalCarPlaySourceStateFlow = staticCompositionLocalOf<StateFlow<CarPlaySourceBadgeState>?> { null }

/** 供播放页微胶囊与空歌词页一键「切回 QQ 音乐」的回调。 */
internal val LocalSwitchBackToQqMusic = staticCompositionLocalOf<(() -> Unit)?> { null }

/** 标记当前内容是否位于汽水极简模式的悬浮抽屉内部（抽屉内无经典底部播控岛，自动收紧底边距）。 */
internal val LocalInOverlayDrawer = staticCompositionLocalOf { false }

/**
 * 播放页舞台与一体化侧边栏的顶部状态栏/挖孔安全区 insets：
 * 舞台背景渐变、海平沉浸剧照与侧栏柔雾底全出血直通屏幕最顶边 `y = 0`（使顶部状态栏完全透明悬于画面之上，
 * 与右侧地图页顶部状态栏保持一致），仅由内部控件层消费此 insets 完成精确避让。
 */
internal val LocalStageTopSafeInsets = compositionLocalOf { WindowInsets(0, 0, 0, 0) }

internal val currentAppThemeSpec: AppThemeSpec
    @Composable
    @ReadOnlyComposable
    get() = LocalAppThemeSpec.current

/**
 * 播放舞台统一亮暗语义色板（直接作用于原版 8 套播放页皮肤，100% 保留原有布局、按钮位置与全部手势交互）：
 * - 暗色态完整保持原版数值零改动；
 * - 亮色态映射为高对比炭墨前景 + 浅雾微边框 + 深炭主控按钮，零白底白字。
 */
@Immutable
internal data class StagePalette(
    val isLight: Boolean,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val lyricInactive: Color,
    val lyricTransActive: Color,
    val lyricTransInactive: Color,
    val pillBg: Color,
    val pillBgStrong: Color,
    val pillBorder: Color,
    val activeChipBg: Color,
    val activeChipFg: Color,
    val playBtnBg: Color,
    val playBtnFg: Color,
    val trackBg: Color,
    val trackFill: Color,
    val grabberIdle: Color,
    val grabberActive: Color,
    val surfaceSubtle: Color,
    val divider: Color,
)

internal val DarkStagePalette = StagePalette(
    isLight = false,
    inkPrimary = Color.White,
    inkSecondary = Color.White.copy(alpha = 0.72f),
    inkMuted = Color.White.copy(alpha = 0.50f),
    lyricInactive = Color.White.copy(alpha = 0.34f),
    lyricTransActive = Color.White.copy(alpha = 0.78f),
    lyricTransInactive = Color.White.copy(alpha = 0.24f),
    pillBg = Color.White.copy(alpha = 0.10f),
    pillBgStrong = Color.White.copy(alpha = 0.16f),
    pillBorder = Color.White.copy(alpha = 0.14f),
    activeChipBg = Color.White,
    activeChipFg = Color(0xFF0A0D12),
    playBtnBg = Color.White,
    playBtnFg = Color(0xFF0A0D12),
    trackBg = Color.White.copy(alpha = 0.18f),
    trackFill = Color.White,
    grabberIdle = Color.White.copy(alpha = 0.34f),
    grabberActive = Color.White.copy(alpha = 0.85f),
    surfaceSubtle = Color.White.copy(alpha = 0.08f),
    divider = Color.White.copy(alpha = 0.10f),
)

internal val LightStagePalette = StagePalette(
    isLight = true,
    inkPrimary = Color(0xFF111827),
    inkSecondary = Color(0xFF475569),
    inkMuted = Color(0xFF64748B),
    lyricInactive = Color(0xFF64748B).copy(alpha = 0.58f),
    lyricTransActive = Color(0xFF334155),
    lyricTransInactive = Color(0xFF64748B).copy(alpha = 0.42f),
    pillBg = Color(0x0E0F172A),
    pillBgStrong = Color(0x160F172A),
    pillBorder = Color(0x180F172A),
    activeChipBg = Color(0xFF111827),
    activeChipFg = Color.White,
    playBtnBg = Color(0xFF111827),
    playBtnFg = Color.White,
    trackBg = Color(0x1A0F172A),
    trackFill = Color(0xFF111827),
    grabberIdle = Color(0x2E0F172A),
    grabberActive = Color(0xFF111827),
    surfaceSubtle = Color(0x090F172A),
    divider = Color(0x140F172A),
)

internal val currentStagePalette: StagePalette
    @Composable
    @ReadOnlyComposable
    get() = if (LocalAppThemeSpec.current.isLight) LightStagePalette else DarkStagePalette

/** 播放舞台离散目标氛围色：由根壳层提供，供各主题异步后台烘焙单张目标纹理并 GPU 交叉淡入，彻底消除 180ms 动画中间色在 DrawScope 同步创建 HARDWARE Bitmap。 */
internal val LocalStageAmbientTargetColor = staticCompositionLocalOf<State<Color>?> { null }

/**
 * 全屏播放舞台预烘焙 GPU 纹理样式枚举：
 * 每张 `256×160` `Bitmap.Config.HARDWARE` 纹理仅占 ~160KB 显存，在 `Dispatchers.Default` 异步生成后经 GPU 双线性滤波缩放，
 * 彻底消除播放舞台在 DrawScope 主线程同步光栅化、多遍全屏 RadialGradient 着色与切歌中间色 LRU 抖动。
 */
internal enum class StageBackdropStyle(val id: Int) {
    LIGHT_SOLID(1),
    LIGHT_FROSTED(2),
    CLASSIC_DARK(3),
    APPLE_FROSTED_DARK(4),
    SODA_MINIMAL_DARK(5),
    DARK_VINYL_WIDE(6),
    DARK_VINYL_PORTRAIT(7),
    EXPRESSIVE_WAVE_DARK(8),
    COVER_FLOW_DARK(9),
    OCEAN_HORIZON_DARK(10),
    AMBIENT_MIST_DARK(11),
    AMBIENT_MIST_LIGHT_SOLID(12),
    AMBIENT_MIST_LIGHT_FROSTED(13),
}

private val stageBackdropTextureCache: LruCache<Long, ImageBitmap> = LruCache<Long, ImageBitmap>(48).also { cache ->
    AppMemoryCacheRegistry.register(
        name = "stage_backdrop_hw_textures",
        isImageCache = true,
        trimToFraction = { frac -> cache.trimToSize((cache.size() * frac).toInt().coerceAtLeast(8)) },
        clearAll = { cache.evictAll() },
    )
}

private fun quantizeStageBackdropKey(style: StageBackdropStyle, color: Color): Long {
    val argb = color.toArgb()
    val r = (argb ushr 16) and 0xF8
    val g = (argb ushr 8) and 0xF8
    val b = argb and 0xF8
    return (style.id.toLong() shl 32) or ((r shl 16) or (g shl 8) or b).toLong()
}

private fun obtainBakedStageBackdropTexture(
    style: StageBackdropStyle,
    ambientColor: Color,
    spec: AppThemeSpec,
): ImageBitmap {
    val key = quantizeStageBackdropKey(style, ambientColor)
    stageBackdropTextureCache.get(key)?.let { return it }

    val w = BACKDROP_TEX_W
    val h = BACKDROP_TEX_H
    val wf = w.toFloat()
    val hf = h.toFloat()
    val maxDim = maxOf(wf, hf)
    val softBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(softBmp)
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.DITHER_FLAG)

    when (style) {
        StageBackdropStyle.LIGHT_FROSTED -> {
            paint.shader = AndroidLinearGradient(
                0f, 0f, wf, hf,
                intArrayOf(spec.backdropTop.toArgb(), spec.backdropBase.toArgb(), spec.backdropBottom.toArgb()),
                floatArrayOf(0f, 0.5f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
            val softAura = lerp(ambientColor, Color.White, 0.84f)
            paint.shader = AndroidRadialGradient(
                wf * 0.72f, hf * 0.26f, maxDim * 0.68f,
                intArrayOf(softAura.copy(alpha = 0.30f).toArgb(), 0x00000000),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
        }
        StageBackdropStyle.LIGHT_SOLID -> {
            canvas.drawColor(spec.backdropBase.toArgb())
            val softAura = lerp(ambientColor, Color.White, 0.88f)
            paint.shader = AndroidRadialGradient(
                wf * 0.72f, hf * 0.28f, maxDim * 0.62f,
                intArrayOf(softAura.copy(alpha = 0.20f).toArgb(), 0x00000000),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
        }
        StageBackdropStyle.CLASSIC_DARK -> {
            val stageBase = lerp(ambientColor, Color(0xFF0A0B0F), 0.34f)
            val stageDeep = lerp(ambientColor, Color(0xFF07080C), 0.62f)
            paint.shader = AndroidLinearGradient(
                0f, 0f, wf, hf,
                intArrayOf(stageBase.toArgb(), stageDeep.toArgb()),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
            paint.shader = AndroidRadialGradient(
                wf * 0.78f, hf * 0.45f, maxDim * 0.60f,
                intArrayOf(ambientColor.copy(alpha = 0.38f).toArgb(), 0x00000000),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
        }
        StageBackdropStyle.APPLE_FROSTED_DARK -> {
            val mistTop = lerp(ambientColor, Color(0xFF424046), 0.72f)
            val mistMid = lerp(ambientColor, Color(0xFF28282E), 0.78f)
            val mistBot = lerp(ambientColor, Color(0xFF191A20), 0.82f)
            paint.shader = AndroidLinearGradient(
                0f, 0f, wf, hf,
                intArrayOf(mistTop.toArgb(), mistMid.toArgb(), mistBot.toArgb()),
                floatArrayOf(0f, 0.5f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
            paint.shader = AndroidRadialGradient(
                wf * 0.28f, hf * 0.36f, maxDim * 0.56f,
                intArrayOf(ambientColor.copy(alpha = 0.28f).toArgb(), 0x00000000),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
        }
        StageBackdropStyle.SODA_MINIMAL_DARK -> {
            val deepTop = lerp(ambientColor, Color(0xFF151620), 0.62f)
            val deepMid = lerp(ambientColor, Color(0xFF0E1017), 0.76f)
            val deepBot = Color(0xFF090A0E)
            paint.shader = AndroidLinearGradient(
                0f, 0f, 0f, hf,
                intArrayOf(deepTop.toArgb(), deepMid.toArgb(), deepBot.toArgb()),
                floatArrayOf(0f, 0.46f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
            paint.shader = AndroidRadialGradient(
                wf * 0.28f, hf * 0.32f, maxDim * 0.78f,
                intArrayOf(
                    ambientColor.copy(alpha = 0.36f).toArgb(),
                    ambientColor.copy(alpha = 0.14f).toArgb(),
                    0x00000000,
                ),
                floatArrayOf(0f, 0.5f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
            paint.shader = AndroidRadialGradient(
                wf * 0.76f, hf * 0.38f, maxDim * 0.68f,
                intArrayOf(lerp(ambientColor, Color(0xFF282E42), 0.42f).copy(alpha = 0.24f).toArgb(), 0x00000000),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
        }
        StageBackdropStyle.DARK_VINYL_WIDE, StageBackdropStyle.DARK_VINYL_PORTRAIT -> {
            paint.shader = AndroidLinearGradient(
                0f, 0f, wf, hf,
                intArrayOf(0xFF131418.toInt(), 0xFF0E0F13.toInt(), 0xFF0A0B0F.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
            val warmAura = lerp(ambientColor, Color(0xFFB58A4A), 0.42f)
            val ax = if (style == StageBackdropStyle.DARK_VINYL_WIDE) wf * 0.735f else wf * 0.50f
            val ay = if (style == StageBackdropStyle.DARK_VINYL_WIDE) hf * 0.52f else hf * 0.34f
            paint.shader = AndroidRadialGradient(
                ax, ay, maxDim * 0.54f,
                intArrayOf(
                    warmAura.copy(alpha = 0.26f).toArgb(),
                    ambientColor.copy(alpha = 0.10f).toArgb(),
                    0x00000000,
                ),
                floatArrayOf(0f, 0.5f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
        }
        StageBackdropStyle.EXPRESSIVE_WAVE_DARK -> {
            paint.shader = AndroidLinearGradient(
                0f, 0f, wf, hf,
                intArrayOf(0xFF15171E.toInt(), 0xFF111218.toInt(), 0xFF0D0E13.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
            paint.shader = AndroidRadialGradient(
                wf * 0.74f, hf * 0.48f, maxDim * 0.50f,
                intArrayOf(ambientColor.copy(alpha = 0.15f).toArgb(), 0x00000000),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
        }
        StageBackdropStyle.COVER_FLOW_DARK -> {
            val bgTop = lerp(ambientColor, Color(0xFF0A1219), 0.78f)
            val bgMid = lerp(ambientColor, Color(0xFF0B141D), 0.72f)
            val bgBot = Color(0xFF060A0F)
            paint.shader = AndroidLinearGradient(
                0f, 0f, 0f, hf,
                intArrayOf(bgTop.toArgb(), bgMid.toArgb(), bgBot.toArgb()),
                floatArrayOf(0f, 0.48f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
            paint.shader = AndroidRadialGradient(
                wf * 0.50f, hf * 0.40f, maxDim * 0.56f,
                intArrayOf(
                    lerp(ambientColor, Color(0xFF1F4B63), 0.40f).copy(alpha = 0.34f).toArgb(),
                    ambientColor.copy(alpha = 0.12f).toArgb(),
                    0x00000000,
                ),
                floatArrayOf(0f, 0.5f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
        }
        StageBackdropStyle.OCEAN_HORIZON_DARK -> {
            val deepSea = lerp(ambientColor, Color(0xFF0E1B2B), 0.56f)
            val abyss = lerp(ambientColor, Color(0xFF09121F), 0.72f)
            paint.shader = AndroidLinearGradient(
                0f, 0f, 0f, hf,
                intArrayOf(deepSea.toArgb(), abyss.toArgb()),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
        }
        StageBackdropStyle.AMBIENT_MIST_DARK -> {
            paint.shader = AndroidLinearGradient(
                0f, 0f, 0f, hf,
                intArrayOf(0xFF0A0F18.toInt(), 0xFF0C121D.toInt(), 0xFF090D15.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
            val coolMist = lerp(ambientColor, Color(0xFF4F82A6), 0.50f)
            val warmMist = lerp(ambientColor, Color(0xFFB79982), 0.56f)
            val aquaMist = lerp(ambientColor, Color(0xFF6DA9B5), 0.54f)
            paint.shader = AndroidRadialGradient(
                wf * 0.24f, hf * 0.44f, maxDim * 0.48f,
                intArrayOf(coolMist.copy(alpha = 0.34f).toArgb(), coolMist.copy(alpha = 0.10f).toArgb(), 0x00000000),
                floatArrayOf(0f, 0.5f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
            paint.shader = AndroidRadialGradient(
                wf * 0.32f, hf * 0.72f, maxDim * 0.38f,
                intArrayOf(aquaMist.copy(alpha = 0.28f).toArgb(), 0x00000000),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
            paint.shader = AndroidRadialGradient(
                wf * 0.72f, hf * 0.64f, maxDim * 0.42f,
                intArrayOf(warmMist.copy(alpha = 0.24f).toArgb(), 0x00000000),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
            paint.shader = AndroidRadialGradient(
                wf * 0.52f, hf * 0.28f, maxDim * 0.44f,
                intArrayOf(ambientColor.copy(alpha = 0.20f).toArgb(), 0x00000000),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
        }
        StageBackdropStyle.AMBIENT_MIST_LIGHT_FROSTED, StageBackdropStyle.AMBIENT_MIST_LIGHT_SOLID -> {
            if (style == StageBackdropStyle.AMBIENT_MIST_LIGHT_FROSTED) {
                paint.shader = AndroidLinearGradient(
                    0f, 0f, wf, hf,
                    intArrayOf(spec.backdropTop.toArgb(), spec.backdropBase.toArgb(), spec.backdropBottom.toArgb()),
                    floatArrayOf(0f, 0.5f, 1f),
                    AndroidShader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, wf, hf, paint)
                val softAura = lerp(ambientColor, Color.White, 0.84f)
                paint.shader = AndroidRadialGradient(
                    wf * 0.72f, hf * 0.26f, maxDim * 0.68f,
                    intArrayOf(softAura.copy(alpha = 0.30f).toArgb(), 0x00000000),
                    floatArrayOf(0f, 1f),
                    AndroidShader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, wf, hf, paint)
            } else {
                canvas.drawColor(spec.backdropBase.toArgb())
                val softAura = lerp(ambientColor, Color.White, 0.88f)
                paint.shader = AndroidRadialGradient(
                    wf * 0.72f, hf * 0.28f, maxDim * 0.62f,
                    intArrayOf(softAura.copy(alpha = 0.20f).toArgb(), 0x00000000),
                    floatArrayOf(0f, 1f),
                    AndroidShader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, wf, hf, paint)
            }
            val pastelCool = lerp(ambientColor, Color(0xFF93C5FD), 0.55f)
            val pastelWarm = lerp(ambientColor, Color(0xFFFDE68A), 0.60f)
            paint.shader = AndroidRadialGradient(
                wf * 0.24f, hf * 0.44f, maxDim * 0.48f,
                intArrayOf(pastelCool.copy(alpha = 0.18f).toArgb(), 0x00000000),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
            paint.shader = AndroidRadialGradient(
                wf * 0.74f, hf * 0.64f, maxDim * 0.42f,
                intArrayOf(pastelWarm.copy(alpha = 0.16f).toArgb(), 0x00000000),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)
        }
    }

    val finalBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val hw = runCatching { softBmp.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
        if (hw != null) {
            softBmp.recycle()
            hw
        } else {
            softBmp
        }
    } else {
        softBmp
    }
    val img = finalBmp.asImageBitmap()
    stageBackdropTextureCache.put(key, img)
    return img
}

private fun stageBackdropFallbackColor(style: StageBackdropStyle, spec: AppThemeSpec): Color = when (style) {
    StageBackdropStyle.LIGHT_SOLID,
    StageBackdropStyle.LIGHT_FROSTED,
    StageBackdropStyle.AMBIENT_MIST_LIGHT_SOLID,
    StageBackdropStyle.AMBIENT_MIST_LIGHT_FROSTED -> spec.backdropBase
    StageBackdropStyle.APPLE_FROSTED_DARK -> Color(0xFF28282E)
    StageBackdropStyle.OCEAN_HORIZON_DARK -> Color(0xFF0B1625)
    StageBackdropStyle.COVER_FLOW_DARK -> Color(0xFF0A1219)
    else -> Color(0xFF0B0D12)
}

/**
 * 播放舞台异步 GPU 双纹理交叉淡入背景层（替代原 DrawScope 同步烘焙）：
 * - 仅响应离散目标氛围色变化，在 `Dispatchers.Default` 后台最多烘焙 1 张 `256×160` HARDWARE 纹理；
 * - 就绪后以纯 GPU alpha 交叉淡入（220ms），彻底消灭 180ms 动画逐帧在主绘制线程生成数十张临时硬件纹理的卡顿。
 */
@Composable
internal fun CarStageBackdropLayer(
    darkStyle: StageBackdropStyle,
    fallbackAmbientColor: Color,
    lightStyleOverride: StageBackdropStyle? = null,
    spec: AppThemeSpec = currentAppThemeSpec,
    stageBgOverride: StageBackgroundOverride = LocalStageBackgroundOverride.current,
    modifier: Modifier = Modifier,
) {
    val effectiveStyle = if (spec.isLight) {
        lightStyleOverride ?: if (spec.isFrosted) StageBackdropStyle.LIGHT_FROSTED else StageBackdropStyle.LIGHT_SOLID
    } else {
        darkStyle
    }
    val staticMode = stageBgOverride != StageBackgroundOverride.NONE
    val discreteAmbient = LocalStageAmbientTargetColor.current?.value ?: fallbackAmbientColor
    val targetKey = remember(effectiveStyle, discreteAmbient, staticMode) {
        if (staticMode) -1L else quantizeStageBackdropKey(effectiveStyle, discreteAmbient)
    }
    var currentTex by remember { mutableStateOf<ImageBitmap?>(null) }
    var previousTex by remember { mutableStateOf<ImageBitmap?>(null) }
    var currentKey by remember { mutableStateOf(-1L) }
    val fadeAnim = remember { Animatable(1f) }

    LaunchedEffect(targetKey, staticMode) {
        if (staticMode || targetKey == -1L) {
            if (previousTex != null) previousTex = null
            if (fadeAnim.value < 1f) fadeAnim.snapTo(1f)
            return@LaunchedEffect
        }
        if (targetKey == currentKey && currentTex != null) {
            if (previousTex != null) previousTex = null
            if (fadeAnim.value < 1f) fadeAnim.snapTo(1f)
            return@LaunchedEffect
        }
        val cached = stageBackdropTextureCache.get(targetKey)
        val nextTex = cached ?: withContext(Dispatchers.Default) {
            obtainBakedStageBackdropTexture(effectiveStyle, discreteAmbient, spec)
        }
        val old = currentTex
        if (old == null) {
            currentTex = nextTex
            currentKey = targetKey
            previousTex = null
            fadeAnim.snapTo(1f)
        } else {
            previousTex = old
            currentTex = nextTex
            currentKey = targetKey
            fadeAnim.snapTo(0f)
            fadeAnim.animateTo(1f, animationSpec = tween(durationMillis = 220, easing = CarMotion.EaseOut))
            previousTex = null
        }
    }

    Box(
        modifier = modifier.drawBehind {
            when (stageBgOverride) {
                StageBackgroundOverride.FIXED_DARK -> drawFixedDarkStageBackdrop()
                StageBackgroundOverride.FIXED_LIGHT -> drawFixedLightStageBackdrop()
                StageBackgroundOverride.NONE -> {
                    val cur = currentTex
                    if (cur == null) {
                        drawRect(stageBackdropFallbackColor(effectiveStyle, spec))
                    } else {
                        val dstSize = IntSize(
                            size.width.roundToInt().coerceAtLeast(1),
                            size.height.roundToInt().coerceAtLeast(1),
                        )
                        val prev = previousTex
                        val alpha = fadeAnim.value.coerceIn(0f, 1f)
                        if (prev != null && alpha < 0.999f) {
                            drawImage(
                                image = prev,
                                dstOffset = IntOffset.Zero,
                                dstSize = dstSize,
                                alpha = 1f,
                                filterQuality = FilterQuality.Low,
                            )
                        }
                        drawImage(
                            image = cur,
                            dstOffset = IntOffset.Zero,
                            dstSize = dstSize,
                            alpha = if (prev != null) alpha else 1f,
                            filterQuality = FilterQuality.Low,
                        )
                    }
                }
            }
        },
    )
}

/**
 * 整站底层 GPU 静态氛围画布（0 永动动画、0 实时全屏 Blur，车机 Mali-G76 低耗高帧）：
 * - 黑曜石暗夜：纯深底 + 右上极克制封面氛围光晕；
 * - 暗夜雾面磨砂：深石墨斜向丝绸底 + 双团柔和暗雾漫反射云 + 封面低饱和柔雾融合。
 */
/**
 * 内存换 CPU/GPU：低分静态氛围背景 HARDWARE 纹理缓存（256×160 ≈ 160KB/张，12 槽总显存 < 2MB）。
 * 径向柔和光晕属极低频平滑渐变，由 256×160 HARDWARE 纹理经 GPU 双线性滤波放大至 2560×1600 肉眼 100% 一致，
 * 彻底消除 4 遍 400 万像素实时 RadialGradient Fragment Shader 计算（GPU 耗时直降 90%+）！
 */
private const val BACKDROP_TEX_W = 256
private const val BACKDROP_TEX_H = 160

private val rootBackdropTextureCache: LruCache<Long, ImageBitmap> = LruCache<Long, ImageBitmap>(32).also { cache ->
    AppMemoryCacheRegistry.register(
        name = "root_backdrop_hw_textures",
        isImageCache = true,
        trimToFraction = { frac -> cache.trimToSize((cache.size() * frac).toInt().coerceAtLeast(6)) },
        clearAll = { cache.evictAll() },
    )
}

private fun quantizeBackdropColorKey(spec: AppThemeSpec, color: Color): Long {
    val argb = color.toArgb()
    val r = ((argb ushr 16) and 0xF8)
    val g = ((argb ushr 8) and 0xF8)
    val b = (argb and 0xF8)
    val modeBits = when {
        spec.isLight && spec.isFrosted -> 3L shl 32
        spec.isLight -> 2L shl 32
        spec.isFrosted -> 1L shl 32
        else -> 0L
    }
    return modeBits or ((r shl 16) or (g shl 8) or b).toLong()
}

private fun obtainBakedBackdropTexture(spec: AppThemeSpec, ambientColor: Color): ImageBitmap {
    val key = quantizeBackdropColorKey(spec, ambientColor)
    rootBackdropTextureCache.get(key)?.let { return it }

    val w = BACKDROP_TEX_W
    val h = BACKDROP_TEX_H
    val wf = w.toFloat()
    val hf = h.toFloat()
    val maxDim = maxOf(wf, hf)
    val softBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(softBmp)
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.DITHER_FLAG)

    if (spec.isLight && spec.isFrosted) {
        // 丝滑雾面磨砂 · 亮色：浅云雾丝绸画布 + 双团柔和淡云 + 极克制高明度封面柔光
        paint.shader = AndroidLinearGradient(
            0f, 0f, wf, hf,
            intArrayOf(spec.backdropTop.toArgb(), spec.backdropBase.toArgb(), spec.backdropBottom.toArgb()),
            floatArrayOf(0f, 0.55f, 1f),
            AndroidShader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, wf, hf, paint)

        paint.shader = AndroidRadialGradient(
            wf * 0.16f, hf * 0.16f, maxDim * 0.72f,
            intArrayOf(
                spec.backdropMistPrimary.copy(alpha = 0.52f).toArgb(),
                spec.backdropMistPrimary.copy(alpha = 0.14f).toArgb(),
                0x00000000,
            ),
            floatArrayOf(0f, 0.55f, 1f),
            AndroidShader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, wf, hf, paint)

        val pastelMist = lerp(ambientColor, Color.White, 0.86f)
        paint.shader = AndroidRadialGradient(
            wf * 0.76f, hf * 0.22f, maxDim * 0.82f,
            intArrayOf(
                pastelMist.copy(alpha = 0.26f).toArgb(),
                pastelMist.copy(alpha = 0.08f).toArgb(),
                0x00000000,
            ),
            floatArrayOf(0f, 0.52f, 1f),
            AndroidShader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, wf, hf, paint)
    } else if (spec.isLight) {
        // 经典纯色 · 亮色：纯净雪瓷白底板 + 极淡克制光晕，与白天高德地图纯白 100% 统一
        canvas.drawColor(spec.backdropBase.toArgb())
        val pastelMist = lerp(ambientColor, Color.White, 0.90f)
        paint.shader = AndroidRadialGradient(
            wf * 0.72f, hf * 0.22f, maxDim * 0.78f,
            intArrayOf(
                pastelMist.copy(alpha = 0.16f).toArgb(),
                pastelMist.copy(alpha = 0.04f).toArgb(),
                0x00000000,
            ),
            floatArrayOf(0f, 0.52f, 1f),
            AndroidShader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, wf, hf, paint)
    } else if (spec.isFrosted) {
        paint.shader = AndroidLinearGradient(
            0f, 0f, wf, hf,
            intArrayOf(spec.backdropTop.toArgb(), spec.backdropBase.toArgb(), spec.backdropBottom.toArgb()),
            floatArrayOf(0f, 0.5f, 1f),
            AndroidShader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, wf, hf, paint)

        paint.shader = AndroidRadialGradient(
            wf * 0.18f, hf * 0.14f, maxDim * 0.78f,
            intArrayOf(
                spec.backdropMistPrimary.copy(alpha = 0.42f).toArgb(),
                spec.backdropMistPrimary.copy(alpha = 0.14f).toArgb(),
                0x00000000,
            ),
            floatArrayOf(0f, 0.5f, 1f),
            AndroidShader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, wf, hf, paint)

        val mutedCoverMist = lerp(ambientColor, spec.backdropMistPrimary, 0.56f)
        paint.shader = AndroidRadialGradient(
            wf * 0.76f, hf * 0.18f, maxDim * 0.82f,
            intArrayOf(
                mutedCoverMist.copy(alpha = 0.28f).toArgb(),
                mutedCoverMist.copy(alpha = 0.08f).toArgb(),
                0x00000000,
            ),
            floatArrayOf(0f, 0.5f, 1f),
            AndroidShader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, wf, hf, paint)

        paint.shader = AndroidRadialGradient(
            wf * 0.82f, hf * 0.88f, maxDim * 0.68f,
            intArrayOf(
                spec.backdropMistSecondary.copy(alpha = 0.32f).toArgb(),
                0x00000000,
            ),
            floatArrayOf(0f, 1f),
            AndroidShader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, wf, hf, paint)
    } else {
        canvas.drawColor(spec.backdropBase.toArgb())
        paint.shader = AndroidRadialGradient(
            wf * 0.68f, hf * 0.16f, maxDim * 0.88f,
            intArrayOf(
                ambientColor.copy(alpha = 0.16f).toArgb(),
                ambientColor.copy(alpha = 0.04f).toArgb(),
                0x00000000,
            ),
            floatArrayOf(0f, 0.5f, 1f),
            AndroidShader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, wf, hf, paint)
    }

    val finalBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val hw = runCatching { softBmp.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
        if (hw != null) {
            softBmp.recycle()
            hw
        } else {
            softBmp
        }
    } else {
        softBmp
    }
    val img = finalBmp.asImageBitmap()
    rootBackdropTextureCache.put(key, img)
    return img
}

/**
 * 车机桌面模式可选的播放页/主画布背景覆盖：
 * - [NONE]：遵循原播放器全局外观与各皮肤自带专辑封面动态渐变/溶图背景；
 * - [FIXED_DARK]：车机桌面默认固定纯净深炭黑底色，与夜间高德地图无缝融接；
 * - [FIXED_LIGHT]：车机桌面固定纯净雪瓷白底色，与白天高德地图无缝融接。
 */
internal enum class StageBackgroundOverride {
    NONE,
    FIXED_DARK,
    FIXED_LIGHT,
}

internal val LocalStageBackgroundOverride = staticCompositionLocalOf { StageBackgroundOverride.NONE }

internal val DesktopFixedDarkColor = Color(0xFF0B0F17)
internal val DesktopFixedLightColor = Color(0xFFFFFFFF)

internal fun DrawScope.drawFixedDarkStageBackdrop() {
    // 纯一深炭黑实底（与顶部状态栏 Header、浮层顶栏、侧栏及夜间高德地图 100% 同色零色阶横线）
    drawRect(color = DesktopFixedDarkColor)
}

internal fun DrawScope.drawFixedLightStageBackdrop() {
    // 纯一雪瓷白实底（与顶部状态栏 Header、浮层顶栏、侧栏及白天高德地图 100% 同色零色阶横线）
    drawRect(color = DesktopFixedLightColor)
}

/**
 * 异步 GPU 双层淡入背景宿主（彻底消灭切歌 180ms 期间在主线程 drawBehind 里同步光栅化 15~20 张纹理的卡顿与 LRU 抖动）：
 * - 仅响应离散目标色变化，每次切歌最多在 Dispatchers.Default 后台烘焙 1 张 256×160 HARDWARE 纹理；
 * - 新纹理就绪后在单次 drawBehind 中以纯 GPU alpha 混合平滑交叉淡入（220ms），首帧 0 主线程光栅化阻塞。
 */
@Composable
internal fun CarAppRootBackdropLayer(
    spec: AppThemeSpec,
    targetAmbientColor: Color,
    isOccluded: Boolean,
    occludedTopVisibleHeightPx: Float = -1f,
    stageBackgroundOverride: StageBackgroundOverride = StageBackgroundOverride.NONE,
    modifier: Modifier = Modifier,
) {
    val staticMode = stageBackgroundOverride != StageBackgroundOverride.NONE || isOccluded
    val targetKey = remember(spec, targetAmbientColor, staticMode) {
        if (staticMode) -1L else quantizeBackdropColorKey(spec, targetAmbientColor)
    }
    var currentTex by remember { mutableStateOf<ImageBitmap?>(null) }
    var previousTex by remember { mutableStateOf<ImageBitmap?>(null) }
    var currentKey by remember { mutableStateOf(-1L) }
    val fadeAnim = remember { Animatable(1f) }

    LaunchedEffect(targetKey, staticMode) {
        if (staticMode || targetKey == -1L) {
            if (previousTex != null) previousTex = null
            if (fadeAnim.value < 1f) fadeAnim.snapTo(1f)
            return@LaunchedEffect
        }
        if (targetKey == currentKey && currentTex != null) {
            if (previousTex != null) previousTex = null
            if (fadeAnim.value < 1f) fadeAnim.snapTo(1f)
            return@LaunchedEffect
        }
        val cached = rootBackdropTextureCache.get(targetKey)
        val nextTex = cached ?: withContext(Dispatchers.Default) {
            obtainBakedBackdropTexture(spec, targetAmbientColor)
        }
        val old = currentTex
        if (old == null) {
            currentTex = nextTex
            currentKey = targetKey
            previousTex = null
            fadeAnim.snapTo(1f)
        } else {
            previousTex = old
            currentTex = nextTex
            currentKey = targetKey
            fadeAnim.snapTo(0f)
            fadeAnim.animateTo(1f, animationSpec = tween(durationMillis = 220, easing = CarMotion.EaseOut))
            previousTex = null
        }
    }

    Box(
        modifier = modifier.drawBehind {
            val clipBottom = occludedTopVisibleHeightPx
            val drawBackdropBody: DrawScope.() -> Unit = {
                when (stageBackgroundOverride) {
                    StageBackgroundOverride.FIXED_DARK -> drawFixedDarkStageBackdrop()
                    StageBackgroundOverride.FIXED_LIGHT -> drawFixedLightStageBackdrop()
                    StageBackgroundOverride.NONE -> {
                        if (isOccluded) {
                            drawRect(spec.backdropBase)
                        } else {
                            val dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
                            val cur = currentTex
                            val prev = previousTex
                            val alpha = fadeAnim.value.coerceIn(0f, 1f)
                            if (cur == null) {
                                drawRect(spec.backdropBase)
                            } else {
                                if (prev != null && alpha < 0.999f) {
                                    drawImage(
                                        image = prev,
                                        dstOffset = IntOffset.Zero,
                                        dstSize = dstSize,
                                        alpha = 1f,
                                        filterQuality = FilterQuality.Low,
                                    )
                                }
                                drawImage(
                                    image = cur,
                                    dstOffset = IntOffset.Zero,
                                    dstSize = dstSize,
                                    alpha = if (prev != null) alpha else 1f,
                                    filterQuality = FilterQuality.Low,
                                )
                            }
                        }
                    }
                }
            }
            if (!isOccluded && clipBottom >= 0f && clipBottom < size.height) {
                // 压屏窗 100% 实底落位覆盖下方区域时，保留原画布坐标与纹理采样，通过硬件 Scissor 仅绘制顶部露边，
                // 剔除下方 90%+ 不可见区域的 200 万像素纹理采样与填充
                clipRect(bottom = clipBottom) {
                    drawBackdropBody()
                }
            } else {
                drawBackdropBody()
            }
        },
    )
}

/**
 * 哑光雾面丝绸卡片微光层（drawWithCache 缓存 GPU Shader，列表滑屏 0 Brush 分配）。
 */
internal fun Modifier.frostedSatinSheen(
    spec: AppThemeSpec,
    topAlpha: Float = 0.055f,
): Modifier = if (!spec.isFrosted) {
    this
} else {
    drawWithCache {
        val brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = topAlpha),
                Color.White.copy(alpha = topAlpha * 0.25f),
                Color.Transparent,
            ),
            start = Offset.Zero,
            end = Offset(size.width * 0.75f, size.height),
        )
        onDrawBehind { drawRect(brush = brush) }
    }
}

/**
 * Emil Kowalski 设计工程色彩系统：
 * - 克制的中性石墨暗色层级（拒绝廉价蓝灰与盒中盒厚边框，规避纯 #000000 OLED 拖影）；
 * - 极细 1px 玻璃微光边缘传递清晰层次；
 * - 唯一语义主色（翡翠绿）与低饱和氛围顶光协同，让内容（封面、歌名、歌词）成为绝对主角。
 */
object CarColors {
    private var lightModeState by mutableStateOf(false)

    val isLightPalette: Boolean get() = lightModeState

    fun setLightPalette(light: Boolean) {
        if (lightModeState != light) {
            lightModeState = light
        }
    }

    val BgDeep: Color get() = if (lightModeState) Color(0xFFFCFDFE) else Color(0xFF090A0D)
    val BgAmbientIdle: Color get() = if (lightModeState) Color(0xFFECF7F0) else Color(0xFF122820)
    val BgRail: Color get() = if (lightModeState) Color(0xFAFFFFFF) else Color(0xE60F1116)
    val BgPanel: Color get() = if (lightModeState) Color(0xFAFFFFFF) else Color(0xEC12141B)
    val BgPanelElevated: Color get() = if (isLightPalette) Color(0xFFFFFFFF) else Color(0xFF171A23)
    val BgCard: Color get() = if (isLightPalette) Color(0xCCFFFFFF) else Color(0x0DFFFFFF)
    val BgCardSolid: Color get() = if (isLightPalette) Color(0xFFFFFFFF) else Color(0xFF181B24)
    val BgCardSelected: Color get() = if (isLightPalette) Color(0x1E12B854) else Color(0x1F1ED760)
    val GlassFill: Color get() = if (isLightPalette) Color(0x0E0F172A) else Color(0x0FFFFFFF)
    val GlassFillStrong: Color get() = if (isLightPalette) Color(0x180F172A) else Color(0x1AFFFFFF)
    val HairlineTop: Color get() = if (isLightPalette) Color(0x1C0F172A) else Color(0x1EFFFFFF)
    val BorderSubtle: Color get() = if (isLightPalette) Color(0x160F172A) else Color(0x14FFFFFF)
    val DividerFaint: Color get() = if (isLightPalette) Color(0x0E0F172A) else Color(0x0BFFFFFF)

    val AccentGreen: Color get() = if (isLightPalette) Color(0xFF0A8F3D) else Color(0xFF1ED760)
    val AccentGreenBright: Color get() = if (isLightPalette) Color(0xFF0D9F45) else Color(0xFF4ADE80)
    val AccentGreenSoft: Color get() = if (isLightPalette) Color(0x1C0A8F3D) else Color(0x221ED760)
    val AccentSky: Color get() = if (isLightPalette) Color(0xFF0369A1) else Color(0xFF38BDF8)
    val AccentSkyText: Color get() = if (isLightPalette) Color(0xFF0369A1) else Color(0xFF7DD3FC)
    val AccentViolet: Color get() = if (isLightPalette) Color(0xFF7C3AED) else Color(0xFFA78BFA)
    val AccentRose: Color get() = if (isLightPalette) Color(0xFFE11D48) else Color(0xFFFB7185)
    val VipGold: Color get() = if (isLightPalette) Color(0xFFB4690E) else Color(0xFFF59E0B)

    val TextPrimary: Color get() = if (isLightPalette) Color(0xFF111827) else Color(0xFFFAFAFA)
    val TextSecondary: Color get() = if (isLightPalette) Color(0xFF4B5563) else Color(0xFFA1A1AA)
    val TextMuted: Color get() = if (isLightPalette) Color(0xFF6B7280) else Color(0xFF71717A)

    val StatusPass: Color get() = if (isLightPalette) Color(0xFF16A34A) else Color(0xFF22C55E)
    val StatusWarn: Color get() = if (isLightPalette) Color(0xFFD97706) else Color(0xFFF59E0B)
    val StatusFail: Color get() = if (isLightPalette) Color(0xFFDC2626) else Color(0xFFEF4444)
}

/**
 * Emil Kowalski 动效曲线规范：
 * - 强 ease-out: cubic-bezier(0.23, 1, 0.32, 1)（绝不对 UI 使用 ease-in）
 * - 退场快于进场（Enter 200ms / Exit 140ms）
 * - 按压缩放 0.97、160ms ease-out；入场永不从 scale(0) 开始（从 0.96 起步）
 */
object CarMotion {
    val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    val EaseInOut = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)
    val EaseDrawer = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

    fun <T> pressTween() = tween<T>(durationMillis = 150, easing = EaseOut)
    fun <T> enterTween(ms: Int = 200) = tween<T>(durationMillis = ms, easing = EaseOut)
    fun <T> exitTween(ms: Int = 140) = tween<T>(durationMillis = ms, easing = EaseOut)

    fun <T> snappySpring() = spring<T>(
        dampingRatio = 0.95f,
        stiffness = 720f,
    )

    fun <T> tactileBounceSpring() = spring<T>(
        dampingRatio = 0.76f,
        stiffness = 540f,
    )

    fun <T> fluidSpring() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 400f,
    )
}

/** 光学字距 + 等宽数字排版令牌（随亮暗色板实时联动）。 */
object CarType {
    val DisplayTitle: TextStyle
        get() = TextStyle(
            color = CarColors.TextPrimary,
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.4).sp,
        )
    val SectionTitle: TextStyle
        get() = TextStyle(
            color = CarColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.25).sp,
        )
    val Overline: TextStyle
        get() = TextStyle(
            color = CarColors.TextMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.2.sp,
        )
    val TabularSmall: TextStyle
        get() = TextStyle(
            color = CarColors.TextMuted,
            fontSize = 11.5.sp,
            fontFeatureSettings = "tnum",
        )
}

private val CarDarkColorScheme = darkColorScheme(
    primary = Color(0xFF1ED760),
    onPrimary = Color(0xFF042211),
    secondary = Color(0xFF38BDF8),
    background = Color(0xFF090A0D),
    onBackground = Color(0xFFFAFAFA),
    surface = Color(0xFF171A23),
    onSurface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFF181B24),
    onSurfaceVariant = Color(0xFFA1A1AA),
    outline = Color(0x14FFFFFF),
    error = Color(0xFFEF4444),
)

private val CarLightColorScheme = lightColorScheme(
    primary = Color(0xFF12B854),
    onPrimary = Color.White,
    secondary = Color(0xFF0284C7),
    background = Color(0xFFF3F5F9),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFEEF1F7),
    onSurfaceVariant = Color(0xFF4B5563),
    outline = Color(0x180F172A),
    error = Color(0xFFDC2626),
)

/**
 * 全站压屏窗下拉关闭物理阈值统一配置（覆盖桌面卡片压屏窗、全站叠加压屏窗与独立播放器压屏窗）：
 * - 默认提高至 35% 屏高并大幅收紧快速甩手（fling）最小距离与速度门槛，解决日常滑动极易误触发关闭的痛点；
 * - 支持用户在设置中自由调节 20% ~ 55%（步进 5%），通过 [LocalSheetDismissThresholdPct] 零延迟实时同步生效。
 */
object SheetPullDismissConfig {
    const val PREF_KEY = "sheet_pull_dismiss_threshold_pct"
    const val MIN_PCT = 20
    const val MAX_PCT = 55
    const val DEFAULT_PCT = 35
    const val STEP_PCT = 5

    fun clampPct(pct: Int): Int = pct.coerceIn(MIN_PCT, MAX_PCT)

    fun distanceThresholdPx(viewportHeightPx: Float, density: Density, pct: Int): Float {
        val p = clampPct(pct)
        val minDp = (p * 4.2f).coerceIn(104f, 240f).dp
        val minPx = with(density) { minDp.toPx() }
        val ratioPx = viewportHeightPx.coerceAtLeast(0f) * (p / 100f)
        return maxOf(minPx, ratioPx)
    }

    fun flingMinDistancePx(viewportHeightPx: Float, density: Density, pct: Int): Float {
        val p = clampPct(pct)
        val floorDp = (p * 2.3f).coerceIn(56f, 152f).dp
        val floorPx = with(density) { floorDp.toPx() }
        return maxOf(floorPx, distanceThresholdPx(viewportHeightPx, density, p) * 0.48f)
    }

    fun flingVelocityThresholdPx(density: Density, pct: Int): Float {
        val p = clampPct(pct)
        val velDpPerSec = 1120f + (p - MIN_PCT) * 26f
        return with(density) { velDpPerSec.dp.toPx() }
    }

    fun shouldDismiss(
        offsetPx: Float,
        velocityYPxPerSec: Float,
        viewportHeightPx: Float,
        density: Density,
        pct: Int,
    ): Boolean {
        val distThreshold = distanceThresholdPx(viewportHeightPx, density, pct)
        if (offsetPx >= distThreshold) return true
        val flingVel = flingVelocityThresholdPx(density, pct)
        val flingMinDist = flingMinDistancePx(viewportHeightPx, density, pct)
        return velocityYPxPerSec >= flingVel && offsetPx >= flingMinDist
    }

    fun levelLabel(pct: Int): String = when {
        pct <= 25 -> "轻巧灵敏"
        pct <= 40 -> "稳重防误触"
        else -> "长距防误触"
    }
}

val LocalSheetDismissThresholdPct = compositionLocalOf { SheetPullDismissConfig.DEFAULT_PCT }

@Composable
fun CarMusicTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (CarColors.isLightPalette) CarLightColorScheme else CarDarkColorScheme,
        content = content,
    )
}
