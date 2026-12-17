package com.dauthu.auto.service

import com.dauthu.auto.model.ScreenState
import com.dauthu.auto.model.StageId
import com.dauthu.auto.vision.EnemyBoardInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class EngineStatus(
    val isRunning: Boolean = false,
    val isArranging: Boolean = false,
    val screenState: ScreenState = ScreenState.UNKNOWN,
    val currentStage: StageId? = null,
    val lastEnemyBoard: EnemyBoardInfo? = null,
    val formationIndex: Int = 0,
    val formationTotal: Int = 0,
    val message: String = "Sẵn sàng",
    val logs: List<String> = emptyList()
)

object AutoStateBus {
    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

    fun update(transform: (EngineStatus) -> EngineStatus) {
        _status.update(transform)
    }

    fun log(msg: String) {
        val line = "[${LocalTime.now().format(timeFmt)}] $msg"
        _status.update { cur ->
            cur.copy(
                message = msg,
                logs = (listOf(line) + cur.logs).take(80)
            )
        }
    }

    fun clearLogs() {
        _status.update { it.copy(logs = emptyList()) }
    }
}
