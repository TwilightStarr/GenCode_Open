package com.gencode.app.core.settings

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.gencode.app.core.pairing.SecretBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretPrefsTest {
    private val plain = stringPreferencesKey("server_token")
    private val enc = stringPreferencesKey("server_token_enc")

    /** Ters çeviren sahte şifreleme: düz metnin depoda görünmediğini sınamaya yeter. */
    private val box = object : SecretBox {
        override fun encrypt(plain: ByteArray) = plain.reversedArray() + 7
        override fun decrypt(blob: ByteArray): ByteArray {
            require(blob.isNotEmpty() && blob.last() == 7.toByte()) { "bozuk" }
            return blob.copyOf(blob.size - 1).reversedArray()
        }
    }

    @Test fun legacyPlainValueIsMigratedAndPlainCopyRemoved() {
        val p = mutablePreferencesOf(plain to "old-token")
        val secret = SecretPrefs(box, plain, enc)
        assertEquals("old-token", secret.read(p))
        assertEquals("old-token", secret.ensure(p) { error("üretilmemeli") })
        assertNull(p[plain])
        assertTrue(p[enc] != null)
        assertFalse(p[enc]!!.contains("old-token"))
        assertEquals("old-token", secret.read(p))
    }

    @Test fun generatesAndStoresEncryptedWhenMissing() {
        val p = mutablePreferencesOf()
        val secret = SecretPrefs(box, plain, enc)
        assertNull(secret.read(p))
        val v = secret.ensure(p) { "fresh" }
        assertEquals("fresh", v)
        assertNull(p[plain])
        assertNotEquals("fresh", p[enc])
        assertEquals("fresh", secret.ensure(p) { error("üretilmemeli") })
    }

    @Test fun writeReplacesValue() {
        val p = mutablePreferencesOf()
        val secret = SecretPrefs(box, plain, enc)
        secret.write(p, "a")
        secret.write(p, "b")
        assertEquals("b", secret.read(p))
    }

    @Test fun undecryptableValueIsTreatedAsMissing() {
        val p = mutablePreferencesOf(enc to "AAAA")
        val secret = SecretPrefs(box, plain, enc)
        assertNull(secret.read(p))
        assertEquals("new", secret.ensure(p) { "new" })
        assertEquals("new", secret.read(p))
    }

    @Test fun withoutBoxValuesStayPlain() {
        val p = mutablePreferencesOf()
        val secret = SecretPrefs(null, plain, enc)
        assertEquals("x", secret.ensure(p) { "x" })
        assertEquals("x", p[plain])
        assertNull(p[enc])
    }
}
