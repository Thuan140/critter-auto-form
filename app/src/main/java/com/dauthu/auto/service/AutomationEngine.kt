package com.dauthu.auto.service

import android.content.Context
import android.graphics.Bitmap
import com.dauthu.auto.data.FormationRepository
import com.dauthu.auto.data.TatariCatalog
import com.dauthu.auto.model.AutoConfig
import com.dauthu.auto.model.ConfigStore
import com.dauthu.auto.model.Element
import com.dauthu.auto.model.FormationEntry
import com.dauthu.auto.model.Role
import com.dauthu.auto.model.ScreenState
import com.dauthu.auto.model.StageId
import com.dauthu.auto.vision.LayoutGeometry
import com.dauthu.auto.vision.ScreenStateDetector
import com.dauthu.auto.vision.StageOcrEngine
import com.dauthu.auto.vision.TatariCardMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
    val catalog = TatariCatalog(appContext)
    val repository = FormationRepository(appContext, catalog)
    private val detector = ScreenStateDetector()
    private val ocr = StageOcrEngine()
    private val matcher = TatariCardMatcher(catalog, detector)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loopJob: Job? = null

    private var trackedStage: StageId? = null
    private var stageFormations: List<FormationEntry> = emptyList()
    private var currentFormIndex: Int = 0
    private var currentFormAttempts: Int = 0
    private var lastDeployedSignature: String? = null
    private var pendingDefeatSwitch: Boolean = false

    fun startLoop() {
        if (loopJob?.isActive == true) return
        if (AutoAccessibilityService.instance == null) {
            AutoStateBus.log("Chưa bật quyền Trợ năng (Accessibility)!")
            return
        }
        if (ScreenCaptureService.instance == null) {
            AutoStateBus.log("Chưa bật quyền Chụp màn hình!")
            return
        }

        catalog.ensureLoaded()
        AutoStateBus.update { it.copy(isRunning = true) }
        AutoStateBus.log("Bắt đầu chế độ Tự động đi map")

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

    fun stopLoop() {
        loopJob?.cancel()
        loopJob = null
        AutoStateBus.update { it.copy(isRunning = false, isArranging = false) }
        AutoStateBus.log("Đã tạm dừng Auto")
    }

    /**
     * One-shot helper triggered from floating overlay ("Xếp ải này" ⚡ or "Form kế tiếp" ⏭)
     * to read the current stage on SETUP screen and arrange its formation.
     */
    fun arrangeCurrentStageOnce(startBattleAfter: Boolean = false, advanceToNextForm: Boolean = false) {
        if (loopJob?.isActive == true) {
            AutoStateBus.log("Đang chạy vòng lặp, hãy dừng trước khi xếp tay")
            return
        }
        scope.launch {
            val acc = AutoAccessibilityService.instance ?: run {
                AutoStateBus.log("Chưa bật Accessibility!")
                return@launch
            }
            val cap = ScreenCaptureService.instance ?: run {
                AutoStateBus.log("Chưa bật Chụp màn hình!")
                return@launch
            }
            catalog.ensureLoaded()
            val cfg = configStore.load()
            val geo = LayoutGeometry(cap.captureWidth, cap.captureHeight, cap.captureDensity, cfg)
            val bmp = cap.captureBitmap() ?: run {
                AutoStateBus.log("Chưa lấy được khung hình, thử lại sau 1 giây")
                return@launch
            }
            try {
                val state = detector.detect(bmp, geo)
                if (state != ScreenState.SETUP) {
                    AutoStateBus.log("Hãy mở Màn hình Xếp Tatari trước (hiện tại: ${state.labelVi})")
                    return@launch
                }
                val stage = ocr.readStageId(bmp, geo) ?: run {
                    AutoStateBus.log("Không đọc được số ải ở góc trên!")
                    return@launch
                }
                val forms = repository.getFormationsForStage(stage, preferLowestLevel = cfg.preferLowestLevel)
                if (forms.isEmpty()) {
                    AutoStateBus.log("Không tìm thấy đội hình cho ải $stage trên critterformations.com")
                    return@launch
                }
                val nextIdx = if (advanceToNextForm && stage == trackedStage && forms.size > 1) {
                    (currentFormIndex + 1) % forms.size
                } else {
                    0
                }
                trackedStage = stage
                stageFormations = forms
                currentFormIndex = nextIdx
                AutoStateBus.update {
                    it.copy(
                        isArranging = true,
                        currentStage = stage,
                        formationIndex = nextIdx,
                        formationTotal = forms.size
                    )
                }
                deployFormation(acc, cap, geo, cfg, forms[nextIdx])
                lastDeployedSignature = forms[nextIdx].boardSignature()
                if (startBattleAfter) {
                    delay(350)
                    acc.tap(geo.setupAutoBattleRect().centerX, geo.setupAutoBattleRect().centerY)
                    AutoStateBus.log("Đã bấm Tự Động Chiến Đấu cho ải $stage")
                }
            } finally {
                bmp.recycle()
                AutoStateBus.update { it.copy(isArranging = false) }
            }
        }
    }

    private suspend fun runSingleTick(cfg: AutoConfig) {
        val acc = AutoAccessibilityService.instance ?: return
        val cap = ScreenCaptureService.instance ?: return
        val geo = LayoutGeometry(cap.captureWidth, cap.captureHeight, cap.captureDensity, cfg)

        val bmp = cap.captureBitmap() ?: return
        val state: ScreenState
        val stageInFrame: StageId?
        try {
            state = detector.detect(bmp, geo)
            stageInFrame = if (state == ScreenState.SETUP || state == ScreenState.BATTLE) {
                ocr.readStageId(bmp, geo)
            } else null
        } finally {
            bmp.recycle()
        }

        AutoStateBus.update { it.copy(screenState = state) }

        when (state) {
            ScreenState.BATTLE -> {
                if (stageInFrame != null && stageInFrame != trackedStage) {
                    trackedStage = stageInFrame
                    stageFormations = emptyList()
                    currentFormIndex = 0
                    currentFormAttempts = 0
                    pendingDefeatSwitch = false
                    AutoStateBus.update {
                        it.copy(
                            currentStage = stageInFrame,
                            formationIndex = 0,
                            formationTotal = 0
                        )
                    }
                    AutoStateBus.log("Đang auto qua ải $stageInFrame")
                }
            }

            ScreenState.DEFEAT -> {
                currentFormAttempts++
                AutoStateBus.log("Thất bại ải ${trackedStage ?: "?"} (lần $currentFormAttempts/${cfg.retriesPerFormation})")
                if (currentFormAttempts >= cfg.retriesPerFormation) {
                    currentFormIndex++
                    currentFormAttempts = 0
                    pendingDefeatSwitch = true
                    if (stageFormations.isNotEmpty() && currentFormIndex >= stageFormations.size) {
                        AutoStateBus.log("Đã thử hết ${stageFormations.size} đội hình cho ải $trackedStage -> Tạm dừng!")
                        stopLoop()
                        return
                    }
                }
                // Tap "Thử Lại" [12] -> returns to SETUP screen
                acc.tap(geo.defeatRetryRect().centerX, geo.defeatRetryRect().centerY)
                delay(900)
            }

            ScreenState.SETUP -> {
                val stage = stageInFrame ?: trackedStage
                if (stage == null) {
                    AutoStateBus.log("Đang ở màn hình Xếp Tatari nhưng chưa đọc được số ải...")
                    return
                }
                if (stage != trackedStage || stageFormations.isEmpty()) {
                    trackedStage = stage
                    AutoStateBus.log("Đang tải đội hình ải $stage...")
                    stageFormations = repository.getFormationsForStage(
                        stage,
                        preferLowestLevel = cfg.preferLowestLevel
                    )
                    currentFormIndex = 0
                    currentFormAttempts = 0
                    pendingDefeatSwitch = true
                }

                if (stageFormations.isEmpty()) {
                    AutoStateBus.log("Chưa có dữ liệu đội hình web cho ải $stage -> Bấm đánh với đội hình hiện tại")
                    acc.tap(geo.setupAutoBattleRect().centerX, geo.setupAutoBattleRect().centerY)
                    delay(1200)
                    return
                }

                if (currentFormIndex >= stageFormations.size) {
                    AutoStateBus.log("Đã hết đội hình thay thế cho ải $stage -> Tạm dừng!")
                    stopLoop()
                    return
                }

                val target = stageFormations[currentFormIndex]
                AutoStateBus.update {
                    it.copy(
                        currentStage = stage,
                        formationIndex = currentFormIndex,
                        formationTotal = stageFormations.size
                    )
                }

                val needArrange = pendingDefeatSwitch || (lastDeployedSignature != target.boardSignature())
                if (needArrange) {
                    AutoStateBus.update { it.copy(isArranging = true) }
                    try {
                        deployFormation(acc, cap, geo, cfg, target)
                        lastDeployedSignature = target.boardSignature()
                        pendingDefeatSwitch = false
                    } finally {
                        AutoStateBus.update { it.copy(isArranging = false) }
                    }
                }

                delay(350)
                acc.tap(geo.setupAutoBattleRect().centerX, geo.setupAutoBattleRect().centerY)
                AutoStateBus.log("Vào trận $stage (Form ${currentFormIndex + 1}/${stageFormations.size})")
                delay(1400)
            }

            ScreenState.CHAPTER_MAP -> {
                if (cfg.autoEnterFromMap) {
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
                if (cfg.autoEnterFromMap) {
                    AutoStateBus.log("Đang ở trại -> Vào mục Chiến Đấu")
                    val p = geo.campBattleTabButton()
                    acc.tap(p.x, p.y)
                    delay(1000)
                }
            }

            ScreenState.UNKNOWN -> {
                // Waiting through transition/victory animation
            }
        }
    }

    private suspend fun deployFormation(
        acc: AutoAccessibilityService,
        cap: ScreenCaptureService,
        geo: LayoutGeometry,
        cfg: AutoConfig,
        formation: FormationEntry
    ) {
        AutoStateBus.log(
            "Xếp Form ${currentFormIndex + 1}/${stageFormations.size} " +
                "(${formation.stageRangeLabel}, ${formation.placements.size} con)"
        )

        // 1. Ensure Role + Element dual filter bar is expanded
        var expanded = checkExpanded(cap, geo)
        if (!expanded) {
            val expBtn = geo.filterExpandButton()
            acc.tap(expBtn.x, expBtn.y)
            delay(420)
            expanded = checkExpanded(cap, geo)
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
            delay(maxOf(260L, cfg.stepDelayMs + 80L))

            // Capture tray & match cards in this (Element, Role) bucket
            val trayBmp = cap.captureBitmap()
            if (trayBmp == null) {
                AutoStateBus.log("Bỏ qua nhóm ${element.displayVi}/${role.displayVi}: lỗi chụp màn hình")
                continue
            }

            val matchedSlots = try {
                matcher.matchBucketCards(trayBmp, geo, element, role, filterExpanded = expanded)
            } finally {
                trayBmp.recycle()
            }

            for (p in placements) {
                val slot = matchedSlots[p.familyId]
                if (slot == null) {
                    AutoStateBus.log("Không tìm thấy ${p.familyId} (${element.displayVi}/${role.displayVi})")
                    continue
                }
                val from = slot.rect.center()
                val to = geo.boardCellRect(p.row, p.col, filterExpanded = expanded).center()

                var deployed = false
                for (attempt in 1..2) {
                    val dur = if (attempt == 1) cfg.dragDurationMs else (cfg.dragDurationMs + 110L)
                    acc.drag(from.x, from.y, to.x, to.y, dur)
                    delay(maxOf(260L, cfg.stepDelayMs + 40L))

                    val checkBmp = cap.captureBitmap()
                    if (checkBmp != null) {
                        deployed = try {
                            detector.isTrayCardDeployed(checkBmp, slot.rect)
                        } finally {
                            checkBmp.recycle()
                        }
                    } else {
                        deployed = true
                    }
                    if (deployed) break
                    AutoStateBus.log("Kéo lại ${p.familyId} (lần $attempt chưa ăn)")
                }

                if (deployed) {
                    placed++
                    AutoStateBus.update { it.copy(message = "Đang xếp $placed/$total (${p.familyId})") }
                } else {
                    AutoStateBus.log("Không kéo được ${p.familyId} lên ô (${p.row + 1},${p.col + 1})")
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
    }

    private fun checkExpanded(cap: ScreenCaptureService, geo: LayoutGeometry): Boolean {
        val bmp: Bitmap = cap.captureBitmap() ?: return false
        return try {
            detector.isRoleFilterExpanded(bmp, geo)
        } finally {
            bmp.recycle()
        }
    }
}
