package io.github.andr3w7911.hitokoma.data.local

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore
import javax.crypto.KeyGenerator

/** Runs on a device, because only a device has the Android Keystore: `./gradlew :data:local:connectedDebugAndroidTest`. */
@RunWith(AndroidJUnit4::class)
class KeystoreCipherTest {
    private val alias = "test-key"
    private val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val cipher = KeystoreCipher(alias)

    @Before
    @After
    fun deleteKey() = keys.deleteEntry(alias)

    @Test
    fun readsBackWhatItEncrypted() {
        val encrypted = cipher.encrypt("secret ü")
        assertFalse("secret" in encrypted)
        assertEquals("secret ü", KeystoreCipher(alias).decrypt(encrypted))
        assertNotEquals("Each text needs its own IV", encrypted, cipher.encrypt("secret ü"))
    }

    @Test
    fun givesUpOnTextItCannotDecrypt() {
        val encrypted = cipher.encrypt("secret")
        assertNull(cipher.decrypt(""))
        assertNull(cipher.decrypt("not base64!"))
        assertNull(cipher.decrypt(encrypted.reversed()))
        deleteKey()
        assertNull(cipher.decrypt(encrypted))
        assertFalse("Decrypting shouldn't make a key", keys.containsAlias(alias))
    }

    @Test
    fun replacesAKeyItCannotUse() {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_CBC)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_PKCS7)
            .build()
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
        assertEquals("secret", cipher.decrypt(cipher.encrypt("secret")))
    }
}
