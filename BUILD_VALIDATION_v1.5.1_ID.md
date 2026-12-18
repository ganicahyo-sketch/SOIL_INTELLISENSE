# Validasi source Soil-IntelliSense Android v1.5.1

- Preflight native source: 84 checks dan 6 file XML lulus.
- Model agronomi: 18 numerical/source assertions lulus.
- Kalibrasi: 10 assertions pipeline lulus.
- Protokol: request FC04/FC03, CRC16 Modbus, response 21 byte, mapping 8 register, fragmentasi/noise, split 4+4 dan validasi pH lulus.
- Kelas `Ch34xSerialSession.kt` dan parser protokol terkompilasi dengan Kotlin compiler terhadap stub tanda tangan API Android/USB-serial untuk pengecekan sintaks/API call.

**Belum dilakukan:** Gradle `assembleDebug` tidak dapat dijalankan karena Android SDK dan Gradle tidak tersedia pada lingkungan ini. Tidak ada uji fisik pada Soil Meter/ponsel OTG di sini. Status RX yang berhasil pada perangkat belum terverifikasi.
