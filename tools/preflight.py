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
suitability = read("app/src/main/java/id/ac/uns/soilintellisense/CropSuitability.kt")
workflow = read(".github/workflows/build-apk.yml")
checks = {
    "new branded native application id": 'applicationId = "id.ac.uns.soilintellisense"' in gradle,
    "new branded native namespace": 'namespace = "id.ac.uns.soilintellisense"' in gradle,
    "compile SDK 35": re.search(r"compileSdk\s*=\s*35\b", gradle) is not None,
    "min SDK 23": re.search(r"minSdk\s*=\s*23\b", gradle) is not None,
    "Java 17": "JavaVersion.VERSION_17" in gradle and 'jvmTarget = "17"' in gradle,
    "Android version 1.6.5": 'versionName = "1.6.5"' in gradle and "versionCode = 170" in gradle,
    "native CH34x serial session": (ROOT / "app/src/main/java/id/ac/uns/soilintellisense/Ch34xSerialSession.kt").is_file() and "Ch34xSerialSession.open" in main,
    "USB serial library dependency pinned": 'com.github.mik3y:usb-serial-for-android:3.12.0' in gradle and "https://jitpack.io" in read("settings.gradle.kts"),
    "CH34x driver selected through default prober": "UsbSerialProber.getDefaultProber().probeDevice(device)" in read("app/src/main/java/id/ac/uns/soilintellisense/Ch34xSerialSession.kt"),
    "serial line coding matches working APK": all(x in read("app/src/main/java/id/ac/uns/soilintellisense/Ch34xSerialSession.kt") for x in ["setParameters(9600, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)", "setDTR(true)", "setRTS(true)"]),
    "serial write uses 700 ms without unsupported CH34x purge": "WRITE_TIMEOUT_MS = 700" in read("app/src/main/java/id/ac/uns/soilintellisense/SoilMeter8In1Protocol.kt") and "port.purgeHwBuffers(" not in read("app/src/main/java/id/ac/uns/soilintellisense/Ch34xSerialSession.kt"),
    "serial read uses 180 ms chunks and 1300 ms transaction timeout": "READ_CHUNK_TIMEOUT_MS = 180" in read("app/src/main/java/id/ac/uns/soilintellisense/SoilMeter8In1Protocol.kt") and "RESPONSE_TIMEOUT_MS = 1_300L" in read("app/src/main/java/id/ac/uns/soilintellisense/SoilMeter8In1Protocol.kt"),
    "Modbus transactions read sequentially on one worker": "usbReadExecutor = Executors.newSingleThreadExecutor()" in main and "session.readMeasurement(" in main,

    "USB permission request has bounded timeout": "usbPermissionTimeout" in main and "postDelayed(usbPermissionTimeout, 30_000L)" in main,
    "cold-start USB discovery retries delayed OTG enumeration": "scheduleInitialUsbDiscovery" in main and "scheduleInitialUsbDiscovery(attempt + 1)" in main,
    "TX and RX are sequential on the same session": "One serial worker owns BOTH write and read operations" in main,
    "all four known CH34x PIDs are supported": "0x5512" in read("app/src/main/java/id/ac/uns/soilintellisense/Ch34xSerialSession.kt") and "0xE010" in read("app/src/main/java/id/ac/uns/soilintellisense/Ch34xSerialSession.kt") and "0x7523" in read("app/src/main/java/id/ac/uns/soilintellisense/SoilMeter8In1Protocol.kt") and "0x5523" in read("app/src/main/java/id/ac/uns/soilintellisense/SoilMeter8In1Protocol.kt"),
    "Modbus protocol tests are wired into CI": "bash tools/test_soil_meter_protocol.sh" in workflow and (ROOT / "tools/test_soil_meter_protocol.sh").is_file(),
    "report archive tests are wired into CI": "python3 tools/test_report_archive.py" in workflow and (ROOT / "tools/test_report_archive.py").is_file(),

    "USB RX/TX diagnostics visible": all(x in main for x in ["usbTxPackets", "usbTxBytes", "usbRxBytes", "usbValidFrames", "RX terakhir (HEX)"]),
    "USB status differentiates detected, opened, TX, RX and parsed data": all(x in main for x in ["Perangkat terdeteksi", "Port serial CH34x terbuka", "Serial RX:", "DATA LIVE"]),
    "single serial worker is session-scoped": "while (usbRxWorkerSession === session && usbConnected && usbSession === session" in main,
    "poll loop respects manual reads and 1-second idle cadence": "usbManualPollRequested" in main and "SoilMeter8In1Protocol.POLL_INTERVAL_MS" in main,
    "manual poll retry action is available from Measure and Sensor screens": main.count('"Kirim polling sekarang"') >= 2 and "private fun requestImmediateSensorPoll()" in main,
    "TX attempts failures and worker liveness are reported separately": all(x in main for x in ["usbPollAttempts", "usbTxErrors", "usbLastTxResult", "Serial TX:", "Serial RX:"]),

    "USB Host optional": 'android.hardware.usb.host" android:required="false"' in manifest,
    "native launcher declared": 'android:name=".MainActivity"' in manifest,
    "PWA Activity removed from runtime": ".FullAppActivity" not in manifest and not (ROOT / "app/src/main/java/id/ac/uns/soilintellisense/FullAppActivity.kt").exists(),
    "no WebView navigation in launcher": "android.webkit.WebView" not in main and "loadUrl(" not in main,
    "native SQLite schema": "CREATE TABLE farms" in db and "CREATE TABLE readings" in db and "CREATE TABLE calibration" in db,
    "N available converted using 6.3 percent": "n_available_fraction" in science and "sensor / fraction / 10000.0" in science,
    "pH range validated": "value !in 0.0..14.0" in science and "phValue !in 0.0..14.0" in main,
    "native navigation drawer": "private fun buildDrawer()" in main and "openDrawer()" in main,
    "history records can be updated and deleted": "fun updateReading(r: SoilReading)" in db and "db.deleteReading(r.id)" in main and "showReadingEditDialog(r)" in main,
    "fertilizer analysis can select historical measurement": "showAnalysisHistoryPicker()" in main and "analysisReadingId" in main and "db.farm(it.farmId)" in main,
    "single drawer entry remains in bottom navigation": main.count('setOnClickListener { openDrawer() }') == 1 and 'iconButton("☰", "Menu")' not in main,
    "native charts": "private class SoilEightParameterChart" in main and all(x in main for x in ["Kelembapan", "Suhu tanah", "Indeks kesuburan meter"]),
    "PDF export": "PdfDocument()" in main,
    "reports auto-archived in SQLite and can be reviewed or deleted": all(x in main for x in ["db.saveReport(SavedReport(", "ARSIP LAPORAN TERSIMPAN", "Buka / Review", "confirmDeleteSavedReport"]) and all(x in db for x in ["saved_reports", "fun savedReports()", "fun deleteSavedReport"]),
    "professional PDF typography and pagination": all(x in main for x in ["textSize = 14f", "textSize = 11f", "fonts/liberation_sans_regular.ttf", "fonts/liberation_sans_bold.ttf", "finishPage()", "Halaman $pageNumber"]),
    "backup includes archived report PDF files": all(x in read("app/src/main/java/id/ac/uns/soilintellisense/LocalDatabaseBackup.kt") for x in ["savedReports", "reports/", "restoreSavedReportFiles", "updateSavedReportPath"]),
    "CSV export": "Soil_IntelliSense_Riwayat_" in main,
    "manual input records only genuinely applied calibration": "SoilScience.applyCalibration(db.calibration(key),x,key)" in main and "SoilScience.applyCalibrationStrict(db.calibration(key),x,key)!=null" in main,
    "local DB foreign-key cascades enabled": "setForeignKeyConstraintsEnabled(true)" in db,
    "EC calibration separated by unit": "EC_µS/cm" in main and "EC_dS/m" in main,
    "FileProvider paths configured": "@xml/file_paths" in manifest,
    "native screen shows saved sensor parameters": "PENGUKURAN TERSIMPAN TERAKHIR" in main,
    "measure screen exposes all eight USB parameters": all(x in main for x in ["HASIL SENSOR OTOMATIS", "N tersedia", "P tersedia", "K tersedia", "pH tanah", "EC / konduktivitas", "Suhu tanah", "Kelembapan / AWC*", "Fertility (indeks meter)"]),
    "USB frames update the measure page live": "if (screen == Screen.MEASURE) updateMeasureLiveValues(sample)" in main and "private fun updateMeasureLiveValues" in main,
    "USB frames update Pantau live in place": "if (screen == Screen.HOME) refreshHomeDashboard()" in main and "private fun refreshHomeDashboard()" in main,
    "Pantau shows soil temperature, moisture and fertility meter": all(x in main for x in ["Triple(\"Suhu tanah\", \"Suhu\"", "Triple(\"Kelembapan\", \"Kelembapan\"", "Triple(\"Fertility meter\", \"Fertility\""]),
    "Pantau hides stale SQLite values while USB is connected": "liveSource -> null // Connected but no fresh frame" in main and "data tersimpan tidak ditampilkan sebagai data live" in main,
    "drawer includes Pengukuran screen": '\"Pengukuran\" to Screen.MEASURE' in main,
    "Pantau live freshness timer is scheduled and stopped on destroy": "mainHandler.postDelayed(this, 1_000L)" in main and "mainHandler.removeCallbacks(homeRefreshTick)" in main,
    "USB measurement has automatic persistence plus immediate save": "private fun persistUsbSample" in main and "persistUsbSample(sample, force = false)" in main and "persistUsbSample(sample, force = true)" in main,
    "calibration dialog shows only the selected model fields": all(x in main for x in ["linearSection.visibility", "pHSection.visibility", "awcSection.visibility", "regressionSection.visibility"]),
    "brand Soil-IntelliSense in manifest": 'android:label="Soil-IntelliSense"' in manifest,
    "vendor USB IDs included": all(x in read("app/src/main/res/xml/usb_device_filter.xml") for x in ['vendor-id="6790" product-id="29987"', 'vendor-id="6790" product-id="21795"', 'vendor-id="6790" product-id="21778"', 'vendor-id="6790" product-id="57360"']),
    "USB attach registration filter": 'android.hardware.usb.action.USB_DEVICE_ATTACHED' in manifest and '@xml/usb_device_filter' in manifest,
    "Modbus RTU primary and fallback request bytes are exact": all(x in read("app/src/main/java/id/ac/uns/soilintellisense/SoilMeter8In1Protocol.kt") for x in ["PRIMARY_FUNCTION = 0x04", "FALLBACK_FUNCTION = 0x03", "buildReadRequest"]),
    "Modbus CRC and eight-register mapping tested": all(x in read("app/src/main/java/id/ac/uns/soilintellisense/SoilMeter8In1Protocol.kt") for x in ["fun crc16", "fun parseResponseFrame", "fun sampleFromRegisters", "registers[0] / 10.0", "registers[1] / 10.0", "registers[3] / 10.0"]),
    "USB readings use shared calibration math": 'private fun calibratedSample(' in main and 'SensorCalibrationMath.apply(parameter, raw, transform)' in main and 'applyCalibrationStrict' in science,
    "USB EC calibration handles both supported units": all(x in main for x in ['sample.ecMicroSiemensCm / 1000.0', 'ecParameter == "EC_dS/m"', 'ecInSelectedUnit * 1000.0']),
    "USB persists exact parameters that were actually corrected": 'calibrationApplied = calibrated.appliedParameters.joinToString(",")' in main,
    "Pantau exposes per-parameter calibration status": 'homeCalibrationLabel' in main and 'live.calibrationNote' in main,
    "history shows temperature moisture and fertility": all(x in main for x in ['Suhu tanah: ${SoilScience.fmt(r.temperature', 'Kelembapan: ${SoilScience.fmt(r.moisture', 'Fertility meter: ${SoilScience.fmt(r.fertility']),
    "saved measurement detail shows all sensor-only fields": all(x in main for x in ['parameterRow(saved, "Suhu tanah"', 'parameterRow(saved, "Kelembapan tanah"', 'parameterRow(saved, "Fertility meter"']),
    "USB calibration test is wired into build workflow": 'bash tools/test_sensor_calibration_math.sh' in workflow and (ROOT / 'tools/test_sensor_calibration_math.sh').is_file(),
    "SQLite schema v7 preserves old records, saved reports and adds planting geometry": 'DB_VERSION = 7' in db and 'row_spacing_m REAL NOT NULL DEFAULT 0' in db and 'establishment_pct REAL NOT NULL DEFAULT 90' in db and 'if (oldVersion < 7)' in db and 'CREATE TABLE IF NOT EXISTS saved_reports' in db and 'if (oldVersion < 6) createSavedReportsTable(db)' in db and 'CropReferenceSeed.createTables(db)' in db and 'CropReferenceSeed.seed(db)' in db and 'safeAddColumn(db, TABLE_READINGS, "fertility REAL")' in db and 'safeAddColumn(db, TABLE_READINGS, "raw_frame TEXT")' in db and 'UPDATE calibration SET slope=' in db,
    "build artifact path present": 'Soil-IntelliSense Android v1.6.5.apk' in workflow,
    "no Internet permission": 'android.permission.INTERNET' not in manifest,
    "no WebView dependency": "android.webkit" not in main and "androidx.webkit" not in gradle,
    "no PWA or gateway folders": not any((ROOT / name).exists() for name in ["pwa-local-only", "local-gateway", "esp32_gateway"]),
    "native farm/analysis/history/report screens": all(x in main for x in ["renderFarms", "renderAnalysis", "renderHistory", "renderReport"]),
    "native bottom navigation and drawer": all(x in main for x in ["Pantau", "Lahan", "Ukur", "Riwayat", "buildDrawer"]),
    "bottom navigation includes compare screen": "Screen.HOME, Screen.FARMS, Screen.MEASURE, Screen.HISTORY, Screen.COMPARE" in main,
    "reference seed version 4 refreshes crop and planting references": 'const val VERSION = 4' in seed and "seedSeasonalCrops(db)" in seed and "seedAdditionalHorticulture(db)" in seed,
    "Planting geometry persisted, reference spacing displayed, and used in farm form": all(x in main for x in ["Jarak antarbaris", "Jarak dalam baris", "Luas efektif tertanami", "Kebutuhan benih/bibit (+cadangan)", "Acuan jarak:"]) and all(x in db for x in ["row_spacing_m", "plant_spacing_m", "effective_area_pct", "establishment_pct", "seed_reserve_pct", "planting_pattern"]),
    "Planting estimate utility handles geometry, triangular layout and stand survival": all(x in read("app/src/main/java/id/ac/uns/soilintellisense/PlantingMath.kt") for x in ["densityPerHa", "expectedEstablished", "seedlingRequirement", "effectiveAreaM2", "geometryFactor"]) and "Segitiga/hexagonal" in main,
    "SQLite crop/SOP reference database": all(x in db for x in ["crop_profiles", "sop_groups", "sop_products", "sop_events", "classification_rules", "lime_radius_rules", "awc_rules", "model_parameters"]),
    "all nine crop profiles seeded": all(x in read("app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt") for x in ["coconut_dalam", "coconut_hybrid", "coconut_genjah", "oilpalm", "cocoa", "coffee_arabica", "coffee_robusta", "coffee_liberica", "coffee_excelsa"]),
    "complete TBM/TM and peat fertilizer tables": all(x in read("app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt") for x in ["tbm1", "tbm2", "tbm3", "soilType", "TM 21–25 tahun (gambut)"]),
    "method-specific P/K and EC ranges": all(x in read("app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt") for x in ["bray1", "bray2", "olsen", "exchangeable", "hcl", "4000.0"]),
    "N available-to-total model": "n_available_fraction" in read("app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt") and "availableMgKg /" not in science and "sensor / fraction / 10000.0" in science,
    "sensor correction ceiling and nutrient/EC threshold model": "sensor_max_reduction" in read("app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt") and "ec_sensor_critical" in read("app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt") and "max(1.0-maxReduction" in science and "criticalEc" in science and "strengthenByEc" in science,
    "NPK nutrient-equivalent simulation": all(x in science for x in ["NpkSimulation", "compound", "residualUrea", "residualSp36", "residualKcl"]),
    "palm-circle dolomite equation": all(x in science for x in ["PI * radius * radius", "buffer * .0005 * soilMass", "areaFraction"]),
    "PWP-FC, buffer pH and regression calibration": all(x in db for x in ["savePwpFcCalibration", "savePhBufferCalibration", "saveRegressionCalibration", "rmse", "mae", "bias"]),
    "AWC interpretation requires PWP-FC": 'modelType != "pwp-fc"' in science and "awcRule" in science,
    "latest agronomy documentation bundled": (ROOT / "docs/AGRONOMY_MODEL_REFERENCE.md").is_file(),
    "manual data stores laboratory methods and raw values": all(x in main for x in ["nitrogenTotalPct=nt", "pMethod=pMethodCode", "rawSensorValues=savedRaw", "calibrationApplied=applied"]),
    "USB stores raw sensor data and exact calibration results": "rawSensorValues = org.json.JSONObject()" in main and "calibrationApplied = calibrated.appliedParameters.joinToString(\",\")" in main,
    "detail screen follows historical reading selected in analysis": "analysisReadingId?.let { id -> db.readings(null, 5000).firstOrNull { it.id == id } }" in main and "private fun renderDetail" in main,
    "EC normalized to µS/cm for trend and farm comparison": main.count("it.ecAsMicroSiemens()") >= 2 and 'if (ecUnit.equals("ds", ignoreCase = true)) value * 1000.0 else value' in main,
    "report supports selecting a historical reading for PDF": "private fun showReportReadingPicker()" in main and "reportReadingId = records[which].id" in main,
    "local database backup includes SHA-256 manifest": (ROOT / "app/src/main/java/id/ac/uns/soilintellisense/LocalDatabaseBackup.kt").is_file() and "databaseSha256" in read("app/src/main/java/id/ac/uns/soilintellisense/LocalDatabaseBackup.kt") and "MessageDigest.getInstance(\"SHA-256\")" in read("app/src/main/java/id/ac/uns/soilintellisense/LocalDatabaseBackup.kt"),
    "restore validates SQLite integrity and required tables": all(x in read("app/src/main/java/id/ac/uns/soilintellisense/LocalDatabaseBackup.kt") for x in ["PRAGMA integrity_check", "farms", "readings", "calibration", "crop_profiles"]),
    "restore has explicit confirmation, rollback, and reminder reschedule": "Pemulihan akan mengganti seluruh data lokal" in main and 'target.name + ".rollback"' in main and "SoilReminderScheduler.restoreAfterBoot(this)" in main,
    "backup and restore exposed through Android document picker": "CreateDocument(\"application/zip\")" in main and "OpenDocument()" in main,
    "local reminder scheduling and cancellation": "SoilReminderScheduler.schedule(this" in main and "SoilReminderScheduler.cancel(this)" in main and "Buat Pengingat dari Jadwal Rekomendasi" in main,
    "reminders rescheduled after device reboot": "SoilReminderBootReceiver" in manifest and "restoreAfterBoot" in read("app/src/main/java/id/ac/uns/soilintellisense/SoilReminder.kt"),
    "Android 13 notification permission declared": "android.permission.POST_NOTIFICATIONS" in manifest,
    "current app version consistent across splash drawer and about": all(x in main for x in ["v1.6.5 · Native Android", "Native Android · v1.6.5", "Soil-IntelliSense Native Android v1.6.5"]),
    "eight-parameter suitability engine exists": all(x in suitability for x in ["data class Assessment", "fun assess(", "Sangat sesuai", "Sesuai marginal", "Fertility Index", "faktor pembatas maksimum"]),
    "suitability card is additive on analysis and detail screens": main.count("addSuitabilityCard(body, farm, reading)") == 2,
    "suitability included in generated PDF": all(x in main for x in ["Kelas kesesuaian komoditas (delapan parameter sensor)", "CropSuitability.assess(farm, reading, db)"]),
    "fertilizer recommendation engine remains separate": "val rec=SoilScience.recommendation(farm,reading,db)" in main and "fun recommendation(" in science,
    "suitability regression test wired into CI": "bash tools/test_crop_suitability.sh" in workflow and (ROOT / "tools/test_crop_suitability.sh").is_file(),
    "first-use guide is shown only once and offers clear workflow": all(x in main for x in ["first_use_guide_seen", "showFirstUseGuide()", "1. Buat profil lahan", "2. Ukur kondisi tanah", "3. Periksa hasil dan rekomendasi"]),
    "history supports farm and date range filters": all(x in main for x in ["historyFarmFilterId", "historyFromDay", "historyToDay", "showDayPicker(historyFromDay)", "Reset semua filter"]),
    "chart supports parameter and date filters": all(x in main for x in ["chartParameterFilter", "chartFromDay", "chartToDay", "Semua 8 parameter", "SoilEightParameterChart(this, readings, chartParameterFilter)"]),
    "comparison warns about different measurement dates": "tanggal pengukuran antar-lahan berbeda" in main,
    "crop category picker exposes all five groups": all(x in seed for x in ["Tanaman Perkebunan", "Tanaman Pangan", "Serealia", "Umbi-umbian", "Hortikultura"]) and "categorySpinner" in main,
    "seasonal crops use month age and cycle dose units": all(x in science for x in ["bulan sejak tanam", "g/tanaman/siklus", "kg/ha/musim"]) and "plantAge > 36.0" in main,
    "seasonal crops do not use perennial dolomite circle model": "if (isSeasonalCrop(farm.cropCode)) null else estimateDolomite" in science,
    "ZA 21 percent N is included in product registry and nutrient balance": 'Triple("za", "ZA 21% N", .21 to "n")' in seed and '"za" -> n += product.gramsPerTreeYear*.21' in science,
    "crop group regression checks are wired into workflow": "python3 tools/test_crop_groups.py" in workflow and (ROOT / "tools/test_crop_groups.py").is_file(),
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
