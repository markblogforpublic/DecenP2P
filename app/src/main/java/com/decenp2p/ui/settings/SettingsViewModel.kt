/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.decenp2p.config.AppConfig
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class SettingsUiState(
    val deviceName: String = android.os.Build.MODEL,
    val deviceId: String = "",
    val udpPort: String = "47777",
    val tcpPort: String = "48888",
    val encryptionLevel: Int = 1,
    val searchTimeout: String = "30",
    val savePath: String = "",
    val networkBlacklist: String = "",
    val selectedFileTypes: Set<String> = emptySet(),
    val customFileTypes: String = "",
    val pairingEnabled: Boolean = false,
    val pairingCode: String = "",
    val saveStatus: String = ""
)

val COMMON_FILE_TYPES = mapOf(
    "文档�? to listOf(".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx", ".txt"),
    "图片�? to listOf(".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp"),
    "视频�? to listOf(".mp4", ".avi", ".mkv", ".mov", ".wmv", ".flv"),
    "音频�? to listOf(".mp3", ".wav", ".flac", ".aac", ".ogg"),
    "压缩�? to listOf(".zip", ".rar", ".7z", ".tar", ".gz"),
    "可执�? to listOf(".exe", ".msi", ".bat", ".sh", ".apk"),
    "代码�? to listOf(".py", ".js", ".java", ".kt", ".cpp", ".c", ".ts"),
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val appConfig = AppConfig(application)

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            appConfig.settingsFlow.collect { settings ->
                _uiState.update {
                    it.copy(
                        deviceName = settings.deviceName,
                        deviceId = settings.deviceId,
                        udpPort = settings.udpPort.toString(),
                        tcpPort = settings.tcpPort.toString(),
                        encryptionLevel = settings.encryptionLevel,
                        searchTimeout = settings.searchTimeout.toString(),
                        savePath = settings.savePath,
                        networkBlacklist = settings.networkBlacklist.joinToString(", "),
                        selectedFileTypes = settings.fileTypeBlacklist.toSet(),
                        customFileTypes = "",
                        pairingEnabled = settings.pairingEnabled,
                        pairingCode = settings.pairingCode
                    )
                }
            }
        }
    }

    fun onDeviceNameChange(value: String) { _uiState.update { it.copy(deviceName = value) } }
    fun onUdpPortChange(value: String) { _uiState.update { it.copy(udpPort = value) } }
    fun onTcpPortChange(value: String) { _uiState.update { it.copy(tcpPort = value) } }
    fun onEncryptionLevelChange(value: Int) { _uiState.update { it.copy(encryptionLevel = value) } }
    fun onSearchTimeoutChange(value: String) { _uiState.update { it.copy(searchTimeout = value) } }
    fun onNetworkBlacklistChange(value: String) { _uiState.update { it.copy(networkBlacklist = value) } }
    fun onPairingEnabledChange(value: Boolean) { _uiState.update { it.copy(pairingEnabled = value) } }
    fun onPairingCodeChange(value: String) { _uiState.update { it.copy(pairingCode = value) } }

    fun toggleFileType(type: String) {
        _uiState.update { state ->
            val newSet = state.selectedFileTypes.toMutableSet()
            if (type in newSet) newSet.remove(type) else newSet.add(type)
            state.copy(selectedFileTypes = newSet)
        }
    }

    fun toggleFileTypeGroup(extensions: List<String>) {
        _uiState.update { state ->
            val newSet = state.selectedFileTypes.toMutableSet()
            val allSelected = extensions.all { it in newSet }
            if (allSelected) newSet.removeAll(extensions.toSet())
            else newSet.addAll(extensions)
            state.copy(selectedFileTypes = newSet)
        }
    }

    fun onCustomFileTypesChange(value: String) {
        _uiState.update { it.copy(customFileTypes = value) }
    }

    fun saveSettings() {
        viewModelScope.launch {
            val state = _uiState.value
            val current = appConfig.settingsFlow.first()
            val allFileTypes = state.selectedFileTypes +
                state.customFileTypes.split(",").map { it.trim() }.filter { it.isNotBlank() }
            appConfig.update(
                current.copy(
                    deviceName = state.deviceName,
                    udpPort = state.udpPort.toIntOrNull() ?: 47777,
                    tcpPort = state.tcpPort.toIntOrNull() ?: 48888,
                    encryptionLevel = state.encryptionLevel,
                    searchTimeout = state.searchTimeout.toIntOrNull() ?: 30,
                    savePath = state.savePath,
                    networkBlacklist = state.networkBlacklist
                        .split(",").map { it.trim() }.filter { it.isNotBlank() },
                    fileTypeBlacklist = allFileTypes.toList(),
                    pairingEnabled = state.pairingEnabled,
                    pairingCode = state.pairingCode
                )
            )
            android.util.Log.i("SettingsVM", "Save: pairing=${state.pairingEnabled} code='${state.pairingCode}'")
            _uiState.update { it.copy(saveStatus = "设置已保�?) }
        }
    }
}
