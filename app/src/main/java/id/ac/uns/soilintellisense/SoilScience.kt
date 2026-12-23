package id.ac.uns.soilintellisense

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min

/** Native agronomy engine. Reference rows are read from bundled SQLite seed tables; calculations run entirely in Kotlin. */
object SoilScience {
    data class ClassResult(val label: String, val note: String = "", val source: String = "")
    data class NutrientAssessment(val availableMgKg: Double?, val estimatedTotalPct: Double?, val classLabel: String, val source: String, val note: String)
    data class ProductDose(
        val name: String, val gramsPerTreeYear: Double, val note: String = "",
        val productCode: String = "", val nutrientElement: String? = null,
        val originalGramsPerTreeYear: Double = gramsPerTreeYear, val correctionFactor: Double = 1.0
    )
    data class TbmEventDose(val monthAfterPlanting: Int, val products: List<ProductDose>, val method: String)
    data class NpkSimulation(
        val grade: String, val compoundGramsPerTreeYear: Double,
        val residualUrea: Double, val residualSp36: Double, val residualKcl: Double,
        val singleUreaEquivalent: Double, val singleSp36Equivalent: Double, val singleKclEquivalent: Double,
        val note: String
    )
    data class LimeEstimate(
        val kgPerTree: Double?, val kgPerHa: Double?, val fieldKg: Double?, val radiusM: Double,
        val areaM2: Double, val soilMassKg: Double, val areaFractionPct: Double,
        val targetPh: Double, val bufferCapacity: Double, val bulkDensity: Double,
        val depthCm: Double, val cce: Double, val note: String
    )
    data class FactorDetail(val element: String, val sensorValue: Double?, val criticalValue: Double, val factor: Double, val reductionPct: Double, val reason: String)
    data class Recommendation(
        val ageLabel: String, val source: String, val method: String, val schedule: String,
        val splitsPerYear: Int?, val products: List<ProductDose>, val dolomiteKgPerTree: Double?, val note: String,
        val originalProducts: List<ProductDose> = emptyList(), val events: List<TbmEventDose> = emptyList(),
        val factors: List<FactorDetail> = emptyList(), val npkSimulation: NpkSimulation? = null,
        val lime: LimeEstimate? = null, val targetNGrams: Double = 0.0,
        val targetP2o5Grams: Double = 0.0, val targetK2oGrams: Double = 0.0,
        val sopDolomiteGramsPerTree: Double = 0.0, val warnings: List<String> = emptyList()
    )

    private fun cuts(db: SoilIntelliSenseLocalDb?, parameter: String, method: String, fallback: List<Double>): List<Double> =
        db?.classificationRule(parameter, method)?.cuts ?: fallback

    private fun classify(value: Double?, rule: SoilClassRule?, fallbackCuts: List<Double>, fallbackLabels: List<String> = FIVE): String {
        if (value == null || !value.isFinite()) return "Belum tersedia"
        val c = rule?.cuts ?: fallbackCuts
        val labels = rule?.labels ?: fallbackLabels
        val index = c.indexOfFirst { value <= it }.let { if (it < 0) c.size else it }
        return labels.getOrNull(index) ?: "Belum tersedia"
    }

    private val FIVE = listOf("Sangat rendah", "Rendah", "Sedang", "Tinggi", "Sangat tinggi")
    private val PH_LABELS = listOf("Sangat masam", "Masam", "Agak masam", "Netral", "Agak alkalis", "Alkalis")

    fun nitrogenAssessment(reading: SoilReading?, db: SoilIntelliSenseLocalDb? = null): NutrientAssessment {
        if (reading == null) return NutrientAssessment(null, null, "Belum tersedia", "", "Tidak ada data pengukuran.")
        val sensor = reading.nitrogen?.takeIf { it.isFinite() && it >= 0.0 }
        val labTotal = reading.nitrogenTotalPct?.takeIf { it.isFinite() && it >= 0.0 }
        val fraction = db?.modelParameter("n_available_fraction", .063) ?: .063
        val available = when { sensor != null -> sensor; labTotal != null -> labTotal * 10000.0 * fraction; else -> null }
        val totalPct = when { labTotal != null && sensor == null -> labTotal; sensor != null -> sensor / fraction / 10000.0; else -> null }
        val label = classify(totalPct, db?.classificationRule("N", "sensor"), listOf(.1,.2,.5,.75))
        val source = if (sensor != null) "Sensor · N-tersedia" else if (labTotal != null) "Laboratorium · N-total" else ""
        val note = "N sensor diperlakukan sebagai N-tersedia. N-total estimasi (mg/kg) = N-tersedia / ${fmt(fraction)}; persen berat = hasil / 10.000. Fraksi ${fmt(fraction * 100, 1)}% adalah asumsi operasional, bukan koefisien universal."
        return NutrientAssessment(available, totalPct, label, source, note)
    }

    fun nitrogenClass(availableMgKg: Double?, db: SoilIntelliSenseLocalDb? = null): ClassResult {
        val frac = db?.modelParameter("n_available_fraction", .063) ?: .063
        val totalPct = availableMgKg?.takeIf { it >= 0 && it.isFinite() }?.div(frac * 10000.0)
        val rule = db?.classificationRule("N", "sensor")
        return ClassResult(classify(totalPct, rule, listOf(.1,.2,.5,.75)), "N sensor dianggap N-tersedia; N-total estimasi = N-tersedia / 0,063 / 10.000 menjadi persen berat tanah.", "Ambang kelas berdasarkan N-total estimasi (%)")
    }

    fun phosphorusClass(value: Double?, method: String = "sensor", db: SoilIntelliSenseLocalDb? = null): ClassResult {
        val key = method.ifBlank { "sensor" }
        val fallback = when (key) { "bray2" -> listOf(10.0,15.0,25.0,35.0); "olsen" -> listOf(4.4,10.9,19.6,26.2); else -> listOf(4.4,6.6,11.0,15.3) }
        val rule = db?.classificationRule("P", key)
        return if (rule == null && key !in listOf("sensor","bray1","bray2","olsen")) ClassResult("Metode tidak dikenal", "Periksa metode dan satuan analisis.")
        else ClassResult(classify(value, rule, fallback), when(key) { "sensor" -> "Kelas indikatif sensor memakai referensi P-Bray I basis unsur P; bukan hasil ekstraksi laboratorium."; "bray1" -> "Interpretasi P-Bray I basis unsur P."; "bray2" -> "Batas operasional Bray II; sesuaikan dengan SOP laboratorium."; else -> "Interpretasi P-Olsen basis unsur P." }, "Metode: $key")
    }

    fun potassiumClass(value: Double?, method: String = "sensor", db: SoilIntelliSenseLocalDb? = null): ClassResult {
        val key = method.ifBlank { "sensor" }
        val fallback = when (key) { "exchangeable" -> listOf(.1,.2,.5,1.0); "hcl" -> listOf(10.0,20.0,40.0,60.0); else -> listOf(39.1,78.2,195.5,391.0) }
        val rule = db?.classificationRule("K", key)
        return if (rule == null && key !in listOf("sensor","exchangeable","hcl")) ClassResult("Metode tidak dikenal", "Periksa metode dan satuan analisis.")
        else ClassResult(classify(value, rule, fallback), when(key) { "sensor" -> "Kelas sensor proksi K-dd terkonversi mg/kg K; bukan hasil NH₄OAc."; "exchangeable" -> "K-dd menurut metode NH₄OAc dalam cmol(+)/kg."; else -> "Ekstrak HCl 25%, dilaporkan sebagai K₂O mg/100 g." }, "Metode: $key")
    }

    fun phClass(value: Double?, db: SoilIntelliSenseLocalDb? = null): ClassResult {
        if (value == null || !value.isFinite()) return ClassResult("Belum tersedia", "Masukkan nilai pH.")
        if (value !in 0.0..14.0) return ClassResult("Data tidak valid", "Rentang pH valid 0–14. Nilai di luar rentang ditolak.")
        val rule = db?.classificationRule("pH", "water")
        val label = classify(value, rule, listOf(4.5,5.5,6.5,7.5,8.5), PH_LABELS)
        val note = when(label) {
            "Sangat masam" -> "Evaluasi Al-dd, kejenuhan Al, dan kebutuhan kapur."
            "Masam" -> "Kemasaman dapat meningkatkan risiko Al/Fe dan membatasi ketersediaan P."
            "Agak masam" -> "Target operasional pengapuran Soil-IntelliSense adalah pH 6,5."
            "Netral" -> "pH mendekati netral; periksa keseimbangan hara dan kecocokan komoditas."
            "Agak alkalis" -> "Periksa ketersediaan Fe, Zn, Mn, dan P sebelum pemupukan."
            else -> "Alkalinitas tinggi; jangan aplikasikan dolomit tanpa uji kebutuhan kapur."
        }
        return ClassResult(label, note, "pH air; enam kategori operasional")
    }

    fun ecClass(current: SoilReading?, db: SoilIntelliSenseLocalDb? = null): ClassResult {
        val raw = current?.ec ?: return ClassResult("Belum tersedia", "Masukkan nilai EC dan satuannya.")
        if (!raw.isFinite() || raw < 0) return ClassResult("Data tidak valid", "Nilai EC harus nol atau lebih.")
        val us = if (current.ecUnit == "ds") raw * 1000.0 else raw
        val rule = db?.classificationRule("EC", "sensor")
        val label = classify(us, rule, listOf(500.0,800.0,2000.0,4000.0))
        val fertility = when(label) { "Sangat rendah", "Rendah" -> "Kurang subur"; "Sedang" -> "Subur"; else -> "Sangat subur" }
        val warning = if (label == "Tinggi" || label == "Sangat tinggi") " EC tinggi tetap perlu pemeriksaan salinitas/ion spesifik; jangan otomatis dianggap kondisi ideal." else ""
        return ClassResult("$label · $fertility", "Asumsi operasional Soil-IntelliSense: EC menunjukkan total ion terlarut dengan ion hara dominan; EC tidak mengidentifikasi unsur tertentu. Kelas absolut ini bukan pengukuran N, P, K atau kelas salinitas.$warning", "Rentang operasional sensor µS/cm")
    }

    fun moistureClass(reading: SoilReading?, farm: FarmRecord?, db: SoilIntelliSenseLocalDb? = null): ClassResult {
        val value = reading?.moisture ?: return ClassResult("Belum tersedia", "Belum ada data kelembapan.")
        if (db?.calibration("Kelembapan")?.modelType != "pwp-fc") return ClassResult("Perlu kalibrasi PWP–FC", "Kelembapan mentah tidak dibandingkan langsung dengan ambang AWC. Kalibrasikan titik layu permanen (PWP=0%) dan kapasitas lapang (FC=100%).")
        val rule = farm?.let { db?.awcRule(it.cropCode) }
        if (rule == null) return ClassResult("Rentang AWC belum ditetapkan", "Ambang air tersedia kopi belum diaktifkan karena belum tervalidasi untuk spesies, klon, tanah, akar, dan iklim setempat.")
        val label = when { value < rule.severe -> "Sangat rendah"; value <= rule.trigger -> "Rendah · perlu irigasi"; value < rule.optimal -> "Sedang · pantau"; else -> "Optimal" }
        val note = when(label) { "Sangat rendah" -> "Air tersedia sangat rendah; evaluasi irigasi dan drainase segera."; "Rendah · perlu irigasi" -> "Mencapai ambang irigasi kerja ${fmt(rule.trigger)}% AWC tersisa."; "Sedang · pantau" -> "Air tersedia masih di atas ambang awal irigasi."; else -> "Air tersedia cukup; hindari genangan dan kelebihan irigasi." }
        return ClassResult(label, "$note ${rule.note}", "AWC ternormalisasi dari PWP–FC")
    }

    fun isSeasonalCrop(crop: String): Boolean = CropReferenceSeed.isSeasonalCrop(crop)
    fun ageUnitLabel(crop: String): String = if (isSeasonalCrop(crop)) "bulan sejak tanam" else "tahun"
    fun dosePerPlantUnit(crop: String): String = if (isSeasonalCrop(crop)) "g/tanaman/siklus" else "g/pohon/tahun"
    fun dosePerHaUnit(crop: String): String = if (isSeasonalCrop(crop)) "kg/ha/musim" else "kg/ha/tahun"
    fun ageDisplay(farm: FarmRecord): String = "${fmt(farm.plantAge, 1)} ${ageUnitLabel(farm.cropCode)}"

    fun population(crop: String, db: SoilIntelliSenseLocalDb? = null): Double = db?.cropProfile(crop)?.population ?: when(crop) {
        "coconut_dalam", "coconut", "oilpalm" -> 143.0; "coconut_hybrid", "coconut_genjah" -> 180.0; "cocoa" -> 1100.0
        "coffee_arabica" -> 2000.0; "coffee_robusta" -> 1667.0; "coffee_liberica", "coffee_excelsa" -> 1111.0
        "rice_lowland" -> 160000.0; "soybean" -> 333333.0; "peanut" -> 200000.0; "maize", "sorghum" -> 71400.0
        "cassava" -> 10000.0; "sweetpotato" -> 50000.0; "potato" -> 40000.0; "chili_red", "tomato" -> 20000.0
        "shallot", "garlic" -> 250000.0; "cabbage" -> 25000.0; else -> 143.0
    }

    fun cropLabel(code: String, db: SoilIntelliSenseLocalDb? = null): String = db?.cropProfile(code)?.label ?: when(code) {
        "coconut_dalam", "coconut" -> "Kelapa Dalam"; "coconut_hybrid" -> "Kelapa Hibrida"; "coconut_genjah" -> "Kelapa Genjah"; "oilpalm" -> "Kelapa Sawit"; "cocoa" -> "Kakao"
        "coffee_arabica" -> "Kopi Arabika"; "coffee_robusta" -> "Kopi Robusta"; "coffee_liberica" -> "Kopi Liberika"; "coffee_excelsa" -> "Kopi Ekselsa"
        "rice_lowland" -> "Padi Sawah"; "soybean" -> "Kedelai"; "peanut" -> "Kacang Tanah"; "maize" -> "Jagung"; "sorghum" -> "Sorgum"
        "cassava" -> "Ubi Kayu"; "sweetpotato" -> "Ubi Jalar"; "potato" -> "Kentang"; "chili_red" -> "Cabai Merah"
        "shallot" -> "Bawang Merah"; "garlic" -> "Bawang Putih"; "cabbage" -> "Kubis"; "tomato" -> "Tomat"; else -> "Komoditas lain"
    }

    fun limeRadius(crop: String, age: Double, db: SoilIntelliSenseLocalDb? = null): Double = db?.limeRadius(crop, age, fallbackLimeRadius(crop, age)) ?: fallbackLimeRadius(crop, age)
    private fun fallbackLimeRadius(crop: String, age: Double): Double = when {
        crop.startsWith("coconut") || crop == "coconut" -> when { age < 1 -> .5; age <= 2 -> 1.0; age <= 3 -> 1.5; else -> 2.0 }
        crop == "oilpalm" -> when { age < .5 -> .5; age < 2 -> 1.0; age < 4 -> 1.5; else -> 2.0 }
        crop == "cocoa" -> when { age < 1 -> .3; age < 3 -> .75; else -> 1.5 }
        crop.startsWith("coffee") -> when { age < 1 -> .35; age < 3 -> .5; else -> .75 }
        else -> 1.0
    }

    fun estimateDolomite(farm: FarmRecord, ph: Double?, db: SoilIntelliSenseLocalDb): LimeEstimate {
        val target = db.modelParameter("lime_target_ph", 6.5)
        val buffer = farm.bufferCapacity.takeIf { it > 0 } ?: db.modelParameter("lime_buffer_capacity", 1.0)
        val bd = farm.bulkDensity.takeIf { it > 0 } ?: db.modelParameter("lime_bulk_density", 1.2)
        val depth = farm.limeDepthCm.takeIf { it > 0 } ?: db.modelParameter("lime_depth_cm", 30.0)
        val cce = farm.dolomiteCce.takeIf { it > 0 } ?: db.modelParameter("lime_cce", 100.0)
        val radius = farm.limeRadiusM.takeIf { it > 0 } ?: limeRadius(farm.cropCode, farm.plantAge, db)
        val pop = farm.population.takeIf { it > 0 } ?: population(farm.cropCode, db)
        val circle = PI * radius * radius
        val soilMass = circle * (depth / 100.0) * bd * 1000.0
        val areaFraction = circle * pop / 10000.0
        if (ph == null) return LimeEstimate(null,null,null,radius,circle,soilMass,areaFraction*100,target,buffer,bd,depth,cce,"pH belum tersedia; dolomit tidak dihitung.")
        if (ph !in 0.0..14.0) return LimeEstimate(null,null,null,radius,circle,soilMass,areaFraction*100,target,buffer,bd,depth,cce,"pH tidak valid; rentang yang sah 0–14.")
        if (ph >= target) return LimeEstimate(0.0,0.0,0.0,radius,circle,soilMass,areaFraction*100,target,buffer,bd,depth,cce,"pH sudah ≥${fmt(target)}; estimasi dolomit 0 kg/pohon. Hanya area piringan yang dihitung.")
        val caco3 = buffer * .0005 * soilMass * (target - ph)
        val dose = caco3 / (cce / 100.0)
        val perHa = dose * pop
        val field = perHa * farm.areaHa.coerceAtLeast(0.0)
        val note = "Dihitung hanya pada piringan radius ${fmt(radius,2)} m (${fmt(circle,2)} m²/pohon), topsoil 0–${fmt(depth,0)} cm. Buffer ${fmt(buffer)}, BD ${fmt(bd)} g/cm³, CCE ${fmt(cce)}%, populasi ${fmt(pop,0)}/ha; area piringan sekitar ${fmt(areaFraction*100,1)}% dari hektare. Buffer 1,0 adalah asumsi kerja, bukan standar universal; validasi dengan uji kebutuhan kapur/inkubasi."
        return LimeEstimate(dose,perHa,field,radius,circle,soilMass,areaFraction*100,target,buffer,bd,depth,cce,note)
    }

    fun recommendation(farm: FarmRecord, reading: SoilReading?, db: SoilIntelliSenseLocalDb): Recommendation? {
        val profile = db.cropProfile(farm.cropCode) ?: return null
        val age = farm.plantAge.coerceAtLeast(0.0)
        val eventStage = if (farm.cropCode == "oilpalm" && age < 3.0) when { age < 1.0 -> "tbm1"; age < 2.0 -> "tbm2"; else -> "tbm3" } else null
        val events = eventStage?.let { db.sopEvents(it) } ?: emptyList()
        val group = if (eventStage == null) {
            if (farm.cropCode == "oilpalm" && (age < 3.0 || farm.phase !in listOf("Menghasilkan", "Panen"))) return null
            db.sopGroup(farm.cropCode, age, farm.soilType)
        } else null
        val source = group?.source ?: events.firstOrNull()?.source ?: profile.source
        val ageLabel = group?.ageLabel ?: eventStage?.uppercase() ?: return null
        val baseRows = if (eventStage != null) {
            val totals = linkedMapOf<String, Pair<SopProductReference, Double>>()
            events.forEach { ev -> ev.products.forEach { p ->
                val old = totals[p.code]
                totals[p.code] = p to ((old?.second ?: 0.0) + p.amount)
            } }
            totals.values.map { it.first.copy(amount = it.second) }
        } else if (isSeasonalCrop(farm.cropCode)) {
            // Preserve the hectare rate if the user edits the actual stand population.
            val actualPopulation = farm.population.takeIf { it > 0.0 } ?: profile.population
            group!!.products.map { product -> product.copy(amount = product.amount * profile.population / actualPopulation) }
        } else group!!.products
        val sensorN = reading?.nitrogen?.takeIf { reading.source.contains("usb-soil-meter-8in1") || reading.source.startsWith("manual") && reading.nitrogenTotalPct == null }
        val sensorP = reading?.phosphorus?.takeIf { reading.pMethod == "sensor" }
        val sensorK = reading?.potassium?.takeIf { reading.kMethod == "sensor" }
        val criticalN = db.modelParameter("n_sensor_critical", 126.0)
        val criticalP = db.modelParameter("p_sensor_critical", 6.6)
        val criticalK = db.modelParameter("k_sensor_critical", 78.2)
        val criticalEc = db.modelParameter("ec_sensor_critical", 2000.0)
        val maxReduction = db.modelParameter("sensor_max_reduction", .30)
        fun factor(value: Double?, critical: Double, enabled: Boolean, label: String): FactorDetail {
            if (!enabled || value == null || !value.isFinite() || value < 0) return FactorDetail(label,value,critical,1.0,0.0,"Tidak dikoreksi: nilai sensor tidak tersedia atau sumber berasal dari laboratorium.")
            val f = if (value > critical) max(1.0-maxReduction, min(1.0, critical/value)) else 1.0
            val reason = if (f < 1.0) "Nilai ${fmt(value,1)} dibanding ambang kerja ${fmt(critical,1)}; pengurangan dibatasi maksimum ${fmt(maxReduction*100,0)}%." else "Nilai belum melampaui ambang kerja ${fmt(critical,1)}; dosis dasar tidak dikurangi."
            return FactorDetail(label,value,critical,f,(1-f)*100,reason)
        }
        val ecUs = reading?.takeIf { it.ecMethod == "sensor" }?.let { r -> r.ec?.let { if (r.ecUnit == "ds") it * 1000.0 else it } }
        val fEC = factor(ecUs,criticalEc,ecUs!=null,"EC (µS/cm) · penguat koreksi")
        fun strengthenByEc(nutrient: FactorDetail): FactorDetail {
            // Never use EC to reduce a nutrient that is still in the low class.
            if (nutrient.factor >= 1.0 || fEC.factor >= 1.0) return nutrient
            val finalFactor = max(1.0-maxReduction, min(nutrient.factor, fEC.factor))
            return nutrient.copy(factor=finalFactor,reductionPct=(1-finalFactor)*100,reason=nutrient.reason + " Faktor EC ${fmt(ecUs,1)} µS/cm memperkuat koreksi yang sudah dipicu oleh status unsur ini.")
        }
        val fN = strengthenByEc(factor(sensorN,criticalN,sensorN!=null,"N"))
        val fP = strengthenByEc(factor(sensorP,criticalP,sensorP!=null,"P₂O₅"))
        val fK = strengthenByEc(factor(sensorK,criticalK,sensorK!=null,"K₂O"))
        val factors = mapOf("n" to fN.factor,"p" to fP.factor,"k" to fK.factor)
        val original = baseRows.map { p -> ProductDose(p.name,p.amount,"SOP ${profile.label}",p.code,p.element,p.amount,1.0) }
        val adjusted = baseRows.map { p ->
            val f = p.element?.let { factors[it] } ?: 1.0
            ProductDose(p.name,p.amount*f,if (p.element == null) "Tidak dikoreksi sensor; parameter tidak diukur." else "Faktor koreksi ${p.element.uppercase()} ${fmt(f*100,0)}% dari dosis SOP.",p.code,p.element,p.amount,f)
        }
        fun nutrientTotals(rows: List<ProductDose>): Triple<Double,Double,Double> {
            var n=0.0; var p=0.0; var k=0.0
            rows.forEach { product -> when(product.productCode) {
                "urea" -> n += product.gramsPerTreeYear*.46
                "za" -> n += product.gramsPerTreeYear*.21
                "sp36" -> p += product.gramsPerTreeYear*.36
                "tsp" -> p += product.gramsPerTreeYear*.46
                "rp" -> p += product.gramsPerTreeYear*.28
                "kcl", "mop" -> k += product.gramsPerTreeYear*.60
            } }
            return Triple(n,p,k)
        }
        val (nTarget,pTarget,kTarget) = nutrientTotals(adjusted)
        val grade = farm.npkGrade.split('-').mapNotNull { it.trim().toDoubleOrNull() }
        val npk = if (grade.size == 3 && grade.all { it > 0 }) {
            val compound = min(nTarget/(grade[0]/100.0), min(pTarget/(grade[1]/100.0),kTarget/(grade[2]/100.0)))
            val nleft=max(0.0,nTarget-compound*grade[0]/100.0); val pleft=max(0.0,pTarget-compound*grade[1]/100.0); val kleft=max(0.0,kTarget-compound*grade[2]/100.0)
            NpkSimulation(farm.npkGrade,compound,nleft/.46,pleft/.36,kleft/.60,nTarget/.46,pTarget/.36,kTarget/.60,"Simulasi substitusi matematis NPK dari target hara terkoreksi. Ini bukan pengganti daftar produk SOP; daftar dosis SOP tetap menjadi rekomendasi utama.")
        } else null
        val correctedEvents = events.map { ev ->
            TbmEventDose(ev.month,ev.products.map { p -> val f = p.element?.let { factors[it] } ?: 1.0; ProductDose(p.name,p.amount*f,"Dosis kejadian TBM bulan ke-${ev.month}",p.code,p.element,p.amount,f) },ev.method)
        }
        // Annual/seasonal crops are not calculated with the perennial tree-circle dolomite model.
        val lime = if (isSeasonalCrop(farm.cropCode)) null else estimateDolomite(farm,reading?.ph,db)
        val sopDolomite = adjusted.filter { it.productCode == "dolomite" }.sumOf { it.gramsPerTreeYear }
        val warnings = mutableListOf<String>()
        if (isSeasonalCrop(farm.cropCode)) warnings += "Dosis acuan tanaman semusim dihitung dari kg/ha per musim tanam dan dikonversi ke g/tanaman/siklus berdasarkan populasi ideal. Populasi aktual, varietas, musim, jenis tanah, status P/K dan target hasil dapat mengubah kebutuhan."
        if (isSeasonalCrop(farm.cropCode)) warnings += "Kalkulator dolomit piringan tidak digunakan untuk tanaman semusim; kebutuhan kapur perlu dihitung berbasis luas bedengan/lahan dan kebutuhan kapur hasil uji tanah."
        if (farm.cropCode == "rice_lowland") warnings += "Dosis KCl padi menggunakan skenario jerami tidak dikembalikan. Pengembalian jerami ke lahan dapat menurunkan kebutuhan pupuk K."
        if (farm.cropCode == "coconut_hybrid" || farm.cropCode == "coconut_genjah") warnings += "Kelapa hibrida/genjah memakai dosis umum kelapa; belum tersedia tabel dosis varietas-spesifik pada basis referensi yang digunakan."
        if (farm.cropCode == "coffee_liberica" || farm.cropCode == "coffee_excelsa") warnings += "Dosis Liberika/Ekselsa memakai tabel umum kopi sebagai proksi, bukan SOP spesies-spesifik; verifikasi analisis tanah/daun dan rekomendasi daerah."
        if (farm.cropCode == "cocoa") warnings += "Dosis kakao merupakan acuan tentatif; kondisi penaung, curah hujan, sifat tanah dan target produksi memengaruhi kebutuhan aktual."
        if (farm.cropCode == "oilpalm" && eventStage == null && age !in 3.0..25.0) warnings += "Umur sawit di luar rentang TM 3–25 tahun; aplikasi tidak mengekstrapolasi dosis."
        if (eventStage != null) warnings += "Dosis TBM mengikuti kejadian bulan setelah tanam; dosis dolomit yang tercantum dalam SOP TBM adalah komponen SOP tersendiri dan tidak dijumlahkan dengan estimasi pH Soil-IntelliSense."
        if (reading?.nitrogen != null && reading.nitrogen < 0) warnings += "Nilai N negatif tidak digunakan untuk koreksi dosis."
        val schedule = if (eventStage != null) "Jadwal kejadian TBM menurut bulan setelah tanam: ${events.joinToString { "bulan ${it.month}" }}." else group!!.schedule
        val method = if (eventStage != null) events.firstOrNull()?.method ?: profile.applicationMethod else group!!.method
        val freq = if (eventStage != null) null else group!!.frequency
        val note = buildList {
            add("Dosis acuan berasal dari database SOP; koreksi sensor hanya mengurangi dosis pembawa unsur N/P/K, maksimum 30%, tidak pernah menaikkan dosis dasar.")
            add("Koreksi sensor tidak diterapkan pada Kieserite, Borax, CuSO₄ dan produk yang tidak memiliki unsur terukur.")
            add("EC tidak digunakan sebagai pengali dosis NPK karena tidak mengidentifikasi unsur tertentu.")
            add("Dosis pupuk NPK majemuk ditampilkan sebagai simulasi substitusi matematis; produk SOP tetap menjadi dasar rekomendasi.")
            if (eventStage != null) add("Sawit TBM disajikan sebagai jadwal bulanan, bukan dosis tahunan yang diratakan.")
            if (isSeasonalCrop(farm.cropCode)) add("Dosis per tanaman diperoleh dari dosis hektaran dibagi populasi ideal; interpretasikan sebagai satu siklus tanam, bukan dosis tahunan.")
            addAll(warnings)
        }.joinToString(" ")
        return Recommendation(ageLabel,source,method,schedule,freq,adjusted,lime?.kgPerTree,note,original,correctedEvents,listOf(fN,fP,fK,fEC),npk,lime,nTarget,pTarget,kTarget,sopDolomite,warnings)
    }

    /** Strict form: null means no correction was applied (missing/disabled/out-of-domain/invalid result). */
    fun applyCalibrationStrict(cal: CalibrationRecord?, raw: Double, parameter: String): Double? {
        val spec = cal?.let {
            CalibrationTransformSpec(it.enabled, it.modelType, it.rawLow, it.valueHigh, it.rawHigh,
                it.slope, it.intercept, it.minX, it.maxX)
        }
        val outcome = SensorCalibrationMath.apply(parameter, raw, spec)
        return outcome.value.takeIf { outcome.applied }
    }

    /** Compatibility form for the manual-entry flow: keep raw value if correction is not applicable. */
    fun applyCalibration(cal: CalibrationRecord?, raw: Double, parameter: String): Double? {
        val corrected = applyCalibrationStrict(cal, raw, parameter)
        return corrected ?: raw
    }

    fun fmt(value: Double?, digits: Int = 1): String {
        if (value == null || !value.isFinite()) return "—"
        return "%1$.${digits}f".format(java.util.Locale.forLanguageTag("id-ID"), value)
    }
}
