# Soil-IntelliSense — klasifikasi EC pada aplikasi native

Implementasi klasifikasi EC berada pada `SoilScience.ecClass()` di source Kotlin native. Aplikasi menormalkan EC ke µS/cm (nilai dS/m dikalikan 1.000), lalu membandingkan pengukuran dengan riwayat EC yang memiliki unit sama.

Klasifikasi relatif hanya ditampilkan setelah tersedia sekurang-kurangnya 10 rekaman EC yang sebanding. Persentil relatif dibagi menjadi lima kelompok: sangat rendah, rendah, sedang, tinggi, dan sangat tinggi. Kelompok sangat rendah/rendah diberi label `kurang subur`, sedang `subur`, dan tinggi/sangat tinggi `sangat subur`, disertai peringatan pemeriksaan salinitas bila EC tinggi.

Interpretasi mengikuti asumsi operasional bahwa EC menggambarkan total ion terlarut yang dominan berasal dari ion hara. EC tidak mengidentifikasi unsur tertentu dan tidak menggantikan analisis N, P, K atau pemeriksaan salinitas. Perbandingan harus menggunakan metode, satuan, kondisi sampel, serta kalibrasi yang konsisten.
