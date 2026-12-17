# Soil-IntelliSense Android v1.4.8 — Native UX + USB Live Measurement Repair

## Native app scope
The Android project is native Kotlin/Android Views only. Home/dashboard, farms, measurement, calibration, analysis, fertilizer details, graphs/comparison, history, reports, sensor diagnostics, settings, navigation drawer and bottom navigation are implemented in the Android application. The package has no PWA, WebView, browser runtime, service worker, HTML/CSS/JavaScript frontend, local gateway web server, or ESP32 firmware.

## Reference database delivered
SQLite reference tables are seeded by `CropReferenceSeed.kt`:
- Nine crop profiles: coconut Dalam/Hibrida/Genjah, oil palm, cocoa, coffee Arabica/Robusta/Liberica/Excelsa.
- Fertilizer product nutrient fractions and SOP product records.
- Coconut, cocoa and coffee age-band dose groups; oil-palm TBM event table and TM mineral/peat table.
- Method-specific P and K classifications, EC classes, pH classes, AWC rules, lime-radius rules and model parameters.
- Data for non-species-specific/indicative references remain explicitly flagged; no unsupported cultivar-specific SOP or coffee AWC thresholds are fabricated.

## Mathematical engine delivered
- Sensor N is N-available. Estimated total N = N-available / 0.063; total-N percentage = mg/kg / 10,000.
- Five-class N/P/K/EC and six-class pH interpretation. P and K methods/units are stored with each record. pH raw and calibrated output is constrained to 0–14.
- Sensor correction only reduces carrier-product N/P/K doses; factor = max(0.70, min(1, critical/value)) above the configured working threshold. No sensor-driven increase; EC and pH are not NPK multipliers.
- Single-fertilizer nutrient equivalents are calculated first. NPK complex fertilizer is a limiting-nutrient substitution simulation, with residual Urea/SP-36/KCl returned separately. The SOP product list remains primary.
- Dolomite uses a target pH of 6.5 and only the assumed treated plant circle/piringan (radius crop/age dependent), topsoil depth 30 cm, buffer, bulk density and CCE. SOP TBM dolomite is displayed separately to avoid double-counting.
- Calibration models: linear two-point, certified pH buffer points, PWP–FC AWC normalization, and regression trained on >=5 pairs with >=3 independent validation pairs. RMSE/MAE/bias are stored. Models are constrained to training/calibration ranges and valid output ranges.
- AWC triggers are enabled only after PWP–FC calibration. Coffee has no unvalidated AWC threshold.

## Database upgrade
SQLite schema is version 5 and reference seed is version 2. Upgrade creates/refreshes reference tables without deleting the operational farms, readings, calibration or settings tables. Reference reseeding is limited to the reference tables owned by `CropReferenceSeed`.

## USB Soil Meter 8-in-1
CH340/CH341 USB Host IDs, permission, registration, poll request, vendor response parsing, eight fields, raw frame diagnostics and per-parameter calibration are included. The serial default is 9600, 8-N-1 pending confirmation on physical equipment. Decoder tests cover request bytes, fields/scales, invalid pH, fragmented and consecutive frames.

## Validation performed in this environment
- Native preflight: 77 static checks and 6 XML files pass.
- Agronomy model test: 18 numeric/source assertions pass.
- USB protocol test: exact vendor command, response decoder, fragmented/consecutive/noisy-frame resynchronization pass.
- WCH transport test: simulated vendor-interface selection, CH34x initialization, TX/RX bulk path, release, and missing-endpoint handling pass.
- Calibration pipeline test: 10 numerical assertions pass (linear, pH buffer, PWP–FC, EC in µS/cm and dS/m, Fertility, disabled/out-of-range behavior, invalid corrected pH, and missing calibration).
- `SoilScience.kt` and `CropReferenceSeed.kt` compile with local Android API stubs; this is not a complete Android Gradle build.
- Python test/preflight scripts compile.

## Explicit remaining validation
No Android SDK/Gradle build was run in this environment, so no installable APK is claimed. The Kotlin Android app source has not been fully compiled after the v1.4.8 UI changes. A real USB meter/OTG hardware test is still required to confirm serial framing, baud/parity/stop bits, and decoded values against the vendor app on the same sensor. SOPs marked provisional or proxy must be locally reviewed against soil/leaf analysis, the applicable local cultivation SOP and production targets before field use.


## GitHub Actions compile fixes (after run 50113613609)

- Warnings list used `it` inside a `let { w -> ... }` scope; changed to the named `w` receiver and explicit `warning` item.
- Farm crop spinner attempted to call `n(age)` outside the local function's scope; now parses the age EditText locally with comma-decimal support.
- SQLite reference accessors returning internal reference data classes are now `internal`, resolving Kotlin visibility diagnostics without widening model visibility.
- These are compile-scope/visibility fixes carried forward from v1.4.4. v1.4.8 adds an explicit calibration transform shared by the USB path and SoilScience manual-entry helper. The transform only corrects values inside the saved calibration domain and only if the output is physically valid. The database schema and vendor USB protocol bytes remain unchanged.


## Pantau and drawer changes v1.4.8

- Home dashboard reads the current USB sample if the last valid frame arrived within 5 seconds.
- When USB is connected but frames stop, the dashboard blanks sensor values and clearly says it is waiting rather than reusing stored records.
- When USB is disconnected, the last persisted measurement appears with its saved timestamp.
- Temperature, soil moisture and the separate fertility-meter index are visible on Pantau.
- Drawer contains an explicit Pengukuran destination and scrolls on shorter phone screens.
- Bottom navigation is enabled on Pantau, Lahan, Ukur, Riwayat and Grafik/Perbandingan.

## Calibration and history audit v1.4.8

- Each live USB frame is decoded, calibrated parameter-by-parameter, then sent to Ukur, Pantau, sensor diagnostics and SQLite. Pantau recalculates from the current raw sample using the current saved calibration each refresh; it does not read the last database row while USB is actively receiving.
- SQLite stores the corrected result in parameter columns and preserves original sensor values in `raw_sensor_json`. `calibration_applied` records only parameters that were actually corrected for that reading.
- Configured-but-disabled or out-of-domain calibration does not silently extrapolate; raw value remains visible and the status explains the skip reason.
- USB EC is natively µS/cm. When calibration exists only in dS/m, the app converts µS/cm to dS/m before correction and converts the corrected value back to µS/cm for storage/display. An enabled µS/cm calibration takes priority when both units are configured.
- History and saved-measurement detail show soil temperature, soil moisture and the separate Fertility meter index. Existing database columns support these fields; schema migration is not required.


## USB transport repair v1.4.8

The USB transport was changed to native WCH CH34x control/bulk transfers. The old forced `Ch34xSerialDriver` probe is removed. Actual interface selection strictly requires the vendor WCH serial descriptor `FF/01/02` and its Bulk IN/OUT endpoints; serial initialization is 9600 8-N-1. Poll TX, RX byte count, raw RX HEX, valid response frames and resynchronization drops are displayed in the Sensor and Measure screens. Cold-start enumeration now also checks devices already attached before Activity creation.

The exact 48-byte vendor polling command remains unchanged and matches the command in the vendor APK; the 19-byte response mapping remains unchanged. This sensor protocol is proprietary and not a Modbus register map. Source-level tests passed, but physical USB RX and Gradle APK build remain unverified.
