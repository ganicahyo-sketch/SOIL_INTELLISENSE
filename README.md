## Perubahan v1.6.5 — Kelas kesesuaian komoditas dari delapan parameter sensor

Lihat `RELEASE_NOTES_v1.6.5_ID.md` dan `docs/CROP_SUITABILITY_EIGHT_SENSOR_PARAMETERS_ID.md`. Fitur ini ditambahkan ke Analisis, Detail, dan PDF tanpa mengganti rekomendasi SOP.

# Soil-IntelliSense Android v1.6.5 — Full Native Android

Aplikasi Android native berbasis Kotlin Views untuk pemantauan tanah, interpretasi kesuburan, rekomendasi pemupukan, pengelolaan lahan, dan penyimpanan data lokal.

## Perubahan v1.6.4 — Katalog sayuran, buah, dan kalkulator populasi

Lihat `RELEASE_NOTES_v1.6.4_ID.md` dan `docs/PLANTING_SPACING_AND_POPULATION_ID.md`.

## Perubahan v1.6.4 — Perluasan kelompok tanaman
- Form lahan kini memilih kelompok: Tanaman Perkebunan, Tanaman Pangan, Serealia, Umbi-umbian, dan Hortikultura.
- Ditambahkan 13 komoditas: padi sawah, kedelai, kacang tanah, jagung, sorgum, ubi kayu, ubi jalar, kentang, cabai merah, bawang merah, bawang putih, kubis, dan tomat.
- Tanaman semusim memakai input umur dalam bulan sejak tanam. Dosis pupuk dihitung sebagai g/tanaman/siklus dan kg/ha/musim, berdasarkan dosis hektaran dan populasi ideal.
- Produk pupuk ZA 21% N ditambahkan agar tabel hortikultura yang menggunakan kombinasi ZA dan Urea bisa direpresentasikan. Model unsur N sudah memasukkan kontribusi keduanya.
- Kalkulator dolomit model piringan dinonaktifkan untuk tanaman semusim. Kebutuhan kapur untuk tanaman semusim perlu dihitung berdasarkan luas perlakuan/bedengan dan uji kebutuhan kapur, bukan pendekatan piringan pohon.
- Tabel referensi lama untuk kelapa, sawit, kakao, dan kopi tetap dipertahankan. SQLite seed naik ke versi 3 dan hanya menyegarkan tabel referensi; data lahan, pengukuran, kalibrasi, pengaturan, arsip PDF tetap dipertahankan.

## Dasar agronomi dan batas penggunaan
- Padi, jagung, dan kedelai: rujukan BSIP/Kementerian Pertanian (2021), menggunakan skenario hasil/status hara yang ditulis di sumber. Untuk padi, nilai KCl awal memakai asumsi jerami tidak dikembalikan.
- Kacang tanah, sorgum, ubi kayu, ubi jalar: petunjuk teknis budidaya Balitkabi/BPTP/Balitbangtan sebagaimana dicantumkan pada profil komoditas.
- Cabai merah, bawang merah, bawang putih, kubis, kentang: rujukan Kementerian Pertanian (2021), memakai contoh tabel tanah non-Andisol dengan status P sedang dan K sedang; tabel per kabupaten, Andisol, dan status hara lain dapat berbeda.
- Tomat: titik tengah rentang pupuk dari panduan teknis BPTP Sulawesi Tengah (2008); karena rujukan lebih lama, perlu verifikasi dengan rekomendasi terbaru setempat.
- Dosis merupakan baseline teknis, bukan pengganti rekomendasi kabupaten, hasil uji tanah/daun, varietas, target hasil, musim, drainase, dan validasi agronomis. Sensor N/P/K hanya mengurangi dosis N/P/K maksimum 30%, tidak menaikkan dosis SOP.
- Dosis hektaran dikonversi ke g/tanaman/siklus menggunakan populasi ideal. Populasi aktual dapat berbeda karena jarak tanam, daya tumbuh, sistem tanam, dan pola budidaya.

## Fitur yang dipertahankan
- USB OTG Soil Meter 8-in-1 melalui CH34x serial dan Modbus RTU, diagnostik TX/RX dan CRC.
- Input manual, kalibrasi, validasi pH 0–14, dan penyimpanan riwayat.
- Profil beberapa lahan, grafik delapan parameter, perbandingan antar-lahan.
- Analisis hara, rekomendasi pupuk tunggal, simulasi substitusi NPK majemuk, dan estimasi dolomit piringan untuk tanaman tahunan/perkebunan.
- Backup/restore database termasuk arsip PDF, arsip laporan, pengingat, dan ekspor CSV.

## Cara memasang overlay ke GitHub
1. Cadangkan repository dan data aplikasi.
2. Ekstrak ZIP GitHub Overlay v1.6.5 ke root repository, izinkan file yang sama diganti.
3. Commit dan push ke branch `main`, atau jalankan workflow manual.
4. Buka tab Actions dan jalankan **Build Soil-IntelliSense Android v1.6.5**.
5. Bila workflow berhasil, unduh artifact `Soil-IntelliSense-Android-v1.6.5`.

## Pengujian source lokal
```bash
python3 tools/preflight.py
python3 tools/test_crop_groups.py
python3 tools/test_agronomy.py
python3 tools/test_report_archive.py
bash tools/test_soil_meter_protocol.sh
bash tools/test_sensor_calibration_math.sh
```

## Batas validasi
Pemeriksaan statis dan pengujian logika offline dijalankan pada source. APK belum dikompilasi dan belum diuji pada perangkat Android karena Android SDK/Gradle tidak tersedia di lingkungan kerja ini. Form interaktif, komunikasi USB OTG, tampilan PDF, backup/restore, serta perilaku di perangkat tetap perlu divalidasi melalui GitHub Actions dan uji Android nyata.

## Identitas aplikasi
- Application ID / namespace: `id.ac.uns.soilintellisense`
- Nama aplikasi: `Soil-IntelliSense`
- VersionName: `1.6.1`
- VersionCode: `166`
- Database SQLite: schema v6; reference seed v3

## Perubahan Estate 1.6.4 — koreksi dosis sensor N/P/K dan EC

N/P/K berstatus rendah tidak dikurangi. Faktor tiap unsur aktif setelah melewati ambang rendah (N 126; P 6,6; K 78,2 mg/kg). EC sensor dinormalisasi ke µS/cm, ambang 2.000; EC hanya memperkuat koreksi pada unsur yang sudah melewati ambang rendah, bukan mengurangi unsur yang masih rendah. Faktor akhir menggunakan nilai terkecil, bukan perkalian; batas pengurangan maksimum 30%. EC laboratorium tidak digunakan sebagai pengganti pembacaan sensor.
