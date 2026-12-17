package id.ac.uns.soilintellisense

/** Immutable calibration coefficients detached from Android/SQLite for deterministic testing. */
internal data class CalibrationTransformSpec(
    val enabled: Boolean,
    val modelType: String,
    val rawLow: Double,
    val valueHigh: Double,
    val rawHigh: Double,
    val slope: Double,
    val intercept: Double,
    val minX: Double,
    val maxX: Double
)

internal data class CalibrationTransformOutcome(
    val value: Double?,
    val applied: Boolean,
    val status: String
)

/** One calibration contract shared by live USB, saved readings and manual-entry conversion. */
internal object SensorCalibrationMath {
    fun apply(parameter: String, raw: Double, calibration: CalibrationTransformSpec?): CalibrationTransformOutcome {
        if (!raw.isFinite()) return CalibrationTransformOutcome(null, false, "nilai mentah tidak valid")
        if (calibration == null) return CalibrationTransformOutcome(raw, false, "tanpa kalibrasi")
        if (!calibration.enabled) return CalibrationTransformOutcome(raw, false, "kalibrasi nonaktif")
        if (raw < calibration.minX || raw > calibration.maxX) {
            return CalibrationTransformOutcome(raw, false, "di luar rentang kalibrasi")
        }
        val span = calibration.rawHigh - calibration.rawLow
        if (!span.isFinite() || kotlin.math.abs(span) < 1e-12) {
            return CalibrationTransformOutcome(raw, false, "titik kalibrasi tidak valid")
        }
        val corrected = when (calibration.modelType) {
            "pwp-fc" -> (raw - calibration.rawLow) * 100.0 / span
            "ph-buffer" -> 4.0 + (raw - calibration.rawLow) * (calibration.valueHigh - 4.0) / span
            else -> calibration.intercept + calibration.slope * raw
        }
        val limits = when (parameter) {
            "Kelembapan" -> 0.0..100.0
            "Suhu" -> -40.0..80.0
            "EC_µS/cm" -> 0.0..20000.0
            "EC_dS/m" -> 0.0..20.0
            "pH" -> 0.0..14.0
            "N", "P", "K", "Fertility" -> 0.0..100000.0
            else -> Double.NEGATIVE_INFINITY..Double.POSITIVE_INFINITY
        }
        if (!corrected.isFinite() || corrected !in limits) {
            return CalibrationTransformOutcome(raw, false, "hasil koreksi di luar batas parameter")
        }
        return CalibrationTransformOutcome(corrected, true, "terkalibrasi")
    }
}
