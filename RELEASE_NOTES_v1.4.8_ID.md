# Soil-IntelliSense Android v1.4.8 — perbaikan komunikasi USB 8-in-1

## Perubahan utama

1. Menghapus pemaksaan empat PID USB ke `Ch34xSerialDriver` dari usb-serial-for-android. Implementasi tersebut hanya mendaftarkan CH340 `0x7523` dan CH341A `0x5523`; pemetaan paksa ke `0x5512` dan `0xE010` tidak dapat menjamin inisialisasi yang benar.
2. Menambahkan transport native WCH CH34x: membuka perangkat, memilih interface vendor `FF/01/02` seperti driver di APK vendor; perangkat tanpa interface tersebut ditolak dengan rincian descriptor, melakukan claim, menginisialisasi kontrol serial CH34x, dan menetapkan 9600 baud, 8-N-1, tanpa flow control.
3. Mengirim frame polling vendor tepat 48 byte setiap detik dan membaca endpoint IN dengan buffer 128 byte, sesuai buffer thread pembaca pada aplikasi vendor.
4. Menambahkan diagnostik TX/RX: VID/PID, interface dan alamat endpoint, jumlah paket/byte TX, jumlah pembacaan/byte RX, HEX RX terakhir, jumlah frame valid, buffer tersisa, byte yang dibuang saat sinkronisasi, serta error terakhir.
5. Status USB dipisahkan menjadi perangkat terdeteksi, menunggu izin, membuka interface, TX terkirim tetapi RX belum ada, RX belum sinkron, dan data live valid.
6. Frame accumulator melakukan resynchronization setelah noise atau transfer parsial; batas alignment menggunakan kelembapan (0–100%) dan suhu (0–85 °C), tanpa mengada-adakan header respons.
7. Jika aplikasi dibuka saat sensor sudah terpasang, aplikasi juga memindai daftar USB Android dan meminta koneksi otomatis.
8. Nilai live lama dibersihkan saat sesi USB baru dimulai; layar Ukur/Pantau hanya menganggap sampel fresh sebagai data live.

## Audit perintah dan format data

- Vendor APK `Soil_Detector_1.0.2-2` mengenali VID/PID `1A86:7523`, `1A86:5523`, `1A86:5512`, dan `1A86:E010`, lalu memilih interface serial vendor `FF/01/02` dengan endpoint Bulk IN/OUT. Implementasi native mengikuti pemilihan interface tersebut dan menampilkan PID/interface aktual dalam diagnostik.
- Vendor APK mengirim polling string `5A A5 2F 12 ... D2 C9` sebanyak 48 byte. Perintah ini sama persis dengan konstanta yang dipakai aplikasi.
- Handler vendor mengolah respons tepat 19 byte. Field yang dipetakan di Soil-IntelliSense adalah: kelembapan [3..4]/10; suhu [5..6]/10; EC [7..8]; pH [9..10]/10; N [11..12]; P [13..14]; K [15..16]; fertility [17..18], masing-masing 16-bit unsigned big-endian.
- Ini bukan Modbus RTU, sehingga tidak ada alamat holding/input register Modbus yang perlu disetel. Ada paket polling vendor proprietary dan payload respons tetap.

## Pengujian yang dijalankan

- Preflight: 77 pemeriksaan source dan 6 file XML lulus.
- Model agronomi: 18 pengujian lulus.
- Protokol: perintah 48 byte sama persis, delapan field, skala, validasi pH, respons 19 byte, fragmentasi, beberapa frame berurutan, dan resynchronization setelah byte noise lulus.
- Kalibrasi: 10 pemeriksaan matematis lulus.
- Transport WCH native: uji simulasi pemilihan interface vendor, inisialisasi CH34x, TX/RX bulk, pelepasan interface, dan error endpoint tidak lengkap lulus.

## Yang belum diverifikasi

Belum ada uji dengan unit Soil Meter/ponsel OTG fisik dan belum ada kompilasi APK di sesi ini (Android SDK/Gradle tidak tersedia). Karena itu build final dan konfirmasi RX hardware harus dilakukan setelah push melalui GitHub Actions dan uji perangkat.

- Application ID: `id.ac.uns.soilintellisense`
- versionName: `1.4.8`
- versionCode: `153`
