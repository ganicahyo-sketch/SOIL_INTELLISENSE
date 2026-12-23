# Kelas Kesesuaian Komoditas Berbasis Delapan Sensor — ESTATE

## Integrasi

Fitur ini menambahkan kartu baca-saja **Kelas Kesesuaian Komoditas** pada halaman Analisis dan Detail, serta bagian tersendiri pada PDF. Fitur lama (pengukuran, riwayat, database, kalibrasi, rekomendasi pupuk, dan navigasi) tidak dihapus atau diganti. Database tidak dimigrasikan.

## Parameter

1. N tersedia (dengan estimasi N-total memakai fraksi operasional 0,063 yang telah digunakan aplikasi).
2. P tersedia.
3. K tersedia.
4. EC sensor.
5. pH tanah.
6. Kelembapan tanah.
7. Suhu tanah.
8. Fertility Index meter.

## Kelas

- S1: Sangat sesuai.
- S2: Cukup sesuai.
- S3: Sesuai marginal.
- N: Tidak sesuai.

Kelas sementara memakai faktor pembatas maksimum: kelas terberat di antara parameter yang berhasil dipadankan; tidak menghitung rerata. Parameter tanpa nilai atau tanpa ambang sumber diberi status belum dapat diklasifikasikan. Kelas akhir hanya muncul bila semua delapan parameter memiliki kriteria valid.

## Batas sumber dan interpretasi

Profil awal yang didukung referensi tersedia untuk kelapa (tabel umum, bukan varietas khusus), kelapa sawit, kakao, kopi Arabika/Robusta, padi sawah irigasi, kedelai, kacang tanah, jagung, kentang, bawang merah, dan cabai merah. Tanaman/varietas lain tidak memakai profil pengganti.

Tabel yang tersedia memberi kriteria hara N/P/K, pH, dan salinitas untuk komoditas tertentu. Nilai EC probe disepadankan ke salinitas/ECe hanya sebagai asumsi operasional yang harus divalidasi, karena metode pengukuran bisa berbeda. Suhu tanah tidak disamakan dengan temperatur rata-rata udara; kelembapan tanah tidak disamakan dengan kelembapan udara. Fertility Index meter tidak diberi ambang S1–N karena belum ada batas per komoditas dan alat yang tervalidasi. Dengan demikian, untuk sebagian profil, kelas sementara hanya berasal dari parameter yang memiliki kriteria, sedangkan kelas akhir menunggu ambang sah untuk semua delapan parameter.

## Aturan pupuk

Kode ini tidak mengubah `SoilScience.recommendation`, dosis SOP, atau koreksi pupuk. Aturan pupuk yang sudah ada tetap berlaku terpisah dari kelas kesesuaian.

## Referensi dasar

- Ritung, S. dkk. (2011). *Petunjuk Teknis Evaluasi Lahan untuk Komoditas Pertanian (Edisi Revisi)*. Balai Besar Penelitian dan Pengembangan Sumberdaya Lahan Pertanian.
- Peraturan Menteri Pertanian Republik Indonesia Nomor 79/Permentan/OT.140/8/2013, Pedoman Kesesuaian Lahan pada Komoditas Tanaman Pangan.

**Penting:** keluaran ini adalah penyaringan berbasis parameter sensor yang tersedia, bukan evaluasi kesesuaian lahan lengkap sesuai semua karakteristik biofisik.
