package com.echelon.eve.plan.planets

import com.echelon.eve.core.model.Pilot

/** Fixed colonies for the Planets goldens and the screen helpers' tests. */
object PlanetsFixtures {
    const val NOW = 1_795_000_000_000L
    private const val H = 3_600_000L

    val names = PlanetsNames(
        systems = mapOf(30000142L to ("Jita" to 0.946), 30002813L to ("Tama" to 0.3), 30000144L to ("Perimeter" to 0.95)),
        types = mapOf(2267L to "Base Metals", 2073L to "Microorganisms", 2268L to "Aqueous Liquids", 2309L to "Ionic Solutions", 2272L to "Heavy Metals"),
    )

    val barren = Colony(40009081, type = "barren", name = "Barren", system = 30000142, level = 4, pinCount = 14, factories = 3, links = 12,
        ext = listOf(Extractor(2267, heads = 8, end = NOW + 52 * H, perHour = 6_420.0, state = ExtractorState.Ok), Extractor(2073, heads = 6, end = NOW + 40 * H, perHour = 3_110.0, state = ExtractorState.Ok)),
        worst = ExtractorState.Ok, perHour = 9_530.0, hasRates = true, storage = ColonyStorage(12_000.0, 7_260.0, 0.605), updated = NOW - 30 * H)
    val lava = Colony(40009087, type = "lava", name = "Lava", system = 30002813, level = 5, pinCount = 11, factories = 2, links = 9,
        ext = listOf(Extractor(2272, heads = 10, end = NOW - 5 * H, state = ExtractorState.Expired), Extractor(2268, heads = 4, end = NOW + 7 * H, perHour = 1_900.0, state = ExtractorState.Soon)),
        worst = ExtractorState.Expired, perHour = 1_900.0, hasRates = true, storage = ColonyStorage(12_000.0, 11_040.0, 0.92), updated = NOW - 52 * H)
    val storm = Colony(40009102, type = "storm", name = "Storm", system = 30000144, level = 3, pinCount = 7, factories = 1, links = 5,
        ext = listOf(Extractor(2309, heads = 6, end = NOW + 19 * H, perHour = 2_480.0, state = ExtractorState.Soon)),
        worst = ExtractorState.Soon, perHour = 2_480.0, hasRates = true, storage = ColonyStorage(500.0), updated = NOW - 3 * H)
    val gas = Colony(40009110, type = "gas", name = "Gas", system = 30000144, level = 1, pending = true, updated = NOW - 40_000)

    val data = PlanetsData(listOf(
        PilotColonies(Pilot.Fiofka, PlanetsSource.Own, listOf(lava, barren), null),
        PilotColonies(Pilot.Decxus, PlanetsSource.Wing, listOf(storm, gas), null),
    ), NOW)

    val notes = PlanetsData(listOf(
        PilotColonies(Pilot.Fiofka, PlanetsSource.Own, emptyList(), "Fiofka has not allowed Echelon to read planetary colonies. Reconnect them in Settings to grant it."),
        PilotColonies(Pilot.Decxus, PlanetsSource.None, emptyList(), "Decxus’s colonies are not shared with the wing."),
    ), NOW)
}
