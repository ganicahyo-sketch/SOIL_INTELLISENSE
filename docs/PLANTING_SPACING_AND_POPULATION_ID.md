# Basis jarak tanam dan estimasi populasi

## Rujukan
1. Kementerian Pertanian, *Pedoman Statistik Pertanian Hortikultura (SPH) 2021*, Lampiran 2: jarak tanam, populasi dan umur panen sayuran semusim, buah semusim, serta tanaman buah tahunan. Rujukan digital: https://sipedas.pertanian.go.id/sph2021/01_Buku_pedum_Hortikultura_2021.pdf
2. Kementerian Pertanian, *Angka Tetap Hortikultura 2021*, tabel konversi jarak tanam dan populasi buah/sayuran tahunan.
3. Rujukan melon/semangka menggunakan SPH 2021; data melon 60×70 cm, 16–18 ribu tanaman/ha; semangka 85×300 cm, 3–5 ribu tanaman/ha; blewah 60×70 cm, 16–18 ribu tanaman/ha.

## Rumus
- Pola persegi/persegi panjang: kepadatan teoritis = 10.000 / (jarak antarbaris × jarak dalam baris).
- Pola segitiga/hexagonal: kepadatan teoritis = 10.000 / (jarak antarbaris × jarak dalam baris × 0,866).
- Luas efektif (m²) = luas lahan (ha) × 10.000 × persentase luas efektif / 100.
- Titik tanam = floor(luas efektif / (jarak antarbaris × jarak dalam baris)).
- Perkiraan tanaman hidup = floor(titik tanam × persentase hidup / 100).
- Kebutuhan benih/bibit = ceil(titik tanam × (1 + persentase cadangan / 100)).

## Interpretasi
Persentase luas efektif mengakomodasi jalan, parit, saluran, pematang, bangunan, headland, dan area yang tidak ditanami. Persentase tanaman hidup adalah skenario keberhasilan hidup setelah tanam, bukan faktor koreksi kepadatan geometri. Cadangan bibit adalah tambahan untuk penyulaman/seleksi.

Jarak tanam default merupakan titik awal. Pengguna wajib menyesuaikan varietas/klon, vigor batang bawah, pola bedengan, lebar parit, mulsa, ajir/para-para, arah barisan, kemiringan, kontur, pola tumpangsari, serta standar dinas/SOP wilayah. Populasi untuk pisang, nanas, dan salak dihitung sebagai rumpun; jumlah anakan/batang produktif per rumpun merupakan parameter terpisah.

Untuk komoditas baru yang hanya memiliki profil jarak/populasi, tidak disediakan dosis pupuk otomatis. Dosis pupuk tidak boleh dipinjam dari komoditas lain tanpa validasi agronomi.
