#!/usr/bin/env bash
set -euo pipefail

APK_PATH="${1:-build-outputs/app-debug.apk}"
MIN_VALID_SIZE_BYTES=102400

echo "=== TxtPad APK Validation Protocol ==="
echo "Target binary: $APK_PATH"

if [[ ! -f "$APK_PATH" ]]; then
  echo "[FAIL] APK file does not exist at $APK_PATH"
  exit 1
fi

FILE_SIZE=$(wc -c < "$APK_PATH" | tr -d '[:space:]')
echo "Reported file size: ${FILE_SIZE} bytes"

if [[ -z "$FILE_SIZE" || "$FILE_SIZE" -le 0 ]]; then
  echo "[FAIL] APK file size is zero or unreadable"
  exit 1
fi

if [[ "$FILE_SIZE" -lt "$MIN_VALID_SIZE_BYTES" ]]; then
  echo "[FAIL] APK file size (${FILE_SIZE} bytes) is below minimum threshold (${MIN_VALID_SIZE_BYTES} bytes)"
  exit 1
fi

# Verify ZIP/APK magic header (PK\x03\x04)
HEADER=$(head -c 2 "$APK_PATH" | od -An -tx1 | tr -d '[:space:]')
if [[ "$HEADER" != "504b" ]]; then
  echo "[FAIL] Invalid APK/ZIP magic header: $HEADER"
  exit 1
fi

if command -v unzip >/dev/null 2>&1; then
  ZIP_LISTING=$(unzip -l "$APK_PATH")
  if ! grep -q "AndroidManifest.xml" <<< "$ZIP_LISTING"; then
    echo "[FAIL] AndroidManifest.xml missing inside APK archive"
    exit 1
  fi
  if ! grep -qE "classes[0-9]*\.dex" <<< "$ZIP_LISTING"; then
    echo "[FAIL] Compiled DEX bytecode missing inside APK archive"
    exit 1
  fi
fi

echo "[PASS] APK binary validated successfully (${FILE_SIZE} bytes, AndroidManifest.xml & DEX present)"
exit 0
