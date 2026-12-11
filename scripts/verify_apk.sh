#!/usr/bin/env bash
set -euo pipefail

APK_PATH="${1:-}"
AAPT2_BIN="${2:-}"

if [[ -z "$APK_PATH" || ! -f "$APK_PATH" ]]; then
  echo "Usage: $0 <apk-path> [aapt2-path]" >&2
  exit 2
fi

if [[ -z "$AAPT2_BIN" ]]; then
  ANDROID_SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
  AAPT2_BIN="$(find "$ANDROID_SDK_DIR/build-tools" -maxdepth 2 -name aapt2 -type f | sort -V | tail -n 1)"
fi

if [[ -z "$AAPT2_BIN" || ! -x "$AAPT2_BIN" ]]; then
  echo "ERROR: aapt2 binary not found" >&2
  exit 2
fi

echo "==> Inspecting APK permissions: $APK_PATH"
PERMS="$("$AAPT2_BIN" dump permissions "$APK_PATH")"
printf '%s\n' "$PERMS"

# Strict allowlist: ONLY CAMERA, VIBRATE, and AndroidX internal non-exported receiver permission
HAS_CAMERA=0
while IFS= read -r line; do
  if [[ "$line" == uses-permission:* ]]; then
    PERM_NAME="${line#*name=\'}"
    PERM_NAME="${PERM_NAME%%\'*}"
    case "$PERM_NAME" in
      android.permission.CAMERA)
        HAS_CAMERA=1
        ;;
      android.permission.VIBRATE|\
      site.code4j.liteqr.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION)
        ;;
      *)
        echo "FAIL: Disallowed permission detected in APK: $PERM_NAME" >&2
        exit 1
        ;;
    esac
  fi
done <<< "$PERMS"

if [[ "$HAS_CAMERA" -ne 1 ]]; then
  echo "FAIL: Required CAMERA permission missing from APK!" >&2
  exit 1
fi

echo "==> Inspecting APK badging"
BADGING="$("$AAPT2_BIN" dump badging "$APK_PATH")"
printf '%s\n' "$BADGING" | sed -n '1,5p'

if ! printf '%s\n' "$BADGING" | /usr/bin/grep -Fq "package: name='site.code4j.liteqr'"; then
  echo "FAIL: Unexpected applicationId in release APK!" >&2
  exit 1
fi

echo "PASS: APK security & strict permission allowlist gate verified."
