# Soil Meter USB 8-in-1 — native Android protocol

## Reverse-engineered reference

The implementation follows the USB flow and response parser in the supplied `Soil_Detector_1.0.2-2` APK. The reverse-engineered constants are kept in `SoilMeter8In1Protocol.kt` so they can be tested independently of Android UI code.

## Detection and USB registration

- USB vendor ID: `0x1A86` (decimal `6790`).
- Supported product IDs observed in the vendor app: `0x7523`, `0x5523`, `0x5512`, and `0xE010`.
- Android Host attachment matching is declared in `res/xml/usb_device_filter.xml` and `AndroidManifest.xml`.
- The app enumerates attached devices, checks VID/PID, requests Android USB permission, then opens the CH34x serial driver. Permission and attach/detach broadcasts are handled natively.

The source app's default baud rate is 9600. The native serial session uses 9600, 8 data bits, no parity, and 1 stop bit. The 8-N-1 setting is an implementation default and should be checked against the physical unit's configuration menu if a meter allows changing serial settings.

## Poll command

The vendor APK's recurring polling task sends the following 48-byte command once per second:

```text
5A A5 2F 12
00 00 00 01 00 02 00 03 00 04 00 05 00 06 00 07
00 08 00 09 00 10 00 11 00 12 00 13 00 14
09 15 09 16 09 17 09 18 09 19 09 20 D2 C9
```

This is a device-specific command, not a standard Modbus RTU request.

## Response layout

The vendor response handler accepts exactly 19 bytes and reads 16-bit unsigned big-endian fields at these offsets:

| Bytes | Meaning | Scale/unit |
|---|---|---|
| 3–4 | Moisture | ÷ 10, % |
| 5–6 | Temperature | ÷ 10, °C |
| 7–8 | EC / Conductivity | raw integer, µS/cm |
| 9–10 | pH | ÷ 10 |
| 11–12 | N | raw integer, mg/kg; Soil-IntelliSense records as N-tersedia |
| 13–14 | P | raw integer, mg/kg |
| 15–16 | K | raw integer, mg/kg |
| 17–18 | Fertility | raw integer, vendor meter index |

The vendor parser checks the 19-byte payload length and uses the offsets above; it does not validate a response magic header. The native parser follows that length-and-offset behavior. The serial accumulator handles fragmented reads by collecting fixed 19-byte response payloads.

`Fertility` is preserved as a sensor field in its own SQLite column. It is not substituted for the Soil-IntelliSense agronomic fertility assessment. N stays as N-tersedia; the existing SoilScience layer estimates N-total using the project's configured 6.3% operational fraction.

## Calibration, validity, and storage

Saved two-point calibrations are applied to N, P, K, pH, EC in µS/cm, temperature, and moisture. `Fertility` remains the vendor meter's original raw index because it is not a Soil-IntelliSense agronomic input. The app rejects storage when raw pH is outside 0–14 or the calibrated pH is outside 0–14. A valid active farm is required for local persistence. To prevent database flooding, USB readings are saved at most once per minute while the live UI can refresh every poll.

SQLite database version 2 adds `fertility` and `raw_frame` fields to `readings`; upgrade uses `ALTER TABLE`, preserving existing farm profiles, readings, and calibration values.

## Validation limits

The APK was inspected statically. The request bytes, response length, field offsets, scales, and USB VID/PID set were recovered from its code. A physical meter and USB OTG cable are still required to verify endpoint compatibility, the physical unit's line configuration, live response timing, and numeric plausibility on-device. In particular, verify that the specific unit returns the expected 19-byte payload over CH34x serial before relying on agronomic recommendations.
