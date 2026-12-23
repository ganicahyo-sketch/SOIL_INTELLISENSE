package id.ac.uns.soilintellisense

import kotlin.math.ceil
import kotlin.math.floor

/** Geometry-based planting estimate. Effective area excludes roads, drains, buildings and headlands. */
internal data class PlantingEstimate(
    val theoreticalPlants: Long,
    val expectedEstablished: Long,
    val seedlingRequirement: Long,
    val effectiveAreaM2: Double,
    val densityPerHa: Double
)

internal object PlantingMath {
    fun defaultSpacing(code: String): Pair<Double, Double> = when (code) {
        "rice_lowland" -> .25 to .25; "soybean" -> .30 to .10; "peanut" -> .40 to .125
        "maize", "sorghum" -> .70 to .20; "cassava" -> 1.0 to 1.0; "sweetpotato" -> 1.0 to .20
        "potato" -> .75 to .33; "chili_red" -> .70 to .70; "chili_rawit" -> .60 to .70
        "shallot", "garlic" -> .20 to .20; "cabbage" -> .50 to .80; "tomato" -> .50 to 1.0
        "eggplant" -> .60 to .75; "cucumber" -> .40 to .60; "longbean" -> .30 to .60
        "spinach", "water_spinach" -> .20 to .20; "lettuce" -> .20 to .25; "mustard_green" -> .50 to .60
        "cauliflower" -> .45 to .60; "broccoli" -> .30 to .60; "carrot" -> .20 to .25
        "celery" -> .25 to .30; "scallion" -> .20 to .25; "bitter_gourd" -> 1.0 to 1.0
        "pumpkin" -> 2.0 to 1.0
        "paprika" -> .50 to .65
        "greenbean" -> .40 to .35
        "radish" -> .30 to .50
        "chayote" -> 1.0 to 2.0
        "melon", "cantaloupe" -> .60 to .70
        "watermelon" -> .85 to 3.0
        "avocado", "durian", "mango", "rambutan", "mangosteen", "jackfruit", "duku" -> 10.0 to 10.0
        "orange_siam" -> 5.0 to 5.0; "guava", "starfruit", "soursop" -> 6.0 to 6.0
        "papaya", "banana", "dragonfruit" -> 3.0 to 3.5; "pineapple" -> .50 to .80
        "snakefruit" -> 2.0 to 2.5; "grape", "passionfruit" -> 2.0 to 5.0
        "apple" -> 3.5 to 3.5; "longan" -> 7.0 to 7.0; "lemon" -> 3.0 to 4.0
        "coconut_dalam" -> 9.0 to 9.0; "coconut_hybrid", "coconut_genjah", "oilpalm" -> 8.0 to 8.0
        "cocoa" -> 3.0 to 3.0; "coffee_arabica", "coffee_robusta", "coffee_liberica", "coffee_excelsa" -> 2.5 to 2.5
        else -> 1.0 to 1.0
    }
    fun densityPerHa(rowSpacingM: Double, inRowSpacingM: Double, pattern: String = "rectangular"): Double {
        require(rowSpacingM > 0.0 && inRowSpacingM > 0.0)
        val geometryFactor = if (pattern == "triangular") kotlin.math.sqrt(3.0) / 2.0 else 1.0
        return 10_000.0 / (rowSpacingM * inRowSpacingM * geometryFactor)
    }

    fun estimate(areaHa: Double, rowSpacingM: Double, inRowSpacingM: Double,
                 effectiveAreaPct: Double = 85.0, establishmentPct: Double = 90.0,
                 reservePct: Double = 10.0, pattern: String = "rectangular"): PlantingEstimate {
        require(areaHa >= 0 && effectiveAreaPct in 1.0..100.0 && establishmentPct in 1.0..100.0 && reservePct in 0.0..50.0)
        val effective = areaHa * 10_000.0 * effectiveAreaPct / 100.0
        val density = densityPerHa(rowSpacingM, inRowSpacingM, pattern)
        val geometryFactor = if (pattern == "triangular") kotlin.math.sqrt(3.0) / 2.0 else 1.0
        val holes = floor(effective / (rowSpacingM * inRowSpacingM * geometryFactor)).toLong()
        val established = floor(holes * establishmentPct / 100.0).toLong()
        val seedlings = ceil(holes * (1.0 + reservePct / 100.0)).toLong()
        return PlantingEstimate(holes, established, seedlings, effective, density)
    }
}
