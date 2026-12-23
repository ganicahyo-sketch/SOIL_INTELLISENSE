from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
AUTHOR = "Gani Cahyo_UNS@2026"
main = (ROOT / "app/src/main/java/id/ac/uns/soilintellisense/MainActivity.kt").read_text(encoding="utf-8")
about_start = main.index("private fun renderAbout(")
about_end = main.index("private fun renderHelp(", about_start)
about = main[about_start:about_end]
pdf_start = main.index("private fun saveReportPdf(")
pdf_end = main.find("private fun ", pdf_start + 20)
pdf = main[pdf_start:pdf_end if pdf_end >= 0 else None]
assert f"Pembuat: {AUTHOR}" in about, "Pembuat belum tampil pada Tentang Aplikasi"
assert f"Dibuat oleh: {AUTHOR}" in pdf, "Pembuat belum dicantumkan pada PDF"
assert AUTHOR in (ROOT / "AUTHOR_CREDIT.md").read_text(encoding="utf-8")
assert AUTHOR in (ROOT / "README.md").read_text(encoding="utf-8")
print("PASS  nama pembuat tampil pada Tentang Aplikasi")
print("PASS  nama pembuat tampil pada laporan PDF")
print("PASS  identitas pembuat tercantum di dokumentasi")
print("AUTHOR CREDIT TEST PASSED: 3 checks")
