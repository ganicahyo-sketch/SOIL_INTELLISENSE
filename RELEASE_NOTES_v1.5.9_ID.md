# Soil-IntelliSense Android v1.5.9

## Perlindungan data lokal
- Backup database SQLite lengkap dalam arsip ZIP dengan manifest versi dan SHA-256.
- Pemulihan hanya setelah format, checksum, integrity_check SQLite, dan tabel inti tervalidasi.
- File kandidat divalidasi sebelum mengganti database aktif; salinan rollback digunakan jika pembukaan database hasil restore gagal.
- Backup meliputi profil lahan, pengukuran, kalibrasi, pengaturan lokal, dan tabel referensi agronomi.

## Pengingat
- Satu pengingat aktif untuk jadwal pemupukan/kegiatan kebun; tanggal dan jam dipilih pengguna.
- Tombol pada Detail Rekomendasi dapat mengisi otomatis keterangan pengingat dari jadwal SOP lahan terpilih.
- Menggunakan AlarmManager setAndAllowWhileIdle; waktu dapat bergeser mengikuti kebijakan hemat baterai Android.
- Pengingat tersimpan di SQLite dan dijadwalkan ulang setelah reboot.
- Notifikasi Android 13+ meminta izin POST_NOTIFICATIONS.

## Kompatibilitas
- versionName 1.5.9, versionCode 164.
- SQLite schema tetap v5; tidak ada migrasi tabel.
- Semua fitur dan navigasi sebelumnya dipertahankan.
