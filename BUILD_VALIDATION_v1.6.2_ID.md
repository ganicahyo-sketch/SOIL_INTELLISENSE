# Validasi Source v1.6.4

## Lulus
- Preflight source: 113 pemeriksaan dan 6 XML lulus.
- Katalog kelompok tanaman: 16 pemeriksaan lulus.
- Kalkulator jarak/populasi: 4 skenario lulus (cabai rawit, kebun buah, pola segitiga, luas nol).
- Model agronomi: 18 pemeriksaan lulus.
- Arsip laporan: 11 pemeriksaan lulus.
- Protokol USB Modbus RTU: lulus.
- Kalibrasi sensor: 10 pemeriksaan lulus.
- `PlantingMath.kt` dikompilasi sebagai unit Kotlin mandiri.

## Belum diverifikasi
- APK belum dibangun; repository tidak memiliki `gradlew`, perintah `gradle` dan Android SDK tidak tersedia.
- MainActivity/SQLite belum diuji pada perangkat Android fisik.
- Tampilan form, penyimpanan/migrasi SQLite v6→v7, dan PDF harus diuji setelah APK dibangun melalui GitHub Actions.
- Belum ada commit/push ke repository GitHub.

Hasil pemeriksaan source bukan bukti bahwa APK sudah berhasil dikompilasi atau berjalan pada perangkat.
