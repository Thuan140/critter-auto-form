package com.dauthu.auto.model

import android.content.Context
import android.content.SharedPreferences

data class AutoConfig(
    val retriesPerFormation: Int = 1,
    val dragDurationMs: Long = 320L,
    val stepDelayMs: Long = 220L,
    val pollIntervalMs: Long = 1500L,
    val autoEnterFromMap: Boolean = true,
    val preferLowestLevel: Boolean = false,
    val gridOffsetYDp: Float = 0f,
    val trayOffsetYDp: Float = 0f
)

class ConfigStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("dauthu_auto_config", Context.MODE_PRIVATE)

    fun load(): AutoConfig = AutoConfig(
        retriesPerFormation = prefs.getInt("retries_per_formation", 1).coerceIn(1, 5),
        dragDurationMs = prefs.getLong("drag_duration_ms", 320L).coerceIn(180L, 650L),
        stepDelayMs = prefs.getLong("step_delay_ms", 220L).coerceIn(120L, 600L),
        pollIntervalMs = prefs.getLong("poll_interval_ms", 1500L).coerceIn(800L, 4000L),
        autoEnterFromMap = prefs.getBoolean("auto_enter_from_map", true),
        preferLowestLevel = prefs.getBoolean("prefer_lowest_level", false),
        gridOffsetYDp = prefs.getFloat("grid_offset_y_dp", 0f).coerceIn(-60f, 60f),
        trayOffsetYDp = prefs.getFloat("tray_offset_y_dp", 0f).coerceIn(-60f, 60f)
    )

    fun save(config: AutoConfig) {
        prefs.edit()
            .putInt("retries_per_formation", config.retriesPerFormation)
            .putLong("drag_duration_ms", config.dragDurationMs)
            .putLong("step_delay_ms", config.stepDelayMs)
            .putLong("poll_interval_ms", config.pollIntervalMs)
            .putBoolean("auto_enter_from_map", config.autoEnterFromMap)
            .putBoolean("prefer_lowest_level", config.preferLowestLevel)
            .putFloat("grid_offset_y_dp", config.gridOffsetYDp)
            .putFloat("tray_offset_y_dp", config.trayOffsetYDp)
            .apply()
    }
}
