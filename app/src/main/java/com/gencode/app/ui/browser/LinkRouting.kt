package com.gencode.app.ui.browser

import java.net.URI

/**
 * Bir bağlantının nerede açılacağına karar verir (Android'den bağımsız, birim test edilir).
 *
 * http/https bağlantıları uygulama içi tarayıcıda açılır: kullanıcı uygulamadan çıkmaz ve GitHub'a orada, istediği
 * hesapla giriş yapabilir (varsayılan tarayıcısındaki oturumdan bağımsız). Diğer şemalar (mailto, tel, market,
 * intent...) sistemdeki uygulamaya gider.
 */
object LinkRouting {

    enum class Target { IN_APP, EXTERNAL, IGNORE }

    fun target(url: String): Target {
        val text = url.trim()
        if (text.isEmpty()) return Target.IGNORE
        val scheme = schemeOf(text) ?: return Target.IGNORE
        return when (scheme) {
            "http", "https" -> Target.IN_APP
            "javascript", "file", "content", "data" -> Target.IGNORE
            else -> Target.EXTERNAL
        }
    }

    /** Şemasız yazılmış bağlantılar (ör. `github.com/login/device`) https kabul edilir. */
    fun normalize(url: String): String {
        val text = url.trim()
        if (schemeOf(text) != null) return text
        return if (text.startsWith("//")) "https:$text" else "https://$text"
    }

    /** Adres çubuğunda gösterilecek kısa ad: `github.com` gibi. */
    fun host(url: String): String = runCatching { URI(url).host }.getOrNull()?.removePrefix("www.").orEmpty()

    private fun schemeOf(text: String): String? {
        val colon = text.indexOf(':')
        if (colon <= 0) return null
        val scheme = text.substring(0, colon)
        if (!scheme.first().isLetter() || !scheme.all { it.isLetterOrDigit() || it in "+-." }) return null
        // "localhost:8080" gibi şemasız host:port yazımı şema sayılmaz.
        if (text.length > colon + 1 && text[colon + 1].isDigit()) return null
        return scheme.lowercase()
    }
}
