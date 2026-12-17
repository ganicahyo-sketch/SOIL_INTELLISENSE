#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${TMPDIR:-/tmp}/soil-intellisense-protocol-test.jar"
command -v kotlinc >/dev/null || { echo "kotlinc is required" >&2; exit 2; }
kotlinc \
  "$ROOT/app/src/main/java/id/ac/uns/soilintellisense/SoilMeter8In1Protocol.kt" \
  "$ROOT/tools/SoilMeterProtocolTest.kt" \
  -include-runtime -d "$OUT"
java -jar "$OUT"
