#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
kotlinc \
  "$ROOT/tools/CropSuitabilityTestStubs.kt" \
  "$ROOT/app/src/main/java/id/ac/uns/soilintellisense/CropSuitability.kt" \
  "$ROOT/tools/CropSuitabilityTest.kt" \
  -include-runtime -d "$TMP/crop-suitability-tests.jar"
java -jar "$TMP/crop-suitability-tests.jar"
