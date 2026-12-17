#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
kotlinc \
  "$ROOT/tools/usbtest/AndroidUsbStubs.kt" \
  "$ROOT/app/src/main/java/id/ac/uns/soilintellisense/WchCh34xUsbSession.kt" \
  "$ROOT/tools/usbtest/WchCh34xUsbSessionTest.kt" \
  -include-runtime -d "$TMP/wch-usb-session-test.jar"
java -jar "$TMP/wch-usb-session-test.jar"
