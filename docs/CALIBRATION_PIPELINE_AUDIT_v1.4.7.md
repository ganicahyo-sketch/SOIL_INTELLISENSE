# Audit alur kalibrasi USB OTG — v1.4.7

Alur aktual: `SoilMeter8In1Protocol.parse` → `onSoilMeterSample` → `calibratedSample` → tampilan live (`Ukur`, `Pantau`, `Sensor`) dan `persistUsbSample` → SQLite → `Riwayat`.

Sebelumnya nilai USB memang sudah melewati fungsi kalibrasi, tetapi status `calibrated` hanya berupa boolean keseluruhan (true jika satu parameter saja dikoreksi). Karena itu, status tersebut dapat memberi kesan bahwa semua field dikoreksi. Selain itu, riwayat hanya menampilkan N/P/K, pH dan EC meskipun SQLite sudah memiliki kolom suhu, kelembapan dan fertility.

Perbaikan v1.4.7:

1. Satu `SensorCalibrationMath` dipakai untuk keputusan koreksi live USB dan helper kalibrasi SoilScience.
2. Koreksi per parameter hanya berlaku saat calibration aktif, input di dalam rentang kalibrasi, dan output dalam batas parameter.
3. Nilai mentah dipertahankan jika koreksi tidak dapat diterapkan; alasan (nonaktif/di luar rentang/hasil tidak valid) terlihat pada Pantau dan Ukur.
4. `calibration_applied` diisi dari daftar field yang benar-benar dikoreksi pada frame yang sama.
5. `raw_sensor_json` tetap menyimpan semua delapan pembacaan mentah; kolom reading utama menyimpan nilai hasil kalibrasi (jika diterapkan).
6. Riwayat mencantumkan suhu, kelembapan, dan Fertility meter. Tidak perlu migrasi database.

## Batasan interpretasi

Nilai Fertility meter adalah indeks proprietary dari alat, bukan kelas kesuburan agronomi. Kalibrasi Fertility hanya mengubah nilai indeks berdasarkan pasangan referensi yang dimasukkan; ia tidak mengubahnya menjadi status kesuburan tanah yang tervalidasi.

Kalibrasi EC USB dapat menggunakan salah satu unit: µS/cm secara langsung atau dS/m setelah konversi 1 dS/m = 1000 µS/cm. Jika kedua konfigurasi aktif, konfigurasi µS/cm diprioritaskan.
