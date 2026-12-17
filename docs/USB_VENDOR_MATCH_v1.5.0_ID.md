# Diagnostik jalur USB cocok vendor — v1.5.0

## Apa yang disamakan

- Interface serial WCH `FF/01/02` dan pasangan Bulk OUT + Bulk IN. Endpoint Bulk IN harus max packet 32 byte, sesuai driver APK vendor.
- Control-transfer baud 9600: request 0x9A/value 0x1312/index 0xD982, lalu request 0x9A/value 0x0F2C/index 0x0004.
- Timeout kontrol 500 ms, flow control NONE, DTR/RTS idle 0x00FF, dan LCR 0x00C3.
- Pool 20 UsbRequest × 32 byte direct buffer, asynchronous `requestWait`, request re-queue, dan TX 48 byte terpisah setiap 1 detik.

## Arti diagnostik

- `TX` bertambah 48 byte/paket, `RX=0`: sisi host sudah menulis perintah ke Bulk OUT, tetapi belum ada completion Bulk IN. Periksa descriptor/perangkat fisik, daya meter, adaptor OTG, dan apakah port sensor sedang dipakai aplikasi lain.
- `RX` bertambah, frame valid belum bertambah: data sudah sampai melalui UsbRequest; periksa HEX dan penyelarasan frame 19 byte.
- `Frame valid` bertambah: parser membentuk frame yang diharapkan, lalu nilai masuk ke jalur kalibrasi dan ditampilkan di Ukur/Pantau.
- `Worker polling vendor` dan `Reader UsbRequest` ditampilkan terpisah sehingga status satu worker tidak menutupi worker lainnya.

## Peta payload

Respons 19 byte: moisture [3..4]/10; temperature [5..6]/10; EC [7..8] µS/cm; pH [9..10]/10; N-tersedia [11..12]; P [13..14]; K [15..16]; fertility meter [17..18]. Tidak ada alamat register Modbus.

## Batas uji

Uji simulasi menguji implementasi Android USB API dengan mock connection dan frame. Uji tersebut bukan jaminan hardware; pada unit fisik harus dipastikan RX aktual masuk dan frame valid bertambah.
