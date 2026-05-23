/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.storage

import android.content.Context
import android.net.Uri
import android.os.Environment
import java.io.*
import java.security.MessageDigest

class StorageManager(private val context: Context) {
    companion object {
        private const val BITMAP_DIR = "bitmaps"

        fun chunkSizeForFile(fileSize: Long): Int {
            return when {
                fileSize < 10L * 1024 * 1024       -> 1024 * 1024       // 1MB
                fileSize < 100L * 1024 * 1024      -> 4 * 1024 * 1024   // 4MB
                fileSize < 1024L * 1024 * 1024     -> 8 * 1024 * 1024   // 8MB
                else                               -> 16 * 1024 * 1024  // 16MB
            }
        }
    }

    private var _savePath: String = ""
        get() = field.ifEmpty {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: context.filesDir
            dir.absolutePath
        }

    fun setSavePath(path: String) { _savePath = path }

    fun getSavePath(): String = _savePath

    fun prepareReceive(fileName: String, fileSize: Long): String {
        val dir = File(_savePath)
        if (!dir.exists() && !dir.mkdirs()) {
            android.util.Log.e("StorageManager", "mkdirs failed: ${dir.absolutePath}, falling back")
            val fallback = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: context.filesDir
            val fb = File(fallback, fileName)
            fb.outputStream().use { it.write(ByteArray(0)) }
            val raf = RandomAccessFile(fb, "rw")
            raf.setLength(fileSize)
            raf.close()
            return fb.absolutePath
        }
        val targetFile = File(dir, fileName)
        val raf = RandomAccessFile(targetFile, "rw")
        raf.setLength(fileSize)
        raf.close()
        return targetFile.absolutePath
    }

    fun writeChunk(filePath: String, offset: Long, data: ByteArray) {
        val raf = RandomAccessFile(File(filePath), "rw")
        raf.seek(offset)
        raf.write(data)
        raf.close()
    }

    fun readChunk(filePath: String, offset: Long, size: Int): ByteArray {
        val file = File(filePath)
        val toRead = minOf(size.toLong(), file.length() - offset).toInt()
        if (toRead <= 0) return ByteArray(0)
        val raf = RandomAccessFile(file, "r")
        raf.seek(offset)
        val buf = ByteArray(toRead)
        raf.readFully(buf)
        raf.close()
        return buf
    }

    fun getFileList(directory: String = _savePath): List<FileInfo> {
        val dir = File(directory)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile }
            ?.map { FileInfo(it.name, it.length(), it.lastModified(), it.absolutePath) }
            ?.sortedByDescending { it.lastModified }
            ?: emptyList()
    }

    fun saveBitmap(fileId: String, bitmap: ByteArray) {
        val dir = File(context.filesDir, BITMAP_DIR)
        if (!dir.exists()) dir.mkdirs()
        File(dir, "$fileId.bitmap").writeBytes(bitmap)
    }

    fun loadBitmap(fileId: String): ByteArray? {
        val file = File(File(context.filesDir, BITMAP_DIR), "$fileId.bitmap")
        return if (file.exists()) file.readBytes() else null
    }

    fun deleteBitmap(fileId: String) {
        val file = File(File(context.filesDir, BITMAP_DIR), "$fileId.bitmap")
        if (file.exists()) file.delete()
    }

    fun calculateFileHash(filePath: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        var bytesRead: Int
        FileInputStream(filePath).use { fis ->
            while (fis.read(buffer).also { bytesRead = it } != -1) {
                digest.update(buffer, 0, bytesRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    data class FileInfo(
        val name: String,
        val size: Long,
        val lastModified: Long,
        val path: String
    )
}
