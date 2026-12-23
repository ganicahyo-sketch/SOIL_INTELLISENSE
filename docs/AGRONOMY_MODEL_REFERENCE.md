# Soil-IntelliSense v1.4.4 — Database referensi dan model agronomi native

Seluruh tabel referensi berikut disimpan pada SQLite native melalui `CropReferenceSeed.kt`. Perhitungan berjalan di `SoilScience.kt`. Tidak ada browser, WebView, JavaScript runtime, atau PWA dalam aplikasi Android.

## 1. Cakupan komoditas, populasi dan status rujukan

| Kode | Komoditas | Populasi acuan (pohon/ha) | Status dosis |
|---|---|---:|---|
| coconut_dalam | Kelapa Dalam | 143 | Ditjenbun 2014 / Permentan 130/2013 Tabel 8 |
| coconut_hybrid | Kelapa Hibrida | 180 | Tabel umum kelapa; bukan dosis varietas-spesifik |
| coconut_genjah | Kelapa Genjah | 180 | Tabel umum kelapa; bukan dosis varietas-spesifik |
| oilpalm | Kelapa Sawit | 143 | TBM Permentan 18/2016; TM menurut tipe tanah dan umur |
| cocoa | Kakao | 1.100 | Acuan tentatif Puslitkoka / Permentan 48/2014 |
| coffee_arabica | Kopi Arabika | 2.000 | Tabel umum Puslitkoka 2013 |
| coffee_robusta | Kopi Robusta | 1.667 | Tabel umum Puslitkoka 2013 |
| coffee_liberica | Kopi Liberika | 1.111 | Proksi tabel umum kopi; bukan SOP spesies-spesifik |
| coffee_excelsa | Kopi Ekselsa | 1.111 | Proksi tabel umum kopi; bukan SOP spesies-spesifik |

Populasi adalah nilai awal pola monokultur/spacing rujukan, bukan hasil hitung pohon aktual. Pengguna dapat mengubah populasi di profil lahan. Kelapa hibrida/genjah, kopi Liberika/Ekselsa, dan kakao diberi keterangan keterbatasan rujukan yang tidak boleh disamarkan sebagai SOP teruji.

## 2. Dosis pupuk produk SOP (g/pohon/tahun)

### Kelapa Dalam; kelapa hibrida/genjah mengikuti tabel umum ini sebagai proksi

| Umur | Urea | SP-36 | KCl | Kieserite | Borax |
|---|---:|---:|---:|---:|---:|
| Tahun 1 | 250 | 175 | 350 | 50 | – |
| Tahun 2 | 500 | 350 | 700 | 100 | 10 |
| Tahun 3 | 750 | 525 | 1.100 | 150 | 20 |
| Tahun 4+ | 1.000 | 750 | 1.500 | 200 | 30 |

Rujukan: Ditjenbun, *Pedoman Budidaya Kelapa yang Baik* (2014), Permentan 130/2013 Tabel 8. Jadwal dua kali: awal musim penghujan dan akhir musim hujan. Aplikasi pada piringan sesuai umur/radius tajuk, tidak ditumpuk di pangkal batang.

### Kakao — data tentatif

| Umur | Urea | SP-36 | KCl | Kieserite |
|---|---:|---:|---:|---:|
| Tahun 1 | 25 | 25 | 20 | 20 |
| Tahun 2 | 45 | 45 | 35 | 40 |
| Tahun 3 | 90 | 90 | 70 | 60 |
| Tahun 4 | 180 | 180 | 135 | 75 |
| >4 tahun | 220 | 180 | 170 | 120 |

Rujukan: Puslitkoka 2015 / Permentan 48/2014. Dosis tentatif; penaung, hujan, kondisi tanah dan target produksi perlu diverifikasi. Aplikasi dua kali pada alur melingkar di bawah proyeksi tajuk, lalu ditutup tanah.

### Kopi

| Umur | Urea | SP-36 | KCl |
|---|---:|---:|---:|
| Tahun 1 | 40 | 50 | 30 |
| Tahun 2 | 100 | 80 | 80 |
| Tahun 3 | 150 | 100 | 100 |
| Tahun 4 | 200 | 100 | 140 |
| Tahun 5–10 | 300 | 160 | 200 |
| >10 tahun | 400 | 200 | 250 |

Rujukan: baseline tabel Puslitkoka 2013, total tahunan dari dua aplikasi (awal dan akhir musim hujan). Digunakan langsung sebagai acuan umum Arabika/Robusta; Liberika/Ekselsa ditandai proksi dan wajib disesuaikan analisis tanah/daun serta rekomendasi daerah.

### Kelapa sawit — TBM berdasarkan bulan setelah tanam

| Tahap | Bulan | Urea | TSP | MOP | Dolomit | Borax | CuSO₄ |
|---|---:|---:|---:|---:|---:|---:|---:|
| TBM 1 | 1 | 150 | – | – | – | – | – |
| TBM 1 | 3 | 250 | 350 | 150 | 250 | – | – |
| TBM 1 | 5 | 250 | – | 250 | 250 | – | – |
| TBM 1 | 8 | 500 | 500 | 350 | 500 | 25 | 25 |
| TBM 1 | 12 | 500 | – | 500 | 500 | – | – |
| TBM 2 | 16 | 750 | 750 | 750 | 750 | 25 | 25 |
| TBM 2 | 20 | 750 | – | 750 | 750 | – | – |
| TBM 2 | 24 | 1.000 | 1.000 | 750 | 1.000 | 50 | – |
| TBM 3 | 28 | 1.000 | 1.000 | 750 | 1.000 | 75 | 75 |
| TBM 3 | 32 | 1.000 | – | 1.250 | 1.250 | – | – |
| TBM 3 | 36 | 1.250 | 1.000 | 1.000 | 1.250 | 75 | – |

Rujukan: Permentan 18 Tahun 2016. Ini disajikan sebagai kejadian bulan tertentu, bukan dosis annual yang diratakan. SOP dolomit TBM adalah komponen terpisah; jangan dijumlahkan otomatis dengan estimasi kebutuhan kapur pH.

### Kelapa sawit — TM (g/pohon/tahun)

| Tipe tanah | Umur | Urea | SP-36 | MOP | Kieserite |
|---|---|---:|---:|---:|---:|
| Mineral | 3–8 th | 2.000 | 1.500 | 1.500 | 1.000 |
| Mineral | 9–13 th | 2.750 | 2.250 | 2.250 | 1.500 |
| Mineral | 14–20 th | 2.500 | 2.000 | 2.000 | 1.500 |
| Mineral | 21–25 th | 1.750 | 1.250 | 1.250 | 1.000 |
| Gambut | 3–8 th | 2.000 | 1.750 | 1.500 | 1.500 |
| Gambut | 9–13 th | 2.500 | 2.750 | 2.250 | 2.000 |
| Gambut | 14–20 th | 1.500 | 2.250 | 2.000 | 2.000 |
| Gambut | 21–25 th | 1.500 | 1.500 | 1.250 | 1.500 |

TM hanya tersedia dalam rentang 3–25 tahun dan fase menghasilkan/panen. Aplikasi tidak mengekstrapolasi di luar rentang tersebut.

## 3. Klasifikasi hara dan rentang operasional

| Parameter / metode | Sangat rendah | Rendah | Sedang | Tinggi | Sangat tinggi |
|---|---:|---:|---:|---:|---:|
| N-total estimasi (%) | <0,1 | 0,1–0,2 | >0,2–0,5 | >0,5–0,75 | >0,75 |
| P sensor / Bray I (mg/kg P) | ≤4,4 | ≤6,6 | ≤11 | ≤15,3 | >15,3 |
| P Bray II (mg/kg P) | ≤10 | ≤15 | ≤25 | ≤35 | >35 |
| P Olsen (mg/kg P) | ≤4,4 | ≤10,9 | ≤19,6 | ≤26,2 | >26,2 |
| K sensor (mg/kg K) | ≤39,1 | ≤78,2 | ≤195,5 | ≤391 | >391 |
| K-dd NH₄OAc (cmol(+)/kg) | ≤0,1 | ≤0,2 | ≤0,5 | ≤1,0 | >1,0 |
| K HCl 25% (mg/100 g K₂O) | ≤10 | ≤20 | ≤40 | ≤60 | >60 |
| EC sensor (µS/cm) | <500 | 500–<800 | 800–2.000 | >2.000–4.000 | >4.000 |

pH menggunakan enam label: sangat masam (≤4,5), masam (≤5,5), agak masam (≤6,5), netral (≤7,5), agak alkalis (≤8,5), alkalis (>8,5). Semua input dan hasil kalibrasi pH dibatasi 0–14.

EC diberi label tambahan: sangat rendah/rendah = kurang subur; sedang = subur; tinggi/sangat tinggi = sangat subur sesuai asumsi operasional proyek bahwa ion hara dominan. EC mengukur konduktivitas total ion, tidak mengidentifikasi unsur dan dapat dipengaruhi ion nonhara/salinitas. Dalam model operasional aplikasi, EC hanya menjadi penguat koreksi ketika unsur N/P/K terkait sudah melewati ambang rendah; EC tidak boleh memotong unsur yang masih rendah.

N dari meter diperlakukan sebagai N-tersedia. Estimasi kerja: `N-total (mg/kg) = N-tersedia / 0,063`; `N-total (%) = N-total (mg/kg) / 10.000`. Fraksi 6,3% adalah asumsi kerja, bukan faktor universal.

Kelas sensor P/K adalah indikatif dan bukan hasil ekstraksi laboratorium. Metode analisis (sensor, Bray I/II, Olsen; sensor, NH₄OAc, HCl 25%) disimpan pada setiap record supaya rentang metode tidak tercampur.

## 4. Koreksi dosis pupuk dan simulasi NPK

Produk dasar dikonversi ke unsur hara:
- Urea 46% N → `N = dosis urea × 0,46`.
- SP-36 36% P₂O₅; TSP 46% P₂O₅; RP 28% P₂O₅.
- KCl/MOP 60% K₂O.

Ambang kerja sensor: N tersedia 126 mg/kg, P 6,6 mg/kg, K 78,2 mg/kg, dan EC 2.000 µS/cm (EC lebih dulu dinormalisasi dari dS/m bila perlu). Untuk masing-masing unsur N/P/K, jika sumber sensor dan `nilai > ambang`, faktor dasar `f_i = max(0,70, min(1,0, ambang_i/nilai_i))`; jika masih rendah/tidak melewati ambang atau berasal dari laboratorium, `f_i = 1`. Faktor EC memakai rumus yang sama. EC hanya memperkuat koreksi yang sudah dipicu oleh unsur terkait: `f_i,akhir = min(f_i, f_EC)` bila `f_i < 1` dan EC sensor juga di atas ambang; jika unsur masih rendah, faktor unsur tetap 1 meskipun EC tinggi. Faktor tidak dikalikan/ditumpuk. Dosis produk pembawa N/P/K dikalikan faktor unsur akhir; Kieserite, Borax, CuSO₄, dan dolomit tidak dikoreksi. Pengurangan maksimum 30%; dosis tidak pernah otomatis dinaikkan. EC tinggi dapat mencerminkan salinitas/ion nonhara dan harus ditandai untuk pemeriksaan lanjutan.

Ini model screening relatif konservatif, bukan STCR atau kurva respons lokal tervalidasi. Kalibrasi sensor terhadap laboratorium dan uji respons lapangan perlu dilakukan untuk komoditas/tanah/lokasi/musim sasaran.

Simulasi NPK majemuk (grade yang bisa dipilih: 15-15-15, 16-16-16, 12-12-17, 13-6-27, 15-10-12):
- `NPK = min(N target / fraksi N, P₂O₅ target / fraksi P₂O₅, K₂O target / fraksi K₂O)`.
- Sisa N dipenuhi Urea (`sisa N/0,46`), P₂O₅ dengan SP-36 (`sisa P₂O₅/0,36`), K₂O dengan KCl (`sisa K₂O/0,60`).
- Simulasi NPK bukan pengganti rekomendasi utama produk SOP; produk SOP tetap menjadi dasar laporan.

## 5. Dolomit pada piringan saja

Target pH 6,5; lapisan topsoil 0–30 cm; default buffer capacity 1,0 cmolc/kg/pH (asumsi kerja, bukan standar universal), BD 1,2 g/cm³, CCE 100% (sertifikat produk harus diutamakan). Radius piringan otomatis menurut komoditas dan umur: kelapa <1 th 0,5 m; 1–2 th 1 m; >2–3 th 1,5 m; >3 th 2 m. Sawit <0,5 th 0,5 m; 0,5–<2 th 1 m; 2–<4 th 1,5 m; ≥4 th 2 m. Kakao <1 th 0,3 m; 1–<3 th 0,75 m; ≥3 th 1,5 m. Kopi radius 0,35/0,5/0,75 m sesuai kelompok umur sebagai asumsi operasional.

Rumus:
- `A_piringan = π × r²`.
- `massa tanah (kg) = A_piringan × kedalaman_m × BD_g_cm3 × 1.000`.
- `CaCO₃ ekuivalen (kg) = buffer × 0,0005 × massa tanah × (6,5 − pH aktual)`.
- `dolomit (kg/pohon) = CaCO₃ ekuivalen / (CCE/100)`.
- `kg/ha = kg/pohon × populasi ideal`; `total lahan = kg/ha × luas ha`.

Jika pH ≥6,5, dosis kalkulasi nol. Perhitungan dibatasi ke area piringan dan tidak menyatakan bahwa dolomit ditabur merata seluruh hektare. Untuk sawit TBM, dolomit SOP tabel umur ditampilkan tersendiri; tidak dijumlahkan otomatis untuk mencegah pengapuran ganda.

## 6. Kalibrasi dan validasi

- **Linear dua titik:** `y = y1 + (x−x1) × (y2−y1)/(x2−x1)`; model disimpan per parameter, hanya diterapkan dalam rentang sensor titik kalibrasi.
- **Buffer pH:** buffer pH 4,00 dan 6,86 atau 7,00; output pH wajib dalam rentang 0–14.
- **PWP–FC:** `AWC% = (raw − rawPWP) × 100/(rawFC − rawPWP)`. Model khusus ini yang mengaktifkan interpretasi ambang AWC; kalibrasi kelembapan biasa tidak cukup untuk mengklaim AWC.
- **Regresi linear:** minimal 5 pasangan pelatihan dan 3 pasangan validasi independen. `slope = covariance(x,y)/variance(x)`, `intercept = mean(y) − slope×mean(x)`. RMSE, MAE, dan bias dihitung hanya pada validasi. Model dibatasi pada rentang x data latih.
- Rentang output: pH 0–14; AWC 0–100%; suhu −40–80 °C; EC 0–20.000 µS/cm atau 0–20 dS/m; N/P/K/Fertility 0–100.000. Output di luar rentang tidak diterapkan; untuk pH, data yang tetap di luar 0–14 ditolak.

## 7. Ambang AWC per komoditas

Setelah kalibrasi PWP–FC: kelapa Dalam/Hibrida/Genjah dan sawit severe <25%, trigger ≤50%, optimal ≥75%; kakao severe <33%, trigger ≤67%, optimal ≥85%. Untuk kopi, ambang AWC tidak ditetapkan karena rujukan tervalidasi menurut spesies/klon, tanah, kedalaman akar, dan iklim belum tersedia. Aplikasi menampilkan status belum tervalidasi, bukan mengarang ambang.

## 8. Batas validasi

Basis data sudah ditanam di SQLite dan rumus dieksekusi native. Ini bukan pengganti uji tanah/daun, sertifikat pupuk, inkubasi kebutuhan kapur, uji sensor terhadap laboratorium, atau uji dosis di lapangan. Khusus dosis yang ditandai proksi/asumsi, verifikasi lokal tetap wajib.


## 9. Migrasi database native dan seed referensi v3

Schema SQLite aplikasi tetap versi 6 untuk perubahan ini. `CropReferenceSeed.VERSION = 3` menambahkan master kelompok tanaman, pupuk ZA, dan SOP tanaman semusim. Saat seed versi lama dijumpai, tabel referensi milik aplikasi diisi ulang; tabel operasional `farms`, `readings`, `calibration`, `settings`, arsip laporan, dan file PDF tidak dihapus oleh seed. Tetap buat backup sebelum memasang APK baru.

## 10. Kelompok tanaman semusim v1.6.1

Kelompok komoditas ditambahkan sebagai berikut: tanaman pangan (padi sawah, kedelai, kacang tanah), serealia (jagung, sorgum), umbi-umbian (ubi kayu, ubi jalar, kentang), dan hortikultura (cabai merah, bawang merah, bawang putih, kubis, tomat). Umur tanaman semusim dicatat dalam bulan sejak tanam dan rekomendasi dosis memiliki basis satu siklus tanam.

Untuk komoditas yang sumbernya berupa kg/ha, jumlah produk yang disimpan dalam referensi dikonversi ke g/tanaman/siklus menggunakan populasi ideal. Saat populasi pada profil lahan diubah, dosis g/tanaman dihitung ulang agar dosis kg/ha tetap konsisten dengan rujukan hektaran. Pupuk ZA dihitung mengandung 21% N dan dimasukkan ke neraca unsur N. Pupuk tunggal tetap menjadi dasar; substitusi NPK adalah simulasi neraca hara.

Kecuali jika sumber menyebutkan status tertentu, tabel acuan tanaman pangan/serealia menggunakan skenario yang dinyatakan pada sumbernya. Tabel hortikultura bawang, cabai, kubis, kentang menggunakan contoh tanah non-Andisol status P sedang dan K sedang; tabel kabupaten, Andisol dan status hara lain dapat berbeda. Tomat menggunakan titik tengah rentang pada panduan teknis BPTP Sulawesi Tengah (2008), sehingga harus diverifikasi dengan rekomendasi yang lebih baru.

Kalkulator dolomit berbasis piringan hanya berlaku pada profil tanaman tahunan/perkebunan yang memiliki radius piringan. Untuk tanaman semusim, aplikasi tidak membuat estimasi dolomit berbasis pohon; hitung kebutuhan kapur berdasarkan luas lahan/bedengan dan uji kebutuhan kapur.


## 11. Jarak tanam dan estimasi populasi v1.6.3

Katalog v1.6.3 menambahkan sayuran, cabai rawit, buah tahunan, dan buah semusim. Jarak tanam/populasi mengacu pada Pedoman Statistik Pertanian Hortikultura Kementan 2021 dan Angka Tetap Hortikultura. Perhitungan jumlah tanaman memakai luas efektif dan jarak baris × jarak dalam baris; tanaman hidup dan cadangan bibit dihitung terpisah. Detail rumus, asumsi, dan keterbatasan ada pada `docs/PLANTING_SPACING_AND_POPULATION_ID.md`. Schema SQLite naik ke v7 secara aditif; reference seed v4 menyegarkan hanya tabel referensi agronomi.
