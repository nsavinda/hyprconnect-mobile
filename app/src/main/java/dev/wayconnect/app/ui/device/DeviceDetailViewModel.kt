package dev.wayconnect.app.ui.device

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.wayconnect.app.domain.model.Device
import dev.wayconnect.app.domain.model.Workspace
import dev.wayconnect.app.domain.repository.DeviceRepository
import dev.wayconnect.app.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DeviceDetailViewModel @Inject constructor(
    private val deviceRepository: DeviceRepository,
    settingsRepository: SettingsRepository
) : ViewModel() {

    private val _device = MutableStateFlow<Device?>(null)
    val device: StateFlow<Device?> = _device.asStateFlow()

    /** Off until the setting is read, so hidden workspaces never flash up. */
    val showWorkspaces: StateFlow<Boolean> = settingsRepository.showWorkspaces
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _workspaces = MutableStateFlow<List<Workspace>>(emptyList())
    val workspaces: StateFlow<List<Workspace>> = _workspaces.asStateFlow()

    private val _isWorkspaceLoading = MutableStateFlow(false)
    val isWorkspaceLoading: StateFlow<Boolean> = _isWorkspaceLoading.asStateFlow()

    private val _workspaceActionError = MutableStateFlow<String?>(null)
    val workspaceActionError: StateFlow<String?> = _workspaceActionError.asStateFlow()

    private val _systemVolume = MutableStateFlow(0.5f)
    val systemVolume: StateFlow<Float> = _systemVolume.asStateFlow()

    private val _systemBrightness = MutableStateFlow(0.5f)
    val systemBrightness: StateFlow<Float> = _systemBrightness.asStateFlow()

    private val _controlsError = MutableStateFlow<String?>(null)
    val controlsError: StateFlow<String?> = _controlsError.asStateFlow()

    fun loadDevice(deviceId: String) {
        viewModelScope.launch {
            deviceRepository.pairedDevices.collect { devices ->
                _device.value = devices.find { it.id == deviceId }
                _isGone.value = _device.value == null
            }
        }
    }

    private val _connectError = MutableStateFlow<String?>(null)
    val connectError: StateFlow<String?> = _connectError.asStateFlow()

    /** True once the device is no longer paired and the screen should close. */
    private val _isGone = MutableStateFlow(false)
    val isGone: StateFlow<Boolean> = _isGone.asStateFlow()

    fun connect() {
        val target = _device.value ?: return
        viewModelScope.launch {
            _connectError.value = null
            if (!deviceRepository.connectToDevice(target)) {
                _connectError.value = "Could not reach ${target.name}. Is WayConnect running there, on the same network?"
            }
        }
    }

    fun unpair() {
        val target = _device.value ?: return
        viewModelScope.launch { deviceRepository.unpairDevice(target.id) }
    }

    fun disconnect() {
        deviceRepository.disconnect()
    }

    fun loadWorkspaces() {
        viewModelScope.launch {
            _isWorkspaceLoading.value = true
            _workspaceActionError.value = null
            try {
                _workspaces.value = deviceRepository.listWorkspaces()
            } catch (e: Exception) {
                _workspaceActionError.value = e.message ?: "Failed to load workspaces"
            } finally {
                _isWorkspaceLoading.value = false
            }
        }
    }

    fun switchWorkspace(id: Int) {
        viewModelScope.launch {
            _workspaceActionError.value = null
            val success = deviceRepository.switchWorkspace(id)
            if (!success) {
                _workspaceActionError.value = "Failed to switch workspace"
                return@launch
            }

            _workspaces.value = deviceRepository.listWorkspaces()
        }
    }

    fun loadSystemControls() {
        viewModelScope.launch {
            _controlsError.value = null
            val volume = deviceRepository.getSystemVolume()
            val brightness = deviceRepository.getSystemBrightness()

            if (volume != null) {
                _systemVolume.value = volume.coerceIn(0f, 1f)
            }
            if (brightness != null) {
                _systemBrightness.value = brightness.coerceIn(0f, 1f)
            }

            if (volume == null || brightness == null) {
                _controlsError.value = "Could not load volume/brightness from desktop"
            }
        }
    }

    fun setSystemVolume(level: Float) {
        _systemVolume.value = level.coerceIn(0f, 1f)
    }

    fun commitSystemVolume(level: Float) {
        viewModelScope.launch {
            _controlsError.value = null
            val success = deviceRepository.setSystemVolume(level.coerceIn(0f, 1f))
            if (!success) {
                _controlsError.value = "Failed to set volume"
            }
        }
    }

    fun setSystemBrightness(level: Float) {
        _systemBrightness.value = level.coerceIn(0f, 1f)
    }

    fun commitSystemBrightness(level: Float) {
        viewModelScope.launch {
            _controlsError.value = null
            val success = deviceRepository.setSystemBrightness(level.coerceIn(0f, 1f))
            if (!success) {
                _controlsError.value = "Failed to set brightness"
            }
        }
    }
}
