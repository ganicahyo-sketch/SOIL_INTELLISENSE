# Soil-IntelliSense Android v1.4.8 — Full Native Android

**Release ini adalah aplikasi Android native murni.** Seluruh layar aplikasi dirender oleh Kotlin Android Views di `MainActivity`; tidak ada PWA, browser app, WebView, service worker, frontend web, server lokal, atau folder gateway dalam paket ini.

## Desain dan navigasi

Tampilan mengikuti referensi UI Android yang diberikan: identitas hijau pertanian, splash screen, toolbar Soil-IntelliSense, kartu lahan aktif, ringkasan N/P/K/pH/EC, kartu rekomendasi, navigasi bawah **Pantau · Lahan · Ukur · Riwayat · Menu**, dan navigation drawer.

Menu drawer membuka layar Android native:
- Beranda
- Pengukuran
- Analisis & Pupuk
- Perbandingan / Grafik
- Laporan
- Sensor & Konektivitas USB
- Pengaturan dan kalibrasi
- Tentang Aplikasi dan Bantuan

Layar detail rekomendasi, formulir lahan, pengukuran, dialog kalibrasi, riwayat, serta ekspor laporan juga berjalan di Android native. Navigasi bawah tetap tersedia pada Pantau, Lahan, Ukur, Riwayat, dan Grafik/Perbandingan.

## Arsitektur

- Kotlin + AndroidX AppCompat / Material Components.
- SQLite (`SQLiteOpenHelper`, schema v5) menyimpan profil lahan, pengukuran, kalibrasi, pengaturan, serta database referensi komoditas/SOP/rentang/model. Migrasi v5 mengisi ulang referensi tanpa menghapus data operasional (lahan, pengukuran, dan kalibrasi).
- USB Host + transport USB WCH CH34x native: kontrol inisialisasi, pemilihan endpoint Bulk IN/OUT, polling vendor, dan pembacaan Soil Meter 8-in-1.
- Halaman Pantau v1.4.8 memprioritaskan frame USB aktual yang segar dan menampilkan suhu tanah, kelembapan, serta fertility meter; halaman Ukur menampilkan delapan parameter USB secara langsung (N, P, K, pH, EC, suhu, kelembapan/AWC, fertility meter), diperbarui setiap respons serial; rekaman disimpan otomatis satu kali per menit saat lahan aktif dipilih.
- Form kalibrasi v1.4.8 bersifat kontekstual: hanya kolom sesuai model yang dipilih ditampilkan (linear dua titik, buffer pH, PWP–FC, atau regresi+validasi).
- Parsing protokol vendor dipisahkan di `SoilMeter8In1Protocol.kt`.
- Logika interpretasi agronomi berada di `SoilScience.kt`.
- Tidak meminta izin Internet dan tidak mengandalkan cloud, IndexedDB, localStorage, atau browser runtime.

## Database komoditas dan model agronomi

Database native SQLite memuat sembilan profil komoditas, kelompok dosis SOP, jadwal kejadian sawit TBM, dosis TM mineral/gambut, meta produk pupuk, rentang klasifikasi, ambang AWC, radius dolomit dan parameter model. Model N-total, koreksi pupuk, substitusi NPK, dolomit piringan dan kalibrasi (dua titik, buffer pH, PWP–FC, regresi+validasi) dijelaskan di `docs/AGRONOMY_MODEL_REFERENCE.md`.

## USB Soil Meter 8-in-1

Deteksi CH340/CH341, Android USB permission, perintah polling dan pemetaan 8 field mengikuti audit APK vendor `Soil_Detector_1.0.2-2`. Rincian frame, offset, skala, dan batas verifikasi hardware tersedia di `docs/SOIL_METER_8IN1_USB_PROTOCOL.md`. Arti tiap status TX/RX dan informasi yang perlu dikirim jika koneksi gagal tersedia di `docs/USB_DIAGNOSTICS_GUIDE_ID.md`. Baud default yang digunakan adalah 9600, 8-N-1; konfigurasi serial perlu dikonfirmasi dengan sensor fisik.

## Data dan validasi

Data lahan, pengukuran, raw frame, dan titik kalibrasi disimpan pada SQLite lokal perangkat. pH di luar 0–14 ditolak. N yang dibaca meter diperlakukan sebagai N-tersedia, dan interpretasi N-total menggunakan rasio 6,3% sesuai asumsi Soil-IntelliSense. Ekspor PDF dan CSV tersedia dari aplikasi.

## Build APK

1. Buka proyek ini di Android Studio, atau unggah seluruh isi folder proyek ke repository GitHub.
2. Pastikan JDK 17 dan Android SDK platform/build-tools 35 tersedia.
3. Jalankan `python3 tools/preflight.py`, `python3 tools/test_agronomy.py`, `bash tools/test_soil_meter_protocol.sh`, dan `bash tools/test_sensor_calibration_math.sh` serta `bash tools/test_wch_usb_session.sh`.
4. Build dengan `gradle :app:assembleDebug`, atau jalankan workflow **Build Soil-IntelliSense Android v1.4.8 (Full Native USB)** melalui GitHub Actions.
5. Artifact APK bernama `Soil-IntelliSense Android v1.4.8.apk`.

## Identitas paket

- Display name: `Soil-IntelliSense`
- Application ID / namespace: `id.ac.uns.soilintellisense`
- Version: `1.4.8` (versionCode 153)

Application ID tetap sama dengan native v1.4.2 agar instalasi Soil-IntelliSense yang sudah menggunakan ID tersebut dapat diperbarui. Instalasi dari paket lama dengan application ID berbeda harus diperlakukan sebagai migrasi aplikasi dan datanya tidak otomatis terbaca.

## Batas pengujian

Source statis dan uji decoder, kalibrasi, dan transport USB simulasi dapat dijalankan lewat perintah di atas. Build APK dan pengujian koneksi pada perangkat fisik memerlukan Android SDK, HP Android, kabel OTG, dan sensor USB yang sebenarnya. Decoder belum boleh dianggap tervalidasi secara hardware sampai pengukuran dibandingkan langsung dengan APK vendor pada sensor yang sama.


## Kalibrasi sensor dan riwayat v1.4.8

Setiap frame USB dikoreksi lebih dahulu melalui mesin kalibrasi yang sama untuk tampilan Pantau, Ukur, diagnostik, serta penyimpanan SQLite. Koreksi hanya berlaku di dalam rentang data kalibrasi dan ketika hasil masih berada pada batas fisik parameter; nilai di luar domain tidak diekstrapolasi dan ditandai sebagai nilai mentah. `raw_sensor_json` tetap menyimpan respons mentah, sedangkan `calibration_applied` mencatat field yang benar-benar dikoreksi. Riwayat menampilkan suhu tanah, kelembapan, dan indeks Fertility meter.


## Perbaikan transport USB v1.4.8

- Mengganti pemaksaan `Ch34xSerialDriver` ke empat PID dengan transport USB WCH CH34x native.
- Memilih secara ketat interface serial WCH `FF/01/02` yang juga digunakan driver APK vendor, lalu memasangkan Bulk IN/OUT; tidak mengasumsikan interface terakhir atau memilih interface USB generik yang salah.
- Menjalankan inisialisasi kontrol CH34x dan konfigurasi serial 9600 8-N-1 serta flow control NONE.
- Mengirim polling vendor 48 byte setiap 1 detik dan membaca RX dalam buffer 128 byte mengikuti driver Android vendor. Diagnostik membedakan perangkat terdeteksi, izin diberikan, interface dibuka, TX terkirim, RX diterima, dan frame 19-byte valid.
- Frame accumulator dapat menyelaraskan kembali stream setelah byte noise/transfer parsial menggunakan batas fisik kelembapan dan suhu, tanpa mengarang header atau alamat register.
- Ketika aplikasi dibuka setelah sensor sudah terpasang, perangkat yang dikenali otomatis dipindai dan koneksi diminta.
- Tidak ada peta alamat register Modbus: perintah 48 byte dan payload 19 byte adalah protokol vendor khusus yang diverifikasi terhadap APK Soil Detector 1.0.2-2.

Batas validasi: transport dan parser diperiksa secara statis dan lewat uji protokol di komputer; verifikasi TX/RX terhadap meter fisik dan build APK melalui Android SDK/Gradle tetap harus dilakukan di perangkat/GitHub Actions.
