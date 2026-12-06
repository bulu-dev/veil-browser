package dev.bulu.veil.security

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Key management.
 *
 * A random 256-bit data key (DEK) encrypts everything Veil stores itself (tabs, bookmarks, downloads list).
 * The DEK is stored twice:
 *  - wrapped with a key derived from the PIN (PBKDF2), and that blob wrapped again with a non-exportable
 *    Android Keystore key, so the files are useless off the device (no offline PIN brute force);
 *  - optionally wrapped with a biometric-bound Keystore key (only usable after a successful fingerprint).
 * The DEK only lives in memory while the app is unlocked.
 */
class Vault(context: Context) {
    private val dir = File(context.filesDir, "vault").apply { mkdirs() }
    private val metaFile = File(dir, "meta.json")
    private val rnd = SecureRandom()

    val isSetUp: Boolean get() = metaFile.exists()

    private fun meta(): JSONObject = if (metaFile.exists()) JSONObject(metaFile.readText()) else JSONObject()
    private fun saveMeta(m: JSONObject) = Files.atomicWrite(metaFile, m.toString().toByteArray())

    // ---------- PIN ----------

    fun setup(pin: String): ByteArray {
        val dek = ByteArray(32).also { rnd.nextBytes(it) }
        val m = JSONObject()
        m.put("v", 1)
        writePinWrap(m, pin, dek)
        saveMeta(m)
        return dek
    }

    fun changePin(newPin: String, dek: ByteArray) {
        val m = meta()
        writePinWrap(m, newPin, dek)
        saveMeta(m)
    }

    private fun writePinWrap(m: JSONObject, pin: String, dek: ByteArray) {
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iter = PBKDF2_ITERATIONS
        val kek = derive(pin, salt, iter)
        val inner = Aes.encrypt(kek, dek)
        val outer = Aes.encrypt(deviceKey(), inner)
        m.put("salt", b64(salt))
        m.put("iter", iter)
        m.put("pin", b64(outer))
        m.put("strong", pin.length >= 6)
    }

    class KeyLostException : Exception("Device key missing")

    /** Returns the DEK, or null if the PIN is wrong. Throws [KeyLostException] if the device key is gone. */
    fun unlockWithPin(pin: String): ByteArray? {
        val m = meta()
        val device = existingDeviceKey() ?: throw KeyLostException()
        return try {
            val inner = Aes.decrypt(device, unb64(m.getString("pin")))
            val kek = derive(pin, unb64(m.getString("salt")), m.getInt("iter"))
            Aes.decrypt(kek, inner)
        } catch (e: javax.crypto.AEADBadTagException) {
            null
        }
    }

    /** True for vaults created with a PIN shorter than 6 digits (Veil 0.1.0 allowed 4). */
    val pinIsShort: Boolean get() = isSetUp && !meta().optBoolean("strong", false)

    // ---------- Biometrics ----------

    val hasBiometric: Boolean get() = meta().has("bio")

    /** Cipher to hand to BiometricPrompt for enrolling. Null if the device cannot create the key. */
    fun bioEncryptCipher(): Cipher? = try {
        deleteKey(BIO_ALIAS)
        val c = Cipher.getInstance(Aes.TRANSFORM)
        c.init(Cipher.ENCRYPT_MODE, bioKey())
        c
    } catch (e: Exception) {
        null
    }

    fun finishBioEnroll(authedCipher: Cipher, dek: ByteArray) {
        val ct = authedCipher.doFinal(dek)
        val m = meta()
        m.put("bio", b64(authedCipher.iv + ct))
        saveMeta(m)
    }

    sealed class BioCipher {
        class Ok(val cipher: Cipher) : BioCipher()
        data object Invalidated : BioCipher()
        data object Unavailable : BioCipher()
    }

    fun bioDecryptCipher(): BioCipher {
        val m = meta()
        if (!m.has("bio")) return BioCipher.Unavailable
        return try {
            val blob = unb64(m.getString("bio"))
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val key = ks.getKey(BIO_ALIAS, null) as? SecretKey ?: return BioCipher.Invalidated.also { disableBio() }
            val c = Cipher.getInstance(Aes.TRANSFORM)
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12))
            BioCipher.Ok(c)
        } catch (e: KeyPermanentlyInvalidatedException) {
            disableBio(); BioCipher.Invalidated
        } catch (e: Exception) {
            BioCipher.Unavailable
        }
    }

    fun finishBioUnlock(authedCipher: Cipher): ByteArray? = try {
        val blob = unb64(meta().getString("bio"))
        authedCipher.doFinal(blob, 12, blob.size - 12)
    } catch (e: Exception) {
        null
    }

    fun disableBio() {
        val m = meta()
        m.remove("bio")
        if (metaFile.exists()) saveMeta(m)
        deleteKey(BIO_ALIAS)
    }

    // ---------- Wipe ----------

    fun wipe() {
        dir.deleteRecursively()
        deleteKey(BIO_ALIAS)
        deleteKey(DEVICE_ALIAS)
    }

    // ---------- Keystore helpers ----------

    private fun existingDeviceKey(): SecretKey? =
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(DEVICE_ALIAS, null) as? SecretKey

    private fun deviceKey(): SecretKey {
        existingDeviceKey()?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(DEVICE_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun bioKey(): SecretKey {
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val b = KeyGenParameterSpec.Builder(BIO_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= 30) {
            b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        } else {
            @Suppress("DEPRECATION")
            b.setUserAuthenticationValidityDurationSeconds(-1)
        }
        gen.init(b.build())
        return gen.generateKey()
    }

    private fun deleteKey(alias: String) {
        try {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
        } catch (_: Exception) {
        }
    }

    companion object {
        const val PBKDF2_ITERATIONS = 120_000
        private const val DEVICE_ALIAS = "veil_device"
        private const val BIO_ALIAS = "veil_bio"

        fun derive(secret: String, salt: ByteArray, iter: Int): ByteArray {
            val spec = PBEKeySpec(secret.toCharArray(), salt, iter, 256)
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded.also { spec.clearPassword() }
        }

        fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
        fun unb64(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)
    }
}

/** AES-256-GCM. Output layout: 12-byte IV followed by ciphertext+tag. */
object Aes {
    const val TRANSFORM = "AES/GCM/NoPadding"
    private val rnd = SecureRandom()

    fun encrypt(key: ByteArray, plain: ByteArray): ByteArray = encrypt(SecretKeySpec(key, "AES"), plain)
    fun decrypt(key: ByteArray, blob: ByteArray): ByteArray = decrypt(SecretKeySpec(key, "AES"), blob)

    fun encrypt(key: SecretKey, plain: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORM)
        if (key is SecretKeySpec) {
            val iv = ByteArray(12).also { rnd.nextBytes(it) }
            c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        } else {
            c.init(Cipher.ENCRYPT_MODE, key) // Keystore keys pick their own IV
        }
        return c.iv + c.doFinal(plain)
    }

    fun decrypt(key: SecretKey, blob: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12))
        return c.doFinal(blob, 12, blob.size - 12)
    }
}

object Files {
    fun atomicWrite(f: File, data: ByteArray) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.outputStream().use { it.write(data); it.fd.sync() }
        if (!tmp.renameTo(f)) {
            f.delete(); tmp.renameTo(f)
        }
    }
}
