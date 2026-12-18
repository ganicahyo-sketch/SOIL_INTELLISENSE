# Validasi source v1.5.2

Perubahan terfokus: pemanggilan purgeHwBuffers() dihapus karena CH34x tidak mendukung API tersebut. Request Modbus, baud 9600 8-N-1, VID/PID dan pemetaan register tidak berubah.

Preflight source dijalankan setelah aturan pemeriksaan diperbarui untuk v1.5.2. Belum ada klaim APK berhasil dibangun atau meter fisik berhasil dibaca. Jalankan GitHub Actions dan uji OTG dengan perangkat CH340 1A86:7523.
