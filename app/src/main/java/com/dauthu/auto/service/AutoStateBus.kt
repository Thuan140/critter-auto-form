package com.dauthu.auto.service

import com.dauthu.auto.model.ScreenState
import com.dauthu.auto.model.StageId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class EngineStatus(
    val isRunning: Boolean = false,
    val isArranging: Boolean = false,
    val screenState: ScreenState = ScreenState.UNKNOWN,
    val currentStage: StageId? = null,
    val formationIndex: Int = 0,
    val formationTotal: Int = 0,
    val message: String = "Sẵn sàng",
    val logs: List<String> = emptyList()
)

object AutoStateBus {
    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun update(transform: (EngineStatus) -> EngineStatus) {
        _status.value = transform(_status.value)
    }

    fun log(msg: String) {
        val line = "[${timeFmt.format(Date())}] $msg"
        _status.value = _status.value.let { cur ->
            cur.copy(
                message = msg,
                logs = (listOf(line) + cur.logs).take(80)
            )
        }
    }

    fun clearLogs() {
        _status.value = _status.value.copy(logs = emptyList())
    }
}
