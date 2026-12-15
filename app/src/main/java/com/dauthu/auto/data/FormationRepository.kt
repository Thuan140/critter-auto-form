package com.dauthu.auto.data

import android.content.Context
import com.dauthu.auto.model.BoardPlacement
import com.dauthu.auto.model.FormationEntry
import com.dauthu.auto.model.StageId
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class FormationRepository(
    private val context: Context,
    private val catalog: TatariCatalog
) {
    private val memoryCache = HashMap<Int, List<FormationEntry>>()
    private val diskCacheDir: File by lazy {
        File(context.filesDir, "formations_cache").apply { mkdirs() }
    }

    companion object {
        private const val RAW_BASE =
            "https://raw.githubusercontent.com/qaz6209031/clash-critters-formations/main"

        /**
         * Pure parser exposed for unit tests (can run without Android Context).
         */
        fun parseChapterJson(
            chapter: Int,
            jsonText: String,
            resolveFamily: (String) -> com.dauthu.auto.model.TatariFamily?
        ): List<FormationEntry> {
            val arr = JsonParser.parseString(jsonText).asJsonArray
            val result = ArrayList<FormationEntry>()
            for ((index, el) in arr.withIndex()) {
                val obj = el.asJsonObject
                val stageStart = obj.get("stage_start")?.takeIf { !it.isJsonNull }?.asInt ?: continue
                val stageEnd = obj.get("stage_end")?.takeIf { !it.isJsonNull }?.asInt ?: stageStart
                val boardArr = obj.getAsJsonArray("board") ?: continue
                if (boardArr.size() != 5) continue

                val board = ArrayList<List<String?>>(5)
                val placements = ArrayList<BoardPlacement>()
                for (r in 0 until 5) {
                    val rowArr = boardArr[r].asJsonArray
                    val rowList = ArrayList<String?>(5)
                    for (c in 0 until minOf(5, rowArr.size())) {
                        val cell = rowArr[c]
                        val formId = if (cell.isJsonNull) null else cell.asString.trim().lowercase().ifEmpty { null }
                        rowList.add(formId)
                        if (formId != null) {
                            val fam = resolveFamily(formId)
                            if (fam != null) {
                                placements.add(
                                    BoardPlacement(
                                        row = r,
                                        col = c,
                                        formId = formId,
                                        familyId = fam.familyId,
                                        element = fam.element,
                                        role = fam.role
                                    )
                                )
                            }
                        }
                    }
                    while (rowList.size < 5) rowList.add(null)
                    board.add(rowList)
                }

                if (placements.isEmpty()) continue
                val id = obj.get("source_message_id")?.takeIf { !it.isJsonNull }?.asString ?: "ch${chapter}_$index"
                val level = obj.get("tatari_level")?.takeIf { !it.isJsonNull }?.asInt
                val selected = obj.get("selected_for_website")?.takeIf { !it.isJsonNull }?.asBoolean ?: false

                result.add(
                    FormationEntry(
                        id = id,
                        chapter = chapter,
                        stageStart = stageStart,
                        stageEnd = stageEnd,
                        tatariLevel = level,
                        selectedForWebsite = selected,
                        board = board,
                        placements = placements
                    )
                )
            }
            return result
        }

        fun selectFormationsForStage(
            chapterFormations: List<FormationEntry>,
            stage: Int,
            preferLowestLevel: Boolean = false
        ): List<FormationEntry> {
            val exact = chapterFormations.filter { stage in it.stageStart..it.stageEnd }
            val candidates = if (exact.isNotEmpty()) {
                exact
            } else {
                // Fallback: nearest preceding formation in the same chapter
                chapterFormations
                    .filter { it.stageStart <= stage }
                    .maxByOrNull { it.stageEnd }
                    ?.let { listOf(it) }
                    ?: chapterFormations.minByOrNull { it.stageStart }?.let { listOf(it) }
                    ?: emptyList()
            }

            // Sort either by lowest tatariLevel first or selectedForWebsite first, then deduplicate boards
            val comparator = if (preferLowestLevel) {
                compareBy<FormationEntry> { it.tatariLevel ?: Int.MAX_VALUE }
                    .thenByDescending { it.selectedForWebsite }
            } else {
                compareByDescending<FormationEntry> { it.selectedForWebsite }
                    .thenBy { it.tatariLevel ?: Int.MAX_VALUE }
            }
            val sorted = candidates.sortedWith(comparator)
            val seen = HashSet<String>()
            return sorted.filter { seen.add(it.boardSignature()) }
        }
    }

    suspend fun getFormationsForStage(
        stageId: StageId,
        forceRefresh: Boolean = false,
        preferLowestLevel: Boolean = false
    ): List<FormationEntry> = withContext(Dispatchers.IO) {
        val chapterList = loadChapter(stageId.chapter, forceRefresh)
        selectFormationsForStage(chapterList, stageId.stage, preferLowestLevel)
    }

    suspend fun loadChapter(
        chapter: Int,
        forceRefresh: Boolean = false
    ): List<FormationEntry> = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            memoryCache[chapter]?.let { return@withContext it }
        }

        val cacheFile = File(diskCacheDir, "stage-$chapter.json")
        var jsonText: String? = null

        if (!forceRefresh && cacheFile.exists() && cacheFile.length() > 10) {
            jsonText = cacheFile.readText()
        }

        if (jsonText == null) {
            jsonText = downloadChapterJson(chapter)
            if (jsonText != null) {
                cacheFile.writeText(jsonText)
            } else if (cacheFile.exists()) {
                jsonText = cacheFile.readText()
            }
        }

        if (jsonText == null) return@withContext emptyList()

        catalog.ensureLoaded()
        val parsed = parseChapterJson(chapter, jsonText) { formId -> catalog.familyForForm(formId) }
        memoryCache[chapter] = parsed
        parsed
    }

    fun clearCache() {
        memoryCache.clear()
        diskCacheDir.listFiles()?.forEach { it.delete() }
    }

    private fun downloadChapterJson(chapter: Int): String? {
        val urlStr = "$RAW_BASE/stage-$chapter/reviewed-formations.json"
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 15_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "DauThuAuto/1.0")
            }
            if (conn.responseCode == 200) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }
}
