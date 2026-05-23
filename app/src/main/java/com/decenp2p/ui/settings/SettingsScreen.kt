/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel) {
    val uiState by viewModel.uiState.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp)
    ) {
        item { Text("设置", style = MaterialTheme.typography.headlineMedium) }
        item { Spacer(Modifier.height(8.dp)) }

        item {
            OutlinedTextField(
                value = uiState.deviceName,
                onValueChange = { viewModel.onDeviceNameChange(it) },
                label = { Text("设备名称") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                supportingText = { Text("在局域网中显示的名称") }
            )
        }
        item { Spacer(Modifier.height(12.dp)) }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = uiState.udpPort,
                    onValueChange = { viewModel.onUdpPortChange(it) },
                    label = { Text("UDP 端口") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    supportingText = { Text("设备发现") }
                )
                OutlinedTextField(
                    value = uiState.tcpPort,
                    onValueChange = { viewModel.onTcpPortChange(it) },
                    label = { Text("TCP 端口") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    supportingText = { Text("文件传输") }
                )
            }
        }
        item { Spacer(Modifier.height(12.dp)) }

        item {
            OutlinedTextField(
                value = uiState.searchTimeout,
                onValueChange = { viewModel.onSearchTimeoutChange(it) },
                label = { Text("搜索超时(�?") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
        }

        item { Spacer(Modifier.height(20.dp)) }
        item { HorizontalDivider() }
        item { Spacer(Modifier.height(16.dp)) }

        item {
            Text("加密等级", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "选择传输过程中的数据保护级别",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
        }

        item {
            EncryptionLevelCard(
                title = "Level 1 · 不加�?,
                desc = "纯明�?TCP 二进制流传输，不做任何加密处理。速度最快，适合在完全可信的局域网内使用�?,
                selected = uiState.encryptionLevel == 1,
                onClick = { viewModel.onEncryptionLevelChange(1) }
            )
        }
        item {
            EncryptionLevelCard(
                title = "Level 2 · 防篡�?,
                desc = "明文传输 + 每分�?SHA-256 强校验。不加密内容但能检测数据是否在传输中被篡改或损坏�?,
                selected = uiState.encryptionLevel == 2,
                onClick = { viewModel.onEncryptionLevelChange(2) }
            )
        }

        item { Spacer(Modifier.height(20.dp)) }
        item { HorizontalDivider() }
        item { Spacer(Modifier.height(16.dp)) }

        item {
            Text("配对码设�?, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "开启后，其他设备连接时需要输入配对码才能发送文�?,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("启用配对�?, style = MaterialTheme.typography.titleSmall)
                Switch(
                    checked = uiState.pairingEnabled,
                    onCheckedChange = { viewModel.onPairingEnabledChange(it) }
                )
            }
        }

        if (uiState.pairingEnabled) {
            item {
                OutlinedTextField(
                    value = uiState.pairingCode,
                    onValueChange = { viewModel.onPairingCodeChange(it) },
                    label = { Text("配对�?) },
                    placeholder = { Text("请输入配对码") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    supportingText = { Text("对方设备输入此配对码后即可建立连�?) }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
        item { HorizontalDivider() }
        item { Spacer(Modifier.height(16.dp)) }

        item {
            OutlinedTextField(
                value = uiState.networkBlacklist,
                onValueChange = { viewModel.onNetworkBlacklistChange(it) },
                label = { Text("网卡黑名�?) },
                placeholder = { Text("e.g. 192.168.56.0/24") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                supportingText = { Text("这些网段的设备将不会出现在设备列表中") }
            )
        }

        item { Spacer(Modifier.height(16.dp)) }
        item { HorizontalDivider() }
        item { Spacer(Modifier.height(16.dp)) }

        item {
            Text("文件类型过滤", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "勾选的文件类型将被禁止传输",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
        }

        items(
            items = COMMON_FILE_TYPES.entries.toList(),
            key = { it.key }
        ) { (category, extensions) ->
            var expanded by remember { mutableStateOf(false) }
            val allSelected = extensions.all { it in uiState.selectedFileTypes }
            val someSelected = extensions.any { it in uiState.selectedFileTypes }

            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (someSelected)
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.15f)
                    else MaterialTheme.colorScheme.surface
                )
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expanded = !expanded }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                category,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (someSelected) FontWeight.Bold else FontWeight.Normal
                            )
                            if (someSelected) {
                                Spacer(Modifier.width(8.dp))
                                val count = extensions.count { it in uiState.selectedFileTypes }
                                Text(
                                    "$count/${extensions.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Text(
                            if (expanded) "�? else "�?,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(
                        visible = expanded,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        Column(modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                extensions.forEach { ext ->
                                    FilterChip(
                                        selected = ext in uiState.selectedFileTypes,
                                        onClick = { viewModel.toggleFileType(ext) },
                                        label = { Text(ext, fontSize = 11.sp) },
                                        modifier = Modifier.height(28.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            TextButton(
                                onClick = { viewModel.toggleFileTypeGroup(extensions) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    if (allSelected) "取消全�? else "全�?${extensions.size} �?,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = uiState.customFileTypes,
                onValueChange = { viewModel.onCustomFileTypesChange(it) },
                label = { Text("自定义类�?) },
                placeholder = { Text(".abc, .xyz 用逗号分隔") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
        }

        item { Spacer(Modifier.height(24.dp)) }

        item {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { viewModel.saveSettings() }) { Text("保存设置") }
                if (uiState.saveStatus.isNotEmpty()) {
                    Text(uiState.saveStatus, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                }
            }
        }

        item { Spacer(Modifier.height(32.dp)) }

        item {
            Text("© 2024 Mark | Apache 2.0",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            Text(
                "本软件仅作为局域网点对点数据传输工具，不对传输内容的合法性、合规性进行任何主动审查�?,
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        }
    }
}

@Composable
private fun EncryptionLevelCard(
    title: String, desc: String,
    selected: Boolean, onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
        colors = CardDefaults.cardColors(
            containerColor = if (selected)
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
            else MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            RadioButton(selected = selected, onClick = null,
                modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Spacer(Modifier.height(2.dp))
                Text(desc, fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 17.sp)
            }
        }
    }
}
