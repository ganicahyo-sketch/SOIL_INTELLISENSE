# Petunjuk menerapkan Soil-IntelliSense Android v1.5.1

1. Ekstrak seluruh isi overlay v1.5.1 ke root repository GitHub `SOIL_INTELLISENSE`, pertahankan struktur folder dan izinkan file diperbarui.
2. Commit dan push ke branch `main`.
3. Jalankan workflow `Build Soil-IntelliSense Android v1.5.1 (Modbus USB serial)` pada GitHub Actions.
4. Pastikan job test dan `:app:assembleDebug` berhasil.
5. Unduh artifact `Soil-IntelliSense-Android-v1.5.1` dan instal APK hasil build.
6. Sambungkan sensor menggunakan OTG; pada Diagnostik USB periksa Serial TX, Serial RX, HEX RX dan `Respons Modbus CRC valid`.

APK belum dibangun di lingkungan pengembangan ini dan hardware belum diuji di sini. Jangan mengganti APK yang sedang digunakan sampai workflow selesai dan file APK berhasil dihasilkan.
