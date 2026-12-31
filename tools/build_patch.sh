#!/usr/bin/env bash
# 一键构建宿主机 qqapkdiff 并生成 + 逐字节自检 QQPATCH1 增量更新补丁
# 用法：
#   ./tools/build_patch.sh <old.apk> <new.apk> <out.qqpatch>

set -euo pipefail

if [[ $# -ne 3 ]]; then
  echo "Usage: $0 <old.apk> <new.apk> <out.qqpatch>" >&2
  exit 2
fi

OLD_APK="$1"
NEW_APK="$2"
OUT_PATCH="$3"

REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BIN="${REPO_ROOT}/tools/qqapkdiff"

if [[ ! -x "$BIN" ]] || \
   [[ "${REPO_ROOT}/tools/qqapkdiff.c" -nt "$BIN" ]] || \
   [[ "${REPO_ROOT}/app/src/main/cpp/qqcar_patch_core.c" -nt "$BIN" ]] || \
   [[ "${REPO_ROOT}/app/src/main/cpp/qqcar_patch_core.h" -nt "$BIN" ]]; then
  clang -O3 -Wall -Wextra -Werror \
    "${REPO_ROOT}/tools/qqapkdiff.c" \
    "${REPO_ROOT}/app/src/main/cpp/qqcar_patch_core.c" \
    -I"${REPO_ROOT}/app/src/main/cpp" \
    -lz -o "$BIN"
fi

"$BIN" diff "$OLD_APK" "$NEW_APK" "$OUT_PATCH"

OLD_SHA="$(shasum -a 256 "$OLD_APK" | awk '{print $1}')"
NEW_SHA="$(shasum -a 256 "$NEW_APK" | awk '{print $1}')"
PATCH_SHA="$(shasum -a 256 "$OUT_PATCH" | awk '{print $1}')"
PATCH_SIZE="$(stat -f%z "$OUT_PATCH" 2>/dev/null || stat -c%s "$OUT_PATCH")"

echo "fromSha256=${OLD_SHA}"
echo "toSha256=${NEW_SHA}"
echo "patchSha256=${PATCH_SHA}"
echo "patchSize=${PATCH_SIZE}"
