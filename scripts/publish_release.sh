#!/usr/bin/env bash
set -euo pipefail

# 七天（com.qqmusic.car）一键发版脚本 -> Cloudflare Workers + R2（读写分离版）
# - 写通道：Bearer 鉴权上传至 ${QITIAN_UPDATE_UPLOAD_BASE_URL}/qitian/...
# - 读通道：清单下载地址指向 ${QITIAN_UPDATE_DOWNLOAD_BASE_URL}/qitian/...
# - 增量补丁：自动调用 tools/build_patch.sh 对本地缓存的历史正式包生成 + 逐字节自检 QQPATCH1 补丁
# - 凭据与域名仅存于 ~/.config/qitian/updates.env（chmod 600），严禁入库。

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="${QITIAN_UPDATE_ENV_FILE:-$HOME/.config/qitian/updates.env}"
HISTORY_DIR="${QITIAN_RELEASE_CACHE_DIR:-$HOME/.cache/qitian-releases}"

if [[ -f "$ENV_FILE" ]]; then
  # shellcheck disable=SC1090
  source "$ENV_FILE"
fi

UPLOAD_BASE_URL="${QITIAN_UPDATE_UPLOAD_BASE_URL:-}"
UPLOAD_BASE_URL="${UPLOAD_BASE_URL%/}"
DOWNLOAD_BASE_URL="${QITIAN_UPDATE_DOWNLOAD_BASE_URL:-}"
DOWNLOAD_BASE_URL="${DOWNLOAD_BASE_URL%/}"
UPLOAD_TOKEN="${QITIAN_UPDATE_UPLOAD_TOKEN:-}"
PROJECT_PREFIX="${QITIAN_UPDATE_PROJECT_PREFIX:-qitian}"

NOTES=""
NOTES_FILE=""
FORCE_UPDATE="false"
SKIP_BUILD="false"
ENABLE_PATCHES="true"
MAX_PATCHES="3"
APK_PATH="$ROOT_DIR/app/build/outputs/apk/release/app-release.apk"

usage() {
  cat <<'EOF'
Usage: ./scripts/publish_release.sh [options]

Options:
  --notes "<text>"       更新说明文案（展示在车机升级弹窗中）
  --notes-file <path>    从文件读取更新说明文案
  --force                标记为强制更新（force=true）
  --skip-build           跳过 Gradle 单测与打包，直接使用已有 Release APK
  --apk <path>           指定 Release APK 路径（默认 app/build/outputs/apk/release/app-release.apk）
  --max-patches <int>    为最近 N 个缓存版本生成 QQPATCH1 增量补丁（默认 3）
  --no-patch             本次发布不生成增量补丁
  -h, --help             显示帮助信息
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --notes)
      NOTES="$2"
      shift 2
      ;;
    --notes-file)
      NOTES_FILE="$2"
      shift 2
      ;;
    --force)
      FORCE_UPDATE="true"
      shift
      ;;
    --skip-build)
      SKIP_BUILD="true"
      shift
      ;;
    --apk)
      APK_PATH="$2"
      shift 2
      ;;
    --max-patches)
      MAX_PATCHES="$2"
      shift 2
      ;;
    --no-patch)
      ENABLE_PATCHES="false"
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

if [[ -z "$UPLOAD_BASE_URL" || -z "$DOWNLOAD_BASE_URL" || -z "$UPLOAD_TOKEN" ]]; then
  echo "Error: Please set QITIAN_UPDATE_UPLOAD_BASE_URL, QITIAN_UPDATE_DOWNLOAD_BASE_URL and QITIAN_UPDATE_UPLOAD_TOKEN in $ENV_FILE or environment." >&2
  exit 1
fi

if [[ -n "$NOTES_FILE" ]]; then
  NOTES="$(cat "$NOTES_FILE")"
fi

if [[ -n "${QITIAN_JAVA_HOME:-}" ]]; then
  export JAVA_HOME="$QITIAN_JAVA_HOME"
elif [[ -d "/Applications/Android Studio.app/Contents/jbr/Contents/Home" ]]; then
  export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
fi

run_gradle() {
  if [[ -x "$ROOT_DIR/gradlew" ]]; then
    (cd "$ROOT_DIR" && ./gradlew "$@")
  elif command -v gradle >/dev/null 2>&1; then
    (cd "$ROOT_DIR" && gradle "$@")
  else
    local cached_gradle
    cached_gradle="$(ls -d "$HOME"/.gradle/wrapper/dists/gradle-8.11.1-bin/*/gradle-8.11.1/bin/gradle 2>/dev/null | head -n1 || true)"
    if [[ -n "$cached_gradle" && -x "$cached_gradle" ]]; then
      (cd "$ROOT_DIR" && "$cached_gradle" "$@")
    else
      echo "Error: Neither ./gradlew nor gradle command was found." >&2
      exit 1
    fi
  fi
}

if [[ "$SKIP_BUILD" != "true" ]]; then
  echo "==> Running unit tests and assembling release APK..."
  run_gradle :app:testDebugUnitTest :app:assembleRelease --no-daemon
fi

if [[ ! -f "$APK_PATH" ]]; then
  echo "Error: APK not found at $APK_PATH" >&2
  exit 1
fi

# 严格校验 APK 已使用正式 Release 签名（拒绝 Android Debug 签名）
CERT_INFO="$(LC_ALL=C "${JAVA_HOME:+$JAVA_HOME/bin/}keytool" -printcert -jarfile "$APK_PATH" 2>&1 || true)"
if echo "$CERT_INFO" | grep -q "CN=Android Debug"; then
  echo "Error: APK is signed with Android Debug keystore! Check keystore.properties." >&2
  exit 1
fi
SIGNER_OWNER="$(echo "$CERT_INFO" | grep -m1 'Owner:' || true)"
echo "==> Verified release signature: ${SIGNER_OWNER:-OK}"

VERSION_CODE="$(sed -nE 's/^[[:space:]]*versionCode[[:space:]]*=.*[^0-9]([0-9]+)[[:space:]]*$/\1/p' "$ROOT_DIR/app/build.gradle.kts" | head -n1)"
VERSION_NAME="$(sed -nE 's/^[[:space:]]*versionName[[:space:]]*=.*"([^"]+)"[[:space:]]*$/\1/p' "$ROOT_DIR/app/build.gradle.kts" | head -n1)"

if [[ -z "$VERSION_CODE" || -z "$VERSION_NAME" ]]; then
  echo "Error: Failed to parse versionCode/versionName from app/build.gradle.kts" >&2
  exit 1
fi

if [[ -z "$NOTES" ]]; then
  NOTES="七天 v${VERSION_NAME} 体验优化与稳定性修复。"
fi

SAFE_VER="${VERSION_NAME#v}"
APK_FILENAME="qitian-v${SAFE_VER}-arm64.apk"
SIZE_BYTES="$(stat -f%z "$APK_PATH" 2>/dev/null || stat -c%s "$APK_PATH")"
SHA256="$(shasum -a 256 "$APK_PATH" | awk '{print $1}')"
PUBLISHED_AT="$(date +"%Y-%m-%d")"
DOWNLOAD_URL="${DOWNLOAD_BASE_URL}/${PROJECT_PREFIX}/${APK_FILENAME}"

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

mkdir -p "$HISTORY_DIR"
PATCHES_JSON="$TMP_DIR/patches.json"
printf '[]\n' > "$PATCHES_JSON"

if [[ "$ENABLE_PATCHES" == "true" && -x "$ROOT_DIR/tools/build_patch.sh" && "$MAX_PATCHES" -gt 0 ]]; then
  echo "==> Generating QQPATCH1 incremental patches from cached releases ($HISTORY_DIR)..."
  python3 - "$ROOT_DIR/tools/build_patch.sh" "$HISTORY_DIR" "$APK_PATH" \
    "$VERSION_CODE" "$SAFE_VER" "$SIZE_BYTES" "$DOWNLOAD_BASE_URL" "$PROJECT_PREFIX" "$MAX_PATCHES" "$TMP_DIR" "$PATCHES_JSON" <<'PY'
import glob, hashlib, json, os, subprocess, sys

(
    build_patch_sh, hist_dir, new_apk,
    new_code_s, new_ver, new_size_s,
    dl_base, prefix, max_p_s, tmp_dir, out_json,
) = sys.argv[1:]
new_code = int(new_code_s)
new_size = int(new_size_s)
max_p = int(max_p_s)

candidates = []
for meta_path in glob.glob(os.path.join(hist_dir, "*.meta.json")):
    try:
        meta = json.load(open(meta_path, encoding="utf-8"))
        fc = int(meta["versionCode"])
        old_apk = os.path.join(hist_dir, meta["apkFile"])
        if fc < new_code and os.path.isfile(old_apk):
            candidates.append((fc, meta, old_apk))
    except Exception:
        continue

candidates.sort(key=lambda x: x[0], reverse=True)
patches = []
for fc, meta, old_apk in candidates[:max_p]:
    from_ver = str(meta.get("versionName", f"code{fc}")).lstrip("v")
    old_sha = hashlib.sha256(open(old_apk, "rb").read()).hexdigest()
    patch_name = f"qitian-v{from_ver}-to-v{new_ver}.qqpatch"
    patch_path = os.path.join(tmp_dir, patch_name)
    res = subprocess.run([build_patch_sh, old_apk, new_apk, patch_path], capture_output=True, text=True)
    if res.returncode != 0:
        print(f"    [skip] code {fc} -> {new_code}: {res.stderr.strip()}")
        continue
    patch_size = os.path.getsize(patch_path)
    if patch_size >= new_size * 0.75:
        print(f"    [skip] {patch_name} too large ({patch_size} >= 75% of {new_size})")
        os.remove(patch_path)
        continue
    patch_sha = hashlib.sha256(open(patch_path, "rb").read()).hexdigest()
    saved_pct = (1.0 - patch_size / float(new_size)) * 100.0 if new_size > 0 else 0.0
    print(f"    [ok]   {patch_name}: {patch_size} bytes (saved {saved_pct:.1f}%)")
    patches.append({
        "fromVersionCode": fc,
        "fromVersionName": from_ver,
        "fromSha256": old_sha,
        "algorithm": "qqpatch1",
        "patchFilename": patch_name,
        "patchUrl": f"{dl_base}/{prefix}/{patch_name}",
        "patchSha256": patch_sha,
        "patchSize": patch_size,
        "patchSizeBytes": patch_size,
    })

with open(out_json, "w", encoding="utf-8") as f:
    json.dump(patches, f, ensure_ascii=False, indent=2)
PY
fi

# 生成 SHA256SUMS（含全量 APK 与全部增量补丁）
{
  printf '%s  %s\n' "$SHA256" "$APK_FILENAME"
  python3 - "$PATCHES_JSON" <<'PY'
import json, sys
for p in json.load(open(sys.argv[1], encoding="utf-8")):
    print(f"{p['patchSha256']}  {p['patchFilename']}")
PY
} > "$TMP_DIR/SHA256SUMS"

# 生成 latest.json（与 AppUpdater.kt 完全兼容）
python3 - "$TMP_DIR/latest.json" \
  "$VERSION_CODE" "$SAFE_VER" "$DOWNLOAD_URL" "$SHA256" "$SIZE_BYTES" \
  "$PUBLISHED_AT" "$FORCE_UPDATE" "$NOTES" "$PATCHES_JSON" <<'PY'
import json, sys

out_path = sys.argv[1]
patches_raw = json.load(open(sys.argv[10], encoding="utf-8"))
patches = [
    {
        "fromVersionCode": p["fromVersionCode"],
        "fromVersionName": p["fromVersionName"],
        "fromSha256": p["fromSha256"],
        "algorithm": p["algorithm"],
        "patchUrl": p["patchUrl"],
        "patchSha256": p["patchSha256"],
        "patchSize": p["patchSize"],
        "patchSizeBytes": p["patchSizeBytes"],
    }
    for p in patches_raw
]

payload = {
    "app": "qitian",
    "versionCode": int(sys.argv[2]),
    "versionName": sys.argv[3],
    "downloadUrl": sys.argv[4],
    "sha256": sys.argv[5],
    "size": int(sys.argv[6]),
    "sizeBytes": int(sys.argv[6]),
    "publishedAt": sys.argv[7],
    "force": sys.argv[8].lower() == "true",
    "changelog": sys.argv[9],
    "patches": patches,
}
with open(out_path, "w", encoding="utf-8") as f:
    json.dump(payload, f, ensure_ascii=False, indent=2)
    f.write("\n")
PY

echo "==> Release metadata:"
echo "    versionName  : v${SAFE_VER} (code ${VERSION_CODE})"
echo "    apkFilename  : ${APK_FILENAME}"
echo "    sizeBytes    : ${SIZE_BYTES}"
echo "    sha256       : ${SHA256}"
echo "    force        : ${FORCE_UPDATE}"
echo "    uploadBase   : ${UPLOAD_BASE_URL}"
echo "    downloadUrl  : ${DOWNLOAD_URL}"

upload_object() {
  local key="$1"
  local file="$2"
  local ctype="$3"
  echo "==> Uploading ${key} ..."
  curl --fail-with-body -sS -X PUT \
    -H "Authorization: Bearer ${UPLOAD_TOKEN}" \
    -H "Content-Type: ${ctype}" \
    --data-binary "@${file}" \
    "${UPLOAD_BASE_URL}/${key}"
  echo ""
}

# 严格两阶段原子发布顺序：先上传所有不可变补丁与全量 APK，最后发布 SHA256SUMS 与 latest.json
while IFS= read -r patch_file; do
  [[ -z "$patch_file" ]] && continue
  upload_object "${PROJECT_PREFIX}/${patch_file}" "$TMP_DIR/${patch_file}" "application/octet-stream"
done < <(python3 - "$PATCHES_JSON" <<'PY'
import json, sys
for p in json.load(open(sys.argv[1], encoding="utf-8")):
    print(p["patchFilename"])
PY
)

upload_object "${PROJECT_PREFIX}/${APK_FILENAME}" "$APK_PATH" "application/vnd.android.package-archive"
upload_object "${PROJECT_PREFIX}/SHA256SUMS" "$TMP_DIR/SHA256SUMS" "text/plain; charset=utf-8"
upload_object "${PROJECT_PREFIX}/latest.json" "$TMP_DIR/latest.json" "application/json; charset=utf-8"

echo "==> Verifying live preferred edge endpoint (${DOWNLOAD_BASE_URL}/${PROJECT_PREFIX}/latest.json)..."
REMOTE_JSON="$(curl --fail-with-body -4 -sS -H "Cache-Control: no-cache" "${DOWNLOAD_BASE_URL}/${PROJECT_PREFIX}/latest.json")"
echo "$REMOTE_JSON"

REMOTE_LEN="$(curl -4 -sSI "${DOWNLOAD_URL}" | awk 'tolower($1)=="content-length:" {gsub("\r",""); print $2}' | tail -n1)"
if [[ "$REMOTE_LEN" != "$SIZE_BYTES" ]]; then
  echo "Error: Remote APK Content-Length ($REMOTE_LEN) != local size ($SIZE_BYTES)" >&2
  exit 1
fi

# 缓存本次发布的正式 APK，供后续版本自动生成 QQPATCH1 增量补丁
CACHE_APK_NAME="qitian-code${VERSION_CODE}-v${SAFE_VER}.apk"
cp "$APK_PATH" "$HISTORY_DIR/$CACHE_APK_NAME"
python3 - "$HISTORY_DIR/code${VERSION_CODE}.meta.json" "$VERSION_CODE" "$SAFE_VER" "$CACHE_APK_NAME" "$SHA256" <<'PY'
import glob, json, os, sys
meta_out, vc, vn, apk_file, sha = sys.argv[1:]
with open(meta_out, "w", encoding="utf-8") as f:
    json.dump({"versionCode": int(vc), "versionName": vn, "apkFile": apk_file, "sha256": sha}, f, indent=2)
hist_dir = os.path.dirname(meta_out)
metas = []
for p in glob.glob(os.path.join(hist_dir, "*.meta.json")):
    try:
        m = json.load(open(p, encoding="utf-8"))
        metas.append((int(m["versionCode"]), p, os.path.join(hist_dir, m["apkFile"])))
    except Exception:
        pass
metas.sort(key=lambda x: x[0], reverse=True)
for _, mp, ap in metas[5:]:
    for fpath in (mp, ap):
        if os.path.exists(fpath):
            os.remove(fpath)
PY

echo "==> Publish complete and verified! (${DOWNLOAD_URL}, ${SIZE_BYTES} bytes)"
