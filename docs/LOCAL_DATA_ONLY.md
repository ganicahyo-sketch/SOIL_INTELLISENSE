# Penyimpanan lokal — Soil-IntelliSense Native Android

Soil-IntelliSense menggunakan SQLite melalui `SQLiteOpenHelper` di ruang penyimpanan privat Android untuk profil lahan, rekaman pengukuran, titik kalibrasi, serta pengaturan. Riwayat USB menyimpan field Fertility meter dan raw HEX frame untuk diagnostik.

Aplikasi tidak memuat PWA, WebView, service worker, IndexedDB, localStorage, server lokal, atau layanan cloud. Manifest tidak meminta izin INTERNET. Pembacaan sensor langsung memakai Android USB Host dan driver serial native.

Riwayat bisa diekspor ke CSV dan laporan ke PDF. Ekspor backup harus disimpan pengguna di lokasi yang aman. Uninstall atau penghapusan data aplikasi dapat menghapus database privat.

Database privat bukan vault terenkripsi end-to-end; keamanan penyimpanan juga bergantung pada pengamanan perangkat Android.
