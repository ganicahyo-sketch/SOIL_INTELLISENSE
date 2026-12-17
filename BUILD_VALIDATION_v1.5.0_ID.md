# Validasi source Soil-IntelliSense Android v1.5.0

## Hasil

- Preflight source: 87 pemeriksaan lulus; 6 file XML valid.
- Model agronomi: 18 assertion numerik/source lulus.
- Parser protokol: perintah polling 48 byte, delapan nilai sensor, scaling, validasi pH, fragmentasi, frame berurutan dan sinkronisasi setelah noise lulus.
- Kalibrasi: 10 pemeriksaan mencakup linear dua titik, PWP–FC, buffer pH, EC kedua satuan, fertility, nilai di luar domain, kalibrasi nonaktif dan output tidak valid lulus.
- Transport USB vendor: mock Android USB menguji interface FF/01/02, nilai control 9600 baud, timeout 500 ms, 8-N-1, 20 UsbRequest ×32 byte, 48-byte TX timeout 10 detik, respons 19 byte melalui requestWait dan antrean ulang.

## Batas validasi

Lingkungan ini tidak memiliki Android SDK maupun Gradle executable, sehingga APK belum dikompilasi di sini. Tidak ada perangkat Soil Meter + ponsel OTG fisik yang tersedia untuk memvalidasi RX elektrik. Simulasi transport memastikan alur API Android dan nilai parameter di source, tetapi bukan bukti bahwa unit fisik sudah merespons. Build akhir tetap dilakukan melalui GitHub Actions; uji fisik dianggap berhasil hanya ketika diagnostik menampilkan RX byte lebih dari nol dan frame valid terus bertambah.
