# Ringkasan pencocokan USB vendor — v1.5.0

Perbedaan penting pada transport lama v1.4.8/v1.4.9 adalah penggunaan divisor generik dan pembacaan RX dengan bulkTransfer berulang. Bytecode APK referensi memperlihatkan nilai kontrol WCH untuk baud 9600 dan antrean `UsbRequest` asinkron. Source v1.5.0 kini memakai nilai tersebut serta arsitektur dua worker: timer TX dan reader requestWait berjalan paralel.

Verifikasi saat ini mencakup bytecode vendor, uji Kotlin host-side, source preflight, model agronomi, kalibrasi dan parser frame. **Belum ada validasi dengan sensor fisik/ponsel OTG**, sehingga RX hardware belum boleh dinyatakan berhasil sebelum hasil Diagnostik USB menunjukkan byte RX dan frame valid.
