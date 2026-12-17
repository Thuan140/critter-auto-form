package com.dauthu.auto

import com.dauthu.auto.data.FormationRepository
import com.dauthu.auto.model.Element
import com.dauthu.auto.model.Role
import com.dauthu.auto.model.StageId
import com.dauthu.auto.model.TatariFamily
import com.dauthu.auto.model.TatariForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormationParsingTest {

    private val dummyFamily = TatariFamily(
        familyId = "zappur",
        name = "Zappur",
        element = Element.LIGHTNING,
        role = Role.SUPPORT,
        forms = listOf(TatariForm("zappur", "Zappur", 1))
    )

    @Test
    fun parseStageIdHandlesOcrNoise() {
        assertEquals(StageId(17, 6), StageId.parse("17-6"))
        assertEquals(StageId(8, 3), StageId.parse(" 8 – 3 "))
        assertEquals(StageId(10, 20), StageId.parse("I0-2O"))
        assertEquals(StageId(12, 4), StageId.parse("|2−4"))
        assertNull(StageId.parse("Cấp 438"))
    }

    @Test
    fun selectFormationsOrdersPrimaryAndDeduplicates() {
        val sampleJson = """
            [
              {
                "source_message_id": "alt_low",
                "stage_start": 6,
                "stage_end": 9,
                "tatari_level": 290,
                "selected_for_website": false,
                "board": [
                  [null, null, null, null, null],
                  ["zappur", null, null, null, null],
                  [null, null, null, null, null],
                  [null, null, null, null, null],
                  [null, null, null, null, null]
                ]
              },
              {
                "source_message_id": "primary",
                "stage_start": 6,
                "stage_end": 9,
                "tatari_level": 302,
                "selected_for_website": true,
                "board": [
                  [null, "zappur", null, null, null],
                  [null, null, null, null, null],
                  [null, null, null, null, null],
                  [null, null, null, null, null],
                  [null, null, null, null, null]
                ]
              },
              {
                "source_message_id": "duplicate_of_primary",
                "stage_start": 6,
                "stage_end": 9,
                "tatari_level": 310,
                "selected_for_website": false,
                "board": [
                  [null, "zappur", null, null, null],
                  [null, null, null, null, null],
                  [null, null, null, null, null],
                  [null, null, null, null, null],
                  [null, null, null, null, null]
                ]
              }
            ]
        """.trimIndent()

        val all = FormationRepository.parseChapterJson(17, sampleJson) { dummyFamily }
        val selected = FormationRepository.selectFormationsForStage(all, 6)

        assertEquals(2, selected.size)
        assertEquals("primary", selected[0].id)
        assertEquals("alt_low", selected[1].id)
        assertEquals(1, selected[0].placements.size)
        assertEquals(0, selected[0].placements[0].row)
        assertEquals(1, selected[0].placements[0].col)

        val lowestFirst = FormationRepository.selectFormationsForStage(all, 6, preferLowestLevel = true)
        assertEquals("alt_low", lowestFirst[0].id)
        assertEquals("primary", lowestFirst[1].id)
    }
}
