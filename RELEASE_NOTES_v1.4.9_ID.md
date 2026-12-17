# Soil-IntelliSense Android v1.4.9 — perbaikan worker polling USB

## Gejala yang ditangani

Perangkat USB dapat terdeteksi dan port dapat terbuka, tetapi layar tetap menunggu polling / tidak menerima data. Pada implementasi sebelumnya, status worker baca serial dikendalikan oleh satu `AtomicBoolean` global. Ketika sesi USB lama sedang menyelesaikan `bulkTransfer` setelah disconnect, sesi baru dapat gagal menjadwalkan worker karena flag global masih `true`.

## Perubahan

- Worker polling sekarang terikat pada identitas `WchCh34xUsbSession`, bukan flag global lintas sesi.
- Worker lama tidak dapat mencegah worker sesi baru dijalankan atau menghapus status worker sesi baru.
- Polling pertama dikirim segera setelah port terbuka; setelah itu perintah vendor 48-byte dikirim tiap satu detik.
- Ada tombol **Kirim polling sekarang** di menu Ukur dan Sensor untuk meminta polling ulang tanpa memutus kabel.
- Diagnostik membedakan jumlah percobaan TX, TX sukses 48/48 byte, TX gagal, timeout RX, byte RX, frame valid, dan status worker.
- Status tidak lagi berhenti pada kalimat umum “menunggu polling”. Aplikasi menyatakan secara eksplisit apakah worker aktif, TX berhasil, TX gagal, RX nol, atau RX belum membentuk frame 19-byte.
- Tidak mengubah protokol vendor menjadi Modbus dan tidak menambah alamat register buatan.

## Protokol sensor

Perintah polling tetap 48 byte dan payload respons yang diturunkan dari APK vendor tetap 19 byte. Tidak ada peta register Modbus pada alur ini. Offset respons serta konversi delapan parameter tetap dipertahankan.

## Versi aplikasi

- `versionName`: `1.4.9`
- `versionCode`: `154`
- `applicationId`: `id.ac.uns.soilintellisense`

## Validasi

Workflow GitHub Actions menjalankan preflight, model agronomi, parser protokol, pengujian kalibrasi, simulasi WCH USB, lalu `:app:assembleDebug`. Simulasi transport bukan pengganti uji fisik dengan sensor dan ponsel OTG.
