# Soil-IntelliSense Android v1.5.7

## Fokus rilis
Perbaikan konsistensi data, satuan, dan pemilihan pengukuran untuk laporan tanpa mengubah desain dasar atau menghapus fitur v1.5.6.

## Perubahan
- Halaman Rekomendasi Detail kini mengikuti pengukuran historis yang dipilih pada Analisis & Pupuk; jika tidak ada pilihan riwayat, menggunakan pengukuran terbaru dari lahan aktif.
- Grafik tren dan perbandingan antar-lahan menormalisasi EC ke µS/cm sebelum memplot atau membandingkan nilai. Nilai tersimpan dalam dS/m dikalikan 1.000; label grafik tetap µS/cm.
- Halaman Laporan menyediakan pemilihan pengukuran historis lintas lahan untuk PDF. Ekspor CSV tetap mencakup seluruh riwayat.
- Versi pada splash screen, drawer, Tentang Aplikasi, Gradle, README, dan workflow diselaraskan ke v1.5.7.
- versionCode 162; versionName 1.5.7.

## Batas validasi
Source checks dan pengujian offline dijalankan pada paket ini. APK perlu dibangun melalui GitHub Actions dan diuji pada perangkat Android. Komunikasi USB fisik tidak dapat dibuktikan oleh pengujian source.
