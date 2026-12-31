#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
ndk=$(find "$ANDROID_HOME/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)
cc="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
build_android() {
  local dest="../app/src/main/jniLibs/$1"
  mkdir -p "$dest"
  CGO_ENABLED=1 GOOS=android GOARCH="$2" GOARM=7 CC="$cc/${3}26-clang" \
    go build -mod=readonly -buildmode=c-shared -trimpath -ldflags="-s -w -extldflags=-Wl,-z,max-page-size=16384" -o "$dest/liblinkkeep.so" .
  rm -f "$dest/liblinkkeep.h"
  "$cc/llvm-nm" -D "$dest/liblinkkeep.so" | grep 'Java_br_app_wifilivresp_LinkCore_start' > /dev/null
}
build_android arm64-v8a arm64 aarch64-linux-android
build_android armeabi-v7a arm armv7a-linux-androideabi
