# Diagnostik polling Soil Meter USB 8-in-1 — v1.4.9

Buka `Ukur` atau `Menu → Sensor & Konektivitas`. Pastikan port USB sudah terbuka, lalu periksa bagian Diagnostik USB.

## Arti status

- `WORKER POLLING DIMULAI`: port siap dan worker dijadwalkan; hitungan TX akan segera bertambah.
- `POLLING AKTIF · TX ... RX 0 byte`: perintah terkirim utuh 48/48 byte, tetapi endpoint RX belum menerima balasan.
- `POLLING GAGAL DIKIRIM`: nilai return `bulkTransfer` bukan 48; periksa endpoint OUT, izin, daya, dan sambungan fisik.
- `RX ... byte diterima · frame 19-byte belum valid`: ada data di endpoint IN, tetapi stream belum membentuk respons yang dapat didekode.
- `DATA LIVE`: respons 19-byte berhasil diparse; delapan parameter diperbarui.
- `Worker polling: TIDAK AKTIF`: worker tidak berjalan. Tekan `Kirim polling sekarang`; jika tetap tidak aktif, tekan `Putuskan USB` lalu hubungkan ulang.

## Tombol polling manual

Tombol `Kirim polling sekarang` hanya meminta worker yang aktif untuk mengirim ulang paket vendor 48-byte. Jika worker tidak aktif, tombol memulai ulang worker dan polling pertama dikirim segera. Tombol ini tidak menggunakan alamat register karena protokol sensor bukan Modbus.

## Interpretasi TX/RX

| Diagnostik | Makna |
|---|---|
| Percobaan TX > 0, sukses 0, gagal > 0 | Transfer OUT tidak berhasil/utuh. Nilai `hasil terakhir` menunjukkan return `bulkTransfer`. |
| TX sukses naik 48 byte per paket, RX 0 | Perintah sudah keluar dari host USB. Meter/serial bridge belum mengirim balasan. |
| RX bytes naik, frame valid 0 | Periksa HEX RX; bisa ada framing tambahan, baud/format serial, atau format respon berbeda dari referensi APK vendor. |
| Frame valid naik | Parser menerima respons; nilai sensor harus muncul di Ukur dan Pantau. |

## Penting

Protokol hasil reverse engineering aplikasi vendor memakai perintah vendor 48 byte dan respons 19 byte, bukan register Modbus. Jangan mengubah angka `register address` secara acak. Jika masih tidak ada RX, kirim tangkapan layar Diagnostik USB lengkap beserta VID/PID, interface/endpoint, TX, RX dan HEX terakhir; informasi ini menentukan apakah kegagalan berada di transfer OUT, respons perangkat, atau penyelarasan frame.
