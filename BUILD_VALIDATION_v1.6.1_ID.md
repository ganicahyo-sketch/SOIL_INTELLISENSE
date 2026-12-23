# Validasi Source v1.6.1

Hasil pemeriksaan source pada rilis ini:

- Preflight: 111 pemeriksaan dan 6 berkas XML lulus.
- Uji kelompok komoditas: 13 pemeriksaan lulus.
- Uji agronomi: 18 pemeriksaan numerik/source lulus.
- Uji arsip laporan: 11 pemeriksaan lulus.
- Uji protokol USB Modbus RTU: lulus.
- Uji matematika kalibrasi: 10 assertion lulus.
- Kompilasi parsial Kotlin untuk `CropReferenceSeed.kt` dan `SoilScience.kt` dengan stub Android/domain: lulus, peringatan saja.

APK belum dikompilasi dan belum diuji pada perangkat di lingkungan ini karena Gradle/Gradle Wrapper serta Android SDK tidak tersedia. Jalankan workflow GitHub Actions untuk membangun APK, kemudian uji form komoditas, rekomendasi dosis, cetak PDF, backup/restore, dan USB OTG pada perangkat Android. Pemeriksaan source/parsial bukan pengganti uji build dan uji lapangan.
