#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"

KEYSTORE="${FDROID_REPO_KEYSTORE:-$HOME/.android/fdroid-repo.keystore}"
PASS_FILE="${FDROID_REPO_PASS_FILE:-$HOME/.android/fdroid-repo.pass}"
KEY_ALIAS="${FDROID_REPO_KEY_ALIAS:-scrcpy-terminal-repo}"
REPO_URL="https://t8ja.github.io/scrcpy-terminal/fdroid/repo"
OUT_REPO="$PROJECT_DIR/docs/fdroid/repo"

mkdir -p "$HOME/.android"

if [ -n "${FDROID_KEYSTORE_PASS:-}" ]; then
  PASS="$FDROID_KEYSTORE_PASS"
elif [ -f "$PASS_FILE" ]; then
  PASS="$(cat "$PASS_FILE")"
else
  PASS="$(python3 -c 'import secrets; print(secrets.token_urlsafe(24))')"
  printf '%s' "$PASS" > "$PASS_FILE"
  chmod 600 "$PASS_FILE"
fi

if [ ! -f "$KEYSTORE" ]; then
  echo "==> Generating dedicated RSA-4096 F-Droid repo signing keystore at $KEYSTORE..."
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storetype PKCS12 \
    -alias "$KEY_ALIAS" \
    -keyalg RSA \
    -keysize 4096 \
    -validity 10000 \
    -storepass "$PASS" \
    -keypass "$PASS" \
    -dname "CN=Scrcpy Terminal F-Droid Repo,O=t8ja,C=HR" >/dev/null 2>&1
  chmod 600 "$KEYSTORE"
fi

FINGERPRINT="$(keytool -list -v -keystore "$KEYSTORE" -storepass "$PASS" -alias "$KEY_ALIAS" \
  | awk '/SHA256:/ {gsub(/:/, "", $2); print toupper($2); exit}')"

if [ -z "$FINGERPRINT" ]; then
  echo "ERROR: Could not extract SHA-256 fingerprint from $KEYSTORE" >&2
  exit 1
fi
echo "==> Repo Signing Key SHA-256: $FINGERPRINT"

WORK_DIR="$(mktemp -d)"
trap 'rm -rf "$WORK_DIR"' EXIT

mkdir -p "$WORK_DIR/repo" "$WORK_DIR/metadata/com.pixi3.scrcpy"

# Copy repo icon (fdroidserver reads repo_icon relative to the repo root workdir)
cp "$PROJECT_DIR/docs/images/icon.png" "$WORK_DIR/icon.png"

# Copy signed APK(s) — default to latest scrcpy-terminal-v*.apk in releases/
APK_COUNT=0
for apk in "$PROJECT_DIR"/releases/scrcpy-terminal-v*.apk; do
  [ -f "$apk" ] || continue
  cp "$apk" "$WORK_DIR/repo/"
  APK_COUNT=$((APK_COUNT + 1))
done
if [ "$APK_COUNT" -eq 0 ]; then
  echo "ERROR: No signed scrcpy-terminal-v*.apk found in $PROJECT_DIR/releases/. Run ./build_apk.sh first." >&2
  exit 1
fi

# Copy Fastlane metadata for F-Droid repo index
cp -r "$PROJECT_DIR/fastlane/metadata/android/en-US" "$WORK_DIR/metadata/com.pixi3.scrcpy/en-US"

cat > "$WORK_DIR/metadata/com.pixi3.scrcpy.yml" <<'EOF'
Categories:
  - System
  - Connectivity
License: Apache-2.0
AuthorName: t8ja
WebSite: https://t8ja.github.io/scrcpy-terminal/
SourceCode: https://github.com/t8ja/scrcpy-terminal
IssueTracker: https://github.com/t8ja/scrcpy-terminal/issues
Changelog: https://github.com/t8ja/scrcpy-terminal/blob/main/CHANGELOG.md
AutoName: Scrcpy Terminal
EOF

cat > "$WORK_DIR/config.yml" <<EOF
repo_url: "$REPO_URL"
repo_name: "Scrcpy Terminal F-Droid Repo"
repo_icon: "icon.png"
repo_description: "Official self-hosted F-Droid repository for Scrcpy Terminal — ultra-lean pure-Java Android 5.0+ wireless display terminal."
archive_older: 0
keystore: "$KEYSTORE"
repo_keyalias: "$KEY_ALIAS"
keystorepass: "$PASS"
keypass: "$PASS"
make_current_version_link: false
EOF
chmod 600 "$WORK_DIR/config.yml"

echo "==> Running fdroid update..."
(cd "$WORK_DIR" && fdroid update --pretty)

echo "==> Publishing static F-Droid repo to $OUT_REPO..."
rm -rf "$OUT_REPO"
mkdir -p "$OUT_REPO"
rsync -a --delete \
  --exclude 'diff/' \
  --exclude 'status/' \
  "$WORK_DIR/repo/" "$OUT_REPO/"

# Generate scannable fdroidrepos:// QR code SVG
DEEP_LINK="fdroidrepos://t8ja.github.io/scrcpy-terminal/fdroid/repo?fingerprint=${FINGERPRINT}"
python3 - "$DEEP_LINK" "$PROJECT_DIR/docs/images/fdroid-repo-qr.svg" <<'PY'
import sys
import qrcode
import qrcode.image.svg

url, out_path = sys.argv[1], sys.argv[2]
qr = qrcode.QRCode(
    version=None,
    error_correction=qrcode.constants.ERROR_CORRECT_M,
    box_size=8,
    border=3,
)
qr.add_data(url)
qr.make(fit=True)
img = qr.make_image(image_factory=qrcode.image.svg.SvgPathImage)
svg = img.to_string(encoding="unicode")
# Ensure clean white background for reliable scanning on dark pages
svg = svg.replace("<path ", '<rect width="100%" height="100%" fill="#FFFFFF"/><path ', 1)
with open(out_path, "w", encoding="utf-8") as f:
    f.write(svg)
print("Wrote QR SVG:", out_path)
PY

echo "DONE: $OUT_REPO"
echo "DEEP_LINK: $DEEP_LINK"
echo "FINGERPRINT: $FINGERPRINT"
