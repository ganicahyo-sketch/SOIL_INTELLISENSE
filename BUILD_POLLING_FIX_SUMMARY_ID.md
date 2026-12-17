# Ringkasan perbaikan polling USB v1.4.9

## Akar masalah kode

Implementasi v1.4.8 memakai satu `AtomicBoolean reading` global untuk seluruh sesi USB. Ketika koneksi lama diputus saat pembacaan bulk sedang menunggu timeout, flag dapat tetap `true` sampai worker lama keluar. Bila sesi baru dibuka sebelum itu, `startUsbReading()` gagal melakukan `compareAndSet(false, true)` dan langsung kembali. Port baru sudah terbuka, tetapi tidak ada worker yang mengirim perintah polling.

## Solusi

Worker diikat ke identitas objek `WchCh34xUsbSession` melalui `usbReadWorkerSession`. Worker hanya berjalan selama sesi yang sama masih aktif. Ketika sesi diganti, worker lama keluar setelah operasi baca berakhir; worker untuk sesi baru tetap terjadwal dan tidak dapat dihapus oleh `finally` milik worker lama.

Polling pertama dikirim langsung (`nextPollAt = 0`), lalu berulang tiap 1000 ms. TX attempt dan TX success dicatat terpisah. Nilai return `bulkTransfer` dicatat persis sehingga `-1`, `0`, sebagian, dan 48 byte penuh tidak dianggap sama.

## Diagnostik/UI

- Worker polling: AKTIF/TIDAK AKTIF.
- TX: percobaan, paket 48-byte sukses, jumlah byte, error, nilai return terakhir.
- RX: pembacaan, jumlah byte, timeout.
- Frame: respons 19-byte valid, buffer, dropped bytes, HEX terakhir.
- Tombol `Kirim polling sekarang` di layar Ukur dan Sensor.

## Batas

Tidak ada perubahan pada perintah 48-byte atau asumsi payload 19-byte yang sudah diturunkan dari APK vendor. Build APK dan uji fisik USB tetap harus dilakukan untuk memastikan perangkat membalas perintah.
