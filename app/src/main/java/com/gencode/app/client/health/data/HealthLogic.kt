package com.gencode.app.client.health.data

import com.gencode.app.core.api.CheckStatus
import com.gencode.app.core.api.HealthCheck
import com.gencode.app.core.api.HealthFix

/**
 * Kumanda tarafındaki kontroller (bağlantı, GitHub) ile sunucunun raporunu tek listede birleştirir. Sihirbaz bu
 * listeyi sırayla adım adım gösterir; sağlık ekranı hepsini birden.
 */
object HealthLogic {

    /** Sihirbazın adım sırası (kimlikler sunucunun ve kumandanın kontrolleriyle aynı). */
    val ORDER = listOf("connection", "opencode", "models", "git", "git_identity", "git_auth", "github")

    fun connection(connected: Boolean, serverName: String?, failure: String?): HealthCheck = if (connected) {
        HealthCheck("connection", "Sunucu bağlantısı", CheckStatus.OK, serverName?.let { "$it sunucusuna bağlı." } ?: "Bağlı.")
    } else {
        HealthCheck(
            "connection", "Sunucu bağlantısı", CheckStatus.FAIL, failure ?: "Bir sunucuya bağlı değilsin.",
            fix = "Sunucuyu QR ile eşleştir ya da kayıtlı sunucuya bağlan. Tablette GenCode ve Tailscale açık olmalı.",
            fixAction = HealthFix.OPEN_SERVERS,
        )
    }

    /** Sunucuya ulaşılamadığında sunucu kontrollerinin yerine gösterilir. */
    fun serverUnknown(reason: String): List<HealthCheck> = listOf(
        HealthCheck("opencode", "OpenCode", CheckStatus.UNKNOWN, reason),
        HealthCheck("models", "Model sağlayıcısı", CheckStatus.UNKNOWN, reason),
        HealthCheck("git", "Git", CheckStatus.UNKNOWN, reason),
    )

    fun githubMissing() = HealthCheck(
        "github", "GitHub bağlantısı", CheckStatus.WARN, "GitHub'a bağlı değilsin (isteğe bağlı).",
        fix = "GitHub görevleri için Git sekmesindeki GitHub görevleri bölümünden giriş yap.",
        fixAction = HealthFix.OPEN_GITHUB,
    )

    fun githubOk(login: String, expiresAtMillis: Long?, now: Long): HealthCheck {
        val daysLeft = expiresAtMillis?.let { ((it - now) / 86_400_000L) }
        return if (daysLeft != null && daysLeft < 7) {
            HealthCheck(
                "github", "GitHub bağlantısı", CheckStatus.WARN, "@$login · erişimin $daysLeft gün içinde sona eriyor.",
                fix = "Git sekmesinden GitHub erişimini yenile.", fixAction = HealthFix.OPEN_GITHUB,
            )
        } else {
            HealthCheck("github", "GitHub bağlantısı", CheckStatus.OK, "@$login")
        }
    }

    fun githubInvalid(reason: String?) = HealthCheck(
        "github", "GitHub bağlantısı", CheckStatus.FAIL, reason ?: "Kayıtlı GitHub erişimi geçersiz ya da süresi dolmuş.",
        fix = "Git sekmesinden GitHub'a yeniden giriş yap.", fixAction = HealthFix.OPEN_GITHUB,
    )

    /** Kontrolleri [ORDER]'a göre sıralar; bilinmeyen kimlikler sona eklenir. */
    fun merge(vararg parts: List<HealthCheck>): List<HealthCheck> {
        val all = parts.flatMap { it }.associateBy { it.id }
        return ORDER.mapNotNull { all[it] } + all.values.filter { it.id !in ORDER }
    }

    /** Sihirbazın açılışta göstereceği adım: ilk sorunlu adım (yoksa 0). */
    fun firstProblem(checks: List<HealthCheck>): Int =
        checks.indexOfFirst { it.status == CheckStatus.FAIL || it.status == CheckStatus.WARN }.coerceAtLeast(0)

    /** Genel durum: bir FAIL varsa FAIL, yoksa WARN, hepsi tamamsa OK. */
    fun overall(checks: List<HealthCheck>): CheckStatus = when {
        checks.isEmpty() -> CheckStatus.UNKNOWN
        checks.any { it.status == CheckStatus.FAIL } -> CheckStatus.FAIL
        checks.any { it.status == CheckStatus.WARN || it.status == CheckStatus.UNKNOWN } -> CheckStatus.WARN
        else -> CheckStatus.OK
    }
}
