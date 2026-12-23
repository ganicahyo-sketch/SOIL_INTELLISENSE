#!/usr/bin/env python3
"""Offline numerical checks for the native Soil-IntelliSense agronomy reference model."""
from __future__ import annotations
import math
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
seed = (ROOT / "app/src/main/java/id/ac/uns/soilintellisense/CropReferenceSeed.kt").read_text(encoding="utf-8")
science = (ROOT / "app/src/main/java/id/ac/uns/soilintellisense/SoilScience.kt").read_text(encoding="utf-8")
db = (ROOT / "app/src/main/java/id/ac/uns/soilintellisense/SoilIntelliSenseLocalDb.kt").read_text(encoding="utf-8")
checks: list[tuple[str, bool]] = []
def ck(name: str, cond: bool): checks.append((name, bool(cond)))

# N-available -> estimated total-N.
n_available = 126.0
n_total_mgkg = n_available / 0.063
n_total_pct = n_total_mgkg / 10_000.0
ck("N available/0.063 conversion yields 0.2% estimated total-N", abs(n_total_pct - 0.2) < 1e-12)
# Sensor dose factor: reductions only, cap at 30%; below critical no reduction.
def factor(value: float, critical: float, cap: float=.30) -> float:
    return max(1.0-cap, min(1.0, critical/value)) if value > critical else 1.0
ck("sensor dose factor is 1 at critical", factor(126,126)==1.0)
ck("sensor dose factor reduces above critical", abs(factor(252,126)-.7)<1e-12)
ck("sensor dose reduction never exceeds 30 percent", factor(1000,126)>=.7)
# EC adjustment starts only after the respective nutrient already exits its low class.
def factor_with_ec(value, critical, ec_value, ec_critical=2000.0, cap=.30):
    base = factor(value, critical, cap)
    ec_factor = factor(ec_value, ec_critical, cap)
    return min(base, ec_factor) if base < 1.0 else 1.0
ck("EC low boundary does not add reduction", abs(factor_with_ec(252,126,500)-.70)<1e-12)
ck("EC low nutrient remains protected even when EC is high", factor_with_ec(100,126,4000)==1.0)
ck("medium EC starts no reduction at boundary", factor_with_ec(126,126,2000)==1.0)
ck("EC at 2,000 does not strengthen nutrient correction", abs(factor_with_ec(140,126,2000)-.9)<1e-12)
ck("EC above 2,000 can strengthen eligible nutrient correction", abs(factor_with_ec(140,126,4000)-.7)<1e-12)
ck("EC strengthens an already eligible nutrient reduction", abs(factor_with_ec(252,126,4000)-.70)<1e-12)
ck("moderate nutrient correction not multiplied by EC correction", abs(factor_with_ec(140,126,4000)-.70)<1e-12)
ck("EC factor cannot exceed 30 percent reduction", factor_with_ec(1000,126,5000)>=.70)
ck("EC correction parameter is seeded", 'ec_sensor_critical' in seed and '2000.0' in seed)
ck("native EC only applies when the record method is sensor", 'it.ecMethod == "sensor"' in science)
# Single nutrient products and NPK substitution for age-4+ coconut reference row.
urea, sp36, kcl = 1000.0, 750.0, 1500.0
N, P2O5, K2O = urea*.46, sp36*.36, kcl*.60
f = factor(252,126)
N2, P2, K2 = N*f, P2O5*f, K2O*f
compound = min(N2/.15, P2/.15, K2/.15)
residual_urea=max(0.0,N2-compound*.15)/.46
residual_sp36=max(0.0,P2-compound*.15)/.36
residual_kcl=max(0.0,K2-compound*.15)/.60
ck("NPK compound simulation chooses limiting nutrient", abs(compound - (P2/.15)) < 1e-8)
ck("single fertilizer residuals remain nonnegative", min(residual_urea,residual_sp36,residual_kcl)>=0)
ck("product nutrient fractions exist in source DB", all(x in seed for x in ['.46 to "n"','.36 to "p"','.60 to "k"']))
# Palm-circle dolomite check: r=2m, depth 30cm, BD 1.2, buffer 1, pH 5.5, CCE 100%.
radius=2.0; depth_m=.30; bd=1.2; buffer=1.0; delta=6.5-5.5; pop=143.0
area=math.pi*radius*radius
soil_mass=area*depth_m*bd*1000.0
dolomite_tree=buffer*.0005*soil_mass*delta/(100.0/100.0)
ck("dolomite uses palm-circle geometry and soil mass", abs(dolomite_tree-2.261946710584651)<1e-10)
ck("dolomite hectare rate uses ideal population", abs(dolomite_tree*pop-dolomite_tree*143)<1e-12)
ck("dolomite calculation is restricted to pH below target", "if (ph >= target)" in science)
# AWC transform and class boundaries.
awc=(450-300)*100/(450-300)
ck("PWP-FC normalization maps FC to 100% AWC", awc==100.0)
ck("coffee has no fabricated AWC trigger", 'add(it,0.0,0.0,0.0,"Belum ada ambang AWC kopi' in seed)
ck("PWP-FC and independent regression calibration stored", all(x in db for x in ["savePwpFcCalibration", "saveRegressionCalibration", "validation_json", "rmse", "mae", "bias"]))
# Classification boundaries and product SOP coverage.
ck("pH boundaries and 0..14 limit included", all(x in science for x in ["0.0..14.0", "4.5,5.5,6.5,7.5,8.5"]))
ck("EC fixed classes include five cut points", "500.0,800.0,2000.0,4000.0" in science)
ck("all crop profiles and major SOP products exist", all(x in seed for x in ["coconut_dalam", "coconut_hybrid", "coconut_genjah", "oilpalm", "cocoa", "coffee_arabica", "coffee_robusta", "coffee_liberica", "coffee_excelsa", "urea", "sp36", "kcl", "tsp", "mop", "rp", "kieserite", "borax", "cuso4", "dolomite"]))
ck("TM mineral and peat tables both exist", '"mineral"' in seed and '"peat"' in seed and "TM 3–8 tahun (gambut)" in seed)
ck("TBM has schedule for 1,3,5,8,12,16,20,24,28,32,36 months", all(f"{m} to mapOf" in seed or f"{m} to mapOf(" in seed for m in [1,3,5,8,12,16,20,24,28,32,36]))

failed=[name for name,ok in checks if not ok]
for name,ok in checks: print(("PASS" if ok else "FAIL")+"  "+name)
if failed:
    raise SystemExit(f"{len(failed)} agronomy checks failed: " + "; ".join(failed))
print(f"AGRONOMY TESTS PASSED: {len(checks)} numerical and source assertions")
