package io.github.andr3w7911.hitokoma.data.local

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretCipher {
    fun encrypt(plain: String): String

    /** Null if the text can't be decrypted any more, for example because the key was lost. */
    fun decrypt(encrypted: String): String?
}

/** Encrypts with an AES key that never leaves the Android Keystore. */
class KeystoreCipher(private val alias: String) : SecretCipher {
    /** Replaces the key if the Keystore can't use the old one any more. Nothing worth keeping depends on it. */
    override fun encrypt(plain: String): String = try {
        encrypt(plain, storedKey() ?: newKey())
    } catch (_: Exception) {
        encrypt(plain, newKey())
    }

    // The Keystore fails in different ways on different phones, and not only with a GeneralSecurityException.
    override fun decrypt(encrypted: String): String? = try {
        storedKey()?.let { key ->
            val bytes = Base64.getDecoder().decode(encrypted)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
        }
    } catch (_: Exception) {
        null
    }

    private fun encrypt(plain: String, key: SecretKey): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(plain.encodeToByteArray()))
    }

    private fun storedKey(): SecretKey? =
        KeyStore.getInstance(PROVIDER).apply { load(null) }.getKey(alias, null) as? SecretKey

    /** Takes the place of the key with the same alias, if there is one. */
    private fun newKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
