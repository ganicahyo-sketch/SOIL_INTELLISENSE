# Soil-IntelliSense Android v1.5.1 — koreksi pembacaan USB Soil Meter

## Perbaikan utama

- Memperbaiki asumsi transport v1.5.0: contoh SIM_SAWIT yang berfungsi membaca meter memakai CH34x serial + Modbus RTU, bukan polling proprietary 48-byte.
- Mengganti pembaca USB mentah/UsbRequest dengan library USB serial `com.github.mik3y:usb-serial-for-android:3.12.0`.
- Set serial ke 9600 8-N-1; DTR dan RTS aktif.
- TX/RX sequential satu worker; `write()` kemudian `read()`.
- FC04 register 0–7 menjadi request utama; fallback sesuai urutan APK contoh: split FC04, FC03 full, split FC03.
- CRC16, unit ID, function code, dan byte-count diperiksa sebelum data digunakan.
- Mempertahankan pemetaan delapan nilai, kalibrasi, UI, SQLite, histori, PDF/CSV serta model agronomi.

## Identitas

- versionName: `1.5.1`
- versionCode: `156`
- applicationId: `id.ac.uns.soilintellisense`

## Validasi

Parser Modbus, preflight, model agronomi, dan kalkulasi kalibrasi diuji secara lokal. Build APK dan uji meter fisik belum dilakukan di lingkungan ini; jangan menganggap koneksi fisik berhasil sebelum RX byte serta jumlah frame CRC valid meningkat pada perangkat pengguna.
