package com.dauthu.auto.data

import android.content.Context
import com.dauthu.auto.model.Role
import com.dauthu.auto.model.TatariFamily
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Special positional / synergy traits that guide the 5x5 tactical optimizer.
 */
enum class TacticalTrait(val labelVi: String, val shortTag: String) {
    AUTO("Tự động theo vai trò", "Mặc định"),
    FRONT_TANK("Tank tuyến đầu (luôn đứng Hàng 2 chắn địch)", "Tank đầu"),
    AURA_SURROUND("Buff 1 ô xung quanh (Hàng 2-3 sau Tank)", "Buff 8 ô"),
    ADJACENT_LR_T3("Buff 2 bên Trái/Phải từ T3+ (kẹp Carry)", "Buff Trái/Phải"),
    MELEE_CARRY("Tay ngắn / Đứng cao (Hàng 2-3)", "Tay ngắn"),
    MULTI_LANE_HIT("Đánh đa làn / Nhanh (cột giữa, hợp Bướm)", "Đa làn"),
    ADJACENT_HEAL("Hồi máu/Buff cận kề (cột giữa Hàng 3-4)", "Hồi cận kề"),
    RANGED_BACK("Tay dài đứng sau Tank (Hàng 3-5)", "Tay dài");

    fun next(): TacticalTrait {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

/**
 * User's personal Tatari roster entry.
 * @param familyId Tatari family identifier (e.g. "frugling", "punchimp")
 * @param enabled Whether this Tatari is eligible to be picked by SmartFormationSolver
 * @param tier Current evolution tier on the user's account (1..4, clamped to family's max tier)
 * @param priority User rating: 1 = Thấp, 2 = Thường, 3 = Chủ lực (★)
 * @param trait Optional positional/synergy override (AUTO uses built-in game knowledge)
 */
data class RosterEntry(
    val familyId: String,
    val enabled: Boolean = true,
    val tier: Int = 2,
    val priority: Int = 2,
    val trait: TacticalTrait = TacticalTrait.AUTO
)

class RosterStore(context: Context) {
    private val prefs = context.getSharedPreferences("dauthu_my_roster", Context.MODE_PRIVATE)
    private val gson = Gson()

    companion object {
        // v2 key ensures old default (all 66 enabled including 2-tier trash) is cleanly migrated!
        private const val KEY_ROSTER_JSON = "roster_map_v2"

        private val _rosterVersion = MutableStateFlow(0L)
        val rosterVersion: StateFlow<Long> = _rosterVersion.asStateFlow()

        private val META_CARRIES = setOf(
            "punchimp", "frugling", "frostnip", "blueflick", "zappur",
            "dewgrub", "droppit", "ashlarva", "buddi", "gibber",
            "manteeny", "sealing", "cheerling", "cactobud"
        )

        /**
         * Built-in game-knowledge traits for well-known Clash of Critters / Chiến Thú Hỗn Chiến units.
         */
        private val BUILTIN_TRAITS: Map<String, TacticalTrait> = mapOf(
            // Sư tử điện (Zappur -> Voltling -> Blitzmane): melee bruiser/Tank tuyến đầu!
            "zappur" to TacticalTrait.FRONT_TANK,
            // Rùa đá / Khủng long đá / Đỡ đòn tuyến đầu
            "gibber" to TacticalTrait.FRONT_TANK,
            "rubblet" to TacticalTrait.FRONT_TANK,
            "snowcub" to TacticalTrait.FRONT_TANK,
            "waddledo" to TacticalTrait.FRONT_TANK,
            "blowfin" to TacticalTrait.FRONT_TANK,
            "momopo" to TacticalTrait.FRONT_TANK,
            "sackling" to TacticalTrait.FRONT_TANK,
            "sparkeet" to TacticalTrait.FRONT_TANK,

            // Thỏ điện (Cheerling -> Cheerlet -> Cheerspring -> Cheerstella): buffs 1 tile all around, behind Tank
            "cheerling" to TacticalTrait.AURA_SURROUND,
            // Bướm nước (Dewgrub -> Ripplewing -> Waveflutter -> Morphanessa): T3+ shares Sleep Left & Right!
            "dewgrub" to TacticalTrait.ADJACENT_LR_T3,
            // Thỏ nước / Tideon (Droppit): multi-lane backline support/damage (stays BEHIND frontline!)
            "droppit" to TacticalTrait.MULTI_LANE_HIT,

            // Khỉ đá (Punchimp -> Rockwu) & Bọ ngựa (Manteeny -> Serrabloom): melee carries pushed up
            "punchimp" to TacticalTrait.MELEE_CARRY,
            "manteeny" to TacticalTrait.MELEE_CARRY,

            // Kỳ nhông lửa (Azurion) & Ếch dâu (Frugagon): wide multi-lane carries
            "blueflick" to TacticalTrait.MULTI_LANE_HIT,
            "frugling" to TacticalTrait.MULTI_LANE_HIT,

            // Gấu băng / Xương rồng / Hải cẩu: ranged DPS safely in back
            "frostnip" to TacticalTrait.RANGED_BACK,
            "cactobud" to TacticalTrait.RANGED_BACK,
            "sealing" to TacticalTrait.RANGED_BACK,

            // Bướm lửa & Hoa cỏ: adjacent healers in mid/back rows
            "ashlarva" to TacticalTrait.ADJACENT_HEAL,
            "buddi" to TacticalTrait.ADJACENT_HEAL,
            "souphog" to TacticalTrait.ADJACENT_HEAL
        )

        fun resolveTrait(family: TatariFamily, entry: RosterEntry): TacticalTrait {
            if (entry.trait != TacticalTrait.AUTO) return entry.trait
            BUILTIN_TRAITS[family.familyId]?.let { return it }
            return when (family.role) {
                Role.TANK -> TacticalTrait.FRONT_TANK
                Role.GUARDIAN -> TacticalTrait.MELEE_CARRY
                Role.HEALER -> TacticalTrait.ADJACENT_HEAL
                Role.DPS -> TacticalTrait.RANGED_BACK
                else -> TacticalTrait.AUTO
            }
        }

        fun defaultEntryFor(family: TatariFamily): RosterEntry {
            val maxTier = family.forms.maxOfOrNull { it.tier } ?: 1
            // Never enable 2-tier common trash (zapup, clucky, cindermunk, etc.) by default!
            val isTrashCommon = maxTier <= 2
            val isMeta = family.familyId in META_CARRIES
            return RosterEntry(
                familyId = family.familyId,
                enabled = !isTrashCommon,
                tier = if (isMeta && maxTier >= 3) 3 else minOf(maxTier, 2),
                priority = if (isMeta) 3 else 1,
                trait = TacticalTrait.AUTO
            )
        }

        /**
         * Pure JSON parser for roster backup/restore (exposed for unit tests).
         */
        fun parseImportJson(
            families: List<TatariFamily>,
            baseRoster: Map<String, RosterEntry>,
            rawJson: String
        ): Result<Pair<Map<String, RosterEntry>, Int>> {
            val trimmed = rawJson.trim()
            if (trimmed.isEmpty()) {
                return Result.failure(IllegalArgumentException("Chuỗi JSON trống"))
            }
            val parsed = try {
                val type = object : TypeToken<Map<String, RosterEntry>>() {}.type
                Gson().fromJson<Map<String, RosterEntry>>(trimmed, type)
            } catch (_: Exception) {
                return Result.failure(IllegalArgumentException("JSON không đúng định dạng Kho Tatari"))
            }
            if (parsed.isNullOrEmpty()) {
                return Result.failure(IllegalArgumentException("Không tìm thấy dữ liệu Tatari trong JSON"))
            }

            val merged = baseRoster.toMutableMap()
            var matched = 0
            for (fam in families) {
                val incoming = parsed[fam.familyId] ?: continue
                val maxTier = fam.forms.maxOfOrNull { it.tier } ?: 1
                merged[fam.familyId] = RosterEntry(
                    familyId = fam.familyId,
                    enabled = incoming.enabled,
                    tier = incoming.tier.coerceIn(1, maxTier),
                    priority = incoming.priority.coerceIn(1, 3),
                    trait = incoming.trait ?: TacticalTrait.AUTO
                )
                matched++
            }
            if (matched == 0) {
                return Result.failure(IllegalArgumentException("JSON không khớp với mã Tatari nào trong danh mục"))
            }
            return Result.success(merged to matched)
        }
    }

    fun loadAll(families: List<TatariFamily>): Map<String, RosterEntry> {
        val raw = prefs.getString(KEY_ROSTER_JSON, null)
        val saved: Map<String, RosterEntry> = if (!raw.isNullOrBlank()) {
            try {
                val type = object : TypeToken<Map<String, RosterEntry>>() {}.type
                gson.fromJson(raw, type) ?: emptyMap()
            } catch (_: Exception) {
                emptyMap()
            }
        } else {
            emptyMap()
        }

        val merged = LinkedHashMap<String, RosterEntry>(families.size)
        for (fam in families) {
            val maxTier = fam.forms.maxOfOrNull { it.tier } ?: 1
            val existing = saved[fam.familyId]
            merged[fam.familyId] = if (existing != null) {
                existing.copy(
                    familyId = fam.familyId,
                    tier = existing.tier.coerceIn(1, maxTier),
                    priority = existing.priority.coerceIn(1, 3),
                    trait = existing.trait ?: TacticalTrait.AUTO
                )
            } else {
                defaultEntryFor(fam)
            }
        }
        return merged
    }

    fun saveAll(roster: Map<String, RosterEntry>) {
        prefs.edit().putString(KEY_ROSTER_JSON, gson.toJson(roster)).apply()
        _rosterVersion.update { it + 1L }
    }

    fun updateEntry(families: List<TatariFamily>, entry: RosterEntry): Map<String, RosterEntry> {
        val map = loadAll(families).toMutableMap()
        map[entry.familyId] = entry
        saveAll(map)
        return map
    }

    fun disableAll(families: List<TatariFamily>): Map<String, RosterEntry> {
        val map = loadAll(families).mapValues { (_, v) -> v.copy(enabled = false) }
        saveAll(map)
        return map
    }

    fun resetToDefaults(families: List<TatariFamily>): Map<String, RosterEntry> {
        val defaults = families.associate { it.familyId to defaultEntryFor(it) }
        saveAll(defaults)
        return defaults
    }

    fun exportJson(families: List<TatariFamily>): String {
        val current = loadAll(families)
        return gson.toJson(current)
    }

    /**
     * Parses and restores a JSON roster backup (Map<familyId, RosterEntry>).
     * Returns the number of matched families restored, or failure on invalid JSON.
     */
    fun importJson(families: List<TatariFamily>, rawJson: String): Result<Int> {
        val current = loadAll(families)
        return parseImportJson(families, current, rawJson).map { (merged, matched) ->
            saveAll(merged)
            matched
        }
    }
}
