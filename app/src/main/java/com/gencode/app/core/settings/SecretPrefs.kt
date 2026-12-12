package com.gencode.app.core.settings

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import com.gencode.app.core.pairing.SecretBox
import java.util.Base64

/**
 * DataStore'daki bir sırrı (sunucu token'ı, OpenCode parolası) Keystore ile şifreli tutar.
 *
 * Şifreli değer [encKey] altında Base64 olarak saklanır. Eski sürümler değeri düz metin olarak [plainKey]
 * altına yazıyordu; [ensure] ilk çağrıda bu değeri şifreleyip taşır ve düz kopyayı siler. [box] null ise
 * (yalnızca testler / Keystore'suz ortam) eski davranış sürer: düz metin.
 */
internal class SecretPrefs(
    private val box: SecretBox?,
    private val plainKey: Preferences.Key<String>,
    private val encKey: Preferences.Key<String>,
) {
    /** Kayıtlı değer; yoksa ya da çözülemiyorsa null. Yazma yapmaz (taşıma [ensure] ile olur). */
    fun read(prefs: Preferences): String? {
        prefs[encKey]?.let { enc -> decryptOrNull(enc)?.let { return it } }
        return prefs[plainKey]?.takeIf(String::isNotEmpty)
    }

    /**
     * Değer varsa döndürür (düz metinse şifreleyip taşır), yoksa [generate] ile üretip şifreli kaydeder.
     * Bir DataStore `edit` bloğu içinde çağrılmalıdır.
     */
    fun ensure(p: MutablePreferences, generate: () -> String): String {
        val current = read(p) ?: generate()
        write(p, current)
        return current
    }

    /** Değeri yazar: şifreleme varsa şifreli anahtara, düz kopyayı silerek. */
    fun write(p: MutablePreferences, value: String) {
        if (box == null) {
            p[plainKey] = value
            return
        }
        if (p[encKey] == null || decryptOrNull(p[encKey]!!) != value) {
            p[encKey] = Base64.getEncoder().encodeToString(box.encrypt(value.toByteArray(Charsets.UTF_8)))
        }
        p.remove(plainKey)
    }

    private fun decryptOrNull(enc: String): String? {
        val b = box ?: return null
        return runCatching { String(b.decrypt(Base64.getDecoder().decode(enc)), Charsets.UTF_8) }
            .getOrNull()
            ?.takeIf(String::isNotEmpty)
    }
}
