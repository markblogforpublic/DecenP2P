/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.config

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class AppConfig(private val context: Context) {
    private object Keys {
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val UDP_PORT = intPreferencesKey("udp_port")
        val TCP_PORT = intPreferencesKey("tcp_port")
        val ENCRYPTION_LEVEL = intPreferencesKey("encryption_level")
        val SEARCH_TIMEOUT = intPreferencesKey("search_timeout")
        val SAVE_PATH = stringPreferencesKey("save_path")
        val NETWORK_BLACKLIST = stringPreferencesKey("network_blacklist")
        val FILE_TYPE_BLACKLIST = stringPreferencesKey("file_type_blacklist")
        val PAIRED_DEVICES = stringPreferencesKey("paired_devices")
        val PAIRING_ENABLED = booleanPreferencesKey("pairing_enabled")
        val PAIRING_CODE = stringPreferencesKey("pairing_code")
    }

    data class Settings(
        val deviceName: String = android.os.Build.MODEL,
        val deviceId: String = UUID.randomUUID().toString().take(8),
        val udpPort: Int = 47777,
        val tcpPort: Int = 48888,
        val encryptionLevel: Int = 1,
        val searchTimeout: Int = 30,
        val savePath: String = "",
        val networkBlacklist: List<String> = emptyList(),
        val fileTypeBlacklist: List<String> = emptyList(),
        val pairedDevices: Set<String> = emptySet(),
        val pairingEnabled: Boolean = false,
        val pairingCode: String = ""
    )

    private val defaultSettings = Settings()

    val settingsFlow: Flow<Settings> = context.dataStore.data.map { prefs ->
        Settings(
            deviceName = prefs[Keys.DEVICE_NAME] ?: defaultSettings.deviceName,
            deviceId = prefs[Keys.DEVICE_ID] ?: defaultSettings.deviceId,
            udpPort = prefs[Keys.UDP_PORT] ?: defaultSettings.udpPort,
            tcpPort = prefs[Keys.TCP_PORT] ?: defaultSettings.tcpPort,
            encryptionLevel = prefs[Keys.ENCRYPTION_LEVEL] ?: defaultSettings.encryptionLevel,
            searchTimeout = prefs[Keys.SEARCH_TIMEOUT] ?: defaultSettings.searchTimeout,
            savePath = prefs[Keys.SAVE_PATH] ?: defaultSettings.savePath,
            networkBlacklist = (prefs[Keys.NETWORK_BLACKLIST] ?: "").split(",").filter { it.isNotBlank() },
            fileTypeBlacklist = (prefs[Keys.FILE_TYPE_BLACKLIST] ?: "").split(",").filter { it.isNotBlank() },
            pairedDevices = (prefs[Keys.PAIRED_DEVICES] ?: "").split(",").filter { it.isNotBlank() }.toSet(),
            pairingEnabled = prefs[Keys.PAIRING_ENABLED] ?: defaultSettings.pairingEnabled,
            pairingCode = prefs[Keys.PAIRING_CODE] ?: defaultSettings.pairingCode
        )
    }

    suspend fun update(settings: Settings) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DEVICE_NAME] = settings.deviceName
            prefs[Keys.DEVICE_ID] = settings.deviceId
            prefs[Keys.UDP_PORT] = settings.udpPort
            prefs[Keys.TCP_PORT] = settings.tcpPort
            prefs[Keys.ENCRYPTION_LEVEL] = settings.encryptionLevel
            prefs[Keys.SEARCH_TIMEOUT] = settings.searchTimeout
            prefs[Keys.SAVE_PATH] = settings.savePath
            prefs[Keys.NETWORK_BLACKLIST] = settings.networkBlacklist.joinToString(",")
            prefs[Keys.FILE_TYPE_BLACKLIST] = settings.fileTypeBlacklist.joinToString(",")
            prefs[Keys.PAIRED_DEVICES] = settings.pairedDevices.joinToString(",")
            prefs[Keys.PAIRING_ENABLED] = settings.pairingEnabled
            prefs[Keys.PAIRING_CODE] = settings.pairingCode
        }
        android.util.Log.i("AppConfig", "Saved: pairing=${settings.pairingEnabled} code='${settings.pairingCode}'")
    }

    suspend fun addPairedDevice(deviceId: String) {
        context.dataStore.edit { prefs ->
            val current = (prefs[Keys.PAIRED_DEVICES] ?: "").split(",").filter { it.isNotBlank() }.toMutableSet()
            current.add(deviceId)
            prefs[Keys.PAIRED_DEVICES] = current.joinToString(",")
        }
    }

    suspend fun removePairedDevice(deviceId: String) {
        context.dataStore.edit { prefs ->
            val current = (prefs[Keys.PAIRED_DEVICES] ?: "").split(",").filter { it.isNotBlank() }.toMutableSet()
            current.remove(deviceId)
            prefs[Keys.PAIRED_DEVICES] = current.joinToString(",")
        }
    }
}
