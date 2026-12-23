# Soil-IntelliSense Android v1.6.5

## Penambahan

- Menambahkan kartu **Kelas Kesesuaian Komoditas** pada halaman Analisis dan Detail.
- Menambahkan hasil kelas kesesuaian dan rincian parameter ke laporan PDF.
- Menggunakan kelas S1 (Sangat sesuai), S2 (Cukup sesuai), S3 (Sesuai marginal), dan N (Tidak sesuai).
- Kelas sementara dihitung dari parameter yang memiliki kriteria spesifik tanaman dengan faktor pembatas maksimum, bukan nilai rata-rata.
- Parameter yang belum memiliki ambang komoditas yang dapat dipertanggungjawabkan ditampilkan sebagai belum terklasifikasi; kelas akhir tidak dipaksakan.
- Referensi komoditas dan batas metode dijelaskan di `docs/CROP_SUITABILITY_EIGHT_SENSOR_PARAMETERS_ID.md`.

## Fitur yang dipertahankan

- Tidak mengubah application ID, namespace, skema SQLite, data lahan/riwayat/kalibrasi, protokol USB, tampilan fitur lama, alur navigasi, atau fungsi rekomendasi pupuk.
- Aturan SOP dan koreksi pupuk tetap berada di `SoilScience.recommendation` dan tidak diubah oleh modul kesesuaian.

## Identitas build

- VersionName: `1.6.5`
- VersionCode: `170`
- Application ID: `id.ac.uns.soilintellisense`
