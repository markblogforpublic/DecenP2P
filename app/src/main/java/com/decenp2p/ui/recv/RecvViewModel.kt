/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.ui.recv

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.decenp2p.config.AppConfig
import com.decenp2p.network.IncomingTask
import com.decenp2p.network.ReceivedFile
import com.decenp2p.network.TransferState
import com.decenp2p.storage.StorageManager
import com.decenp2p.util.Logger
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File

data class RecvUiState(
    val incomingTasks: List<IncomingTask> = emptyList(),
    val completedFiles: List<ReceivedFile> = emptyList(),
    val savePath: String = "",
    val filterActive: Boolean = false,
    val blockedExts: List<String> = emptyList()
)

class RecvViewModel(application: Application) : AndroidViewModel(application) {
    private val storage = StorageManager(application)
    private val logger = Logger()
    private val appConfig = AppConfig(application)

    private val _uiState = MutableStateFlow(RecvUiState())
    val uiState: StateFlow<RecvUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            appConfig.settingsFlow.collect { settings ->
                storage.setSavePath(settings.savePath)
                TransferState.pairingEnabled = settings.pairingEnabled
                TransferState.pairingCode = settings.pairingCode
                _uiState.update { it.copy(
                    savePath = settings.savePath,
                    filterActive = settings.fileTypeBlacklist.isNotEmpty(),
                    blockedExts = settings.fileTypeBlacklist
                ) }
            }
        }
        viewModelScope.launch {
            TransferState.incomingTasks.collect { tasks ->
                _uiState.update { it.copy(incomingTasks = tasks) }
            }
        }
        viewModelScope.launch {
            TransferState.completedFiles.collect { files ->
                _uiState.update { it.copy(completedFiles = files.distinctBy { f -> "${f.filePath}_${f.fileSize}" }) }
            }
        }
    }

    fun setSavePath(path: String) {
        viewModelScope.launch {
            val settings = appConfig.settingsFlow.first()
            appConfig.update(settings.copy(savePath = path))
            storage.setSavePath(path)
            _uiState.update { it.copy(savePath = path) }
        }
    }

    fun openFile(filePath: String) {
        try {
            val file = File(filePath)
            if (!file.exists()) return
            val app = getApplication<Application>()
            val uri = FileProvider.getUriForFile(
                app, "${app.packageName}.fileprovider", file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, getMimeType(filePath))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(intent)
        } catch (e: Exception) {
            logger.log("FILE", "OPEN_ERROR", "Cannot open file: ${e.message}")
        }
    }

    fun clearLogs() { logger.clear() }

    private fun getMimeType(path: String): String {
        val ext = path.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "txt", "log", "md" -> "text/plain"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "rar" -> "application/x-rar-compressed"
            "apk" -> "application/vnd.android.package-archive"
            "doc", "docx" -> "application/msword"
            "xls", "xlsx" -> "application/vnd.ms-excel"
            else -> "*/*"
        }
    }
}
