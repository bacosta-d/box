#!/usr/bin/env bash
# 推送源码并一步创建带 APK 的 GitHub Release。
# 用法：tools/push_release.sh [commit message]
# 有未提交改动且有 commit message 时先提交；否则只推送当前 HEAD。
set -euo pipefail

cd "$(dirname "$0")/.."
VERSION=$(grep -m1 'versionName' app/build.gradle.kts | sed -E 's/.*"([^"]+)".*/\1/')
CODE=$(grep -m1 'versionCode' app/build.gradle.kts | sed -E 's/.*= *([0-9]+).*/\1/')
APK="app/build/outputs/apk/release/app-release.apk"
OUT="/sdcard/Download/DSH-Go/box-${VERSION}-release.apk"
TOKEN_FILE="${GH_TOKEN_FILE:-/storage/emulated/0/Download/DSH-Go/gh_token.txt}"
TAG="v${VERSION}-release"

if [[ $# -ge 1 ]]; then
  git add -A
  git commit -m "$1"
fi

echo "==> build release ${VERSION} (${CODE})"
bash gradlew :app:assembleRelease --console=plain -q
cp "$APK" "$OUT"

echo "==> push main"
git push origin main

echo "==> create GitHub release ${TAG}"
TOKEN=$(tr -d '\r\n' < "$TOKEN_FILE")
test -n "$TOKEN"
API="https://api.github.com/repos/bacosta-d/box"

BODY=$(cat <<EOF
## ${VERSION}

- 自用工具箱 ${VERSION} 构建。
- 完整更新内容见仓库提交记录。
EOF
)
python3 - "$VERSION" "$BODY" <<'PY'
import json, sys
open('/tmp/box_release_payload.json','w').write(json.dumps({
    'tag_name': sys.argv[1] + '-release',
    'name': sys.argv[1],
    'body': sys.argv[2],
    'draft': True,
    'prerelease': False,
}, ensure_ascii=False))
PY

STATUS=$(curl -sS -o /tmp/box_release.json -w '%{http_code}' -X POST \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Accept: application/vnd.github+json' \
  -H 'X-GitHub-Api-Version: 2022-11-28' \
  "$API/releases" --data-binary @/tmp/box_release_payload.json)
if [[ "$STATUS" != "201" ]]; then
  echo "create release failed: $STATUS"; head -c 500 /tmp/box_release.json; exit 1
fi

UPLOAD_URL=$(python3 -c 'import json;d=json.load(open("/tmp/box_release.json"));print(d["upload_url"].split("{")[0])')
UPLOAD_STATUS=$(curl -sS -o /tmp/box_release_asset.json -w '%{http_code}' -X POST \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Accept: application/vnd.github+json' \
  -H 'Content-Type: application/vnd.android.package-archive' \
  --data-binary @"$OUT" "$UPLOAD_URL?name=box-${VERSION}-release.apk")
if [[ "$UPLOAD_STATUS" != "201" ]]; then
  echo "upload asset failed: $UPLOAD_STATUS"; head -c 500 /tmp/box_release_asset.json; exit 1
fi

RID=$(python3 -c 'import json;d=json.load(open("/tmp/box_release.json"));print(d["id"])')
PUB_STATUS=$(curl -sS -o /tmp/box_release_pub.json -w '%{http_code}' -X PATCH \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Accept: application/vnd.github+json' \
  "$API/releases/$RID" --data '{"draft":false}')
if [[ "$PUB_STATUS" != "200" ]]; then
  echo "publish release failed: $PUB_STATUS"; head -c 500 /tmp/box_release_pub.json; exit 1
fi

URL=$(python3 -c 'import json;d=json.load(open("/tmp/box_release_pub.json"));print(d["html_url"])')
echo "==> done: $URL"
echo "==> apk: $OUT"
