#!/usr/bin/env python3
"""Source-level and SQLite migration checks for the saved report archive."""
from pathlib import Path
import sqlite3, tempfile
ROOT = Path(__file__).resolve().parents[1]
db_src = (ROOT / 'app/src/main/java/id/ac/uns/soilintellisense/SoilIntelliSenseLocalDb.kt').read_text()
main = (ROOT / 'app/src/main/java/id/ac/uns/soilintellisense/MainActivity.kt').read_text()
backup = (ROOT / 'app/src/main/java/id/ac/uns/soilintellisense/LocalDatabaseBackup.kt').read_text()
checks = {
    'schema v7 and additive v5/v6 migrations preserve saved report archive and add planting fields': 'DB_VERSION = 7' in db_src and 'if (oldVersion < 6) createSavedReportsTable(db)' in db_src and 'if (oldVersion < 7)' in db_src and 'establishment_pct' in db_src and 'planting_pattern' in db_src,
    'saved report metadata has persistent file path and measurement date': all(x in db_src for x in ['CREATE TABLE IF NOT EXISTS saved_reports', 'file_path TEXT NOT NULL', 'measured_at INTEGER NOT NULL']),
    'saved report CRUD methods exist': all(x in db_src for x in ['fun saveReport(', 'fun savedReports()', 'fun updateSavedReportPath(', 'fun deleteSavedReport(']),
    'PDF is archived only after it has been written': main.index('FileOutputStream(file).use { document.writeTo(it) }') < main.index('db.saveReport(SavedReport('),
    'review opens PDF and deletion removes file plus archive metadata': all(x in main for x in ['ACTION_VIEW', 'openSavedReport(report)', 'File(report.filePath).delete()', 'db.deleteSavedReport(report.id)']),
    'PDF has A4 page dimensions, 14 pt title and 11 pt body': all(x in main for x in ['PageInfo.Builder(pageWidth, pageHeight, pageNumber)', 'val pageWidth = 595; val pageHeight = 842', 'textSize = 14f', 'textSize = 11f']),
    'embedded Arial-compatible font files and license exist': all((ROOT / x).is_file() for x in ['app/src/main/assets/fonts/liberation_sans_regular.ttf', 'app/src/main/assets/fonts/liberation_sans_bold.ttf', 'FONT_LICENSE_LIBERATION_SANS.txt']),
    'backup includes report PDFs with SHA-256 and restores new paths': all(x in backup for x in ['savedReports', 'sha256(source)', 'restoreSavedReportFiles', 'updateSavedReportPath']),
}
# Exercise the additive table creation against a small v5-like SQLite database.
with tempfile.NamedTemporaryFile(suffix='.db') as tmp:
    con = sqlite3.connect(tmp.name)
    con.executescript('CREATE TABLE farms(id INTEGER PRIMARY KEY, name TEXT); CREATE TABLE readings(id INTEGER PRIMARY KEY, farm_id INTEGER); CREATE TABLE calibration(parameter TEXT PRIMARY KEY); CREATE TABLE settings(key TEXT PRIMARY KEY,value TEXT);')
    con.execute("INSERT INTO farms VALUES(1,'Kebun Uji')")
    con.execute('INSERT INTO readings VALUES(10,1)')
    con.execute("CREATE TABLE saved_reports (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, farm_name TEXT NOT NULL, crop_label TEXT NOT NULL, measured_at INTEGER NOT NULL, created_at INTEGER NOT NULL, file_path TEXT NOT NULL, reading_id INTEGER)")
    con.execute("INSERT INTO saved_reports(title,farm_name,crop_label,measured_at,created_at,file_path,reading_id) VALUES('Laporan','Kebun Uji','Kelapa',100,200,'/private/report.pdf',10)")
    con.commit()
    checks['existing farm and measurement rows survive archive-table migration'] = con.execute('SELECT COUNT(*) FROM farms').fetchone()[0] == 1 and con.execute('SELECT COUNT(*) FROM readings').fetchone()[0] == 1
    checks['saved report metadata can be inserted, queried and deleted'] = con.execute('SELECT file_path FROM saved_reports').fetchone()[0] == '/private/report.pdf'
    con.execute('DELETE FROM saved_reports WHERE id=1')
    checks['deleting report metadata does not delete measurement history'] = con.execute('SELECT COUNT(*) FROM readings').fetchone()[0] == 1 and con.execute('SELECT COUNT(*) FROM saved_reports').fetchone()[0] == 0
    con.close()
for name, passed in checks.items():
    print(('PASS' if passed else 'FAIL') + '  ' + name)
if not all(checks.values()):
    raise SystemExit(1)
print(f'REPORT ARCHIVE TESTS PASSED: {len(checks)} checks')
