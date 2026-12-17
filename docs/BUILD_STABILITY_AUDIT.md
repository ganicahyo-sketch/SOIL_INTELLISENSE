# Audit stabilitas build Android Soil-IntelliSense v1.4.1

## Konfigurasi toolchain yang dikunci

| Komponen | Versi | Alasan |
|---|---:|---|
| JDK | 17 | Baseline yang disyaratkan Android Gradle Plugin 8.x. |
| Android Gradle Plugin | 8.7.2 | Sesuai dengan Gradle 8.9; minimum Gradle untuk AGP 8.7 adalah 8.9. |
| Kotlin Gradle Plugin | 2.1.21 | Matriks kompatibilitas Kotlin mencantumkan dukungan sampai AGP 8.7.2 dan Gradle 8.12.1. |
| Gradle | 8.9 | Tepat pada minimum resmi AGP 8.7, menghindari pasangan versi yang tidak selaras. |
| Android SDK | 35 | Cocok dengan compileSdk dan targetSdk proyek. |
| Android Build Tools | 35.0.0 | Digunakan untuk proses build dan pemeriksaan identitas APK via `aapt`. |

Referensi kompatibilitas:
- Kotlin Gradle Plugin: https://kotlinlang.org/docs/gradle-configure-project.html
- Android Gradle Plugin / Gradle compatibility: https://developer.android.com/build/releases/about-agp

## Dependensi

- Semua versi dependensi AndroidX dan Material dipatok secara eksplisit di `app/build.gradle.kts`.
- USB serial driver memakai `com.github.mik3y:usb-serial-for-android:3.8.1` melalui JitPack.
- JitPack dibatasi ke group `com.github.mik3y` agar tidak dipakai untuk mencari semua dependensi AndroidX.
- Koordinat/library release: https://github.com/mik3y/usb-serial-for-android/releases

## Perbaikan kode yang dilakukan

1. Menghapus referensi pemilik/akun repository personal dari dokumentasi source.
2. Menyamakan konfigurasi AGP, Kotlin Gradle Plugin, Gradle, JDK, dan SDK pada satu kombinasi yang kompatibel.
3. Memusatkan permintaan izin USB dan lifecycle koneksi pada launcher native `MainActivity`; tidak ada `FullAppActivity` atau WebView pada runtime versi native ini.
4. Menambahkan penanganan izin USB Android berdasarkan versi OS dan aksi USB khusus Soil-IntelliSense.
5. Menutup `UsbDeviceConnection` dengan aman bila driver ditemukan tetapi tidak mempunyai port serial.
6. Memisahkan pembacaan dan penulisan USB serta memastikan operasi tulis memakai sesi port yang sama, sehingga antrean lama tidak berpindah ke koneksi USB baru setelah reconnect.
7. Mempertahankan USB Host sebagai fitur opsional agar perangkat Android yang hanya memakai gateway ESP32/Wi-Fi tetap dapat memasang aplikasi.
8. Menambahkan `tools/preflight.py` untuk memeriksa XML, package ID, versi, dependency, manifest, dan kontrak USB sebelum build.
9. Workflow GitHub Actions melakukan resolusi dependensi, build `assembleDebug`, pemeriksaan package ID hasil APK, pembuatan checksum SHA-256, dan unggah artifact.

## Hasil pemeriksaan pada paket source

- `tools/preflight.py`: 20 pemeriksaan lulus.
- AndroidManifest dan dua resource XML: valid.
- GitHub Actions YAML: dapat diparse dan mempunyai job build.
- Pencarian source: tidak menemukan referensi nama akun/repository personal yang diminta dihapus.
- Pemeriksaan sintaks Kotlin: tidak menemukan diagnostic sintaks seperti `expecting` atau `unexpected tokens`.

## Batas verifikasi

Build Android penuh belum dapat dijalankan pada mesin penyusunan source ini karena Android SDK dan Gradle tidak terpasang, dan koneksi DNS ke distribusi Gradle tidak tersedia. Karena itu, hasil pemeriksaan di atas bukan bukti APK sudah berhasil dikompilasi. Konfirmasi akhir adalah workflow GitHub Actions yang berhasil menyelesaikan dependency resolution dan `:app:assembleDebug`.

Workflow menghasilkan APK debug-signed agar bisa dipasang untuk pengujian. Untuk update aplikasi yang sudah terpasang tanpa uninstall, APK harus ditandatangani dengan private keystore yang sama seperti instalasi sebelumnya. Paket ini tidak mengandung private signing key.
