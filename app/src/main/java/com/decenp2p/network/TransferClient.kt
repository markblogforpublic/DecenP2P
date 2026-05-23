/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.network

import com.decenp2p.crypto.CryptoEngine
import com.decenp2p.storage.StorageManager
import com.decenp2p.util.Logger
import android.util.Base64
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.*
import java.net.*

data class TransferTask(
    val fileId: String,
    val fileName: String,
    val fileSize: Long,
    val totalChunks: Int,
    val progress: Float = 0f,
    val status: String = "pending",
    val errorMsg: String = ""
)

class TransferClient(
    private val storage: StorageManager,
    private var crypto: CryptoEngine,
    private val logger: Logger
) {
    companion object {
        private const val MAGIC = "DP2P"
        private const val MSG_HANDSHAKE = 1
        private const val MSG_FILE_META = 2
        private const val MSG_CHUNK_DATA = 3
        private const val MSG_CHUNK_ACK = 4
        private const val MSG_COMPLETE = 5
        private const val MSG_ERROR = 6
        private const val MSG_DH_PUBKEY = 7
    }

    private val _tasks = MutableStateFlow<List<TransferTask>>(emptyList())
    val tasks: StateFlow<List<TransferTask>> = _tasks

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    fun updateCrypto(engine: CryptoEngine) {
        crypto = engine
    }

    suspend fun sendFiles(
        filePaths: List<String>, peerIp: String, peerTcpPort: Int,
        deviceId: String, deviceName: String, pairingCode: String = ""
    ): Int = withContext(Dispatchers.IO) {
        var sentCount = 0
        var socket: Socket? = null
        var input: DataInputStream? = null
        var output: DataOutputStream? = null
        val gson = com.google.gson.Gson()

        try {
            socket = if (crypto.level >= 4) {
                val sslFactory = crypto.createSelfSignedSSLContext()?.socketFactory
                sslFactory?.createSocket(peerIp, peerTcpPort) ?: Socket(peerIp, peerTcpPort)
            } else {
                Socket(peerIp, peerTcpPort)
            }
            input = DataInputStream(socket.getInputStream())
            output = DataOutputStream(socket.getOutputStream())

            // 握手一�?            sendMessage(output, MSG_HANDSHAKE, gson.toJson(mapOf(
                "device_id" to deviceId,
                "device_name" to deviceName,
                "encryption_level" to crypto.level
            )))
            var handshakeResp = parseJson(readMessage(input))

            val hsStatus = handshakeResp["status"] as? String ?: ""
            if (hsStatus == "verify_pairing") {
                val challenge = handshakeResp["dh_public_key"] as? String ?: ""
                if (challenge.isEmpty() || pairingCode.isEmpty()) {
                    addErrorTask("配对码错�? 密码为空")
                    return@withContext 0
                }
                val hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest((pairingCode + challenge).toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
                sendMessage(output, MSG_DH_PUBKEY, gson.toJson(mapOf("pairing_code" to hash)))
                handshakeResp = parseJson(readMessage(input))
                val finalStatus = handshakeResp["status"] as? String ?: ""
                if (finalStatus != "ok") {
                    addErrorTask("配对码错�?)
                    return@withContext 0
                }
            } else if (hsStatus == "pairing_failed" || hsStatus == "pairing_required") {
                addErrorTask("配对码错�?)
                return@withContext 0
            }

            if (crypto.level >= 3) {
                val serverDhPub = handshakeResp["dh_public_key"] as? String
                if (serverDhPub != null) {
                    crypto.generateDHKeypair()
                    crypto.setPeerPublicKey(Base64.decode(serverDhPub, Base64.NO_WRAP))
                    val myPubBytes = crypto.getPublicKeyBytes()
                    if (myPubBytes != null) {
                        sendMessage(output, MSG_DH_PUBKEY, gson.toJson(mapOf(
                            "dh_public_key" to Base64.encodeToString(myPubBytes, Base64.NO_WRAP)
                        )))
                    }
                }
            }

            // 逐个发送文�?            for (filePath in filePaths) {
                val file = File(filePath)
                if (!file.exists()) continue
                if (sendOneFileOverStream(file, input, output, gson, deviceName)) {
                    sentCount++
                }
            }
        } catch (e: Exception) {
            logger.log("TRANSFER", "BATCH_ERROR", "${e.message}")
            _tasks.value = _tasks.value.map {
                it.copy(status = "error", errorMsg = "${e.javaClass.simpleName}: ${e.message}")
            }
        } finally {
            try { socket?.close() } catch (_: Exception) {}
        }
        sentCount
    }

    private fun sendOneFileOverStream(
        file: File, input: DataInputStream, output: DataOutputStream,
        gson: com.google.gson.Gson, deviceName: String
    ): Boolean {
        val fileName = file.name
        val fileSize = file.length()
        val chunkSize = StorageManager.chunkSizeForFile(fileSize)
        val totalChunks = ((fileSize + chunkSize - 1) / chunkSize).toInt()
        val fileId = java.security.MessageDigest.getInstance("MD5")
            .digest("$fileName$fileSize${System.currentTimeMillis()}".toByteArray())
            .joinToString("") { "%02x".format(it) }

        val task = TransferTask(fileId, fileName, fileSize, totalChunks)
        _tasks.value = _tasks.value + task

        try {
            sendMessage(output, MSG_FILE_META, gson.toJson(mapOf(
                "file_id" to fileId, "file_name" to fileName,
                "file_size" to fileSize, "total_chunks" to totalChunks,
                "chunk_size" to chunkSize, "peer_name" to deviceName
            )))
            val metaResp = parseJson(readMessage(input))

            val bitmap = (metaResp["bitmap"] as? String)?.let { hex ->
                val len = hex.length / 2
                ByteArray(len) { i ->
                    ((Character.digit(hex[i * 2], 16) shl 4) +
                     Character.digit(hex[i * 2 + 1], 16)).toByte()
                }
            }

            val raf = RandomAccessFile(file, "r")
            val buf = ByteArray(chunkSize)
            for (idx in 0 until totalChunks) {
                val isDone = bitmap?.let {
                    val byteIdx = idx / 8; val bitIdx = idx % 8
                    byteIdx < it.size && (it[byteIdx].toInt() and (1 shl bitIdx)) != 0
                } ?: false
                if (isDone) continue
                val offset = idx.toLong() * chunkSize
                val toRead = minOf(chunkSize.toLong(), fileSize - offset).toInt()
                raf.seek(offset)
                raf.readFully(buf, 0, toRead)
                var chunkData = buf.copyOf(toRead)
                val chunkHash = if (crypto.level >= 2) {
                    java.security.MessageDigest.getInstance("SHA-256")
                        .digest(chunkData).joinToString("") { "%02x".format(it) }
                } else ""
                if (crypto.level >= 3) chunkData = crypto.encryptChunk(chunkData)
                sendMessage(output, MSG_CHUNK_DATA, gson.toJson(mapOf(
                    "file_id" to fileId, "chunk_index" to idx,
                    "data" to chunkData.joinToString("") { "%02x".format(it) },
                    "hash" to chunkHash
                )))
                readMessage(input)
                val progress = (idx + 1).toFloat() / totalChunks
                _tasks.value = _tasks.value.map {
                    if (it.fileId == fileId) it.copy(progress = progress, status = "transferring") else it
                }
            }
            raf.close()
            sendMessage(output, MSG_COMPLETE, gson.toJson(mapOf("file_id" to fileId)))
            readMessage(input)
            _tasks.value = _tasks.value.map {
                if (it.fileId == fileId) it.copy(progress = 1f, status = "completed") else it
            }
            logger.log("TRANSFER", "SEND_COMPLETE", "$fileName")
            return true
        } catch (e: Exception) {
            logger.log("TRANSFER", "SEND_ERROR", "${e.message}")
            _tasks.value = _tasks.value.map {
                if (it.fileId == fileId) it.copy(status = "error", errorMsg = "${e.javaClass.simpleName}: ${e.message}") else it
            }
            return false
        }
    }

    suspend fun sendFile(
        filePath: String, peerIp: String, peerTcpPort: Int,
        deviceId: String, deviceName: String, pairingCode: String = ""
    ): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val file = File(filePath)
                if (!file.exists()) return@withContext false

                val fileName = file.name
                val fileSize = file.length()
                val chunkSize = StorageManager.chunkSizeForFile(fileSize)
                val totalChunks = ((fileSize + chunkSize - 1) / chunkSize).toInt()
                val fileId = java.security.MessageDigest.getInstance("MD5")
                    .digest("$fileName$fileSize${System.currentTimeMillis()}".toByteArray())
                    .joinToString("") { "%02x".format(it) }

                val task = TransferTask(fileId, fileName, fileSize, totalChunks)
                _tasks.value = _tasks.value + task

                val socket = if (crypto.level >= 4) {
                    val sslFactory = crypto.createSelfSignedSSLContext()?.socketFactory
                    sslFactory?.createSocket(peerIp, peerTcpPort) ?: Socket(peerIp, peerTcpPort)
                } else {
                    Socket(peerIp, peerTcpPort)
                }
                val input = DataInputStream(socket.getInputStream())
                val output = DataOutputStream(socket.getOutputStream())

                val gson = com.google.gson.Gson()

                val handshakePayload = mapOf(
                    "device_id" to deviceId,
                    "device_name" to deviceName,
                    "encryption_level" to crypto.level
                )
                sendMessage(output, MSG_HANDSHAKE, gson.toJson(handshakePayload))
                val handshakeResp = parseJson(readMessage(input))

                // 配对码挑�?响应验证
                var actualResp = handshakeResp
                val hsStatus = handshakeResp["status"] as? String ?: ""
                if (hsStatus == "verify_pairing") {
                    val challenge = handshakeResp["dh_public_key"] as? String ?: ""
                    if (challenge.isEmpty() || pairingCode.isEmpty()) {
                        updateTaskStatus(fileId, "配对码错�? 密码为空", "error_pairing")
                        return@withContext false
                    }
                    val hash = java.security.MessageDigest.getInstance("SHA-256")
                        .digest((pairingCode + challenge).toByteArray(Charsets.UTF_8))
                        .joinToString("") { "%02x".format(it) }
                    sendMessage(output, MSG_DH_PUBKEY, gson.toJson(mapOf(
                        "pairing_code" to hash
                    )))
                    actualResp = parseJson(readMessage(input))
                    val finalStatus = actualResp["status"] as? String ?: ""
                    if (finalStatus != "ok") {
                        updateTaskStatus(fileId, "配对码错�?, "error_pairing")
                        return@withContext false
                    }
                } else if (hsStatus == "pairing_failed" || hsStatus == "pairing_required") {
                    updateTaskStatus(fileId, "配对码错�?, "error_pairing")
                    return@withContext false
                }

                if (crypto.level >= 3) {
                    val serverDhPub = actualResp["dh_public_key"] as? String
                    if (serverDhPub != null) {
                        crypto.generateDHKeypair()
                        crypto.setPeerPublicKey(Base64.decode(serverDhPub, Base64.NO_WRAP))
                        val myPubBytes = crypto.getPublicKeyBytes()
                        if (myPubBytes != null) {
                            sendMessage(output, MSG_DH_PUBKEY, gson.toJson(mapOf(
                                "dh_public_key" to Base64.encodeToString(myPubBytes, Base64.NO_WRAP)
                            )))
                        }
                    }
                }

                sendMessage(output, MSG_FILE_META, gson.toJson(mapOf(
                    "file_id" to fileId,
                    "file_name" to fileName,
                    "file_size" to fileSize,
                    "total_chunks" to totalChunks,
                    "chunk_size" to chunkSize,
                    "peer_name" to deviceName
                )))
                val metaResp = parseJson(readMessage(input))

                val bitmap = (metaResp["bitmap"] as? String)?.let { hex ->
                    val len = hex.length / 2
                    ByteArray(len) { i ->
                        ((Character.digit(hex[i * 2], 16) shl 4) +
                         Character.digit(hex[i * 2 + 1], 16)).toByte()
                    }
                }

                val raf = RandomAccessFile(file, "r")
                val buf = ByteArray(chunkSize)

                for (idx in 0 until totalChunks) {
                    val isDone = bitmap?.let {
                        val byteIdx = idx / 8
                        val bitIdx = idx % 8
                        byteIdx < it.size && (it[byteIdx].toInt() and (1 shl bitIdx)) != 0
                    } ?: false

                    if (isDone) continue

                    val offset = idx.toLong() * chunkSize
                    val toRead = minOf(chunkSize.toLong(), fileSize - offset).toInt()
                    raf.seek(offset)
                    raf.readFully(buf, 0, toRead)

                    var chunkData = buf.copyOf(toRead)
                    val chunkHash = if (crypto.level >= 2) {
                        java.security.MessageDigest.getInstance("SHA-256")
                            .digest(chunkData)
                            .joinToString("") { "%02x".format(it) }
                    } else ""

                    if (crypto.level >= 3) {
                        chunkData = crypto.encryptChunk(chunkData)
                    }

                    sendMessage(output, MSG_CHUNK_DATA, gson.toJson(mapOf(
                        "file_id" to fileId,
                        "chunk_index" to idx,
                        "data" to chunkData.joinToString("") { "%02x".format(it) },
                        "hash" to chunkHash
                    )))
                    readMessage(input)

                    val progress = (idx + 1).toFloat() / totalChunks
                    _tasks.value = _tasks.value.map {
                        if (it.fileId == fileId) it.copy(progress = progress, status = "transferring")
                        else it
                    }
                }

                raf.close()
                sendMessage(output, MSG_COMPLETE, gson.toJson(mapOf("file_id" to fileId)))
                socket.close()

                _tasks.value = _tasks.value.map {
                    if (it.fileId == fileId) it.copy(progress = 1f, status = "completed")
                    else it
                }
                logger.log("TRANSFER", "SEND_COMPLETE", "$fileName -> $peerIp")
                true
            } catch (e: Exception) {
                logger.log("TRANSFER", "SEND_ERROR", "${e.message}")
                _tasks.value = _tasks.value.map {
                    it.copy(status = "error", errorMsg = "${e.javaClass.simpleName}: ${e.message}")
                }
                false
            }
        }
    }

    fun cancelTask(fileId: String) {
        _tasks.value = _tasks.value.filter { it.fileId != fileId }
    }

    private fun updateTaskStatus(fileId: String, error: String, status: String) {
        _tasks.value = _tasks.value.map {
            if (it.fileId == fileId) it.copy(status = status, errorMsg = error) else it
        }
    }

    private fun addErrorTask(msg: String) {
        val tid = "err_${System.currentTimeMillis()}"
        _tasks.value = _tasks.value + TransferTask(
            fileId = tid, fileName = "传输失败", fileSize = 0, totalChunks = 0,
            status = "error_pairing", errorMsg = msg
        )
    }

    private fun sendMessage(output: DataOutputStream, msgType: Int, payloadJson: String) {
        val data = payloadJson.toByteArray(Charsets.UTF_8)
        output.write(MAGIC.toByteArray())
        output.writeByte(msgType)
        output.writeInt(data.size)
        output.write(data)
        output.flush()
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseJson(json: String): Map<String, Any> {
        return try {
            com.google.gson.Gson().fromJson(json, Map::class.java) as Map<String, Any>
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun readMessage(input: DataInputStream): String {
        val magic = ByteArray(4)
        input.readFully(magic)
        input.readUnsignedByte()
        val payloadLen = input.readInt()
        val payload = ByteArray(payloadLen)
        input.readFully(payload)
        return String(payload, Charsets.UTF_8)
    }
}
