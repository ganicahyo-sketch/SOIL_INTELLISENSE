# Panduan diagnostik USB v1.5.1

Periksa berturut-turut status izin, serial port, TX, RX, HEX RX, dan respons Modbus CRC valid.

- TX bertambah, RX 0: port serial menulis request tetapi belum ada balasan yang diterima; cek apakah perangkat dan firmware meter memakai protokol register pada APK SIM_SAWIT.
- RX bertambah, CRC valid 0: data masuk tetapi belum cocok dengan unit 1, FC03/FC04, byte count, register block, atau CRC. Catat HEX RX lengkap.
- CRC valid bertambah: delapan register berhasil dipetakan dan data live diperbarui.

Request FC04: `01 04 00 00 00 08 F1 CC`. Request FC03: `01 03 00 00 00 08 44 0C`. Jalur serial 9600 8-N-1, DTR/RTS aktif.
