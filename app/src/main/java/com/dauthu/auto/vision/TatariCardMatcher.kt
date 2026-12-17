package com.dauthu.auto.vision

import android.graphics.Bitmap
import android.graphics.Color
import com.dauthu.auto.data.TatariCatalog
import com.dauthu.auto.model.Element
import com.dauthu.auto.model.Role
import com.dauthu.auto.model.TatariFamily
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure-Kotlin Tatari card portrait matcher (zero native .so dependencies,
 * runs identically on ARM64 phones and x86/x86_64 PC emulators).
 *
 * Uses flip-invariant multi-scale masked RGB ZNCC + center-weighted HSV histogram,
 * combined with 1-to-1 discriminative assignment inside the filtered (Element, Role) bucket.
 */
class TatariCardMatcher(
    private val catalog: TatariCatalog,
    private val detector: ScreenStateDetector
) {
    private data class SpriteTemplate(
        val size: Int,
        val maskIndices: IntArray,
        val rCentered: FloatArray,
        val gCentered: FloatArray,
        val bCentered: FloatArray
    )

    private data class SpriteFeature(
        val hsvHist: FloatArray,
        val templates: List<SpriteTemplate>
    )

    data class SlotCandidate(
        val row: Int,
        val col: Int,
        val rect: RectF2
    )

    data class ScannedTrayUnit(
        val familyId: String,
        val detectedTier: Int,
        val rankInElement: Int,
        val confidence: Float
    )

    private val featureCache = ConcurrentHashMap<String, SpriteFeature>()

    private val cardUiMask40: BooleanArray by lazy {
        BooleanArray(40 * 40) { idx ->
            val y = idx / 40
            val x = idx % 40
            // Exclude top "Cấp XXX" text bar, top-left Element+Role icons, and bottom star row
            val isTopText = y < 7
            val isCornerBadges = y < 22 && x < 12
            val isBottomStars = y >= 37
            !(isTopText || isCornerBadges || isBottomStars)
        }
    }

    private val centerWeights40: FloatArray by lazy {
        FloatArray(40 * 40) { idx ->
            if (!cardUiMask40[idx]) {
                0f
            } else {
                val y = idx / 40
                val x = idx % 40
                val dy = (y - 21f) / 14f
                val dx = (x - 22f) / 14f
                exp(-(dx * dx + dy * dy))
            }
        }
    }

    companion object {
        internal const val MIN_BUCKET_MATCH_SCORE_EXPANDED = 0.20f
        internal const val MIN_BUCKET_MATCH_SCORE_COLLAPSED = 0.26f
        internal const val MIN_SCAN_MATCH_SCORE = 0.25f
    }

    /**
     * Given a screenshot of the SETUP screen after filtering to (element, role),
     * maps each visible, non-empty, undeployed tray card to its best matching TatariFamily
     * using 1-to-1 greedy optimal assignment with a confidence floor so unowned units
     * are never falsely mapped to unrelated cards.
     *
     * Returns Map<familyId, SlotCandidate>.
     */
    fun matchBucketCards(
        screenBmp: Bitmap,
        geo: LayoutGeometry,
        element: Element,
        role: Role,
        filterExpanded: Boolean = true
    ): Map<String, SlotCandidate> {
        if (screenBmp.width < 16 || screenBmp.height < 16) return emptyMap()
        val bucketFamilies = catalog.familiesInBucket(element, role)
        if (bucketFamilies.isEmpty()) return emptyMap()

        // Collect all visible, non-empty, undeployed card slots (2 rows x 5 cols)
        val slots = ArrayList<SlotCandidate>()
        for (r in 0..1) {
            for (c in 0..4) {
                val rect = geo.trayCardRect(r, c, filterExpanded)
                if (!detector.isTraySlotEmpty(screenBmp, rect) && !detector.isTrayCardDeployed(screenBmp, rect)) {
                    slots.add(SlotCandidate(r, c, rect))
                }
            }
        }
        if (slots.isEmpty()) return emptyMap()

        // Fast path is ONLY safe when Role filter is expanded (tray strictly contains this single bucket)
        if (filterExpanded && bucketFamilies.size == 1 && slots.size == 1) {
            return mapOf(bucketFamilies[0].familyId to slots[0])
        }

        // When Role filter failed to expand, compare against ALL families of this element so
        // cards of other roles claim their own family during 1-to-1 assignment instead of
        // falsely colliding with target-role families.
        val candidateFamilies = if (filterExpanded) {
            bucketFamilies
        } else {
            catalog.allFamilies().filter { it.element == element }
        }
        val bucketFamilyIds = bucketFamilies.mapTo(HashSet(bucketFamilies.size)) { it.familyId }
        val minScore = if (filterExpanded) MIN_BUCKET_MATCH_SCORE_EXPANDED else MIN_BUCKET_MATCH_SCORE_COLLAPSED

        // Extract portrait features for every visible slot
        val slotPortraits = slots.map { slot -> extractCardPortrait(screenBmp, slot.rect) }

        // Compute full (slotIdx, familyIdx) score list
        data class PairScore(val slotIdx: Int, val familyId: String, val score: Float)
        val pairs = ArrayList<PairScore>(slots.size * candidateFamilies.size)

        for (sIdx in slots.indices) {
            val (cardRgb40, cardHist) = slotPortraits[sIdx]
            for (fam in candidateFamilies) {
                val score = scoreFamilyAgainstCard(fam, cardRgb40, cardHist)
                pairs.add(PairScore(sIdx, fam.familyId, score))
            }
        }

        // 1-to-1 greedy assignment with minimum confidence threshold
        pairs.sortByDescending { it.score }
        val usedSlots = HashSet<Int>()
        val usedFams = HashSet<String>()
        val result = LinkedHashMap<String, SlotCandidate>()
        for (p in pairs) {
            if (p.score < minScore) break
            if (p.slotIdx !in usedSlots && p.familyId !in usedFams) {
                usedSlots.add(p.slotIdx)
                usedFams.add(p.familyId)
                if (p.familyId in bucketFamilyIds) {
                    result[p.familyId] = slots[p.slotIdx]
                }
            }
        }
        return result
    }

    private fun extractCardPortrait(screenBmp: Bitmap, rect: RectF2): Pair<IntArray, FloatArray> {
        // Full-frame crop preserves 1:1 scale with reference sprites while cardUiMask40 masks UI badges
        val x1 = (rect.left + rect.width * 0.02f).toInt().coerceIn(0, screenBmp.width - 2)
        val y1 = (rect.top + rect.height * 0.06f).toInt().coerceIn(0, screenBmp.height - 2)
        val x2 = (rect.left + rect.width * 0.98f).toInt().coerceIn(x1 + 2, screenBmp.width)
        val y2 = (rect.top + rect.height * 0.88f).toInt().coerceIn(y1 + 2, screenBmp.height)

        val crop = Bitmap.createBitmap(screenBmp, x1, y1, x2 - x1, y2 - y1)
        val scaled = Bitmap.createScaledBitmap(crop, 40, 40, true)
        if (scaled != crop) crop.recycle()

        val pixels = IntArray(40 * 40)
        scaled.getPixels(pixels, 0, 40, 0, 0, 40, 40)
        scaled.recycle()

        val hist = computeHsvHist(pixels, centerWeights40)
        return pixels to hist
    }

    /**
     * Scans the top visible cards in a single Element tab (Role = All) after Clear All.
     * Because the game sorts your tray strongest-first (left to right), this detects
     * your real built T3/T4 Red/Gold units and their evolution tiers directly from the tray.
     */
    fun scanTopUnitsForElement(
        screenBmp: Bitmap,
        geo: LayoutGeometry,
        element: Element,
        filterExpanded: Boolean = true,
        maxCardsToRead: Int = 5
    ): List<ScannedTrayUnit> {
        if (screenBmp.width < 16 || screenBmp.height < 16) return emptyList()
        // Match against ALL families of this element first so 2-tier cards claim their own
        // 2-tier family during 1-to-1 assignment instead of falsely matching a 3-tier family!
        val allElemFamilies = catalog.allFamilies().filter { it.element == element }
        if (allElemFamilies.isEmpty()) return emptyList()
        val eligible3TierIds = allElemFamilies
            .filter { (it.forms.maxOfOrNull { f -> f.tier } ?: 1) >= 3 }
            .map { it.familyId }
            .toHashSet()

        // Game orders tray column-by-column (col 0 row 0, col 0 row 1, col 1 row 0, col 1 row 1...)
        val orderedSlots = ArrayList<SlotCandidate>(10)
        for (c in 0..4) {
            for (r in 0..1) {
                val rect = geo.trayCardRect(r, c, filterExpanded)
                if (!detector.isTraySlotEmpty(screenBmp, rect)) {
                    orderedSlots.add(SlotCandidate(r, c, rect))
                }
            }
        }
        val topSlots = orderedSlots.take(maxCardsToRead)
        if (topSlots.isEmpty()) return emptyList()

        val portraits = topSlots.map { extractCardPortrait(screenBmp, it.rect) }
        data class MatchCand(val slotIdx: Int, val familyId: String, val tier: Int, val score: Float)
        val cands = ArrayList<MatchCand>()

        for (sIdx in topSlots.indices) {
            val (cardRgb40, cardHist) = portraits[sIdx]
            for (fam in allElemFamilies) {
                val (score, bestTier) = scoreFamilyWithTier(fam, cardRgb40, cardHist)
                cands.add(MatchCand(sIdx, fam.familyId, bestTier, score))
            }
        }

        cands.sortByDescending { it.score }
        val usedSlots = HashSet<Int>()
        val usedFams = HashSet<String>()
        val out = ArrayList<ScannedTrayUnit>()
        for (m in cands) {
            if (m.score <= MIN_SCAN_MATCH_SCORE) break
            if (m.slotIdx !in usedSlots && m.familyId !in usedFams) {
                usedSlots.add(m.slotIdx)
                usedFams.add(m.familyId)
                if (m.familyId in eligible3TierIds) {
                    out.add(ScannedTrayUnit(m.familyId, m.tier, m.slotIdx, m.score))
                }
            }
        }
        return out.sortedBy { it.rankInElement }
    }

    private fun scoreFamilyWithTier(
        family: TatariFamily,
        cardPixels40: IntArray,
        cardHist: FloatArray
    ): Pair<Float, Int> {
        var best = -10f
        var bestTier = family.forms.maxOfOrNull { it.tier } ?: 1
        for (form in family.forms) {
            val feat = getOrBuildFeature(form.formId) ?: continue
            val histSim = dot(cardHist, feat.hsvHist)
            var bestZncc = -1f
            for (tmpl in feat.templates) {
                val z = bestSlidingZncc(cardPixels40, tmpl)
                if (z > bestZncc) bestZncc = z
            }
            val combined = 0.85f * bestZncc + 0.15f * histSim
            if (combined > best) {
                best = combined
                bestTier = form.tier
            }
        }
        return best to bestTier
    }

    private fun scoreFamilyAgainstCard(
        family: TatariFamily,
        cardPixels40: IntArray,
        cardHist: FloatArray
    ): Float = scoreFamilyWithTier(family, cardPixels40, cardHist).first

    private fun getOrBuildFeature(formId: String): SpriteFeature? {
        featureCache[formId]?.let { return it }
        val bmp = catalog.loadSpriteBitmap(formId) ?: return null

        val w = bmp.width
        val h = bmp.height
        val rawPixels = IntArray(w * h)
        bmp.getPixels(rawPixels, 0, w, 0, 0, w, h)

        val alphaWeights = FloatArray(w * h) { i ->
            if (Color.alpha(rawPixels[i]) > 128) 1f else 0f
        }
        val hist = computeHsvHist(rawPixels, alphaWeights)

        val templates = ArrayList<SpriteTemplate>(6)
        for (sz in intArrayOf(34, 38, 40)) {
            val scaled = Bitmap.createScaledBitmap(bmp, sz, sz, true)
            val px = IntArray(sz * sz)
            scaled.getPixels(px, 0, sz, 0, 0, sz, sz)
            if (scaled != bmp) scaled.recycle()

            buildTemplate(px, sz, flipH = false)?.let { templates.add(it) }
            buildTemplate(px, sz, flipH = true)?.let { templates.add(it) }
        }

        val feat = SpriteFeature(hist, templates)
        featureCache[formId] = feat
        return feat
    }

    private fun buildTemplate(pixels: IntArray, sz: Int, flipH: Boolean): SpriteTemplate? {
        val indices = ArrayList<Int>(sz * sz / 2)
        val rs = ArrayList<Float>(sz * sz / 2)
        val gs = ArrayList<Float>(sz * sz / 2)
        val bs = ArrayList<Float>(sz * sz / 2)

        for (y in 0 until sz) {
            for (x in 0 until sz) {
                val srcX = if (flipH) (sz - 1 - x) else x
                val px = pixels[y * sz + srcX]
                if (Color.alpha(px) > 128) {
                    indices.add(y * sz + x)
                    rs.add(Color.red(px).toFloat())
                    gs.add(Color.green(px).toFloat())
                    bs.add(Color.blue(px).toFloat())
                }
            }
        }
        if (indices.size < 35) return null

        val n = indices.size
        val meanR = rs.sum() / n
        val meanG = gs.sum() / n
        val meanB = bs.sum() / n

        val rc = FloatArray(n)
        val gc = FloatArray(n)
        val bc = FloatArray(n)
        for (i in 0 until n) {
            rc[i] = rs[i] - meanR
            gc[i] = gs[i] - meanG
            bc[i] = bs[i] - meanB
        }
        return SpriteTemplate(sz, indices.toIntArray(), rc, gc, bc)
    }

    private fun bestSlidingZncc(cardPixels40: IntArray, tmpl: SpriteTemplate): Float {
        val sz = tmpl.size
        val maxShift = 40 - sz
        val mask = tmpl.maskIndices
        val n = mask.size
        var best = -1f

        var dy = 0
        while (dy <= maxShift) {
            var dx = 0
            while (dx <= maxShift) {
                var sumR = 0f
                var sumG = 0f
                var sumB = 0f
                var sumSR = 0f
                var sumSG = 0f
                var sumSB = 0f
                var validCount = 0
                for (i in 0 until n) {
                    val mIdx = mask[i]
                    val cy = dy + (mIdx / sz)
                    val cx = dx + (mIdx % sz)
                    val cIdx = cy * 40 + cx
                    if (!cardUiMask40[cIdx]) continue
                    val px = cardPixels40[cIdx]
                    sumR += Color.red(px)
                    sumG += Color.green(px)
                    sumB += Color.blue(px)
                    sumSR += tmpl.rCentered[i]
                    sumSG += tmpl.gCentered[i]
                    sumSB += tmpl.bCentered[i]
                    validCount++
                }
                if (validCount >= 55) {
                    val meanR = sumR / validCount
                    val meanG = sumG / validCount
                    val meanB = sumB / validCount
                    val meanSR = sumSR / validCount
                    val meanSG = sumSG / validCount
                    val meanSB = sumSB / validCount

                    var dotProd = 0f
                    var cardSq = 0f
                    var sprSq = 0f
                    for (i in 0 until n) {
                        val mIdx = mask[i]
                        val cy = dy + (mIdx / sz)
                        val cx = dx + (mIdx % sz)
                        val cIdx = cy * 40 + cx
                        if (!cardUiMask40[cIdx]) continue
                        val px = cardPixels40[cIdx]
                        val dr = Color.red(px) - meanR
                        val dg = Color.green(px) - meanG
                        val db = Color.blue(px) - meanB
                        val sr = tmpl.rCentered[i] - meanSR
                        val sg = tmpl.gCentered[i] - meanSG
                        val sb = tmpl.bCentered[i] - meanSB
                        dotProd += dr * sr + dg * sg + db * sb
                        cardSq += dr * dr + dg * dg + db * db
                        sprSq += sr * sr + sg * sg + sb * sb
                    }
                    val score = dotProd / (sqrt(sprSq * cardSq) + 1e-6f)
                    if (score > best) best = score
                }
                dx += 2
            }
            dy += 2
        }
        return best
    }

    private fun computeHsvHist(pixels: IntArray, weights: FloatArray): FloatArray {
        val hBins = 18
        val sBins = 4
        val hist = FloatArray(hBins * sBins + 4)

        for (i in pixels.indices) {
            val w = weights[i]
            if (w <= 0f) continue
            val px = pixels[i]
            val r = Color.red(px) / 255f
            val g = Color.green(px) / 255f
            val b = Color.blue(px) / 255f

            val cMax = max(r, max(g, b))
            val cMin = min(r, min(g, b))
            if (cMax <= 0.10f) continue
            val delta = cMax - cMin
            val s = if (cMax > 1e-4f) delta / cMax else 0f

            if (s < 0.16f) {
                val vi = (cMax * 4f).toInt().coerceIn(0, 3)
                hist[hBins * sBins + vi] += w * 0.6f
            } else {
                val hRaw = when {
                    delta < 1e-4f -> 0f
                    cMax == r -> ((g - b) / delta) % 6f
                    cMax == g -> ((b - r) / delta) + 2f
                    else -> ((r - g) / delta) + 4f
                }
                val hNorm = ((hRaw + 6f) % 6f) / 6f
                val hi = (hNorm * hBins).toInt().coerceIn(0, hBins - 1)
                val si = (s * sBins).toInt().coerceIn(0, sBins - 1)
                hist[hi * sBins + si] += w
            }
        }

        var sumSq = 0f
        for (v in hist) sumSq += v * v
        val norm = sqrt(sumSq) + 1e-6f
        for (i in hist.indices) hist[i] /= norm
        return hist
    }

    private fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }
}
