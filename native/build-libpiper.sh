#!/usr/bin/env bash
# Reproducible build of libpiper (OHF-Voice/piper1-gpl) for Android arm64-v8a.
#
# - Clones piper1-gpl at PIPER_TAG and applies native/patches/*.patch (git am).
# - Links against the prebuilt libonnxruntime.so from the official
#   onnxruntime-android AAR (ONNX Runtime is not compiled).
# - Takes espeak-ng-data from the matching piper-tts wheel (it cannot be
#   generated when cross-compiling, because that runs the target binary).
# - Installs libpiper.so and libonnxruntime.so into
#   engine/src/main/jniLibs/arm64-v8a (libc++_shared.so comes from the
#   engine module's CMake build), headers into native/out/include and
#   espeak-ng-data.zip into engine/src/main/assets.
#
# Needs: git, cmake, ninja, curl, unzip, zip, sha256sum and ANDROID_NDK_HOME.
set -euo pipefail

PIPER_TAG=v1.9.0
ORT_VERSION=1.32.0
ORT_SHA256=8e8dbb412ed4939675a157702f0c1e3621b436a645af7f7244536ac20bfad628
WHEEL_NAME=piper_tts-1.9.0-cp39-abi3-manylinux_2_17_x86_64.manylinux2014_x86_64.manylinux_2_28_x86_64.whl
WHEEL_URL=https://files.pythonhosted.org/packages/b0/f4/29ce80959f1eea5092316f9752cb954672b71d984df2c94b8fc26a0be685/$WHEEL_NAME
WHEEL_SHA256=4be8082097089185fcdc69b7b818413a0294522119d21e90dad511f6b7ab5dc9
# Release ABI; ANDROID_ABI=x86_64 builds the emulator test libraries
ANDROID_ABI=${ANDROID_ABI:-arm64-v8a}
ANDROID_PLATFORM=android-29

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/.." && pwd)
WORK=$HERE/.work
DL=$WORK/dl
SRC=$WORK/src/piper1-gpl
BUILD=$WORK/build-$ANDROID_ABI
OUT=$HERE/out
JNILIBS=$ROOT/engine/src/main/jniLibs/$ANDROID_ABI
ASSETS=$ROOT/engine/src/main/assets

NDK=${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME}
test -f "$NDK/build/cmake/android.toolchain.cmake" || { echo "NDK not found at $NDK"; exit 1; }
mkdir -p "$DL" "$WORK/src" "$OUT/include" "$JNILIBS" "$ASSETS"

fetch() { # url file sha256
  local url=$1 file=$2 sum=$3
  if [ ! -f "$file" ] || ! echo "$sum  $file" | sha256sum -c --quiet - 2>/dev/null; then
    curl -fL --retry 3 -o "$file.part" "$url"
    mv "$file.part" "$file"
  fi
  echo "$sum  $file" | sha256sum -c --quiet -
}

echo "== ONNX Runtime $ORT_VERSION (prebuilt AAR)"
ORT_AAR=$DL/onnxruntime-android-$ORT_VERSION.aar
fetch "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/$ORT_VERSION/onnxruntime-android-$ORT_VERSION.aar" "$ORT_AAR" "$ORT_SHA256"
ORT_DIR=$WORK/ort-$ORT_VERSION
rm -rf "$ORT_DIR" && mkdir -p "$ORT_DIR/include" "$ORT_DIR/lib"
unzip -q -o "$ORT_AAR" 'headers/*' "jni/$ANDROID_ABI/libonnxruntime.so" -d "$ORT_DIR/aar"
cp "$ORT_DIR"/aar/headers/* "$ORT_DIR/include/"
cp "$ORT_DIR/aar/jni/$ANDROID_ABI/libonnxruntime.so" "$ORT_DIR/lib/"

echo "== piper1-gpl $PIPER_TAG + local patches"
if [ ! -d "$SRC/.git" ]; then
  git clone -q https://github.com/OHF-Voice/piper1-gpl.git "$SRC"
fi
git -C "$SRC" fetch -q --tags origin
git -C "$SRC" am --abort >/dev/null 2>&1 || true
git -C "$SRC" checkout -q --detach "$PIPER_TAG"
git -C "$SRC" -c user.name=build -c user.email=build@localhost am -q "$HERE"/patches/*.patch
git -C "$SRC" --no-pager log --oneline "$PIPER_TAG..HEAD"

echo "== configure + build"
cmake -S "$SRC/libpiper" -B "$BUILD" -G Ninja -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=$ANDROID_ABI -DANDROID_PLATFORM=$ANDROID_PLATFORM -DANDROID_STL=c++_shared \
  -DONNXRUNTIME_DIR="$ORT_DIR" -DONNXRUNTIME_LIB="$ORT_DIR/lib/libonnxruntime.so" \
  -DCMAKE_POLICY_VERSION_MINIMUM=3.5 -DCMAKE_INSTALL_PREFIX="$BUILD-install"
cmake --build "$BUILD" -j"$(nproc)" --target piper

echo "== install"
LIBPIPER=$(find "$BUILD" -maxdepth 2 -name libpiper.so | head -1)
test -n "$LIBPIPER" || { echo "libpiper.so not found"; exit 1; }
STRIP=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip
"$STRIP" --strip-unneeded -o "$JNILIBS/libpiper.so" "$LIBPIPER"
cp "$ORT_DIR/lib/libonnxruntime.so" "$JNILIBS/"
# libc++_shared.so is packaged by the engine module's CMake build (ANDROID_STL=c++_shared)
rm -f "$JNILIBS/libc++_shared.so"
cp "$SRC/libpiper/include/piper.h" "$OUT/include/"
# ONNX Runtime headers for the Glas BG engine
rm -rf "$OUT/include/onnxruntime" && mkdir -p "$OUT/include/onnxruntime"
cp "$ORT_DIR"/include/* "$OUT/include/onnxruntime/"

echo "== espeak-ng-data from the piper-tts wheel"
fetch "$WHEEL_URL" "$DL/$WHEEL_NAME" "$WHEEL_SHA256"
rm -rf "$WORK/wheel" && mkdir -p "$WORK/wheel"
unzip -q "$DL/$WHEEL_NAME" 'piper_tts/espeak-ng-data/*' -d "$WORK/wheel"
rm -f "$ASSETS/espeak-ng-data.zip"
(cd "$WORK/wheel/piper_tts" && zip -q -r -X "$ASSETS/espeak-ng-data.zip" espeak-ng-data)
echo "$PIPER_TAG" > "$ASSETS/espeak-ng-data.version"

ls -l "$JNILIBS" "$ASSETS"/espeak-ng-data.*
echo "LIBPIPER_BUILD_OK"
