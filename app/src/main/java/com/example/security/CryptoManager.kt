package com.example.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.Serializable
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class KeyEnvelope(
    val keyVersion: Int,
    val kdfAlgorithm: String = "PBKDF2-HMAC-SHA256",
    val iterations: Int = 210_000,
    val saltBase64: String,
    val ivBase64: String,
    val wrappedDekBase64: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class EncryptedBlob(
    val ivBase64: String,
    val cipherTextBase64: String,
    val plaintextSha256: String
)

class CryptoManager {
    private val random = SecureRandom()

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "InvestigationProLocalMasterKey"
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val IV_LENGTH_BYTES = 12
        private const val SALT_LENGTH_BYTES = 16
        private const val DEK_LENGTH_BYTES = 32
        private const val PIN_ITERATIONS = 120_000
        private const val BACKUP_KDF_ITERATIONS = 210_000
    }

    fun generateRandomBytes(length: Int): ByteArray {
        val bytes = ByteArray(length)
        random.nextBytes(bytes)
        return bytes
    }

    fun generateDek(): ByteArray = generateRandomBytes(DEK_LENGTH_BYTES)

    fun generateRecoveryCode(): String {
        val charset = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val raw = generateRandomBytes(24)
        return buildString {
            raw.forEachIndexed { idx, b ->
                if (idx > 0 && idx % 4 == 0) append('-')
                append(charset[(b.toInt() and 0xFF) % charset.length])
            }
        }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun hashPin(pin: CharArray, salt: ByteArray = generateRandomBytes(SALT_LENGTH_BYTES)): Pair<String, String> {
        val spec = PBEKeySpec(pin, salt, PIN_ITERATIONS, 256)
        val derived = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        val hashB64 = Base64.encodeToString(derived, Base64.NO_WRAP)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        Arrays.fill(derived, 0.toByte())
        return hashB64 to saltB64
    }

    fun verifyPin(pin: CharArray, storedHashB64: String, storedSaltB64: String): Boolean {
        if (storedHashB64.isBlank() || storedSaltB64.isBlank()) return false
        val salt = Base64.decode(storedSaltB64, Base64.NO_WRAP)
        val spec = PBEKeySpec(pin, salt, PIN_ITERATIONS, 256)
        val candidate = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        val expected = Base64.decode(storedHashB64, Base64.NO_WRAP)
        val match = MessageDigest.isEqual(candidate, expected)
        Arrays.fill(candidate, 0.toByte())
        Arrays.fill(expected, 0.toByte())
        return match
    }

    fun deriveKek(passphrase: CharArray, salt: ByteArray, iterations: Int = BACKUP_KDF_ITERATIONS): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return key
    }

    fun wrapDekWithPassphrase(dek: ByteArray, passphrase: CharArray, keyVersion: Int): KeyEnvelope {
        val salt = generateRandomBytes(SALT_LENGTH_BYTES)
        val iv = generateRandomBytes(IV_LENGTH_BYTES)
        val kek = deriveKek(passphrase, salt, BACKUP_KDF_ITERATIONS)
        return try {
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            val wrapped = cipher.doFinal(dek)
            KeyEnvelope(
                keyVersion = keyVersion,
                kdfAlgorithm = "PBKDF2-HMAC-SHA256",
                iterations = BACKUP_KDF_ITERATIONS,
                saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
                ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
                wrappedDekBase64 = Base64.encodeToString(wrapped, Base64.NO_WRAP)
            )
        } finally {
            Arrays.fill(kek, 0.toByte())
        }
    }

    fun unwrapDekWithPassphrase(envelope: KeyEnvelope, passphrase: CharArray): ByteArray {
        val salt = Base64.decode(envelope.saltBase64, Base64.NO_WRAP)
        val iv = Base64.decode(envelope.ivBase64, Base64.NO_WRAP)
        val wrapped = Base64.decode(envelope.wrappedDekBase64, Base64.NO_WRAP)
        val kek = deriveKek(passphrase, salt, envelope.iterations)
        return try {
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(wrapped)
        } finally {
            Arrays.fill(kek, 0.toByte())
        }
    }

    fun rotateEnvelopes(
        existingEnvelopes: List<KeyEnvelope>,
        oldPassphrase: CharArray,
        newPassphrase: CharArray
    ): List<KeyEnvelope> {
        val latest = existingEnvelopes.maxByOrNull { it.keyVersion }
            ?: throw IllegalStateException("No existing key envelope to rotate")
        // Verify old passphrase and preserve backward compatibility for every existing keyVersion
        val reWrapped = existingEnvelopes.map { env ->
            val dek = unwrapDekWithPassphrase(env, oldPassphrase)
            try {
                wrapDekWithPassphrase(dek, newPassphrase, env.keyVersion)
            } finally {
                Arrays.fill(dek, 0.toByte())
            }
        }
        val latestDek = unwrapDekWithPassphrase(latest, oldPassphrase)
        return try {
            val nextVersion = latest.keyVersion + 1
            reWrapped + wrapDekWithPassphrase(latestDek, newPassphrase, nextVersion)
        } finally {
            Arrays.fill(latestDek, 0.toByte())
        }
    }

    fun encryptWithDek(plaintext: ByteArray, dek: ByteArray): EncryptedBlob {
        val iv = generateRandomBytes(IV_LENGTH_BYTES)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(dek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherBytes = cipher.doFinal(plaintext)
        return EncryptedBlob(
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
            cipherTextBase64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP),
            plaintextSha256 = sha256Hex(plaintext)
        )
    }

    fun decryptWithDek(blob: EncryptedBlob, dek: ByteArray): ByteArray {
        val iv = Base64.decode(blob.ivBase64, Base64.NO_WRAP)
        val cipherBytes = Base64.decode(blob.cipherTextBase64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(dek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val plaintext = cipher.doFinal(cipherBytes)
        val actualHash = sha256Hex(plaintext)
        if (!actualHash.equals(blob.plaintextSha256, ignoreCase = true)) {
            Arrays.fill(plaintext, 0.toByte())
            throw SecurityException("Backup integrity checksum mismatch")
        }
        return plaintext
    }

    private fun getOrCreateAndroidKeystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = javax.crypto.KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun encryptForLocalStorage(plaintext: ByteArray): String {
        val key = getOrCreateAndroidKeystoreKey()
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext)
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val encB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        return "$ivB64:$encB64"
    }

    fun decryptFromLocalStorage(encoded: String): ByteArray {
        val parts = encoded.split(":")
        require(parts.size == 2) { "Invalid local encrypted payload" }
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
        val key = getOrCreateAndroidKeystoreKey()
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(cipherBytes)
    }
}
