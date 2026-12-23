#!/usr/bin/env python3
"""Reference calculations for the Kotlin planting geometry calculator."""
import math

def estimate(area_ha, row, inrow, effective=85, survival=90, reserve=10, pattern="rectangular"):
    assert area_ha >= 0 and row > 0 and inrow > 0
    assert 1 <= effective <= 100 and 1 <= survival <= 100 and 0 <= reserve <= 50
    effective_area = area_ha * 10000 * effective / 100
    factor = math.sqrt(3) / 2 if pattern == "triangular" else 1
    holes = math.floor(effective_area / (row * inrow * factor))
    established = math.floor(holes * survival / 100)
    seedlings = math.ceil(holes * (1 + reserve / 100))
    density = 10000 / (row * inrow * factor)
    return holes, established, seedlings, effective_area, density

# Cabai rawit: 1 ha, 60 x 70 cm, 85% effective land, 90% stand, 10% reserve.
a = estimate(1, .60, .70)
assert a[0] == 20238 and a[1] == 18214 and a[2] == 22262
assert round(a[4]) == 23810
# Durian: 1.5 ha at 10 x 10 m, 90% effective area.
b = estimate(1.5, 10, 10, 90, 95, 5)
assert b[0] == 135 and b[1] == 128 and b[2] == 142
# Zero area should return zero plants without division by zero.
assert estimate(0, 1, 1)[0:3] == (0, 0, 0)
# Coconut 9 x 9 m triangular pattern: about 142.5 palms/ha before effective-area deduction.
c = estimate(1, 9, 9, 100, 95, 0, "triangular")
assert c[0] == 142 and math.floor(c[4]) == 142
print("PLANTING MATH TESTS PASSED: 4 scenarios, including rawit, orchard and triangular plantation")
