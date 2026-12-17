#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
kotlinc   "$ROOT/app/src/main/java/id/ac/uns/soilintellisense/SensorCalibrationMath.kt"   "$ROOT/tools/SensorCalibrationMathTest.kt"   -include-runtime -d "$TMP/calibration-test.jar"
java -jar "$TMP/calibration-test.jar"
