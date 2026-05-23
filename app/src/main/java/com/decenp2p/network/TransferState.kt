/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class IncomingTask(
    val fileId: String,
    val fileName: String,
    val fileSize: Long,
    val totalChunks: Int = 0,
    val receivedChunks: Int = 0,
    val progress: Float = 0f,
    val status: String = "connecting"
)

data class ReceivedFile(
    val fileName: String,
    val filePath: String,
    val fileSize: Long = 0L
)

data class PendingRequest(
    val senderDeviceId: String,
    val senderDeviceName: String,
    val senderIp: String,
    val timestamp: Long = System.currentTimeMillis()
)

object TransferState {
    private val _incomingTasks = MutableStateFlow<List<IncomingTask>>(emptyList())
    val incomingTasks: StateFlow<List<IncomingTask>> = _incomingTasks

    private val _completedFiles = MutableStateFlow<List<ReceivedFile>>(emptyList())
    val completedFiles: StateFlow<List<ReceivedFile>> = _completedFiles

    private val _pendingRequest = MutableStateFlow<PendingRequest?>(null)
    val pendingRequest: StateFlow<PendingRequest?> = _pendingRequest

    private var pendingDeferred: CompletableDeferred<Boolean>? = null

    @Volatile var pairingCode: String = ""
    @Volatile var pairingEnabled: Boolean = false

    suspend fun awaitAccept(request: PendingRequest): Boolean {
        _pendingRequest.value = request
        pendingDeferred = CompletableDeferred()
        return pendingDeferred?.await() ?: false
    }

    fun acceptTransfer() {
        _pendingRequest.value = null
        pendingDeferred?.complete(true)
    }

    fun declineTransfer() {
        _pendingRequest.value = null
        pendingDeferred?.complete(false)
    }

    fun onTaskAdded(task: IncomingTask) {
        _incomingTasks.value = _incomingTasks.value + task
    }

    fun onChunkReceived(fileId: String) {
        _incomingTasks.value = _incomingTasks.value.map {
            if (it.fileId == fileId) {
                val received = it.receivedChunks + 1
                val progress = if (it.totalChunks > 0) received.toFloat() / it.totalChunks else 0f
                it.copy(receivedChunks = received, progress = progress,
                    status = if (received >= it.totalChunks) "completing" else "receiving")
            } else it
        }
    }

    fun onTaskComplete(fileId: String, fileName: String, filePath: String, fileSize: Long) {
        _incomingTasks.value = _incomingTasks.value.filter { it.fileId != fileId }
        val existing = _completedFiles.value
        if (existing.none { it.filePath == filePath && it.fileSize == fileSize }) {
            _completedFiles.value = existing + ReceivedFile(fileName, filePath, fileSize)
        }
    }

    fun onTaskError(fileId: String, error: String) {
        if (fileId.isEmpty()) {
            _incomingTasks.value = _incomingTasks.value + IncomingTask(
                fileId = "error_${System.currentTimeMillis()}",
                fileName = "传输错误", fileSize = 0,
                status = "error: $error"
            )
            return
        }
        _incomingTasks.value = _incomingTasks.value.map {
            if (it.fileId == fileId) it.copy(status = "error: $error") else it
        }
    }

    fun clearCompleted() {
        _completedFiles.value = emptyList()
    }
}
