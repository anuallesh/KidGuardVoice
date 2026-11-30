#!/usr/bin/env bash
set -euo pipefail

APK_PATH="${1:-downloads/kidguard-voice.apk}"

if [[ ! -f "$APK_PATH" ]]; then
  echo "ERROR: APK file not found at $APK_PATH" >&2
  exit 1
fi

if [[ ! -s "$APK_PATH" ]]; then
  echo "ERROR: APK file at $APK_PATH is empty" >&2
  exit 1
fi

MAGIC="$(head -c 2 "$APK_PATH" | od -An -tx1 | tr -d ' \n')"
if [[ "$MAGIC" != "504b" ]]; then
  echo "ERROR: $APK_PATH is not a valid APK/ZIP binary (expected PK header 504b, got $MAGIC)" >&2
  exit 1
fi

echo "OK: $APK_PATH has a valid ZIP/APK 'PK' signature."
