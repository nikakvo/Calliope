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
# - Packs espeak-ng-data of the 1.52.0 release for the languages of the TinyVoca
#   voices: they were trained with its sounds, Piper's newer data has others.
#
# Needs: git, cmake, ninja, curl, unzip, zip, sha256sum and ANDROID_NDK_HOME.
set -euo pipefail

PIPER_TAG=v1.9.3
ORT_VERSION=1.32.0
ORT_SHA256=8e8dbb412ed4939675a157702f0c1e3621b436a645af7f7244536ac20bfad628
WHEEL_NAME=piper_tts-1.9.3-cp39-abi3-manylinux_2_17_x86_64.manylinux2014_x86_64.manylinux_2_28_x86_64.whl
WHEEL_URL=https://files.pythonhosted.org/packages/52/a0/4c6cbb48f649325f6085671316030e9cf359f21a8d57956735169aa00bc8/$WHEEL_NAME
WHEEL_SHA256=f84d62c0135feead44764c4c01c4c16c6808dff6494318f77002213ed72d6002
ESPEAK152_NAME=espeakng_loader-0.2.4-py3-none-manylinux_2_17_x86_64.manylinux2014_x86_64.whl
ESPEAK152_URL=https://files.pythonhosted.org/packages/de/1e/25ec5ab07528c0fbb215a61800a38eca05c8a99445515a02d7fa5debcb32/$ESPEAK152_NAME
ESPEAK152_SHA256=08721baf27d13d461f6be6eed9a65277e70d68234ff484fd8b9897b222cdcb6d
ESPEAK152_DICTS="bn de el en es fr hi it kn ml nl or pa pt ru si ta te tr ur"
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

echo "== espeak-ng-data 1.52.0 for the TinyVoca and Kitten voices"
fetch "$ESPEAK152_URL" "$DL/$ESPEAK152_NAME" "$ESPEAK152_SHA256"
rm -rf "$WORK/espeak152" && mkdir -p "$WORK/espeak152"
unzip -q "$DL/$ESPEAK152_NAME" 'espeakng_loader/espeak-ng-data/*' -d "$WORK/espeak152"
mv "$WORK/espeak152/espeakng_loader/espeak-ng-data" "$WORK/espeak152/espeak-ng-data-152"
rm -f "$ASSETS/espeak-ng-data-152.zip"
(
  cd "$WORK/espeak152"
  files=(espeak-ng-data-152/{phondata,phontab,phonindex,intonations,lang})
  for l in $ESPEAK152_DICTS; do files+=("espeak-ng-data-152/${l}_dict"); done
  zip -q -r -X "$ASSETS/espeak-ng-data-152.zip" "${files[@]}"
)
echo "1.52.0 $ESPEAK152_DICTS" > "$ASSETS/espeak-ng-data-152.version"

ls -l "$JNILIBS" "$ASSETS"/espeak-ng-data.*
echo "LIBPIPER_BUILD_OK"
