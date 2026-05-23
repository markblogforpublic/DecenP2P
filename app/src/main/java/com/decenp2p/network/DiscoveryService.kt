/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.network

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.*
import java.net.*

data class PeerInfo(
    val deviceId: String,
    val deviceName: String,
    val ip: String,
    val udpPort: Int,
    val tcpPort: Int,
    val paired: Boolean = false,
    val lastSeen: Long = System.currentTimeMillis()
)

class DiscoveryService(private val context: Context) {
    companion object {
        private const val DISCOVERY_PORT = 47777
        private const val BROADCAST_INTERVAL = 3000L
        private const val PEER_TIMEOUT = 15000L
        private const val MAGIC = "DP2P"
    }

    private val _peers = MutableStateFlow<List<PeerInfo>>(emptyList())
    val peers: StateFlow<List<PeerInfo>> = _peers

    private var deviceName = "AndroidDevice"
    private var deviceId = ""
    private var udpPort = DISCOVERY_PORT
    private var tcpPort = 48888
    private val pairedDevices = mutableSetOf<String>()
    private val networkBlacklist = mutableListOf<String>()
    private var pairingEnabled = false
    private var pairingCode = ""

    private var socket: DatagramSocket? = null
    private var job: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    fun configure(name: String, id: String, udp: Int, tcp: Int, paired: Set<String>, blacklist: List<String>) {
        deviceName = name
        deviceId = id
        udpPort = udp
        tcpPort = tcp
        pairedDevices.clear()
        pairedDevices.addAll(paired)
        networkBlacklist.clear()
        networkBlacklist.addAll(blacklist)
    }

    fun configurePairing(enabled: Boolean, code: String) {
        pairingEnabled = enabled
        pairingCode = code
    }

    fun isPaired(deviceId: String): Boolean = deviceId in pairedDevices

    fun addPaired(deviceId: String) { pairedDevices.add(deviceId) }

    fun removePaired(deviceId: String) { pairedDevices.remove(deviceId) }

    fun start() {
        stop()
        job = scope.launch {
            try {
                socket = DatagramSocket(udpPort)
                socket?.broadcast = true
                socket?.soTimeout = 1000

                val listenJob = launch { listenLoop() }
                val broadcastJob = launch { broadcastLoop() }
                val cleanupJob = launch { cleanupLoop() }

                joinAll(listenJob, broadcastJob, cleanupJob)
            } catch (e: Exception) {
                if (e !is CancellationException) {
                    android.util.Log.e("Discovery", "Error", e)
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        socket?.close()
        socket = null
    }

    private suspend fun listenLoop() = withContext(Dispatchers.IO) {
        val buffer = ByteArray(4096)
        val packet = DatagramPacket(buffer, buffer.size)
        while (isActive) {
            try {
                socket?.receive(packet)
                val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                val parts = msg.split("|")
                if (parts.size < 2 || parts[0] != MAGIC) continue
                val senderIp = packet.address.hostAddress ?: continue
                if (isBlacklisted(senderIp)) continue

                when (parts[1]) {
                    "PAIR_REQ" -> {
                        if (parts.size >= 5 && pairingEnabled) {
                            val receivedCode = parts[4]
                            if (receivedCode == pairingCode) {
                                val requesterId = parts[2]
                                val requesterName = parts[3]
                                pairedDevices.add(requesterId)
                                sendPairingAck(senderIp, udpPort)
                                updatePeerPaired(requesterId, true)
                                android.util.Log.d("Discovery", "Pairing accepted: $requesterName")
                            }
                        }
                    }
                    "PAIR_ACK" -> {
                        if (parts.size >= 4) {
                            val ackerId = parts[2]
                            pairedDevices.add(ackerId)
                            updatePeerPaired(ackerId, true)
                        }
                    }
                    else -> {
                        val pktDeviceId = parts[1]
                        val pktDeviceName = parts[2]
                        val pktTcpPort = parts[3].toIntOrNull() ?: 48888
                        val pairedFlag = parts.getOrNull(4) == "1"
                        if (pktDeviceId != deviceId) {
                            val existing = _peers.value.toMutableList()
                            existing.removeAll { it.deviceId == pktDeviceId }
                            existing.add(
                                PeerInfo(
                                    deviceId = pktDeviceId,
                                    deviceName = pktDeviceName,
                                    ip = senderIp,
                                    udpPort = udpPort,
                                    tcpPort = pktTcpPort,
                                    paired = pairedFlag || isPaired(pktDeviceId),
                                    lastSeen = System.currentTimeMillis()
                                )
                            )
                            _peers.value = existing.sortedByDescending { it.lastSeen }
                        }
                    }
                }
            } catch (e: SocketTimeoutException) { /* continue */ }
              catch (e: Exception) { if (isActive) android.util.Log.e("Discovery", "Listen error", e) }
        }
    }

    private fun updatePeerPaired(deviceId: String, paired: Boolean) {
        val updated = _peers.value.map {
            if (it.deviceId == deviceId) it.copy(paired = paired) else it
        }
        _peers.value = updated
    }

    private suspend fun broadcastLoop() = withContext(Dispatchers.IO) {
        while (isActive) {
            try {
                val msg = "$MAGIC|$deviceId|$deviceName|$tcpPort|0"
                val data = msg.toByteArray(Charsets.UTF_8)
                val broadcastAddr = getBroadcastAddress()
                val packet = DatagramPacket(data, data.size, broadcastAddr, udpPort)
                socket?.send(packet)
            } catch (e: Exception) {
                if (isActive) android.util.Log.e("Discovery", "Broadcast error", e)
            }
            delay(BROADCAST_INTERVAL)
        }
    }

    private suspend fun cleanupLoop() = withContext(Dispatchers.IO) {
        while (isActive) {
            delay(5000)
            val now = System.currentTimeMillis()
            val updated = _peers.value.filter { now - it.lastSeen < PEER_TIMEOUT }
            if (updated.size != _peers.value.size) {
                _peers.value = updated
            }
        }
    }

    suspend fun sendPairingRequest(targetIp: String, targetPort: Int, code: String) {
        withContext(Dispatchers.IO) {
            try {
                val msg = "$MAGIC|PAIR_REQ|$deviceId|$deviceName|$code"
                val data = msg.toByteArray(Charsets.UTF_8)
                val addr = InetAddress.getByName(targetIp)
                socket?.send(DatagramPacket(data, data.size, addr, targetPort))
            } catch (e: Exception) {
                android.util.Log.e("Discovery", "Pairing request error", e)
            }
        }
    }

    suspend fun sendPairingAck(targetIp: String, targetPort: Int) {
        withContext(Dispatchers.IO) {
            try {
                val msg = "$MAGIC|PAIR_ACK|$deviceId|$deviceName"
                val data = msg.toByteArray(Charsets.UTF_8)
                val addr = InetAddress.getByName(targetIp)
                socket?.send(DatagramPacket(data, data.size, addr, targetPort))
            } catch (e: Exception) {
                android.util.Log.e("Discovery", "Pairing ack error", e)
            }
        }
    }

    fun getPairedDevices(): Set<String> = pairedDevices.toSet()

    private fun isBlacklisted(ip: String): Boolean {
        return networkBlacklist.any { prefix ->
            try {
                ip.startsWith(prefix.replace("/24", "").replace("/16", "").trim())
            } catch (_: Exception) { false }
        }
    }

    private fun getBroadcastAddress(): InetAddress {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val dhcp = wifi?.dhcpInfo
        if (dhcp != null) {
            val broadcast = (dhcp.ipAddress and dhcp.netmask) or (dhcp.netmask.inv())
            val addrBytes = byteArrayOf(
                (broadcast shr 0).toByte(),
                (broadcast shr 8).toByte(),
                (broadcast shr 16).toByte(),
                (broadcast shr 24).toByte()
            )
            return InetAddress.getByAddress(addrBytes)
        }
        return InetAddress.getByName("255.255.255.255")
    }
}
