# Soil-IntelliSense Android v1.5.0 — Status source native dan transport USB vendor

## Arsitektur aplikasi

- Android native Kotlin / Android Views; tidak menggunakan WebView atau PWA.
- Application ID / namespace tetap `id.ac.uns.soilintellisense`.
- SQLite lokal schema v5 menyimpan lahan, pengukuran, kalibrasi, pengaturan dan referensi komoditas/SOP.
- Layar Pantau, Lahan, Ukur, Riwayat, Grafik/Perbandingan, Analisis/Pupuk, Laporan, Sensor/Konektivitas, Pengaturan, bantuan dan drawer native tetap dipertahankan.
- Halaman Ukur dan Pantau menggunakan nilai sensor USB terkini yang sudah melewati transformasi kalibrasi per parameter. Nilai mentah dan metadata kalibrasi tetap disimpan.
- Riwayat menyertakan suhu tanah, kelembapan tanah dan fertility meter.

## Pencocokan transport USB terhadap APK vendor

Acuan langsung adalah file pengguna `Soil_Detector_1.0.2-2(1).apk`, bukan asumsi serial generik.

- VID/PID: `1A86:7523`, `1A86:5523`, `1A86:5512`, `1A86:E010`.
- Interface serial WCH: class/subclass/protocol `FF/01/02`.
- Endpoint IN yang dipakai vendor: Bulk IN dengan max packet 32 byte; Bulk OUT dari interface yang sama.
- Control timeout: 500 ms.
- Inisialisasi: request `0xA1/value 0`, kemudian `0x5F/value 0` untuk baca chip version.
- Baud 9600: control OUT `0x9A/value 0x1312/index 0xD982`, dan `0x9A/value 0x0F2C/index 0x0004`.
- Flow control NONE: `0x9A/value 0x2727/index 0`; DTR/RTS idle: `0xA4/value 0x00FF/index 0`; line format 8-N-1 menggunakan LCR `0xC3`.
- RX: 20 objek `UsbRequest` dengan direct buffer 32 byte, pembacaan asinkron melalui `UsbDeviceConnection.requestWait()`, lalu request dimasukkan kembali ke antrean.
- TX: paket polling vendor 48 byte langsung setiap 1 detik, Bulk OUT timeout 10.000 ms.
- Jawaban: payload 19 byte, dipetakan ke moisture, temperature, EC, pH, N-tersedia, P, K dan fertility.

Protokol ini bukan Modbus RTU dan tidak memiliki alamat holding/input register. Mengubah alamat register tidak relevan untuk jalur baca sensor ini.

## Worker dan diagnostik

TX polling dan RX UsbRequest berjalan pada dua worker terpisah yang terikat pada identitas sesi USB. Diagnostik membedakan status perangkat/izin/interface, worker polling, reader UsbRequest, jumlah paket dan byte TX, jumlah completion/byte RX, HEX RX, buffer accumulator dan frame 19-byte valid. Status `USB terdeteksi` atau `port terbuka` tidak dianggap sebagai bukti bahwa data sensor sudah diterima.

## Validasi source v1.5.0

- Preflight: 87 pemeriksaan dan 6 file XML lulus.
- Agronomi: 18 assertion numerik/source lulus.
- Protokol: perintah 48 byte, pemetaan delapan nilai, scaling, batas pH, fragmentasi dan resinkronisasi lulus.
- Kalibrasi: 10 assertion numerik lulus.
- Transport vendor mock: descriptor interface, nilai baud 9600, timeout control 500 ms, line 8-N-1, antrean 20×32 byte, timeout Bulk OUT 10 detik, RX 19 byte melalui requestWait dan re-queue lulus.

## Batas yang belum diverifikasi

Belum dilakukan kompilasi Gradle/APK di lingkungan ini karena Android SDK dan Gradle tidak tersedia. Belum dilakukan pengujian listrik/USB dengan meter dan ponsel OTG fisik. Mock host-side membuktikan pemanggilan API dan parameter source, bukan jaminan bahwa meter fisik membalas. Setelah build GitHub Actions berhasil dan APK dipasang, keberhasilan hardware harus diverifikasi melalui RX byte lebih dari nol dan frame valid yang bertambah. Jika tidak, catat VID/PID, descriptor endpoint, TX, RX dan HEX agar diagnosis tahap komunikasi tidak perlu menebak alamat register.
