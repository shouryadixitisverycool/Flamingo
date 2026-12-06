#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT_DIR="${SCRIPT_DIR}/out"
STAMP_FILE="${OUT_DIR}/.stamp"
REGENERATE=0

usage() {
  cat <<EOF
Usage: $(basename "$0") [-s <adb-serial>] [--regenerate]

Generates the Velvet & Drywall Records test library (automatically rebuilding
whenever manifest.json, generate.py, lyrics/, or covers/ change), pushes it to
the device directory defined in manifest.json, and triggers MediaStore scanning.
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    -s|--serial)
      if [[ $# -lt 2 || -z "$2" ]]; then
        echo "error: $1 requires an adb device serial" >&2
        usage >&2
        exit 1
      fi
      export ANDROID_SERIAL="$2"
      shift 2
      ;;
    --regenerate)
      REGENERATE=1
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

for cmd in adb python3; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "error: ${cmd} is not on PATH" >&2
    exit 1
  fi
done

DEVICE_DIR="$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1], encoding="utf-8"))["device_dir"])' "${SCRIPT_DIR}/manifest.json")"

needs_generate() {
  if [[ "$REGENERATE" -eq 1 ]] || [[ ! -f "$STAMP_FILE" ]]; then
    return 0
  fi
  if [[ -n "$(find "${SCRIPT_DIR}/manifest.json" "${SCRIPT_DIR}/generate.py" "${SCRIPT_DIR}/lyrics" "${SCRIPT_DIR}/covers" -type f -newer "$STAMP_FILE" 2>/dev/null)" ]]; then
    return 0
  fi
  if ! python3 -B "${SCRIPT_DIR}/generate.py" --out "$OUT_DIR" --check >/dev/null 2>&1; then
    return 0
  fi
  return 1
}

if needs_generate; then
  python3 -B "${SCRIPT_DIR}/generate.py" --out "$OUT_DIR"
fi

if ! python3 -B "${SCRIPT_DIR}/generate.py" --out "$OUT_DIR" --check >/dev/null 2>&1; then
  echo "error: expected test library outputs are missing in ${OUT_DIR}" >&2
  exit 1
fi

echo "Clearing ${DEVICE_DIR} on device..."
adb shell "rm -rf '${DEVICE_DIR}' && mkdir -p '${DEVICE_DIR}'"

echo "Pushing tracks to ${DEVICE_DIR}..."
for f in "${OUT_DIR}"/*; do
  [[ -f "$f" ]] || continue
  adb push "$f" "${DEVICE_DIR}/"
done

echo "Triggering Android MediaStore scan..."
scan_ok=0
if adb shell "content call --uri content://media/external/file --method scan_volume --arg external_primary" >/dev/null 2>&1; then
  scan_ok=1
fi

broadcast_ok=1
while IFS= read -r encoded_name; do
  [[ -n "$encoded_name" ]] || continue
  if ! adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file://${DEVICE_DIR}/${encoded_name}" >/dev/null 2>&1; then
    broadcast_ok=0
  fi
done < <(python3 -c '
import os, sys, urllib.parse
out_dir = sys.argv[1]
for name in sorted(os.listdir(out_dir)):
    if not name.startswith(".") and os.path.isfile(os.path.join(out_dir, name)):
        print(urllib.parse.quote(name))
' "$OUT_DIR")

if [[ "$scan_ok" -eq 0 && "$broadcast_ok" -eq 0 ]]; then
  echo "warning: MediaStore scan commands failed; open Settings -> Refresh Media Library in Flamingo." >&2
fi

echo "Seeded Velvet & Drywall Records to ${DEVICE_DIR}."
