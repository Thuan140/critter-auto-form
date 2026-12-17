package com.dauthu.auto.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.dauthu.auto.data.FormationRepository
import com.dauthu.auto.data.RosterStore
import com.dauthu.auto.data.TatariCatalog
import com.dauthu.auto.model.AutoConfig
import com.dauthu.auto.model.ConfigStore
import com.dauthu.auto.model.Element
import com.dauthu.auto.model.FormationEntry
import com.dauthu.auto.model.FormationSourceMode
import com.dauthu.auto.model.Role
import com.dauthu.auto.model.StageId
import com.dauthu.auto.service.AutoAccessibilityService
import com.dauthu.auto.service.AutoStateBus
import com.dauthu.auto.service.FloatingControlService
import com.dauthu.auto.service.ScreenCaptureService
import com.dauthu.auto.ui.components.AppIcons
import com.dauthu.auto.ui.theme.DauThuAutoTheme
import com.dauthu.auto.ui.theme.TacticalColors
import com.dauthu.auto.vision.EnemyBoardInfo
import com.dauthu.auto.vision.EnemyLaneInfo
import com.dauthu.auto.vision.SmartFormationSolver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private lateinit var configStore: ConfigStore
    private lateinit var rosterStore: RosterStore
    private lateinit var catalog: TatariCatalog
    private lateinit var repository: FormationRepository

    private var hasOverlayPerm by mutableStateOf(false)

    private val captureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            if (res.resultCode == Activity.RESULT_OK && res.data != null) {
                val svcIntent = Intent(this, ScreenCaptureService::class.java).apply {
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, res.resultCode)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, res.data)
                }
                startForegroundService(svcIntent)
            } else {
                AutoStateBus.log("Người dùng đã hủy cấp quyền Chụp màn hình")
            }
        }

    private val notifPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appCtx = applicationContext
        configStore = ConfigStore(appCtx)
        rosterStore = RosterStore(appCtx)
        catalog = TatariCatalog.getInstance(appCtx).apply { ensureLoaded() }
        repository = FormationRepository(appCtx, catalog)
        hasOverlayPerm = Settings.canDrawOverlays(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            DauThuAutoTheme {
                MainDashboardScreen(
                    hasOverlayPermission = hasOverlayPerm,
                    onRequestOverlay = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                        val opened = runCatching { startActivity(intent) }.isSuccess
                        if (!opened) {
                            runCatching {
                                startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:$packageName")
                                    )
                                )
                            }.onFailure {
                                AutoStateBus.log("Không mở được cài đặt quyền Overlay trên thiết bị này")
                            }
                        }
                    },
                    onOpenAccessibility = {
                        runCatching {
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }.onFailure {
                            AutoStateBus.log("Không mở được cài đặt Trợ năng trên thiết bị này")
                        }
                    },
                    onRequestScreenCapture = {
                        if (ScreenCaptureService.active.value) {
                            stopService(Intent(this, ScreenCaptureService::class.java))
                            AutoStateBus.log("Đã tắt dịch vụ chụp màn hình")
                        } else {
                            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            captureLauncher.launch(mgr.createScreenCaptureIntent())
                        }
                    },
                    onToggleOverlay = { shouldStart ->
                        if (shouldStart) {
                            startForegroundService(Intent(this, FloatingControlService::class.java))
                        } else {
                            stopService(Intent(this, FloatingControlService::class.java))
                            stopService(Intent(this, ScreenCaptureService::class.java))
                        }
                    },
                    configStore = configStore,
                    rosterStore = rosterStore,
                    catalog = catalog,
                    repository = repository
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasOverlayPerm = Settings.canDrawOverlays(this)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainDashboardScreen(
    hasOverlayPermission: Boolean,
    onRequestOverlay: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onRequestScreenCapture: () -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    configStore: ConfigStore,
    rosterStore: RosterStore,
    catalog: TatariCatalog,
    repository: FormationRepository
) {
    val accConnected by AutoAccessibilityService.connected.collectAsState()
    val captureActive by ScreenCaptureService.active.collectAsState()
    val overlayRunning by FloatingControlService.running.collectAsState()
    val engineStatus by AutoStateBus.status.collectAsState()
    val rosterVersion by RosterStore.rosterVersion.collectAsState()

    val families = remember { catalog.allFamilies() }
    var roster by remember { mutableStateOf(rosterStore.loadAll(families)) }
    LaunchedEffect(rosterVersion) {
        roster = rosterStore.loadAll(families)
    }

    val context = LocalContext.current
    val appVersion = remember(context) {
        runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            "v${info.versionName ?: "1.5.0"}"
        }.getOrDefault("v1.5.0")
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    val configVersion by ConfigStore.configVersion.collectAsState()
    var config by remember { mutableStateOf(configStore.load()) }
    LaunchedEffect(configVersion) {
        config = configStore.load()
    }
    var showPermPanel by remember { mutableStateOf(false) }

    val nativeShot = AutoAccessibilityService.supportsNativeScreenshot()
    val grantedCount = (if (hasOverlayPermission) 1 else 0) +
        (if (accConnected) 1 else 0) +
        (if (!nativeShot && captureActive) 1 else 0)
    val requiredCount = if (nativeShot) 2 else 3
    val allReady = hasOverlayPermission && accConnected && (nativeShot || captureActive)

    fun updateConfig(newCfg: AutoConfig, persist: Boolean = true) {
        val offsetChanged = newCfg.topOffsetYDp != config.topOffsetYDp ||
            newCfg.gridOffsetYDp != config.gridOffsetYDp ||
            newCfg.trayOffsetYDp != config.trayOffsetYDp
        config = newCfg
        if (persist) {
            configStore.save(newCfg)
        }
        if (offsetChanged) {
            FloatingControlService.refreshCalibrationOverlay(newCfg)
        }
    }

    fun persistCurrentConfig() {
        configStore.save(config)
        FloatingControlService.refreshCalibrationOverlay(config)
    }

    val validDetectedStage = engineStatus.currentStage?.takeIf { it.chapter > 0 }
    val tabSubtitle = when (selectedTab) {
        0 -> validDetectedStage?.let { "Ải gần nhất: $it • ${engineStatus.screenState.labelVi}" }
            ?: "Điều khiển tự động • ${engineStatus.screenState.labelVi}"
        1 -> "Mô phỏng tự tính theo Kho & tra cứu Critter Web"
        2 -> "Chạm thẻ thú để chỉnh bậc T1–T4, Chủ lực ★ và Trait"
        else -> "Tốc độ kéo thả, căn chỉnh lưới 5×5 & nhật ký"
    }

    Scaffold(
        containerColor = TacticalColors.Bg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = TacticalColors.Bg,
                    titleContentColor = TacticalColors.TextPrimary
                ),
                title = {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Đấu Thú Auto", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(TacticalColors.Emerald.copy(alpha = 0.16f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = appVersion,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TacticalColors.EmeraldBright
                                )
                            }
                        }
                        Text(
                            text = tabSubtitle,
                            fontSize = 12.sp,
                            color = TacticalColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    val chipColor = if (allReady) TacticalColors.EmeraldBright else TacticalColors.Amber
                    Row(
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(chipColor.copy(alpha = 0.14f))
                            .border(1.dp, chipColor.copy(alpha = 0.4f), RoundedCornerShape(99.dp))
                            .clickable {
                                if (selectedTab != 0) selectedTab = 0
                                showPermPanel = !showPermPanel
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (allReady) AppIcons.Check else AppIcons.Warning,
                            contentDescription = null,
                            tint = chipColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "$grantedCount/$requiredCount Quyền",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = chipColor
                        )
                    }
                }
            )
        },
        bottomBar = {
            Column {
                HorizontalDivider(color = TacticalColors.Border)
                NavigationBar(
                    containerColor = TacticalColors.Surface,
                    tonalElevation = 0.dp
                ) {
                    val navItems = listOf(
                        Triple(0, "Chạy Auto", AppIcons.Play),
                        Triple(1, "Đội hình", AppIcons.Grid),
                        Triple(2, "Kho thú", AppIcons.Paw),
                        Triple(3, "Cài đặt", AppIcons.Sliders)
                    )
                    for ((idx, label, icon) in navItems) {
                        NavigationBarItem(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            icon = {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = label,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            label = { Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = TacticalColors.EmeraldBright,
                                selectedTextColor = TacticalColors.EmeraldBright,
                                indicatorColor = TacticalColors.Emerald.copy(alpha = 0.16f),
                                unselectedIconColor = TacticalColors.TextSecondary,
                                unselectedTextColor = TacticalColors.TextSecondary
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> AutoControlTab(
                    allReady = allReady,
                    nativeShot = nativeShot,
                    hasOverlayPermission = hasOverlayPermission,
                    accConnected = accConnected,
                    captureActive = captureActive,
                    overlayRunning = overlayRunning,
                    showPermPanel = showPermPanel || !allReady,
                    onClosePermPanel = { showPermPanel = false },
                    onRequestOverlay = onRequestOverlay,
                    onOpenAccessibility = onOpenAccessibility,
                    onRequestScreenCapture = onRequestScreenCapture,
                    onToggleOverlay = onToggleOverlay,
                    config = config,
                    onUpdateConfig = { updateConfig(it, persist = true) },
                    engineStatus = engineStatus,
                    families = families,
                    roster = roster,
                    catalog = catalog,
                    onOpenRoster = { selectedTab = 2 },
                    onOpenLogs = { selectedTab = 3 }
                )

                1 -> FormationExplorerTab(
                    config = config,
                    currentDetectedStage = engineStatus.currentStage,
                    liveEnemyBoard = engineStatus.lastEnemyBoard,
                    families = families,
                    roster = roster,
                    catalog = catalog,
                    repository = repository
                )

                2 -> MyRosterScreen(
                    catalog = catalog,
                    rosterStore = rosterStore
                )

                else -> SettingsTab(
                    config = config,
                    onUpdateConfig = { newCfg, persist -> updateConfig(newCfg, persist) },
                    onPersistConfig = ::persistCurrentConfig,
                    repository = repository,
                    engineStatus = engineStatus
                )
            }
        }
    }
}

@Composable
private fun AutoControlTab(
    allReady: Boolean,
    nativeShot: Boolean,
    hasOverlayPermission: Boolean,
    accConnected: Boolean,
    captureActive: Boolean,
    overlayRunning: Boolean,
    showPermPanel: Boolean,
    onClosePermPanel: () -> Unit,
    onRequestOverlay: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onRequestScreenCapture: () -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    config: AutoConfig,
    onUpdateConfig: (AutoConfig) -> Unit,
    engineStatus: com.dauthu.auto.service.EngineStatus,
    families: List<com.dauthu.auto.model.TatariFamily>,
    roster: Map<String, com.dauthu.auto.data.RosterEntry>,
    catalog: TatariCatalog,
    onOpenRoster: () -> Unit,
    onOpenLogs: () -> Unit
) {
    val enabledCount = roster.values.count { it.enabled }
    val topCarries = remember(families, roster) {
        families
            .mapNotNull { fam ->
                val e = roster[fam.familyId]
                if (e != null && e.enabled) (fam to e) else null
            }
            .sortedWith(
                compareByDescending<Pair<com.dauthu.auto.model.TatariFamily, com.dauthu.auto.data.RosterEntry>> { it.second.priority }
                    .thenByDescending { it.second.tier }
            )
            .take(8)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Collapsible Permission Checklist (auto-collapses once ready!)
        if (showPermPanel) {
            TacticalCard(
                title = if (nativeShot) "Cấp 2 quyền để chạy (Android 11+)" else "Cấp 3 quyền để chạy (Android 9–10)",
                trailing = if (allReady) {
                    {
                        Text(
                            text = "Thu gọn",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TacticalColors.Sky,
                            modifier = Modifier.clickable(onClick = onClosePermPanel)
                        )
                    }
                } else null
            ) {
                PermissionRow(
                    title = "Hiển thị trên ứng dụng khác (Overlay)",
                    granted = hasOverlayPermission,
                    buttonLabel = "Cấp quyền",
                    onClick = onRequestOverlay
                )
                PermissionRow(
                    title = "Dịch vụ Trợ năng (Cảm ứng + Chụp ảnh)",
                    granted = accConnected,
                    buttonLabel = "Mở cài đặt",
                    onClick = onOpenAccessibility
                )
                if (nativeShot) {
                    Text(
                        text = "Android 11+ tự chụp qua Trợ năng — không hiện icon quay màn hình.",
                        fontSize = 11.sp,
                        color = TacticalColors.EmeraldBright
                    )
                    if (captureActive) {
                        OutlinedButton(
                            onClick = onRequestScreenCapture,
                            border = BorderStroke(1.dp, TacticalColors.RedSoft.copy(alpha = 0.5f))
                        ) {
                            Text("Tắt dịch vụ quay màn hình cũ", fontSize = 12.sp, color = TacticalColors.RedSoft)
                        }
                    }
                } else {
                    PermissionRow(
                        title = "Chụp màn hình (MediaProjection)",
                        granted = captureActive,
                        buttonLabel = if (captureActive) "Tắt chụp" else "Bật chụp",
                        onClick = onRequestScreenCapture
                    )
                }
            }
        }

        // 2. Hero Control Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = TacticalColors.Surface),
            border = BorderStroke(
                width = 1.dp,
                color = if (overlayRunning) TacticalColors.Emerald.copy(alpha = 0.55f) else TacticalColors.Border
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                if (overlayRunning) TacticalColors.Emerald.copy(alpha = 0.12f)
                                else TacticalColors.SurfaceElevated.copy(alpha = 0.6f),
                                TacticalColors.Surface
                            )
                        )
                    )
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(
                                    if (overlayRunning) TacticalColors.EmeraldBright else TacticalColors.TextSecondary
                                )
                        )
                        Text(
                            text = if (overlayRunning) "Thanh nổi đang hiển thị trên game" else "Thanh điều khiển đang tắt",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (overlayRunning) TacticalColors.EmeraldBright else TacticalColors.TextSecondary
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(TacticalColors.Bg.copy(alpha = 0.7f))
                            .border(1.dp, TacticalColors.Border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = engineStatus.currentStage?.takeIf { it.chapter > 0 }?.toString() ?: "--",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = TacticalColors.TextPrimary
                        )
                    }
                }

                Button(
                    onClick = { onToggleOverlay(!overlayRunning) },
                    enabled = hasOverlayPermission || overlayRunning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (overlayRunning) TacticalColors.Red else TacticalColors.Emerald,
                        contentColor = if (overlayRunning) Color.White else TacticalColors.OnEmerald
                    )
                ) {
                    Icon(
                        imageVector = if (overlayRunning) AppIcons.Pause else AppIcons.Play,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (overlayRunning) "Tắt thanh điều khiển nổi" else "Bật thanh điều khiển nổi",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                if (!allReady) {
                    val reqCount = if (nativeShot) 2 else 3
                    Text(
                        text = "Hãy cấp đủ $reqCount quyền ở khung phía trên trước khi bấm ▶ trong game.",
                        fontSize = 12.sp,
                        color = TacticalColors.Amber
                    )
                }

                // 3-column tactical summary strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HeroMiniStat(
                        value = "$enabledCount thú",
                        label = "Kho đang bật",
                        color = TacticalColors.EmeraldBright,
                        modifier = Modifier.weight(1f)
                    )
                    HeroMiniStat(
                        value = "${config.maxDeployUnits} ô",
                        label = "Triển khai",
                        color = TacticalColors.Sky,
                        modifier = Modifier.weight(1f)
                    )
                    HeroMiniStat(
                        value = if (engineStatus.formationTotal > 0) {
                            "F${engineStatus.formationIndex + 1}/${engineStatus.formationTotal}"
                        } else "Sẵn sàng",
                        label = "Đội hình",
                        color = TacticalColors.Amber,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Live Squad Avatar Strip (shows real Tatari avatars of user's top carries!)
                if (topCarries.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Dàn chủ lực đang bật",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TacticalColors.TextSecondary
                            )
                            Text(
                                text = "Chỉnh Kho ›",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = TacticalColors.EmeraldBright,
                                modifier = Modifier.clickable(onClick = onOpenRoster)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for ((fam, entry) in topCarries) {
                                val form = fam.forms.firstOrNull { it.tier == entry.tier } ?: fam.forms.last()
                                val bmp = remember(form.formId) { catalog.loadSpriteBitmap(form.formId) }
                                val elCol = TacticalColors.forElement(fam.element)
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(54.dp)
                                        .clickable(onClick = onOpenRoster)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(elCol.copy(alpha = 0.14f))
                                            .border(1.5.dp, elCol.copy(alpha = 0.75f), RoundedCornerShape(12.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = form.name,
                                                modifier = Modifier.size(40.dp)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .clip(RoundedCornerShape(topStart = 6.dp))
                                                .background(TacticalColors.Bg.copy(alpha = 0.85f))
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = "T${entry.tier}",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (entry.priority == 3) TacticalColors.Amber else TacticalColors.EmeraldBright
                                            )
                                        }
                                    }
                                    Text(
                                        text = form.name,
                                        fontSize = 10.sp,
                                        color = TacticalColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. 2x2 Quick Strategy Selector
        TacticalCard("Chiến thuật chọn đội hình") {
            val modes = listOf(
                Triple(FormationSourceMode.SMART_THEN_WEB, "Tự tính → Web", "Ưu tiên Kho, thua hết sang Web"),
                Triple(FormationSourceMode.SMART_ONLY, "Chỉ Tự tính", "Luôn tối ưu khắc hệ theo Kho"),
                Triple(FormationSourceMode.WEB_THEN_SMART, "Web → Tự tính", "Thử Critter Web trước rồi tự tính"),
                Triple(FormationSourceMode.WEB_ONLY, "Chỉ Form Web", "Chỉ lấy từ critterformations.com")
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (pair in modes.chunked(2)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for ((mode, shortTitle, desc) in pair) {
                            val selected = config.formationMode == mode
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (selected) TacticalColors.Emerald.copy(alpha = 0.16f)
                                        else TacticalColors.SurfaceElevated
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (selected) TacticalColors.Emerald else TacticalColors.Border,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onUpdateConfig(config.copy(formationMode = mode)) }
                                    .padding(11.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = shortTitle,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) TacticalColors.EmeraldBright else TacticalColors.TextPrimary
                                )
                                Text(
                                    text = desc,
                                    fontSize = 11.sp,
                                    color = TacticalColors.TextSecondary,
                                    lineHeight = 14.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Compact Live Activity Log Preview
        TacticalCard(
            title = "Hoạt động gần nhất",
            trailing = {
                Text(
                    text = engineStatus.screenState.labelVi,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TacticalColors.Sky
                )
            }
        ) {
            if (engineStatus.logs.isEmpty()) {
                Text(
                    text = "Chưa có hoạt động nào. Bật thanh nổi rồi mở game Chiến Thú Hỗn Chiến.",
                    fontSize = 12.sp,
                    color = TacticalColors.TextSecondary
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(TacticalColors.TerminalBg)
                        .border(1.dp, TacticalColors.Border, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    engineStatus.logs.take(5).forEach { line ->
                        Text(
                            text = line,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFCBD5E1),
                            lineHeight = 15.sp
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Xem tất cả (${engineStatus.logs.size}) ›",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TacticalColors.Sky,
                        modifier = Modifier.clickable(onClick = onOpenLogs)
                    )
                    Text(
                        text = "Xóa log",
                        fontSize = 12.sp,
                        color = TacticalColors.TextSecondary,
                        modifier = Modifier.clickable { AutoStateBus.clearLogs() }
                    )
                }
            }
        }
    }
}

@Composable
private fun FormationExplorerTab(
    config: AutoConfig,
    currentDetectedStage: StageId?,
    liveEnemyBoard: EnemyBoardInfo?,
    families: List<com.dauthu.auto.model.TatariFamily>,
    roster: Map<String, com.dauthu.auto.data.RosterEntry>,
    catalog: TatariCatalog,
    repository: FormationRepository
) {
    var modeTab by remember { mutableIntStateOf(0) } // 0 = Smart Sim, 1 = Critter Web
    var smartVariantIdx by remember { mutableIntStateOf(0) }

    var stageQuery by remember {
        mutableStateOf(currentDetectedStage?.takeIf { it.chapter > 0 }?.toString() ?: "17-6")
    }
    var webForms by remember { mutableStateOf<List<FormationEntry>>(emptyList()) }
    var webFormIdx by remember { mutableIntStateOf(0) }
    var webMsg by remember { mutableStateOf("Nhập số ải (vd: 17-6, 8-6) để xem đội hình cộng đồng từ critterformations.com") }
    var isLoadingWeb by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun fetchWebFormations(query: String, forceRefresh: Boolean = false) {
        if (isLoadingWeb) return
        val st = StageId.parse(query)
        if (st == null) {
            webMsg = "Số ải không hợp lệ (ví dụ đúng: 17-6)"
            return
        }
        isLoadingWeb = true
        webMsg = if (forceRefresh) {
            "Đang tải mới dữ liệu chương ${st.chapter} từ web..."
        } else {
            "Đang tải dữ liệu chương ${st.chapter}..."
        }
        scope.launch {
            val forms = repository.getFormationsForStage(
                st,
                forceRefresh = forceRefresh,
                preferLowestLevel = config.preferLowestLevel
            )
            webForms = forms
            webFormIdx = 0
            webMsg = if (forms.isEmpty()) {
                "Không tìm thấy đội hình cho ải $st (kiểm tra mạng hoặc thử ải khác)"
            } else {
                "Tìm thấy ${forms.size} đội hình cho ải $st"
            }
            isLoadingWeb = false
        }
    }

    val solver = remember { SmartFormationSolver() }
    val defaultSampleEnemies = remember {
        EnemyBoardInfo(
            listOf(
                EnemyLaneInfo(0, listOf(Element.GRASS, Element.ROCK, Element.GRASS)),
                EnemyLaneInfo(1, listOf(Element.GRASS, Element.GRASS, null)),
                EnemyLaneInfo(2, listOf(null, Element.LIGHTNING, Element.LIGHTNING)),
                EnemyLaneInfo(3, listOf(Element.FIRE, null, Element.WATER)),
                EnemyLaneInfo(4, listOf(null))
            )
        )
    }
    var useLiveEnemies by remember { mutableStateOf(true) }
    var customEnemies by remember { mutableStateOf(defaultSampleEnemies) }

    val hasLiveEnemies = liveEnemyBoard != null && liveEnemyBoard.totalEnemies > 0
    val activeEnemies = if (useLiveEnemies && hasLiveEnemies) liveEnemyBoard!! else customEnemies
    val simStage = if (useLiveEnemies && hasLiveEnemies && currentDetectedStage != null && currentDetectedStage.chapter > 0) {
        currentDetectedStage
    } else {
        StageId(17, 6)
    }

    fun cycleLaneEnemy(col: Int) {
        val base = if (useLiveEnemies && hasLiveEnemies) liveEnemyBoard!! else customEnemies
        useLiveEnemies = false
        val lane = base.lanes.getOrNull(col) ?: EnemyLaneInfo(col, emptyList())
        val nextList: List<Element?> = when {
            lane.enemies.isEmpty() -> listOf(Element.WATER, Element.WATER)
            lane.enemies.firstOrNull() == Element.WATER -> listOf(Element.FIRE, Element.FIRE)
            lane.enemies.firstOrNull() == Element.FIRE -> listOf(Element.GRASS, Element.GRASS)
            lane.enemies.firstOrNull() == Element.GRASS -> listOf(Element.ROCK, Element.ROCK)
            lane.enemies.firstOrNull() == Element.ROCK -> listOf(Element.LIGHTNING, Element.LIGHTNING)
            lane.enemies.firstOrNull() == Element.LIGHTNING -> listOf(null, null)
            else -> emptyList()
        }
        val updatedLanes = (0..4).map { c ->
            if (c == col) EnemyLaneInfo(c, nextList) else (base.lanes.getOrNull(c) ?: EnemyLaneInfo(c, emptyList()))
        }
        customEnemies = EnemyBoardInfo(updatedLanes)
    }

    val smartVariants = remember(roster, config.maxDeployUnits, activeEnemies, simStage) {
        solver.solveVariants(simStage, activeEnemies, families, roster, config.maxDeployUnits)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Segmented Source Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(TacticalColors.Surface)
                .border(1.dp, TacticalColors.Border, RoundedCornerShape(14.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("Tự tính theo Kho", "Tra cứu Critter Web").forEachIndexed { idx, label ->
                val selected = modeTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) TacticalColors.Emerald else Color.Transparent)
                        .clickable { modeTab = idx }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) TacticalColors.OnEmerald else TacticalColors.TextSecondary
                    )
                }
            }
        }

        if (modeTab == 0) {
            TacticalCard(
                title = "Mô phỏng 5×5 từ Kho Tatari của bạn",
                trailing = if (smartVariants.size > 1) {
                    {
                        Text(
                            text = "Biến thể khác ›",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = TacticalColors.Sky,
                            modifier = Modifier.clickable {
                                smartVariantIdx = (smartVariantIdx + 1) % smartVariants.size
                            }
                        )
                    }
                } else null
            ) {
                if (smartVariants.isEmpty()) {
                    Text(
                        text = "Kho Tatari của bạn chưa bật con nào. Hãy vào tab Kho thú để bật ít nhất 1 Tatari.",
                        fontSize = 12.sp,
                        color = TacticalColors.Amber
                    )
                } else {
                    val cur = smartVariants[smartVariantIdx.coerceIn(0, smartVariants.lastIndex)]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = cur.stageRangeLabel,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TacticalColors.EmeraldBright,
                            modifier = Modifier.weight(1f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (hasLiveEnemies && !useLiveEnemies) {
                                Text(
                                    text = "Địch game",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TacticalColors.EmeraldBright,
                                    modifier = Modifier.clickable { useLiveEnemies = true }
                                )
                            }
                            if (!useLiveEnemies || !hasLiveEnemies) {
                                Text(
                                    text = "Mẫu 17-6",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TacticalColors.TextSecondary,
                                    modifier = Modifier.clickable {
                                        useLiveEnemies = false
                                        customEnemies = defaultSampleEnemies
                                    }
                                )
                            }
                        }
                    }
                    Text(
                        text = if (useLiveEnemies && hasLiveEnemies) {
                            "Đang dùng địch thật đọc từ game (ải $simStage) • Chạm làn L1–L5 để chỉnh thử."
                        } else {
                            "Chạm vào từng làn L1–L5 để đổi hệ địch và xem bộ giải khắc hệ trực tiếp."
                        },
                        fontSize = 11.sp,
                        color = TacticalColors.TextSecondary
                    )
                    // 5-Lane Interactive Enemy Preview Strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        for (lane in activeEnemies.lanes) {
                            val primaryEl = lane.enemies.firstOrNull { it != null }
                            val col = primaryEl?.let { TacticalColors.forElement(it) } ?: TacticalColors.TextSecondary
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(TacticalColors.Bg.copy(alpha = 0.7f))
                                    .border(1.dp, col.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                    .clickable { cycleLaneEnemy(lane.col) }
                                    .padding(vertical = 6.dp, horizontal = 3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("L${lane.col + 1}", fontSize = 10.sp, color = TacticalColors.TextSecondary)
                                Text(
                                    text = lane.shortSummary(),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = col,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    FormationBoardPreview(cur, catalog)
                    FormationRoleSummaryRow(cur)
                }
            }
        } else {
            TacticalCard("Tra cứu Critter Formations (Chương 1–79)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = stageQuery,
                        onValueChange = { stageQuery = it },
                        placeholder = { Text("Số ải (vd 17-6)", fontSize = 13.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { fetchWebFormations(stageQuery) }),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = TacticalColors.Emerald,
                            unfocusedBorderColor = TacticalColors.Border,
                            focusedContainerColor = TacticalColors.Bg,
                            unfocusedContainerColor = TacticalColors.Bg
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = !isLoadingWeb,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TacticalColors.Emerald,
                            contentColor = TacticalColors.OnEmerald
                        ),
                        modifier = Modifier.height(52.dp),
                        onClick = { fetchWebFormations(stageQuery) }
                    ) {
                        Text(if (isLoadingWeb) "Đang tải..." else "Xem", fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(TacticalColors.SurfaceElevated)
                            .border(1.dp, TacticalColors.Border, RoundedCornerShape(12.dp))
                            .clickable(enabled = !isLoadingWeb) {
                                fetchWebFormations(stageQuery, forceRefresh = true)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AppIcons.Refresh,
                            contentDescription = "Tải lại chương này từ Web",
                            tint = if (isLoadingWeb) TacticalColors.TextSecondary else TacticalColors.Sky,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                if (currentDetectedStage != null && currentDetectedStage.chapter > 0) {
                    Text(
                        text = "Dùng nhanh ải đang đánh: $currentDetectedStage ›",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TacticalColors.Sky,
                        modifier = Modifier.clickable {
                            val s = currentDetectedStage.toString()
                            stageQuery = s
                            fetchWebFormations(s)
                        }
                    )
                }

                Text(webMsg, fontSize = 12.sp, color = TacticalColors.TextSecondary)

                if (webForms.isNotEmpty()) {
                    val curForm = webForms[webFormIdx.coerceIn(0, webForms.lastIndex)]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Form ${webFormIdx + 1}/${webForms.size} • ${curForm.stageRangeLabel}" +
                                (curForm.tatariLevel?.let { " • Lv.$it" } ?: ""),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = TacticalColors.EmeraldBright
                        )
                        if (webForms.size > 1) {
                            OutlinedButton(
                                onClick = { webFormIdx = (webFormIdx + 1) % webForms.size },
                                border = BorderStroke(1.dp, TacticalColors.Sky.copy(alpha = 0.5f))
                            ) {
                                Text("Đổi Form", fontSize = 12.sp, color = TacticalColors.Sky)
                            }
                        }
                    }
                    FormationBoardPreview(curForm, catalog)
                    FormationRoleSummaryRow(curForm)
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    config: AutoConfig,
    onUpdateConfig: (AutoConfig, Boolean) -> Unit,
    onPersistConfig: () -> Unit,
    repository: FormationRepository,
    engineStatus: com.dauthu.auto.service.EngineStatus
) {
    val clipboard = LocalClipboardManager.current
    var copiedLogHint by remember { mutableStateOf(false) }
    LaunchedEffect(copiedLogHint) {
        if (copiedLogHint) {
            delay(2000)
            copiedLogHint = false
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TacticalCard("Tự động & Chiến đấu") {
            SettingSwitchRow(
                title = "Tự vào trận từ Bản đồ / Boss tròn",
                subtitle = "Tự bấm Chiến Đấu khi dừng ở bản đồ hoặc màn 10, 20, 30...",
                checked = config.autoEnterFromMap,
                onCheckedChange = { onUpdateConfig(config.copy(autoEnterFromMap = it), true) }
            )
            HorizontalDivider(color = TacticalColors.Border)
            SettingSwitchRow(
                title = "Ưu tiên Form Web có Lv thấp nhất",
                subtitle = "Phù hợp khi dàn Tatari còn T2 và cần form dễ qua trước",
                checked = config.preferLowestLevel,
                onCheckedChange = { onUpdateConfig(config.copy(preferLowestLevel = it), true) }
            )
            HorizontalDivider(color = TacticalColors.Border)
            LabeledSlider(
                label = "Số lượng Tatari tối đa triển khai: ${config.maxDeployUnits} con",
                value = config.maxDeployUnits.toFloat(),
                range = 5f..15f,
                steps = 9,
                onValueChange = { onUpdateConfig(config.copy(maxDeployUnits = it.roundToInt()), false) },
                onValueChangeFinished = onPersistConfig
            )
            LabeledSlider(
                label = "Thử lại mỗi đội hình trước khi đổi Form: ${config.retriesPerFormation} lần",
                value = config.retriesPerFormation.toFloat(),
                range = 1f..5f,
                steps = 3,
                onValueChange = { onUpdateConfig(config.copy(retriesPerFormation = it.roundToInt()), false) },
                onValueChangeFinished = onPersistConfig
            )
            LabeledSlider(
                label = "Thời gian kéo thả 1 con: ${config.dragDurationMs} ms",
                value = config.dragDurationMs.toFloat(),
                range = 200f..600f,
                steps = 7,
                onValueChange = { onUpdateConfig(config.copy(dragDurationMs = it.roundToInt().toLong()), false) },
                onValueChangeFinished = onPersistConfig
            )
            LabeledSlider(
                label = "Độ trễ giữa các bước lọc/kéo: ${config.stepDelayMs} ms",
                value = config.stepDelayMs.toFloat(),
                range = 120f..600f,
                steps = 11,
                onValueChange = { onUpdateConfig(config.copy(stepDelayMs = it.roundToInt().toLong()), false) },
                onValueChangeFinished = onPersistConfig
            )
            LabeledSlider(
                label = "Chu kỳ quét màn hình Auto: ${config.pollIntervalMs} ms",
                value = config.pollIntervalMs.toFloat(),
                range = 800f..4000f,
                steps = 0,
                onValueChange = {
                    val snapped = ((it / 100f).roundToInt() * 100L).coerceIn(800L, 4000L)
                    onUpdateConfig(config.copy(pollIntervalMs = snapped), false)
                },
                onValueChangeFinished = onPersistConfig
            )
        }

        TacticalCard("Căn chỉnh màn hình & Dữ liệu") {
            Text(
                text = "Mẹo nhanh: Vào màn Xếp Tatari trong game → bấm ⊞ → bấm 🎯 trên thanh nổi để tự căn chỉnh 1 chạm!",
                fontSize = 11.sp,
                color = TacticalColors.EmeraldBright
            )
            LabeledSlider(
                label = "Dịch dọc Cụm trên (Ải + 5 làn địch): ${config.topOffsetYDp.roundToInt()} dp",
                value = config.topOffsetYDp,
                range = -60f..60f,
                steps = 0,
                onValueChange = { onUpdateConfig(config.copy(topOffsetYDp = it), false) },
                onValueChangeFinished = onPersistConfig
            )
            LabeledSlider(
                label = "Dịch dọc Cụm dưới (Khay thẻ + Nút lọc): ${config.trayOffsetYDp.roundToInt()} dp",
                value = config.trayOffsetYDp,
                range = -100f..80f,
                steps = 0,
                onValueChange = { onUpdateConfig(config.copy(trayOffsetYDp = it), false) },
                onValueChangeFinished = onPersistConfig
            )
            LabeledSlider(
                label = "Dịch dọc Lưới 5×5 (chỉnh riêng bàn cờ): ${config.gridOffsetYDp.roundToInt()} dp",
                value = config.gridOffsetYDp,
                range = -100f..80f,
                steps = 0,
                onValueChange = { onUpdateConfig(config.copy(gridOffsetYDp = it), false) },
                onValueChangeFinished = onPersistConfig
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onUpdateConfig(
                            config.copy(topOffsetYDp = 0f, gridOffsetYDp = 0f, trayOffsetYDp = 0f),
                            true
                        )
                    },
                    border = BorderStroke(1.dp, TacticalColors.Border),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Reset căn chỉnh", fontSize = 12.sp, color = TacticalColors.TextPrimary)
                }
                OutlinedButton(
                    onClick = {
                        repository.clearCache()
                        AutoStateBus.log("Đã xóa cache đội hình (sẽ tải bản mới nhất)")
                    },
                    border = BorderStroke(1.dp, TacticalColors.Sky.copy(alpha = 0.5f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Xóa cache web", fontSize = 12.sp, color = TacticalColors.Sky)
                }
            }
        }

        TacticalCard("Chú thích nút trên Thanh nổi") {
            val guide = listOf(
                Triple("▶ / ⏸", TacticalColors.EmeraldBright, "Bật/dừng Auto (xếp đội hình ngay từ màn hiện tại, thua → tự đắp làn & đổi form)"),
                Triple("⚡", TacticalColors.Sky, "Xếp Form 1 cho ải hiện tại ngay (1 lần)"),
                Triple("⏭", TacticalColors.Amber, "Nhảy sang Form kế tiếp (Form 2, 3, Web...)"),
                Triple("🔍", Color(0xFF60A5FA), "Quét tự động ~20 con mạnh nhất từ khay game vào Kho thú"),
                Triple("⊞", TacticalColors.Violet, "Hiện khung lưới 5×5, khay thẻ & 5 làn địch để kiểm tra căn chỉnh"),
                Triple("🎯", TacticalColors.EmeraldBright, "Tự căn chỉnh 1 chạm theo màn Xếp Tatari (hiện khi đang bật ⊞)"),
                Triple("◂ / ▸", TacticalColors.TextSecondary, "Thu gọn / mở rộng thanh nổi trên màn hình nhỏ")
            )
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                for ((sym, col, desc) in guide) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(46.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(col.copy(alpha = 0.14f))
                                .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(sym, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = col)
                        }
                        Text(desc, fontSize = 12.sp, color = TacticalColors.TextSecondary, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        TacticalCard(
            title = "Nhật ký đầy đủ (${engineStatus.logs.size})",
            trailing = if (engineStatus.logs.isNotEmpty()) {
                {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = if (copiedLogHint) "Đã chép!" else "Sao chép",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (copiedLogHint) TacticalColors.EmeraldBright else TacticalColors.Sky,
                            modifier = Modifier.clickable {
                                clipboard.setText(AnnotatedString(engineStatus.logs.joinToString("\n")))
                                copiedLogHint = true
                            }
                        )
                        Text(
                            text = "Xóa hết",
                            fontSize = 12.sp,
                            color = TacticalColors.RedSoft,
                            modifier = Modifier.clickable {
                                AutoStateBus.clearLogs()
                                copiedLogHint = false
                            }
                        )
                    }
                }
            } else null
        ) {
            if (engineStatus.logs.isEmpty()) {
                Text("Chưa có nhật ký nào.", fontSize = 12.sp, color = TacticalColors.TextSecondary)
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(TacticalColors.TerminalBg)
                        .border(1.dp, TacticalColors.Border, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    engineStatus.logs.forEach { line ->
                        Text(
                            text = line,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFCBD5E1),
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TacticalCard(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = TacticalColors.Surface),
        border = BorderStroke(1.dp, TacticalColors.Border),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = TacticalColors.TextPrimary
                )
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun HeroMiniStat(
    value: String,
    label: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(TacticalColors.Bg.copy(alpha = 0.65f))
            .border(1.dp, TacticalColors.Border, RoundedCornerShape(12.dp))
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = color)
        Text(label, fontSize = 11.sp, color = TacticalColors.TextSecondary)
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, color = TacticalColors.TextPrimary)
            Text(
                text = if (granted) "● Đã bật" else "○ Chưa bật",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (granted) TacticalColors.EmeraldBright else TacticalColors.RedSoft
            )
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(
            onClick = onClick,
            border = BorderStroke(
                1.dp,
                if (granted) TacticalColors.Border else TacticalColors.Emerald
            )
        ) {
            Text(
                text = if (granted) "Kiểm tra" else buttonLabel,
                fontSize = 12.sp,
                color = if (granted) TacticalColors.TextSecondary else TacticalColors.EmeraldBright
            )
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TacticalColors.TextPrimary)
            Text(subtitle, fontSize = 11.sp, color = TacticalColors.TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = TacticalColors.OnEmerald,
                checkedTrackColor = TacticalColors.Emerald
            )
        )
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)? = null
) {
    Column {
        Text(label, fontSize = 13.sp, color = TacticalColors.TextPrimary)
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = TacticalColors.EmeraldBright,
                activeTrackColor = TacticalColors.Emerald,
                inactiveTrackColor = TacticalColors.SurfaceElevated
            )
        )
    }
}

@Composable
private fun FormationRoleSummaryRow(formation: FormationEntry) {
    val tankCount = formation.placements.count { it.role == Role.TANK || it.role == Role.GUARDIAN }
    val dpsCount = formation.placements.count { it.role == Role.DPS }
    val supCount = formation.placements.count { it.role == Role.SUPPORT || it.role == Role.SPECIALIST }
    val healCount = formation.placements.count { it.role == Role.HEALER }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf(
            "Tổng ${formation.placements.size}" to TacticalColors.EmeraldBright,
            "Tuyến đầu $tankCount" to TacticalColors.Amber,
            "DPS $dpsCount" to TacticalColors.RedSoft,
            "Hỗ trợ/Hồi ${supCount + healCount}" to TacticalColors.Sky
        ).forEach { (text, col) ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(col.copy(alpha = 0.12f))
                    .padding(vertical = 5.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = text,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = col,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun FormationBoardPreview(formation: FormationEntry, catalog: TatariCatalog) {
    val row0Empty = formation.placements.none { it.row == 0 }
    val boardSig = remember(formation) { formation.boardSignature() }
    var selectedCell by remember(boardSig) { mutableStateOf<Pair<Int, Int>?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF13291F))
                .border(1.5.dp, TacticalColors.Emerald.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                .padding(7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            for (r in 0..4) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    for (c in 0..4) {
                        val formId = formation.board.getOrNull(r)?.getOrNull(c)
                        val placement = formation.placements.firstOrNull { it.row == r && it.col == c }
                        val bmp = remember(formId) { formId?.let { catalog.loadSpriteBitmap(it) } }
                        val fam = remember(formId) { formId?.let { catalog.familyForForm(it) } }
                        val tier = remember(formId, fam) {
                            fam?.forms?.firstOrNull { it.formId.equals(formId, ignoreCase = true) }?.tier
                        }
                        val elColor = placement?.element?.let { TacticalColors.forElement(it) }
                        val isSelected = selectedCell == (r to c)
                        val tileBg = if ((r + c) % 2 == 0) Color(0xFF1F3E2F) else Color(0xFF193427)

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (isSelected) TacticalColors.Emerald.copy(alpha = 0.25f) else tileBg)
                                .border(
                                    width = when {
                                        isSelected -> 2.dp
                                        elColor != null -> 1.5.dp
                                        else -> 0.5.dp
                                    },
                                    color = when {
                                        isSelected -> Color.White
                                        elColor != null -> elColor.copy(alpha = 0.7f)
                                        else -> Color.White.copy(alpha = 0.06f)
                                    },
                                    shape = RoundedCornerShape(9.dp)
                                )
                                .clickable(enabled = formId != null) {
                                    selectedCell = if (isSelected) null else (r to c)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = formId,
                                    modifier = Modifier.size(46.dp)
                                )
                                if (tier != null) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .clip(RoundedCornerShape(topStart = 5.dp))
                                            .background(Color(0xD9090D16))
                                            .padding(horizontal = 3.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = "T$tier",
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = elColor ?: TacticalColors.EmeraldBright
                                        )
                                    }
                                }
                            } else if (r == 0 && row0Empty) {
                                Text(
                                    text = "AoE",
                                    fontSize = 9.sp,
                                    color = TacticalColors.EmeraldBright.copy(alpha = 0.25f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Tap-to-inspect bar for any placed unit on the 5x5 board
        val sel = selectedCell
        if (sel != null) {
            val formId = formation.board.getOrNull(sel.first)?.getOrNull(sel.second)
            val fam = formId?.let { catalog.familyForForm(it) }
            val formObj = fam?.forms?.firstOrNull { it.formId.equals(formId, ignoreCase = true) }
            if (fam != null) {
                val elCol = TacticalColors.forElement(fam.element)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(TacticalColors.Bg.copy(alpha = 0.85f))
                        .border(1.dp, elCol.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.forRole(fam.role),
                        contentDescription = null,
                        tint = elCol,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Hàng ${sel.first + 1}, Cột ${sel.second + 1} • ${formObj?.name ?: fam.name}" +
                            (formObj?.tier?.let { " (T$it)" } ?: "") +
                            " • ${fam.element.displayVi} / ${fam.role.displayVi}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TacticalColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Text(
                text = "Chạm vào bất kỳ Tatari nào trên bàn cờ 5×5 để xem tên & vị trí chi tiết.",
                fontSize = 11.sp,
                color = TacticalColors.TextSecondary
            )
        }
    }
}
