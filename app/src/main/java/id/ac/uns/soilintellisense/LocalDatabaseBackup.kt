package id.ac.uns.soilintellisense

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Versioned, checksummed backup of the complete local SQLite database. */
object LocalDatabaseBackup {
    private const val MAX_BACKUP_BYTES = 128L * 1024L * 1024L
    private const val MAX_BACKUP_TOTAL_BYTES = 512L * 1024L * 1024L
    private const val DATABASE_ENTRY = "soil_intellisense.db"
    private const val MANIFEST_ENTRY = "manifest.json"

    fun write(context: Context, output: OutputStream) {
        val database = context.getDatabasePath("soil_intellisense_native.db")
        require(database.isFile && database.length() > 0L) { "Database lokal belum tersedia." }
        require(database.length() <= MAX_BACKUP_BYTES) { "Ukuran database melebihi batas backup 128 MB." }
        val digest = sha256(database)
        val savedReports = JSONArray()
        val sql = SQLiteDatabase.openDatabase(database.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        val reportFiles = mutableListOf<Pair<String, File>>()
        try {
            val hasTable = sql.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='saved_reports'", null).use { it.moveToFirst() }
            if (hasTable) sql.rawQuery("SELECT id,file_path FROM saved_reports ORDER BY id", null).use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0); val source = File(c.getString(1))
                    if (source.isFile && source.length() <= MAX_BACKUP_BYTES) {
                        val entry = "reports/report_${id}_${source.name.replace(Regex("[^A-Za-z0-9_.-]"), "_")}.pdf"
                        reportFiles.add(entry to source)
                        savedReports.put(JSONObject().put("id", id).put("entry", entry).put("sha256", sha256(source)))
                    }
                }
            }
        } finally { sql.close() }
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            zip.putNextEntry(ZipEntry(DATABASE_ENTRY))
            database.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
            reportFiles.forEach { (entry, source) ->
                zip.putNextEntry(ZipEntry(entry))
                source.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            val manifest = JSONObject()
                .put("format", "soil-intellisense-backup")
                .put("formatVersion", 1)
                .put("databaseSchemaVersion", 6)
                .put("application", "Soil-IntelliSense")
                .put("applicationVersion", "1.6.1")
                .put("createdAt", System.currentTimeMillis())
                .put("databaseSha256", digest)
                .put("savedReports", savedReports)
                .toString(2)
            zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
            zip.write(manifest.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    /** Extracts to a private temp file, checks hash + SQLite integrity + required tables, then returns it. */
    fun validateAndExtract(context: Context, input: InputStream): File {
        val dir = File(context.cacheDir, "soil-restore").apply { mkdirs() }
        val database = File(dir, "restore-candidate.db")
        val manifestFile = File(dir, "restore-manifest.json")
        database.delete(); manifestFile.delete()
        var total = 0L
        try {
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val isReport = entry.name.matches(Regex("reports/[A-Za-z0-9_.-]+\\.pdf"))
                    require(!entry.isDirectory && (entry.name in setOf(DATABASE_ENTRY, MANIFEST_ENTRY) || isReport)) { "Isi backup tidak dikenali." }
                    val target = when (entry.name) {
                        DATABASE_ENTRY -> database
                        MANIFEST_ENTRY -> manifestFile
                        else -> File(dir, entry.name).apply { parentFile?.mkdirs() }
                    }
                    require(!target.exists()) { "Backup memiliki entri ganda." }
                    var entryBytes = 0L
                    val entryLimit = if (entry.name == DATABASE_ENTRY || isReport) MAX_BACKUP_BYTES else 64_000L
                    FileOutputStream(target).use { out ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            entryBytes += n; total += n
                            require(entryBytes <= entryLimit && total <= MAX_BACKUP_TOTAL_BYTES + 64_000L) { "File backup terlalu besar." }
                            out.write(buffer, 0, n)
                        }
                    }
                    zip.closeEntry()
                }
            }
            require(database.isFile && manifestFile.isFile) { "Backup tidak lengkap: database atau manifest tidak ditemukan." }
            val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
            require(manifest.optString("format") == "soil-intellisense-backup" && manifest.optString("application") == "Soil-IntelliSense") { "Format file bukan backup Soil-IntelliSense." }
            require(manifest.optInt("formatVersion", -1) == 1) { "Versi format backup tidak didukung." }
            require(manifest.optInt("databaseSchemaVersion", -1) in 5..6) { "Versi database backup tidak didukung." }
            require(manifest.optString("databaseSha256") == sha256(database)) { "Checksum backup tidak cocok; file mungkin rusak atau berubah." }
            validateSqlite(database)
            val savedReports = manifest.optJSONArray("savedReports") ?: JSONArray()
            for (i in 0 until savedReports.length()) {
                val item = savedReports.optJSONObject(i) ?: continue
                val entry = item.optString("entry")
                require(entry.matches(Regex("reports/[A-Za-z0-9_.-]+\\.pdf"))) { "Nama file laporan dalam manifest tidak valid." }
                val reportFile = File(dir, entry)
                require(reportFile.isFile && item.optString("sha256") == sha256(reportFile)) { "File PDF laporan pada backup tidak lengkap atau rusak." }
            }
            return database
        } catch (e: Exception) {
            database.delete(); manifestFile.delete(); File(dir, "reports").deleteRecursively()
            throw IllegalArgumentException(e.message ?: "Backup gagal divalidasi.", e)
        }
    }

    fun restoreSavedReportFiles(context: Context, candidateDatabase: File, db: SoilIntelliSenseLocalDb) {
        val manifestFile = File(candidateDatabase.parentFile, "restore-manifest.json")
        if (!manifestFile.isFile) return
        val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
        val reports = manifest.optJSONArray("savedReports") ?: JSONArray()
        val outputDir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
        outputDir.mkdirs()
        db.savedReports().forEach { db.updateSavedReportPath(it.id, "") }
        for (i in 0 until reports.length()) {
            val item = reports.optJSONObject(i) ?: continue
            val id = item.optLong("id", -1L)
            val entry = item.optString("entry")
            if (id <= 0L || !entry.matches(Regex("reports/[A-Za-z0-9_.-]+\\.pdf"))) continue
            val source = File(candidateDatabase.parentFile, entry)
            if (!source.isFile) continue
            val destination = File(outputDir, "Soil_IntelliSense_Restored_${id}_${System.currentTimeMillis()}.pdf")
            source.copyTo(destination, overwrite = true)
            db.updateSavedReportPath(id, destination.absolutePath)
        }
    }

    private fun validateSqlite(file: File) {
        val sql = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            val schemaVersion = sql.rawQuery("PRAGMA user_version", null).use { c -> if (c.moveToFirst()) c.getInt(0) else -1 }
            require(schemaVersion in 5..6) { "Versi skema database tidak cocok dengan rilis ini." }
            val integrity = sql.rawQuery("PRAGMA integrity_check", null).use { c -> if (c.moveToFirst()) c.getString(0) else "" }
            require(integrity.equals("ok", true)) { "Database rusak: pemeriksaan integritas SQLite gagal." }
            val required = mutableSetOf("farms", "readings", "calibration", "settings", "crop_profiles", "sop_groups")
            if (schemaVersion >= 6) required.add("saved_reports")
            val tables = sql.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
            require(tables.containsAll(required)) { "Struktur database tidak lengkap; pemulihan dibatalkan." }
            sql.rawQuery("SELECT COUNT(*) FROM farms", null).use { it.moveToFirst() }
            sql.rawQuery("SELECT COUNT(*) FROM readings", null).use { it.moveToFirst() }
            sql.rawQuery("SELECT COUNT(*) FROM calibration", null).use { it.moveToFirst() }
        } finally { sql.close() }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
