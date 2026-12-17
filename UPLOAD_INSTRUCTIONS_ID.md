# Petunjuk menerapkan perbaikan Soil-IntelliSense v1.4.7

## Cara paling aman: patch overlay
1. Unduh `Soil-IntelliSense_GitHub_UI_USB_AutoFix_Overlay_v1.4.7.zip`.
2. Ekstrak isi ZIP ke root repository `SOIL_INTELLISENSE` (bukan ke subfolder baru), dan izinkan replace file ketika diminta.
3. Pastikan path file tetap sama seperti di ZIP, lalu commit dan push ke branch `main`.
4. GitHub Actions akan menjalankan workflow `Build Soil-IntelliSense Android v1.4.7 (Full Native USB)`.
5. Setelah semua tahap termasuk `:app:assembleDebug` berhasil, unduh artifact `Soil-IntelliSense-Android-v1.4.7`.

File yang diubah overlay:
- `app/src/main/java/id/ac/uns/soilintellisense/MainActivity.kt`
- `app/src/main/java/id/ac/uns/soilintellisense/SoilScience.kt`
- `app/src/main/java/id/ac/uns/soilintellisense/SensorCalibrationMath.kt` (file baru)
- `app/build.gradle.kts`
- `.github/workflows/build-apk.yml`
- `tools/preflight.py`
- `tools/SensorCalibrationMathTest.kt` (file baru)
- `tools/test_sensor_calibration_math.sh` (file baru)
- `README.md`
- `NATIVE_PORT_STATUS.md`
- `NATIVE_PORT_PREFLIGHT.txt`
- `AGRONOMY_MODEL_TEST.txt`
- `USB_PROTOCOL_TEST.txt`
- `CALIBRATION_PIPELINE_TEST.txt` (file baru)
- `RELEASE_NOTES_v1.4.7_ID.md` (file baru)
- `COMPILE_FIX_VALIDATION.txt`
- `docs/CALIBRATION_PIPELINE_AUDIT_v1.4.7.md` (file baru)

Application ID tidak diubah: `id.ac.uns.soilintellisense`. versionCode naik ke 152 dan versionName menjadi 1.4.7.

## Catatan build dan instalasi
Paket ini adalah source fix, bukan APK yang sudah dibangun. Build Gradle Android penuh belum dijalankan di lingkungan ini karena Android SDK/Gradle tidak tersedia. Hasil APK hanya boleh dianggap siap setelah GitHub Actions lulus sampai tahap compile dan upload artifact.

Apabila APK sebelumnya ditandatangani dengan key yang berbeda, Android dapat menolak update langsung. Jangan menghapus aplikasi lama sebelum memastikan apakah perlu mempertahankan database lokalnya.

## Catatan perangkat USB
Halaman Ukur akan menampilkan delapan kolom setelah meter mengirim frame yang berhasil diparse. USB terdeteksi/terhubung saja belum membuktikan ada data serial yang diterima. Jika status tetap "menunggu respons sensor", perlu pemeriksaan VID/PID aktual, izin USB, baud/parity/stop bits, dan frame yang dikirim oleh revisi meter fisik.
