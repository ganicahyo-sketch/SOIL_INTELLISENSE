# Soil-IntelliSense Android v1.5.5

Version code: 160  
Version name: 1.5.5

## Perbaikan
- Memisahkan grafik tren satu lahan dari fitur perbandingan antar-lahan.
- Tombol perbandingan tidak lagi membuka Riwayat Pengukuran.
- Pengguna dapat memilih minimal dua lahan pada satu database/pemilik lokal.
- Perbandingan menggunakan pengukuran tersimpan terbaru dari setiap lahan terpilih.
- Delapan parameter dibandingkan berdampingan: kelembapan, suhu tanah, EC, pH, N-tersedia, P, K, dan indeks kesuburan meter.
- Grafik tren tetap menampilkan delapan parameter pada lahan aktif.
- Tidak ada perubahan skema SQLite; seluruh data lama tetap dipertahankan.

## Catatan data
Aplikasi saat ini menggunakan database SQLite lokal pada satu perangkat dan belum memiliki sistem akun/cloud multi-pemilik. Karena itu, semua profil lahan dalam database lokal dianggap berada di bawah pemilik/pengguna aplikasi yang sama.
