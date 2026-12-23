package id.ac.uns.soilintellisense

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/** Local-only SQLite store. Agronomic reference data are stored in the same native database. */
data class FarmRecord(
    val id: Long = 0, val name: String, val cropCode: String, val cropLabel: String,
    val areaHa: Double, val plantAge: Double, val soilType: String = "mineral",
    val phase: String = "Menghasilkan", val population: Double, val npkGrade: String = "15-15-15",
    val bufferCapacity: Double = 1.0, val bulkDensity: Double = 1.2,
    val limeRadiusM: Double = 2.0, val dolomiteCce: Double = 100.0, val active: Boolean = false,
    val region: String = "Jawa", val address: String = "", val notes: String = "", val limeDepthCm: Double = 30.0,
    val rowSpacingM: Double = 0.0, val plantSpacingM: Double = 0.0, val plantingPattern: String = "rectangular", val effectiveAreaPct: Double = 85.0, val establishmentPct: Double = 90.0, val seedReservePct: Double = 10.0
)

data class CalibrationPair(val sensor: Double, val reference: Double)
data class CalibrationRecord(
    val parameter: String, val rawLow: Double, val valueLow: Double,
    val rawHigh: Double, val valueHigh: Double, val updatedAt: Long,
    val modelType: String = "linear-two-point", val slope: Double = 1.0, val intercept: Double = 0.0,
    val minX: Double = Double.NEGATIVE_INFINITY, val maxX: Double = Double.POSITIVE_INFINITY,
    val rmse: Double? = null, val mae: Double? = null, val bias: Double? = null,
    val trainingJson: String = "[]", val validationJson: String = "[]", val enabled: Boolean = true,
    val note: String = ""
)

data class SavedReport(
    val id: Long = 0, val title: String, val farmName: String, val cropLabel: String,
    val measuredAt: Long, val createdAt: Long, val filePath: String, val readingId: Long? = null
)

data class SoilReading(
    val id: Long = 0, val farmId: Long, val measuredAt: Long = System.currentTimeMillis(),
    val nitrogen: Double? = null, val phosphorus: Double? = null, val potassium: Double? = null,
    val ph: Double? = null, val ec: Double? = null, val ecUnit: String = "us",
    val moisture: Double? = null, val temperature: Double? = null, val note: String = "",
    val source: String = "manual", val fertility: Double? = null, val rawFrame: String? = null,
    val nitrogenTotalPct: Double? = null, val pMethod: String = "sensor", val kMethod: String = "sensor",
    val ecMethod: String = "sensor", val salinity: Double? = null,
    val rawSensorValues: String = "{}", val calibrationApplied: String = ""
)

class SoilIntelliSenseLocalDb(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
    companion object {
        private const val DB_NAME = "soil_intellisense_native.db"
        private const val DB_VERSION = 7
        private const val TABLE_FARMS = "farms"
        private const val TABLE_READINGS = "readings"
        private const val TABLE_CALIBRATION = "calibration"
        private const val TABLE_SETTINGS = "settings"
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        createOperationalTables(db)
        CropReferenceSeed.createTables(db)
        CropReferenceSeed.seed(db)
    }

    private fun createOperationalTables(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE farms (
            id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, crop_code TEXT NOT NULL,
            crop_label TEXT NOT NULL, area_ha REAL NOT NULL DEFAULT 0, plant_age REAL NOT NULL DEFAULT 0,
            soil_type TEXT NOT NULL DEFAULT 'mineral', phase TEXT NOT NULL DEFAULT 'Menghasilkan',
            population REAL NOT NULL, npk_grade TEXT NOT NULL DEFAULT '15-15-15',
            buffer_capacity REAL NOT NULL DEFAULT 1.0, bulk_density REAL NOT NULL DEFAULT 1.2,
            lime_radius_m REAL NOT NULL DEFAULT 2.0, dolomite_cce REAL NOT NULL DEFAULT 100,
            active INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL,
            region TEXT NOT NULL DEFAULT 'Jawa', address TEXT NOT NULL DEFAULT '', notes TEXT NOT NULL DEFAULT '',
            lime_depth_cm REAL NOT NULL DEFAULT 30, row_spacing_m REAL NOT NULL DEFAULT 0, plant_spacing_m REAL NOT NULL DEFAULT 0, effective_area_pct REAL NOT NULL DEFAULT 85, establishment_pct REAL NOT NULL DEFAULT 90, seed_reserve_pct REAL NOT NULL DEFAULT 10, planting_pattern TEXT NOT NULL DEFAULT 'rectangular')""")
        db.execSQL("""CREATE TABLE readings (
            id INTEGER PRIMARY KEY AUTOINCREMENT, farm_id INTEGER NOT NULL,
            measured_at INTEGER NOT NULL, nitrogen REAL, phosphorus REAL, potassium REAL,
            ph REAL, ec REAL, ec_unit TEXT NOT NULL DEFAULT 'us', moisture REAL,
            temperature REAL, fertility REAL, raw_frame TEXT, note TEXT, source TEXT NOT NULL DEFAULT 'manual',
            nitrogen_total_pct REAL, p_method TEXT NOT NULL DEFAULT 'sensor', k_method TEXT NOT NULL DEFAULT 'sensor',
            ec_method TEXT NOT NULL DEFAULT 'sensor', salinity REAL, raw_sensor_json TEXT NOT NULL DEFAULT '{}',
            calibration_applied TEXT NOT NULL DEFAULT '',
            FOREIGN KEY(farm_id) REFERENCES farms(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX idx_readings_farm_time ON readings(farm_id, measured_at DESC)")
        db.execSQL("""CREATE TABLE calibration (
            parameter TEXT PRIMARY KEY, raw_low REAL NOT NULL, value_low REAL NOT NULL,
            raw_high REAL NOT NULL, value_high REAL NOT NULL, updated_at INTEGER NOT NULL,
            model_type TEXT NOT NULL DEFAULT 'linear-two-point', slope REAL NOT NULL DEFAULT 1,
            intercept REAL NOT NULL DEFAULT 0, min_x REAL, max_x REAL, rmse REAL, mae REAL, bias REAL,
            training_json TEXT NOT NULL DEFAULT '[]', validation_json TEXT NOT NULL DEFAULT '[]',
            enabled INTEGER NOT NULL DEFAULT 1, note TEXT NOT NULL DEFAULT '')""")
        db.execSQL("CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        createSavedReportsTable(db)
        db.execSQL("INSERT INTO settings(key,value) VALUES('database_mode','local_only')")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            safeAddColumn(db, TABLE_READINGS, "fertility REAL")
            safeAddColumn(db, TABLE_READINGS, "raw_frame TEXT")
        }
        if (oldVersion < 3) {
            safeAddColumn(db, TABLE_FARMS, "region TEXT NOT NULL DEFAULT 'Jawa'")
            safeAddColumn(db, TABLE_FARMS, "address TEXT NOT NULL DEFAULT ''")
            safeAddColumn(db, TABLE_FARMS, "notes TEXT NOT NULL DEFAULT ''")
            safeAddColumn(db, TABLE_FARMS, "lime_depth_cm REAL NOT NULL DEFAULT 30")
            safeAddColumn(db, TABLE_READINGS, "nitrogen_total_pct REAL")
            safeAddColumn(db, TABLE_READINGS, "p_method TEXT NOT NULL DEFAULT 'sensor'")
            safeAddColumn(db, TABLE_READINGS, "k_method TEXT NOT NULL DEFAULT 'sensor'")
            safeAddColumn(db, TABLE_READINGS, "ec_method TEXT NOT NULL DEFAULT 'sensor'")
            safeAddColumn(db, TABLE_READINGS, "salinity REAL")
            safeAddColumn(db, TABLE_READINGS, "raw_sensor_json TEXT NOT NULL DEFAULT '{}'")
            safeAddColumn(db, TABLE_READINGS, "calibration_applied TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 4) {
            safeAddColumn(db, TABLE_CALIBRATION, "model_type TEXT NOT NULL DEFAULT 'linear-two-point'")
            safeAddColumn(db, TABLE_CALIBRATION, "slope REAL NOT NULL DEFAULT 1")
            safeAddColumn(db, TABLE_CALIBRATION, "intercept REAL NOT NULL DEFAULT 0")
            safeAddColumn(db, TABLE_CALIBRATION, "min_x REAL")
            safeAddColumn(db, TABLE_CALIBRATION, "max_x REAL")
            safeAddColumn(db, TABLE_CALIBRATION, "rmse REAL")
            safeAddColumn(db, TABLE_CALIBRATION, "mae REAL")
            safeAddColumn(db, TABLE_CALIBRATION, "bias REAL")
            safeAddColumn(db, TABLE_CALIBRATION, "training_json TEXT NOT NULL DEFAULT '[]'")
            safeAddColumn(db, TABLE_CALIBRATION, "validation_json TEXT NOT NULL DEFAULT '[]'")
            safeAddColumn(db, TABLE_CALIBRATION, "enabled INTEGER NOT NULL DEFAULT 1")
            safeAddColumn(db, TABLE_CALIBRATION, "note TEXT NOT NULL DEFAULT ''")
            db.execSQL("UPDATE calibration SET slope=(value_high-value_low)/(raw_high-raw_low), intercept=value_low-((value_high-value_low)/(raw_high-raw_low))*raw_low, min_x=MIN(raw_low,raw_high), max_x=MAX(raw_low,raw_high) WHERE ABS(raw_high-raw_low)>0")
        }
        if (oldVersion < 6) createSavedReportsTable(db)
        if (oldVersion < 7) {
            safeAddColumn(db, TABLE_FARMS, "row_spacing_m REAL NOT NULL DEFAULT 0")
            safeAddColumn(db, TABLE_FARMS, "plant_spacing_m REAL NOT NULL DEFAULT 0")
            safeAddColumn(db, TABLE_FARMS, "effective_area_pct REAL NOT NULL DEFAULT 85")
            safeAddColumn(db, TABLE_FARMS, "establishment_pct REAL NOT NULL DEFAULT 90")
            safeAddColumn(db, TABLE_FARMS, "seed_reserve_pct REAL NOT NULL DEFAULT 10")
            safeAddColumn(db, TABLE_FARMS, "planting_pattern TEXT NOT NULL DEFAULT 'rectangular'")
            db.execSQL("UPDATE farms SET planting_pattern='triangular' WHERE crop_code IN ('coconut_dalam','coconut_hybrid','coconut_genjah','oilpalm')")
        }
        // v5 installs/refreshes the native crop, SOP, classification and model reference tables.
        // Operational farms, readings and calibrations are not dropped or rewritten.
        CropReferenceSeed.createTables(db)
        CropReferenceSeed.seed(db)
    }

    private fun safeAddColumn(db: SQLiteDatabase, table: String, definition: String) {
        val name = definition.trim().substringBefore(' ').trim()
        val exists = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            var found = false
            while (c.moveToNext()) if (c.getString(1).equals(name, true)) found = true
            found
        }
        if (!exists) db.execSQL("ALTER TABLE $table ADD COLUMN $definition")
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        // A small idempotent seed-version check also repairs reference data if a prior seed was interrupted.
        try { CropReferenceSeed.seed(db) } catch (_: Exception) { /* keep operational data accessible */ }
    }

    fun farms(): List<FarmRecord> = readableDatabase.rawQuery("SELECT * FROM farms ORDER BY active DESC, name COLLATE NOCASE", null).use { c -> buildList { while (c.moveToNext()) add(c.toFarm()) } }
    fun farm(id: Long): FarmRecord? = readableDatabase.rawQuery("SELECT * FROM farms WHERE id=?", arrayOf(id.toString())).use { c -> if (c.moveToFirst()) c.toFarm() else null }
    fun activeFarm(): FarmRecord? = readableDatabase.rawQuery("SELECT * FROM farms WHERE active=1 ORDER BY id DESC LIMIT 1", null).use { c -> if (c.moveToFirst()) c.toFarm() else null }

    fun saveFarm(farm: FarmRecord): Long {
        val v = ContentValues().apply {
            put("name", farm.name); put("crop_code", farm.cropCode); put("crop_label", farm.cropLabel)
            put("area_ha", farm.areaHa); put("plant_age", farm.plantAge); put("soil_type", farm.soilType)
            put("phase", farm.phase); put("population", farm.population); put("npk_grade", farm.npkGrade)
            put("buffer_capacity", farm.bufferCapacity); put("bulk_density", farm.bulkDensity)
            put("lime_radius_m", farm.limeRadiusM); put("dolomite_cce", farm.dolomiteCce)
            put("active", if (farm.active) 1 else 0); put("region", farm.region); put("address", farm.address)
            put("notes", farm.notes); put("lime_depth_cm", farm.limeDepthCm)
            put("row_spacing_m", farm.rowSpacingM); put("plant_spacing_m", farm.plantSpacingM); put("effective_area_pct", farm.effectiveAreaPct); put("establishment_pct", farm.establishmentPct); put("seed_reserve_pct", farm.seedReservePct); put("planting_pattern", farm.plantingPattern)
            if (farm.id == 0L) put("created_at", System.currentTimeMillis())
        }
        return if (farm.id == 0L) writableDatabase.insertOrThrow(TABLE_FARMS, null, v) else {
            writableDatabase.update(TABLE_FARMS, v, "id=?", arrayOf(farm.id.toString())); farm.id
        }
    }

    fun setActiveFarm(id: Long) { writableDatabase.beginTransaction(); try { writableDatabase.execSQL("UPDATE farms SET active=0"); writableDatabase.execSQL("UPDATE farms SET active=1 WHERE id=?", arrayOf(id)); writableDatabase.setTransactionSuccessful() } finally { writableDatabase.endTransaction() } }
    fun deleteFarm(id: Long) { writableDatabase.delete(TABLE_FARMS, "id=?", arrayOf(id.toString())) }

    fun saveReading(r: SoilReading): Long {
        val v = ContentValues().apply {
            put("farm_id", r.farmId); put("measured_at", r.measuredAt); putNullable("nitrogen", r.nitrogen)
            putNullable("phosphorus", r.phosphorus); putNullable("potassium", r.potassium); putNullable("ph", r.ph)
            putNullable("ec", r.ec); put("ec_unit", r.ecUnit); putNullable("moisture", r.moisture)
            putNullable("temperature", r.temperature); putNullable("fertility", r.fertility); put("raw_frame", r.rawFrame)
            put("note", r.note); put("source", r.source); putNullable("nitrogen_total_pct", r.nitrogenTotalPct)
            put("p_method", r.pMethod); put("k_method", r.kMethod); put("ec_method", r.ecMethod)
            putNullable("salinity", r.salinity); put("raw_sensor_json", r.rawSensorValues); put("calibration_applied", r.calibrationApplied)
        }
        return writableDatabase.insertOrThrow(TABLE_READINGS, null, v)
    }

    fun updateReading(r: SoilReading) {
        require(r.id > 0) { "ID riwayat tidak valid." }
        val values = ContentValues().apply {
            put("farm_id", r.farmId); put("measured_at", r.measuredAt); putNullable("nitrogen", r.nitrogen)
            putNullable("phosphorus", r.phosphorus); putNullable("potassium", r.potassium); putNullable("ph", r.ph)
            putNullable("ec", r.ec); put("ec_unit", r.ecUnit); putNullable("moisture", r.moisture)
            putNullable("temperature", r.temperature); putNullable("fertility", r.fertility); put("raw_frame", r.rawFrame)
            put("note", r.note); put("source", r.source); putNullable("nitrogen_total_pct", r.nitrogenTotalPct)
            put("p_method", r.pMethod); put("k_method", r.kMethod); put("ec_method", r.ecMethod)
            putNullable("salinity", r.salinity); put("raw_sensor_json", r.rawSensorValues); put("calibration_applied", r.calibrationApplied)
        }
        val changed = writableDatabase.update(TABLE_READINGS, values, "id=?", arrayOf(r.id.toString()))
        check(changed == 1) { "Riwayat tidak ditemukan atau gagal diperbarui." }
    }

    fun readings(farmId: Long? = null, limit: Int = 500): List<SoilReading> {
        val sql = if (farmId == null) "SELECT * FROM readings ORDER BY measured_at DESC LIMIT ?" else "SELECT * FROM readings WHERE farm_id=? ORDER BY measured_at DESC LIMIT ?"
        val args = if (farmId == null) arrayOf(limit.toString()) else arrayOf(farmId.toString(), limit.toString())
        return readableDatabase.rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(c.toReading()) } }
    }
    fun latestReading(farmId: Long): SoilReading? = readings(farmId, 1).firstOrNull()
    fun deleteReading(id: Long) { writableDatabase.delete(TABLE_READINGS, "id=?", arrayOf(id.toString())) }


    private fun createSavedReportsTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS saved_reports (
            id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, farm_name TEXT NOT NULL,
            crop_label TEXT NOT NULL, measured_at INTEGER NOT NULL, created_at INTEGER NOT NULL,
            file_path TEXT NOT NULL, reading_id INTEGER)""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_saved_reports_created ON saved_reports(created_at DESC)")
    }

    fun saveReport(report: SavedReport): Long {
        val values = ContentValues().apply {
            put("title", report.title); put("farm_name", report.farmName); put("crop_label", report.cropLabel)
            put("measured_at", report.measuredAt); put("created_at", report.createdAt)
            put("file_path", report.filePath); if (report.readingId == null) putNull("reading_id") else put("reading_id", report.readingId)
        }
        return writableDatabase.insertOrThrow("saved_reports", null, values)
    }

    fun savedReports(): List<SavedReport> = readableDatabase.rawQuery("SELECT * FROM saved_reports ORDER BY created_at DESC, id DESC", null).use { c ->
        buildList { while (c.moveToNext()) add(SavedReport(
            id=c.getLong(c.getColumnIndexOrThrow("id")), title=c.getString(c.getColumnIndexOrThrow("title")),
            farmName=c.getString(c.getColumnIndexOrThrow("farm_name")), cropLabel=c.getString(c.getColumnIndexOrThrow("crop_label")),
            measuredAt=c.getLong(c.getColumnIndexOrThrow("measured_at")), createdAt=c.getLong(c.getColumnIndexOrThrow("created_at")),
            filePath=c.getString(c.getColumnIndexOrThrow("file_path")), readingId=if(c.isNull(c.getColumnIndexOrThrow("reading_id"))) null else c.getLong(c.getColumnIndexOrThrow("reading_id"))
        )) }
    }

    fun updateSavedReportPath(id: Long, path: String) { writableDatabase.update("saved_reports", ContentValues().apply { put("file_path", path) }, "id=?", arrayOf(id.toString())) }
    fun deleteSavedReport(id: Long) { writableDatabase.delete("saved_reports", "id=?", arrayOf(id.toString())) }

    fun saveCalibration(parameter: String, rawLow: Double, valueLow: Double, rawHigh: Double, valueHigh: Double, modelType: String = "linear-two-point", note: String = "") {
        require(rawHigh != rawLow) { "Titik kalibrasi sensor harus berbeda." }
        val slope = (valueHigh - valueLow) / (rawHigh - rawLow)
        val intercept = valueLow - slope * rawLow
        val v = ContentValues().apply {
            put("parameter", parameter); put("raw_low", rawLow); put("value_low", valueLow); put("raw_high", rawHigh); put("value_high", valueHigh)
            put("updated_at", System.currentTimeMillis()); put("model_type", modelType); put("slope", slope); put("intercept", intercept)
            put("min_x", minOf(rawLow, rawHigh)); put("max_x", maxOf(rawLow, rawHigh)); put("enabled", 1); put("note", note)
        }
        writableDatabase.insertWithOnConflict(TABLE_CALIBRATION, null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun savePwpFcCalibration(rawPwp: Double, rawFc: Double) {
        require(rawFc != rawPwp) { "Nilai sensor pada PWP dan FC harus berbeda." }
        saveCalibration("Kelembapan", rawPwp, 0.0, rawFc, 100.0, "pwp-fc", "PWP=0% AWC; FC=100% AWC; interpolasi linear khusus sampel dan kedalaman yang sama.")
    }

    fun savePhBufferCalibration(raw4: Double, rawHigh: Double, refHigh: Double) {
        require(raw4 != rawHigh && refHigh in 6.86..7.0) { "Buffer kedua harus 6,86 atau 7,00 dan nilai sensor harus berbeda." }
        saveCalibration("pH", raw4, 4.0, rawHigh, refHigh, "ph-buffer", "Kalibrasi menggunakan buffer pH 4,00 dan buffer kedua 6,86/7,00.")
    }

    fun saveRegressionCalibration(parameter: String, train: List<CalibrationPair>, validation: List<CalibrationPair>) {
        require(train.size >= 5) { "Minimal lima pasangan data latih diperlukan." }
        require(validation.size >= 3) { "Minimal tiga pasangan validasi independen diperlukan." }
        require((train + validation).all { it.sensor.isFinite() && it.reference.isFinite() }) { "Seluruh data kalibrasi harus berupa angka hingga (finite)." }
        require(train.map { it.sensor }.distinct().size >= 2) { "Data latih memerlukan sekurangnya dua nilai sensor yang berbeda." }
        val mx = train.map { it.sensor }.average(); val my = train.map { it.reference }.average()
        val xx = train.sumOf { (it.sensor - mx) * (it.sensor - mx) }
        require(xx > 1e-12) { "Nilai sensor terlalu seragam; regresi tidak dapat dihitung." }
        val xy = train.sumOf { (it.sensor - mx) * (it.reference - my) }
        val slope = xy / xx; val intercept = my - slope * mx
        val errors = validation.map { intercept + slope * it.sensor - it.reference }
        val rmse = kotlin.math.sqrt(errors.sumOf { it * it } / errors.size)
        val mae = errors.sumOf { kotlin.math.abs(it) } / errors.size
        val bias = errors.average()
        val trainJson = JSONArray().apply { train.forEach { put(JSONObject().put("sensor", it.sensor).put("reference", it.reference)) } }.toString()
        val validJson = JSONArray().apply { validation.forEach { put(JSONObject().put("sensor", it.sensor).put("reference", it.reference)) } }.toString()
        val v = ContentValues().apply {
            put("parameter", parameter); put("raw_low", train.minOf { it.sensor }); put("value_low", intercept + slope * train.minOf { it.sensor })
            put("raw_high", train.maxOf { it.sensor }); put("value_high", intercept + slope * train.maxOf { it.sensor })
            put("updated_at", System.currentTimeMillis()); put("model_type", "linear-regression")
            put("slope", slope); put("intercept", intercept); put("min_x", train.minOf { it.sensor }); put("max_x", train.maxOf { it.sensor })
            put("rmse", rmse); put("mae", mae); put("bias", bias); put("training_json", trainJson); put("validation_json", validJson)
            put("enabled", 1); put("note", "Regresi linear y=a+bx; koefisien dibentuk hanya dari data latih. Metrik dihitung pada validasi independen.")
        }
        writableDatabase.insertWithOnConflict(TABLE_CALIBRATION, null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun calibration(parameter: String): CalibrationRecord? = readableDatabase.rawQuery("SELECT * FROM calibration WHERE parameter=?", arrayOf(parameter)).use { c -> if (!c.moveToFirst()) null else c.toCalibration() }
    fun calibrations(): List<CalibrationRecord> = readableDatabase.rawQuery("SELECT * FROM calibration ORDER BY parameter", null).use { c -> buildList { while (c.moveToNext()) add(c.toCalibration()) } }
    fun deleteCalibration(parameter: String) { writableDatabase.delete(TABLE_CALIBRATION, "parameter=?", arrayOf(parameter)) }
    fun setting(key: String, fallback: String = ""): String = readableDatabase.rawQuery("SELECT value FROM settings WHERE key=?", arrayOf(key)).use { c -> if (c.moveToFirst()) c.getString(0) else fallback }
    fun setSetting(key: String, value: String) { writableDatabase.insertWithOnConflict(TABLE_SETTINGS, null, ContentValues().apply { put("key", key); put("value", value) }, SQLiteDatabase.CONFLICT_REPLACE) }

    internal fun cropProfile(code: String): CropProfileReference? = readableDatabase.rawQuery("SELECT * FROM crop_profiles WHERE crop_code=?", arrayOf(code)).use { c ->
        if (!c.moveToFirst()) null else CropProfileReference(c.getString(c.getColumnIndexOrThrow("crop_code")), c.getString(c.getColumnIndexOrThrow("label")), c.getDouble(c.getColumnIndexOrThrow("population")), c.getString(c.getColumnIndexOrThrow("spacing")), c.getString(c.getColumnIndexOrThrow("population_note")), c.getString(c.getColumnIndexOrThrow("source")), c.getString(c.getColumnIndexOrThrow("application_method")), c.getString(c.getColumnIndexOrThrow("schedule")), c.getInt(c.getColumnIndexOrThrow("frequency")), c.getString(c.getColumnIndexOrThrow("profile_note")))
    }

    internal fun sopGroup(crop: String, age: Double, soilType: String = "mineral"): SopDoseGroup? {
        val sql = "SELECT * FROM sop_groups WHERE crop_code=? AND (soil_type='all' OR soil_type=?) AND ? BETWEEN min_age AND max_age ORDER BY CASE WHEN soil_type=? THEN 0 ELSE 1 END LIMIT 1"
        return readableDatabase.rawQuery(sql, arrayOf(crop, soilType, age.toString(), soilType)).use { c ->
            if (!c.moveToFirst()) null else {
                val id = c.getLong(c.getColumnIndexOrThrow("group_id"))
                val products = readableDatabase.rawQuery("SELECT sp.product_code,sp.amount_g_tree_year,fp.display_name,fp.nutrient_element FROM sop_products sp JOIN fertilizer_products fp ON fp.product_code=sp.product_code WHERE sp.group_id=? ORDER BY sp.rowid", arrayOf(id.toString())).use { p -> buildList { while (p.moveToNext()) add(SopProductReference(p.getString(0), p.getString(2), p.getDouble(1), if (p.isNull(3)) null else p.getString(3))) } }
                SopDoseGroup(c.getString(c.getColumnIndexOrThrow("age_label")),c.getString(c.getColumnIndexOrThrow("source")),c.getString(c.getColumnIndexOrThrow("application_method")),c.getString(c.getColumnIndexOrThrow("schedule")),c.getInt(c.getColumnIndexOrThrow("frequency")),c.getString(c.getColumnIndexOrThrow("notes")),c.getString(c.getColumnIndexOrThrow("soil_type")),products)
            }
        }
    }

    internal fun sopEvents(stage: String): List<SopEventReference> = readableDatabase.rawQuery("SELECT * FROM sop_events WHERE crop_code='oilpalm' AND stage=? ORDER BY month_after_planting", arrayOf(stage)).use { c ->
        buildList { while (c.moveToNext()) { val id=c.getLong(c.getColumnIndexOrThrow("event_id")); val products=readableDatabase.rawQuery("SELECT ep.product_code,ep.amount_g_tree,fp.display_name,fp.nutrient_element FROM sop_event_products ep JOIN fertilizer_products fp ON fp.product_code=ep.product_code WHERE ep.event_id=?", arrayOf(id.toString())).use { p -> buildList { while(p.moveToNext()) add(SopProductReference(p.getString(0),p.getString(2),p.getDouble(1),if(p.isNull(3)) null else p.getString(3))) } }; add(SopEventReference(c.getInt(c.getColumnIndexOrThrow("month_after_planting")),products,c.getString(c.getColumnIndexOrThrow("application_method")),c.getString(c.getColumnIndexOrThrow("source")))) } }
    }

    internal fun classificationRule(parameter: String, method: String): SoilClassRule? = readableDatabase.rawQuery("SELECT * FROM classification_rules WHERE parameter=? AND method=?", arrayOf(parameter, method)).use { c ->
        if (!c.moveToFirst()) null else {
            val cuts = JSONArray(c.getString(c.getColumnIndexOrThrow("cuts_json"))).let { a -> (0 until a.length()).map { a.getDouble(it) } }
            val labels = JSONArray(c.getString(c.getColumnIndexOrThrow("labels_json"))).let { a -> (0 until a.length()).map { a.getString(it) } }
            SoilClassRule(cuts, labels, c.getString(c.getColumnIndexOrThrow("unit")), c.getString(c.getColumnIndexOrThrow("note")))
        }
    }

    fun modelParameter(key: String, fallback: Double): Double = readableDatabase.rawQuery("SELECT value FROM model_parameters WHERE parameter=?", arrayOf(key)).use { if (it.moveToFirst()) it.getDouble(0) else fallback }
    internal fun awcRule(crop: String): AwcRule? = readableDatabase.rawQuery("SELECT * FROM awc_rules WHERE crop_code=?", arrayOf(crop)).use { c ->
        if (!c.moveToFirst()) null else AwcRule(c.getDouble(c.getColumnIndexOrThrow("severe")),c.getDouble(c.getColumnIndexOrThrow("trigger_pct")),c.getDouble(c.getColumnIndexOrThrow("optimal")),c.getString(c.getColumnIndexOrThrow("note"))).takeIf { it.trigger > 0 }
    }
    fun limeRadius(crop: String, age: Double, fallback: Double): Double = readableDatabase.rawQuery("SELECT radius_m FROM lime_radius_rules WHERE crop_code=? AND ? BETWEEN min_age AND max_age LIMIT 1", arrayOf(crop, age.toString())).use { if (it.moveToFirst()) it.getDouble(0) else fallback }
    fun referenceStats(): Map<String, Int> = mapOf(
        "Komoditas" to count("crop_profiles"), "Kelompok dosis SOP" to count("sop_groups"), "Produk pupuk" to count("fertilizer_products"),
        "Jadwal kejadian TBM" to count("sop_events"), "Aturan klasifikasi" to count("classification_rules"), "Model parameter" to count("model_parameters")
    )
    private fun count(table: String): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null).use { if(it.moveToFirst()) it.getInt(0) else 0 }

    private fun ContentValues.putNullable(key: String, value: Double?) { if (value == null) putNull(key) else put(key, value) }
    private fun android.database.Cursor.numberOrNull(column: String): Double? { val i=getColumnIndexOrThrow(column); return if(isNull(i)) null else getDouble(i) }
    private fun android.database.Cursor.toFarm() = FarmRecord(
        id=getLong(getColumnIndexOrThrow("id")),name=getString(getColumnIndexOrThrow("name")),cropCode=getString(getColumnIndexOrThrow("crop_code")),cropLabel=getString(getColumnIndexOrThrow("crop_label")),
        areaHa=getDouble(getColumnIndexOrThrow("area_ha")),plantAge=getDouble(getColumnIndexOrThrow("plant_age")),soilType=getString(getColumnIndexOrThrow("soil_type")),phase=getString(getColumnIndexOrThrow("phase")),
        population=getDouble(getColumnIndexOrThrow("population")),npkGrade=getString(getColumnIndexOrThrow("npk_grade")),bufferCapacity=getDouble(getColumnIndexOrThrow("buffer_capacity")),bulkDensity=getDouble(getColumnIndexOrThrow("bulk_density")),
        limeRadiusM=getDouble(getColumnIndexOrThrow("lime_radius_m")),dolomiteCce=getDouble(getColumnIndexOrThrow("dolomite_cce")),active=getInt(getColumnIndexOrThrow("active"))==1,
        region=getString(getColumnIndexOrThrow("region")),address=getString(getColumnIndexOrThrow("address")),notes=getString(getColumnIndexOrThrow("notes")),limeDepthCm=getDouble(getColumnIndexOrThrow("lime_depth_cm")),rowSpacingM=getDouble(getColumnIndexOrThrow("row_spacing_m")),plantSpacingM=getDouble(getColumnIndexOrThrow("plant_spacing_m")),effectiveAreaPct=getDouble(getColumnIndexOrThrow("effective_area_pct")),establishmentPct=getDouble(getColumnIndexOrThrow("establishment_pct")),seedReservePct=getDouble(getColumnIndexOrThrow("seed_reserve_pct")),plantingPattern=getString(getColumnIndexOrThrow("planting_pattern"))
    )
    private fun android.database.Cursor.toReading() = SoilReading(
        id=getLong(getColumnIndexOrThrow("id")),farmId=getLong(getColumnIndexOrThrow("farm_id")),measuredAt=getLong(getColumnIndexOrThrow("measured_at")),nitrogen=numberOrNull("nitrogen"),
        phosphorus=numberOrNull("phosphorus"),potassium=numberOrNull("potassium"),ph=numberOrNull("ph"),ec=numberOrNull("ec"),ecUnit=getString(getColumnIndexOrThrow("ec_unit")),
        moisture=numberOrNull("moisture"),temperature=numberOrNull("temperature"),note=getString(getColumnIndexOrThrow("note"))?:"",source=getString(getColumnIndexOrThrow("source"))?:"manual",
        fertility=numberOrNull("fertility"),rawFrame=if(isNull(getColumnIndexOrThrow("raw_frame"))) null else getString(getColumnIndexOrThrow("raw_frame")),
        nitrogenTotalPct=numberOrNull("nitrogen_total_pct"),pMethod=getString(getColumnIndexOrThrow("p_method")),kMethod=getString(getColumnIndexOrThrow("k_method")),ecMethod=getString(getColumnIndexOrThrow("ec_method")),salinity=numberOrNull("salinity"),
        rawSensorValues=getString(getColumnIndexOrThrow("raw_sensor_json")),calibrationApplied=getString(getColumnIndexOrThrow("calibration_applied"))
    )
    private fun android.database.Cursor.toCalibration() = CalibrationRecord(
        parameter=getString(getColumnIndexOrThrow("parameter")),rawLow=getDouble(getColumnIndexOrThrow("raw_low")),valueLow=getDouble(getColumnIndexOrThrow("value_low")),rawHigh=getDouble(getColumnIndexOrThrow("raw_high")),valueHigh=getDouble(getColumnIndexOrThrow("value_high")),updatedAt=getLong(getColumnIndexOrThrow("updated_at")),
        modelType=getString(getColumnIndexOrThrow("model_type")),slope=getDouble(getColumnIndexOrThrow("slope")),intercept=getDouble(getColumnIndexOrThrow("intercept")),minX=numberOrNull("min_x")?:Double.NEGATIVE_INFINITY,maxX=numberOrNull("max_x")?:Double.POSITIVE_INFINITY,
        rmse=numberOrNull("rmse"),mae=numberOrNull("mae"),bias=numberOrNull("bias"),trainingJson=getString(getColumnIndexOrThrow("training_json")),validationJson=getString(getColumnIndexOrThrow("validation_json")),enabled=getInt(getColumnIndexOrThrow("enabled"))==1,note=getString(getColumnIndexOrThrow("note"))
    )
}
