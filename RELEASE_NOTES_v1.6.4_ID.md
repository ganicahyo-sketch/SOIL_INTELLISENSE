# Soil-IntelliSense Android v1.6.4

## Penambahan katalog tanaman
- Kategori kini dipisahkan menjadi Tanaman Perkebunan, Tanaman Pangan, Serealia, Umbi-umbian, Sayuran, dan Tanaman Buah.
- Sayuran tambahan: cabai rawit, terung, mentimun, kacang panjang, bayam, kangkung, selada, sawi/pakcoy, kembang kol, brokoli, wortel, seledri, bawang daun, pare, labu kuning, paprika, buncis, lobak, dan labu siam; komoditas sayuran v1.6.1 tetap ada.
- Tanaman buah: alpukat, durian, mangga, jeruk siam/keprok, jambu biji, jambu air, pepaya, pisang, nanas, rambutan, manggis, nangka/cempedak, salak, anggur, apel, lengkeng, lemon, belimbing, sirsak, duku/langsat, sawo, sukun, melinjo, petai, jengkol, jeruk pamelo, jeruk keprok, jeruk manis, buah naga, markisa, serta buah semusim melon, semangka, dan blewah.
- Jarak tanam dan populasi awal mengacu pada Pedoman Statistik Pertanian Hortikultura Kementan 2021 dan Angka Tetap Hortikultura; nilai berupa baseline yang bisa disesuaikan.

## Kalkulator populasi dan kebutuhan bibit
- Input pola persegi/persegi panjang atau segitiga/hexagonal, serta jarak antarbaris dan jarak dalam baris dalam meter.
- Pola segitiga menghitung luas efektif per titik tanam dengan faktor √3/2; profil kelapa dan sawit otomatis memakai pola segitiga.
- Input luas efektif tertanami untuk mengurangi jalan, parit, batas, bangunan, dan area tidak tertanami.
- Input persentase tanaman hidup dan cadangan benih/bibit.
- Menampilkan luas efektif, titik tanam, perkiraan tanaman hidup, kebutuhan bibit plus cadangan, dan kepadatan teoritis.
- Ringkasan perhitungan ditambahkan ke PDF laporan.
- Pengaturan jarak dan persentase tersimpan pada profil lahan.

## Migrasi dan batasan
- VersionName 1.6.4, versionCode 169, SQLite schema v7, reference seed v4.
- Migrasi menambah kolom geometri tanam secara aditif; data lahan, pengukuran, kalibrasi, arsip laporan dan PDF tidak dihapus.
- Profil baru yang hanya menyediakan jarak/populasi tidak otomatis memperoleh dosis pupuk. Rekomendasi pupuk harus memakai SOP spesifik varietas/umur, target hasil, dan analisis tanah; aplikasi menampilkan keterangan SOP belum tersedia.
- Untuk pisang, nanas, dan salak, populasi adalah rumpun/ha. Buah naga, anggur, melon dan semangka memerlukan konfigurasi tiang/para-para/bedengan yang dapat mengubah jumlah titik tanam.
- Belum dikompilasi menjadi APK di lingkungan ini; jalankan GitHub Actions untuk build Android.


## Perubahan EC v1.6.4 — ambang penguat koreksi pupuk

- Ambang minimum EC sensor untuk memperkuat koreksi N/P/K ditetapkan **2.000 µS/cm (2,0 dS/m)**. Pada nilai tepat 2.000, faktor EC = 1; penguatan hanya aktif jika nilai EC sensor lebih besar dari 2.000.
- Klasifikasi EC lima tingkat tetap terpisah dan tidak diubah.
- N/P/K yang masih rendah tetap mendapat dosis SOP penuh; EC tidak boleh memotong unsur yang belum memenuhi syarat koreksi.
- Faktor akhir menggunakan nilai terkecil, bukan perkalian; batas pengurangan tetap 30%.
- Instalasi yang sudah memiliki database lokal memperoleh pembaruan satu baris parameter EC secara terarah tanpa menghapus lahan, pengukuran, kalibrasi, atau data operasional lainnya.
