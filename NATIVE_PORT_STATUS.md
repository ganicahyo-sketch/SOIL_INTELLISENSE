# Soil-IntelliSense Android v1.5.1 — status source native

## Fitur native yang dipertahankan

- Kotlin Android Views, navigation drawer dan bottom navigation.
- SQLite lokal schema v6: lahan, pengukuran, histori, kalibrasi, pengaturan, arsip PDF, dan data referensi komoditas/SOP.
- Interpretasi N-tersedia, estimasi N-total dengan rasio 6,3%, klasifikasi, rekomendasi pupuk tunggal/NPK, dolomit piringan, kalibrasi, PDF/CSV, grafik dan histori.
- Tampilan layar tidak dirombak; perubahan terpusat pada jalur pembacaan meter USB 8-in-1 dan teks diagnostik pendukungnya.

## Bukti reverse engineering APK contoh

APK `SIM_SAWIT_V1531.apk` yang diunggah pengguna memuat `UsbSoilMeter` dan library `com.hoho.android.usbserial`. Bytecode menunjukkan:

- `UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)`, lalu port pertama pada driver yang ditemukan.
- `port.open(connection)`, `setParameters(9600, 8, 1, 0)`, `setDTR(true)`, `setRTS(true)`.
- `readOnce()` mencoba `readRegisters(4, 0, 8)`, `readSplitRegisters(4)`, `readRegisters(3, 0, 8)`, `readSplitRegisters(3)`.
- Setiap `readRegisters` membuat request Modbus 8-byte, purge kedua buffer serial, tulis timeout 700 ms, lalu baca dalam potongan 180 ms sampai 1300 ms/96 byte dan validasi response frame + CRC16.
- Pemetaan 8 nilai: moisture/10, temperature/10, EC raw, pH/10, N, P, K, fertility.

## Implementasi v1.5.1

- Driver upstream `usb-serial-for-android:3.12.0` dan `Ch34xSerialDriver`.
- 9600 8-N-1, DTR/RTS ON.
- Worker tunggal untuk transaksi request/response serial agar tidak ada read worker dan write worker yang berebut port CH34x.
- Request FC04 `01 04 00 00 00 08 F1 CC`, fallback split FC04, FC03 `01 03 00 00 00 08 44 0C`, fallback split FC03.
- Respons hanya diakui bila unit, function, byte count dan CRC16 valid. Nilai ditampilkan melalui model sampel yang sama, kemudian kalibrasi aktif dijalankan seperti sebelumnya.

## Validasi source

- Preflight: 84 pemeriksaan dan 6 file XML lulus.
- Protokol: FC04/FC03 request bytes, CRC, response full/split, pemetaan 8 parameter, noise/fragmentation, dan validasi pH lulus.
- Tes agronomi dan kalibrasi harus lulus bersama preflight sebelum build.

## Batas yang belum diverifikasi

Lingkungan ini tidak memiliki Android SDK dan Gradle sehingga APK v1.5.1 belum dikompilasi di sini. Source tests tidak dapat membuktikan komunikasi listrik/USB dengan meter fisik. Setelah build dan instal, validasi akhir harus dilakukan dengan meter dan HP OTG yang sama: TX request sukses, Serial RX byte > 0, dan jumlah respons Modbus CRC valid bertambah.
