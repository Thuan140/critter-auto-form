package com.dauthu.auto.model

enum class Element(val apiName: String, val displayVi: String, val filterIndex: Int) {
    WATER("Water", "Nước", 0),
    FIRE("Fire", "Lửa", 1),
    GRASS("Grass", "Cỏ", 2),
    ROCK("Rock", "Đất", 3),
    LIGHTNING("Lightning", "Điện", 4);

    /** Returns the element that this element hard-counters (Water > Fire > Grass > Rock > Lightning > Water). */
    fun strongAgainst(): Element = when (this) {
        WATER -> FIRE
        FIRE -> GRASS
        GRASS -> ROCK
        ROCK -> LIGHTNING
        LIGHTNING -> WATER
    }

    /** Returns +1 if this element counters [enemy], -1 if countered by [enemy], 0 otherwise. */
    fun matchupAgainst(enemy: Element?): Int = when {
        enemy == null -> 0
        strongAgainst() == enemy -> 1
        enemy.strongAgainst() == this -> -1
        else -> 0
    }

    companion object {
        fun fromApi(name: String?): Element? =
            entries.firstOrNull { it.apiName.equals(name, ignoreCase = true) }
    }
}

enum class Role(val apiName: String, val displayVi: String, val filterIndex: Int) {
    TANK("Tank", "Đỡ đòn", 0),
    GUARDIAN("Guardian", "Đấu sĩ", 1),
    DPS("DPS", "Sát thương", 2),
    HEALER("Healer", "Hồi máu", 3),
    SUPPORT("Support", "Hỗ trợ", 4),
    SPECIALIST("Specialist", "Chuyên biệt", 5);

    companion object {
        fun fromApi(name: String?): Role? =
            entries.firstOrNull { it.apiName.equals(name, ignoreCase = true) }
    }
}

data class StageId(val chapter: Int, val stage: Int) : Comparable<StageId> {
    override fun toString(): String = "$chapter-$stage"

    override fun compareTo(other: StageId): Int {
        val c = chapter.compareTo(other.chapter)
        return if (c != 0) c else stage.compareTo(other.stage)
    }

    companion object {
        private val STAGE_REGEX = Regex("""(\d{1,2})\s*[-–—−_~:]\s*(\d{1,2})""")

        fun parse(raw: String): StageId? {
            // Normalize common OCR confusions in digits
            val cleaned = raw
                .replace('O', '0').replace('o', '0')
                .replace('I', '1').replace('l', '1').replace('|', '1')
                .replace('S', '5')
                .trim()
            val match = STAGE_REGEX.find(cleaned) ?: return null
            val ch = match.groupValues[1].toIntOrNull() ?: return null
            val st = match.groupValues[2].toIntOrNull() ?: return null
            if (ch !in 1..99 || st !in 1..50) return null
            return StageId(ch, st)
        }
    }
}

data class TatariForm(
    val formId: String,
    val name: String,
    val tier: Int
)

data class TatariFamily(
    val familyId: String,
    val name: String,
    val element: Element,
    val role: Role,
    val forms: List<TatariForm>
)

data class BoardPlacement(
    val row: Int,
    val col: Int,
    val formId: String,
    val familyId: String,
    val element: Element,
    val role: Role
)

data class FormationEntry(
    val id: String,
    val chapter: Int,
    val stageStart: Int,
    val stageEnd: Int,
    val tatariLevel: Int?,
    val selectedForWebsite: Boolean,
    val board: List<List<String?>>,
    val placements: List<BoardPlacement>,
    val customLabel: String? = null,
    val isSmart: Boolean = false
) {
    val stageRangeLabel: String
        get() = customLabel
            ?: if (stageStart == stageEnd) "$chapter-$stageStart" else "$chapter-$stageStart – $chapter-$stageEnd"

    fun boardSignature(): String =
        board.joinToString("|") { row -> row.joinToString(",") { it ?: "_" } }
}

enum class ScreenState(val labelVi: String) {
    SETUP("Màn hình Xếp Tatari"),
    BATTLE("Đang Chiến Đấu"),
    DEFEAT("Thất Bại"),
    CHAPTER_MAP("Bản đồ ải"),
    RESTART_POPUP("Hộp thoại Đấu lại"),
    CAMP("Màn hình Trại"),
    UNKNOWN("Không xác định")
}
