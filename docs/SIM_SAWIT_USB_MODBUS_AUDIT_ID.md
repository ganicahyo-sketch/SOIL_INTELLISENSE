# Audit USB berdasarkan APK SIM_SAWIT v1.5.31

## Ringkasan

APK `SIM_SAWIT_V1531.apk` yang diunggah memuat kelas `id.turus.stasiuncuaca.UsbSoilMeter` dan driver `com.hoho.android.usbserial.driver.Ch34xSerialDriver`. Metode pembacaannya adalah serial Modbus RTU. Temuan ini berbeda dari `Soil_Detector_1.0.2-2(1).apk` yang sebelumnya diperiksa dan mempunyai protokol polling proprietary.

## Jalur serial

1. Enumerasi: `UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)`.
2. Pemilihan: driver yang cocok dengan perangkat USB terdeteksi dan `driver.getPorts().get(0)`.
3. Buka: `usbManager.openDevice(driver.getDevice())`, kemudian `port.open(connection)`.
4. Parameter: `port.setParameters(9600, 8, 1, 0)`, `port.setDTR(true)`, `port.setRTS(true)`.
5. Request baca: `purgeHwBuffers(true, true)`, `write(request, 700)`, lalu `read(buffer, 180)` sampai batas waktu `elapsedRealtime + 1300 ms` atau buffer 96 byte.

## Protokol Modbus

Request FC04 utama (slave/unit 1, start 0, quantity 8):

`01 04 00 00 00 08 F1 CC`

Fallback FC03 full block:

`01 03 00 00 00 08 44 0C`

Urutan fallback APK: FC04 8-register → split FC04 (4 register di awal 0 dan 4 di awal 4) → FC03 8-register → split FC03.

Response full 8 register diharapkan sepanjang 21 byte: unit(1), function(1), byte-count(1=16), payload 16 byte, CRC16 2 byte. Nilai register 16-bit big-endian. CRC Modbus memakai initial `0xFFFF`, polynomial `0xA001`, dan dikirim low byte lebih dahulu.

## Pemetaan

- Register 0: moisture / 10
- Register 1: temperature / 10
- Register 2: EC raw
- Register 3: pH / 10
- Register 4: N
- Register 5: P
- Register 6: K
- Register 7: fertility meter

## Makna diagnostik `TX sukses, RX 0`

`TX sukses` hanya berarti library telah menyelesaikan penulisan request ke port serial. Ini tidak membuktikan perangkat menerima protokol atau membalas. Di v1.5.0 request dan parser yang diharapkan berasal dari APK vendor yang berbeda dari APK contoh. Pada v1.5.1 request Modbus serial di atas digunakan. Jika RX tetap 0 setelah itu, masalah masih di antara port serial/perangkat/konfigurasi fisik atau perbedaan firmware meter; langkah berikutnya adalah menguji request yang sama dengan APK SIM_SAWIT pada meter dan OTG yang sama, lalu membandingkan PID/status.

## Batas bukti

Audit statis membuktikan urutan pemanggilan, nilai request, timeout, pemetaan dan CRC dalam APK contoh. Audit statis tidak membuktikan bahwa semua meter yang dijual sebagai 8-in-1 mempunyai firmware/protokol yang sama. Belum dilakukan uji listrik/USB pada unit fisik pengguna.
