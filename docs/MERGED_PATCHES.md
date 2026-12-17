# Soil-IntelliSense Android v1.4.3 — native port and USB protocol

The launcher, dashboard, bottom navigation, drawer, measurement form, analysis, recommendations, charts, history, reports, settings, and sensor screens are implemented in native Kotlin Views. The Android manifest does not declare a PWA/WebView Activity and the native UI does not route menu clicks to the hosted PWA.

USB Soil Meter 8-in-1 detection and response decoding follow the supplied `Soil_Detector_1.0.2-2` APK. See [`SOIL_METER_8IN1_USB_PROTOCOL.md`](SOIL_METER_8IN1_USB_PROTOCOL.md) for VID/PID, request payload, response offsets, calibration, validity and physical test requirements.

SQLite version 2 adds the meter's separate `Fertility` value and raw response HEX while preserving records during an in-place database migration. App display branding is **Soil-IntelliSense**; package ID `id.ac.uns.soilintellisense` is a newly branded identity and is not an in-place update of older package IDs. Existing app-private data must be exported or retained separately before replacing an older installation.
