# Audit Perbandingan Antar-Lahan v1.5.5

## Perilaku yang diperbaiki
Sebelumnya tombol `Perbandingan` pada `renderCompare()` menjalankan `navigate(Screen.HISTORY)`. Akibatnya pengguna dialihkan ke riwayat satu lahan, bukan perbandingan beberapa lahan.

## Perilaku baru
- `Screen.COMPARE` tetap menjadi halaman Grafik & Perbandingan.
- Grafik tren menggunakan hingga 40 rekaman pada lahan aktif.
- Pemilih lahan menggunakan daftar seluruh `db.farms()` dalam database lokal yang sama.
- Pemilihan menggunakan multi-choice; minimal dua lahan diwajibkan.
- Setiap lahan dibandingkan memakai `db.latestReading(farm.id)`.
- Delapan parameter disajikan per parameter dengan nilai terbaru setiap lahan dan waktu pengukurannya.
- Riwayat tetap tersedia sebagai aksi terpisah `Lihat Riwayat Pengukuran`.

## Kepemilikan data
SQLite saat ini bersifat local-only tanpa tabel user/owner. Maka cakupan pemilik yang dapat dibandingkan adalah semua lahan yang tersimpan dalam database lokal aplikasi pada perangkat tersebut. Belum ada pemisahan akun atau sinkronisasi antarperangkat.

## Migrasi
Tidak ada perubahan schema database atau migrasi; fitur memakai tabel `farms` dan `readings` yang sudah ada.
