#!/usr/bin/env bash
# 把 core/ 下的 Go 封装和 mihomo 内核编成 app/libs/core.aar（编 armeabi-v7a 和 arm64-v8a 两种）。
# 需要：Go 1.22+、Android SDK、NDK（ANDROID_HOME / ANDROID_NDK_HOME 指好）。
set -euo pipefail
cd "$(dirname "$0")/../core"
MIHOMO_VERSION=$(go list -m -f '{{.Version}}' github.com/metacubex/mihomo)
command -v gomobile >/dev/null || go install golang.org/x/mobile/cmd/gomobile@latest golang.org/x/mobile/cmd/gobind@latest
export PATH="$PATH:$(go env GOPATH)/bin"
gomobile init
mkdir -p ../app/libs
gomobile bind -target=android/arm,android/arm64 -androidapi 30 -tags with_gvisor -trimpath \
  -ldflags "-s -w -buildid= -X github.com/metacubex/mihomo/constant.Version=${MIHOMO_VERSION}" \
  -javapkg io.github.wearclash -o ../app/libs/core.aar .
rm -f ../app/libs/core-sources.jar
echo "built app/libs/core.aar (mihomo ${MIHOMO_VERSION}, armeabi-v7a + arm64-v8a)"
