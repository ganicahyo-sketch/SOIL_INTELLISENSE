package id.ac.uns.soilintellisense

data class FarmRecord(val cropCode: String)
data class SoilReading(
    val nitrogen: Double? = 10.0,
    val phosphorus: Double? = 10.0,
    val potassium: Double? = 100.0,
    val ph: Double? = 6.0,
    val ec: Double? = 1000.0,
    val ecUnit: String = "us",
    val moisture: Double? = 55.0,
    val temperature: Double? = 25.0,
    val fertility: Double? = 500.0,
    val pMethod: String = "sensor",
    val kMethod: String = "sensor",
    val nClass: String = "Sedang",
    val pClass: String = "Tinggi",
    val kClass: String = "Sedang"
)
class SoilIntelliSenseLocalDb
object SoilScience {
    data class NutrientAssessment(val availableMgKg: Double?, val estimatedTotalPct: Double?, val classLabel: String, val source: String, val note: String)
    data class ClassResult(val label: String)
    fun nitrogenAssessment(r: SoilReading?, db: SoilIntelliSenseLocalDb) = NutrientAssessment(r?.nitrogen, null, r?.nClass ?: "Belum tersedia", "sensor", "")
    fun phosphorusClass(v: Double?, method: String, db: SoilIntelliSenseLocalDb) = ClassResult(dbg(v, method))
    fun potassiumClass(v: Double?, method: String, db: SoilIntelliSenseLocalDb) = ClassResult(kbg(v, method))
    private fun dbg(v: Double?, m: String) = activeReading?.pClass ?: "Belum tersedia"
    private fun kbg(v: Double?, m: String) = activeReading?.kClass ?: "Belum tersedia"
    var activeReading: SoilReading? = null
    fun moistureClass(r: SoilReading?, f: FarmRecord, db: SoilIntelliSenseLocalDb) = ClassResult("Optimal")
    fun fmt(v: Double?, digits: Int = 1): String = v?.let { "% .${digits}f".format(it).trim() } ?: "—"
    fun cropLabel(c: String, db: SoilIntelliSenseLocalDb) = c
}
