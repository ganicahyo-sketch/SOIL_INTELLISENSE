# Soil-IntelliSense Android v1.5.0 — jalur USB disamakan dengan APK vendor

## Perubahan utama

- Acuan transport: `Soil_Detector_1.0.2-2(1).apk`, bukan asumsi driver serial generik.
- USB interface: class/subclass/protocol `FF/01/02`; Bulk IN harus mempunyai max packet 32 byte, Bulk OUT dipilih dari interface yang sama.
- Baud 9600 disetel memakai pasangan nilai WCH dari bytecode vendor: `0x9A / value 0x1312 / index 0xD982` dan `0x9A / value 0x0F2C / index 0x0004`.
- Control timeout 500 ms; line format `0xC3` (RX/TX enable, 8 data bits, no parity, one stop bit); flow control NONE; DTR/RTS idle `0x00FF`.
- RX tidak lagi memakai `bulkTransfer` polling. Sekarang ada 20 `UsbRequest` dengan direct `ByteBuffer` 32 byte yang diantrekan dan dibaca lewat `UsbDeviceConnection.requestWait()`, lalu langsung diantrekan ulang.
- Buffer pembacaan level aplikasi tetap disusun sebagai stream byte sebelum parser payload 19-byte.
- TX polling dipisahkan ke worker lain, mengirim perintah 48 byte langsung lalu setiap satu detik dengan timeout Bulk OUT 10.000 ms. RX tidak lagi dapat menahan jadwal TX.
- Diagnostik membedakan worker TX polling dan reader UsbRequest, hitungan TX/RX, jumlah frame valid, dan HEX RX.

## Alur data

`UsbRequest/requestWait → stream accumulator → parser vendor 19-byte → kalibrasi per parameter → Ukur/Pantau → SQLite`. N/P/K/pH/EC/suhu/kelembapan/fertility tetap menggunakan offset dan skala yang sama seperti versi sebelumnya.

## Pemeriksaan protokol

Tidak ada alamat register Modbus. Sensor menggunakan paket polling proprietary 48 byte serta payload respons 19 byte yang dibaca pada offset tertentu. Mengganti alamat register tidak akan menyelesaikan masalah ini.

## Pengujian

- Uji host-side memastikan exact interface, control values baud, 500 ms control timeout, format 8-N-1, pool 20×32 byte, TX polling 48 byte dengan timeout 10 detik, RX 19 byte melalui `requestWait()` dan re-queue request.
- Pengujian agronomi, kalibrasi, dan parser paket tetap dijalankan.
- Simulasi tidak menggantikan pengujian fisik; belum ada klaim bahwa RX hardware telah berhasil sampai APK dipasang dan dicoba pada meter/ponsel pengguna.

## Build

- Application ID: `id.ac.uns.soilintellisense`
- versionName: `1.5.0`
- versionCode: `155`
- Native Android; tidak memakai WebView/PWA.
