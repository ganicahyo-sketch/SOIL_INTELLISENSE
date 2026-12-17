package id.ac.uns.soilintellisense

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

/** Bundled agronomic reference tables in SQLite.
 * Assumptions and non-species-specific tables remain explicitly flagged. */
object CropReferenceSeed {
    const val VERSION = 2

    fun createTables(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS crop_profiles (
            crop_code TEXT PRIMARY KEY, label TEXT NOT NULL, population REAL NOT NULL,
            spacing TEXT NOT NULL, population_note TEXT NOT NULL, source TEXT NOT NULL,
            application_method TEXT NOT NULL, schedule TEXT NOT NULL, frequency INTEGER NOT NULL DEFAULT 0,
            profile_note TEXT NOT NULL DEFAULT '')""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS sop_groups (
            group_id INTEGER PRIMARY KEY AUTOINCREMENT, crop_code TEXT NOT NULL,
            soil_type TEXT NOT NULL DEFAULT 'all', min_age REAL NOT NULL, max_age REAL NOT NULL,
            age_label TEXT NOT NULL, source TEXT NOT NULL, application_method TEXT NOT NULL,
            schedule TEXT NOT NULL, frequency INTEGER NOT NULL DEFAULT 0, notes TEXT NOT NULL DEFAULT '')""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS sop_products (
            group_id INTEGER NOT NULL, product_code TEXT NOT NULL, amount_g_tree_year REAL NOT NULL,
            PRIMARY KEY(group_id, product_code), FOREIGN KEY(group_id) REFERENCES sop_groups(group_id) ON DELETE CASCADE)""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS sop_events (
            event_id INTEGER PRIMARY KEY AUTOINCREMENT, crop_code TEXT NOT NULL, stage TEXT NOT NULL,
            month_after_planting INTEGER NOT NULL, source TEXT NOT NULL, application_method TEXT NOT NULL)""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS sop_event_products (
            event_id INTEGER NOT NULL, product_code TEXT NOT NULL, amount_g_tree REAL NOT NULL,
            PRIMARY KEY(event_id, product_code), FOREIGN KEY(event_id) REFERENCES sop_events(event_id) ON DELETE CASCADE)""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS fertilizer_products (
            product_code TEXT PRIMARY KEY, display_name TEXT NOT NULL, nutrient_fraction REAL NOT NULL,
            nutrient_element TEXT, note TEXT NOT NULL DEFAULT '')""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS classification_rules (
            parameter TEXT NOT NULL, method TEXT NOT NULL, cuts_json TEXT NOT NULL,
            labels_json TEXT NOT NULL, unit TEXT NOT NULL, note TEXT NOT NULL,
            PRIMARY KEY(parameter, method))""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS lime_radius_rules (
            crop_code TEXT NOT NULL, min_age REAL NOT NULL, max_age REAL NOT NULL, radius_m REAL NOT NULL,
            PRIMARY KEY(crop_code, min_age))""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS awc_rules (
            crop_code TEXT PRIMARY KEY, severe REAL NOT NULL, trigger_pct REAL NOT NULL, optimal REAL NOT NULL,
            note TEXT NOT NULL)""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS model_parameters (
            parameter TEXT PRIMARY KEY, value REAL NOT NULL, unit TEXT NOT NULL, note TEXT NOT NULL)""")
    }

    fun seed(db: SQLiteDatabase) {
        createTables(db)
        val seedVersion = db.rawQuery("SELECT value FROM settings WHERE key='reference_seed_version'", null).use { if (it.moveToFirst()) it.getString(0).toIntOrNull() ?: 0 else 0 }
        if (seedVersion >= VERSION) return
        db.beginTransaction()
        try {
            listOf("crop_profiles", "sop_groups", "sop_products", "sop_events", "sop_event_products", "fertilizer_products", "classification_rules", "lime_radius_rules", "awc_rules", "model_parameters").forEach { db.delete(it, null, null) }
            seedProducts(db); seedCrops(db); seedClassifications(db); seedModelParameters(db); seedLimeRules(db); seedAwc(db)
            db.execSQL("INSERT OR REPLACE INTO settings(key,value) VALUES('reference_seed_version',?)", arrayOf(VERSION.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun values(vararg pairs: Pair<String, Any?>) = ContentValues().apply {
        pairs.forEach { (k, v) -> when (v) { null -> putNull(k); is String -> put(k, v); is Int -> put(k, v); is Long -> put(k, v); is Double -> put(k, v); is Float -> put(k, v); is Boolean -> put(k, if (v) 1L else 0L); else -> put(k, v.toString()) } }
    }

    private fun seedProducts(db: SQLiteDatabase) {
        val products = listOf(
            Triple("urea", "Urea 46% N", .46 to "n"), Triple("sp36", "SP-36 36% P₂O₅", .36 to "p"),
            Triple("kcl", "KCl 60% K₂O", .60 to "k"), Triple("tsp", "TSP 46% P₂O₅", .46 to "p"),
            Triple("mop", "MOP 60% K₂O", .60 to "k"), Triple("rp", "Rock Phosphate 28% P₂O₅", .28 to "p"),
            Triple("kieserite", "Kieserite", 0.0 to null), Triple("borax", "Borax", 0.0 to null),
            Triple("cuso4", "CuSO₄", 0.0 to null), Triple("dolomite", "Dolomit (SOP sawit TBM)", 0.0 to null)
        )
        products.forEach { (code, name, spec) -> db.insertOrThrow("fertilizer_products", null, values("product_code" to code, "display_name" to name, "nutrient_fraction" to spec.first, "nutrient_element" to spec.second, "note" to "Kadar mengikuti nama produk/rincian SOP; cocokkan label pupuk saat aplikasi.")) }
    }

    private fun profile(db: SQLiteDatabase, code: String, label: String, pop: Double, spacing: String, popNote: String, source: String, method: String, schedule: String, frequency: Int, note: String = "") {
        db.insertOrThrow("crop_profiles", null, values("crop_code" to code, "label" to label, "population" to pop, "spacing" to spacing, "population_note" to popNote, "source" to source, "application_method" to method, "schedule" to schedule, "frequency" to frequency, "profile_note" to note))
    }

    private fun group(db: SQLiteDatabase, crop: String, min: Double, max: Double, age: String, products: Map<String, Double>, source: String, method: String, schedule: String, frequency: Int = 2, soil: String = "all", notes: String = "") {
        val id = db.insertOrThrow("sop_groups", null, values("crop_code" to crop, "soil_type" to soil, "min_age" to min, "max_age" to max, "age_label" to age, "source" to source, "application_method" to method, "schedule" to schedule, "frequency" to frequency, "notes" to notes))
        products.forEach { (code, amount) -> db.insertOrThrow("sop_products", null, values("group_id" to id, "product_code" to code, "amount_g_tree_year" to amount)) }
    }

    private fun event(db: SQLiteDatabase, stage: String, month: Int, products: Map<String, Double>, source: String, method: String) {
        val id = db.insertOrThrow("sop_events", null, values("crop_code" to "oilpalm", "stage" to stage, "month_after_planting" to month, "source" to source, "application_method" to method))
        products.forEach { (code, amount) -> db.insertOrThrow("sop_event_products", null, values("event_id" to id, "product_code" to code, "amount_g_tree" to amount)) }
    }

    private fun seedCrops(db: SQLiteDatabase) {
        val coconutSource = "Ditjenbun, Pedoman Budidaya Kelapa yang Baik (2014), Permentan 130/2013, Tabel 8. Acuan umum kelapa, bukan tabel khusus setiap varietas."
        val coconutMethod = "Sebarkan merata pada piringan sesuai umur dan radius tajuk. Setelah ditabur, tutup atau campur ringan dengan tanah. Jangan menumpuk pupuk pada pangkal batang."
        val rainy = "2 kali setahun: awal musim penghujan dan akhir musim hujan; sesuaikan dengan pola hujan setempat (contoh awal September dan akhir April)."
        profile(db, "coconut_dalam", "Kelapa Dalam", 143.0, "9 × 9 m segitiga", "Acuan monokultur kelapa dalam.", coconutSource, coconutMethod, rainy, 2)
        val coconutGroups = listOf(
            Triple(0.0 to 1.0, "Tahun 1", mapOf("urea" to 250.0, "sp36" to 175.0, "kcl" to 350.0, "kieserite" to 50.0)),
            Triple(1.000001 to 2.0, "Tahun 2", mapOf("urea" to 500.0, "sp36" to 350.0, "kcl" to 700.0, "kieserite" to 100.0, "borax" to 10.0)),
            Triple(2.000001 to 3.0, "Tahun 3", mapOf("urea" to 750.0, "sp36" to 525.0, "kcl" to 1100.0, "kieserite" to 150.0, "borax" to 20.0)),
            Triple(3.000001 to 100.0, "Tahun 4 dan seterusnya", mapOf("urea" to 1000.0, "sp36" to 750.0, "kcl" to 1500.0, "kieserite" to 200.0, "borax" to 30.0))
        )
        coconutGroups.forEach { (range, age, products) -> group(db, "coconut_dalam", range.first, range.second, age, products, coconutSource, coconutMethod, rainy) }
        listOf("coconut_hybrid" to "Kelapa Hibrida", "coconut_genjah" to "Kelapa Genjah").forEach { (code, label) ->
            profile(db, code, label, 180.0, "8 × 8 m segitiga", "Asumsi populasi awal; verifikasi varietas dan pola tanam.", "$coconutSource Belum tersedia tabel dosis resmi terpisah untuk setiap varietas; adaptasikan dengan analisis tanah/daun dan produktivitas.", coconutMethod, rainy, 2, "Dosis menggunakan tabel umum kelapa sebagai proksi, bukan SOP varietas-spesifik.")
            coconutGroups.forEach { (range, age, products) -> group(db, code, range.first, range.second, age, products, "$coconutSource Varietas memakai rujukan umum; bukan tabel spesifik.", coconutMethod, rainy, notes = "Proksi dosis umum kelapa; verifikasi lokal.") }
        }

        val cocoaSource = "Puslitkoka 2015 / Permentan 48/Permentan/OT.140/4/2014, Pedoman Teknis Budidaya Kakao yang Baik. Dosis acuan tentatif dan perlu verifikasi tanah/daun, naungan, hujan, serta target produksi."
        val cocoaMethod = "Tempatkan pupuk pada alur melingkar di bawah proyeksi tajuk, sekitar 30–75 cm dari batang sesuai umur, kedalaman 2–5 cm, lalu tutup kembali."
        profile(db, "cocoa", "Kakao", 1100.0, "3 × 3 m", "Asumsi monokultur; penaung/tumpangsari mengubah populasi.", cocoaSource, cocoaMethod, "2 kali setahun: awal dan akhir musim hujan.", 2)
        val cocoaGroups = listOf(
            Triple(0.0 to 1.0, "Tahun 1", mapOf("urea" to 25.0, "sp36" to 25.0, "kcl" to 20.0, "kieserite" to 20.0)),
            Triple(1.000001 to 2.0, "Tahun 2", mapOf("urea" to 45.0, "sp36" to 45.0, "kcl" to 35.0, "kieserite" to 40.0)),
            Triple(2.000001 to 3.0, "Tahun 3", mapOf("urea" to 90.0, "sp36" to 90.0, "kcl" to 70.0, "kieserite" to 60.0)),
            Triple(3.000001 to 4.0, "Tahun 4", mapOf("urea" to 180.0, "sp36" to 180.0, "kcl" to 135.0, "kieserite" to 75.0)),
            Triple(4.000001 to 100.0, "Di atas 4 tahun", mapOf("urea" to 220.0, "sp36" to 180.0, "kcl" to 170.0, "kieserite" to 120.0))
        )
        cocoaGroups.forEach { (range, age, products) -> group(db, "cocoa", range.first, range.second, age, products, cocoaSource, cocoaMethod, "2 kali setahun: awal dan akhir musim hujan.") }

        val coffeeMethod = "Letakkan pupuk pada alur melingkar sekitar 30–50 cm dari batang atau mengikuti tepi tajuk, kedalaman 2–5 cm, lalu tutup tanah. Pada curah hujan tinggi, pertimbangkan pembagian lebih dari dua aplikasi."
        val coffeeSchedule = "2 kali setahun: awal musim hujan dan akhir musim hujan."
        val coffeeSource = "Puslitkoka 2013, pedoman teknologi budidaya kopi; jumlah dosis per aplikasi awal dan akhir musim hujan dijumlahkan sebagai total tahunan. Koreksi tanah/daun tetap diperlukan."
        val coffeeRanges = listOf(
            Triple(0.0 to 1.0, "Tahun 1", mapOf("urea" to 40.0, "sp36" to 50.0, "kcl" to 30.0)),
            Triple(1.000001 to 2.0, "Tahun 2", mapOf("urea" to 100.0, "sp36" to 80.0, "kcl" to 80.0)),
            Triple(2.000001 to 3.0, "Tahun 3", mapOf("urea" to 150.0, "sp36" to 100.0, "kcl" to 100.0)),
            Triple(3.000001 to 4.0, "Tahun 4", mapOf("urea" to 200.0, "sp36" to 100.0, "kcl" to 140.0)),
            Triple(4.000001 to 10.0, "Tahun 5–10", mapOf("urea" to 300.0, "sp36" to 160.0, "kcl" to 200.0)),
            Triple(10.000001 to 100.0, "Di atas 10 tahun", mapOf("urea" to 400.0, "sp36" to 200.0, "kcl" to 250.0))
        )
        val coffee = listOf(
            Triple("coffee_arabica", "Kopi Arabika", 2000.0), Triple("coffee_robusta", "Kopi Robusta", 1667.0),
            Triple("coffee_liberica", "Kopi Liberika", 1111.0), Triple("coffee_excelsa", "Kopi Ekselsa", 1111.0)
        )
        coffee.forEach { (code, label, population) ->
            val speciesSpecific = code == "coffee_arabica" || code == "coffee_robusta"
            val src = if (speciesSpecific) coffeeSource else "$coffeeSource Rujukan sementara bersama, bukan SOP dosis spesifik Liberika/Ekselsa; wajib adaptasi melalui analisis tanah/daun dan rekomendasi daerah."
            profile(db, code, label, population, when(code) { "coffee_arabica" -> "2,5 × 2 m"; "coffee_robusta" -> "3 × 2 m"; else -> "3 × 3 m" }, "Asumsi populasi; verifikasi tipe tumbuh, varietas/klon dan penaung.", src, coffeeMethod, coffeeSchedule, 2, if (speciesSpecific) "Baseline Puslitkoka 2013; sesuaikan lokal." else "Tabel dosis kopi umum sebagai proksi, bukan SOP spesies-spesifik.")
            coffeeRanges.forEach { (range, age, products) -> group(db, code, range.first, range.second, age, products, src, coffeeMethod, coffeeSchedule, notes = if (speciesSpecific) "Baseline rujukan; verifikasi analisis tanah/daun." else "Proksi sementara; bukan SOP spesifik spesies.") }
        }

        val oilSource = "TBM: Permentan 18 Tahun 2016, tabel pemupukan TBM tanah mineral/gambut. TM: pedoman budidaya kelapa sawit Ditjenbun/PPKS; jenis tanah, fase menghasilkan, dan analisis tanah/daun harus diverifikasi."
        val oilMethod = "Sebarkan merata pada piringan/zona akar aktif, tidak menumpuk di pangkal batang. Hindari hujan sangat lebat atau tanah sangat kering."
        profile(db, "oilpalm", "Kelapa Sawit", 143.0, "9 × 9 m segitiga", "Populasi acuan monokultur tanah mineral; sesuaikan sistem kebun.", oilSource, oilMethod, "TM: 2–3 kali setahun mengikuti hujan; TBM mengikuti bulan setelah tanam.", 2)
        val tbmMethod = "Aplikasikan sebagai kejadian sesuai bulan setelah tanam; sebar merata pada piringan, hindari kontak langsung dengan batang, dan jangan aplikasikan pada tanah sangat kering atau saat hujan lebat."
        val tbm = mapOf(
            "tbm1" to listOf(1 to mapOf("urea" to 150.0), 3 to mapOf("urea" to 250.0,"tsp" to 350.0,"mop" to 150.0,"dolomite" to 250.0), 5 to mapOf("urea" to 250.0,"mop" to 250.0,"dolomite" to 250.0), 8 to mapOf("urea" to 500.0,"tsp" to 500.0,"mop" to 350.0,"dolomite" to 500.0,"borax" to 25.0,"cuso4" to 25.0), 12 to mapOf("urea" to 500.0,"mop" to 500.0,"dolomite" to 500.0)),
            "tbm2" to listOf(16 to mapOf("urea" to 750.0,"tsp" to 750.0,"mop" to 750.0,"dolomite" to 750.0,"borax" to 25.0,"cuso4" to 25.0), 20 to mapOf("urea" to 750.0,"mop" to 750.0,"dolomite" to 750.0), 24 to mapOf("urea" to 1000.0,"tsp" to 1000.0,"mop" to 750.0,"dolomite" to 1000.0,"borax" to 50.0)),
            "tbm3" to listOf(28 to mapOf("urea" to 1000.0,"tsp" to 1000.0,"mop" to 750.0,"dolomite" to 1000.0,"borax" to 75.0,"cuso4" to 75.0), 32 to mapOf("urea" to 1000.0,"mop" to 1250.0,"dolomite" to 1250.0), 36 to mapOf("urea" to 1250.0,"tsp" to 1000.0,"mop" to 1000.0,"dolomite" to 1250.0,"borax" to 75.0))
        )
        tbm.forEach { (stage, events) -> events.forEach { (month, products) -> event(db, stage, month, products, oilSource, tbmMethod) } }
        val tmMineral = listOf(
            Triple(3.0 to 8.0, "TM 3–8 tahun", mapOf("urea" to 2000.0,"sp36" to 1500.0,"mop" to 1500.0,"kieserite" to 1000.0)),
            Triple(9.0 to 13.0, "TM 9–13 tahun", mapOf("urea" to 2750.0,"sp36" to 2250.0,"mop" to 2250.0,"kieserite" to 1500.0)),
            Triple(14.0 to 20.0, "TM 14–20 tahun", mapOf("urea" to 2500.0,"sp36" to 2000.0,"mop" to 2000.0,"kieserite" to 1500.0)),
            Triple(21.0 to 25.0, "TM 21–25 tahun", mapOf("urea" to 1750.0,"sp36" to 1250.0,"mop" to 1250.0,"kieserite" to 1000.0))
        )
        val tmPeat = listOf(
            Triple(3.0 to 8.0, "TM 3–8 tahun (gambut)", mapOf("urea" to 2000.0,"sp36" to 1750.0,"mop" to 1500.0,"kieserite" to 1500.0)),
            Triple(9.0 to 13.0, "TM 9–13 tahun (gambut)", mapOf("urea" to 2500.0,"sp36" to 2750.0,"mop" to 2250.0,"kieserite" to 2000.0)),
            Triple(14.0 to 20.0, "TM 14–20 tahun (gambut)", mapOf("urea" to 1500.0,"sp36" to 2250.0,"mop" to 2000.0,"kieserite" to 2000.0)),
            Triple(21.0 to 25.0, "TM 21–25 tahun (gambut)", mapOf("urea" to 1500.0,"sp36" to 1500.0,"mop" to 1250.0,"kieserite" to 1500.0))
        )
        tmMineral.forEach { (range, age, products) -> group(db, "oilpalm", range.first, range.second, age, products, oilSource, oilMethod, "2–3 kali setahun; sesuaikan pembagian Urea/MOP, hujan dan analisis.", 2, "mineral") }
        tmPeat.forEach { (range, age, products) -> group(db, "oilpalm", range.first, range.second, age, products, oilSource, oilMethod, "2–3 kali setahun; sesuaikan pembagian Urea/MOP, hujan dan analisis.", 2, "peat") }
    }

    private fun seedClassifications(db: SQLiteDatabase) {
        fun rule(parameter: String, method: String, cuts: List<Double>, labels: List<String>, unit: String, note: String) {
            db.insertOrThrow("classification_rules", null, values("parameter" to parameter, "method" to method, "cuts_json" to JSONArray(cuts).toString(), "labels_json" to JSONArray(labels).toString(), "unit" to unit, "note" to note))
        }
        val labels5 = listOf("Sangat rendah", "Rendah", "Sedang", "Tinggi", "Sangat tinggi")
        rule("N", "sensor", listOf(.1,.2,.5,.75), labels5, "% N-total estimasi", "N sensor diperlakukan sebagai N-tersedia; N-total mg/kg = N-tersedia / 0,063; persen = mg/kg / 10.000. Faktor 6,3% adalah asumsi kerja.")
        rule("P", "sensor", listOf(4.4,6.6,11.0,15.3), labels5, "mg/kg P", "Kelas indikatif dengan referensi Bray I basis unsur P; bukan hasil ekstraksi laboratorium.")
        rule("P", "bray1", listOf(4.4,6.6,11.0,15.3), labels5, "mg/kg P", "Interpretasi P-Bray I basis unsur P.")
        rule("P", "bray2", listOf(10.0,15.0,25.0,35.0), labels5, "mg/kg P", "Batas operasional Bray II; sesuaikan dengan SOP laboratorium.")
        rule("P", "olsen", listOf(4.4,10.9,19.6,26.2), labels5, "mg/kg P", "Interpretasi P-Olsen basis unsur P.")
        rule("K", "sensor", listOf(39.1,78.2,195.5,391.0), labels5, "mg/kg K", "Kelas sensor proksi rentang K-dd yang dikonversi ke mg/kg K; bukan hasil NH4OAc.")
        rule("K", "exchangeable", listOf(.1,.2,.5,1.0), labels5, "cmol(+)/kg", "K dapat ditukar menurut metode NH4OAc.")
        rule("K", "hcl", listOf(10.0,20.0,40.0,60.0), labels5, "mg/100 g K2O", "Ekstrak HCl 25%, dilaporkan sebagai K2O mg/100 g.")
        rule("EC", "sensor", listOf(500.0,800.0,2000.0,4000.0), labels5, "µS/cm", "Asumsi operasional total ion terlarut dominan ion hara. EC tidak mengidentifikasi unsur; nilai tinggi perlu pemeriksaan salinitas/ion spesifik.")
        rule("pH", "water", listOf(4.5,5.5,6.5,7.5,8.5), listOf("Sangat masam","Masam","Agak masam","Netral","Agak alkalis","Alkalis"), "pH", "pH valid 0–14. Target operasional dolomit 6,5; kecocokan optimum menurut komoditas dan tanah perlu diperiksa.")
    }

    private fun seedModelParameters(db: SQLiteDatabase) {
        val params = listOf(
            listOf("n_available_fraction", .063, "fraction", "Fraksi kerja N-tersedia terhadap N-total; perlu validasi lokal."),
            listOf("n_sensor_critical", 126.0, "mg/kg N-tersedia", "Ambang kerja koreksi dosis sensor."),
            listOf("p_sensor_critical", 6.6, "mg/kg P", "Ambang kerja koreksi dosis sensor."),
            listOf("k_sensor_critical", 78.2, "mg/kg K", "Ambang kerja koreksi dosis sensor."),
            listOf("sensor_max_reduction", .30, "fraction", "Pengurangan maksimum dosis pupuk berdasarkan sensor adalah 30%."),
            listOf("npk_urea_n_fraction", .46, "fraction", "Urea 46% N."),
            listOf("npk_sp36_p2o5_fraction", .36, "fraction", "SP-36 36% P2O5."),
            listOf("npk_kcl_k2o_fraction", .60, "fraction", "KCl 60% K2O."),
            listOf("lime_target_ph", 6.5, "pH", "Target pH operasional."),
            listOf("lime_buffer_capacity", 1.0, "cmolc/kg/pH", "Asumsi kerja, bukan standar universal; ganti dengan hasil uji buffer/inkubasi."),
            listOf("lime_bulk_density", 1.2, "g/cm3", "Asumsi bobot isi mineral topsoil."),
            listOf("lime_depth_cm", 30.0, "cm", "Topsoil 0–30 cm sesuai rancangan Soil-IntelliSense."),
            listOf("lime_cce", 100.0, "%", "Asumsi CCE efektif minimum; utamakan sertifikat produk."),
            listOf("awc_moisture_min", 0.0, "%", "Hasil PWP–FC dinormalisasi ke 0–100% AWC."),
            listOf("awc_moisture_max", 100.0, "%", "Hasil PWP–FC dinormalisasi ke 0–100% AWC.")
        )
        params.forEach { p -> db.insertOrThrow("model_parameters", null, values("parameter" to p[0], "value" to p[1], "unit" to p[2], "note" to p[3])) }
    }

    private fun seedLimeRules(db: SQLiteDatabase) {
        fun add(c: String, ranges: List<Triple<Double,Double,Double>>) = ranges.forEach { (min,max,r) -> db.insertOrThrow("lime_radius_rules", null, values("crop_code" to c,"min_age" to min,"max_age" to max,"radius_m" to r)) }
        val coconut = listOf(Triple(0.0, .999999, .5), Triple(1.0,2.0,1.0), Triple(2.000001,3.0,1.5), Triple(3.000001,100.0,2.0))
        add("coconut_dalam", coconut); add("coconut_hybrid", coconut); add("coconut_genjah", coconut)
        add("oilpalm", listOf(Triple(0.0,.499999,.5),Triple(.5,1.999999,1.0),Triple(2.0,3.999999,1.5),Triple(4.0,100.0,2.0)))
        add("cocoa", listOf(Triple(0.0,.999999,.3),Triple(1.0,2.999999,.75),Triple(3.0,100.0,1.5)))
        listOf("coffee_arabica","coffee_robusta","coffee_liberica","coffee_excelsa").forEach { add(it,listOf(Triple(0.0,.999999,.35),Triple(1.0,2.999999,.5),Triple(3.0,100.0,.75))) }
    }

    private fun seedAwc(db: SQLiteDatabase) {
        fun add(code: String, severe: Double, trigger: Double, optimal: Double, note: String) = db.insertOrThrow("awc_rules", null, values("crop_code" to code,"severe" to severe,"trigger_pct" to trigger,"optimal" to optimal,"note" to note))
        listOf("coconut_dalam","coconut_hybrid","coconut_genjah").forEach { add(it,25.0,50.0,75.0,"Ambang kerja AWC kelapa; perlu verifikasi tanah, umur, akar dan iklim.") }
        add("oilpalm",25.0,50.0,75.0,"Ambang kerja AWC kelapa sawit; perlu verifikasi lokal.")
        add("cocoa",33.0,67.0,85.0,"Ambang kerja AWC kakao; perlu verifikasi lokal.")
        listOf("coffee_arabica","coffee_robusta","coffee_liberica","coffee_excelsa").forEach { add(it,0.0,0.0,0.0,"Belum ada ambang AWC kopi yang tervalidasi; tidak dibuat otomatis.") }
    }
}

internal data class CropProfileReference(
    val code: String, val label: String, val population: Double, val spacing: String,
    val populationNote: String, val source: String, val applicationMethod: String,
    val schedule: String, val frequency: Int, val note: String
)
internal data class SopProductReference(val code: String, val name: String, val amount: Double, val element: String?)
internal data class SopDoseGroup(
    val ageLabel: String, val source: String, val method: String, val schedule: String,
    val frequency: Int, val notes: String, val soilType: String, val products: List<SopProductReference>
)
internal data class SopEventReference(val month: Int, val products: List<SopProductReference>, val method: String, val source: String)
internal data class SoilClassRule(val cuts: List<Double>, val labels: List<String>, val unit: String, val note: String)
internal data class AwcRule(val severe: Double, val trigger: Double, val optimal: Double, val note: String)
