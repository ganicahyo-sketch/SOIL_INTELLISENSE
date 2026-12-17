# Soil-IntelliSense Android v1.4.4 — Full Native + Agronomy Complete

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
- Native preflight: 51 static checks and 6 XML files pass.
- Agronomy model test: 18 numeric/source assertions pass.
- USB protocol test: request and response decoder tests pass.
- `SoilScience.kt` and `CropReferenceSeed.kt` compile with local Android API stubs; this is not a complete Android Gradle build.
- Python test/preflight scripts compile.

## Explicit remaining validation
No Android SDK/Gradle build was run in this environment, so no installable APK is claimed. A real USB meter/OTG hardware test is still required to confirm serial framing, baud/parity/stop bits, and decoded values against the vendor app on the same sensor. SOPs marked provisional or proxy must be locally reviewed against soil/leaf analysis, the applicable local cultivation SOP and production targets before field use.


## GitHub Actions compile fixes (after run 50113613609)

- Warnings list used `it` inside a `let { w -> ... }` scope; changed to the named `w` receiver and explicit `warning` item.
- Farm crop spinner attempted to call `n(age)` outside the local function's scope; now parses the age EditText locally with comma-decimal support.
- SQLite reference accessors returning internal reference data classes are now `internal`, resolving Kotlin visibility diagnostics without widening model visibility.
- These are compile-scope/visibility fixes only; agronomy equations, database schema, USB protocol, and UI layout are unchanged.
