# Soil-IntelliSense Android v1.4.7 — audit kalibrasi USB dan kelengkapan riwayat

## Alur nilai USB dan kalibrasi

- Parser menerima delapan nilai dari frame 8-in-1. Nilai mentah disimpan terpisah dalam `raw_sensor_json`.
- Setiap frame masuk melewati `SensorCalibrationMath` sebelum dipakai di Ukur, Pantau, diagnostik sensor, dan penyimpanan riwayat.
- Kalibrasi hanya diaplikasikan jika aktif, nilai mentah berada di dalam rentang domain kalibrasi, dan hasil koreksi masih berada dalam batas parameter.
- Nilai yang berada di luar rentang kalibrasi tidak diekstrapolasi secara diam-diam: nilai mentah dipertahankan dan status parameter menyebutkan alasannya.
- Field `calibration_applied` menyimpan daftar parameter yang benar-benar dikoreksi pada rekaman itu, bukan sekadar semua parameter yang memiliki konfigurasi kalibrasi.
- Riwayat, ringkasan Pantau, dan panel pengukuran menandai status kalibrasi yang diterapkan.

## Riwayat

- Kartu riwayat kini menampilkan suhu tanah (°C), kelembapan tanah (%), dan Fertility meter (indeks alat), selain N/P/K, pH dan EC.
- Detail pengukuran tersimpan pada layar Ukur menampilkan tiga parameter tersebut juga.
- Tidak ada perubahan skema database: kolom `temperature`, `moisture`, `fertility`, `raw_sensor_json`, dan `calibration_applied` telah tersedia sejak skema sebelumnya. Tidak ada rekaman lama yang dihapus.

## Versi dan validasi

- `versionName`: 1.4.7
- `versionCode`: 152
- `applicationId`: `id.ac.uns.soilintellisense` (tidak berubah)
- Uji numerik kalibrasi khusus: 8 assertion; termasuk linear dua titik, PWP–FC, buffer pH, fertility, kalibrasi nonaktif, nilai di luar domain dan hasil pH yang tidak valid.
- Uji protokol USB dan uji model agronomi tetap dijalankan oleh workflow.
- Build APK Android lengkap dan uji hardware OTG tetap harus diverifikasi melalui GitHub Actions dan perangkat nyata.

Kalibrasi EC USB dapat menggunakan salah satu unit: µS/cm secara langsung atau dS/m setelah konversi 1 dS/m = 1000 µS/cm. Jika kedua konfigurasi aktif, konfigurasi µS/cm diprioritaskan.
