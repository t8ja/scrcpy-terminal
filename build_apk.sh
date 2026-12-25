#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS="$SDK/build-tools/35.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"

VERSION_CODE=9
VERSION_NAME="2.6"

UNSIGNED=0
BUILD_SERVER_FROM_SOURCE=0
for arg in "$@"; do
  case "$arg" in
    --unsigned) UNSIGNED=1 ;;
    --build-server-from-source) BUILD_SERVER_FROM_SOURCE=1 ;;
    -h|--help)
      echo "Usage: $0 [--unsigned] [--build-server-from-source]"
      exit 0
      ;;
    *)
      echo "Unknown option: $arg" >&2
      exit 1
      ;;
  esac
done

OUT_DIR="$PROJECT_DIR/build/sdk-build"
OBJ_DIR="$OUT_DIR/obj"
GEN_DIR="$OUT_DIR/gen"
DEX_DIR="$OUT_DIR/dex"
APK_DIR="$PROJECT_DIR/app/build/outputs/apk/release"
RELEASES_DIR="$PROJECT_DIR/releases"

rm -rf "$OUT_DIR"
mkdir -p "$OBJ_DIR" "$GEN_DIR" "$DEX_DIR" "$APK_DIR" "$RELEASES_DIR"

if [ "$BUILD_SERVER_FROM_SOURCE" -eq 1 ]; then
  echo "==> [0/5] Building scrcpy-server from third_party/scrcpy submodule..."
  if [ ! -f "$PROJECT_DIR/third_party/scrcpy/gradlew" ]; then
    echo "ERROR: third_party/scrcpy submodule not initialized. Run: git submodule update --init" >&2
    exit 1
  fi
  (cd "$PROJECT_DIR/third_party/scrcpy" && ./gradlew :server:assembleRelease)
  cp -f "$PROJECT_DIR/third_party/scrcpy/server/build/outputs/apk/release/server-release-unsigned.apk" \
    "$PROJECT_DIR/app/src/main/assets/scrcpy-server.jar"
fi

echo "==> [1/5] Linking AndroidManifest & assets with aapt2 (v$VERSION_NAME / internal code $VERSION_CODE)..."
sed 's/<manifest /<manifest package="com.pixi3.scrcpy" /' \
  "$PROJECT_DIR/app/src/main/AndroidManifest.xml" > "$OUT_DIR/AndroidManifest.xml"

RES_ARGS=()
if [ -d "$PROJECT_DIR/app/src/main/res" ]; then
  "$BUILD_TOOLS/aapt2" compile --dir "$PROJECT_DIR/app/src/main/res" -o "$OUT_DIR/res.zip"
  RES_ARGS+=("$OUT_DIR/res.zip")
fi

"$BUILD_TOOLS/aapt2" link \
  -o "$OUT_DIR/unaligned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$OUT_DIR/AndroidManifest.xml" \
  -A "$PROJECT_DIR/app/src/main/assets" \
  -0 jar \
  --min-sdk-version 21 \
  --target-sdk-version 28 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  --java "$GEN_DIR" \
  "${RES_ARGS[@]}"

echo "==> [2/5] Compiling Java 8 sources..."
find "$PROJECT_DIR/app/src/main/java" "$GEN_DIR" -name '*.java' > "$OUT_DIR/sources.txt"
javac \
  --release 8 \
  -cp "$ANDROID_JAR" \
  -d "$OBJ_DIR" \
  @"$OUT_DIR/sources.txt"

echo "==> [3/5] Converting bytecode to Dalvik DEX (min-api 21) with d8..."
find "$OBJ_DIR" -name '*.class' > "$OUT_DIR/classes.txt"
"$BUILD_TOOLS/d8" \
  --release \
  --min-api 21 \
  --lib "$ANDROID_JAR" \
  --output "$DEX_DIR" \
  @"$OUT_DIR/classes.txt"

echo "==> [4/5] Packaging classes.dex & zipaligning APK..."
(cd "$DEX_DIR" && zip -q -u "$OUT_DIR/unaligned.apk" classes*.dex)
"$BUILD_TOOLS/zipalign" -f 4 "$OUT_DIR/unaligned.apk" "$OUT_DIR/aligned.apk"

if [ "$UNSIGNED" -eq 1 ]; then
  UNSIGNED_APK="$APK_DIR/scrcpy-terminal-release-unsigned.apk"
  cp -f "$OUT_DIR/aligned.apk" "$UNSIGNED_APK"
  echo "DONE (unsigned): $UNSIGNED_APK"
  exit 0
fi

if [ ! -f "$HOME/.android/debug.keystore" ]; then
  mkdir -p "$HOME/.android"
  keytool -genkeypair -v \
    -keystore "$HOME/.android/debug.keystore" \
    -storepass android -alias androiddebugkey -keypass android \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=ScrcpyTerminal,O=Android,C=US" >/dev/null 2>&1
fi
KEYSTORE="$HOME/.android/debug.keystore"

echo "==> [5/5] Signing APK (v1 JAR + v2 APK Signature Scheme for Android 5.0+ compatibility)..."
VERSIONED_APK="$RELEASES_DIR/scrcpy-terminal-v${VERSION_NAME}.apk"
LATEST_APK="$APK_DIR/scrcpy-terminal-release.apk"

"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:android \
  --key-pass pass:android \
  --ks-key-alias androiddebugkey \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --out "$VERSIONED_APK" \
  "$OUT_DIR/aligned.apk"

rm -f "${VERSIONED_APK}.idsig"
cp -f "$VERSIONED_APK" "$LATEST_APK"

"$BUILD_TOOLS/apksigner" verify --verbose "$VERSIONED_APK" | head -n 10
ls -lh "$RELEASES_DIR"
echo "DONE: $VERSIONED_APK"
