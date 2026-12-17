# Panduan diagnostik USB Soil Meter 8-in-1

Buka **Menu → Sensor & Konektivitas** atau **Ukur → Koneksi Soil Meter 8-in-1**. Lihat bagian Diagnostik USB. Status Android "USB terdeteksi" hanya menunjukkan bahwa perangkat muncul di USB Host; itu belum membuktikan bahwa port serial terbuka atau meter membalas.

## Arti status

- **Menunggu persetujuan izin Android**: tekan Izinkan pada dialog USB. Permintaan izin kedaluwarsa setelah 30 detik dan aplikasi menyediakan tindakan Hubungkan USB OTG untuk mengulang.
- **Gagal membuka interface WCH FF/01/02**: descriptor perangkat tidak memiliki interface serial yang digunakan driver dalam APK vendor, atau endpoint Bulk IN/OUT tidak lengkap. Diagnostik menampilkan class/subclass/protocol serta endpoint yang ditemukan.
- **Port terbuka · TX bertambah 48 byte/paket, RX 0 byte**: aplikasi berhasil mengirim perintah polling, tetapi tidak menerima balasan. Ini bukan indikasi alamat register Modbus salah; periksa daya meter, mode serial, OTG/kabel, PID/interface aktual, dan konfigurasi 9600 8-N-1.
- **RX bertambah, frame 19-byte valid = 0**: data memang masuk ke endpoint IN, tetapi belum membentuk payload 19 byte yang dapat diselaraskan dengan batas kelembapan/suhu. Periksa HEX RX terakhir.
- **DATA LIVE dan frame valid bertambah**: payload berhasil dibaca; delapan nilai ditampilkan pada Ukur/Pantau setelah koreksi kalibrasi per parameter.

## Protokol meter

Protokol yang diturunkan dari aplikasi `Soil_Detector_1.0.2-2` adalah perintah vendor 48 byte dan payload balasan 19 byte. Tidak ada register holding/input Modbus. Offset balasan dibaca sebagai unsigned big-endian: kelembapan [3..4]/10, suhu [5..6]/10, EC [7..8], pH [9..10]/10, N [11..12], P [13..14], K [15..16], dan fertility [17..18].

APK vendor memeriksa VID/PID `1A86:7523`, `1A86:5523`, `1A86:5512`, dan `1A86:E010`, serta memilih interface serial `FF/01/02` dengan endpoint Bulk IN/OUT. Pengenalan VID/PID saja tidak menjamin mode serial tersedia; descriptor interface aktual tetap harus cocok. Khusus perangkat yang terenumerasi sebagai mode EPP/MEM/I2C atau interface nonserial, aplikasi akan menolak membuka interface generik agar tidak menampilkan status koneksi palsu.

## Informasi yang perlu dikirim bila tetap gagal

Kirim screenshot bagian Diagnostik USB yang memuat VID/PID, class/subclass/protocol, alamat endpoint, TX, RX, frame valid, HEX RX terakhir, dan error terakhir. Jangan hanya mengirim tangkapan layar tulisan "USB terdeteksi" karena itu tidak menunjukkan tahap komunikasi serial.


## v1.4.9 — worker polling

Jika status berhenti pada menunggu polling, gunakan tombol `Kirim polling sekarang` di Ukur atau Sensor. Lihat `Worker polling`, `TX percobaan`, `TX sukses`, `TX gagal`, `RX byte`, dan `Frame valid`. Panduan terperinci: `USB_POLLING_TROUBLESHOOTING_v1.4.9_ID.md`.
