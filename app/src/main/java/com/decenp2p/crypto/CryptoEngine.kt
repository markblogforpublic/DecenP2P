/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.security.*
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Date
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.*
import javax.security.auth.x500.X500Principal

class CryptoEngine(var level: Int = 1) {
    companion object {
        private const val GCM_TAG_LENGTH = 128
        private const val GCM_IV_LENGTH = 12
        private const val EC_CURVE = "secp256r1"
        private const val TLS_ALIAS = "decenp2p_tls_cert"
    }

    private var secretKey: SecretKey? = null
    private var ecKeyPair: KeyPair? = null
    private var peerPublicKey: PublicKey? = null
    private var sslContext: SSLContext? = null

    fun generateDHKeypair(): ByteArray? {
        if (level < 3) return null
        val keyGen = KeyPairGenerator.getInstance("EC")
        keyGen.initialize(ECGenParameterSpec(EC_CURVE))
        ecKeyPair = keyGen.generateKeyPair()
        return ecKeyPair!!.public.encoded
    }

    fun getPublicKeyBytes(): ByteArray? {
        return ecKeyPair?.public?.encoded
    }

    fun setPeerPublicKey(encoded: ByteArray?) {
        if (level < 3 || ecKeyPair == null || encoded == null) return
        val keyFactory = KeyFactory.getInstance("EC")
        peerPublicKey = keyFactory.generatePublic(X509EncodedKeySpec(encoded))
        val keyAgreement = KeyAgreement.getInstance("ECDH")
        keyAgreement.init(ecKeyPair!!.private)
        keyAgreement.doPhase(peerPublicKey, true)
        val sharedSecret = keyAgreement.generateSecret()
        val hash = MessageDigest.getInstance("SHA-256").digest(sharedSecret)
        secretKey = SecretKeySpec(hash.copyOf(32), "AES")
    }

    fun encryptChunk(data: ByteArray): ByteArray {
        if (level < 3 || secretKey == null) return data
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = ByteArray(GCM_IV_LENGTH).apply { SecureRandom().nextBytes(this) }
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH, iv))
        val encrypted = cipher.doFinal(data)
        return iv + encrypted
    }

    fun decryptChunk(data: ByteArray): ByteArray {
        if (level < 3 || secretKey == null) return data
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = data.copyOfRange(0, GCM_IV_LENGTH)
        val encrypted = data.copyOfRange(GCM_IV_LENGTH, data.size)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH, iv))
        return cipher.doFinal(encrypted)
    }

    fun createSelfSignedSSLContext(): SSLContext? {
        if (level < 4) return null
        if (sslContext != null) return sslContext
        try {
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            if (!keyStore.containsAlias(TLS_ALIAS)) {
                val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
                kpg.initialize(KeyGenParameterSpec.Builder(TLS_ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setCertificateSubject(X500Principal("CN=DecenP2P-SelfSigned"))
                    .setCertificateSerialNumber(BigInteger.valueOf(System.currentTimeMillis()))
                    .setCertificateNotBefore(Date())
                    .setCertificateNotAfter(Date(System.currentTimeMillis() + 365L * 24 * 3600 * 1000))
                    .build())
                kpg.generateKeyPair()
            }
            val kmf = KeyManagerFactory.getInstance("X509")
            kmf.init(keyStore, null)
            sslContext = SSLContext.getInstance("TLS")
            sslContext?.init(kmf.keyManagers, null, SecureRandom())
        } catch (e: Exception) {
            android.util.Log.e("CryptoEngine", "SSL cert: ${e.message}")
            try {
                sslContext = SSLContext.getInstance("TLS")
                sslContext?.init(null, null, null)
            } catch (_: Exception) {}
        }
        return sslContext
    }

    fun getSSLSocketFactory(): SSLSocketFactory? = sslContext?.socketFactory
    fun getSSLServerSocketFactory(): SSLServerSocketFactory? = sslContext?.serverSocketFactory
}
