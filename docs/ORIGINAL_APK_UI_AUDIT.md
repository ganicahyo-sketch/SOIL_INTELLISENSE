# Audit port UI Android — Soil-IntelliSense

Port native mengikuti susunan tampilan pada referensi UI yang diberikan: splash screen dengan identitas pertanian, beranda kartu lahan dan parameter tanah, navigasi bawah lima item, halaman analisis dan rekomendasi, grafik/perbandingan, sensor dan konektivitas, riwayat, serta drawer.

Semua halaman diimplementasikan di `MainActivity.kt` menggunakan Kotlin Android Views. Navigasi dilakukan melalui enum `Screen` dan fungsi `navigate()`. Tidak ada WebView, URL PWA, `FullAppActivity`, atau frontend JavaScript di runtime Android.

## Struktur layar native

- `HOME`: ringkasan lahan aktif, parameter N/P/K/pH/EC, dan rekomendasi utama.
- `FARMS`: daftar/profil lahan dan komoditas.
- `MEASURE`: pembacaan USB dan input pengukuran manual.
- `ANALYSIS` dan `DETAIL`: interpretasi tanah serta rekomendasi pupuk/dolomit.
- `COMPARE`: grafik/perbandingan pengukuran.
- `SENSOR`: status USB, nilai sensor, raw frame/diagnostik.
- `HISTORY`: daftar riwayat pengukuran.
- `REPORT`: ringkasan dan ekspor PDF/CSV.
- `SETTINGS`: kalibrasi dua titik, validasi pH, dan pengelolaan data lokal.

Gaya warna hijau pertanian, kartu putih/hijau, ikon daun, toolbar, bottom navigation, serta drawer mengikuti hierarki referensi. Layout disusun secara native dan responsif; hasilnya mengikuti komposisi desain, bukan jaminan kesamaan pixel-per-pixel pada semua ukuran layar.
