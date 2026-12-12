package com.gencode.app.server.health

import com.gencode.app.core.api.AvailableModel
import com.gencode.app.core.api.CheckStatus
import com.gencode.app.core.api.HealthActionResponse
import com.gencode.app.core.api.HealthCheck
import com.gencode.app.core.api.HealthFix
import com.gencode.app.core.api.HealthReport
import com.gencode.app.server.api.OpenCodeSnapshot
import com.gencode.app.server.jobs.CheckpointException
import com.gencode.app.server.jobs.CheckpointScripts
import com.gencode.app.server.jobs.ShellRunner
import kotlinx.coroutines.CancellationException

/** Kullanıcıya gösterilecek doğrulama hatası (400). */
class HealthInputException(override val message: String) : RuntimeException(message)

/**
 * Sunucu tarafı sağlık kontrolleri: OpenCode çalışıyor mu, model sağlayıcısı bağlı mı, Ubuntu'da git kurulu ve
 * kimliği ayarlı mı, push için kimlik bilgisi var mı. Kurulum sihirbazı aynı kontrolleri adım adım kullanır ve
 * git kurulumu / kimliği gibi düzeltmeleri buradan tek dokunuşla yapar.
 */
class HealthService(
    private val snapshot: suspend () -> OpenCodeSnapshot,
    /** OpenCode'un kullanılabilir modelleri; proxy yoksa null döner, OpenCode kapalıysa istisna fırlatır. */
    private val models: suspend () -> List<AvailableModel>?,
    /** Git kontrolleri için betik çalıştırıcı (Termux / proot). Null ise git kontrolleri "bilinmiyor" olur. */
    private val shell: ShellRunner?,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    suspend fun report(): HealthReport {
        val checks = ArrayList<HealthCheck>()
        val running = safe { snapshot().running } ?: false
        checks += if (running) {
            HealthCheck("opencode", "OpenCode", CheckStatus.OK, "Sunucuda çalışıyor.")
        } else {
            HealthCheck(
                "opencode", "OpenCode", CheckStatus.FAIL, "Sunucuda çalışmıyor.",
                fix = "OpenCode'u yeniden başlat. Olmazsa sunucudaki GenCode'da kurulum adımlarını kontrol et.",
                fixAction = HealthFix.RESTART_OPENCODE,
            )
        }
        checks += modelsCheck(running)
        checks += gitChecks()
        return HealthReport(checks, clock())
    }

    private suspend fun modelsCheck(running: Boolean): HealthCheck {
        val title = "Model sağlayıcısı"
        if (!running) return HealthCheck("models", title, CheckStatus.UNKNOWN, "OpenCode kapalı olduğu için okunamadı.")
        val list = try {
            models()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return HealthCheck("models", title, CheckStatus.UNKNOWN, "Okunamadı: ${e.message ?: e.javaClass.simpleName}")
        } ?: return HealthCheck("models", title, CheckStatus.UNKNOWN, "Bu sunucuda model listesi yok.")
        if (list.isEmpty()) {
            return HealthCheck(
                "models", title, CheckStatus.FAIL, "Hiçbir sağlayıcı bağlı değil.",
                fix = "Modeller sekmesinden bir sağlayıcı için API anahtarı gir (ör. Gemini, OpenRouter, Groq).",
                fixAction = HealthFix.OPEN_MODELS,
            )
        }
        val providers = list.map { it.providerId }.distinct()
        return HealthCheck("models", title, CheckStatus.OK, "${providers.size} sağlayıcı, ${list.size} model kullanılabilir.")
    }

    private suspend fun gitChecks(): List<HealthCheck> {
        val sh = shell ?: return listOf(HealthCheck("git", "Git", CheckStatus.UNKNOWN, "Bu sunucuda git kontrolü yok."))
        val out = try {
            sh.sh(PROBE, PROBE_TIMEOUT_MS).stdout
        } catch (e: CancellationException) {
            throw e
        } catch (e: CheckpointException) {
            return listOf(HealthCheck("git", "Git", CheckStatus.UNKNOWN, e.message))
        } catch (e: Exception) {
            return listOf(HealthCheck("git", "Git", CheckStatus.UNKNOWN, "Kontrol edilemedi: ${e.message ?: e.javaClass.simpleName}"))
        }
        return parseProbe(out)
    }

    /** Git kullanıcı adı ve e-postasını (global) ayarlar. */
    suspend fun setGitIdentity(name: String, email: String): HealthActionResponse {
        val n = name.trim()
        val e = email.trim()
        if (n.isEmpty() || n.length > 100 || n.any { it.isISOControl() }) throw HealthInputException("Ad 1-100 karakter olmalı.")
        if (!EMAIL.matches(e)) throw HealthInputException("Geçerli bir e-posta adresi yaz.")
        val sh = shell ?: throw HealthInputException("Bu sunucuda git ayarı yapılamıyor.")
        val r = sh.sh(
            "export LC_ALL=C; command -v git >/dev/null 2>&1 || { echo GIT_MISSING; exit 0; }\n" +
                "git config --global user.name ${CheckpointScripts.q(n)} && git config --global user.email ${CheckpointScripts.q(e)} && echo DONE",
            PROBE_TIMEOUT_MS,
        )
        return when {
            "GIT_MISSING" in r.stdout -> HealthActionResponse(false, "Önce git'i kur.", r.combined)
            "DONE" in r.stdout -> HealthActionResponse(true, "Git kimliği ayarlandı: $n <$e>")
            else -> HealthActionResponse(false, "Git kimliği ayarlanamadı.", r.combined.take(2_000))
        }
    }

    /** Ubuntu'ya (proot) git kurar: `apt-get install -y git`. Birkaç dakika sürebilir. */
    suspend fun installGit(): HealthActionResponse {
        val sh = shell ?: throw HealthInputException("Bu sunucuda kurulum yapılamıyor.")
        val r = sh.sh(INSTALL, INSTALL_TIMEOUT_MS)
        return if ("GIT_OK" in r.stdout) {
            HealthActionResponse(true, "Git kuruldu.", r.stdout.lineSequence().firstOrNull { it.startsWith("git version") })
        } else {
            HealthActionResponse(false, "Git kurulamadı. Sunucuda Termux'ta şunu dene: proot-distro login ubuntu -- apt install git", r.combined.takeLast(2_000))
        }
    }

    private suspend fun <T> safe(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        const val PROBE_TIMEOUT_MS = 30_000L
        const val INSTALL_TIMEOUT_MS = 600_000L
        private val EMAIL = Regex("^[^\\s@]{1,64}@[^\\s@]{1,190}\\.[^\\s@]{1,30}$")

        internal val PROBE = """
            export LC_ALL=C
            if ! command -v git >/dev/null 2>&1; then echo "GIT_MISSING"; exit 0; fi
            echo "GIT_VERSION ${'$'}(git --version)"
            echo "GIT_NAME ${'$'}(git config --global user.name || true)"
            echo "GIT_EMAIL ${'$'}(git config --global user.email || true)"
            if ls "${'$'}HOME"/.ssh/id_* >/dev/null 2>&1; then echo "SSH_KEY yes"; fi
            echo "CRED_HELPER ${'$'}(git config --global credential.helper || true)"
            if [ -s "${'$'}HOME/.git-credentials" ]; then echo "GIT_CREDENTIALS yes"; fi
            if command -v gh >/dev/null 2>&1 && gh auth status >/dev/null 2>&1; then echo "GH_AUTH yes"; fi
        """.trimIndent()

        internal val INSTALL = """
            export DEBIAN_FRONTEND=noninteractive LC_ALL=C
            if ! command -v git >/dev/null 2>&1; then
              apt-get update -qq 2>&1 | tail -n 5
              apt-get install -y -qq git 2>&1 | tail -n 10
            fi
            if command -v git >/dev/null 2>&1; then git --version; echo GIT_OK; fi
        """.trimIndent()

        /** Saf: [PROBE] çıktısını kontrollere çevirir. */
        internal fun parseProbe(out: String): List<HealthCheck> {
            if (out.lines().any { it.trim() == "GIT_MISSING" }) {
                return listOf(
                    HealthCheck(
                        "git", "Git", CheckStatus.FAIL, "Sunucudaki Ubuntu'da git kurulu değil.",
                        fix = "Tek dokunuşla kur (apt install git).", fixAction = HealthFix.INSTALL_GIT,
                    ),
                )
            }
            fun value(key: String) = out.lineSequence().firstOrNull { it.startsWith("$key ") }?.removePrefix("$key ")?.trim().orEmpty()
            val version = value("GIT_VERSION").ifEmpty { null }
            val git = if (version != null) {
                HealthCheck("git", "Git", CheckStatus.OK, version)
            } else {
                HealthCheck("git", "Git", CheckStatus.UNKNOWN, "Git sürümü okunamadı.")
            }
            val name = value("GIT_NAME")
            val email = value("GIT_EMAIL")
            val identity = if (name.isNotEmpty() && email.isNotEmpty()) {
                HealthCheck("git_identity", "Git kimliği", CheckStatus.OK, "$name <$email>")
            } else {
                HealthCheck(
                    "git_identity", "Git kimliği", CheckStatus.WARN, "Kullanıcı adı ya da e-posta ayarlı değil; commit atılamaz.",
                    fix = "Adını ve e-postanı gir.", fixAction = HealthFix.GIT_IDENTITY,
                )
            }
            val ways = buildList {
                if (value("SSH_KEY") == "yes") add("SSH anahtarı")
                if (value("GIT_CREDENTIALS") == "yes" || value("CRED_HELPER").isNotEmpty()) add("kimlik bilgisi kaydedici")
                if (value("GH_AUTH") == "yes") add("gh oturumu")
            }
            val auth = if (ways.isNotEmpty()) {
                HealthCheck("git_auth", "Push için kimlik", CheckStatus.OK, ways.joinToString(", "))
            } else {
                HealthCheck(
                    "git_auth", "Push için kimlik", CheckStatus.WARN, "Sunucuda SSH anahtarı ya da kayıtlı kimlik yok; push/pull yapılamaz.",
                    fix = "Sunucuda bir kez SSH anahtarı oluşturup GitHub'a ekle (ssh-keygen) ya da git credential.helper ayarla.",
                )
            }
            return listOf(git, identity, auth)
        }
    }
}
