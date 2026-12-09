package br.com.rideassist.state

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface MonitoringStatus {
    data object Idle : MonitoringStatus
    data object Starting : MonitoringStatus
    data object Active : MonitoringStatus
    /** Quadros pretos: o app em primeiro plano provavelmente bloqueia captura (FLAG_SECURE) ou a captura é parcial. */
    data class FramesBlocked(val message: String) : MonitoringStatus
    /** Captura encerrada pelo Android ou pelo usuário; é preciso novo consentimento para retomar. */
    data class Interrupted(val reason: String) : MonitoringStatus
}

object MonitoringState {
    private val _status = MutableStateFlow<MonitoringStatus>(MonitoringStatus.Idle)
    val status: StateFlow<MonitoringStatus> = _status.asStateFlow()
    fun set(s: MonitoringStatus) { _status.value = s }
}
