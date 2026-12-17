# Soil-IntelliSense Android v1.4.6 — UX and USB live measurement repair

## Changes

1. The Measure page now contains a live parameter panel for all eight Soil Meter 8-in-1 outputs: N available, P, K, pH, EC, temperature, moisture/AWC, and the vendor fertility index.
2. `onSoilMeterSample()` pushes each decoded USB response to the Measure page without forcing a full screen redraw.
3. Calibrated values are displayed. The existing pH 0–14 validity rule remains enforced; invalid samples are not persisted.
4. A valid sample is stored automatically once per minute when an active farm is selected. An explicit save button is also available for immediate storage.
5. Calibration form is now parameter-aware. Buffer calibration is offered only for pH; PWP–FC only for moisture; two-point and regression options remain available. Irrelevant form sections are hidden.
6. Settings now summarize each saved calibration in a separate compact card.
7. Version is bumped to 1.4.5 / versionCode 151. Package/applicationId is unchanged to preserve update compatibility.

## USB status distinctions

The Measure screen differentiates:
- USB not connected;
- USB connected but no valid 19-byte response received yet;
- live sensor responses received;
- last value retained after disconnect.

This prevents the transport-connected state from being mistaken for confirmed live telemetry.

## Validation scope

Static source checks, agronomy model tests, and the standalone USB protocol decoder tests are run in GitHub Actions. A physical USB OTG test is still necessary to confirm the exact meter revision, CH34x identifier, serial settings, and actual emitted frame stream. A successful source test does not replace testing on the specific phone and sensor.
