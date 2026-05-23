/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.network

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Base64
import androidx.core.app.NotificationCompat
import com.decenp2p.DecenP2PApp
import com.decenp2p.config.AppConfig
import com.decenp2p.crypto.CryptoEngine
import com.decenp2p.storage.StorageManager
import com.decenp2p.util.Logger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.*
import java.net.*

class TransferServer : Service() {
    companion object {
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "transfer_service"
        private const val MAGIC = "DP2P"
        const val MSG_HANDSHAKE = 1
        const val MSG_FILE_META = 2
        const val MSG_CHUNK_DATA = 3
        const val MSG_CHUNK_ACK = 4
        const val MSG_COMPLETE = 5
        const val MSG_ERROR = 6
        const val MSG_DH_PUBKEY = 7
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var serverSocket: ServerSocket? = null
    private var job: Job? = null

    private lateinit var storage: StorageManager
    private lateinit var logger: Logger
    private var deviceId = ""
    private var deviceName = ""
    private var savePath = ""
    private var encryptionLevel = 1
    private var pairingEnabled = false
    private var pairingCode = ""
    private var fileTypeBlacklist: List<String> = emptyList()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        storage = StorageManager(this)
        logger = Logger()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("DecenP2P")
            .setContentText("Transfer service running")
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val port = intent?.getIntExtra("port", 48888) ?: 48888
        deviceId = intent?.getStringExtra("device_id") ?: ""
        deviceName = intent?.getStringExtra("device_name") ?: ""
        savePath = intent?.getStringExtra("save_path") ?: ""
        encryptionLevel = intent?.getIntExtra("encryption_level", 1) ?: 1
        pairingEnabled = intent?.getBooleanExtra("pairing_enabled", false) ?: false
        pairingCode = intent?.getStringExtra("pairing_code") ?: ""
        val blacklistStr = intent?.getStringExtra("file_type_blacklist") ?: ""
        fileTypeBlacklist = blacklistStr.split(",").map { it.trim() }.filter { it.isNotBlank() }

        if (savePath.isNotEmpty()) {
            storage.setSavePath(savePath)
        }

        job = scope.launch {
            try {
                val crypto = CryptoEngine(encryptionLevel)
                serverSocket = if (encryptionLevel >= 4) {
                    val sslCtx = crypto.createSelfSignedSSLContext()
                    sslCtx?.serverSocketFactory?.createServerSocket(port)
                        ?: ServerSocket(port)
                } else {
                    ServerSocket(port)
                }
                logger.log("SERVER", "START", "TCP server started on port $port (L$encryptionLevel)")
                while (isActive) {
                    try {
                        val client = serverSocket?.accept() ?: continue
                        launch { handleClient(client) }
                    } catch (e: Exception) {
                        if (isActive) logger.log("SERVER", "ACCEPT_ERROR", "${e.message}")
                    }
                }
            } catch (e: Exception) {
                logger.log("SERVER", "FATAL", "${e.message}")
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        job?.cancel()
        serverSocket?.close()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun handleClient(client: Socket) {
        val peerAddr = client.inetAddress.hostAddress ?: "unknown"
        logger.log("TRANSFER", "TCP_CONNECT", "from $peerAddr")
        val crypto = CryptoEngine(1)
        var currentRecv: MutableMap<String, Any?>? = null

        try {
            val input = DataInputStream(client.getInputStream())
            val output = DataOutputStream(client.getOutputStream())

            while (true) {
                val magic = ByteArray(4)
                input.readFully(magic)
                if (String(magic) != MAGIC) break
                val msgType = input.readUnsignedByte()
                val payloadLen = input.readInt()
                val payloadJson = ByteArray(payloadLen)
                input.readFully(payloadJson)
                val payload = String(payloadJson, Charsets.UTF_8)

                when (msgType) {
                    MSG_HANDSHAKE -> {
                        val accept = handleHandshake(output, payload, crypto, peerAddr, input)
                        if (!accept) break
                    }
                    MSG_DH_PUBKEY -> handleDhPubkey(payload, crypto)
                    MSG_FILE_META -> {
                        try {
                            currentRecv = handleFileMeta(output, payload)
                        } catch (e: Exception) {
                            val msg = "${e.javaClass.simpleName}: ${e.message}"
                            android.util.Log.e("TransferServer", "FILE_META error: $msg", e)
                            logger.log("TRANSFER", "FILEMETA_ERROR", msg)
                            TransferState.onTaskError("", msg)
                            try { sendMessage(output, MSG_ERROR, toJson(mapOf(
                                "file_id" to "", "message" to "server_error: $msg"
                            ))) } catch (_: Exception) {}
                            break
                        }
                        if (currentRecv["file"] == null) break
                    }
                    MSG_CHUNK_DATA -> handleChunkData(output, payload, crypto, currentRecv)
                    MSG_COMPLETE -> {
                        sendMessage(output, MSG_COMPLETE, toJson(mapOf(
                            "file_id" to (currentRecv?.get("file_id") ?: ""),
                            "status" to "completed"
                        )))
                        handleComplete(payload, currentRecv)
                        currentRecv = null
                    }
                }
            }
        } catch (e: EOFException) {
            logger.log("TRANSFER", "DISCONNECT", "$peerAddr")
        } catch (e: Exception) {
            android.util.Log.e("TransferServer", "Client error", e)
            logger.log("TRANSFER", "CLIENT_ERROR", "${e.message}")
        } finally {
            try {
                (currentRecv?.get("file") as? RandomAccessFile)?.close()
            } catch (_: Exception) {}
            try { client.close() } catch (_: Exception) {}
        }
    }

    private suspend fun handleHandshake(output: DataOutputStream, payloadJson: String,
                                         crypto: CryptoEngine, peerIp: String,
                                         input: DataInputStream): Boolean {
        val map = parseJsonMap(payloadJson)
        val encLevel = (map["encryption_level"] as? Double)?.toInt() ?: 1
        val senderDeviceId = map["device_id"] as? String ?: ""
        val senderDeviceName = map["device_name"] as? String ?: "?"
        crypto.level = encLevel

        // 配对�?�?�?Application �?AppConfig �?确保同一 DataStore 实例)
        val appConfig = (applicationContext as DecenP2PApp).appConfig
        val settings = appConfig.settingsFlow.first()
        android.util.Log.i("TransferServer", "Pairing from App: enabled=${settings.pairingEnabled} code='${settings.pairingCode}'")
        if (settings.pairingEnabled) {
            if (settings.pairingCode.isEmpty()) {
                // 配对已启用但未设置密�?�?拒绝
                sendMessage(output, MSG_HANDSHAKE, toJson(mapOf(
                    "status" to "pairing_required",
                    "device_id" to deviceId, "device_name" to deviceName
                )))
                return false
            }
            // 生成随机挑战�?32字节)用于配对验证
            val challenge = ByteArray(32).apply { java.security.SecureRandom().nextBytes(this) }
            val challengeB64 = Base64.encodeToString(challenge, Base64.NO_WRAP)

            sendMessage(output, MSG_HANDSHAKE, toJson(mapOf(
                "status" to "verify_pairing",
                "device_id" to deviceId,
                "device_name" to deviceName,
                "dh_public_key" to challengeB64  // 复用这个字段传挑战码
            )))

            // 读取客户端响�? sha256(passwd + challenge)
            val clientMsg = readRawMessage(input) ?: return false
            if (clientMsg.first != MSG_DH_PUBKEY) return false
            val clientHash = clientMsg.second["pairing_code"] as? String ?: return false

            val expectedHash = java.security.MessageDigest.getInstance("SHA-256")
                .digest((settings.pairingCode + challengeB64).toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

            if (clientHash != expectedHash) {
                android.util.Log.w("TransferServer", "Pairing mismatch")
                sendMessage(output, MSG_HANDSHAKE, toJson(mapOf(
                    "status" to "pairing_failed",
                    "device_id" to deviceId, "device_name" to deviceName
                )))
                return false
            }
        } else if (!settings.pairingEnabled) {
            // 无配对码 �?弹确认弹�?            val request = PendingRequest(
                senderDeviceId = senderDeviceId,
                senderDeviceName = senderDeviceName,
                senderIp = peerIp
            )
            val accepted = TransferState.awaitAccept(request)
            if (!accepted) {
                sendMessage(output, MSG_HANDSHAKE, toJson(mapOf(
                    "status" to "rejected",
                    "device_id" to deviceId, "device_name" to deviceName
                )))
                return false
            }
        }

        val dhPub = if (encLevel >= 3) {
            if (crypto.getPublicKeyBytes() == null) crypto.generateDHKeypair()
            crypto.getPublicKeyBytes()?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
        } else null

        sendMessage(output, MSG_HANDSHAKE, toJson(mapOf(
            "status" to "ok",
            "device_id" to deviceId,
            "device_name" to deviceName,
            "paired" to true,
            "dh_public_key" to dhPub
        )))
        return true
    }

    private fun handleDhPubkey(payloadJson: String, crypto: CryptoEngine) {
        val map = parseJsonMap(payloadJson)
        val pubKeyB64 = map["dh_public_key"] as? String ?: return
        crypto.setPeerPublicKey(Base64.decode(pubKeyB64, Base64.NO_WRAP))
    }

    private fun handleFileMeta(output: DataOutputStream, payloadJson: String): MutableMap<String, Any?> {
        val map = parseJsonMap(payloadJson)
        val fileId = map["file_id"] as? String ?: ""
        val fileName = map["file_name"] as? String ?: "unknown"
        val fileSize = (map["file_size"] as? Double)?.toLong() ?: 0L
        val totalChunks = (map["total_chunks"] as? Double)?.toInt() ?: 0
        val chunkSize = (map["chunk_size"] as? Double)?.toInt()
            ?: StorageManager.chunkSizeForFile(fileSize)

        // 文件类型过滤
        val ext = "." + (fileName.substringAfterLast('.', "").lowercase())
        if (fileTypeBlacklist.isNotEmpty() && ext in fileTypeBlacklist) {
            sendMessage(output, MSG_ERROR, toJson(mapOf(
                "file_id" to fileId, "message" to "blocked: $ext is in blacklist"
            )))
            logger.log("FILTER", "BLOCKED", "$fileName (type $ext is blacklisted)")
            return mutableMapOf("file_id" to fileId) // dummy map to signal rejection
        }

        val saveFilePath = storage.prepareReceive(fileName, fileSize)
        val bitmap = storage.loadBitmap(fileId) ?: ByteArray((totalChunks + 7) / 8)

        val file = RandomAccessFile(File(saveFilePath), "rw")
        val recv = mutableMapOf<String, Any?>(
            "file_id" to fileId,
            "file_name" to fileName,
            "file_size" to fileSize,
            "save_path" to saveFilePath,
            "total_chunks" to totalChunks,
            "chunk_size" to chunkSize,
            "bitmap" to bitmap,
            "file" to file
        )

        sendMessage(output, MSG_FILE_META, toJson(mapOf(
            "status" to "ready",
            "file_id" to fileId,
            "bitmap" to bitmap.joinToString("") { "%02x".format(it) }
        )))

        TransferState.onTaskAdded(IncomingTask(
            fileId = fileId, fileName = fileName, fileSize = fileSize,
            totalChunks = totalChunks, status = "receiving"
        ))

        return recv
    }

    private fun handleChunkData(output: DataOutputStream, payloadJson: String,
                                crypto: CryptoEngine, currentRecv: MutableMap<String, Any?>?) {
        val map = parseJsonMap(payloadJson)
        val fileId = map["file_id"] as? String ?: ""
        val chunkIndex = (map["chunk_index"] as? Double)?.toInt() ?: 0
        val dataHex = map["data"] as? String ?: ""
        var chunkData = hexStringToByteArray(dataHex)

        if (crypto.level >= 3) {
            chunkData = crypto.decryptChunk(chunkData)
        }

        if (crypto.level >= 2) {
            val receivedHash = map["hash"] as? String ?: ""
            if (receivedHash.isNotEmpty()) {
                val calcHash = java.security.MessageDigest
                    .getInstance("SHA-256")
                    .digest(chunkData)
                    .joinToString("") { "%02x".format(it) }
                if (calcHash != receivedHash) {
                    sendMessage(output, MSG_ERROR, toJson(mapOf(
                        "file_id" to fileId,
                        "message" to "hash_mismatch"
                    )))
                    return
                }
            }
        }

        val recv = currentRecv
        if (recv != null && recv["file_id"] == fileId) {
            val file = recv["file"] as? RandomAccessFile
            val bitmap = recv["bitmap"] as? ByteArray
            val chunkSize = (recv["chunk_size"] as? Int) ?: StorageManager.chunkSizeForFile(
                (recv["file_size"] as? Long) ?: 0L
            )
            val offset = chunkIndex.toLong() * chunkSize
            file?.seek(offset)
            file?.write(chunkData)

            bitmap?.let {
                val byteIdx = chunkIndex / 8
                val bitIdx = chunkIndex % 8
                if (byteIdx < it.size) {
                    it[byteIdx] = (it[byteIdx].toInt() or (1 shl bitIdx)).toByte()
                }
            }
            TransferState.onChunkReceived(fileId)
        }

        sendMessage(output, MSG_CHUNK_ACK, toJson(mapOf(
            "file_id" to fileId,
            "chunk_index" to chunkIndex,
            "status" to "ok"
        )))
    }

    private fun handleComplete(payloadJson: String, currentRecv: MutableMap<String, Any?>?) {
        val map = parseJsonMap(payloadJson)
        val fileId = map["file_id"] as? String ?: ""
        if (currentRecv?.get("file_id") == fileId) {
            val fileName = currentRecv["file_name"] as? String ?: ""
            val fileSize = (currentRecv["file_size"] as? Long) ?: 0L
            val savePath = currentRecv["save_path"] as? String ?: ""
            (currentRecv["file"] as? RandomAccessFile)?.close()
            storage.deleteBitmap(fileId)
            TransferState.onTaskComplete(fileId, fileName, savePath, fileSize)
            logger.log("TRANSFER", "COMPLETE", fileName)
        }
    }

    private fun sendMessage(output: DataOutputStream, msgType: Int, payloadJson: String) {
        val data = payloadJson.toByteArray(Charsets.UTF_8)
        output.write(MAGIC.toByteArray())
        output.writeByte(msgType)
        output.writeInt(data.size)
        output.write(data)
        output.flush()
    }

    private fun readRawMessage(input: DataInputStream): Pair<Int, Map<String, Any>>? {
        return try {
            val magic = ByteArray(4)
            input.readFully(magic)
            if (String(magic) != MAGIC) return null
            val msgType = input.readUnsignedByte()
            val payloadLen = input.readInt()
            val payloadJson = ByteArray(payloadLen)
            input.readFully(payloadJson)
            val payload = String(payloadJson, Charsets.UTF_8)
            msgType to parseJsonMap(payload)
        } catch (_: Exception) { null }
    }

    private fun hexStringToByteArray(s: String): ByteArray {
        val len = s.length / 2
        val data = ByteArray(len)
        for (i in 0 until len) {
            val hi = Character.digit(s[i * 2], 16)
            val lo = Character.digit(s[i * 2 + 1], 16)
            data[i] = ((hi shl 4) + lo).toByte()
        }
        return data
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseJsonMap(json: String): Map<String, Any> {
        return try {
            com.google.gson.Gson().fromJson(json, Map::class.java) as Map<String, Any>
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun toJson(map: Map<String, Any?>): String {
        val filtered = mutableMapOf<String, Any>()
        map.forEach { (k, v) -> if (v != null) filtered[k] = v }
        return com.google.gson.Gson().toJson(filtered)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Transfer Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }
}