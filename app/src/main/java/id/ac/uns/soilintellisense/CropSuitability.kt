package id.ac.uns.soilintellisense

/**
 * Eight-parameter crop suitability screening. This is intentionally additive:
 * it does not modify SoilScience fertilizer recommendations or existing classes.
 *
 * Published crop criteria are currently available only for N/P/K, pH and salinity.
 * Soil moisture, soil temperature and the device Fertility register are displayed,
 * but never converted into S1-S3/N without crop- and instrument-specific criteria.
 * Therefore the overall class remains provisional until all eight criteria exist.
 */
object CropSuitability {
    enum class Level(val code: String, val order: Int, val label: String) {
        S1("S1", 0, "Sangat sesuai"),
        S2("S2", 1, "Cukup sesuai"),
        S3("S3", 2, "Sesuai marginal"),
        N("N", 3, "Tidak sesuai")
    }

    data class ParameterResult(
        val name: String,
        val valueText: String,
        val level: Level? = null,
        val detail: String = ""
    )

    data class Assessment(
        val cropCode: String,
        val cropLabel: String,
        val finalLevel: Level?,
        val provisionalLevel: Level?,
        val assessedCount: Int,
        val totalParameters: Int = 8,
        val limitingParameters: List<String> = emptyList(),
        val rows: List<ParameterResult>,
        val source: String,
        val note: String
    ) {
        val isComplete: Boolean get() = finalLevel != null
    }

    private data class Band(
        val min: Double,
        val max: Double,
        val level: Level,
        val includeMin: Boolean = true,
        val includeMax: Boolean = true
    ) {
        fun contains(value: Double): Boolean =
            (if (includeMin) value >= min else value > min) &&
            (if (includeMax) value <= max else value < max)
    }

    private data class NutrientBands(val s1Min: Int, val s2Min: Int, val s3Min: Int)
    private data class Profile(
        val source: String,
        val note: String,
        val n: NutrientBands,
        val p: NutrientBands,
        val k: NutrientBands,
        val ph: List<Band>,
        val ec: List<Band>
    )

    private val lowVeryLow = NutrientBands(2, 1, 0) // Sedang/Rendah/Sangat rendah
    private val pHighMediumLow = NutrientBands(3, 2, 0) // Tinggi/Sedang/Rendah-sangat rendah
    private val mediumLowVeryLow = NutrientBands(2, 1, 0)
    private val lowVeryLowAtS3 = NutrientBands(2, 1, 0)

    private fun b(min: Double, max: Double, level: Level, includeMin: Boolean = true, includeMax: Boolean = true) =
        Band(min, max, level, includeMin, includeMax)

    private fun cropProfile(
        source: String,
        n: NutrientBands = lowVeryLow,
        p: NutrientBands = pHighMediumLow,
        k: NutrientBands = mediumLowVeryLow,
        ph: List<Band>,
        ec: List<Band>,
        note: String = ""
    ) = Profile(source, note, n, p, k, ph, ec)

    /**
     * Only explicitly supported crop/species profiles are listed here.
     * Ranges are copied from cited crop-specific tables; absent crop codes are not
     * assigned a generic or nearest-crop profile.
     */
    private val profiles: Map<String, Profile> = buildMap {
        val bb = "Ritung et al. (2011), Juknis Evaluasi Lahan untuk Komoditas Pertanian, BBSDLP."
        val permentan = "Permentan 79/2013, Lampiran kriteria kesesuaian lahan tanaman pangan."
        val horticulture = "Ritung et al. (2011), Lampiran 2: kriteria kesesuaian lahan hortikultura."

        put("coconut_dalam", cropProfile(
            source = "$bb Tabel Kelapa, hlm. 114.",
            n = lowVeryLow, p = mediumLowVeryLow, k = mediumLowVeryLow,
            ph = listOf(
                b(5.2, 7.5, Level.S1), b(4.8, 5.2, Level.S2), b(7.5, 8.0, Level.S2),
                b(Double.NEGATIVE_INFINITY, 4.8, Level.S3, includeMax = false),
                b(8.0, 14.0, Level.S3, includeMin = false)
            ),
            ec = listOf(
                b(0.0, 12.0, Level.S1, includeMax = false), b(12.0, 16.0, Level.S2),
                b(16.0, 20.0, Level.S3), b(20.0, Double.POSITIVE_INFINITY, Level.N, includeMin = false)
            ),
            note = "Profil spesies kelapa umum; bukan ambang khusus varietas hibrida/genjah."
        ))

        put("oilpalm", cropProfile(
            source = "$bb Tabel Kelapa Sawit, hlm. 115.",
            n = lowVeryLow, p = pHighMediumLow, k = mediumLowVeryLow,
            ph = listOf(
                b(5.0, 6.5, Level.S1), b(4.2, 5.0, Level.S2), b(6.5, 7.0, Level.S2),
                b(0.0, 4.2, Level.S3, includeMax = false), b(7.0, 14.0, Level.S3, includeMin = false)
            ),
            ec = listOf(
                b(0.0, 2.0, Level.S1, includeMax = false), b(2.0, 3.0, Level.S2),
                b(3.0, 4.0, Level.S3), b(4.0, Double.POSITIVE_INFINITY, Level.N, includeMin = false)
            )
        ))

        put("cocoa", cropProfile(
            source = "$bb Tabel Kakao, hlm. 118.",
            n = lowVeryLow, p = mediumLowVeryLow,
            k = NutrientBands(3, 2, 0),
            ph = listOf(
                b(6.0, 7.0, Level.S1), b(5.5, 6.0, Level.S2), b(7.0, 7.6, Level.S2),
                b(0.0, 5.5, Level.S3, includeMax = false), b(7.6, 14.0, Level.S3, includeMin = false)
            ),
            ec = listOf(
                b(0.0, 1.1, Level.S1, includeMax = false), b(1.1, 1.8, Level.S2),
                b(1.8, 2.2, Level.S3), b(2.2, Double.POSITIVE_INFINITY, Level.N, includeMin = false)
            )
        ))

        put("coffee_arabica", cropProfile(
            source = "$bb Tabel Kopi Arabika, hlm. 116.",
            n = lowVeryLow, p = pHighMediumLow, k = mediumLowVeryLow,
            ph = listOf(
                b(5.6, 6.6, Level.S1), b(6.6, 7.3, Level.S2),
                b(0.0, 5.5, Level.S3, includeMax = false), b(7.4, 14.0, Level.S3, includeMin = false)
            ),
            ec = listOf(
                b(0.0, 0.5, Level.S1, includeMax = false), b(0.5, 2.0, Level.S3),
                b(2.0, Double.POSITIVE_INFINITY, Level.N, includeMin = false)
            ),
            note = "Rentang pH 5,5–5,6 dan 7,3–7,4 tidak didefinisikan pada tabel sumber; nilai di sela tersebut dibiarkan belum terklasifikasi."
        ))

        put("coffee_robusta", cropProfile(
            source = "$bb Tabel Kopi Robusta, hlm. 117.",
            n = lowVeryLow, p = pHighMediumLow, k = mediumLowVeryLow,
            ph = listOf(
                b(5.3, 6.0, Level.S1), b(5.0, 5.3, Level.S2), b(6.0, 6.5, Level.S2),
                b(0.0, 5.0, Level.S3, includeMax = false), b(6.5, 14.0, Level.S3, includeMin = false)
            ),
            ec = listOf(
                b(0.0, 1.0, Level.S1, includeMax = false), b(1.0, 2.0, Level.S3),
                b(2.0, Double.POSITIVE_INFINITY, Level.N, includeMin = false)
            )
        ))

        put("rice_lowland", cropProfile(
            source = "$permentan Tabel 1, padi sawah irigasi.",
            n = lowVeryLow, p = pHighMediumLow, k = mediumLowVeryLow,
            ph = listOf(
                b(5.5, 7.0, Level.S1), b(4.5, 5.5, Level.S2), b(7.0, 8.0, Level.S2),
                b(0.0, 4.5, Level.S3, includeMax = false), b(8.0, 14.0, Level.S3, includeMin = false)
            ),
            ec = listOf(
                b(0.0, 2.0, Level.S1, includeMax = false), b(2.0, 4.0, Level.S2),
                b(4.0, 6.0, Level.S3), b(6.0, Double.POSITIVE_INFINITY, Level.N, includeMin = false)
            ),
            note = "Tabel sumber khusus padi sawah irigasi; bukan padi gogo/pasang surut."
        ))

        put("peanut", cropProfile(
            source = "$permentan Tabel 4, kacang tanah.",
            n = lowVeryLow, p = pHighMediumLow, k = mediumLowVeryLow,
            ph = listOf(
                b(6.0, 7.0, Level.S1), b(5.0, 6.0, Level.S2), b(7.0, 7.5, Level.S2),
                b(0.0, 5.0, Level.S3, includeMax = false), b(7.5, 14.0, Level.S3, includeMin = false)
            ),
            ec = listOf(
                b(0.0, 4.0, Level.S1, includeMax = false), b(4.0, 6.0, Level.S2),
                b(6.0, 8.0, Level.S3), b(8.0, Double.POSITIVE_INFINITY, Level.N, includeMin = false)
            )
        ))

        put("soybean", cropProfile(
            source = "$permentan Tabel 5, kedelai.",
            n = lowVeryLow, p = pHighMediumLow, k = mediumLowVeryLow,
            ph = listOf(
                b(5.5, 7.5, Level.S1), b(5.0, 5.5, Level.S2), b(7.5, 7.8, Level.S2),
                b(0.0, 5.0, Level.S3, includeMax = false), b(7.8, 14.0, Level.S3, includeMin = false)
            ),
            ec = listOf(
                b(0.0, 4.0, Level.S1, includeMax = false), b(4.0, 6.0, Level.S2),
                b(6.0, 8.0, Level.S3), b(8.0, Double.POSITIVE_INFINITY, Level.N, includeMin = false)
            )
        ))

        put("maize", cropProfile(
            source = "$bb Tabel Jagung, Lampiran tanaman pangan, hlm. 34.",
            n = lowVeryLow,
            p = pHighMediumLow,
            k = pHighMediumLow,
            ph = listOf(
                b(5.8, 7.8, Level.S1), b(5.5, 5.8, Level.S2), b(7.8, 8.2, Level.S2),
                b(0.0, 5.5, Level.S3, includeMax = false), b(8.2, 14.0, Level.S3, includeMin = false)
            ),
            ec = listOf(
                b(0.0, 4.0, Level.S1, includeMax = false), b(4.0, 6.0, Level.S2),
                b(6.0, 8.0, Level.S3), b(8.0, Double.POSITIVE_INFINITY, Level.N, includeMin = false)
            )
        ))

        put("potato", cropProfile(
            source = "$horticulture Tabel Kentang, hlm. 49.",
            n = lowVeryLow, p = pHighMediumLow, k = mediumLowVeryLow,
            ph = listOf(
                b(5.6, 7.0, Level.S1), b(5.2, 5.6, Level.S2), b(7.0, 8.0, Level.S2),
                b(0.0, 5.2, Level.S3, includeMax = false), b(8.0, 14.0, Level.S3, includeMin = false)
            ),
            ec = listOf(
                b(0.0, 3.0, Level.S1, includeMax = false), b(3.0, 5.0, Level.S2),
                b(5.0, 6.0, Level.S3), b(6.0, Double.POSITIVE_INFINITY, Level.N, includeMin = false)
            )
        ))

        put("shallot", cropProfile(
            source = "$horticulture Tabel Bawang Merah, hlm. 52.",
            n = lowVeryLow, p = pHighMediumLow, k = mediumLowVeryLow,
            ph = listOf(
                b(6.0, 7.8, Level.S1), b(5.8, 6.0, Level.S2), b(7.8, 8.0, Level.S2),
                b(0.0, 5.8, Level.S3, includeMax = false), b(8.0, 14.0, Level.S3, includeMin = false)
            ),
            ec = listOf(
                b(0.0, 2.0, Level.S1, includeMax = false), b(2.0, 3.0, Level.S2),
                b(3.0, 5.0, Level.S3), b(5.0, Double.POSITIVE_INFINITY, Level.N, includeMin = false)
            )
        ))

        put("chili_red", cropProfile(
            source = "$horticulture Tabel Cabai Merah, hlm. 54.",
            n = lowVeryLow, p = pHighMediumLow, k = mediumLowVeryLow,
            ph = listOf(
                b(6.0, 7.6, Level.S1), b(5.5, 6.0, Level.S2), b(7.6, 8.0, Level.S2),
                b(0.0, 5.5, Level.S3, includeMax = false), b(8.0, 14.0, Level.S3, includeMin = false)
            ),
            ec = listOf(
                b(0.0, 3.0, Level.S1, includeMax = false), b(3.0, 5.0, Level.S2),
                b(5.0, 7.0, Level.S3), b(7.0, Double.POSITIVE_INFINITY, Level.N, includeMin = false)
            ),
            note = "Kriteria tersedia untuk cabai merah (Capsicum annuum); tidak otomatis dipakai untuk cabai rawit."
        ))
    }

    private fun nutrientRank(label: String): Int? {
        val value = label.trim().lowercase()
        return when {
            value.contains("sangat rendah") || value.contains("sgt rendah") -> 0
            value == "rendah" || value.startsWith("rendah ") || value.contains("rendah-sangat") || value.contains("rendah–sangat") -> 1
            value == "sedang" -> 2
            value == "tinggi" -> 3
            value == "sangat tinggi" -> 4
            else -> null
        }
    }

    private fun nutrientLevel(label: String, bands: NutrientBands): Level? {
        val rank = nutrientRank(label) ?: return null
        return when {
            rank >= bands.s1Min -> Level.S1
            rank >= bands.s2Min -> Level.S2
            rank >= bands.s3Min -> Level.S3
            else -> Level.N
        }
    }

    private fun numericLevel(value: Double?, bands: List<Band>): Level? {
        if (value == null || !value.isFinite()) return null
        return bands.firstOrNull { it.contains(value) }?.level
    }

    fun assess(farm: FarmRecord, reading: SoilReading?, db: SoilIntelliSenseLocalDb): Assessment {
        val profile = profiles[farm.cropCode] ?: when (farm.cropCode) {
            "coconut_hybrid" -> profiles["coconut_dalam"]?.copy(note = "Kriteria kesesuaian memakai tabel kelapa umum; belum ada ambang tersendiri untuk varietas hibrida.")
            "coconut_genjah" -> profiles["coconut_dalam"]?.copy(note = "Kriteria kesesuaian memakai tabel kelapa umum; belum ada ambang tersendiri untuk varietas genjah.")
            else -> null
        }
        val rows = ArrayList<ParameterResult>(8)
        val nAssessment = SoilScience.nitrogenAssessment(reading, db)
        val nValue = nAssessment.availableMgKg
        val pValue = reading?.phosphorus
        val kValue = reading?.potassium
        val phValue = reading?.ph
        val ecValue = reading?.ec?.let { if (reading.ecUnit.equals("ds", true)) it else it / 1000.0 }

        fun parameter(name: String, valueText: String, level: Level?, detail: String) {
            rows += ParameterResult(name, valueText, level, detail)
        }

        if (profile == null) {
            parameter("N", "${SoilScience.fmt(nValue)} mg/kg", null, "Profil ambang kesesuaian khusus komoditas ini belum tersedia.")
            parameter("P", "${SoilScience.fmt(pValue)} mg/kg", null, "Profil ambang kesesuaian khusus komoditas ini belum tersedia.")
            parameter("K", "${SoilScience.fmt(kValue)} mg/kg", null, "Profil ambang kesesuaian khusus komoditas ini belum tersedia.")
            parameter("EC", "${SoilScience.fmt(ecValue, 3)} dS/m", null, "Profil ambang kesesuaian khusus komoditas ini belum tersedia.")
            parameter("pH", SoilScience.fmt(phValue, 2), null, "Profil ambang kesesuaian khusus komoditas ini belum tersedia.")
            parameter("Kelembapan tanah", "${SoilScience.fmt(reading?.moisture, 1)} %", null, "Ambang S1–N belum tersedia untuk skala kelembapan sensor tanah.")
            parameter("Suhu tanah", "${SoilScience.fmt(reading?.temperature, 1)} °C", null, "Suhu tanah tidak disamakan dengan temperatur rata-rata udara pada tabel kesesuaian.")
            parameter("Fertility Index", SoilScience.fmt(reading?.fertility), null, "Skala register alat diketahui; ambang khusus komoditas belum ditetapkan.")
            return Assessment(
                farm.cropCode, SoilScience.cropLabel(farm.cropCode, db), null, null, 0, rows = rows,
                source = "Belum ada profil komoditas yang dapat digunakan.",
                note = "Tidak ada kelas S1–S3/N yang dihitung karena profil komoditas ini belum memiliki kriteria delapan parameter yang didukung sumber. Tidak digunakan profil tanaman lain sebagai pengganti."
            )
        }

        fun validNonNegative(value: Double?): Double? = value?.takeIf { it.isFinite() && it >= 0.0 }
        fun nutrient(name: String, value: Double?, label: String, bands: NutrientBands) {
            val valid = validNonNegative(value)
            val level = if (valid == null) null else nutrientLevel(label, bands)
            parameter(
                name,
                "${SoilScience.fmt(valid)} mg/kg",
                level,
                if (valid == null) "Data belum tersedia atau tidak valid." else "Kelas hara meter: $label; dipadankan ke kriteria komoditas."
            )
        }

        nutrient("N tersedia", nValue, nAssessment.classLabel, profile.n)
        val pClass = SoilScience.phosphorusClass(pValue, reading?.pMethod ?: "sensor", db).label
        nutrient("P tersedia", pValue, pClass, profile.p)
        val kClass = SoilScience.potassiumClass(kValue, reading?.kMethod ?: "sensor", db).label
        nutrient("K tersedia", kValue, kClass, profile.k)

        val phValid = phValue?.takeIf { it.isFinite() && it in 0.0..14.0 }
        val phLevel = numericLevel(phValid, profile.ph)
        parameter(
            "pH tanah", SoilScience.fmt(phValid, 2), phLevel,
            when {
                phValue == null -> "Data pH belum tersedia."
                phValid == null -> "Data pH tidak valid; nilai sah 0–14."
                phLevel == null -> "Nilai berada pada sela yang tidak ditentukan dalam tabel rujukan."
                else -> "Dipadankan ke rentang pH komoditas dari tabel rujukan."
            }
        )

        val ecValid = ecValue?.takeIf { it.isFinite() && it >= 0.0 }
        val ecLevel = numericLevel(ecValid, profile.ec)
        parameter(
            "EC sensor", "${SoilScience.fmt(ecValid, 3)} dS/m", ecLevel,
            when {
                ecValue == null -> "Data EC belum tersedia."
                ecValid == null -> "Data EC tidak valid."
                ecLevel == null -> "Nilai EC tidak berada pada rentang tabel sumber."
                else -> "EC sensor dipadankan langsung ke salinitas/ECe sebagai asumsi operasional yang harus divalidasi."
            }
        )

        val moistureClass = SoilScience.moistureClass(reading, farm, db)
        parameter(
            "Kelembapan tanah", "${SoilScience.fmt(reading?.moisture, 1)} %", null,
            "Status sensor: ${moistureClass.label}. Belum ada batas S1–N per komoditas pada skala sensor ini."
        )
        parameter(
            "Suhu tanah", "${SoilScience.fmt(reading?.temperature, 1)} °C", null,
            "Belum ada ambang S1–N suhu tanah per komoditas; tidak memakai temperatur rata-rata udara sebagai pengganti."
        )
        parameter(
            "Fertility Index", SoilScience.fmt(reading?.fertility), null,
            "Register Fertility meter disimpan sesuai nilai alat; batas kategori per komoditas belum tersedia dari spesifikasi alat."
        )

        val classified = rows.filter { it.level != null }
        val provisional = classified.maxByOrNull { it.level!!.order }?.level
        val limiting = if (provisional == null) emptyList() else classified.filter { it.level == provisional }.map { it.name }
        val missing = rows.filter { it.level == null }.map { it.name }
        val finalLevel = if (missing.isEmpty() && rows.size == 8) provisional else null
        val note = buildString {
            append("Kelas sementara dihitung dengan hukum faktor pembatas maksimum dari parameter yang memiliki ambang spesifik. Tidak menggunakan nilai rata-rata.")
            append(" ")
            append("Kelas akhir belum ditetapkan karena belum semua delapan parameter mempunyai batas S1–S3/N yang dapat dipertanggungjawabkan.")
            if (profile.note.isNotBlank()) { append(" "); append(profile.note) }
            append(" Asumsi kerja: sensor N/P/K dianggap sebanding dengan kategori laboratorium setelah satuan/metode diperhatikan; EC sensor dipadankan langsung ke ECe. Validasi alat dan metode tetap diperlukan.")
        }
        return Assessment(
            cropCode = farm.cropCode,
            cropLabel = SoilScience.cropLabel(farm.cropCode, db),
            finalLevel = finalLevel,
            provisionalLevel = provisional,
            assessedCount = classified.size,
            rows = rows,
            limitingParameters = limiting,
            source = profile.source,
            note = note
        )
    }
}
