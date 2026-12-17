# Validasi source v1.4.9

- Preflight: 82 pemeriksaan source dan 6 file XML lulus.
- Model agronomi: 18 pemeriksaan numerik/source lulus.
- Protokol USB: perintah vendor 48-byte, delapan field, skala, validasi pH, payload 19-byte, fragmentasi dan sinkronisasi lulus.
- Kalibrasi: 10 pemeriksaan matematis lulus.
- Simulasi transport WCH: pemilihan interface FF/01/02, inisialisasi, TX/RX bulk, pelepasan interface dan penanganan endpoint gagal lulus.

Batas: Android SDK/Gradle tidak tersedia untuk kompilasi lokal dan belum ada uji RX dengan sensor/HP OTG fisik. Gunakan GitHub Actions v1.4.9 untuk kompilasi APK, lalu validasi komunikasi dengan meter fisik.
