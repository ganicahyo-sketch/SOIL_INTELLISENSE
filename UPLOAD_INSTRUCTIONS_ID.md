# Petunjuk menerapkan Soil-IntelliSense Android v1.5.0

1. Ekstrak file overlay v1.5.0 ke root repository `SOIL_INTELLISENSE`, pertahankan seluruh struktur folder dan izinkan replace file.
2. Commit dan push ke branch `main`.
3. Jalankan workflow `Build Soil-IntelliSense Android v1.5.0 (Full Native USB)` di GitHub Actions.
4. Pastikan tahap `:app:assembleDebug` dan upload artifact berhasil.
5. Unduh artifact `Soil-IntelliSense-Android-v1.5.0`, lalu pasang APK.
6. Dengan meter vendor terhubung, buka `Ukur → Diagnostik USB`. Alur dianggap menerima data hanya jika `RX byte` bertambah dan `Frame 19-byte valid` bertambah; status port terbuka saja bukan bukti data terbaca.

Perubahan inti: `WchCh34xUsbSession.kt`, `MainActivity.kt`, test stub dan transport, preflight, Gradle version, workflow, dan dokumen.

Application ID tetap `id.ac.uns.soilintellisense`. Untuk update-in-place, signing key harus sama dengan APK lama.
