# Soil-IntelliSense Android v1.5.0 — Full Native Android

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
- USB Host + transport WCH CH34x native yang dicocokkan dengan bytecode APK vendor: kontrol baud 9600 khusus, interface serial FF/01/02, 20 UsbRequest asinkron, Bulk OUT polling, dan pembacaan Soil Meter 8-in-1.
- Halaman Pantau v1.5.0 memprioritaskan frame USB aktual yang segar dan menampilkan suhu tanah, kelembapan, serta fertility meter; halaman Ukur menampilkan delapan parameter USB secara langsung (N, P, K, pH, EC, suhu, kelembapan/AWC, fertility meter), diperbarui setiap respons serial; rekaman disimpan otomatis satu kali per menit saat lahan aktif dipilih.
- Form kalibrasi v1.5.0 bersifat kontekstual: hanya kolom sesuai model yang dipilih ditampilkan (linear dua titik, buffer pH, PWP–FC, atau regresi+validasi).
- Parsing protokol vendor dipisahkan di `SoilMeter8In1Protocol.kt`.
- Logika interpretasi agronomi berada di `SoilScience.kt`.
- Tidak meminta izin Internet dan tidak mengandalkan cloud, IndexedDB, localStorage, atau browser runtime.

## Database komoditas dan model agronomi

Database native SQLite memuat sembilan profil komoditas, kelompok dosis SOP, jadwal kejadian sawit TBM, dosis TM mineral/gambut, meta produk pupuk, rentang klasifikasi, ambang AWC, radius dolomit dan parameter model. Model N-total, koreksi pupuk, substitusi NPK, dolomit piringan dan kalibrasi (dua titik, buffer pH, PWP–FC, regresi+validasi) dijelaskan di `docs/AGRONOMY_MODEL_REFERENCE.md`.

## USB Soil Meter 8-in-1

Jalur USB dicocokkan secara langsung dengan `Soil_Detector_1.0.2-2(1).apk`: interface WCH `FF/01/02`, baud 9600 memakai control values `0xD982` dan `0x0004`, line format 8-N-1, control timeout 500 ms, 20 antrean `UsbRequest` berukuran 32 byte untuk RX melalui `requestWait()`, serta Bulk OUT timeout 10.000 ms. Perintah polling 48 byte dan payload balasan 19 byte mengikuti parser vendor. Ini bukan Modbus RTU; tidak ada alamat register. Rincian frame, offset dan skala ada di `docs/SOIL_METER_8IN1_USB_PROTOCOL.md`, sedangkan alur transport dan diagnostik dicatat di `docs/USB_VENDOR_MATCH_v1.5.0_ID.md`. Pengujian host-side belum menggantikan uji fisik pada sensor/ponsel yang sama.

## Data dan validasi

Data lahan, pengukuran, raw frame, dan titik kalibrasi disimpan pada SQLite lokal perangkat. pH di luar 0–14 ditolak. N yang dibaca meter diperlakukan sebagai N-tersedia, dan interpretasi N-total menggunakan rasio 6,3% sesuai asumsi Soil-IntelliSense. Ekspor PDF dan CSV tersedia dari aplikasi.

## Build APK

1. Buka proyek ini di Android Studio, atau unggah seluruh isi folder proyek ke repository GitHub.
2. Pastikan JDK 17 dan Android SDK platform/build-tools 35 tersedia.
3. Jalankan `python3 tools/preflight.py`, `python3 tools/test_agronomy.py`, `bash tools/test_soil_meter_protocol.sh`, dan `bash tools/test_sensor_calibration_math.sh` serta `bash tools/test_wch_usb_session.sh`.
4. Build dengan `gradle :app:assembleDebug`, atau jalankan workflow **Build Soil-IntelliSense Android v1.5.0 (Full Native USB)** melalui GitHub Actions.
5. Artifact APK bernama `Soil-IntelliSense Android v1.5.0.apk`.

## Identitas paket

- Display name: `Soil-IntelliSense`
- Application ID / namespace: `id.ac.uns.soilintellisense`
- Version: `1.5.0` (versionCode 155)

Application ID tetap sama dengan native v1.4.2 agar instalasi Soil-IntelliSense yang sudah menggunakan ID tersebut dapat diperbarui. Instalasi dari paket lama dengan application ID berbeda harus diperlakukan sebagai migrasi aplikasi dan datanya tidak otomatis terbaca.

## Batas pengujian

Source statis dan uji decoder, kalibrasi, dan transport USB simulasi dapat dijalankan lewat perintah di atas. Build APK dan pengujian koneksi pada perangkat fisik memerlukan Android SDK, HP Android, kabel OTG, dan sensor USB yang sebenarnya. Decoder belum boleh dianggap tervalidasi secara hardware sampai pengukuran dibandingkan langsung dengan APK vendor pada sensor yang sama.


## Kalibrasi sensor dan riwayat v1.5.0

Setiap frame USB dikoreksi lebih dahulu melalui mesin kalibrasi yang sama untuk tampilan Pantau, Ukur, diagnostik, serta penyimpanan SQLite. Koreksi hanya berlaku di dalam rentang data kalibrasi dan ketika hasil masih berada pada batas fisik parameter; nilai di luar domain tidak diekstrapolasi dan ditandai sebagai nilai mentah. `raw_sensor_json` tetap menyimpan respons mentah, sedangkan `calibration_applied` mencatat field yang benar-benar dikoreksi. Riwayat menampilkan suhu tanah, kelembapan, dan indeks Fertility meter.


## Riwayat perbaikan transport sebelum v1.5.0

Versi v1.4.8 dan v1.4.9 telah memperbaiki enumerasi perangkat, pemilihan interface, diagnostik dan lifecycle worker. Namun transport RX-nya belum identik dengan APK vendor. v1.5.0 menyelesaikan perbedaan tersebut dengan nilai inisialisasi serial dan antrean UsbRequest yang terkonfirmasi dari bytecode vendor.


## Transport vendor USB v1.5.0

Worker TX timer dan worker RX `UsbRequest/requestWait` berjalan independen pada dua executor dan sama-sama terikat pada identitas sesi USB. Perintah pertama 48-byte dikirim segera, lalu setiap 1 detik dengan timeout 10 detik. Reader mengantrekan 20 request ×32 byte, mengumpulkan byte selesai, lalu langsung mengantrekan request kembali. Tombol `Kirim polling sekarang` tersedia di Ukur dan Sensor. Diagnostik melaporkan worker TX/RX terpisah, percobaan dan keberhasilan TX, hasil transfer, error, jumlah RX, HEX dan frame valid.
