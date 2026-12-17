package com.dauthu.auto.model

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class FormationSourceMode(val key: String, val labelVi: String, val descVi: String) {
    SMART_THEN_WEB(
        "smart_then_web",
        "Tự tính trước → Dự phòng Web",
        "Ưu tiên đội hình tự tối ưu theo Kho của bạn (3 biến thể), thua hết mới sang form web"
    ),
    SMART_ONLY(
        "smart_only",
        "Chỉ dùng Tự tính theo Kho",
        "Luôn tự tính đội hình khắc hệ từ Kho Tatari mạnh nhất của bạn"
    ),
    WEB_THEN_SMART(
        "web_then_smart",
        "Form Web trước → Dự phòng Tự tính",
        "Thử form trên critterformations.com trước, nếu thua mới tự tính theo kho"
    ),
    WEB_ONLY(
        "web_only",
        "Chỉ dùng Form Web",
        "Chỉ lấy đội hình từ critterformations.com"
    );

    companion object {
        fun fromKey(key: String?): FormationSourceMode =
            entries.firstOrNull { it.key == key } ?: SMART_THEN_WEB
    }
}

data class AutoConfig(
    val retriesPerFormation: Int = 1,
    val dragDurationMs: Long = 380L,
    val stepDelayMs: Long = 240L,
    val pollIntervalMs: Long = 1500L,
    val autoEnterFromMap: Boolean = true,
    val preferLowestLevel: Boolean = false,
    val formationMode: FormationSourceMode = FormationSourceMode.SMART_THEN_WEB,
    val maxDeployUnits: Int = 15,
    val topOffsetYDp: Float = 0f,
    val gridOffsetYDp: Float = 0f,
    val trayOffsetYDp: Float = 0f
)

class ConfigStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("dauthu_auto_config", Context.MODE_PRIVATE)

    companion object {
        private val _configVersion = MutableStateFlow(0L)
        val configVersion: StateFlow<Long> = _configVersion.asStateFlow()
    }

    fun load(): AutoConfig {
        val def = AutoConfig()
        return AutoConfig(
            retriesPerFormation = prefs.getInt("retries_per_formation", def.retriesPerFormation).coerceIn(1, 5),
            dragDurationMs = prefs.getLong("drag_duration_ms", def.dragDurationMs).coerceIn(180L, 650L),
            stepDelayMs = prefs.getLong("step_delay_ms", def.stepDelayMs).coerceIn(120L, 600L),
            pollIntervalMs = prefs.getLong("poll_interval_ms", def.pollIntervalMs).coerceIn(800L, 4000L),
            autoEnterFromMap = prefs.getBoolean("auto_enter_from_map", def.autoEnterFromMap),
            preferLowestLevel = prefs.getBoolean("prefer_lowest_level", def.preferLowestLevel),
            formationMode = FormationSourceMode.fromKey(prefs.getString("formation_mode", null)),
            maxDeployUnits = prefs.getInt("max_deploy_units", def.maxDeployUnits).coerceIn(5, 15),
            topOffsetYDp = prefs.getFloat("top_offset_y_dp", def.topOffsetYDp).coerceIn(-60f, 60f),
            gridOffsetYDp = prefs.getFloat("grid_offset_y_dp", def.gridOffsetYDp).coerceIn(-100f, 80f),
            trayOffsetYDp = prefs.getFloat("tray_offset_y_dp", def.trayOffsetYDp).coerceIn(-100f, 80f)
        )
    }

    fun save(config: AutoConfig) {
        prefs.edit()
            .putInt("retries_per_formation", config.retriesPerFormation)
            .putLong("drag_duration_ms", config.dragDurationMs)
            .putLong("step_delay_ms", config.stepDelayMs)
            .putLong("poll_interval_ms", config.pollIntervalMs)
            .putBoolean("auto_enter_from_map", config.autoEnterFromMap)
            .putBoolean("prefer_lowest_level", config.preferLowestLevel)
            .putString("formation_mode", config.formationMode.key)
            .putInt("max_deploy_units", config.maxDeployUnits)
            .putFloat("top_offset_y_dp", config.topOffsetYDp)
            .putFloat("grid_offset_y_dp", config.gridOffsetYDp)
            .putFloat("tray_offset_y_dp", config.trayOffsetYDp)
            .apply()
        _configVersion.update { it + 1L }
    }
}
