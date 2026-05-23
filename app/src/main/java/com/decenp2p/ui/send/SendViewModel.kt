/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.ui.send

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.decenp2p.config.AppConfig
import com.decenp2p.crypto.CryptoEngine
import com.decenp2p.network.DiscoveryService
import com.decenp2p.network.PeerInfo
import com.decenp2p.network.TransferClient
import com.decenp2p.network.TransferTask
import com.decenp2p.storage.StorageManager
import com.decenp2p.util.Logger
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File

data class SendUiState(
    val selectedFiles: List<FileInfo> = emptyList(),
    val peers: List<PeerInfo> = emptyList(),
    val tasks: List<TransferTask> = emptyList(),
    val pairingDialogVisible: Boolean = false,
    val targetPeer: PeerInfo? = null,
    val pairingCode: String = ""
)

data class FileInfo(val name: String, val size: Long, val path: String)

class SendViewModel(application: Application) : AndroidViewModel(application) {
    private val discovery = DiscoveryService(application)
    private val storage = StorageManager(application)
    private val logger = Logger()
    private val appConfig = AppConfig(application)
    private val crypto = CryptoEngine(1)
    private val transferClient = TransferClient(storage, crypto, logger)
    private var deviceId = ""
    private var deviceName = ""
    private var pairingEnabled = false
    private var pairingCode = ""

    private val _uiState = MutableStateFlow(SendUiState())
    val uiState: StateFlow<SendUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            appConfig.settingsFlow.collect { settings ->
                deviceId = settings.deviceId
                deviceName = settings.deviceName
                pairingEnabled = settings.pairingEnabled
                pairingCode = settings.pairingCode
                discovery.configurePairing(settings.pairingEnabled, settings.pairingCode)
                crypto.level = settings.encryptionLevel
                transferClient.updateCrypto(crypto)
                discovery.configure(
                    name = settings.deviceName,
                    id = settings.deviceId,
                    udp = settings.udpPort,
                    tcp = settings.tcpPort,
                    paired = settings.pairedDevices,
                    blacklist = settings.networkBlacklist
                )
            }
        }
        viewModelScope.launch {
            discovery.peers.collect { peers ->
                _uiState.update { it.copy(peers = peers) }
            }
        }
        viewModelScope.launch {
            transferClient.tasks.collect { tasks ->
                _uiState.update { it.copy(tasks = tasks) }
            }
        }
    }

    fun startDiscovery() { discovery.start() }
    fun stopDiscovery() { discovery.stop() }

    fun selectFiles(paths: List<String>) {
        val files = paths.map { path ->
            val file = File(path)
            FileInfo(file.name, file.length(), path)
        }
        _uiState.update { it.copy(selectedFiles = files) }
    }

    fun clearFiles() {
        _uiState.update { it.copy(selectedFiles = emptyList()) }
    }

    fun onPeerClick(peer: PeerInfo) {
        if (_uiState.value.selectedFiles.isEmpty()) return
        _uiState.update { it.copy(targetPeer = peer) }
        if (pairingEnabled) {
            _uiState.update { it.copy(pairingDialogVisible = true) }
        } else {
            startTransfer()
        }
    }

    fun onPairingCodeChange(code: String) {
        _uiState.update { it.copy(pairingCode = code) }
    }

    fun confirmPairing() {
        val code = _uiState.value.pairingCode
        _uiState.update { it.copy(pairingDialogVisible = false, pairingCode = "") }
        startTransfer(code)
    }

    fun dismissPairingDialog() {
        _uiState.update { it.copy(pairingDialogVisible = false, pairingCode = "") }
    }

    private fun startTransfer(passwd: String = "") {
        val peer = _uiState.value.targetPeer ?: return
        val files = _uiState.value.selectedFiles
        viewModelScope.launch {
            transferClient.sendFiles(
                filePaths = files.map { it.path },
                peerIp = peer.ip,
                peerTcpPort = peer.tcpPort,
                deviceId = deviceId,
                deviceName = deviceName,
                pairingCode = passwd
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        discovery.stop()
    }
}
