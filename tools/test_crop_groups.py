#!/usr/bin/env python3
"""Regression checks for seasonal crop catalog, units and fertilizer reference conversion."""
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
seed = (ROOT / "app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt").read_text(encoding="utf-8")
science = (ROOT / "app/src/main/java/id/ac/uns/soilintellisense/SoilScience.kt").read_text(encoding="utf-8")
main = (ROOT / "app/src/main/java/id/ac/uns/soilintellisense/MainActivity.kt").read_text(encoding="utf-8")
checks = []
def ck(name: str, ok: bool): checks.append((name, bool(ok)))

catalog = {
    "Tanaman Pangan": ["rice_lowland", "soybean", "peanut"],
    "Serealia": ["maize", "sorghum"],
    "Umbi-umbian": ["cassava", "sweetpotato", "potato"],
    "Sayuran": ["chili_red", "chili_rawit", "shallot", "garlic", "cabbage", "tomato", "eggplant", "cucumber", "longbean", "spinach", "water_spinach", "lettuce", "mustard_green", "cauliflower", "broccoli", "carrot", "celery", "scallion", "bitter_gourd", "pumpkin", "paprika", "greenbean", "radish", "chayote"],
    "Tanaman Buah": ["melon", "watermelon", "cantaloupe", "avocado", "durian", "mango", "orange_siam", "guava", "papaya", "banana", "pineapple", "rambutan", "mangosteen", "jackfruit", "snakefruit", "grape", "apple", "longan", "lemon", "starfruit", "soursop", "duku", "dragonfruit", "passionfruit", "water_apple", "sapodilla", "breadfruit", "melinjo", "petai", "jengkol", "orange_pomelo", "orange_keprok", "sweet_orange"],
}
seasonal = [code for group in catalog.values() for code in group if code not in catalog["Tanaman Buah"]] + ["melon", "watermelon", "cantaloupe"]
ck("seasonal catalog includes crop groups and new vegetables", len(seasonal) >= 32 and all(f'"{code}"' in seed for code in seasonal))
ck("new fruit database includes 33 types, including seasonal fruit", len(catalog["Tanaman Buah"]) == 33 and all(f'"{code}"' in seed for code in catalog["Tanaman Buah"]))
ck("chili rawit has a separate crop code and official spacing baseline", '"chili_rawit"' in seed and '"Cabai Rawit"' in seed and '60 × 70 cm' in seed)
ck("vegetable and fruit profiles retain explicit source and usage notes", 'Pedoman Statistik Pertanian Hortikultura (SPH) 2021' in seed and 'Angka Tetap Hortikultura 2021' in seed and 'SOP dosis pupuk spesifik komoditas belum ditambahkan' in seed)
ck("crop groups include perennial/plantation category without removing it", '"Tanaman Perkebunan" to listOf("coconut_dalam"' in seed)
ck("13 crop SOP profiles have seeded fertilizer baselines", all(f'add("{code}"' in seed for code in ["rice_lowland", "soybean", "peanut", "maize", "sorghum", "cassava", "sweetpotato", "potato", "chili_red", "shallot", "garlic", "cabbage", "tomato"]))
ck("all seeded seasonal fertilizer profiles use one-cycle age group", '0.0, 36.0, "Satu musim tanam"' in seed)
ck("ZA is recorded with its nitrogen fraction", 'Triple("za", "ZA 21% N", .21 to "n")' in seed and '"za" -> n += product.gramsPerTreeYear*.21' in science)
ck("kg/ha reference doses convert to grams per plant/cycle", 'kgHa * 1000.0 / population' in seed)
ck("actual population adjustment preserves the original kg/ha rate", 'product.amount * profile.population / actualPopulation' in science)
ck("seasonal dose displays use cycle and hectare-per-season units", all(x in science for x in ['"g/tanaman/siklus"', '"kg/ha/musim"']))
ck("perennial products retain g/tree/year units", '"g/pohon/tahun"' in science)
ck("perennial dolomite geometry is skipped for seasonal crops", 'if (isSeasonalCrop(farm.cropCode)) null else estimateDolomite' in science)
ck("farm dialog accepts seasonal age in months and caps supported SOP age", 'Umur tanaman (bulan sejak tanam)' in main and 'plantAge > 36.0' in main)
ck("farm dialog offers crop category and dependent crop selector", 'val categorySpinner = Spinner(this)' in main and 'fun loadCrops(category: String' in main)
ck("report distinguishes seasonal from annual fertilizer schedule", 'rekomendasi per musim tanam' in main and 'dosePerHaUnit(farm.cropCode)' in main)

failed = [name for name, ok in checks if not ok]
for name, ok in checks:
    print(("PASS" if ok else "FAIL") + "  " + name)
if failed:
    raise SystemExit(f"{len(failed)} crop-group checks failed: " + "; ".join(failed))
print(f"CROP GROUP TESTS PASSED: {len(checks)} source and unit assertions")
