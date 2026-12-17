#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

VERSION="${1:-$(grep -E '^\s*versionName\s*=' app/build.gradle.kts | head -n1 | sed -E 's/.*"([^"]+)".*/\1/')}"
VERSION_CODE="$(grep -E '^\s*versionCode\s*=' app/build.gradle.kts | head -n1 | sed -E 's/.*=\s*([0-9]+).*/\1/')"

if [[ -z "$VERSION" ]]; then
  echo "Error: Could not determine versionName from app/build.gradle.kts" >&2
  exit 1
fi

OUT_DIR="$ROOT_DIR/releases/v$VERSION"
mkdir -p "$OUT_DIR"

echo "Building YanNFC Multi Tool v$VERSION (versionCode=$VERSION_CODE)..."
./gradlew :app:assembleDebug :app:assembleRelease :app:bundleRelease

DEBUG_APK="app/build/outputs/apk/debug/app-debug.apk"
SIGNED_APK="app/build/outputs/apk/release/app-release.apk"
UNSIGNED_APK="app/build/outputs/apk/release/app-release-unsigned.apk"
RELEASE_AAB="app/build/outputs/bundle/release/app-release.aab"
MAPPING_FILE="app/build/outputs/mapping/release/mapping.txt"

cp "$DEBUG_APK" "$OUT_DIR/yannfc-multi-tool-v$VERSION-debug.apk"

if [[ -f "$SIGNED_APK" ]]; then
  cp "$SIGNED_APK" "$OUT_DIR/yannfc-multi-tool-v$VERSION-release-signed.apk"
  AAB_SUFFIX="signed"
elif [[ -f "$UNSIGNED_APK" ]]; then
  cp "$UNSIGNED_APK" "$OUT_DIR/yannfc-multi-tool-v$VERSION-release-unsigned.apk"
  AAB_SUFFIX="unsigned"
else
  echo "Error: Release APK not found in app/build/outputs/apk/release/" >&2
  exit 1
fi

if [[ -f "$RELEASE_AAB" ]]; then
  cp "$RELEASE_AAB" "$OUT_DIR/yannfc-multi-tool-v$VERSION-release-$AAB_SUFFIX.aab"
else
  echo "Error: Release AAB not found at $RELEASE_AAB" >&2
  exit 1
fi

if [[ -f "$MAPPING_FILE" ]]; then
  cp "$MAPPING_FILE" "$OUT_DIR/mapping.txt"
fi

(
  cd "$OUT_DIR"
  ARTIFACTS=()
  for f in yannfc-multi-tool-v*.apk yannfc-multi-tool-v*.aab mapping.txt; do
    [[ -f "$f" ]] && ARTIFACTS+=("$f")
  done
  sha256sum "${ARTIFACTS[@]}" > SHA256SUMS.txt
)

echo "Packaged release artifacts in $OUT_DIR:"
ls -lh "$OUT_DIR"
echo ""
echo "SHA-256 checksums:"
cat "$OUT_DIR/SHA256SUMS.txt"
