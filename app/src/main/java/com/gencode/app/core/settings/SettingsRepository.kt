package com.gencode.app.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.gencode.app.core.model.AppMode
import com.gencode.app.core.pairing.SecretBox
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Context başına tek DataStore örneği (dosya: datastore/gencode_settings.preferences_pb). */
val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "gencode_settings")

/**
 * @param secretBox Sunucu sırlarını (token, OpenCode parolası) şifrelemek için. Uygulamada Android Keystore;
 *   null ise sırlar düz metin saklanır (yalnızca testler için).
 */
class SettingsRepository(
    private val dataStore: DataStore<Preferences>,
    secretBox: SecretBox? = null,
) {

    private val tokenSecret = SecretPrefs(secretBox, KEY_SERVER_TOKEN, KEY_SERVER_TOKEN_ENC)
    private val openCodeSecret = SecretPrefs(secretBox, KEY_OPENCODE_PASSWORD, KEY_OPENCODE_PASSWORD_ENC)

    /** Kayıtlı mod; hiç seçilmediyse null. */
    val appMode: Flow<AppMode?> = dataStore.data
        .catch { e ->
            // Dosya okunamazsa "seçim yok" gibi davran; diğer hataları yukarı ilet.
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs -> AppMode.fromKey(prefs[KEY_APP_MODE]) }

    suspend fun setAppMode(mode: AppMode) {
        dataStore.edit { it[KEY_APP_MODE] = mode.key }
    }

    suspend fun clearAppMode() {
        dataStore.edit { it.remove(KEY_APP_MODE) }
    }

    // ---- Görünüm --------------------------------------------------------------------------------

    /** Arayüz animasyonları (geçişler, ripple). Varsayılan kapalı: AMOLED tasarımı hareketsizdir. */
    val animationsEnabled: Flow<Boolean> by lazy { safeData.map { it[KEY_ANIMATIONS] ?: false } }

    /** Haze cam (bulanıklık) yüzeyleri. Varsayılan açık. */
    val glassEnabled: Flow<Boolean> by lazy { safeData.map { it[KEY_GLASS] ?: true } }

    /** Tema: Açık / Koyu / Sisteme göre. Varsayılan koyu (AMOLED). */
    val themeMode: Flow<ThemeMode> by lazy { safeData.map { ThemeMode.fromKey(it[KEY_THEME]) } }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[KEY_THEME] = mode.key }
    }

    suspend fun setAnimationsEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_ANIMATIONS] = enabled }
    }

    suspend fun setGlassEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_GLASS] = enabled }
    }

    // ---- SUNUCU modu ayarları ------------------------------------------------------------------

    private val safeData: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    /** Ktor dinleme portu (varsayılan 8080). */
    val serverPort: Flow<Int> = safeData.map { it[KEY_SERVER_PORT] ?: DEFAULT_SERVER_PORT }

    /** Cihaz açılınca sunucuyu otomatik başlat (varsayılan kapalı). */
    val autoStartOnBoot: Flow<Boolean> = safeData.map { it[KEY_AUTO_START] ?: false }

    /** Kayıtlı erişim belirteci; ilk üretimden önce null. Keystore ile şifreli saklanır. */
    val serverToken: Flow<String?> = safeData.map { tokenSecret.read(it) }.distinctUntilChanged()

    /**
     * Yerel ağdan (Wi-Fi) bağlantıya izin ver (varsayılan kapalı). Yerel ağ trafiği şifresiz olduğundan token
     * aynı ağdaki biri tarafından yakalanabilir; kapalıyken sunucu yalnızca Tailscale ve loopback'ten gelen
     * istekleri kabul eder ve QR'a yerel ağ adresleri girmez.
     */
    val allowLanAccess: Flow<Boolean> = safeData.map { it[KEY_ALLOW_LAN] ?: false }

    suspend fun setAllowLanAccess(enabled: Boolean) {
        dataStore.edit { it[KEY_ALLOW_LAN] = enabled }
    }

    /**
     * Dosya API'sinin erişebileceği kök klasörler (her biri ayrı satır olarak saklanır).
     * Hiç kaydedilmediyse [DEFAULT_FILE_ROOTS]. Boş liste kaydedilirse dosya API'si hiçbir yola izin vermez.
     */
    val fileRoots: Flow<List<String>> = safeData.map { prefs ->
        prefs[KEY_FILE_ROOTS]?.let { decodeRoots(it) } ?: DEFAULT_FILE_ROOTS
    }

    suspend fun setFileRoots(roots: List<String>) {
        val clean = roots.map { it.trim().trimEnd('/') }
            .filter { it.startsWith("/") && it != "" && '\n' !in it && '\u0000' !in it }
            .distinct()
        dataStore.edit { it[KEY_FILE_ROOTS] = clean.joinToString("\n") }
    }

    suspend fun setServerPort(port: Int) {
        require(port in MIN_SERVER_PORT..MAX_SERVER_PORT) { "Geçersiz port: $port" }
        dataStore.edit { it[KEY_SERVER_PORT] = port }
    }

    suspend fun setAutoStartOnBoot(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_START] = enabled }
    }

    /**
     * Belirteç yoksa tek bir atomik `edit` içinde üretip kaydeder; varsa olanı döndürür.
     * (İki çağrı yarışsa bile DataStore yazmaları sıraladığı için tek belirteç oluşur.)
     */
    suspend fun getOrCreateServerToken(): String {
        var token: String? = null
        dataStore.edit { p -> token = tokenSecret.ensure(p, TokenGenerator::generate) }
        return checkNotNull(token)
    }

    /**
     * GenCode'un tabletteki OpenCode sunucusuna bağlanmak için kullandığı parola (`OPENCODE_PASSWORD`).
     * OpenCode her açılışta rastgele parola üretmesin diye sabit tutulur; ilk kullanımda üretilip kaydedilir.
     * Bu parola kumandaya verilmez: kumanda yalnızca GenCode token'ını bilir.
     */
    suspend fun getOrCreateOpenCodePassword(): String {
        var password: String? = null
        dataStore.edit { p -> password = openCodeSecret.ensure(p, TokenGenerator::generate) }
        return checkNotNull(password)
    }

    /** Yeni belirteç üretir; eskisi anında geçersiz olur (bağlı kumandalar yeniden eşleşmeli). */
    suspend fun regenerateServerToken(): String {
        val fresh = TokenGenerator.generate()
        dataStore.edit { tokenSecret.write(it, fresh) }
        return fresh
    }

    companion object {
        const val DEFAULT_SERVER_PORT = 8080

        /**
         * Varsayılan kökler: cihazın paylaşımlı deposu + OpenCode proje klasörü.
         * Proje klasörü proot içinde (Termux'un özel dizininde) durursa GenCode ona erişemez; bu yüzden
         * paylaşımlı depoda bir klasör açıp proot'a `--bind` ile bağlamak gerekir (bkz. DOSYA_API_TESTLERI.md).
         * Zaten /storage/emulated/0 altında olduğu için aşağıdaki satır yalnızca kökler düzenlenirse anlam taşır.
         */
        const val SHARED_STORAGE_ROOT = "/storage/emulated/0"
        const val DEFAULT_PROJECT_ROOT = "/storage/emulated/0/GenCode"
        val DEFAULT_FILE_ROOTS = listOf(SHARED_STORAGE_ROOT, DEFAULT_PROJECT_ROOT)

        internal fun decodeRoots(raw: String): List<String> = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

        /** Root olmadan 1024 altı portlara bağlanılamaz. */
        const val MIN_SERVER_PORT = 1024
        const val MAX_SERVER_PORT = 65_535

        private val KEY_APP_MODE = stringPreferencesKey("app_mode")
        private val KEY_SERVER_PORT = intPreferencesKey("server_port")
        private val KEY_AUTO_START = booleanPreferencesKey("server_auto_start")
        private val KEY_SERVER_TOKEN = stringPreferencesKey("server_token")
        private val KEY_FILE_ROOTS = stringPreferencesKey("file_roots")
        private val KEY_OPENCODE_PASSWORD = stringPreferencesKey("opencode_password")

        /** Şifreli (Keystore AES-GCM, Base64) kopyalar; düz anahtarlar yalnızca eski sürümden taşıma için okunur. */
        private val KEY_SERVER_TOKEN_ENC = stringPreferencesKey("server_token_enc")
        private val KEY_OPENCODE_PASSWORD_ENC = stringPreferencesKey("opencode_password_enc")
        private val KEY_ALLOW_LAN = booleanPreferencesKey("server_allow_lan")
        private val KEY_ANIMATIONS = booleanPreferencesKey("ui_animations")
        private val KEY_GLASS = booleanPreferencesKey("ui_glass")
        private val KEY_THEME = stringPreferencesKey("ui_theme")
    }
}
