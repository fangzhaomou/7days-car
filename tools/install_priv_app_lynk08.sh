#!/usr/bin/env bash
set -euo pipefail

# 23 款领克 08（Android 11 / Flyme Auto）车机桌面特权挂载辅助脚本（实验性）
# 用途：将正式签名的 QQ音乐 APK 占位挂载至 /system/priv-app/QqMusicCar/ 并写入 privapp-permissions 白名单，
#       以授予 Android 11 ActivityView 嵌入原车地图所需的 ACTIVITY_EMBEDDING / INJECT_EVENTS / INTERNAL_SYSTEM_WINDOW 权限。
# 兼容性：底包挂载一次后，后续使用相同 Release 签名的 QQPATCH1 增量更新装入 /data/app 时会自动继承全部特权权限。
#
# 用法：
#   1) 仅只读体检车机是否支持 remount：
#      ./tools/install_priv_app_lynk08.sh --check
#   2) 挂载特权底包（需先执行 adb connect 车机IP:5555 或 USB ADB）：
#      ./tools/install_priv_app_lynk08.sh path/to/qqmusic-release.apk
#   3) 一键安全移除特权挂载并还原默认桌面：
#      ./tools/install_priv_app_lynk08.sh --uninstall

PRIV_DIR="/system/priv-app/QqMusicCar"
PRIV_APK="${PRIV_DIR}/QqMusicCar.apk"
PERM_XML="/system/etc/permissions/privapp-permissions-com.qqmusic.car.xml"

if [[ "${1:-}" == "--check" ]]; then
  echo "==> [只读核验] 检查 ADB 身份、SELinux、dm-verity 与挂载状态..."
  adb shell 'echo "USER=$(am get-current-user) ID=$(id) SE=$(getenforce 2>/dev/null) VERITY=$(getprop ro.boot.veritymode) VBMETA=$(getprop ro.boot.vbmeta.device_state) MAGISK=$(which magisk 2>/dev/null || echo none)"; mount | grep -E " / | /system| /product|overlay"'
  exit 0
fi

if [[ "${1:-}" == "--uninstall" ]]; then
  echo "==> 正在还原 Flyme 原生桌面并移除特权挂载..."
  adb root || true
  adb remount
  CUR_USER="$(adb shell am get-current-user | tr -d '\r\n')"
  adb shell "cmd package set-home-activity --user ${CUR_USER:-11} com.flyme.auto.launcher/com.flyme.auto.launcher.main.LauncherActivity || true"
  adb shell "rm -rf '${PRIV_DIR}' '${PERM_XML}'"
  echo "✅ 已清理 ${PRIV_DIR} 与 ${PERM_XML}，请重启车机完成生效。"
  exit 0
fi

APK_PATH="${1:-}"
if [[ -z "${APK_PATH}" || ! -f "${APK_PATH}" ]]; then
  echo "用法："
  echo "  $0 --check                         # 只读检查车机挂载与 Root 形态"
  echo "  $0 <path/to/qqmusic-release.apk>   # 挂载为 /system/priv-app 特权应用"
  echo "  $0 --uninstall                     # 还原默认桌面并卸载特权挂载"
  exit 1
fi

echo "==> 1/4 切换 ADB root 并重新挂载 /system 为可写..."
adb root
adb remount

echo "==> 2/4 推送 APK 至 ${PRIV_APK}..."
adb shell "mkdir -p '${PRIV_DIR}' && chmod 755 '${PRIV_DIR}'"
adb push "${APK_PATH}" "${PRIV_APK}"
adb shell "chmod 644 '${PRIV_APK}'"

echo "==> 3/4 写入特权权限白名单 ${PERM_XML}..."
TMP_XML="$(mktemp)"
cat > "${TMP_XML}" <<'XML'
<?xml version="1.0" encoding="utf-8"?>
<permissions>
    <privapp-permissions package="com.qqmusic.car">
        <permission name="android.permission.ACTIVITY_EMBEDDING" />
        <permission name="android.permission.INJECT_EVENTS" />
        <permission name="android.permission.INTERNAL_SYSTEM_WINDOW" />
        <permission name="android.permission.MANAGE_ACTIVITY_STACKS" />
        <permission name="android.permission.START_TASKS_FROM_RECENTS" />
        <permission name="android.permission.REAL_GET_TASKS" />
    </privapp-permissions>
</permissions>
XML
adb push "${TMP_XML}" "${PERM_XML}"
rm -f "${TMP_XML}"
adb shell "chmod 644 '${PERM_XML}'"

echo "==> 4/4 完成写入，核验落盘文件："
adb shell "ls -la '${PRIV_APK}' '${PERM_XML}'"
echo ""
echo "✅ 特权底包已部署完成。请重启车机（adb reboot），重启后在 QQ音乐「设置 → 车机桌面（实验性）」中点击「一键探测车机环境」确认 ACTIVITY_EMBEDDING / INJECT_EVENTS 已全部亮绿。"
