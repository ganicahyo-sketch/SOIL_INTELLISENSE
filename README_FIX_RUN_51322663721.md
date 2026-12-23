# Soil-IntelliSense Estate Android v1.6.5 — Fix GitHub Actions Run 51322663721

## Root cause

The `seedAdditionalHorticulture()` function in
`app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt` was missing its
closing brace before `seedClassifications()`. This caused the classification/model
seed methods and the reference data classes declared later in the file to be parsed
inside the wrong scope. The resulting unresolved references in `MainActivity.kt`,
`SoilScience.kt`, and `SoilIntelliSenseLocalDb.kt` were cascading errors.

## Minimal fix

This overlay replaces exactly one file:

`app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt`

No other project files are included. The correction inserts the missing closing
brace immediately after the final `sweet_orange` seed row and before
`seedClassifications()`.

## Apply

1. Back up the Estate repository or create a branch.
2. Extract this ZIP into the repository root.
3. Allow the one file at the same path to be replaced.
4. Commit and push to `main` (or open a pull request).
5. Run `.github/workflows/build-apk.yml` again.

Do not apply this overlay to Soil-IntelliSense Agro. Do not delete or replace other
files or folders.

## Verification performed

- Original file matched the blob from run commit `6421b9c207c8c1e653843c87232f5ab45ce7d69cca25f601233604b370f0d5a7`.
- The patched `CropReferenceSeed.kt` passed a standalone Kotlin compile/type check with Android SQLite/JSON API stubs.
- A full Android Gradle APK build was not run in this environment; rerun GitHub Actions after applying the overlay.
