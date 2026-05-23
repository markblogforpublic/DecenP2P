/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.ui.recv

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.decenp2p.network.IncomingTask
import com.decenp2p.network.ReceivedFile
import com.decenp2p.network.TransferState

@Composable
fun RecvScreen(viewModel: RecvViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(uiState.incomingTasks) {
        val errors = uiState.incomingTasks.filter { it.status.startsWith("error: ") }
        if (errors.isNotEmpty()) {
            errorMessage = errors.last().status.removePrefix("error: ")
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let {
            val path = it.toFolderPath(context) ?: uiState.savePath
            viewModel.setSavePath(path)
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        if (uiState.filterActive) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
                ),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            ) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("�?, fontSize = 16.sp)
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("文件类型过滤已开�?, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
                        Text(
                            "已禁�? ${uiState.blockedExts.take(10).joinToString(", ")}" +
                                if (uiState.blockedExts.size > 10) " ..." else "",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("保存�?", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = uiState.savePath, onValueChange = {}, readOnly = true,
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                textStyle = MaterialTheme.typography.bodySmall
            )
            OutlinedButton(onClick = { folderPickerLauncher.launch(null) }) { Text("浏览...") }
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        Row(modifier = Modifier.weight(1f)) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("传输状�?, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                if (uiState.incomingTasks.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text("暂无接收任务", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn {
                        items(uiState.incomingTasks, key = { it.fileId }) { task ->
                            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(task.fileName, fontSize = 13.sp)
                                    Spacer(Modifier.height(4.dp))
                                    LinearProgressIndicator(
                                        progress = { task.progress },
                                        modifier = Modifier.fillMaxWidth().height(4.dp)
                                    )
                                    val isError = task.status.startsWith("error: ")
                                    Text(
                                        when {
                                            isError -> "�?传输失败"
                                            task.status == "receiving" -> "传输�?
                                            task.status == "completing" -> "即将完成"
                                            else -> task.status
                                        },
                                        fontSize = 11.sp,
                                        color = if (isError) MaterialTheme.colorScheme.error
                                                else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (isError) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            task.status.removePrefix("error: "),
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                Text("已完�?, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                if (uiState.completedFiles.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text("暂无完成文件", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn {
                        items(uiState.completedFiles, key = { "${it.filePath}_${it.fileSize}" }) { file ->
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .clickable { viewModel.openFile(file.filePath) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("\u2705", fontSize = 16.sp)
                                Spacer(Modifier.width(8.dp))
                                Text(file.fileName, fontSize = 14.sp)
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    // 错误弹窗
    errorMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("传输失败") },
            text = { Text(msg) },
            confirmButton = {
                Button(onClick = { errorMessage = null }) { Text("确定") }
            }
        )
    }

    // 接收确认弹窗
    val pendingRequest by TransferState.pendingRequest.collectAsState()
    pendingRequest?.let { req ->
        AlertDialog(
            onDismissRequest = { TransferState.declineTransfer() },
            title = { Text("接收确认") },
            text = { Text("是否接收来自 ${req.senderDeviceName} (${req.senderIp}) 的文件传�?") },
            confirmButton = { Button(onClick = { TransferState.acceptTransfer() }) { Text("接收") } },
            dismissButton = { TextButton(onClick = { TransferState.declineTransfer() }) { Text("拒绝") } }
        )
    }
}

private fun Uri.toFolderPath(context: Context): String? {
    return try {
        val docId = android.provider.DocumentsContract.getTreeDocumentId(this)
        val docUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(this, docId)
        context.contentResolver.query(docUri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val displayName = cursor.getString(
                    cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                ) ?: "Downloads"
                val downloadDir = android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS
                )
                val customDir = java.io.File(downloadDir.parentFile, displayName)
                if (!customDir.exists()) customDir.mkdirs()
                customDir.absolutePath
            } else null
        }
    } catch (_: Exception) {
        null
    }
}
