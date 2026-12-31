package com.qqmusic.car.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private data class CarAppPermissionItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val iconTint: Color,
    val runtimePermissions: List<String> = emptyList(),
    val isSpecialInstallSource: Boolean = false,
)

private fun buildApplicablePermissionItems(): List<CarAppPermissionItem> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(
            CarAppPermissionItem(
                id = "notifications",
                title = "通知权限",
                subtitle = "用于后台媒体播控常驻通知与版本下载进度提醒",
                icon = Icons.Rounded.Notifications,
                iconTint = Color(0xFF3B82F6),
                runtimePermissions = listOf(Manifest.permission.POST_NOTIFICATIONS),
            ),
        )
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        add(
            CarAppPermissionItem(
                id = "bluetooth",
                title = "蓝牙与附近设备",
                subtitle = "用于内嵌无线 CarPlay iAP2 蓝牙握手与车载蓝牙状态检测",
                icon = Icons.Rounded.Bluetooth,
                iconTint = Color(0xFF6366F1),
                runtimePermissions = listOf(
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN,
                ),
            ),
        )
    }
    add(
        CarAppPermissionItem(
            id = "mic",
            title = "麦克风权限",
            subtitle = "用于无线 CarPlay 车内通话与 Siri 语音上行",
            icon = Icons.Rounded.Mic,
            iconTint = Color(0xFFF59E0B),
            runtimePermissions = listOf(Manifest.permission.RECORD_AUDIO),
        ),
    )
    add(
        CarAppPermissionItem(
            id = "install_unknown",
            title = "允许安装应用",
            subtitle = "用于应用内一键下载并覆盖安装新版车机 APK",
            icon = Icons.Rounded.SystemUpdate,
            iconTint = Color(0xFF0EA5E9),
            isSpecialInstallSource = true,
        ),
    )
}

private fun isPermissionItemGranted(context: Context, item: CarAppPermissionItem): Boolean {
    if (item.isSpecialInstallSource) {
        return runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    }
    if (item.runtimePermissions.isEmpty()) return true
    return item.runtimePermissions.all { perm ->
        context.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
    }
}

private fun openAppSystemSettings(context: Context): Boolean = runCatching {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    true
}.getOrDefault(false)

private fun openInstallUnknownAppsSettings(context: Context): Boolean = runCatching {
    val intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    true
}.getOrElse { openAppSystemSettings(context) }

/**
 * 设置页「应用权限管理中心」：
 * - 统一展示通知、蓝牙、麦克风及应用内安装权限的实时授权状态；
 * - 支持「一键申请全部缺失权限」、单项授权与「打开系统权限页」兜底。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppPermissionsSettingsCardBody(
    compact: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val spec = currentAppThemeSpec
    val accentBlue = if (spec.isLight) Color(0xFF2563EB) else Color(0xFF60A5FA)
    val items = remember { buildApplicablePermissionItems() }

    var refreshEpoch by remember { mutableIntStateOf(0) }
    var feedback by remember { mutableStateOf("") }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshEpoch++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        refreshEpoch++
        val deniedCount = result.values.count { !it }
        feedback = when {
            result.isEmpty() -> "未收到系统授权返回，可点击「系统权限页」手动开启"
            deniedCount == 0 -> "所选权限已全部授予并即时生效"
            else -> "仍有 $deniedCount 项权限未授予；如系统不再弹窗，请点击「系统权限页」手动开启"
        }
    }

    val grantedMap = remember(refreshEpoch) {
        items.associate { it.id to isPermissionItemGranted(context, it) }
    }
    val missingRuntimePerms = remember(refreshEpoch) {
        items
            .filter { !it.isSpecialInstallSource && grantedMap[it.id] != true }
            .flatMap { it.runtimePermissions }
            .distinct()
    }
    val grantedCount = grantedMap.values.count { it }
    val innerPad = if (compact) 12.dp else 16.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(innerPad),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(accentBlue.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = accentBlue,
                        modifier = Modifier.size(17.dp),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "权限就绪 $grantedCount / ${items.size}",
                        color = CarColors.TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (missingRuntimePerms.isEmpty()) {
                            "核心运行时权限已齐全，CarPlay 与媒体功能可直接使用"
                        } else {
                            "按需主动授权，绝不在启动或行车时强行弹窗打断"
                        },
                        color = CarColors.TextMuted,
                        fontSize = 11.sp,
                    )
                }
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (missingRuntimePerms.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CarColors.AccentGreen.copy(alpha = 0.18f),
                    border = BorderStroke(0.85.dp, CarColors.AccentGreen.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .height(34.dp)
                        .tactileClickable(pressedScale = 0.95f, haptic = true) {
                            permLauncher.launch(missingRuntimePerms.toTypedArray())
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = CarColors.AccentGreen,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "一键申请缺失权限",
                            color = if (spec.isLight) Color(0xFF047857) else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = spec.glassFill,
                border = BorderStroke(0.85.dp, spec.borderSubtle),
                modifier = Modifier
                    .height(34.dp)
                    .tactileClickable(pressedScale = 0.95f, haptic = true) {
                        if (!openAppSystemSettings(context)) {
                            feedback = "当前系统不支持直接跳转应用权限页，请在系统设置中手动授权"
                        }
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = CarColors.TextSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "系统权限页",
                        color = CarColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(spec.glassFill)
                .border(0.75.dp, spec.borderSubtle, RoundedCornerShape(12.dp)),
        ) {
            items.forEachIndexed { idx, item ->
                val granted = grantedMap[item.id] == true
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(item.iconTint.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = item.iconTint,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.5.dp),
                    ) {
                        Text(
                            text = item.title,
                            color = CarColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = item.subtitle,
                            color = CarColors.TextMuted,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (granted) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(CarColors.AccentGreen.copy(alpha = 0.14f))
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(CarColors.AccentGreen),
                            )
                            Text(
                                text = "已授权",
                                color = if (spec.isLight) Color(0xFF047857) else CarColors.AccentGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = accentBlue.copy(alpha = if (spec.isLight) 0.12f else 0.22f),
                            border = BorderStroke(0.75.dp, accentBlue.copy(alpha = 0.45f)),
                            modifier = Modifier.tactileClickable(pressedScale = 0.94f, haptic = true) {
                                if (item.isSpecialInstallSource) {
                                    openInstallUnknownAppsSettings(context)
                                } else {
                                    permLauncher.launch(item.runtimePermissions.toTypedArray())
                                }
                            },
                        ) {
                            Text(
                                text = "去授权",
                                color = accentBlue,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
                if (idx < items.lastIndex) {
                    HorizontalDivider(
                        color = spec.dividerFaint,
                        thickness = 0.65.dp,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
        }

        if (feedback.isNotBlank()) {
            Text(
                text = feedback,
                color = CarColors.TextSecondary,
                fontSize = 11.5.sp,
            )
        }
    }
}
