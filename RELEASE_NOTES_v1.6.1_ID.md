# Soil-IntelliSense Android v1.6.1

## Tambahan
- Seleksi komoditas dikelompokkan menjadi Tanaman Perkebunan, Tanaman Pangan, Serealia, Umbi-umbian, dan Hortikultura.
- Penambahan 13 komoditas pangan/semusim beserta profil, populasi ideal, dosis pupuk dasar, metode, dan jadwal aplikasi.
- Umur semusim dicatat dalam bulan. Rekomendasi tersaji dalam g/tanaman/siklus, kg/ha/musim, dan total kebutuhan lahan.
- ZA 21% N dimasukkan ke master pupuk dan model neraca hara N; pupuk tunggal tetap menjadi basis rekomendasi, substitusi NPK tetap berupa simulasi.
- Pengapuran piringan pohon tidak dipakai untuk tanaman semusim.
- Seed referensi v3 merefresh tabel referensi tanpa menghapus data operasional.

## Validitas rujukan
Dosis tanaman pangan/serealia/umbi/hortikultura merupakan baseline menurut sumber yang dicantumkan pada setiap profil. Contoh tabel hortikultura menggunakan tanah non-Andisol dan status P/K sedang; nilai per kabupaten, status hara, dan tanah Andisol berbeda. Nilai populasi adalah asumsi ideal untuk konversi, bukan klaim populasi aktual. Validasi dengan rekomendasi kabupaten dan analisis tanah/daun sebelum aplikasi skala komersial.

## Teknis
- VersionName 1.6.1, VersionCode 166.
- Database schema tetap v6; reference seed dinaikkan ke versi 3.
- Tidak ada penghapusan tabel operasional atau data lahan/pengukuran/kalibrasi/arsip laporan.
- APK belum dibangun/diuji di perangkat pada lingkungan ini.
