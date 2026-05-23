/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.ui.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.res.stringResource
import com.decenp2p.R
import com.decenp2p.ui.send.SendScreen
import com.decenp2p.ui.recv.RecvScreen
import com.decenp2p.ui.settings.SettingsScreen
import com.decenp2p.ui.send.SendViewModel
import com.decenp2p.ui.recv.RecvViewModel
import com.decenp2p.ui.settings.SettingsViewModel

enum class Tab(val labelRes: Int, val selectedIcon: ImageVector, val unselectedIcon: ImageVector) {
    SEND(R.string.tab_send, Icons.Filled.Upload, Icons.Outlined.Upload),
    RECV(R.string.tab_receive, Icons.Filled.Download, Icons.Outlined.Download),
    SETTINGS(R.string.tab_settings, Icons.Filled.Settings, Icons.Outlined.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavigation(
    sendViewModel: SendViewModel,
    recvViewModel: RecvViewModel,
    settingsViewModel: SettingsViewModel
) {
    var selectedTab by remember { mutableStateOf(Tab.SEND) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = {
                            Icon(
                                imageVector = if (selectedTab == tab) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = stringResource(tab.labelRes)
                            )
                        },
                        label = { Text(stringResource(tab.labelRes)) }
                    )
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            AnimatedContent(
                targetState = selectedTab,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    fadeIn(animationSpec = tween(150)) togetherWith
                        fadeOut(animationSpec = tween(150))
                },
                label = "TabContent"
            ) { tab ->
                when (tab) {
                    Tab.SEND -> SendScreen(viewModel = sendViewModel)
                    Tab.RECV -> RecvScreen(viewModel = recvViewModel)
                    Tab.SETTINGS -> SettingsScreen(viewModel = settingsViewModel)
                }
            }
        }
    }
}
