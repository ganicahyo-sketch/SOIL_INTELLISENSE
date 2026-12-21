# Validasi v1.6.0

Fokus perubahan: arsip laporan PDF otomatis, review/hapus laporan, PDF A4 multi-halaman dengan tipografi Arial-compatible 14/11 pt, serta integrasi PDF ke backup/restore.

- Database schema dinaikkan ke v6 dengan tabel `saved_reports`; migrasi tidak menghapus tabel operasional.
- File PDF baru disimpan di direktori dokumen privat aplikasi dan direferensikan oleh arsip SQLite.
- Hapus arsip menghapus file PDF dan metadata arsip saja; riwayat pengukuran tidak dihapus.
- Backup memuat PDF yang masih tersedia dan restore memperbarui path file di database.
- Backup schema v5 tetap diterima; database akan dimigrasikan oleh SQLiteOpenHelper ketika dibuka.
- Judul laporan: 14 pt; isi: 11 pt; footer: 9 pt. Font Liberation Sans metrically compatible dengan Arial dibundel beserta lisensinya.

APK belum dibangun pada lingkungan ini karena Android SDK/Gradle tidak tersedia. Validasi yang dilakukan adalah source-level dan test offline; hasil cetak fisik serta alur Android perlu diverifikasi melalui GitHub Actions dan perangkat.


## Catatan font
Android tidak menyediakan Microsoft Arial sebagai font sistem yang dijamin tersedia di semua perangkat. Untuk menjaga konsistensi lintas perangkat dan hasil cetak, PDF membundel Liberation Sans, font open-source dengan metrik kompatibel Arial. Judul 14 pt dan isi 11 pt tetap sesuai spesifikasi ukuran yang diminta.
