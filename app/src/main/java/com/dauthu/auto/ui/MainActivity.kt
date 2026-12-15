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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.dauthu.auto.data.FormationRepository
import com.dauthu.auto.data.TatariCatalog
import com.dauthu.auto.model.AutoConfig
import com.dauthu.auto.model.ConfigStore
import com.dauthu.auto.model.FormationEntry
import com.dauthu.auto.model.StageId
import com.dauthu.auto.service.AutoAccessibilityService
import com.dauthu.auto.service.AutoStateBus
import com.dauthu.auto.service.FloatingControlService
import com.dauthu.auto.service.ScreenCaptureService
import com.dauthu.auto.ui.theme.DauThuAutoTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private lateinit var configStore: ConfigStore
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
        configStore = ConfigStore(this)
        catalog = TatariCatalog(this).apply { ensureLoaded() }
        repository = FormationRepository(this, catalog)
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
                        startActivity(intent)
                    },
                    onOpenAccessibility = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onRequestScreenCapture = {
                        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                        captureLauncher.launch(mgr.createScreenCaptureIntent())
                    },
                    onToggleOverlay = { shouldStart ->
                        if (shouldStart) {
                            startForegroundService(Intent(this, FloatingControlService::class.java))
                        } else {
                            stopService(Intent(this, FloatingControlService::class.java))
                        }
                    },
                    configStore = configStore,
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
    catalog: TatariCatalog,
    repository: FormationRepository
) {
    val accConnected by AutoAccessibilityService.connected.collectAsState()
    val captureActive by ScreenCaptureService.active.collectAsState()
    val overlayRunning by FloatingControlService.running.collectAsState()
    val engineStatus by AutoStateBus.status.collectAsState()

    var config by remember { mutableStateOf(configStore.load()) }
    var stageQuery by remember { mutableStateOf("17-6") }
    var previewForms by remember { mutableStateOf<List<FormationEntry>>(emptyList()) }
    var previewFormIdx by remember { mutableIntStateOf(0) }
    var previewMsg by remember { mutableStateOf("Nhập số ải (vd: 17-6, 8-6) để xem trước đội hình từ critterformations.com") }
    var isLoadingPreview by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun updateConfig(newCfg: AutoConfig) {
        config = newCfg
        configStore.save(newCfg)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Đấu Thú Auto Form", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(
                            "Tự xếp đội hình 5×5 theo Critter Formations",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Permission Checklist Card
            SectionCard("1. Cấp 3 quyền để chạy độc lập") {
                PermissionRow(
                    title = "Hiển thị trên ứng dụng khác (Overlay)",
                    granted = hasOverlayPermission,
                    buttonLabel = "Cấp quyền",
                    onClick = onRequestOverlay
                )
                PermissionRow(
                    title = "Dịch vụ Trợ năng (Tự kéo thả Tatari)",
                    granted = accConnected,
                    buttonLabel = "Mở cài đặt",
                    onClick = onOpenAccessibility
                )
                PermissionRow(
                    title = "Chụp màn hình (Đọc số ải & thẻ)",
                    granted = captureActive,
                    buttonLabel = "Bật chụp",
                    onClick = onRequestScreenCapture
                )
            }

            // 2. Launch Floating Overlay Card
            val allReady = hasOverlayPermission && accConnected && captureActive
            SectionCard("2. Thanh điều khiển nổi trên game") {
                Button(
                    onClick = { onToggleOverlay(!overlayRunning) },
                    enabled = hasOverlayPermission || overlayRunning,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (overlayRunning) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary
                    )
                ) {
                    Text(
                        text = if (overlayRunning) "Tắt thanh điều khiển nổi" else "Bật thanh điều khiển nổi",
                        fontWeight = FontWeight.Bold,
                        color = if (overlayRunning) Color.White else MaterialTheme.colorScheme.onPrimary
                    )
                }
                if (!allReady) {
                    Text(
                        "Hãy bật đủ 3 quyền ở mục 1 trước khi bấm ▶ trên thanh nổi.",
                        fontSize = 12.sp,
                        color = Color(0xFFFBBF24)
                    )
                }
                Text(
                    "▶ / ⏸: Chạy/Dừng tự động đi map (thua → tự thử Form 2, 3...)\n" +
                        "⚡: Xếp Form 1 của ải hiện tại ngay (1 lần)\n" +
                        "⏭: Nhảy sang Form kế tiếp (Form 2, 3...) nếu thiếu T3\n" +
                        "⊞: Hiện khung lưới 5×5 & khay thẻ để kiểm tra độ khớp",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp
                )
            }

            // 3. Formation Previewer Card
            SectionCard("3. Tra cứu đội hình 5×5 (Critter Formations)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = stageQuery,
                        onValueChange = { stageQuery = it },
                        label = { Text("Số ải (vd 17-6)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = !isLoadingPreview,
                        onClick = {
                            val st = StageId.parse(stageQuery)
                            if (st == null) {
                                previewMsg = "Số ải không hợp lệ (ví dụ đúng: 17-6)"
                                return@Button
                            }
                            isLoadingPreview = true
                            previewMsg = "Đang tải dữ liệu chương ${st.chapter}..."
                            scope.launch {
                                val forms = repository.getFormationsForStage(
                                    st,
                                    preferLowestLevel = config.preferLowestLevel
                                )
                                previewForms = forms
                                previewFormIdx = 0
                                previewMsg = if (forms.isEmpty()) {
                                    "Không có đội hình nào cho ải $st"
                                } else {
                                    "Tìm thấy ${forms.size} đội hình cho ải $st"
                                }
                                isLoadingPreview = false
                            }
                        }
                    ) {
                        Text(if (isLoadingPreview) "Đang tải..." else "Xem form")
                    }
                }
                Text(previewMsg, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                if (previewForms.isNotEmpty()) {
                    val curForm = previewForms[previewFormIdx.coerceIn(0, previewForms.lastIndex)]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Form ${previewFormIdx + 1}/${previewForms.size} • ${curForm.stageRangeLabel}" +
                                (curForm.tatariLevel?.let { " • Lv.$it" } ?: ""),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (previewForms.size > 1) {
                            OutlinedButton(
                                onClick = { previewFormIdx = (previewFormIdx + 1) % previewForms.size }
                            ) {
                                Text("Đổi Form", fontSize = 12.sp)
                            }
                        }
                    }
                    FormationBoardPreview(curForm, catalog)
                }
            }

            // 4. Settings & Calibration Card
            SectionCard("4. Cài đặt & Căn chỉnh (Điện thoại / Giả lập)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Tự vào trận từ Bản đồ / Boss tròn", fontSize = 14.sp)
                        Text(
                            "Tự bấm Chiến Đấu khi game dừng ở bản đồ hoặc màn 10, 20, 30...",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = config.autoEnterFromMap,
                        onCheckedChange = { updateConfig(config.copy(autoEnterFromMap = it)) }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ưu tiên Form có Lv Tatari thấp nhất", fontSize = 14.sp)
                        Text(
                            "Thích hợp khi dàn Tatari của bạn còn T2 và cần form dễ qua trước",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = config.preferLowestLevel,
                        onCheckedChange = { updateConfig(config.copy(preferLowestLevel = it)) }
                    )
                }

                LabeledSlider(
                    label = "Thử lại mỗi đội hình trước khi đổi Form: ${config.retriesPerFormation} lần",
                    value = config.retriesPerFormation.toFloat(),
                    range = 1f..5f,
                    steps = 3,
                    onValueChange = { updateConfig(config.copy(retriesPerFormation = it.roundToInt())) }
                )

                LabeledSlider(
                    label = "Thời gian kéo thả 1 con: ${config.dragDurationMs} ms",
                    value = config.dragDurationMs.toFloat(),
                    range = 200f..600f,
                    steps = 7,
                    onValueChange = { updateConfig(config.copy(dragDurationMs = it.roundToInt().toLong())) }
                )

                LabeledSlider(
                    label = "Dịch dọc Lưới 5×5: ${config.gridOffsetYDp.roundToInt()} dp",
                    value = config.gridOffsetYDp,
                    range = -50f..50f,
                    steps = 0,
                    onValueChange = { updateConfig(config.copy(gridOffsetYDp = it)) }
                )

                LabeledSlider(
                    label = "Dịch dọc Khay thẻ: ${config.trayOffsetYDp.roundToInt()} dp",
                    value = config.trayOffsetYDp,
                    range = -50f..50f,
                    steps = 0,
                    onValueChange = { updateConfig(config.copy(trayOffsetYDp = it)) }
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            updateConfig(config.copy(gridOffsetYDp = 0f, trayOffsetYDp = 0f))
                        }
                    ) {
                        Text("Reset căn chỉnh", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            repository.clearCache()
                            AutoStateBus.log("Đã xóa cache đội hình (sẽ tải bản mới nhất)")
                        }
                    ) {
                        Text("Xóa cache web", fontSize = 12.sp)
                    }
                }
            }

            // 5. Live Logs Card
            SectionCard("5. Nhật ký hoạt động (${engineStatus.screenState.labelVi})") {
                if (engineStatus.logs.isEmpty()) {
                    Text(
                        "Chưa có hoạt động nào.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF070B14))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        engineStatus.logs.take(15).forEach { line ->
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
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            content()
        }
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
            Text(title, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(
                text = if (granted) "● Đã bật" else "○ Chưa bật",
                fontSize = 12.sp,
                color = if (granted) Color(0xFF34D399) else Color(0xFFF87171)
            )
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = onClick) {
            Text(if (granted) "Kiểm tra" else buttonLabel, fontSize = 12.sp)
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    Column {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
        Slider(value = value, onValueChange = onValueChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun FormationBoardPreview(formation: FormationEntry, catalog: TatariCatalog) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1F3B2C))
            .border(1.5.dp, Color(0xFF34D399), RoundedCornerShape(10.dp))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (r in 0..4) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (c in 0..4) {
                    val formId = formation.board.getOrNull(r)?.getOrNull(c)
                    val bmp = remember(formId) { formId?.let { catalog.loadSpriteBitmap(it) } }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if ((r + c) % 2 == 0) Color(0xFF2B4D3A) else Color(0xFF244332)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = formId,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
