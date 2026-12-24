package dev.hyprconnect.app.ui.pairing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.hyprconnect.app.data.remote.PairingException
import dev.hyprconnect.app.domain.repository.DeviceRepository
import dev.hyprconnect.app.domain.repository.PairingOutcome
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface PairingUiState {
    data object Connecting : PairingUiState
    /** Showing the code; [confirmed] once the user said it matches. */
    data class Compare(val code: String, val confirmed: Boolean) : PairingUiState
    data class Failed(val message: String) : PairingUiState
    data object Paired : PairingUiState
}

@HiltViewModel
class PairingViewModel @Inject constructor(
    private val deviceRepository: DeviceRepository
) : ViewModel() {

    private val _state = MutableStateFlow<PairingUiState>(PairingUiState.Connecting)
    val state: StateFlow<PairingUiState> = _state.asStateFlow()

    private var attempt: Job? = null

    /** Starts once per screen; use [retry] for another attempt. */
    fun start(deviceId: String) {
        if (attempt == null) retry(deviceId)
    }

    fun retry(deviceId: String) {
        attempt?.cancel()
        _state.value = PairingUiState.Connecting
        attempt = viewModelScope.launch {
            val device = deviceRepository.discoveredDevices.first().find { it.id == deviceId }
            if (device == null) {
                _state.value = PairingUiState.Failed("This desktop is no longer visible. Go back and scan again.")
                return@launch
            }
            _state.value = try {
                val session = deviceRepository.startPairing(device)
                _state.value = PairingUiState.Compare(session.code, confirmed = false)
                when (deviceRepository.awaitPairing()) {
                    is PairingOutcome.Approved -> PairingUiState.Paired
                    PairingOutcome.Rejected -> PairingUiState.Failed("The request was rejected on the desktop.")
                    PairingOutcome.Expired -> PairingUiState.Failed("Nobody confirmed in time.")
                    PairingOutcome.Cancelled -> PairingUiState.Failed("Pairing was cancelled.")
                    PairingOutcome.ConnectionLost -> PairingUiState.Failed("The connection to the desktop was lost.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure(e)
            }
        }
    }

    fun confirmMatch() {
        val current = _state.value as? PairingUiState.Compare ?: return
        if (current.confirmed) return
        _state.value = current.copy(confirmed = true)
        viewModelScope.launch {
            try {
                deviceRepository.confirmPairing()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // If the attempt itself ended, its outcome is the better message.
                if (_state.value is PairingUiState.Compare) {
                    abandon()
                    _state.value = failure(e)
                }
            }
        }
    }

    fun rejectMismatch() {
        abandon()
        _state.value = PairingUiState.Failed(
            "The codes were different, so nothing was paired. Someone may be interfering with this network. Try again on a network you trust."
        )
    }

    private fun abandon() {
        attempt?.cancel()
        deviceRepository.cancelPairing()
    }

    private fun failure(e: Exception) = PairingUiState.Failed(
        (e as? PairingException)?.message ?: "Something went wrong while pairing."
    )

    override fun onCleared() {
        deviceRepository.cancelPairing()
    }
}
