package com.dauthu.auto.service

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import com.dauthu.auto.data.FormationRepository
import com.dauthu.auto.data.RosterStore
import com.dauthu.auto.data.TatariCatalog
import com.dauthu.auto.model.AutoConfig
import com.dauthu.auto.model.BoardPlacement
import com.dauthu.auto.model.ConfigStore
import com.dauthu.auto.model.Element
import com.dauthu.auto.model.FormationEntry
import com.dauthu.auto.model.FormationSourceMode
import com.dauthu.auto.model.Role
import com.dauthu.auto.model.ScreenState
import com.dauthu.auto.model.StageId
import com.dauthu.auto.vision.BattleLaneAnalyzer
import com.dauthu.auto.vision.EnemyBoardInfo
import com.dauthu.auto.vision.EnemyBoardReader
import com.dauthu.auto.vision.LayoutGeometry
import com.dauthu.auto.vision.ScreenStateDetector
import com.dauthu.auto.vision.SmartFormationSolver
import com.dauthu.auto.vision.StageOcrEngine
import com.dauthu.auto.vision.TatariCardMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Prevents a single-frame OCR misread (e.g. skill explosions covering the stage pill during BATTLE)
 * from wiping adaptive lane pressure and tried formations. Requires [requiredConfirmations]
 * consecutive matching readings before confirming a transition to a different stage.
 */
internal class StageTransitionDebouncer(
    private val requiredConfirmations: Int = 2
) {
    private var pendingStage: StageId? = null
    private var pendingCount: Int = 0

    fun reset() {
        pendingStage = null
        pendingCount = 0
    }

    fun observe(detected: StageId?, currentTracked: StageId?): StageId? {
        if (detected == null || detected == currentTracked) {
            reset()
            return null
        }
        if (currentTracked == null) {
            reset()
            return detected
        }
        if (detected == pendingStage) {
            pendingCount++
        } else {
            pendingStage = detected
            pendingCount = 1
        }
        if (pendingCount >= requiredConfirmations) {
            val confirmed = detected
            reset()
            return confirmed
        }
        return null
    }
}

/**
 * Core state-machine automation engine:
 * - Cruises continuously while the game's built-in Auto Battle wins stages.
 * - On DEFEAT (or round Boss stop on map/setup), reads the current stage via OCR,
 *   fetches Critter Formations data, clears the board, expands the dual Role x Element
 *   filter bar, matches & drags each Tatari into its exact 5x5 cell, and taps Auto Battle.
 * - Cycles through alternative formations (Form 1 -> Form 2 -> Form 3) automatically on defeat.
 */
class AutomationEngine(context: Context) {

    private val appContext = context.applicationContext
    private val configStore = ConfigStore(appContext)
    private val rosterStore = RosterStore(appContext)
    val catalog = TatariCatalog.getInstance(appContext)
    val repository = FormationRepository(appContext, catalog)
    private val detector = ScreenStateDetector()
    private val ocr = StageOcrEngine()
    private val enemyReader = EnemyBoardReader()
    private val smartSolver = SmartFormationSolver()
    private val battleAnalyzer = BattleLaneAnalyzer()
    private val matcher = TatariCardMatcher(catalog, detector)

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        AutoStateBus.update { it.copy(isRunning = false, isArranging = false) }
        AutoStateBus.log("Lỗi không mong muốn: ${throwable.message ?: throwable::class.simpleName}")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + exceptionHandler)
    private var loopJob: Job? = null
    private var oneShotJob: Job? = null

    private var trackedStage: StageId? = null
    private var stageFormations: List<FormationEntry> = emptyList()
    private var currentFormIndex: Int = 0
    private var currentFormAttempts: Int = 0
    private var lastDeployedSignature: String? = null
    private var pendingDefeatSwitch: Boolean = false
    private var stageLanePressure: FloatArray = FloatArray(5)
    private var adaptiveRebuildsDone: Int = 0
    private var webFallbackLoadedForStage: Boolean = false
    private val triedSignaturesForStage = HashSet<String>()
    private var defeatAlreadyHandledForBattle: Boolean = false
    private var arrangeOnStartPending: Boolean = false
    private var startRestartAttempts: Int = 0
    private val battleStageDebouncer = StageTransitionDebouncer(requiredConfirmations = 2)

    private var lastRosterVersion: Long = RosterStore.rosterVersion.value
    private var lastCacheVersion: Long = FormationRepository.cacheVersion.value
    private var lastFormationConfigKey: String = ""

    private var unknownSinceMs: Long = 0L
    private var unknownWarned: Boolean = false
    private var battleStageSinceMs: Long = 0L
    private var battleStuckWarned: Boolean = false

    companion object {
        private const val UNKNOWN_WARN_MS = 45_000L
        private const val UNKNOWN_STOP_MS = 120_000L
        private const val BATTLE_STUCK_WARN_MS = 300_000L
    }

    private fun isBusy(): Boolean = loopJob?.isActive == true || oneShotJob?.isActive == true

    private fun resetWatchdog() {
        unknownSinceMs = 0L
        unknownWarned = false
        battleStageSinceMs = 0L
        battleStuckWarned = false
    }

    private fun configKeyFor(cfg: AutoConfig): String =
        "${cfg.formationMode.key}|${cfg.maxDeployUnits}|${cfg.preferLowestLevel}"

    /**
     * Invalidates cached in-memory stage formations whenever the user edits their Roster,
     * clears web cache, or changes formation source/unit-limit settings.
     */
    private fun syncExternalChanges(cfg: AutoConfig): Boolean {
        val curRosterVer = RosterStore.rosterVersion.value
        val curCacheVer = FormationRepository.cacheVersion.value
        val curCfgKey = configKeyFor(cfg)
        val hadBaseline = lastFormationConfigKey.isNotEmpty()
        val changed = hadBaseline && (
            curRosterVer != lastRosterVersion ||
                curCacheVer != lastCacheVersion ||
                curCfgKey != lastFormationConfigKey
            )
        lastRosterVersion = curRosterVer
        lastCacheVersion = curCacheVer
        lastFormationConfigKey = curCfgKey

        if (changed) {
            stageFormations = emptyList()
            currentFormIndex = 0
            currentFormAttempts = 0
            lastDeployedSignature = null
            pendingDefeatSwitch = true
            stageLanePressure = FloatArray(5)
            adaptiveRebuildsDone = 0
            webFallbackLoadedForStage = false
            triedSignaturesForStage.clear()
            AutoStateBus.log("Phát hiện thay đổi Kho/Cấu hình/Cache -> Tính lại đội hình")
        }
        return changed
    }

    private fun resetStageTracking(newStage: StageId?) {
        trackedStage = newStage
        stageFormations = emptyList()
        currentFormIndex = 0
        currentFormAttempts = 0
        pendingDefeatSwitch = false
        defeatAlreadyHandledForBattle = false
        stageLanePressure = FloatArray(5)
        adaptiveRebuildsDone = 0
        webFallbackLoadedForStage = false
        triedSignaturesForStage.clear()
        battleStageDebouncer.reset()
        battleAnalyzer.reset()
        battleStageSinceMs = 0L
        battleStuckWarned = false
    }

    fun startLoop() {
        if (loopJob?.isActive == true) return
        if (oneShotJob?.isActive == true) {
            AutoStateBus.log("Đang xếp đội hình / quét kho, hãy đợi xong trước khi bật Auto")
            return
        }
        if (AutoAccessibilityService.instance == null) {
            AutoStateBus.log("Chưa bật quyền Trợ năng (Accessibility)!")
            return
        }
        if (!AutoAccessibilityService.supportsNativeScreenshot() && ScreenCaptureService.instance == null) {
            AutoStateBus.log("Chưa bật quyền Chụp màn hình (Android 9-10)!")
            return
        }

        catalog.ensureLoaded()
        resetWatchdog()
        arrangeOnStartPending = true
        startRestartAttempts = 0
        AutoStateBus.update { it.copy(isRunning = true) }
        AutoStateBus.log("Bắt đầu Auto -> Kiểm tra màn hình hiện tại & xếp đội hình ngay")

        loopJob = scope.launch {
            try {
                while (isActive) {
                    val cfg = configStore.load()
                    runSingleTick(cfg)
                    delay(cfg.pollIntervalMs)
                }
            } catch (_: CancellationException) {
                // Normal stop
            } catch (e: Exception) {
                AutoStateBus.log("Lỗi vòng lặp: ${e.message}")
            } finally {
                AutoStateBus.update { it.copy(isRunning = false, isArranging = false) }
            }
        }
    }

    fun stopLoop(logManualStop: Boolean = true) {
        val hadWork = isBusy()
        loopJob?.cancel()
        loopJob = null
        oneShotJob?.cancel()
        oneShotJob = null
        arrangeOnStartPending = false
        startRestartAttempts = 0
        AutoStateBus.update { it.copy(isRunning = false, isArranging = false) }
        if (hadWork && logManualStop) {
            AutoStateBus.log("Đã tạm dừng Auto")
        }
    }

    fun destroy() {
        stopLoop()
        scope.cancel()
        ocr.close()
    }

    /**
     * One-tap auto-calibration on the SETUP screen: locates the top white enemy box and the
     * bottom green "Triển Khai Nhanh" button, saves exact topOffsetYDp + trayOffsetYDp, and
     * immediately refreshes the live calibration grid overlay.
     */
    fun autoCalibrateFromSetup() {
        if (isBusy()) {
            AutoStateBus.log("Đang có thao tác khác chạy, hãy đợi xong trước khi tự căn chỉnh")
            return
        }
        oneShotJob = scope.launch {
            try {
                val acc = AutoAccessibilityService.instance ?: run {
                    AutoStateBus.log("Chưa bật Accessibility!")
                    return@launch
                }
                if (!AutoAccessibilityService.supportsNativeScreenshot() && ScreenCaptureService.instance == null) {
                    AutoStateBus.log("Chưa bật Chụp màn hình!")
                    return@launch
                }
                val cfg = configStore.load()
                val geo = buildGeometry(acc, cfg)
                val bmp = grabScreen(acc) ?: run {
                    AutoStateBus.log("Không chụp được màn hình để căn chỉnh!")
                    return@launch
                }
                val calibrated = try {
                    detector.autoCalibrateSetup(bmp, geo.density)
                } finally {
                    bmp.recycle()
                }
                if (calibrated == null) {
                    AutoStateBus.log("Không tìm thấy nút xanh Triển Khai Nhanh — hãy mở Màn hình Xếp Tatari rồi bấm 🎯!")
                    return@launch
                }
                val (topDp, trayDp) = calibrated
                val updated = cfg.copy(
                    topOffsetYDp = kotlin.math.round(topDp),
                    trayOffsetYDp = kotlin.math.round(trayDp),
                    gridOffsetYDp = 0f
                )
                configStore.save(updated)
                FloatingControlService.refreshCalibrationOverlay(updated)
                AutoStateBus.log(
                    "Đã tự căn chỉnh: Trên ${updated.topOffsetYDp.toInt()}dp, " +
                        "Dưới ${updated.trayOffsetYDp.toInt()}dp, Lưới 0dp"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AutoStateBus.log("Lỗi khi tự căn chỉnh: ${e.message}")
            }
        }
    }

    /**
     * Scans the user's top built Tatari directly from the in-game tray across all 5 Elements
     * (since the game already sorts your tray strongest-first!). Disables unbuilt/trash units
     * and saves the detected built units + their evolution tiers into RosterStore.
     */
    fun scanMyRosterFromGame() {
        if (isBusy()) {
            AutoStateBus.log("Đang có thao tác khác chạy, hãy đợi xong hoặc tạm dừng trước khi quét Kho")
            return
        }
        oneShotJob = scope.launch {
            try {
                val acc = AutoAccessibilityService.instance ?: run {
                    AutoStateBus.log("Chưa bật Accessibility!")
                    return@launch
                }
                if (!AutoAccessibilityService.supportsNativeScreenshot() && ScreenCaptureService.instance == null) {
                    AutoStateBus.log("Chưa bật Chụp màn hình!")
                    return@launch
                }
                catalog.ensureLoaded()
                val cfg = configStore.load()
                val geo = buildGeometry(acc, cfg)
                val initBmp = grabScreen(acc) ?: run {
                    AutoStateBus.log("Chưa chụp được màn hình!")
                    return@launch
                }
                val initVisionGeo = geoForBitmap(initBmp, geo, cfg)
                try {
                    val state = detector.detect(initBmp, initVisionGeo)
                    if (state != ScreenState.SETUP) {
                        AutoStateBus.log("Hãy mở Màn hình Xếp Tatari trước khi bấm 🔍 Quét kho!")
                        return@launch
                    }
                } finally {
                    initBmp.recycle()
                }

                AutoStateBus.update { it.copy(isArranging = true) }
                AutoStateBus.log("Đang quét dàn Tatari mạnh nhất acc bạn (5 hệ)...")
                try {
                    val expanded = ensureFilterExpanded(acc, geo, cfg)

                    // Clear board so every card is bright & undeployed
                    val clearBtn = geo.clearAllButton(filterExpanded = expanded)
                    acc.tap(clearBtn.x, clearBtn.y)
                    delay(480)

                    // Set Role filter to All so each Element shows ALL strongest units of that element
                    if (expanded) {
                        val rAll = geo.roleFilterAll()
                        acc.tap(rAll.x, rAll.y)
                        delay(200)
                    }

                    val families = catalog.allFamilies()
                    val existing = rosterStore.loadAll(families)
                    val updated = existing.mapValues { (_, v) -> v.copy(enabled = false) }.toMutableMap()
                    val foundNames = ArrayList<String>()

                    for (el in Element.entries) {
                        val eBtn = geo.elementFilterButton(el)
                        acc.tap(eBtn.x, eBtn.y)
                        delay(380)

                        val bmp = grabScreen(acc) ?: continue
                        val visionGeo = geoForBitmap(bmp, geo, cfg)
                        val topUnits = try {
                            matcher.scanTopUnitsForElement(bmp, visionGeo, el, filterExpanded = expanded, maxCardsToRead = 4)
                        } finally {
                            bmp.recycle()
                        }

                        for (u in topUnits) {
                            val cur = updated[u.familyId] ?: continue
                            val prio = if (u.rankInElement < 2) 3 else 2
                            updated[u.familyId] = cur.copy(
                                enabled = true,
                                tier = u.detectedTier,
                                priority = prio
                            )
                            foundNames.add("${u.familyId}(T${u.detectedTier})")
                        }
                    }

                    // Reset Element filter back to All
                    val eAll = geo.elementFilterAll()
                    acc.tap(eAll.x, eAll.y)
                    delay(200)

                    if (foundNames.size >= 5) {
                        rosterStore.saveAll(updated)
                        // Clear cached stage formations so next arrange immediately uses the freshly scanned roster
                        stageFormations = emptyList()
                        AutoStateBus.log("Quét xong ${foundNames.size} con mạnh nhất: ${foundNames.take(8).joinToString(", ")}...")
                    } else {
                        AutoStateBus.log("Quét được quá ít (${foundNames.size} con) -> giữ nguyên Kho cũ, hãy kiểm tra lưới ⊞")
                    }
                } finally {
                    AutoStateBus.update { it.copy(isArranging = false) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AutoStateBus.update { it.copy(isArranging = false) }
                AutoStateBus.log("Lỗi khi quét Kho: ${e.message}")
            }
        }
    }

    /**
     * One-shot helper triggered from floating overlay ("Xếp ải này" ⚡ or "Form kế tiếp" ⏭)
     * to read the current stage on SETUP screen and arrange its formation.
     */
    fun arrangeCurrentStageOnce(startBattleAfter: Boolean = false, advanceToNextForm: Boolean = false) {
        if (isBusy()) {
            AutoStateBus.log("Đang có thao tác khác chạy, hãy đợi xong hoặc dừng trước khi xếp tay")
            return
        }
        oneShotJob = scope.launch {
            try {
                val acc = AutoAccessibilityService.instance ?: run {
                    AutoStateBus.log("Chưa bật Accessibility!")
                    return@launch
                }
                if (!AutoAccessibilityService.supportsNativeScreenshot() && ScreenCaptureService.instance == null) {
                    AutoStateBus.log("Chưa bật Chụp màn hình!")
                    return@launch
                }
                catalog.ensureLoaded()
                val cfg = configStore.load()
                val geo = buildGeometry(acc, cfg)
                val bmp = grabScreen(acc) ?: run {
                    AutoStateBus.log("Chưa lấy được khung hình, thử lại sau 1 giây")
                    return@launch
                }
                val visionGeo = geoForBitmap(bmp, geo, cfg)
                val state: ScreenState
                val detectedInFrame: StageId?
                val enemyBoard: EnemyBoardInfo
                try {
                    state = detector.detect(bmp, visionGeo)
                    if (state != ScreenState.SETUP) {
                        AutoStateBus.log("Hãy mở Màn hình Xếp Tatari trước (hiện tại: ${state.labelVi})")
                        return@launch
                    }
                    detectedInFrame = ocr.readStageId(bmp, visionGeo)
                    enemyBoard = enemyReader.readEnemyBoard(bmp, visionGeo)
                } finally {
                    // Recycle initial full-res screenshot immediately before deploying (saves ~10MB RAM)
                    bmp.recycle()
                }

                try {
                    val detectedStage = detectedInFrame ?: retryStageOcr(acc, geo, cfg)
                    val stage = detectedStage ?: trackedStage ?: StageId(0, 0)
                    val stageLabel = if (stage.chapter > 0) stage.toString() else "?"
                    if (enemyBoard.totalEnemies > 0) {
                        AutoStateBus.update { it.copy(lastEnemyBoard = enemyBoard) }
                    }
                    AutoStateBus.log("Địch $stageLabel: ${enemyBoard.summaryText()}")

                    val externalChanged = syncExternalChanges(cfg)
                    if (stage != trackedStage) {
                        resetStageTracking(stage)
                    }

                    var forms = if (advanceToNextForm && !externalChanged && stageFormations.isNotEmpty()) {
                        stageFormations
                    } else {
                        buildCandidateFormations(
                            stage = stage,
                            enemyBoard = enemyBoard,
                            cfg = cfg,
                            includeWebForSmartThenWeb = webFallbackLoadedForStage
                        )
                    }

                    // Lazy-load Web fallback when pressing ⏭ past the last Smart variant in SMART_THEN_WEB
                    if (advanceToNextForm &&
                        cfg.formationMode == FormationSourceMode.SMART_THEN_WEB &&
                        !webFallbackLoadedForStage &&
                        forms.isNotEmpty() &&
                        currentFormIndex >= forms.lastIndex &&
                        stage.chapter > 0
                    ) {
                        webFallbackLoadedForStage = true
                        AutoStateBus.log("Đang tải thêm Form Web dự phòng cho ải $stageLabel...")
                        val existingSigs = forms.mapTo(HashSet(forms.size)) { it.boardSignature() }
                        val extraWeb = repository.getFormationsForStage(stage, preferLowestLevel = cfg.preferLowestLevel)
                            .filter { existingSigs.add(it.boardSignature()) }
                        if (extraWeb.isNotEmpty()) {
                            forms = forms + extraWeb
                        }
                    }

                    if (forms.isEmpty()) {
                        AutoStateBus.log("Không tạo/tìm được đội hình cho ải $stageLabel (kiểm tra Kho Tatari của bạn)")
                        return@launch
                    }
                    val nextIdx = if (advanceToNextForm && forms.size > 1) {
                        (currentFormIndex + 1) % forms.size
                    } else {
                        0
                    }
                    stageFormations = forms
                    currentFormIndex = nextIdx
                    AutoStateBus.update {
                        it.copy(
                            isArranging = true,
                            currentStage = stage.takeIf { s -> s.chapter > 0 },
                            formationIndex = nextIdx,
                            formationTotal = forms.size
                        )
                    }
                    val placed = deployFormation(acc, geo, cfg, forms[nextIdx])
                    if (placed > 0) {
                        lastDeployedSignature = forms[nextIdx].boardSignature()
                        if (startBattleAfter) {
                            delay(350)
                            acc.tap(geo.setupAutoBattleRect().centerX, geo.setupAutoBattleRect().centerY)
                            AutoStateBus.log("Đã bấm Tự Động Chiến Đấu cho ải $stageLabel")
                        }
                    } else {
                        AutoStateBus.log("Không xếp được Tatari nào (0/${forms[nextIdx].placements.size}) — kiểm tra khung căn chỉnh ⊞!")
                    }
                } finally {
                    AutoStateBus.update { it.copy(isArranging = false) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AutoStateBus.update { it.copy(isArranging = false) }
                AutoStateBus.log("Lỗi khi xếp đội hình: ${e.message}")
            }
        }
    }

    private suspend fun runSingleTick(cfg: AutoConfig) {
        val acc = AutoAccessibilityService.instance ?: return
        val geo = buildGeometry(acc, cfg)

        val bmp = grabScreen(acc) ?: return
        val visionGeo = geoForBitmap(bmp, geo, cfg)
        val state: ScreenState
        val stageInFrame: StageId?
        val enemyBoardInFrame: EnemyBoardInfo?
        try {
            state = detector.detect(bmp, visionGeo)
            stageInFrame = if (state == ScreenState.SETUP || state == ScreenState.BATTLE) {
                ocr.readStageId(bmp, visionGeo)
            } else null
            enemyBoardInFrame = if (state == ScreenState.SETUP) {
                enemyReader.readEnemyBoard(bmp, visionGeo)
            } else null
            if (state == ScreenState.BATTLE) {
                battleAnalyzer.recordBattleFrame(bmp, visionGeo)
            }
        } finally {
            bmp.recycle()
        }

        AutoStateBus.update { it.copy(screenState = state) }

        val nowMs = SystemClock.elapsedRealtime()
        if (state != ScreenState.UNKNOWN) {
            unknownSinceMs = 0L
            unknownWarned = false
        }
        if (state != ScreenState.BATTLE) {
            battleStageSinceMs = 0L
            battleStuckWarned = false
        }

        when (state) {
            ScreenState.BATTLE -> {
                defeatAlreadyHandledForBattle = false
                if (arrangeOnStartPending) {
                    if (startRestartAttempts < 3) {
                        startRestartAttempts++
                        AutoStateBus.log("Đang trong trận -> Bấm Đấu lại để về xếp đội hình ngay (lần $startRestartAttempts/3)")
                        val restartBtn = geo.battleRestartButton()
                        acc.tap(restartBtn.x, restartBtn.y)
                        delay(900)
                        return
                    } else {
                        arrangeOnStartPending = false
                        AutoStateBus.log("Không mở được hộp thoại Đấu lại -> Tiếp tục theo dõi trận đấu")
                    }
                }
                val confirmedNewStage = battleStageDebouncer.observe(stageInFrame, trackedStage)
                if (confirmedNewStage != null) {
                    resetStageTracking(confirmedNewStage)
                    AutoStateBus.update {
                        it.copy(
                            currentStage = confirmedNewStage,
                            formationIndex = 0,
                            formationTotal = 0
                        )
                    }
                    AutoStateBus.log("Đang auto qua ải $confirmedNewStage")
                }
                if (battleStageSinceMs == 0L) {
                    battleStageSinceMs = nowMs
                } else if (!battleStuckWarned && nowMs - battleStageSinceMs >= BATTLE_STUCK_WARN_MS) {
                    battleStuckWarned = true
                    AutoStateBus.log("Cảnh báo: Đứng trong trận ${trackedStage?.takeIf { it.chapter > 0 } ?: "?"} quá 5 phút (kiểm tra kết nối/popup)")
                }
            }

            ScreenState.DEFEAT -> {
                battleStageDebouncer.reset()
                if (arrangeOnStartPending) {
                    resetStageTracking(trackedStage)
                    AutoStateBus.log("Đang ở màn Thất bại -> Bấm Thử Lại để xếp đội hình mới ngay")
                    acc.tap(geo.defeatRetryRect().centerX, geo.defeatRetryRect().centerY)
                    delay(900)
                    return
                }
                if (!defeatAlreadyHandledForBattle) {
                    defeatAlreadyHandledForBattle = true
                    currentFormAttempts++
                    AutoStateBus.log("Thất bại ải ${trackedStage?.takeIf { it.chapter > 0 } ?: "?"} (lần $currentFormAttempts/${cfg.retriesPerFormation})")
                    if (currentFormAttempts >= cfg.retriesPerFormation) {
                        currentFormAttempts = 0
                        pendingDefeatSwitch = true

                        val failedForm = stageFormations.getOrNull(currentFormIndex)
                        (failedForm?.boardSignature() ?: lastDeployedSignature)?.let {
                            triedSignaturesForStage.add(it)
                        }

                        // Diagnose which lanes collapsed vs won big from final battle frames
                        val diag = battleAnalyzer.diagnoseDefeat(stageLanePressure)
                        stageLanePressure = diag.updatedPressure
                        val hasLaneShift = diag.breachedLanes.isNotEmpty() || diag.strongLanes.isNotEmpty()

                        // Only trigger adaptive Smart rebuild when the failed formation was Smart (or none yet),
                        // preventing WEB_THEN_SMART from resetting back to an already-failed Web Form #1!
                        val canRebuildSmart = hasLaneShift &&
                            cfg.formationMode != FormationSourceMode.WEB_ONLY &&
                            adaptiveRebuildsDone < 2 &&
                            (failedForm == null || failedForm.isSmart)

                        if (canRebuildSmart) {
                            adaptiveRebuildsDone++
                            stageFormations = emptyList()
                            currentFormIndex = 0
                            AutoStateBus.log("Phân tích thua (đợt $adaptiveRebuildsDone): ${diag.summaryVi}")
                        } else {
                            var nextIdx = currentFormIndex + 1
                            while (nextIdx < stageFormations.size &&
                                stageFormations[nextIdx].boardSignature() in triedSignaturesForStage
                            ) {
                                nextIdx++
                            }
                            currentFormIndex = nextIdx
                            if (stageFormations.isNotEmpty() && currentFormIndex >= stageFormations.size) {
                                val canLazyLoadWeb = cfg.formationMode == FormationSourceMode.SMART_THEN_WEB &&
                                    !webFallbackLoadedForStage &&
                                    (trackedStage?.chapter ?: 0) > 0
                                if (canLazyLoadWeb) {
                                    webFallbackLoadedForStage = true
                                    stageFormations = emptyList()
                                    currentFormIndex = 0
                                    AutoStateBus.log("Đã thử hết biến thể Tự tính -> Chuyển sang đội hình Web dự phòng...")
                                } else {
                                    AutoStateBus.log("Đã thử hết ${stageFormations.size} đội hình cho ải ${trackedStage?.takeIf { it.chapter > 0 } ?: "?"} -> Tạm dừng!")
                                    stopLoop(logManualStop = false)
                                    return
                                }
                            }
                        }
                    }
                } else {
                    AutoStateBus.log("Vẫn đang ở màn Thất bại -> Bấm lại nút Thử Lại")
                }
                // Tap "Thử Lại" [12] -> returns to SETUP screen
                acc.tap(geo.defeatRetryRect().centerX, geo.defeatRetryRect().centerY)
                delay(900)
            }

            ScreenState.SETUP -> {
                battleStageDebouncer.reset()
                defeatAlreadyHandledForBattle = false
                syncExternalChanges(cfg)
                val resolvedStage = stageInFrame ?: retryStageOcr(acc, geo, cfg) ?: trackedStage ?: StageId(0, 0)
                val resolvedLabel = if (resolvedStage.chapter > 0) resolvedStage.toString() else "?"
                if (enemyBoardInFrame != null && enemyBoardInFrame.totalEnemies > 0) {
                    AutoStateBus.update { it.copy(lastEnemyBoard = enemyBoardInFrame) }
                }
                val forceFreshOnStart = arrangeOnStartPending
                if (resolvedStage != trackedStage || forceFreshOnStart) {
                    resetStageTracking(resolvedStage)
                    if (forceFreshOnStart) {
                        lastDeployedSignature = null
                        pendingDefeatSwitch = true
                    }
                }
                if (stageFormations.isEmpty()) {
                    val enemies = enemyBoardInFrame ?: EnemyBoardInfo(emptyList())
                    if (enemies.totalEnemies > 0) {
                        AutoStateBus.log("Địch $resolvedLabel: ${enemies.summaryText()}")
                    }
                    stageFormations = buildCandidateFormations(
                        stage = resolvedStage,
                        enemyBoard = enemies,
                        cfg = cfg,
                        lanePressure = stageLanePressure,
                        excludeSignatures = triedSignaturesForStage,
                        includeWebForSmartThenWeb = webFallbackLoadedForStage
                    )
                    currentFormIndex = 0
                    currentFormAttempts = 0
                    pendingDefeatSwitch = true
                }

                if (stageFormations.isEmpty()) {
                    arrangeOnStartPending = false
                    startRestartAttempts = 0
                    if (triedSignaturesForStage.isNotEmpty()) {
                        AutoStateBus.log("Đã thử hết mọi đội hình khả dụng cho ải $resolvedLabel -> Tạm dừng!")
                        stopLoop(logManualStop = false)
                        return
                    }
                    AutoStateBus.log("Chưa có đội hình cho ải $resolvedLabel -> Bấm đánh với đội hình hiện tại")
                    acc.tap(geo.setupAutoBattleRect().centerX, geo.setupAutoBattleRect().centerY)
                    delay(1200)
                    return
                }

                if (currentFormIndex >= stageFormations.size) {
                    arrangeOnStartPending = false
                    startRestartAttempts = 0
                    AutoStateBus.log("Đã hết đội hình thay thế cho ải $resolvedLabel -> Tạm dừng!")
                    stopLoop(logManualStop = false)
                    return
                }

                val target = stageFormations[currentFormIndex]
                AutoStateBus.update {
                    it.copy(
                        currentStage = resolvedStage.takeIf { s -> s.chapter > 0 },
                        formationIndex = currentFormIndex,
                        formationTotal = stageFormations.size
                    )
                }

                val needArrange = forceFreshOnStart || pendingDefeatSwitch || (lastDeployedSignature != target.boardSignature())
                if (needArrange) {
                    AutoStateBus.update { it.copy(isArranging = true) }
                    val placed = try {
                        deployFormation(acc, geo, cfg, target)
                    } finally {
                        AutoStateBus.update { it.copy(isArranging = false) }
                    }
                    if (placed == 0 && target.placements.isNotEmpty()) {
                        AutoStateBus.log("Không xếp được Tatari nào (0/${target.placements.size}) -> Tạm dừng để kiểm tra căn chỉnh ⊞!")
                        stopLoop(logManualStop = false)
                        return
                    }
                    lastDeployedSignature = target.boardSignature()
                    pendingDefeatSwitch = false
                }
                arrangeOnStartPending = false
                startRestartAttempts = 0

                delay(350)
                acc.tap(geo.setupAutoBattleRect().centerX, geo.setupAutoBattleRect().centerY)
                AutoStateBus.log("Vào trận $resolvedLabel (Form ${currentFormIndex + 1}/${stageFormations.size})")
                delay(1400)
            }

            ScreenState.CHAPTER_MAP -> {
                if (cfg.autoEnterFromMap || arrangeOnStartPending) {
                    AutoStateBus.log("Ở bản đồ ải (hoặc dừng Boss tròn) -> Bấm Chiến Đấu")
                    acc.tap(geo.mapBattleRect().centerX, geo.mapBattleRect().centerY)
                    delay(1000)
                }
            }

            ScreenState.RESTART_POPUP -> {
                AutoStateBus.log("Xác nhận quay về màn hình Xếp Tatari")
                acc.tap(geo.restartConfirmRect().centerX, geo.restartConfirmRect().centerY)
                delay(900)
            }

            ScreenState.CAMP -> {
                if (cfg.autoEnterFromMap || arrangeOnStartPending) {
                    AutoStateBus.log("Đang ở trại -> Vào mục Chiến Đấu")
                    val p = geo.campBattleTabButton()
                    acc.tap(p.x, p.y)
                    delay(1000)
                }
            }

            ScreenState.UNKNOWN -> {
                // Waiting through transition/victory animation, with anti-stuck watchdog
                if (unknownSinceMs == 0L) {
                    unknownSinceMs = nowMs
                } else {
                    val stuckMs = nowMs - unknownSinceMs
                    if (stuckMs >= UNKNOWN_STOP_MS) {
                        AutoStateBus.log("Kẹt màn hình không xác định > 2 phút (popup/mất mạng?) -> Tạm dừng Auto an toàn!")
                        stopLoop(logManualStop = false)
                    } else if (!unknownWarned && stuckMs >= UNKNOWN_WARN_MS) {
                        unknownWarned = true
                        AutoStateBus.log("Cảnh báo: Không nhận diện được màn hình > 45s (có popup quảng cáo/sự kiện?)")
                    }
                }
            }
        }
    }

    private suspend fun deployFormation(
        acc: AutoAccessibilityService,
        geo: LayoutGeometry,
        cfg: AutoConfig,
        formation: FormationEntry
    ): Int {
        AutoStateBus.log(
            "Xếp Form ${currentFormIndex + 1}/${stageFormations.size} " +
                "(${formation.stageRangeLabel}, ${formation.placements.size} con)"
        )

        // 1. Ensure Role + Element dual filter bar is expanded (retry once if first tap missed)
        val expanded = ensureFilterExpanded(acc, geo, cfg)
        if (!expanded) {
            AutoStateBus.log("Cảnh báo: Chưa mở được hàng lọc Vai trò — hãy kiểm tra căn chỉnh ⊞")
        }

        // 2. Clear existing board so every needed Tatari is bright & undeployed in the tray
        val clearBtn = geo.clearAllButton(filterExpanded = expanded)
        acc.tap(clearBtn.x, clearBtn.y)
        delay(480)

        // Reset both filter rows to "Tất cả" so active filter tracking starts from a known state
        if (expanded) {
            val rAll = geo.roleFilterAll()
            acc.tap(rAll.x, rAll.y)
            delay(160)
        }
        val eAllInit = geo.elementFilterAll()
        acc.tap(eAllInit.x, eAllInit.y)
        delay(200)

        // 3. Sort & group placements by (Element, Role) so we never double-tap an already-selected filter
        val groups = formation.placements
            .groupBy { it.element to it.role }
            .entries
            .sortedWith(compareBy({ it.key.first.filterIndex }, { it.key.second.filterIndex }))

        var activeRole: Role? = null
        var activeElement: Element? = null
        var placed = 0
        val total = formation.placements.size
        val deployedFamilies = HashSet<String>()
        val unavailableFamilies = HashSet<String>()
        val missedPlacements = ArrayList<BoardPlacement>()

        for ((bucket, placements) in groups) {
            val (element, role) = bucket

            // Only tap Role or Element when changing it (prevents accidental toggle-off)
            if (expanded && role != activeRole) {
                val rBtn = geo.roleFilterButton(role)
                acc.tap(rBtn.x, rBtn.y)
                activeRole = role
                delay(cfg.stepDelayMs)
            }
            if (element != activeElement) {
                val eBtn = geo.elementFilterButton(element)
                acc.tap(eBtn.x, eBtn.y)
                activeElement = element
                delay(cfg.stepDelayMs)
            }
            delay(maxOf(320L, cfg.stepDelayMs + 100L))

            // Capture tray & match cards in this (Element, Role) bucket
            val trayBmp = grabScreen(acc)
            if (trayBmp == null) {
                AutoStateBus.log("Bỏ qua nhóm ${element.displayVi}/${role.displayVi}: lỗi chụp màn hình")
                missedPlacements.addAll(placements)
                continue
            }

            val trayVisionGeo = geoForBitmap(trayBmp, geo, cfg)
            val matchedSlots = try {
                matcher.matchBucketCards(trayBmp, trayVisionGeo, element, role, filterExpanded = expanded)
            } finally {
                trayBmp.recycle()
            }

            // Drag all required cards in this bucket first, then do 1 batch checkmark verification
            val draggedPairs = ArrayList<Pair<BoardPlacement, TatariCardMatcher.SlotCandidate>>()
            for (p in placements) {
                val slot = matchedSlots[p.familyId]
                if (slot == null) {
                    AutoStateBus.log("Không thấy ${p.familyId} (${element.displayVi}/${role.displayVi}) -> sẽ bù con dự bị")
                    unavailableFamilies.add(p.familyId)
                    missedPlacements.add(p)
                    continue
                }
                val from = geo.trayCardRect(slot.row, slot.col, filterExpanded = expanded).center()
                val to = geo.boardCellRect(p.row, p.col, filterExpanded = expanded).center()
                acc.drag(from.x, from.y, to.x, to.y, cfg.dragDurationMs)
                draggedPairs.add(p to slot)
                delay(cfg.stepDelayMs)
            }

            if (draggedPairs.isEmpty()) continue

            // Single batch verification screenshot per bucket (fast & friendly to Android 11+ screenshot rate limit)
            delay(260)
            val verifyBmp = grabScreen(acc)
            if (verifyBmp != null) {
                val verifyGeo = geoForBitmap(verifyBmp, geo, cfg)
                val retryPairs = ArrayList<Pair<BoardPlacement, TatariCardMatcher.SlotCandidate>>()
                try {
                    for ((p, slot) in draggedPairs) {
                        val verifyRect = verifyGeo.trayCardRect(slot.row, slot.col, filterExpanded = expanded)
                        val isOnBoard = detector.isTrayCardDeployed(verifyBmp, verifyRect)
                        if (isOnBoard) {
                            placed++
                            deployedFamilies.add(p.familyId)
                            AutoStateBus.update { it.copy(message = "Đang xếp $placed/$total (${p.familyId})") }
                        } else {
                            retryPairs.add(p to slot)
                        }
                    }
                } finally {
                    verifyBmp.recycle()
                }

                if (retryPairs.isNotEmpty()) {
                    for ((p, slot) in retryPairs) {
                        AutoStateBus.log("Kéo lại ${p.familyId} (chưa ăn dấu tích)")
                        val from = geo.trayCardRect(slot.row, slot.col, filterExpanded = expanded).center()
                        val to = geo.boardCellRect(p.row, p.col, filterExpanded = expanded).center()
                        acc.drag(from.x, from.y, to.x, to.y, cfg.dragDurationMs + 140L)
                        delay(cfg.stepDelayMs)
                    }
                    delay(260)
                    val retryVerifyBmp = grabScreen(acc)
                    if (retryVerifyBmp != null) {
                        val retryVerifyGeo = geoForBitmap(retryVerifyBmp, geo, cfg)
                        try {
                            for ((p, slot) in retryPairs) {
                                val retryRect = retryVerifyGeo.trayCardRect(slot.row, slot.col, filterExpanded = expanded)
                                if (detector.isTrayCardDeployed(retryVerifyBmp, retryRect)) {
                                    placed++
                                    deployedFamilies.add(p.familyId)
                                    AutoStateBus.update { it.copy(message = "Đang xếp $placed/$total (${p.familyId})") }
                                } else {
                                    AutoStateBus.log("Kéo lại ${p.familyId} vẫn hụt -> chuyển bù dự bị")
                                    unavailableFamilies.add(p.familyId)
                                    missedPlacements.add(p)
                                }
                            }
                        } finally {
                            retryVerifyBmp.recycle()
                        }
                    } else {
                        placed += retryPairs.size
                        retryPairs.forEach { deployedFamilies.add(it.first.familyId) }
                    }
                }
            } else {
                placed += draggedPairs.size
                draggedPairs.forEach { deployedFamilies.add(it.first.familyId) }
            }
        }

        // 3b. Role-aware Reserve Auto-Fill: if any unit was missed, fill empty cells with strong unused units
        // preferring Frontline reserves for frontline cells and Backline reserves for backline cells!
        if (missedPlacements.isNotEmpty()) {
            val allFamilies = catalog.allFamilies()
            val roster = rosterStore.loadAll(allFamilies)
            val reserves = allFamilies
                .mapNotNull { fam ->
                    val r = roster[fam.familyId]
                    if (r != null && r.enabled &&
                        fam.familyId !in deployedFamilies &&
                        fam.familyId !in unavailableFamilies
                    ) (fam to r) else null
                }
                .sortedWith(
                    compareByDescending<Pair<com.dauthu.auto.model.TatariFamily, com.dauthu.auto.data.RosterEntry>> { it.second.tier }
                        .thenByDescending { it.second.priority }
                )

            val remainingFront = ArrayDeque(missedPlacements.filter {
                it.role == Role.TANK || it.role == Role.GUARDIAN || it.row <= 1
            })
            val remainingBack = ArrayDeque(missedPlacements.filter {
                !(it.role == Role.TANK || it.role == Role.GUARDIAN || it.row <= 1)
            })

            fun isReserveFrontline(fam: com.dauthu.auto.model.TatariFamily, r: com.dauthu.auto.data.RosterEntry): Boolean {
                val trait = RosterStore.resolveTrait(fam, r)
                return fam.role == Role.TANK ||
                    fam.role == Role.GUARDIAN ||
                    trait == com.dauthu.auto.data.TacticalTrait.FRONT_TANK ||
                    trait == com.dauthu.auto.data.TacticalTrait.MELEE_CARRY
            }

            val frontReserves = ArrayDeque(reserves.filter { (fam, r) -> isReserveFrontline(fam, r) })
            val backReserves = ArrayDeque(reserves.filter { (fam, r) -> !isReserveFrontline(fam, r) })

            suspend fun tryDeployReserve(
                fam: com.dauthu.auto.model.TatariFamily,
                targetQueue: ArrayDeque<BoardPlacement>
            ) {
                val targetCell = targetQueue.firstOrNull() ?: return
                if (expanded && fam.role != activeRole) {
                    val rBtn = geo.roleFilterButton(fam.role)
                    acc.tap(rBtn.x, rBtn.y)
                    activeRole = fam.role
                    delay(cfg.stepDelayMs)
                }
                if (fam.element != activeElement) {
                    val eBtn = geo.elementFilterButton(fam.element)
                    acc.tap(eBtn.x, eBtn.y)
                    activeElement = fam.element
                    delay(cfg.stepDelayMs)
                }
                delay(maxOf(300L, cfg.stepDelayMs + 80L))

                val bmp = grabScreen(acc) ?: return
                val reserveVisionGeo = geoForBitmap(bmp, geo, cfg)
                val matched = try {
                    matcher.matchBucketCards(bmp, reserveVisionGeo, fam.element, fam.role, filterExpanded = expanded)
                } finally {
                    bmp.recycle()
                }
                val slot = matched[fam.familyId]
                if (slot == null) {
                    unavailableFamilies.add(fam.familyId)
                    return
                }
                val from = geo.trayCardRect(slot.row, slot.col, filterExpanded = expanded).center()
                val to = geo.boardCellRect(targetCell.row, targetCell.col, filterExpanded = expanded).center()
                acc.drag(from.x, from.y, to.x, to.y, cfg.dragDurationMs + 80L)
                delay(260)

                var reservePlaced = true
                val checkBmp = grabScreen(acc)
                if (checkBmp != null) {
                    val checkGeo = geoForBitmap(checkBmp, geo, cfg)
                    reservePlaced = try {
                        detector.isTrayCardDeployed(checkBmp, checkGeo.trayCardRect(slot.row, slot.col, filterExpanded = expanded))
                    } finally {
                        checkBmp.recycle()
                    }
                    if (!reservePlaced) {
                        acc.drag(from.x, from.y, to.x, to.y, cfg.dragDurationMs + 160L)
                        delay(260)
                        val recheckBmp = grabScreen(acc)
                        reservePlaced = if (recheckBmp != null) {
                            val recheckGeo = geoForBitmap(recheckBmp, geo, cfg)
                            try {
                                detector.isTrayCardDeployed(recheckBmp, recheckGeo.trayCardRect(slot.row, slot.col, filterExpanded = expanded))
                            } finally {
                                recheckBmp.recycle()
                            }
                        } else true
                    }
                }

                if (reservePlaced) {
                    targetQueue.removeFirst()
                    placed++
                    deployedFamilies.add(fam.familyId)
                    AutoStateBus.log("Bù dự bị ${fam.familyId} vào (${targetCell.row + 1},${targetCell.col + 1})")
                } else {
                    unavailableFamilies.add(fam.familyId)
                    AutoStateBus.log("Kéo bù ${fam.familyId} thất bại -> thử con dự bị khác")
                }
                delay(cfg.stepDelayMs)
            }

            // Phase 1: strictly match frontline reserves to frontline holes & backline reserves to backline holes
            while (remainingFront.isNotEmpty() && frontReserves.isNotEmpty()) {
                val (fam, _) = frontReserves.removeFirst()
                tryDeployReserve(fam, remainingFront)
            }
            while (remainingBack.isNotEmpty() && backReserves.isNotEmpty()) {
                val (fam, _) = backReserves.removeFirst()
                tryDeployReserve(fam, remainingBack)
            }

            // Phase 2: fallback cross-fill any remaining holes using leftover strong reserves
            if (remainingFront.isNotEmpty() || remainingBack.isNotEmpty()) {
                val leftover = (frontReserves + backReserves).sortedWith(
                    compareByDescending<Pair<com.dauthu.auto.model.TatariFamily, com.dauthu.auto.data.RosterEntry>> { it.second.tier }
                        .thenByDescending { it.second.priority }
                )
                for ((fam, _) in leftover) {
                    val targetQueue = when {
                        remainingFront.isNotEmpty() -> remainingFront
                        remainingBack.isNotEmpty() -> remainingBack
                        else -> break
                    }
                    tryDeployReserve(fam, targetQueue)
                }
            }
        }

        // 4. Reset filters back to All
        if (expanded) {
            val rAll = geo.roleFilterAll()
            acc.tap(rAll.x, rAll.y)
            delay(150)
        }
        val eAll = geo.elementFilterAll()
        acc.tap(eAll.x, eAll.y)
        delay(200)

        AutoStateBus.log("Hoàn tất xếp $placed/$total Tatari")
        return placed
    }

    private suspend fun buildCandidateFormations(
        stage: StageId,
        enemyBoard: EnemyBoardInfo,
        cfg: AutoConfig,
        lanePressure: FloatArray = FloatArray(5),
        excludeSignatures: Set<String> = emptySet(),
        includeWebForSmartThenWeb: Boolean = false
    ): List<FormationEntry> {
        val families = catalog.allFamilies()
        val roster = rosterStore.loadAll(families)

        val smartForms = if (cfg.formationMode != FormationSourceMode.WEB_ONLY) {
            smartSolver.solveVariants(
                stageId = stage,
                enemyBoard = enemyBoard,
                families = families,
                roster = roster,
                maxUnits = cfg.maxDeployUnits,
                lanePressure = lanePressure
            )
        } else emptyList()

        val unseenSmart = smartForms.filter { it.boardSignature() !in excludeSignatures }
        val shouldFetchWeb = stage.chapter > 0 && when (cfg.formationMode) {
            FormationSourceMode.SMART_ONLY -> false
            FormationSourceMode.WEB_ONLY, FormationSourceMode.WEB_THEN_SMART -> true
            FormationSourceMode.SMART_THEN_WEB -> includeWebForSmartThenWeb || unseenSmart.isEmpty()
        }

        val webForms = if (shouldFetchWeb) {
            if (cfg.formationMode == FormationSourceMode.SMART_THEN_WEB) {
                webFallbackLoadedForStage = true
            }
            repository.getFormationsForStage(stage, preferLowestLevel = cfg.preferLowestLevel)
        } else emptyList()

        val combined = when (cfg.formationMode) {
            FormationSourceMode.SMART_THEN_WEB ->
                if (includeWebForSmartThenWeb) webForms + smartForms else smartForms + webForms
            FormationSourceMode.SMART_ONLY -> smartForms
            FormationSourceMode.WEB_THEN_SMART -> webForms + smartForms
            FormationSourceMode.WEB_ONLY -> webForms
        }

        val seen = HashSet<String>(excludeSignatures)
        val deduped = combined.filter { seen.add(it.boardSignature()) }
        val modeNote = if (cfg.formationMode == FormationSourceMode.SMART_THEN_WEB && !shouldFetchWeb) {
            " (Web dự phòng sẵn sàng khi cần)"
        } else ""
        AutoStateBus.log("Sẵn sàng ${deduped.size} form (${smartForms.size} tự tính, ${webForms.size} web)$modeNote")
        return deduped
    }

    private suspend fun retryStageOcr(acc: AutoAccessibilityService, geo: LayoutGeometry, cfg: AutoConfig): StageId? {
        delay(350)
        val retryBmp = grabScreen(acc) ?: return null
        val visionGeo = geoForBitmap(retryBmp, geo, cfg)
        return try {
            ocr.readStageId(retryBmp, visionGeo)
        } finally {
            retryBmp.recycle()
        }
    }

    private fun geoForBitmap(bmp: Bitmap, baseGeo: LayoutGeometry, cfg: AutoConfig): LayoutGeometry {
        return if (bmp.width == baseGeo.screenWidth && bmp.height == baseGeo.screenHeight) {
            baseGeo
        } else {
            LayoutGeometry(bmp.width, bmp.height, baseGeo.density, cfg)
        }
    }

    private fun buildGeometry(acc: AutoAccessibilityService, cfg: AutoConfig): LayoutGeometry {
        val cap = ScreenCaptureService.instance
        if (cap != null) {
            return LayoutGeometry(cap.captureWidth, cap.captureHeight, cap.captureDensity, cfg)
        }
        val (w, h, d) = acc.getScreenMetrics()
        return LayoutGeometry(w, h, d, cfg)
    }

    private suspend fun grabScreen(acc: AutoAccessibilityService): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            acc.awaitScreenshotCooldown()
        }
        return FloatingControlService.withPillHidden {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                acc.takeScreenshotBitmap()
            } else {
                ScreenCaptureService.instance?.captureBitmap()
            }
        }
    }

    private suspend fun ensureFilterExpanded(
        acc: AutoAccessibilityService,
        geo: LayoutGeometry,
        cfg: AutoConfig
    ): Boolean {
        if (checkExpanded(acc, geo, cfg)) return true
        repeat(2) {
            val expBtn = geo.filterExpandButton()
            acc.tap(expBtn.x, expBtn.y)
            delay(420)
            if (checkExpanded(acc, geo, cfg)) return true
        }
        return false
    }

    private suspend fun checkExpanded(
        acc: AutoAccessibilityService,
        geo: LayoutGeometry,
        cfg: AutoConfig
    ): Boolean {
        val bmp: Bitmap = grabScreen(acc) ?: return false
        val visionGeo = geoForBitmap(bmp, geo, cfg)
        return try {
            detector.isRoleFilterExpanded(bmp, visionGeo)
        } finally {
            bmp.recycle()
        }
    }
}
