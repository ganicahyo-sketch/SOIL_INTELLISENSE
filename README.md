# Soil-IntelliSense Android v1.6.0 — Full Native Android

Aplikasi Android native berbasis Kotlin Views untuk pemantauan tanah, interpretasi kesuburan, rekomendasi pemupukan, pengelolaan lahan, dan penyimpanan data lokal.

## Perubahan v1.6.0 — Arsip dan tata letak laporan
- Setiap PDF yang berhasil dibuat otomatis didaftarkan pada arsip laporan lokal.
- Pengguna dapat membuka kembali laporan untuk review atau menghapus file PDF beserta catatan arsipnya. Penghapusan laporan tidak menghapus data pengukuran asli.
- PDF menggunakan tata letak A4 multip halaman dengan header/footer, nomor halaman, identitas lahan, hasil pengukuran, interpretasi, rekomendasi pupuk, jadwal, dolomit, dan catatan batas interpretasi.
- Judul PDF 14 pt dan isi 11 pt. Font Liberation Sans dibundel sebagai font metrically compatible dengan Arial; font ini memiliki lisensi terbuka dan bukan file Microsoft Arial.
- Backup database kini turut mengarsipkan PDF laporan dan mengembalikan lokasi file setelah pemulihan.
- SQLite naik dari schema v5 ke v6 melalui migrasi aditif: tabel `saved_reports` ditambahkan tanpa menghapus lahan, riwayat, kalibrasi, pengaturan, atau data referensi.

## Fitur yang dipertahankan
- USB OTG Soil Meter 8-in-1 melalui CH34x serial dan Modbus RTU, termasuk diagnostik TX/RX dan CRC.
- Input manual, kalibrasi, validasi pH 0–14, dan penyimpanan riwayat.
- Profil beberapa lahan, grafik delapan parameter, perbandingan antar-lahan.
- Analisis hara, rekomendasi pupuk tunggal, simulasi substitusi NPK majemuk, dan estimasi dolomit area piringan.
- Backup/restore database, pengingat kegiatan kebun, ekspor CSV.

## Build melalui GitHub
1. Cadangkan repository dan data aplikasi.
2. Ekstrak ZIP GitHub Overlay v1.6.0 ke root repository, izinkan file yang sama diganti.
3. Commit dan push ke branch `main`, atau jalankan workflow manual.
4. Buka tab Actions dan jalankan/tunggu **Build Soil-IntelliSense Android v1.6.0**.
5. Jika berhasil, unduh artifact `Soil-IntelliSense-Android-v1.6.0`.

## Pengujian source lokal
```bash
python3 tools/preflight.py
python3 tools/test_agronomy.py
bash tools/test_soil_meter_protocol.sh
bash tools/test_sensor_calibration_math.sh
```

## Batas validasi
Source dan pengujian offline dijalankan di lingkungan ini. APK belum dikompilasi karena Android SDK/Gradle tidak tersedia; cetak PDF, review pada aplikasi pembaca PDF, backup/restore lintas perangkat, dan penghapusan arsip perlu diuji pada perangkat Android.

## Identitas aplikasi
- Application ID / namespace: `id.ac.uns.soilintellisense`
- Nama aplikasi: `Soil-IntelliSense`
- VersionName: `1.6.0`
- VersionCode: `165`
- Database SQLite: schema v6


## Pembuat
- **Gani Cahyo_UNS@2026**
- Kredit ditampilkan di menu Tentang Aplikasi dan pada identitas laporan PDF.
