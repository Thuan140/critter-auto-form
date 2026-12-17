package com.dauthu.auto.vision

import com.dauthu.auto.data.RosterEntry
import com.dauthu.auto.data.RosterStore
import com.dauthu.auto.data.TacticalTrait
import com.dauthu.auto.model.BoardPlacement
import com.dauthu.auto.model.FormationEntry
import com.dauthu.auto.model.Role
import com.dauthu.auto.model.StageId
import com.dauthu.auto.model.TatariFamily
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Tactical 5x5 Formation Optimizer with:
 *  1. Personal Roster strength (T1..T4 tiers + Carry ★ priorities + enabled toggle)
 *  2. Live 5-lane Enemy element counter matching
 *  3. Special positional & neighbor synergies (Cheerling 8-tile aura behind Tank,
 *     Waveflutter T3+ Left/Right Sleep flanking Carries, Melee Carry high rows,
 *     Multi-lane center columns, Adjacent Healers)
 *  4. Adaptive Defeat Lane Pressure (reinforces breached lanes with stronger units
 *     and pulls excess power out of overkill lanes)
 *  5. Fast 2-Opt local search polish (< 5ms on a 5x5 board)
 */
class SmartFormationSolver {

    private enum class VariantProfile(
        val idSuffix: String,
        val labelVi: String,
        val frontlineQuota: Int,
        val dpsQuota: Int,
        val supportHealerQuota: Int,
        val counterWeight: Float,
        val pushRow1: Boolean
    ) {
        BALANCED_AOE(
            "smart_balanced",
            "Tự tính #1 (Cân bằng AoE + Combo)",
            frontlineQuota = 5,
            dpsQuota = 5,
            supportHealerQuota = 5,
            counterWeight = 1.0f,
            pushRow1 = false
        ),
        TANKY_SUSTAIN(
            "smart_tanky",
            "Tự tính #2 (Dày Tank + Hồi máu)",
            frontlineQuota = 6,
            dpsQuota = 4,
            supportHealerQuota = 5,
            counterWeight = 1.15f,
            pushRow1 = false
        ),
        MAX_COUNTER_EARLY(
            "smart_counter",
            "Tự tính #3 (Khắc hệ tối đa + Chặn sớm)",
            frontlineQuota = 5,
            dpsQuota = 6,
            supportHealerQuota = 4,
            counterWeight = 2.0f,
            pushRow1 = true
        )
    }

    private data class ScoredUnit(
        val family: TatariFamily,
        val entry: RosterEntry,
        val trait: TacticalTrait,
        val basePower: Float,
        val overallScore: Float,
        val laneCounterScore: FloatArray
    ) {
        val isFrontline: Boolean
            get() = family.role == Role.TANK ||
                family.role == Role.GUARDIAN ||
                trait == TacticalTrait.FRONT_TANK

        val isSquishyBackline: Boolean
            get() = !isFrontline && trait != TacticalTrait.MELEE_CARRY

        val isHighImpactAttacker: Boolean
            get() = family.role == Role.DPS ||
                trait == TacticalTrait.MULTI_LANE_HIT ||
                trait == TacticalTrait.MELEE_CARRY
    }

    /**
     * Generates up to 3 distinct tactical formations.
     * @param lanePressure Optional 5-element array learned from recent defeats:
     *   positive values (+1..+4) = lane breached -> reinforce with more/stronger units;
     *   negative values (-1..-3) = lane won big -> shift strong units elsewhere & keep lighter guard.
     */
    fun solveVariants(
        stageId: StageId,
        enemyBoard: EnemyBoardInfo,
        families: List<TatariFamily>,
        roster: Map<String, RosterEntry>,
        maxUnits: Int = 15,
        lanePressure: FloatArray = FloatArray(5)
    ): List<FormationEntry> {
        val eligible = families.mapNotNull { fam ->
            val r = roster[fam.familyId] ?: return@mapNotNull null
            if (!r.enabled) null else (fam to r)
        }
        if (eligible.isEmpty()) return emptyList()

        val limit = maxUnits.coerceIn(1, minOf(15, eligible.size))
        val pressure = if (lanePressure.size == 5) lanePressure else FloatArray(5)
        val hasFeedback = pressure.any { abs(it) > 0.25f }

        val results = ArrayList<FormationEntry>(3)
        val seenSigs = HashSet<String>()

        for (profile in VariantProfile.entries) {
            val form = buildSingleVariant(stageId, enemyBoard, eligible, limit, profile, pressure, hasFeedback)
            if (form.placements.isNotEmpty() && seenSigs.add(form.boardSignature())) {
                results.add(form)
            }
        }
        return results
    }

    private fun buildSingleVariant(
        stageId: StageId,
        enemyBoard: EnemyBoardInfo,
        eligible: List<Pair<TatariFamily, RosterEntry>>,
        limit: Int,
        profile: VariantProfile,
        lanePressure: FloatArray,
        hasFeedback: Boolean
    ): FormationEntry {
        val lanes = if (enemyBoard.lanes.size == 5) {
            enemyBoard.lanes
        } else {
            (0..4).map { EnemyLaneInfo(it, emptyList()) }
        }

        // Compute adaptive lane weights combining enemy count + defeat feedback pressure
        val laneWeights = FloatArray(5) { col ->
            val base = when (lanes[col].count) {
                0 -> 0.35f
                1 -> 0.75f
                2 -> 1.10f
                else -> 1.40f
            }
            (base + lanePressure[col] * 0.45f).coerceIn(0.25f, 3.0f)
        }

        val targetLaneCounts = computeTargetLaneCounts(lanes, lanePressure, limit, maxPerLane = if (profile.pushRow1) 5 else 4)

        // 1. Score all eligible Tatari units
        val scored = eligible.map { (fam, entry) ->
            val trait = RosterStore.resolveTrait(fam, entry)
            var basePower = tierPower(entry.tier) + priorityBonus(entry.priority)
            // Bonus for unlocked signature T3+ synergy kits
            if (trait == TacticalTrait.ADJACENT_LR_T3 && entry.tier >= 3) basePower += 12f
            if (trait == TacticalTrait.AURA_SURROUND && entry.tier >= 2) basePower += 8f

            val laneCounter = FloatArray(5) { col ->
                lanes[col].counterScoreFor(fam.element) * 4.5f * profile.counterWeight * laneWeights[col]
            }
            val bestLaneVal = laneCounter.maxOrNull() ?: 0f
            val overall = basePower + bestLaneVal * 0.70f
            ScoredUnit(fam, entry, trait, basePower, overall, laneCounter)
        }

        // 2. Select balanced squad respecting quotas + synergy pairs
        val chosen = selectSquad(scored, limit, profile)

        // 3. Initial greedy placement -> 2-Opt local search polish
        val grid = Array(5) { arrayOfNulls<ScoredUnit>(5) }
        placeInitial(grid, chosen, lanes, targetLaneCounts, laneWeights, profile)
        polishWithTwoOpt(grid, lanes, targetLaneCounts, laneWeights, lanePressure, profile)

        // 4. Convert 5x5 grid into FormationEntry
        val boardIds = ArrayList<List<String?>>(5)
        val placements = ArrayList<BoardPlacement>(limit)
        for (r in 0..4) {
            val rowList = ArrayList<String?>(5)
            for (c in 0..4) {
                val u = grid[r][c]
                if (u == null) {
                    rowList.add(null)
                } else {
                    val form = u.family.forms.firstOrNull { it.tier == u.entry.tier }
                        ?: u.family.forms.last()
                    rowList.add(form.formId)
                    placements.add(
                        BoardPlacement(
                            row = r,
                            col = c,
                            formId = form.formId,
                            familyId = u.family.familyId,
                            element = u.family.element,
                            role = u.family.role
                        )
                    )
                }
            }
            boardIds.add(rowList)
        }

        val label = if (hasFeedback) "${profile.labelVi} [Đã đắp làn]" else profile.labelVi

        return FormationEntry(
            id = "${profile.idSuffix}_${stageId}",
            chapter = stageId.chapter,
            stageStart = stageId.stage,
            stageEnd = stageId.stage,
            tatariLevel = null,
            selectedForWebsite = true,
            board = boardIds,
            placements = placements,
            customLabel = label,
            isSmart = true
        )
    }

    internal fun computeTargetLaneCounts(
        lanes: List<EnemyLaneInfo>,
        lanePressure: FloatArray,
        limit: Int,
        maxPerLane: Int = 4
    ): IntArray {
        val raw = FloatArray(5) { col ->
            val base = when {
                lanes.all { it.count == 0 } -> 3.0f
                lanes[col].count >= 3 -> 3.8f
                lanes[col].count == 2 -> 3.0f
                lanes[col].count == 1 -> 1.8f
                else -> 0.8f
            }
            // Breached lane gets +units; overkill lane sheds units (down to min 1 if enemies exist)
            val minUnits = if (lanes[col].count > 0) 1.0f else 0.3f
            (base + lanePressure[col] * 0.9f).coerceIn(minUnits, maxPerLane.toFloat())
        }
        val sum = raw.sum().coerceAtLeast(1f)
        val exact = FloatArray(5) { col -> raw[col] / sum * limit }
        val minPerLane = IntArray(5) { col -> if (lanes[col].count > 0) 1 else 0 }
        // If total minimum required exceeds limit (e.g. limit < active enemy lanes), relax minimums to 0
        if (minPerLane.sum() > limit) {
            minPerLane.fill(0)
        }
        val targets = IntArray(5) { col ->
            exact[col].roundToInt().coerceIn(minPerLane[col], maxPerLane)
        }

        // Rebalance so targets.sum() matches limit (capped by 5 * maxPerLane)
        val desiredTotal = limit.coerceAtMost(5 * maxPerLane)
        while (targets.sum() < desiredTotal) {
            val bestCol = (0..4)
                .filter { targets[it] < maxPerLane }
                .maxByOrNull { exact[it] - targets[it] } ?: break
            targets[bestCol]++
        }
        while (targets.sum() > desiredTotal) {
            val worstCol = (0..4)
                .filter { targets[it] > minPerLane[it] }
                .maxByOrNull { targets[it] - exact[it] } ?: break
            targets[worstCol]--
        }
        return targets
    }

    private fun selectSquad(
        scored: List<ScoredUnit>,
        limit: Int,
        profile: VariantProfile
    ): List<ScoredUnit> {
        val frontlinePool = scored.filter { it.isFrontline }.sortedByDescending { it.overallScore }
        val dpsPool = scored.filter { !it.isFrontline && it.family.role == Role.DPS }.sortedByDescending { it.overallScore }
        val healerPool = scored.filter { !it.isFrontline && it.family.role == Role.HEALER }.sortedByDescending { it.overallScore }
        val utilPool = scored.filter { !it.isFrontline && (it.family.role == Role.SUPPORT || it.family.role == Role.SPECIALIST) }
            .sortedByDescending { it.overallScore }

        val chosen = ArrayList<ScoredUnit>(limit)
        val chosenIds = HashSet<String>()

        fun pickFrom(pool: List<ScoredUnit>, quota: Int) {
            var count = 0
            for (c in pool) {
                if (chosen.size >= limit || count >= quota) break
                if (chosenIds.add(c.family.familyId)) {
                    chosen.add(c)
                    count++
                }
            }
        }

        val scale = limit / 15f
        val qFront = (profile.frontlineQuota * scale).toInt().coerceAtLeast(1)
        val qDps = (profile.dpsQuota * scale).toInt().coerceAtLeast(1)
        val qHeal = minOf(2, (profile.supportHealerQuota * scale).toInt().coerceAtLeast(1))
        val qUtil = ((profile.supportHealerQuota * scale).toInt() - qHeal).coerceAtLeast(1)

        pickFrom(frontlinePool, qFront)
        pickFrom(healerPool, qHeal)
        pickFrom(dpsPool, qDps)
        pickFrom(utilPool, qUtil)

        if (chosen.size < limit) {
            for (c in scored.sortedByDescending { it.overallScore }) {
                if (chosen.size >= limit) break
                if (chosenIds.add(c.family.familyId)) {
                    chosen.add(c)
                }
            }
        }
        return chosen
    }

    private fun placeInitial(
        grid: Array<Array<ScoredUnit?>>,
        chosen: List<ScoredUnit>,
        lanes: List<EnemyLaneInfo>,
        targetLaneCounts: IntArray,
        laneWeights: FloatArray,
        profile: VariantProfile
    ) {
        val laneLoad = IntArray(5)
        val sorted = chosen.sortedByDescending { it.basePower }
        val preferredRowOrder = if (profile.pushRow1) intArrayOf(0, 1, 2, 3, 4) else intArrayOf(1, 2, 3, 4, 0)

        for (u in sorted) {
            var bestR = -1
            var bestC = -1
            var bestScore = Float.NEGATIVE_INFINITY
            for (r in preferredRowOrder) {
                for (c in 0..4) {
                    if (grid[r][c] != null) continue
                    val loadPenalty = if (laneLoad[c] >= targetLaneCounts[c]) -14f else 0f
                    val s = singleUnitPositionScore(u, r, c, lanes, laneWeights, profile) + loadPenalty
                    if (s > bestScore) {
                        bestScore = s
                        bestR = r
                        bestC = c
                    }
                }
            }
            if (bestR != -1) {
                grid[bestR][bestC] = u
                laneLoad[bestC]++
            }
        }
    }

    /**
     * 2-Opt local search: iteratively tries moving any unit to an empty cell or swapping any
     * two units on the 5x5 grid until no move improves the total tactical + synergy objective.
     */
    private fun polishWithTwoOpt(
        grid: Array<Array<ScoredUnit?>>,
        lanes: List<EnemyLaneInfo>,
        targetLaneCounts: IntArray,
        laneWeights: FloatArray,
        lanePressure: FloatArray,
        profile: VariantProfile
    ) {
        var currentScore = evaluateBoard(grid, lanes, targetLaneCounts, laneWeights, lanePressure, profile)

        for (pass in 0 until 35) {
            var improved = false
            for (idxA in 0 until 25) {
                val rA = idxA / 5
                val cA = idxA % 5

                for (idxB in (idxA + 1) until 25) {
                    val rB = idxB / 5
                    val cB = idxB % 5
                    val uA = grid[rA][cA]
                    val uB = grid[rB][cB]
                    if (uA == null && uB == null) continue

                    // Perform swap (or move unit into empty cell in EITHER direction)
                    grid[rA][cA] = uB
                    grid[rB][cB] = uA

                    val nextScore = evaluateBoard(grid, lanes, targetLaneCounts, laneWeights, lanePressure, profile)
                    if (nextScore > currentScore + 0.05f) {
                        currentScore = nextScore
                        improved = true
                    } else {
                        // Revert
                        grid[rA][cA] = uA
                        grid[rB][cB] = uB
                    }
                }
            }
            if (!improved) break
        }
    }

    /**
     * Full tactical objective function combining:
     *  - Individual role/range row preference + element counter fit
     *  - Adaptive lane load & power distribution (heavy/breached lanes get strongest units; overkill lanes get lighter guards)
     *  - Frontline protection (Tank/Guardian ahead of carries)
     *  - Neighbor synergies (Cheerling 8-tile aura behind Tank, Waveflutter T3+ flanking Carries, Adjacent Healers)
     */
    private fun evaluateBoard(
        grid: Array<Array<ScoredUnit?>>,
        lanes: List<EnemyLaneInfo>,
        targetLaneCounts: IntArray,
        laneWeights: FloatArray,
        lanePressure: FloatArray,
        profile: VariantProfile
    ): Float {
        var total = 0f
        val laneCounts = IntArray(5)
        val laneHasFrontline = BooleanArray(5)
        val frontRow = if (profile.pushRow1) 0 else 1

        for (r in 0..4) {
            for (c in 0..4) {
                val u = grid[r][c] ?: continue
                laneCounts[c]++
                if (u.isFrontline && r <= frontRow + 1) {
                    laneHasFrontline[c] = true
                }

                // 1. Individual position + element matchup score
                total += singleUnitPositionScore(u, r, c, lanes, laneWeights, profile)

                // 1b. HARD TACTICAL RULE:
                // - Squishy backline (Support like Thỏ nước, Healer, Ranged DPS) MUST NOT sit exposed
                //   at the front of a lane with no Tank/Frontline ahead of them!
                // - Frontline Tanks (like Sư tử điện Blitzmane, Rockshell) MUST NOT hide behind backline!
                if (u.isSquishyBackline) {
                    var frontlineAheadSameCol = false
                    for (pr in 0 until r) {
                        val ahead = grid[pr][c]
                        if (ahead != null && (ahead.isFrontline || ahead.trait == TacticalTrait.MELEE_CARRY)) {
                            frontlineAheadSameCol = true
                            break
                        }
                    }
                    if (frontlineAheadSameCol) {
                        total += 12.0f
                    } else if (lanes[c].count > 0) {
                        // Heavy penalty for leaving a Support / Healer / Ranged unit exposed on the frontline!
                        total -= 45.0f
                    } else {
                        total -= 14.0f
                    }
                } else if (u.trait == TacticalTrait.FRONT_TANK || u.family.role == Role.TANK) {
                    var hidingBehindSquishy = false
                    for (pr in 0 until r) {
                        if (grid[pr][c]?.isSquishyBackline == true) {
                            hidingBehindSquishy = true
                            break
                        }
                    }
                    if (hidingBehindSquishy) {
                        total -= 45.0f
                    }
                }

                // 2. Power-to-lane alignment when adaptive defeat feedback is active:
                //    stronger units rewarded in breached lanes, lighter units rewarded in overkill lanes!
                if (lanePressure[c] > 0.25f) {
                    total += (u.basePower / 50f) * lanePressure[c] * 7.0f
                } else if (lanePressure[c] < -0.25f) {
                    total -= (u.basePower / 50f) * abs(lanePressure[c]) * 5.0f
                }

                // 3. Special Neighbor Synergies!
                when (u.trait) {
                    TacticalTrait.AURA_SURROUND -> {
                        // Thỏ điện (Cheerling) buffs 1 tile around itself (8 surrounding cells)
                        // Reward being tucked behind a frontline tank so it survives long!
                        var tankInFront = false
                        if (r > 0) {
                            for (dc in -1..1) {
                                val nc = c + dc
                                if (nc in 0..4 && grid[r - 1][nc]?.isFrontline == true) {
                                    tankInFront = true
                                }
                            }
                        }
                        if (tankInFront) total += 13.0f else total -= 6.0f

                        // Reward maximizing allies (especially Tanks & Carries) in the 8 surrounding tiles
                        for (dr in -1..1) {
                            for (dc in -1..1) {
                                if (dr == 0 && dc == 0) continue
                                val nr = r + dr
                                val nc = c + dc
                                if (nr in 0..4 && nc in 0..4) {
                                    val ally = grid[nr][nc] ?: continue
                                    total += if (ally.isHighImpactAttacker || ally.isFrontline) 7.5f else 4.5f
                                }
                            }
                        }
                    }

                    TacticalTrait.ADJACENT_LR_T3 -> {
                        // Bướm nước (Dewgrub/Waveflutter): at T3+ grants Sleep to BOTH left & right allies!
                        if (u.entry.tier >= 3) {
                            if (c == 0 || c == 4) {
                                total -= 20.0f // Never waste a flank slot on the board edge!
                            }
                            for (dc in intArrayOf(-1, 1)) {
                                val nc = c + dc
                                if (nc in 0..4) {
                                    val neighbor = grid[r][nc]
                                    if (neighbor != null) {
                                        total += when {
                                            neighbor.trait == TacticalTrait.MULTI_LANE_HIT -> 22.0f
                                            neighbor.family.role == Role.DPS -> 17.0f
                                            neighbor.trait == TacticalTrait.MELEE_CARRY -> 14.0f
                                            else -> 5.0f
                                        }
                                    } else {
                                        total -= 8.0f
                                    }
                                }
                            }
                        }
                    }

                    TacticalTrait.ADJACENT_HEAL -> {
                        // Healers (Firemoth / Buddi) reward being adjacent to allies, especially frontline
                        for (dr in -1..1) {
                            for (dc in -1..1) {
                                if (dr == 0 && dc == 0) continue
                                val nr = r + dr
                                val nc = c + dc
                                if (nr in 0..4 && nc in 0..4) {
                                    val ally = grid[nr][nc] ?: continue
                                    total += if (ally.isFrontline) 5.5f else 3.5f
                                }
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }

        // 4. Lane quota & frontline coverage check across all 5 lanes
        for (c in 0..4) {
            val diff = abs(laneCounts[c] - targetLaneCounts[c])
            total -= diff * diff * 7.5f

            if (lanes[c].count >= 2 && laneHasFrontline[c]) {
                total += 12.0f
            } else if (lanes[c].count >= 2 && !laneHasFrontline[c]) {
                total -= 14.0f
            }
        }

        return total
    }

    private fun singleUnitPositionScore(
        u: ScoredUnit,
        r: Int,
        c: Int,
        lanes: List<EnemyLaneInfo>,
        laneWeights: FloatArray,
        profile: VariantProfile
    ): Float {
        var score = u.laneCounterScore[c]

        // Row preference tailored by BOTH Role and TacticalTrait!
        val rowScore = if (profile.pushRow1) {
            when {
                u.trait == TacticalTrait.FRONT_TANK || u.family.role == Role.TANK ->
                    when (r) { 0 -> 20f; 1 -> 12f; 2 -> -2f; else -> -22f }
                u.trait == TacticalTrait.AURA_SURROUND -> when (r) { 1 -> 12f; 2 -> 10f; 0 -> -22f; else -> -4f }
                u.trait == TacticalTrait.ADJACENT_LR_T3 -> when (r) { 2 -> 12f; 3 -> 10f; 1 -> 4f; 0 -> -20f; else -> 2f }
                u.trait == TacticalTrait.MELEE_CARRY -> when (r) { 0 -> 13f; 1 -> 15f; 2 -> 6f; 3 -> -6f; else -> -16f }
                u.family.role == Role.HEALER -> when (r) { 3 -> 12f; 4 -> 10f; 2 -> 4f; 0 -> -24f; else -> -4f }
                else -> when (r) { 2 -> 10f; 3 -> 11f; 4 -> 8f; 1 -> 2f; else -> -16f }
            }
        } else {
            // Default AoE clumping strategy: strictly keep Row 1 (r=0) empty!
            when {
                r == 0 -> -150f // Hard-keep Row 1 clear so zombies clump for AoE
                u.trait == TacticalTrait.FRONT_TANK || u.family.role == Role.TANK ->
                    when (r) { 1 -> 22f; 2 -> 10f; 3 -> -12f; else -> -24f }
                u.trait == TacticalTrait.AURA_SURROUND -> when (r) { 2 -> 14f; 3 -> 8f; 1 -> -12f; else -> -4f }
                u.trait == TacticalTrait.ADJACENT_LR_T3 -> when (r) { 3 -> 13f; 2 -> 10f; 4 -> 6f; else -> -14f }
                u.trait == TacticalTrait.MELEE_CARRY -> when (r) { 1 -> 15f; 2 -> 14f; 3 -> 0f; else -> -16f }
                u.family.role == Role.HEALER -> when (r) { 4 -> 13f; 3 -> 11f; 2 -> 2f; else -> -20f }
                u.trait == TacticalTrait.RANGED_BACK -> when (r) { 4 -> 12f; 3 -> 11f; 2 -> 2f; else -> -16f }
                else -> when (r) { 3 -> 12f; 4 -> 10f; 2 -> 6f; else -> -14f }
            }
        }
        score += rowScore

        // Multi-lane AoE carries & supports love middle columns (cols 1, 2, 3) to span 3 lanes!
        if (u.trait == TacticalTrait.MULTI_LANE_HIT || u.family.role == Role.SUPPORT || u.family.role == Role.HEALER) {
            score += when (c) {
                2 -> 7.0f
                1, 3 -> 4.5f
                else -> 0f
            }
        }

        // Mild bonus for placing units into higher-weight lanes
        score += laneWeights[c] * 2.0f

        // Penalize wasting a strong unit on a completely empty lane
        if (lanes[c].count == 0) {
            score -= u.basePower * 0.25f
        }
        return score
    }

    private fun tierPower(tier: Int): Float = when (tier) {
        1 -> 6f
        2 -> 20f
        3 -> 52f
        else -> 74f
    }

    private fun priorityBonus(priority: Int): Float = when (priority) {
        1 -> -16f
        3 -> 22f
        else -> 0f
    }
}
