/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.ui.send

import android.content.ClipboardManager
import android.content.ClipData
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.decenp2p.network.PeerInfo
import com.decenp2p.network.TransferTask
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendScreen(viewModel: SendViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) { viewModel.startDiscovery() }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        val paths = uris.mapNotNull { uri -> uri.toFilePath(context) }
        if (paths.isNotEmpty()) {
            viewModel.selectFiles(paths)
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let {
            val paths = it.listFilesInFolder(context)
            if (paths.isNotEmpty()) {
                viewModel.selectFiles(paths)
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris: List<Uri> ->
        val paths = uris.mapNotNull { uri -> uri.toFilePath(context) }
        if (paths.isNotEmpty()) {
            viewModel.selectFiles(paths)
        }
    }

    val fallbackPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        val paths = uris.mapNotNull { uri -> uri.toFilePath(context) }
        if (paths.isNotEmpty()) {
            viewModel.selectFiles(paths)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pickPhotos(photoPickerLauncher, fallbackPhotoPicker)
        } else {
            Toast.makeText(context, "相册权限被拒�?, Toast.LENGTH_SHORT).show()
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("文件列表", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                filePickerLauncher.launch(arrayOf("*/*"))
            }) {
                Text("选择文件")
            }
            OutlinedButton(onClick = {
                folderPickerLauncher.launch(null)
            }) {
                Text("选择文件�?)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val perm = android.Manifest.permission.READ_MEDIA_IMAGES
                    if (ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED) {
                        pickPhotos(photoPickerLauncher, fallbackPhotoPicker)
                    } else {
                        permissionLauncher.launch(perm)
                    }
                } else {
                    pickPhotos(photoPickerLauncher, fallbackPhotoPicker)
                }
            }) {
                Text("📷 照片")
            }
            OutlinedButton(onClick = {
                val clipText = readClipboard(context)
                if (clipText != null) {
                    val file = saveClipboardToFile(context, clipText)
                    if (file != null) {
                        viewModel.selectFiles(listOf(file.absolutePath))
                    }
                } else {
                    Toast.makeText(context, "剪贴板为�?, Toast.LENGTH_SHORT).show()
                }
            }) {
                Text("📋 剪贴�?)
            }
            if (uiState.selectedFiles.isNotEmpty()) {
                TextButton(onClick = { viewModel.clearFiles() }) {
                    Text("清除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        Card(modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp)) {
            if (uiState.selectedFiles.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("请选择要发送的文件", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(modifier = Modifier.padding(8.dp)) {
                    items(uiState.selectedFiles, key = { it.path }) { file ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("\uD83D\uDCC4", fontSize = 16.sp)
                            Spacer(Modifier.width(8.dp))
                            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(formatSize(file.size), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider()
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))

        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text("在线设备", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))

            if (uiState.peers.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("未发现任何设�?, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(uiState.peers, key = { it.deviceId }) { peer ->
                        PeerCard(peer = peer, onClick = { viewModel.onPeerClick(peer) })
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))

        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text("传输队列", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            if (uiState.tasks.isNotEmpty()) {
                LazyColumn {
                    items(uiState.tasks, key = { it.fileId }) { task ->
                        TransferTaskCard(task)
                    }
                }
            }
        }
    }

    if (uiState.pairingDialogVisible) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissPairingDialog() },
            title = { Text("请输入配对码") },
            text = {
                OutlinedTextField(
                    value = uiState.pairingCode,
                    onValueChange = { viewModel.onPairingCodeChange(it) },
                    label = { Text("配对�?) },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmPairing() },
                    enabled = uiState.pairingCode.isNotEmpty()
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissPairingDialog() }) { Text("取消") }
            }
        )
    }

    // 传输错误弹窗
    var showErrorDialog by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.tasks) {
        if (uiState.tasks.any { it.status.startsWith("error") }) {
            showErrorDialog = true
        }
    }
    if (showErrorDialog) {
        val lastError = uiState.tasks.lastOrNull { it.status.startsWith("error") }
        AlertDialog(
            onDismissRequest = { showErrorDialog = false },
            title = { Text("传输失败") },
            text = { Text(lastError?.let { "${it.fileName}\n${it.errorMsg}" } ?: "未知错误") },
            confirmButton = {
                Button(onClick = { showErrorDialog = false }) { Text("确定") }
            }
        )
    }
}

@Composable
fun PeerCard(peer: PeerInfo, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (peer.paired)
                MaterialTheme.colorScheme.surfaceVariant
            else
                MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = if (peer.paired)
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                else
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("\uD83D\uDCBB", fontSize = 22.sp)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(peer.deviceName, fontWeight = FontWeight.Medium)
                Text(
                    "${peer.ip}:${peer.tcpPort} · ${if (peer.paired) "已配�? else "未配�?}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun TransferTaskCard(task: TransferTask) {
    var expanded by remember { mutableStateOf(false) }
    val isError = task.status.startsWith("error")
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .clickable { expanded = !expanded },
        colors = CardDefaults.cardColors(
            containerColor = if (isError) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.2f)
                            else MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(task.fileName, fontSize = 13.sp, modifier = Modifier.weight(1f),
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                Text(
                    if (isError) "�? else "${(task.progress * 100).toInt()}%",
                    fontSize = 11.sp,
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(4.dp))
            if (!isError) {
                LinearProgressIndicator(
                    progress = { task.progress },
                    modifier = Modifier.fillMaxWidth().height(4.dp)
                )
            }
            if (isError) {
                Text(task.errorMsg, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
            }
            if (expanded) {
                Spacer(Modifier.height(4.dp))
                HorizontalDivider()
                Spacer(Modifier.height(4.dp))
                Text("状�? ${task.status}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("文件大小: ${formatSize(task.fileSize)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("传输ID: ${task.fileId}", fontSize = 10.sp, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

private fun formatSize(bytes: Long): String {
    val units = arrayOf("B", "KB", "MB", "GB")
    var size = bytes.toDouble()
    for (u in units) {
        if (size < 1024) return "%.1f %s".format(size, u)
        size /= 1024
    }
    return "%.1f TB".format(size)
}

private fun Uri.toFilePath(context: Context): String? {
    val fileName = try {
        context.contentResolver.query(this, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            cursor.moveToFirst()
            if (nameIndex >= 0) cursor.getString(nameIndex) else null
        }
    } catch (_: Exception) { null }

    return try {
        val inputStream = context.contentResolver.openInputStream(this) ?: return null
        val tempFile = File(context.cacheDir, fileName ?: "selected_file")
        tempFile.outputStream().use { output ->
            inputStream.copyTo(output)
        }
        inputStream.close()
        tempFile.absolutePath
    } catch (_: Exception) { null }
}

private fun Uri.listFilesInFolder(context: Context): List<String> {
    val paths = mutableListOf<String>()
    try {
        val docUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(
            this,
            android.provider.DocumentsContract.getTreeDocumentId(this)
        )
        context.contentResolver.query(docUri, null, null, null, null)?.use { cursor ->
            val nameCol = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val name = if (nameCol >= 0) cursor.getString(nameCol) else null ?: continue
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                if (mime == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) continue

                val childUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(
                    this, android.provider.DocumentsContract.getDocumentId(
                        android.provider.DocumentsContract.buildDocumentUriUsingTree(
                            this, android.provider.DocumentsContract.getTreeDocumentId(this)
                        )
                    ) + "/$name"
                )
                try {
                    val inputStream = context.contentResolver.openInputStream(childUri) ?: continue
                    val tempFile = File(context.cacheDir, name)
                    tempFile.outputStream().use { output ->
                        inputStream.copyTo(output)
                    }
                    inputStream.close()
                    paths.add(tempFile.absolutePath)
                } catch (_: Exception) { }
            }
        }
    } catch (_: Exception) { }
    return paths
}

private fun readClipboard(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount > 0) {
        return clip.getItemAt(0).coerceToText(context).toString()
    }
    return null
}

private fun saveClipboardToFile(context: Context, text: String): File? {
    return try {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val file = File(context.cacheDir, "clipboard_$ts.txt")
        file.writeText(text)
        file
    } catch (_: Exception) {
        null
    }
}

private fun pickPhotos(
    photoPicker: androidx.activity.result.ActivityResultLauncher<PickVisualMediaRequest>,
    fallback: androidx.activity.result.ActivityResultLauncher<String>
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    } else {
        fallback.launch("image/*")
    }
}
