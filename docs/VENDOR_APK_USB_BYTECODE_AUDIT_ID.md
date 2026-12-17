# Audit bytecode APK referensi Soil Detector

Acuan inspeksi adalah file pengguna `Soil_Detector_1.0.2-2(1).apk`. Rincian yang dipakai untuk menyamakan implementasi Android native:

- Driver USB mengenali VID `0x1A86` dengan PID `0x7523`, `0x5523`, `0x5512`, dan `0xE010`.
- Interface serial yang dipilih memakai class/subclass/protocol `0xFF/0x01/0x02`.
- Endpoint Bulk IN yang digunakan pembaca mempunyai max packet size 32 byte; pembaca mem-prime 20 instance `UsbRequest`, masing-masing dengan buffer 32 byte, lalu menunggu completion melalui `UsbDeviceConnection.requestWait()` dan memasukkan kembali request yang selesai.
- Timeout control transfer pada driver adalah 500 ms. Bulk OUT memakai timeout 10.000 ms.
- MainActivity membuka UART dengan control OUT `0xA1/value 0`, kemudian control IN `0x5F/value 0`. Konfigurasi 9600 baud dikirim melalui control OUT request `0x9A`: `value 0x1312/index 0xD982` dan `value 0x0F2C/index 0x0004`.
- Status/flow sequence memakai read `0x95/value 0x2518`, no-flow `0x9A/value 0x2727/index 0`, dan idle modem line `0xA4/value 0x00FF/index 0`. Format 8-N-1 diatur melalui LCR `0xC3`.
- Polling aplikasi adalah paket 48 byte setiap satu detik; respons parser adalah payload 19 byte.

Implementasi v1.5.0 mengikuti parameter tersebut secara eksplisit. Audit bytecode tidak menggantikan uji pada perangkat fisik.
