# Diagnosis dan perbaikan UnsupportedOperationException

Penyebab: `Ch34xSerialSession.readRegisterBlock()` memanggil `port.purgeHwBuffers(true, true)` sebelum `port.write()`. Driver CH34x pada usb-serial-for-android tidak mendukung `purgeHwBuffers()` dan melempar `UnsupportedOperationException`. Karena itu TX Modbus belum pernah dijalankan walaupun port berhasil dibuka.

Perbaikan v1.5.2: hapus pemanggilan purge hardware. Setiap transaksi sudah membuat `ByteArrayOutputStream` baru; serial RX dibaca melalui `port.read()`. Tidak mengubah baud rate, framing serial, VID/PID, DTR/RTS, maupun paket Modbus.
