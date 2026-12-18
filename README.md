# Soil-IntelliSense Android v1.5.1 — Full Native Android

**v1.5.1 memperbaiki jalur USB Soil Meter 8-in-1 berdasarkan APK SIM_SAWIT v1.5.31 yang terbukti menampilkan delapan nilai sensor.** Tampilan dan fitur aplikasi native tetap dipertahankan; perubahan utama hanya pada driver serial, urutan transaksi, dan parser data USB.

## Desain dan navigasi

Aplikasi tetap native Android Kotlin Views (bukan WebView/PWA). Tampilan, menu drawer, bottom navigation **Pantau · Lahan · Ukur · Riwayat · Menu**, layar analisis/pupuk, grafik, laporan, kalibrasi, histori, pengaturan, dan bantuan dipertahankan.

## Perubahan penting v1.5.1 — jalur baca USB

v1.5.0 sebelumnya mengikuti protokol proprietary dari `Soil_Detector_1.0.2-2(1).apk`. Pemeriksaan APK contoh SIM_SAWIT yang baru diunggah membuktikan perangkat yang dipakai aplikasi contoh dibaca dengan jalur **CH34x serial + Modbus RTU**, bukan paket polling 48-byte tersebut. Karena itu TX bulk OUT yang sukses di v1.5.0 tidak membuktikan bahwa permintaan yang dikirim adalah permintaan yang dimengerti meter.

v1.5.1 meniru alur yang terlihat di APK SIM_SAWIT:

- Driver `usb-serial-for-android` (`Ch34xSerialDriver`) melalui `UsbSerialProber`.
- Serial `9600 baud, 8 data bit, 1 stop bit, no parity`.
- `DTR=true` dan `RTS=true` setelah port dibuka dan parameter serial ditetapkan.
- TX dan RX dilakukan **berurutan pada satu worker serial** memakai `UsbSerialPort.write()` lalu `UsbSerialPort.read()`; tidak lagi memakai dua jalur USB mentah yang berjalan bersamaan.
- Sebelum request: `purgeHwBuffers(true, true)`. Timeout tulis 700 ms; baca per potongan 180 ms selama jendela respons 1300 ms.
- Request utama: unit 1, function `0x04`, register awal `0x0000`, jumlah 8 register; byte: `01 04 00 00 00 08 F1 CC`.
- Fallback berurutan sama dengan APK contoh: FC04 split 4+4; FC03 full 8; FC03 split 4+4. Request FC03 full: `01 03 00 00 00 08 44 0C`.
- Setiap respons diperiksa address, function, byte count dan CRC-16 Modbus sebelum delapan angka diterima.

Pemetaan register yang digunakan APK contoh dan dipertahankan v1.5.1:

| Register | Parameter | Skala |
|---|---|---:|
| `0x0000` | Kelembapan tanah | ÷10 (%) |
| `0x0001` | Suhu tanah | ÷10 (°C) |
| `0x0002` | EC | nilai register (µS/cm) |
| `0x0003` | pH | ÷10 |
| `0x0004` | N tersedia | nilai register |
| `0x0005` | P | nilai register |
| `0x0006` | K | nilai register |
| `0x0007` | Fertility meter | nilai register |

Catatan: ini adalah interpretasi protokol APK SIM_SAWIT, bukan sertifikasi akurasi pengukuran laboratorium. N tetap diperlakukan sebagai N-tersedia sesuai model agronomi Soil-IntelliSense.

## Driver USB dan dependency

- Library: `com.github.mik3y:usb-serial-for-android:3.12.0` melalui JitPack. Rilis 3.12.0 dipublikasikan 10 November 2026. Dokumentasi library menunjukkan alur prober → driver → port → setParameters → read/write serial. (Sumber: GitHub upstream dan rilis library.)
- VID/PID dikenal: `1A86:7523`, `1A86:5523`, `1A86:5512`, `1A86:E010`. Default prober dipakai jika mengenali perangkat; dua PID tambahan tetap diarahkan ke driver CH34x eksplisit.
- UI dan seluruh fitur non-USB tidak dirombak. Application ID tetap `id.ac.uns.soilintellisense` sehingga update mempertahankan identitas paket.

## Model agronomi dan fitur tetap

- SQLite lokal schema v5, data lahan, histori, kalibrasi, dan basis referensi komoditas/SOP tetap dipertahankan.
- Model N-tersedia → estimasi N-total (fraksi 6,3%), klasifikasi unsur, koreksi rekomendasi pupuk, substitusi NPK, dan dolomit piringan tidak diubah.
- Form kalibrasi kontekstual, kalibrasi nilai sensor, validasi pH 0–14, ekspor PDF/CSV, histori dan grafik tetap tersedia.
- Data live diperbarui dari respons yang CRC-nya valid; otomatis disimpan maksimal satu kali per menit untuk lahan aktif.

## Build

1. Ekstrak overlay v1.5.1 ke root repository GitHub, izinkan replace file.
2. Commit dan push ke `main`.
3. Jalankan workflow **Build Soil-IntelliSense Android v1.5.1 (Modbus USB serial)**.
4. Unduh artifact `Soil-IntelliSense-Android-v1.5.1` dan pasang APK yang dihasilkan.

Perintah pengujian source:

```bash
python3 tools/preflight.py
python3 tools/test_agronomy.py
bash tools/test_soil_meter_protocol.sh
bash tools/test_sensor_calibration_math.sh
```

## Status validasi dan batas pengujian

Parser Modbus diuji lokal untuk frame FC04/FC03 21-byte, CRC, delapan register, data terfragmentasi, noise, respons split 4+4, dan batas pH. Pemeriksaan source, model agronomi, dan kalibrasi juga dijalankan.

**APK Android belum berhasil dibangun di lingkungan ini** karena Android SDK/Gradle tidak tersedia. **Koneksi fisik dengan meter dan ponsel belum diverifikasi dari revisi sumber ini.** Keberhasilan hanya boleh dinyatakan setelah APK v1.5.1 terpasang dan diagnostik memperlihatkan Serial RX byte bertambah serta respons Modbus CRC valid terus bertambah. Jika RX tetap 0 setelah driver serial ini, berikutnya perlu mencatat VID/PID dan hasil request pada perangkat fisik, bukan mengubah register secara acak.

## Identitas paket

- Application ID / namespace: `id.ac.uns.soilintellisense`
- Display name: `Soil-IntelliSense`
- Version: `1.5.1` (versionCode `156`)
