package id.ac.uns.soilintellisense

private fun spec(
    enabled: Boolean = true,
    model: String = "linear-two-point",
    rawLow: Double = 0.0,
    valueHigh: Double = 200.0,
    rawHigh: Double = 100.0,
    slope: Double = 2.0,
    intercept: Double = 0.0,
    minX: Double = 0.0,
    maxX: Double = 100.0
) = CalibrationTransformSpec(enabled, model, rawLow, valueHigh, rawHigh, slope, intercept, minX, maxX)

fun main() {
    val linear = SensorCalibrationMath.apply("N", 50.0, spec())
    check(linear.applied && linear.value == 100.0) { "Linear two-point calibration not applied: $linear" }

    val humidity = SensorCalibrationMath.apply("Kelembapan", 50.0,
        spec(model = "pwp-fc", rawLow = 20.0, rawHigh = 80.0, minX = 20.0, maxX = 80.0))
    check(humidity.applied && kotlin.math.abs((humidity.value ?: -1.0) - 50.0) < 1e-9) { "PWP-FC calibration failed: $humidity" }

    val ph = SensorCalibrationMath.apply("pH", 3.0,
        spec(model = "ph-buffer", rawLow = 2.0, rawHigh = 4.0, valueHigh = 7.0, minX = 2.0, maxX = 4.0))
    check(ph.applied && kotlin.math.abs((ph.value ?: -1.0) - 5.5) < 1e-9) { "pH buffer calibration failed: $ph" }

    val fertility = SensorCalibrationMath.apply("Fertility", 40.0,
        spec(slope = 1.5, intercept = 5.0, minX = 0.0, maxX = 100.0))
    check(fertility.applied && fertility.value == 65.0) { "Fertility calibration failed: $fertility" }

    val ecDsm = SensorCalibrationMath.apply("EC_dS/m", 1.2,
        spec(slope = 1.5, intercept = 0.1, minX = 0.0, maxX = 5.0))
    check(ecDsm.applied && kotlin.math.abs((ecDsm.value ?: -1.0) - 1.9) < 1e-9) { "EC dS/m calibration failed: $ecDsm" }

    val ecUs = SensorCalibrationMath.apply("EC_µS/cm", 1200.0,
        spec(slope = 1.5, intercept = 100.0, minX = 0.0, maxX = 5000.0))
    check(ecUs.applied && ecUs.value == 1900.0) { "EC µS/cm calibration failed: $ecUs" }

    val outside = SensorCalibrationMath.apply("N", 101.0, spec())
    check(!outside.applied && outside.value == 101.0 && outside.status == "di luar rentang kalibrasi") {
        "Out-of-domain raw fallback must be explicit: $outside"
    }

    val disabled = SensorCalibrationMath.apply("N", 50.0, spec(enabled = false))
    check(!disabled.applied && disabled.value == 50.0 && disabled.status == "kalibrasi nonaktif") {
        "Disabled calibration should leave raw value: $disabled"
    }

    val invalidPh = SensorCalibrationMath.apply("pH", 50.0,
        spec(slope = 1.0, intercept = 0.0, minX = 0.0, maxX = 100.0))
    check(!invalidPh.applied && invalidPh.value == 50.0 && invalidPh.status == "hasil koreksi di luar batas parameter") {
        "Out-of-range corrected pH must not be marked calibrated: $invalidPh"
    }

    val noCalibration = SensorCalibrationMath.apply("K", 33.0, null)
    check(!noCalibration.applied && noCalibration.value == 33.0)

    println("PASS: 10 calibration pipeline assertions (linear, PWP-FC, pH buffer, EC in both units, fertility, out-of-domain, disabled, invalid corrected pH, no calibration).")
}
