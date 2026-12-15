package com.example.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

interface SecretKeyProvider {
    fun getOrCreateAesKey(): SecretKey
}

class AndroidKeystoreKeyProvider(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : SecretKeyProvider {

    private var testFallbackKey: SecretKey? = null

    override fun getOrCreateAesKey(): SecretKey {
        if (isRobolectricEnvironment()) {
            return testFallbackKey ?: synchronized(this) {
                testFallbackKey ?: run {
                    val bytes = ByteArray(32)
                    SecureRandom().nextBytes(bytes)
                    SecretKeySpec(bytes, "AES").also { testFallbackKey = it }
                }
            }
        }

        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingKey = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existingKey != null) return existingKey

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()

        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun isRobolectricEnvironment(): Boolean {
        return Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "txtpad_document_aes_gcm_key"
    }
}

class KeystoreCryptoManager(
    private val keyProvider: SecretKeyProvider = AndroidKeystoreKeyProvider()
) {
    private val secureRandom = SecureRandom()

    fun encrypt(plaintext: String): String {
        val secretKey = keyProvider.getOrCreateAesKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val dataB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
        return "$PAYLOAD_VERSION:$ivB64:$dataB64"
    }

    fun decrypt(payload: String): Result<String> {
        return runCatching {
            val parts = payload.split(":")
            require(parts.size == 3 && parts[0] == PAYLOAD_VERSION) {
                "Unsupported or corrupted encrypted document payload"
            }
            val iv = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipherBytes = Base64.decode(parts[2], Base64.NO_WRAP)
            val secretKey = keyProvider.getOrCreateAesKey()
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plainBytes = cipher.doFinal(cipherBytes)
            String(plainBytes, StandardCharsets.UTF_8)
        }
    }

    fun derivePinHash(pinOrPassword: String, saltBase64: String? = null): Pair<String, String> {
        val salt = if (saltBase64 != null) {
            Base64.decode(saltBase64, Base64.NO_WRAP)
        } else {
            ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        }
        val spec = PBEKeySpec(pinOrPassword.toCharArray(), salt, PBKDF2_ITERATIONS, HASH_BITS)
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
        val hash = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return Base64.encodeToString(hash, Base64.NO_WRAP) to
            Base64.encodeToString(salt, Base64.NO_WRAP)
    }

    fun verifyPin(
        candidate: String,
        storedHashBase64: String,
        storedSaltBase64: String
    ): Boolean {
        if (candidate.isEmpty() || storedHashBase64.isEmpty() || storedSaltBase64.isEmpty()) {
            return false
        }
        val (candidateHash, _) = derivePinHash(candidate, storedSaltBase64)
        val a = Base64.decode(candidateHash, Base64.NO_WRAP)
        val b = Base64.decode(storedHashBase64, Base64.NO_WRAP)
        return MessageDigest.isEqual(a, b)
    }

    companion object {
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PAYLOAD_VERSION = "v1"
        private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
        private const val PBKDF2_ITERATIONS = 100_000
        private const val SALT_BYTES = 16
        private const val HASH_BITS = 256
    }
}
