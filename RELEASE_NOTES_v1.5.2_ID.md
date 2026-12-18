# Soil-IntelliSense Android v1.5.2

## Perbaikan USB CH340 / Modbus
- Menghapus pemanggilan `UsbSerialPort.purgeHwBuffers(true, true)` sebelum TX.
- CH34x pada usb-serial-for-android tidak mendukung purge hardware dan melempar `UnsupportedOperationException`; sebelumnya exception menghentikan transaksi sebelum `port.write()`.
- Tetap menggunakan VID/PID CH340 `1A86:7523`, serial 9600 8-N-1, DTR/RTS, dan urutan request Modbus FC04/FC03.
- Kolektor respons software tetap dibuat baru untuk setiap transaksi.

Status: source diperbaiki. Build APK dan pengujian meter fisik tetap harus diverifikasi melalui GitHub Actions dan perangkat OTG.
