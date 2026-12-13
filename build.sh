#!/usr/bin/env bash
# Build a signed release APK of Calliope (runs the unit tests first) and copy it to OUT_DIR
# as Calliope-<version>-<YYYY-MM-DD-HHMM>.apk (unique name).
#
# Usage: ./build.sh
# Settings (environment, or a git-ignored build.local.env in the project root):
#   KEYSTORE, KEY_ALIAS    release keystore and key alias
#   OUT_DIR                where the APK is copied (default: dist)
#   KEYSTORE_PASSWORD, KEY_PASSWORD
# Passwords come from a file next to the keystore with the same name and .env
# (KEYSTORE_PASSWORD=... and KEY_PASSWORD=..., chmod 600), or keystore.properties in the
# project root (git-ignored), or the script asks for them. They are passed to Gradle as
# environment variables only, never written into the repo.
# libpiper must be built first: ANDROID_NDK_HOME=... ./native/build-libpiper.sh
set -euo pipefail
cd "$(dirname "$0")"

if [ -f build.local.env ]; then
    set -a
    # shellcheck disable=SC1091
    . ./build.local.env
    set +a
fi
KEYSTORE="${KEYSTORE:-}"
KEY_ALIAS="${KEY_ALIAS:-}"
OUT_DIR="${OUT_DIR:-dist}"

if [ ! -f keystore.properties ]; then
    [ -n "$KEYSTORE" ] && [ -n "$KEY_ALIAS" ] || {
        echo "Set KEYSTORE and KEY_ALIAS (environment or build.local.env), or create keystore.properties" >&2; exit 1; }
    [ -f "$KEYSTORE" ] || { echo "Keystore not found: $KEYSTORE" >&2; exit 1; }
    SIGNING_ENV="${SIGNING_ENV:-${KEYSTORE%.*}.env}"
    if [ -f "$SIGNING_ENV" ]; then
        set -a
        # shellcheck disable=SC1090
        . "$SIGNING_ENV"
        set +a
    fi
    if [ -z "${KEYSTORE_PASSWORD:-}" ]; then
        read -rsp "Keystore password: " KEYSTORE_PASSWORD; echo
    fi
    if [ -z "${KEY_PASSWORD:-}" ]; then
        read -rsp "Key password (Enter = same as keystore): " KEY_PASSWORD; echo
        KEY_PASSWORD="${KEY_PASSWORD:-$KEYSTORE_PASSWORD}"
    fi
    export ORG_GRADLE_PROJECT_sign_path="$KEYSTORE"
    export ORG_GRADLE_PROJECT_key_alias="$KEY_ALIAS"
    export ORG_GRADLE_PROJECT_store_password="$KEYSTORE_PASSWORD"
    export ORG_GRADLE_PROJECT_key_password="$KEY_PASSWORD"
fi

./native/fetch-langid.sh
./gradlew --no-daemon -q :text:test :engine:testDebugUnitTest :ttsservice:testDebugUnitTest :app:assembleRelease

apk="app/build/outputs/apk/release/app-release.apk"
[ -f "$apk" ] || { echo "No signed APK at $apk (keystore not configured?)" >&2; exit 1; }

# Refuse unsigned or debug-signed output
apksigner="$(ls -d "${ANDROID_HOME:-$HOME/android-sdk}"/build-tools/*/apksigner | sort -V | tail -1)"
certs="$("$apksigner" verify --print-certs "$apk")" || { echo "APK signature invalid" >&2; exit 1; }
if grep -q "CN=Android Debug" <<<"$certs"; then
    echo "APK is debug-signed, refusing" >&2; exit 1
fi
grep -m1 "certificate SHA-256 digest" <<<"$certs"

version="$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts | head -1)"
name="Calliope-${version}-$(date +%Y-%m-%d-%H%M).apk"
mkdir -p "$OUT_DIR"
cp "$apk" "$OUT_DIR/$name"
echo "APK: $OUT_DIR/$name"
