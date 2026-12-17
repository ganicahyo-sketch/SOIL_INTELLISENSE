# Interpretasi PWP, kapasitas lapang, dan ambang stres komoditas

## Pembedaan istilah

- **PWP (permanent wilting point / titik layu permanen)** adalah keadaan hidraulik tanah pada potensial matrik yang sangat rendah (umumnya sekitar −1500 kPa). Nilai kadar air volumetrik pada PWP dipengaruhi tekstur dan struktur tanah; bukan angka 0% pada keluaran sensor dan bukan nilai tetap yang ditentukan oleh jenis tanaman.
- **FC (field capacity / kapasitas lapang)** adalah kadar air tanah setelah air gravitasi berlebih mengalir. FC juga merupakan sifat tanah dan kedalaman pengamatan.
- **AWC relatif** adalah indeks ternormalisasi di antara PWP dan FC: 0% pada batas PWP dan 100% pada FC. Angka 0% tersebut berarti tidak ada lagi air tersedia pada rentang FC–PWP; bukan berarti kelembapan sensor atau kadar air volumetrik sama dengan nol.
- **Ambang stres/irigasi tanaman** berada sebelum PWP dan dapat berbeda menurut komoditas, kedalaman akar, fase pertumbuhan, tekstur tanah, dan iklim. Ambang ini tidak boleh disebut sebagai PWP.

## Ambang kerja yang digunakan Soil-IntelliSense

Angka berikut adalah referensi awal untuk kelas kelembapan dan keputusan irigasi, bukan pengganti pengukuran kurva retensi air tanah atau kalibrasi sensor di setiap lahan.

| Komoditas | Awal irigasi / ambang stres kerja | Zona sangat rendah | Awal optimal |
|---|---:|---:|---:|
| Kelapa | sekitar 50% AWC tersisa | 25% AWC | 75% AWC |
| Kelapa sawit | sekitar 50% AWC tersisa | 25% AWC | 75% AWC |
| Kakao | sekitar 67% AWC tersisa | 33% AWC | 85% AWC |

- Kelapa: rujukan CROPWAT kelapa memakai Management Allowable Depletion (MAD) sekitar 0,50 sebagai masukan perhitungan interval irigasi.
- Kelapa sawit: studi pemodelan melaporkan indikasi stres ketika air tersedia tersisa sekitar 50% dan respons stomata pada rentang sekitar 40–50% AWC.
- Kakao: rujukan FAO menyatakan kakao dapat mengalami stres saat air tersedia turun di bawah kira-kira dua pertiga rentang FC–PWP.

Batas sangat rendah dan awal optimal di atas adalah zona operasional aplikasi; keduanya harus disesuaikan bila tersedia data tanah, akar, iklim, atau hasil pengamatan lapangan yang lebih baik.

## Cara kalibrasi sensor

1. Ambil pembacaan **sensor mentah** pada tanah yang sama saat PWP dan saat FC. Gunakan metode laboratorium/rujukan yang sesuai untuk menetapkan kondisi PWP dan FC.
2. Jangan memasukkan angka 0 sebagai pembacaan PWP kecuali sensor memang membaca 0 pada kondisi tanah PWP. Nilai sensor mentah pada PWP bisa saja 12%, 25%, 38%, atau nilai lain, bergantung sensor dan tanah.
3. Soil-IntelliSense mengubah rentang sensor PWP–FC menjadi indeks AWC relatif 0–100%. Ambang stres setiap komoditas kemudian dipetakan balik ke rentang mentah sensor.
4. Model dua titik ini menganggap respons sensor linier pada rentang PWP–FC. Bila sensor/tanah menunjukkan respons nonlinier, tambahkan titik kalibrasi dan gunakan model yang divalidasi terhadap kadar air rujukan.
5. Kalibrasi harus mengacu pada tekstur tanah, kedalaman, dan pemasangan sensor yang sama. Untuk lahan berbeda, perlu profil kalibrasi terpisah agar hasil tidak dianggap universal.

## Batasan

Ambang komoditas merupakan acuan manajemen air. PWP sendiri tetap properti tanah. Jangan mengganti PWP dengan ambang irigasi tanaman karena keduanya mewakili konsep yang berbeda.
