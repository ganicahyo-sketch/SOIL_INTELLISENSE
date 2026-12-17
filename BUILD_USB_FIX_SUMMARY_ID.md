# Ringkasan perbaikan USB Soil-IntelliSense Android v1.4.8

- Tidak menggunakan Modbus register map. Perintah vendor 48 byte dan respons 19 byte diverifikasi terhadap APK Soil Detector 1.0.2-2.
- Transport native mengharuskan interface WCH serial `FF/01/02` serta endpoint Bulk IN/OUT, sesuai pemilihan interface di driver vendor.
- CH34x diinisialisasi ke 9600 baud, 8-N-1, tanpa flow control.
- Buffer RX 128 byte mengikuti thread pembaca aplikasi vendor.
- Status menampilkan tahap izin, pembukaan interface, TX, RX, frame valid, HEX RX terakhir, PID, descriptor interface, dan error terakhir.
- Scan OTG saat startup diulang beberapa kali; permintaan izin otomatis berakhir dengan pesan retry setelah 30 detik.
- Uji simulasi transport menguji pemilihan interface, inisialisasi, TX/RX, pelepasan interface, dan kegagalan saat descriptor interface salah.

Pengujian di komputer tidak membuktikan RX fisik dari meter. Jalankan GitHub Actions untuk build APK dan uji dengan HP/OTG/meter yang sebenarnya. Bila masih gagal, kirim screenshot bagian Diagnostik USB sesuai `docs/USB_DIAGNOSTICS_GUIDE_ID.md`.
