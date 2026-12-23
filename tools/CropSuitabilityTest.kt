package id.ac.uns.soilintellisense

fun main() {
    val db = SoilIntelliSenseLocalDb()
    val base = SoilReading()
    SoilScience.activeReading = base
    val palm = CropSuitability.assess(FarmRecord("oilpalm"), base, db)
    check(palm.rows.size == 8) { "Should always expose eight sensor parameters" }
    check(palm.assessedCount == 5) { "Only N/P/K, pH and EC have crop thresholds for this profile" }
    check(palm.provisionalLevel == CropSuitability.Level.S1) { "Moderate N/K, high P and optimal pH/EC should give provisional S1" }
    check(palm.finalLevel == null) { "Final class must remain unavailable until all eight criteria exist" }
    check(palm.rows.count { it.level == null } == 3) { "Moisture, soil temperature and Fertility Index must not use invented criteria" }

    val limitingReading = base.copy(pClass = "Rendah")
    SoilScience.activeReading = limitingReading
    val limiting = CropSuitability.assess(FarmRecord("oilpalm"), limitingReading, db)
    check(limiting.provisionalLevel == CropSuitability.Level.S3) { "Most limiting nutrient must determine provisional class" }
    check(limiting.limitingParameters.contains("P tersedia")) { "P should be reported as limiting" }

    val highSalinity = base.copy(ec = 2.3, ecUnit = "ds")
    SoilScience.activeReading = highSalinity
    val cacao = CropSuitability.assess(FarmRecord("cocoa"), highSalinity, db)
    check(cacao.rows.first { it.name == "EC sensor" }.level == CropSuitability.Level.N) { "Cacao EC above N limit should classify N" }

    SoilScience.activeReading = base
    val hybrid = CropSuitability.assess(FarmRecord("coconut_hybrid"), base, db)
    check(hybrid.source.contains("Kelapa")) { "Hybrid coconut may only use explicit general coconut table" }
    check(hybrid.note.contains("varietas hibrida")) { "Hybrid coconut limitation must be disclosed" }

    val unknown = CropSuitability.assess(FarmRecord("chili_rawit"), base, db)
    check(unknown.provisionalLevel == null && unknown.assessedCount == 0) { "Unsupported crop must not inherit red chili profile" }
    check(unknown.rows.all { it.level == null }) { "Unknown crop profile must not classify any parameter" }

    val invalidPh = base.copy(ph = 15.0)
    SoilScience.activeReading = invalidPh
    val invalid = CropSuitability.assess(FarmRecord("oilpalm"), invalidPh, db)
    check(invalid.rows.first { it.name == "pH tanah" }.level == null) { "Invalid pH outside 0-14 must not be classified" }

    println("PASS crop suitability: 8 parameters, maximum limiting factor, crop-specific profiles, non-invented gaps")
}
