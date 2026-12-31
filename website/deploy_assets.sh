#!/usr/bin/env bash
set -euo pipefail

# 一键上传 website/public/ 静态官网文件至 R2（复用 ~/.config/qitian/updates.env，零明文凭据入库）
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="${QITIAN_UPDATE_ENV_FILE:-$HOME/.config/qitian/updates.env}"

if [[ -f "$ENV_FILE" ]]; then
  # shellcheck disable=SC1090
  source "$ENV_FILE"
fi

UPLOAD_BASE_URL="${QITIAN_UPDATE_UPLOAD_BASE_URL:-}"
UPLOAD_BASE_URL="${UPLOAD_BASE_URL%/}"
UPLOAD_TOKEN="${QITIAN_UPDATE_UPLOAD_TOKEN:-}"
PROJECT_PREFIX="${QITIAN_UPDATE_PROJECT_PREFIX:-qitian}"

if [[ -z "$UPLOAD_BASE_URL" || -z "$UPLOAD_TOKEN" ]]; then
  echo "Error: Please set QITIAN_UPDATE_UPLOAD_BASE_URL and QITIAN_UPDATE_UPLOAD_TOKEN in $ENV_FILE." >&2
  exit 1
fi

upload_asset() {
  local filename="$1"
  local ctype="$2"
  local src="$ROOT_DIR/website/public/$filename"
  local key="${PROJECT_PREFIX}/site-${filename}"
  echo "==> Uploading ${key} ..."
  curl --fail-with-body -sS -X PUT \
    -H "Authorization: Bearer ${UPLOAD_TOKEN}" \
    -H "Content-Type: ${ctype}" \
    --data-binary "@${src}" \
    "${UPLOAD_BASE_URL}/${key}"
  echo ""
}

upload_asset "index.html" "text/html; charset=utf-8"
upload_asset "styles.css" "text/css; charset=utf-8"
upload_asset "app.js" "application/javascript; charset=utf-8"
upload_asset "favicon.svg" "image/svg+xml"
upload_asset "icon.png" "image/png"

echo "==> Website static assets uploaded successfully."
