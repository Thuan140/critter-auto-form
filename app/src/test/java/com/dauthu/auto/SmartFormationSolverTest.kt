package com.dauthu.auto

import com.dauthu.auto.data.RosterEntry
import com.dauthu.auto.model.Element
import com.dauthu.auto.model.Role
import com.dauthu.auto.model.StageId
import com.dauthu.auto.model.TatariFamily
import com.dauthu.auto.model.TatariForm
import com.dauthu.auto.vision.EnemyBoardInfo
import com.dauthu.auto.vision.EnemyLaneInfo
import com.dauthu.auto.vision.SmartFormationSolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartFormationSolverTest {

    private fun makeFamily(id: String, el: Element, role: Role, tiers: Int = 3): TatariFamily =
        TatariFamily(
            familyId = id,
            name = id.replaceFirstChar { it.uppercase() },
            element = el,
            role = role,
            forms = (1..tiers).map { t -> TatariForm("${id}_t$t", "${id}_T$t", t) }
        )

    @Test
    fun elementCounterWheelMatchesInGameRules() {
        assertEquals(1, Element.WATER.matchupAgainst(Element.FIRE))
        assertEquals(1, Element.FIRE.matchupAgainst(Element.GRASS))
        assertEquals(1, Element.GRASS.matchupAgainst(Element.ROCK))
        assertEquals(1, Element.ROCK.matchupAgainst(Element.LIGHTNING))
        assertEquals(1, Element.LIGHTNING.matchupAgainst(Element.WATER))

        assertEquals(-1, Element.GRASS.matchupAgainst(Element.FIRE))
        assertEquals(0, Element.WATER.matchupAgainst(Element.GRASS))
        assertEquals(0, Element.FIRE.matchupAgainst(null))
    }

    @Test
    fun solverRespectsRosterTiersAndPlacesBacklineAoeVariant() {
        val families = listOf(
            makeFamily("fire_tank", Element.FIRE, Role.TANK),
            makeFamily("rock_tank", Element.ROCK, Role.TANK),
            makeFamily("water_guard", Element.WATER, Role.GUARDIAN),
            makeFamily("grass_guard", Element.GRASS, Role.GUARDIAN),
            makeFamily("rock_guard", Element.ROCK, Role.GUARDIAN),
            makeFamily("fire_dps1", Element.FIRE, Role.DPS, 4),
            makeFamily("fire_dps2", Element.FIRE, Role.DPS),
            makeFamily("rock_dps", Element.ROCK, Role.DPS),
            makeFamily("water_dps", Element.WATER, Role.DPS),
            makeFamily("grass_dps", Element.GRASS, Role.DPS),
            makeFamily("light_dps", Element.LIGHTNING, Role.DPS),
            makeFamily("fire_heal", Element.FIRE, Role.HEALER),
            makeFamily("grass_heal", Element.GRASS, Role.HEALER),
            makeFamily("water_sup", Element.WATER, Role.SUPPORT),
            makeFamily("light_sup", Element.LIGHTNING, Role.SUPPORT),
            makeFamily("disabled_unit", Element.FIRE, Role.DPS, 4),
            makeFamily("weak_t1", Element.LIGHTNING, Role.SPECIALIST)
        )

        val roster = families.associate { f ->
            f.familyId to when (f.familyId) {
                "disabled_unit" -> RosterEntry(f.familyId, enabled = false, tier = 4, priority = 3)
                "fire_dps1" -> RosterEntry(f.familyId, enabled = true, tier = 4, priority = 3)
                "weak_t1" -> RosterEntry(f.familyId, enabled = true, tier = 1, priority = 1)
                else -> RosterEntry(f.familyId, enabled = true, tier = 3, priority = 2)
            }
        }

        val enemies = EnemyBoardInfo(
            listOf(
                EnemyLaneInfo(0, listOf(Element.GRASS, Element.ROCK, Element.GRASS)),
                EnemyLaneInfo(1, listOf(Element.GRASS, Element.GRASS, null)),
                EnemyLaneInfo(2, listOf(null, Element.LIGHTNING, Element.LIGHTNING)),
                EnemyLaneInfo(3, listOf(Element.FIRE, null, Element.WATER)),
                EnemyLaneInfo(4, listOf(null))
            )
        )

        val solver = SmartFormationSolver()
        val variants = solver.solveVariants(StageId(17, 6), enemies, families, roster, maxUnits = 15)

        assertTrue("Expected at least 2 distinct tactical variants", variants.size >= 2)

        val v1 = variants[0]
        assertEquals(15, v1.placements.size)
        assertFalse("Disabled unit must never be selected", v1.placements.any { it.familyId == "disabled_unit" })
        assertTrue("T4 Carry fire_dps1 must be selected", v1.placements.any { it.familyId == "fire_dps1" })
        // Variant 1 uses Rows 2..5 (indices 1..4) so Row 1 (index 0) stays empty for AoE clumping
        assertTrue("Variant 1 should keep Row 1 empty for AoE clumping", v1.placements.none { it.row == 0 })
        // Strong Fire Carry should land in one of the Grass-heavy lanes (col 0 or 1)
        val fireCarry = v1.placements.first { it.familyId == "fire_dps1" }
        assertTrue("Fire carry should counter Grass lanes 0 or 1", fireCarry.col in 0..1)
    }

    @Test
    fun solverAppliesWaveflutterT3FlankCheerlingAuraAndLanePressure() {
        val families = listOf(
            makeFamily("dewgrub", Element.WATER, Role.SUPPORT, 4),      // Waveflutter T3 -> Left/Right Sleep
            makeFamily("cheerling", Element.LIGHTNING, Role.SUPPORT, 4), // Cheerlet -> 8-tile Aura behind Tank
            makeFamily("droppit", Element.WATER, Role.SUPPORT, 3),       // Tideon -> Multi-lane hit
            makeFamily("blueflick", Element.FIRE, Role.DPS, 4),          // Azurion -> Multi-lane hit
            makeFamily("frugling", Element.GRASS, Role.DPS, 4),          // Frugagon -> Multi-lane hit
            makeFamily("punchimp", Element.ROCK, Role.GUARDIAN, 4),      // Rockwu -> Melee Carry
            makeFamily("gibber", Element.ROCK, Role.GUARDIAN, 4),
            makeFamily("manteeny", Element.GRASS, Role.GUARDIAN, 3),
            makeFamily("waddledo", Element.WATER, Role.TANK, 3),
            makeFamily("snowcub", Element.WATER, Role.TANK, 3),
            makeFamily("frostnip", Element.WATER, Role.DPS, 4),
            makeFamily("cactobud", Element.GRASS, Role.DPS, 3),
            makeFamily("ashlarva", Element.FIRE, Role.HEALER, 4),
            makeFamily("buddi", Element.GRASS, Role.HEALER, 4),
            makeFamily("sealing", Element.WATER, Role.DPS, 3)
        )
        val roster = families.associate { f ->
            f.familyId to RosterEntry(f.familyId, enabled = true, tier = 3, priority = 3)
        }
        val enemies = EnemyBoardInfo(
            listOf(
                EnemyLaneInfo(0, listOf(Element.GRASS, Element.ROCK)),
                EnemyLaneInfo(1, listOf(Element.GRASS, Element.GRASS)),
                EnemyLaneInfo(2, listOf(Element.LIGHTNING, Element.LIGHTNING)),
                EnemyLaneInfo(3, listOf(Element.FIRE, Element.WATER)),
                EnemyLaneInfo(4, listOf(Element.FIRE, Element.WATER))
            )
        )

        val solver = SmartFormationSolver()
        val v1 = solver.solveVariants(StageId(17, 6), enemies, families, roster, maxUnits = 15)[0]

        // 1. Waveflutter (dewgrub T3) should be in middle col (1..3) with allies on BOTH left and right!
        val wf = v1.placements.first { it.familyId == "dewgrub" }
        assertTrue("Waveflutter T3 must avoid edge columns, got col=${wf.col}", wf.col in 1..3)
        val leftAlly = v1.placements.firstOrNull { it.row == wf.row && it.col == wf.col - 1 }
        val rightAlly = v1.placements.firstOrNull { it.row == wf.row && it.col == wf.col + 1 }
        assertTrue("Waveflutter T3 must have allies on BOTH left & right", leftAlly != null && rightAlly != null)

        // 2. Cheerling should stay behind front row (row >= 1) and never on exposed row 0
        val cheer = v1.placements.first { it.familyId == "cheerling" }
        assertTrue("Cheerling should stay in protected row 1..3, got row=${cheer.row}", cheer.row in 1..3)

        // 3. Adaptive Lane Pressure: Lane 0 breached (+3.0), Lane 4 overkill (-2.5) -> Lane 0 gets more units than Lane 4!
        val adapted = solver.solveVariants(
            StageId(17, 6),
            enemies,
            families,
            roster,
            maxUnits = 15,
            lanePressure = floatArrayOf(3.0f, 0f, 0f, 0f, -2.5f)
        )[0]
        val lane0Count = adapted.placements.count { it.col == 0 }
        val lane4Count = adapted.placements.count { it.col == 4 }
        assertTrue("Breached Lane 0 ($lane0Count) must get more units than overkill Lane 4 ($lane4Count)", lane0Count > lane4Count)
    }

    @Test
    fun blitzmaneStandsFrontlineNoExposedSupportAndNoTwoTierTrashByDefault() {
        val zapupTrash = makeFamily("zapup", Element.LIGHTNING, Role.GUARDIAN, tiers = 2)
        val defaultZapup = com.dauthu.auto.data.RosterStore.defaultEntryFor(zapupTrash)
        assertFalse("2-tier common trash zapup must be disabled by default", defaultZapup.enabled)

        val families = listOf(
            zapupTrash,
            makeFamily("zappur", Element.LIGHTNING, Role.SUPPORT, 3),    // Sư tử điện -> FRONT_TANK!
            makeFamily("gibber", Element.ROCK, Role.GUARDIAN, 4),        // Rockshell -> FRONT_TANK
            makeFamily("rubblet", Element.ROCK, Role.GUARDIAN, 4),       // Cobbledon -> FRONT_TANK
            makeFamily("punchimp", Element.ROCK, Role.GUARDIAN, 4),      // Rockwu -> MELEE_CARRY
            makeFamily("manteeny", Element.GRASS, Role.GUARDIAN, 3),     // Serrabloom -> MELEE_CARRY
            makeFamily("droppit", Element.WATER, Role.SUPPORT, 3),       // Thỏ nước -> Backline Support!
            makeFamily("dewgrub", Element.WATER, Role.SUPPORT, 4),
            makeFamily("cheerling", Element.LIGHTNING, Role.SUPPORT, 4),
            makeFamily("blueflick", Element.FIRE, Role.DPS, 4),
            makeFamily("frugling", Element.GRASS, Role.DPS, 4),
            makeFamily("frostnip", Element.WATER, Role.DPS, 4),
            makeFamily("cactobud", Element.GRASS, Role.DPS, 3),
            makeFamily("ashlarva", Element.FIRE, Role.HEALER, 4),
            makeFamily("buddi", Element.GRASS, Role.HEALER, 4),
            makeFamily("sealing", Element.WATER, Role.DPS, 3)
        )
        val roster = families.associate { it.familyId to com.dauthu.auto.data.RosterStore.defaultEntryFor(it) }
        val enemies = EnemyBoardInfo(
            listOf(
                EnemyLaneInfo(0, listOf(Element.LIGHTNING, Element.LIGHTNING)),
                EnemyLaneInfo(1, listOf(Element.LIGHTNING, Element.LIGHTNING)),
                EnemyLaneInfo(2, listOf(Element.WATER, Element.WATER)),
                EnemyLaneInfo(3, listOf(Element.ROCK, Element.GRASS)),
                EnemyLaneInfo(4, listOf(Element.FIRE, Element.FIRE))
            )
        )

        val v1 = SmartFormationSolver().solveVariants(StageId(17, 20), enemies, families, roster, 15)[0]

        // 1. Trash 2-tier zapup must NOT be picked!
        assertFalse("zapup trash must not be deployed", v1.placements.any { it.familyId == "zapup" })
        // 2. Blitzmane (zappur) must stand on the frontline (row 1 or 2), NEVER hiding in row 3/4!
        val blitz = v1.placements.first { it.familyId == "zappur" }
        assertTrue("Blitzmane must stand on frontline row 1..2, got row=${blitz.row}", blitz.row in 1..2)
        // 3. Thỏ nước (droppit) must NEVER be exposed at the very front of its lane with no tank ahead!
        val tideon = v1.placements.first { it.familyId == "droppit" }
        val hasFrontAhead = v1.placements.any { it.col == tideon.col && it.row < tideon.row }
        assertTrue("Support droppit must have a frontline ally ahead in col=${tideon.col}, row=${tideon.row}", hasFrontAhead)
    }

    @Test
    fun targetLaneCountsAlwaysSumToDeployLimit() {
        val solver = SmartFormationSolver()
        val enemies = listOf(
            EnemyLaneInfo(0, listOf(Element.GRASS, Element.ROCK, Element.GRASS)),
            EnemyLaneInfo(1, listOf(Element.GRASS, Element.GRASS)),
            EnemyLaneInfo(2, listOf(Element.LIGHTNING)),
            EnemyLaneInfo(3, listOf(Element.FIRE, Element.WATER, Element.FIRE)),
            EnemyLaneInfo(4, emptyList())
        )

        for (limit in listOf(5, 8, 10, 12, 15)) {
            val counts = solver.computeTargetLaneCounts(
                lanes = enemies,
                lanePressure = floatArrayOf(2.5f, 0f, -1.5f, 1.0f, 0f),
                limit = limit,
                maxPerLane = 4
            )
            assertEquals("Lane target sum must equal limit=$limit", limit, counts.sum())
            assertTrue("No lane may exceed maxPerLane=4", counts.all { it <= 4 })
        }
    }

    @Test
    fun rosterJsonImportRestoresValidEntriesAndRejectsInvalidInput() {
        val families = listOf(
            makeFamily("zappur", Element.LIGHTNING, Role.SUPPORT, 3),
            makeFamily("frugling", Element.GRASS, Role.DPS, 4)
        )
        val base = families.associate { it.familyId to com.dauthu.auto.data.RosterStore.defaultEntryFor(it) }

        val backupJson = """
            {
              "zappur": {"familyId":"zappur","enabled":true,"tier":9,"priority":3,"trait":"FRONT_TANK"},
              "frugling": {"familyId":"frugling","enabled":false,"tier":0,"priority":1,"trait":"MULTI_LANE_HIT"}
            }
        """.trimIndent()

        val ok = com.dauthu.auto.data.RosterStore.parseImportJson(families, base, backupJson)
        assertTrue("Valid roster JSON should import cleanly", ok.isSuccess)
        val (restored, count) = ok.getOrThrow()
        assertEquals(2, count)
        assertEquals(3, restored["zappur"]?.tier) // clamped to maxTier=3
        assertEquals(1, restored["frugling"]?.tier) // clamped to minTier=1
        assertEquals(false, restored["frugling"]?.enabled)
        assertEquals(com.dauthu.auto.data.TacticalTrait.FRONT_TANK, restored["zappur"]?.trait)

        assertTrue(com.dauthu.auto.data.RosterStore.parseImportJson(families, base, "").isFailure)
        assertTrue(com.dauthu.auto.data.RosterStore.parseImportJson(families, base, "{bad json").isFailure)
        assertTrue(com.dauthu.auto.data.RosterStore.parseImportJson(families, base, """{"unknown":{}}""").isFailure)
    }

    @Test
    fun pushRow1VariantPlacesFrontlineOnRow0WithTwoOpt() {
        val families = listOf(
            makeFamily("rock_tank1", Element.ROCK, Role.TANK, 3),
            makeFamily("rock_tank2", Element.ROCK, Role.TANK, 3),
            makeFamily("fire_dps", Element.FIRE, Role.DPS, 4),
            makeFamily("grass_dps", Element.GRASS, Role.DPS, 4),
            makeFamily("water_heal", Element.WATER, Role.HEALER, 3),
            makeFamily("light_sup", Element.LIGHTNING, Role.SUPPORT, 3)
        )
        val roster = families.associate { it.familyId to RosterEntry(it.familyId, enabled = true, tier = 3, priority = 3) }
        val enemies = EnemyBoardInfo(
            listOf(
                EnemyLaneInfo(0, listOf(Element.LIGHTNING, Element.LIGHTNING)),
                EnemyLaneInfo(1, listOf(Element.GRASS, Element.GRASS)),
                EnemyLaneInfo(2, listOf(Element.ROCK, Element.ROCK)),
                EnemyLaneInfo(3, listOf(Element.WATER)),
                EnemyLaneInfo(4, emptyList())
            )
        )

        val variants = SmartFormationSolver().solveVariants(StageId(17, 6), enemies, families, roster, maxUnits = 6)
        val earlyVariant = variants.firstOrNull { it.id.startsWith("smart_counter") }
        assertTrue("Expected MAX_COUNTER_EARLY variant", earlyVariant != null)
        assertTrue(
            "Variant #3 should push frontline tanks to row 0",
            earlyVariant!!.placements.any { it.role == Role.TANK && it.row == 0 }
        )
    }
}
