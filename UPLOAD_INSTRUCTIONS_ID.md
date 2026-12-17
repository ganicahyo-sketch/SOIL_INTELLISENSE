# Petunjuk menerapkan Soil-IntelliSense Android v1.4.8

1. Extract `Soil-IntelliSense_GitHub_USB_Transport_Fix_Overlay_v1.4.8.zip`.
2. Upload/replace all files from the overlay to the repository root, preserving their relative paths. Include hidden `.github` directory.
3. Commit and push to branch `main`.
4. Run workflow **Build Soil-IntelliSense Android v1.4.8 (Full Native USB)**.
5. Confirm `:app:assembleDebug` and download artifact `Soil-IntelliSense-Android-v1.4.8`.

Files changed include:
- `app/src/main/java/id/ac/uns/soilintellisense/MainActivity.kt`
- `app/src/main/java/id/ac/uns/soilintellisense/SoilMeter8In1Protocol.kt`
- `app/src/main/java/id/ac/uns/soilintellisense/WchCh34xUsbSession.kt` (new)
- `app/build.gradle.kts`
- `settings.gradle.kts`
- `tools/preflight.py`
- `tools/SoilMeterProtocolTest.kt`
- `tools/test_wch_usb_session.sh` dan `tools/usbtest/*` (uji transport WCH native)
- `README.md`
- `docs/USB_DIAGNOSTICS_GUIDE_ID.md`
- `NATIVE_PORT_STATUS.md`
- `.github/workflows/build-apk.yml`
- release and USB transport repair documentation

Application ID tetap `id.ac.uns.soilintellisense`; versionName `1.4.8`, versionCode `153`. The USB transport no longer uses the `usb-serial-for-android` dependency.
