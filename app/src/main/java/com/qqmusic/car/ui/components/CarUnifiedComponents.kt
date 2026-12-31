package com.qqmusic.car.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.ui.CarColors
import com.qqmusic.car.ui.currentAppThemeSpec
import com.qqmusic.car.ui.tactileClickable

/**
 * 全站统一的「播放视觉活跃门控」CompositionLocal：
 * - 由根部结合宿主 Lifecycle（ON_START/ON_RESUME）与遮挡/挂起态实时提供；
 * - 任意进度条、频谱或高频视觉订阅在为 false 时立即冻结，彻底消除后台或屏外无意义重组。
 */
internal val LocalPlaybackVisualActive = compositionLocalOf { true }

/**
 * 全站唯一音质微标配色映射与视觉组件：
 * 收敛原分散于歌曲列表、主页单曲架、专辑弹窗与歌手弹窗的 4 处重复实现，统一圆角、字重与色相。
 */
internal fun qualityBadgeAccentColor(badge: String): Color = when (badge) {
    "母带" -> CarColors.VipGold
    "Hi-Res" -> Color(0xFFF59E0B)
    "杜比", "全景" -> CarColors.AccentSky
    "臻品" -> CarColors.AccentViolet
    else -> CarColors.AccentGreen
}

private val QualityBadgeShapeSolid = RoundedCornerShape(4.dp)
private val QualityBadgeShapeOutlined = RoundedCornerShape(5.dp)

@Composable
internal fun SongQualityBadge(
    badge: String,
    modifier: Modifier = Modifier,
    outlined: Boolean = false,
    fontSize: TextUnit = 9.sp,
) {
    val badgeColor = qualityBadgeAccentColor(badge)
    val shape = if (outlined) QualityBadgeShapeOutlined else QualityBadgeShapeSolid
    Box(
        modifier = modifier
            .background(badgeColor.copy(alpha = 0.14f), shape)
            .then(
                if (outlined) {
                    Modifier.border(0.75.dp, badgeColor.copy(alpha = 0.50f), shape)
                } else {
                    Modifier
                }
            )
            .padding(
                horizontal = if (outlined) 5.dp else 4.dp,
                vertical = if (outlined) 1.5.dp else 1.dp,
            ),
    ) {
        Text(
            text = badge,
            color = badgeColor,
            fontSize = fontSize,
            fontWeight = if (outlined) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
internal fun SongVipBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(CarColors.VipGold.copy(alpha = 0.15f), QualityBadgeShapeSolid)
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        Text(
            text = "VIP",
            color = CarColors.VipGold,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/**
 * 全站统一开关行组件：
 * - 整行可点击（增大车机盲操热区，防止仅能精准点中 48dp Switch 滑块）；
 * - 统一亮暗模式下的 Switch 轨道/滑块对比度配色与文案排版。
 */
@Composable
internal fun CarSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    icon: ImageVector? = null,
    iconColor: Color = CarColors.AccentGreen,
    horizontalPadding: Dp = 16.dp,
    verticalPadding: Dp = 10.dp,
    titleFontSize: TextUnit = 14.5.sp,
    titleFontWeight: FontWeight = FontWeight.Medium,
    subtitleMaxLines: Int = 2,
) {
    val spec = currentAppThemeSpec
    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = if (spec.isLight) Color(0xFF2563EB) else CarColors.AccentGreen,
        uncheckedThumbColor = CarColors.TextSecondary,
        uncheckedTrackColor = spec.glassFillStrong,
        uncheckedBorderColor = spec.borderSubtle,
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.992f, haptic = true) { onCheckedChange(!checked) }
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(19.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = CarColors.TextPrimary,
                fontSize = titleFontSize,
                fontWeight = titleFontWeight,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = CarColors.TextMuted,
                    fontSize = 11.5.sp,
                    maxLines = subtitleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = switchColors,
        )
    }
}

/**
 * 零布局变形的垂直嵌套滚动透传修饰符：
 * - 用于空态、加载态、提示页及非滚动头部区域；不改变测量约束（保持居中排版），
 *   但将手指垂直下拉与甩手 fling 原封不动经标准 NestedScroll 冒泡给外层压屏窗，
 *   实现内容区任意空白位置 1:1 跟手下拉返回。
 */
@Composable
internal fun Modifier.passthroughVerticalNestedScroll(): Modifier {
    val state = rememberScrollableState { 0f }
    return this.scrollable(state = state, orientation = Orientation.Vertical)
}

@Composable
internal fun CarCenteredLoading(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .passthroughVerticalNestedScroll(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = CarColors.AccentGreen)
            Spacer(Modifier.height(12.dp))
            Text(text, color = CarColors.TextSecondary, fontSize = 14.sp)
        }
    }
}

@Composable
internal fun CarCenteredMessage(text: String, isError: Boolean = false) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .passthroughVerticalNestedScroll(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (isError) CarColors.StatusWarn else CarColors.TextMuted,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(24.dp),
        )
    }
}
