#!/usr/bin/env python3
"""Offline source checks for the native Soil-IntelliSense Android project."""
from __future__ import annotations
import re, sys, xml.etree.ElementTree as ET
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
errors: list[str] = []
def read(path: str) -> str:
    file = ROOT / path
    if not file.is_file():
        errors.append(f"Missing required file: {path}")
        return ""
    return file.read_text(encoding="utf-8")
xmls = ["app/src/main/AndroidManifest.xml", "app/src/main/res/drawable/card_bg.xml", "app/src/main/res/drawable/ic_soil_intellisense_leaf.xml", "app/src/main/res/values/styles.xml", "app/src/main/res/xml/file_paths.xml", "app/src/main/res/xml/usb_device_filter.xml"]
for path in xmls:
    try: ET.parse(ROOT / path)
    except (ET.ParseError, OSError) as exc: errors.append(f"Invalid XML {path}: {exc}")
manifest = read("app/src/main/AndroidManifest.xml")
gradle = read("app/build.gradle.kts")
main = read("app/src/main/java/id/ac/uns/soilintellisense/MainActivity.kt")
db = read("app/src/main/java/id/ac/uns/soilintellisense/SoilIntelliSenseLocalDb.kt")
seed = read("app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt")
science = read("app/src/main/java/id/ac/uns/soilintellisense/SoilScience.kt")
workflow = read(".github/workflows/build-apk.yml")
checks = {
    "new branded native application id": 'applicationId = "id.ac.uns.soilintellisense"' in gradle,
    "new branded native namespace": 'namespace = "id.ac.uns.soilintellisense"' in gradle,
    "compile SDK 35": re.search(r"compileSdk\s*=\s*35\b", gradle) is not None,
    "min SDK 23": re.search(r"minSdk\s*=\s*23\b", gradle) is not None,
    "Java 17": "JavaVersion.VERSION_17" in gradle and 'jvmTarget = "17"' in gradle,
    "Android version 1.4.4": 'versionName = "1.4.4"' in gradle and "versionCode = 149" in gradle,
    "USB serial dependency pinned": 'com.github.mik3y:usb-serial-for-android:3.8.1' in gradle,
    "USB Host optional": 'android.hardware.usb.host" android:required="false"' in manifest,
    "native launcher declared": 'android:name=".MainActivity"' in manifest,
    "PWA Activity removed from runtime": ".FullAppActivity" not in manifest and not (ROOT / "app/src/main/java/id/ac/uns/soilintellisense/FullAppActivity.kt").exists(),
    "no WebView navigation in launcher": "android.webkit.WebView" not in main and "loadUrl(" not in main,
    "native SQLite schema": "CREATE TABLE farms" in db and "CREATE TABLE readings" in db and "CREATE TABLE calibration" in db,
    "N available converted using 6.3 percent": "n_available_fraction" in science and "sensor / fraction / 10000.0" in science,
    "pH range validated": "value !in 0.0..14.0" in science and "phValue !in 0.0..14.0" in main,
    "native navigation drawer": "private fun buildDrawer()" in main and "openDrawer()" in main,
    "native charts": "private class SoilLineChart" in main,
    "PDF export": "PdfDocument()" in main,
    "CSV export": "Soil_IntelliSense_Riwayat_" in main,
    "two-point calibration applied to manual input": "fun calibration(parameter: String)" in db and "SoilScience.applyCalibration(db.calibration(key),x,key)" in main,
    "local DB foreign-key cascades enabled": "setForeignKeyConstraintsEnabled(true)" in db,
    "EC calibration separated by unit": "EC_µS/cm" in main and "EC_dS/m" in main,
    "FileProvider paths configured": "@xml/file_paths" in manifest,
    "native screen shows saved sensor parameters": "Parameter Terakhir Tersimpan" in main,
    "brand Soil-IntelliSense in manifest": 'android:label="Soil-IntelliSense"' in manifest,
    "vendor USB IDs included": all(x in read("app/src/main/res/xml/usb_device_filter.xml") for x in ['vendor-id="6790" product-id="29987"', 'vendor-id="6790" product-id="21795"', 'vendor-id="6790" product-id="21778"', 'vendor-id="6790" product-id="57360"']),
    "USB attach registration filter": 'android.hardware.usb.action.USB_DEVICE_ATTACHED' in manifest and '@xml/usb_device_filter' in manifest,
    "vendor poll command present": '0x5A, 0xA5.toByte(), 0x2F, 0x12' in read("app/src/main/java/id/ac/uns/soilintellisense/SoilMeter8In1Protocol.kt"),
    "vendor packet parser maps eight values": all(x in read("app/src/main/java/id/ac/uns/soilintellisense/SoilMeter8In1Protocol.kt") for x in ['u16be(frame, 3) / 10.0','u16be(frame, 5) / 10.0','u16be(frame, 7).toDouble()','u16be(frame, 9) / 10.0','u16be(frame, 11).toDouble()','u16be(frame, 13).toDouble()','u16be(frame, 15).toDouble()','u16be(frame, 17).toDouble()']),
    "USB readings use two-point calibration": 'private fun calibratedSample(' in main and 'EC_µS/cm' in main and 'usb-soil-meter-8in1-calibrated' in main,
    "SQLite schema v5 installs reference DB while preserving operational records": 'DB_VERSION = 5' in db and 'CropReferenceSeed.createTables(db)' in db and 'CropReferenceSeed.seed(db)' in db and 'safeAddColumn(db, TABLE_READINGS, "fertility REAL")' in db and 'safeAddColumn(db, TABLE_READINGS, "raw_frame TEXT")' in db and 'UPDATE calibration SET slope=' in db,
    "build artifact path present": 'Soil-IntelliSense Android v1.4.4.apk' in workflow,
    "no Internet permission": 'android.permission.INTERNET' not in manifest,
    "no WebView dependency": "android.webkit" not in main and "androidx.webkit" not in gradle,
    "no PWA or gateway folders": not any((ROOT / name).exists() for name in ["pwa-local-only", "local-gateway", "esp32_gateway"]),
    "native farm/analysis/history/report screens": all(x in main for x in ["renderFarms", "renderAnalysis", "renderHistory", "renderReport"]),
    "native bottom navigation and drawer": all(x in main for x in ["Pantau", "Lahan", "Ukur", "Riwayat", "buildDrawer"]),
    "reference seed version 2 refreshes bundled tables": 'const val VERSION = 2' in seed,
    "SQLite crop/SOP reference database": all(x in db for x in ["crop_profiles", "sop_groups", "sop_products", "sop_events", "classification_rules", "lime_radius_rules", "awc_rules", "model_parameters"]),
    "all nine crop profiles seeded": all(x in read("app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt") for x in ["coconut_dalam", "coconut_hybrid", "coconut_genjah", "oilpalm", "cocoa", "coffee_arabica", "coffee_robusta", "coffee_liberica", "coffee_excelsa"]),
    "complete TBM/TM and peat fertilizer tables": all(x in read("app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt") for x in ["tbm1", "tbm2", "tbm3", "soilType", "TM 21–25 tahun (gambut)"]),
    "method-specific P/K and EC ranges": all(x in read("app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt") for x in ["bray1", "bray2", "olsen", "exchangeable", "hcl", "4000.0"]),
    "N available-to-total model": "n_available_fraction" in read("app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt") and "availableMgKg /" not in science and "sensor / fraction / 10000.0" in science,
    "sensor correction ceiling and threshold model": "sensor_max_reduction" in read("app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt") and "max(1.0-maxReduction" in science,
    "NPK nutrient-equivalent simulation": all(x in science for x in ["NpkSimulation", "compound", "residualUrea", "residualSp36", "residualKcl"]),
    "palm-circle dolomite equation": all(x in science for x in ["PI * radius * radius", "buffer * .0005 * soilMass", "areaFraction"]),
    "PWP-FC, buffer pH and regression calibration": all(x in db for x in ["savePwpFcCalibration", "savePhBufferCalibration", "saveRegressionCalibration", "rmse", "mae", "bias"]),
    "AWC interpretation requires PWP-FC": 'modelType != "pwp-fc"' in science and "awcRule" in science,
    "latest agronomy documentation bundled": (ROOT / "docs/AGRONOMY_MODEL_REFERENCE.md").is_file(),
    "manual data stores laboratory methods and raw values": all(x in main for x in ["nitrogenTotalPct=nt", "pMethod=pMethodCode", "rawSensorValues=savedRaw", "calibrationApplied=applied"]),
    "USB stores raw sensor data and calibration results": "rawSensorValues = org.json.JSONObject()" in main and "rawSensorValue(sample,it)" in main,
}
# Assert that no previous product identifier remains in source text or file paths.
# Fragments are assembled so the rejected word is not embedded in this check itself.
legacy_tokens = ("Soil" + "Sense", "soil" + "sense", "SOIL" + "SENSE", "Soil " + "IntelliSense")
legacy_found: list[str] = []
for candidate in ROOT.rglob("*"):
    rel = str(candidate.relative_to(ROOT))
    if any(token in rel for token in legacy_tokens):
        legacy_found.append(rel)
    if candidate.is_file():
        try:
            raw = candidate.read_bytes()
            if b"\x00" not in raw:
                body = raw.decode("utf-8")
                if any(token in body for token in legacy_tokens):
                    legacy_found.append(rel + " (content)")
        except (UnicodeDecodeError, OSError):
            pass
checks["previous brand identifier absent from source and paths"] = not legacy_found
if legacy_found:
    errors.extend("Legacy brand token remains: " + item for item in legacy_found)

for name, ok in checks.items():
    print(("PASS" if ok else "FAIL") + "  " + name)
    if not ok: errors.append("Check failed: " + name)
if errors:
    print("\nPRE-FLIGHT FAILED:")
    for error in errors: print(" - " + error)
    sys.exit(1)
print(f"\nPRE-FLIGHT PASSED: {len(checks)} checks and {len(xmls)} XML files validated.")
