# Validasi source Soil-IntelliSense Android v1.5.7

## Perubahan diuji
- Detail mengambil pengukuran historis yang dipilih pada Analisis & Pupuk.
- EC dari rekaman `dS/m` dikonversi menjadi `µS/cm` (×1.000) untuk grafik dan perbandingan; data asli tidak diubah.
- Laporan PDF dapat memilih pengukuran historis dari seluruh lahan; CSV tetap mengekspor semua riwayat.
- Versi aplikasi 1.5.7 / versionCode 162 diselaraskan.

## Pengujian source
- Preflight: 91 pemeriksaan source dan 6 XML lulus.
- Uji agronomi: 18 assertions lulus.
- Uji protokol Modbus: FC04/FC03, CRC, mapping 8 register, fragmented/noisy RX dan fallback lulus.
- Uji matematika kalibrasi: 10 assertions lulus.

## Batas
APK tidak dikompilasi pada lingkungan ini karena Android SDK/Gradle tidak tersedia. Tidak ada uji perangkat Android atau sensor USB fisik pada rilis source ini. Jalankan GitHub Actions untuk membangun APK dan lakukan uji lapangan setelah instalasi.
