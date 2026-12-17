# Catatan protokol — Soil-IntelliSense v1.4.3

Protokol yang digunakan untuk Soil Meter USB 8-in-1 pada versi ini adalah frame vendor yang ditelusuri dari APK Soil Detector 1.0.2-2. Implementasi aktif berada pada `SoilMeter8In1Protocol.kt`.

Jangan menerapkan asumsi register Modbus pada pembacaan USB 8-in-1. Untuk frame polling, panjang respons, offset byte, skala, dan batas verifikasi perangkat, gunakan `SOIL_METER_8IN1_USB_PROTOCOL.md`.
