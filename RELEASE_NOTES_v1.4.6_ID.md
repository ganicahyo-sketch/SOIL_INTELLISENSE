# Soil-IntelliSense Android v1.4.6 — perbaikan Pantau dan navigasi

- Pantau memprioritaskan nilai hasil kalibrasi dari frame USB yang diterima dalam 5 detik terakhir.
- Jika USB masih tersambung tetapi tidak ada frame baru, nilai database lama disembunyikan agar tidak disalahartikan sebagai data sensor live.
- Jika USB terputus, Pantau kembali memakai pengukuran tersimpan terakhir dan memberi label sumber/waktu data.
- Panel Pantau menampilkan suhu tanah, kelembapan tanah, dan fertility meter secara eksplisit. Fertility tetap dipisahkan dari kelas kesuburan agronomi.
- UI Pantau mempertahankan kartu lahan aktif, ringkasan N/P/K/pH, EC, rekomendasi, dan navigasi bawah sesuai referensi.
- Drawer dibuat dapat digulir dan ditambahkan menu Pengukuran; Pengaturan dan Kalibrasi diberi label yang lebih jelas.
- Navigasi bawah ditampilkan untuk Pantau, Lahan, Ukur, Riwayat, dan Perbandingan/Grafik.
- Status live diperbarui setiap detik dan timer dihentikan saat Activity dimusnahkan.

Build APK dan pengujian koneksi pada perangkat fisik tetap memerlukan GitHub Actions dan perangkat sensor OTG sebenarnya.
