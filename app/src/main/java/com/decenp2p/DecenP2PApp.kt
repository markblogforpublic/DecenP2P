/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p

import android.app.Application
import android.content.Intent
import com.decenp2p.config.AppConfig
import com.decenp2p.network.TransferServer
import com.decenp2p.util.Logger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class DecenP2PApp : Application() {
    lateinit var logger: Logger
        private set
    lateinit var appConfig: AppConfig
        private set

    override fun onCreate() {
        super.onCreate()
        appConfig = AppConfig(this)
        logger = Logger()
        logger.log("APP", "START", "DecenP2P-LAN V2.0 started")
        startTransferServer()
    }

    private fun startTransferServer() {
        val settings = runBlocking { appConfig.settingsFlow.first() }
        val intent = Intent(this, TransferServer::class.java).apply {
            putExtra("port", settings.tcpPort)
            putExtra("device_id", settings.deviceId)
            putExtra("device_name", settings.deviceName)
            putExtra("save_path", settings.savePath)
            putExtra("encryption_level", settings.encryptionLevel)
            putExtra("pairing_enabled", settings.pairingEnabled)
            putExtra("pairing_code", settings.pairingCode)
            putExtra("file_type_blacklist", settings.fileTypeBlacklist.joinToString(","))
        }
        startForegroundService(intent)
    }
}
