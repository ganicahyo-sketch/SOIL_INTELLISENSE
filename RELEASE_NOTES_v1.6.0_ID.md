# Soil-IntelliSense Android v1.6.0

## Arsip laporan otomatis
- PDF yang berhasil dibuat otomatis disimpan sebagai arsip lokal dan dicatat dalam tabel `saved_reports`.
- Arsip menampilkan nama laporan, lahan, komoditas, tanggal pengukuran, dan tanggal pembuatan.
- Tindakan Buka/Review membuka PDF melalui aplikasi pembaca PDF Android.
- Tindakan Hapus meminta konfirmasi, lalu menghapus PDF dan metadata arsip. Riwayat pengukuran tetap aman.

## Tata letak PDF untuk cetak
- Kertas A4 portrait, multi-halaman dengan header/footer dan nomor halaman.
- Judul utama 14 pt; isi 11 pt; label bagian tebal 11 pt; metadata footer 9 pt.
- Font Liberation Sans regular/bold dibundel, metrik kompatibel dengan Arial untuk hasil cetak konsisten.
- Isi disusun berurutan: identitas lahan/pengukuran, hasil dan interpretasi delapan parameter, rekomendasi pupuk, metode/jadwal/dolomit, catatan, dan batas interpretasi.
- Teks panjang dibungkus dan halaman baru dibuat otomatis agar tidak terpotong di bagian bawah halaman.

## Backup dan pemulihan
- Backup mencakup database SQLite dan seluruh PDF laporan yang file-nya tersedia.
- Manifest mencatat ID laporan dan lokasi entri arsip; saat restore PDF disalin ke direktori dokumen privat baru dan path di SQLite diperbarui.
- Backup schema v5 masih diterima; saat database lama dibuka, migrasi aditif ke schema v6 menambahkan arsip laporan kosong.

## Identitas rilis
- VersionName: 1.6.0
- VersionCode: 165
- SQLite schema: v6

## Kredit pembuat
- Menambahkan identitas pembuat **Gani Cahyo_UNS@2026** pada menu Tentang Aplikasi.
- Identitas pembuat juga ditampilkan pada bagian awal setiap laporan PDF.
- Perubahan ini tidak mengubah Application ID, versionName, versionCode, database, maupun fitur Estate.
