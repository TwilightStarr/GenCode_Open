package com.gencode.app.client.github.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/** GitHub görevlerinin Android'den bağımsız (birim test edilen) kuralları. */
object GitHubLogic {

    /** OpenCode GitHub entegrasyonunun workflow dosyası (bkz. https://opencode.ai/docs/github/). */
    const val OPENCODE_WORKFLOW_PATH = ".github/workflows/opencode.yml"

    /**
     * Fine-grained token oluşturma sayfası; ad, açıklama, süre ve gereken izinler önceden doldurulur. Kullanıcıya
     * yalnızca repoları seçmek ve "Generate token"a basmak kalır. İzinler: Issues ve Pull requests yazma (talimat
     * yorumu, yorumu silme, PR kapatma), Actions yazma (çalışmayı iptal etme), Contents yazma (OpenCode'un açtığı
     * dalı silme). Metadata okuma kendiliğinden gelir.
     */
    const val NEW_TOKEN_URL = "https://github.com/settings/personal-access-tokens/new" +
        "?name=GenCode&description=GenCode%20kumanda%20(OpenCode%20talimatlari)&expires_in=90" +
        "&issues=write&pull_requests=write&actions=write&contents=write"

    const val OPENCODE_DOCS_URL = "https://opencode.ai/docs/github/"

    enum class TokenKind { FINE_GRAINED, CLASSIC, OAUTH, UNKNOWN }

    /** Yapıştırılan metni temizler: baştaki/sondaki boşluklar ve satır sonları atılır. */
    fun cleanToken(input: String): String = input.trim().filterNot { it.isWhitespace() }

    fun tokenKind(token: String): TokenKind = when {
        token.startsWith("github_pat_") -> TokenKind.FINE_GRAINED
        token.startsWith("ghp_") -> TokenKind.CLASSIC
        token.startsWith("gho_") || token.startsWith("ghu_") -> TokenKind.OAUTH
        else -> TokenKind.UNKNOWN
    }

    /** Repoda OpenCode workflow'unu bulur (`.yaml` uzantısı da kabul edilir). */
    fun findOpenCodeWorkflow(workflows: List<GhWorkflow>): GhWorkflow? =
        workflows.firstOrNull { it.path == OPENCODE_WORKFLOW_PATH }
            ?: workflows.firstOrNull { it.path == OPENCODE_WORKFLOW_PATH.removeSuffix(".yml") + ".yaml" }

    fun workflowStatus(workflows: List<GhWorkflow>): WorkflowStatus =
        findOpenCodeWorkflow(workflows)?.let { WorkflowStatus.Found(it, active = it.state == "active") }
            ?: WorkflowStatus.Missing

    /**
     * `Link` başlığındaki `rel="next"` adresi. Örnek:
     * `<https://api.github.com/user/repos?page=2>; rel="next", <...>; rel="last"`
     */
    fun nextPageUrl(linkHeader: String?): String? {
        if (linkHeader.isNullOrBlank()) return null
        return linkHeader.split(',').firstNotNullOfOrNull { part ->
            val segments = part.split(';').map { it.trim() }
            val url = segments.firstOrNull()?.takeIf { it.startsWith("<") && it.endsWith(">") }?.drop(1)?.dropLast(1)
            if (url != null && segments.drop(1).any { it == "rel=\"next\"" }) url else null
        }
    }

    private val expiryFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /** `github-authorization-token-expiration` başlığı (ör. `2027-03-01 12:00:00 UTC`) → epoch ms. */
    fun parseExpiry(header: String?): Long? {
        val text = header?.trim()?.removeSuffix("UTC")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            LocalDateTime.parse(text, expiryFormat).toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }
    }

    /** Son kullanma tarihine kalan tam gün (geçmişse negatif). */
    fun daysLeft(expiresAtMillis: Long, nowMillis: Long): Long =
        Math.floorDiv(expiresAtMillis - nowMillis, 86_400_000L)

    /** Repo listesi: önce en son push edilen. ISO-8601 metinler sözlük sırasıyla doğru sıralanır. */
    fun sortRepos(repos: List<GhRepo>): List<GhRepo> =
        repos.distinctBy { it.id }.sortedWith(compareByDescending<GhRepo> { it.pushedAt.orEmpty() }.thenBy { it.fullName.lowercase() })

    /** Hata kodunu kullanıcıya gösterilecek Türkçe metne çevirir. */
    fun errorMessage(status: Int, githubMessage: String?, rateLimitRemaining: String?, forRepo: Boolean): String = when {
        status == 401 -> "GitHub token'ı reddetti. Token geçersiz ya da süresi dolmuş olabilir."
        (status == 403 || status == 429) && rateLimitRemaining == "0" ->
            "GitHub istek sınırına ulaşıldı. Biraz sonra yeniden dene."
        status == 403 && forRepo -> "Token'ın bu repoda gereken izni yok."
        status == 403 -> "GitHub isteği reddetti${githubMessage?.let { ": $it" } ?: "."}"
        status == 404 && forRepo -> "Repo bulunamadı ya da token bu repoyu görmüyor."
        status >= 500 -> "GitHub şu an yanıt vermiyor (HTTP $status). Biraz sonra yeniden dene."
        else -> "GitHub hata döndürdü (HTTP $status)${githubMessage?.let { ": $it" } ?: "."}"
    }

    // ---- Talimat gönderme ve izleme ----

    /** OpenCode workflow'unu tetikleyen komut. */
    const val COMMAND = "/opencode"

    /** GitHub yorum gövdesi sınırı (65536 karakter). */
    const val MAX_COMMENT_LENGTH = 65_536

    /** Talimat yokken ya da çok uzunken null; aksi halde yoruma yazılacak metin: `/opencode <talimat>`. */
    fun instructionComment(instruction: String): String? {
        val text = instruction.trim()
        if (text.isEmpty()) return null
        // Kullanıcı komutu kendisi yazdıysa ikinci kez eklenmez.
        val withoutCommand = when {
            text == COMMAND || text == "/oc" -> return null
            text.startsWith("$COMMAND ") || text.startsWith("$COMMAND\n") -> text.removePrefix(COMMAND).trim()
            text.startsWith("/oc ") || text.startsWith("/oc\n") -> text.removePrefix("/oc").trim()
            else -> text
        }
        val body = "$COMMAND $withoutCommand"
        return body.takeIf { it.length <= MAX_COMMENT_LENGTH }
    }

    /** Actions çalışmasının durumunu dört kullanıcı durumuna indirger. */
    fun runState(run: GhWorkflowRun?): RunState = when {
        run == null -> RunState.WAITING
        run.status == "completed" -> if (run.conclusion == "success") RunState.SUCCESS else RunState.FAILED
        run.status == "in_progress" -> RunState.RUNNING
        else -> RunState.WAITING // queued, waiting, requested, pending
    }

    fun isTerminal(state: RunState): Boolean = state == RunState.SUCCESS || state == RunState.FAILED

    private fun instant(iso: String?): Instant? = iso?.let { runCatching { Instant.parse(it) }.getOrNull() }

    /** GitHub'ın `created` süzgecinde kullanılacak alt sınır: yorum zamanından [CLOCK_SKEW_SECONDS] önce. */
    fun runSearchSince(commentedAt: String): String? =
        instant(commentedAt)?.minusSeconds(CLOCK_SKEW_SECONDS)?.truncatedTo(ChronoUnit.SECONDS)?.toString()

    const val CLOCK_SKEW_SECONDS = 10L

    /**
     * Yorumun tetiklediği çalışmayı tahmin eder. GitHub çalışmayı yoruma bağlamaz: yorumdan (biraz saat kaymasıyla)
     * sonra başlayan en eski çalışma alınır. Komut içermeyen başka yorumlar da workflow'u tetikler ama `if` koşulu
     * yüzünden "skipped" biter; onlar atlanır. [claimed]: başka görevlerin zaten sahiplendiği çalışmalar.
     */
    fun matchRun(runs: List<GhWorkflowRun>, commentedAt: String, claimed: Set<Long> = emptySet()): GhWorkflowRun? {
        val since = instant(commentedAt)?.minusSeconds(CLOCK_SKEW_SECONDS) ?: return null
        return runs
            .filter { it.id !in claimed && it.conclusion != "skipped" }
            .mapNotNull { run -> instant(run.createdAt)?.let { run to it } }
            .filter { (_, created) -> !created.isBefore(since) }
            .minByOrNull { (_, created) -> created }
            ?.first
    }

    /** OpenCode'un dalları `opencode/` ile başlar; GitHub uygulaması da `opencode-agent[bot]` olarak açar. */
    fun isOpenCodePull(pr: GhPull): Boolean =
        pr.head?.ref?.startsWith("opencode/") == true || pr.user?.login?.startsWith("opencode") == true

    /**
     * Görevin sonucu olan PR. PR'a verilen talimatta OpenCode aynı PR'a commit atar: o PR'ın kendisidir.
     * Issue'da, yorumdan sonra açılan ve bu issue'ya bağlı (dal adında `issue<n>` ya da gövdede `#<n>`) ilk OpenCode PR'ı.
     */
    fun pullForTask(task: GitHubTask, pulls: List<GhPull>): GhPull? {
        if (task.isPullRequest) return null
        val since = instant(task.commentedAt)?.minusSeconds(CLOCK_SKEW_SECONDS) ?: return null
        val issueRef = Regex("#${task.number}(?!\\d)")
        val branchRef = Regex("issue-?${task.number}(?!\\d)")
        return pulls
            .filter { isOpenCodePull(it) }
            .filter { pr -> instant(pr.createdAt)?.isBefore(since) == false }
            .filter { pr -> pr.head?.ref?.let(branchRef::containsMatchIn) == true || pr.body?.let(issueRef::containsMatchIn) == true }
            .minByOrNull { it.createdAt }
    }

    /** Görevin izlenmesi bu süreden sonra bırakılır (çalışma hiç başlamadıysa ya da takıldıysa). */
    const val TRACK_LIMIT_MINUTES = 60L

    /** Görev hâlâ izlenmeli mi: çalışma bitmedi ya da bitti ama issue'dan açılacak PR henüz görünmedi. */
    fun needsPolling(task: GitHubTask, nowMillis: Long): Boolean {
        if (task.undone) return false
        val started = instant(task.commentedAt)?.toEpochMilli() ?: return false
        if (nowMillis - started > TRACK_LIMIT_MINUTES * 60_000) return false
        if (!isTerminal(task.runState)) return true
        // Başarılı çalışmadan sonra PR birkaç saniye geç listelenebilir.
        return task.runState == RunState.SUCCESS && !task.isPullRequest && task.prUrl == null &&
            nowMillis - started < PR_GRACE_MINUTES * 60_000
    }

    private const val PR_GRACE_MINUTES = 20L

    /** Yeni çalışma/PR bilgisiyle görevi günceller. Bilinen bir çalışma yeni listede yoksa eski bilgi korunur. */
    fun updateTask(task: GitHubTask, runs: List<GhWorkflowRun>, pulls: List<GhPull>, claimed: Set<Long>): GitHubTask {
        val run = task.runId?.let { id -> runs.firstOrNull { it.id == id } } ?: if (task.runId == null) matchRun(runs, task.commentedAt, claimed) else null
        var out = task
        if (run != null) {
            val state = runState(run)
            out = out.copy(
                runId = run.id,
                runUrl = run.htmlUrl,
                runState = state,
                runConclusion = if (state == RunState.FAILED) run.conclusion else null,
            )
        }
        if (out.prUrl == null) {
            pullForTask(out, pulls)?.let { out = out.copy(prNumber = it.number, prUrl = it.htmlUrl, prBranch = it.head?.ref) }
        }
        return out
    }

    // ---- Durum geçmişi ----

    /** Geçmişte en fazla bu kadar adım tutulur (en eskiler atılır). */
    const val MAX_EVENTS = 40

    fun addEvent(task: GitHubTask, kind: TaskEventKind, atMillis: Long, detail: String? = null): GitHubTask =
        task.copy(events = (task.events + TaskEvent(atMillis, kind, detail)).takeLast(MAX_EVENTS))

    /**
     * [old] → [new] arasındaki değişiklikleri geçmişe ekler: çalışma bulundu / başladı / bitti, PR bulundu.
     * Aynı durum iki kez yazılmaz.
     */
    fun withTransitions(old: GitHubTask, new: GitHubTask, nowMillis: Long): GitHubTask {
        var out = new
        if (old.runId == null && new.runId != null && new.runState == RunState.WAITING) {
            out = addEvent(out, TaskEventKind.RUN_QUEUED, nowMillis)
        }
        if (old.runState != new.runState || (old.runId == null && new.runId != null)) {
            val kind = when (new.runState) {
                RunState.WAITING -> null
                RunState.RUNNING -> TaskEventKind.RUN_STARTED
                RunState.SUCCESS -> TaskEventKind.RUN_SUCCEEDED
                RunState.FAILED -> TaskEventKind.RUN_FAILED
            }
            if (kind != null && out.events.none { it.kind == kind }) {
                out = addEvent(out, kind, nowMillis, if (kind == TaskEventKind.RUN_FAILED) new.runConclusion else null)
            }
        }
        if (old.prUrl == null && new.prUrl != null && !new.isPullRequest) {
            out = addEvent(out, TaskEventKind.PR_FOUND, nowMillis, new.prNumber?.let { "#$it" })
        }
        return out
    }

    // ---- Geri alma ----

    /**
     * Geri almada yapılacaklar. PR'a verilen talimatta PR kullanıcınındır: kapatılmaz, dalı silinmez (OpenCode'un o
     * dala attığı commit'ler kalır; bunu ekran ayrıca söyler). Issue'dan açılan OpenCode PR'ı kapatılır, `opencode/`
     * dalı silinir. [prOpen] PR'ın açık olup olmadığı (bilinmiyorsa null: kapatma denenir).
     */
    fun undoPlan(task: GitHubTask, prOpen: Boolean? = null): List<UndoStep> = buildList {
        if (task.undone) return@buildList
        if (task.runId != null && !isTerminal(task.runState)) add(UndoStep.CANCEL_RUN)
        add(UndoStep.DELETE_REPLIES)
        add(UndoStep.DELETE_COMMENT)
        if (!task.isPullRequest && task.prNumber != null) {
            if (prOpen != false) add(UndoStep.CLOSE_PR)
            if (task.prBranch == null || isOpenCodeBranch(task.prBranch)) add(UndoStep.DELETE_BRANCH)
        }
    }

    fun isOpenCodeBranch(ref: String): Boolean = ref.startsWith("opencode/")

    /**
     * OpenCode'un talimata yanıt olarak yazdığı yorumlar: [commentId]'den sonra, OpenCode botunun ya da OpenCode'dan
     * söz eden github-actions botunun yazdıkları. Kullanıcının ve başkalarının yorumlarına dokunulmaz.
     */
    fun openCodeReplies(comments: List<GhComment>, commentId: Long, commentedAt: String): List<GhComment> {
        val since = instant(commentedAt)?.minusSeconds(CLOCK_SKEW_SECONDS) ?: return emptyList()
        return comments.filter { c ->
            val login = c.user?.login.orEmpty()
            val byOpenCode = login.startsWith("opencode") ||
                (login == "github-actions[bot]" && c.body?.contains("opencode", ignoreCase = true) == true)
            c.id != commentId && byOpenCode && instant(c.createdAt)?.isBefore(since) == false
        }
    }

    /** Actions adımının kısa durumu: ✓, ✗, ⟳ (sürüyor), · (bekliyor), – (atlandı). */
    fun stepSymbol(status: String?, conclusion: String?): String = when {
        status == "completed" && conclusion == "success" -> "✓"
        status == "completed" && (conclusion == "skipped" || conclusion == "neutral") -> "–"
        status == "completed" && conclusion == "cancelled" -> "⊘"
        status == "completed" -> "✗"
        status == "in_progress" -> "⟳"
        else -> "·"
    }

    /** Gösterim için en fazla bu kadar görev saklanır (en yeni önce). */
    const val MAX_TASKS = 30

    // ---- Giriş (cihaz kodu) ----

    /** OAuth uygulaması (`Ov23li…`, eski `0123abcd…`) ya da GitHub App (`Iv1.…`, `Iv23…`) Client ID'si gibi mi. */
    fun isValidClientId(input: String): Boolean {
        val id = input.trim()
        return id.length in 16..40 && id.all { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }
    }

    /** Cihaz kodu hata kodunu kullanıcıya gösterilecek metne çevirir. */
    fun deviceErrorMessage(error: String): String = when (error) {
        "device_flow_disabled" ->
            "Bu OAuth uygulamasında cihaz kodu ile giriş kapalı. GitHub'da uygulamanın ayarlarında \"Enable Device Flow\" kutusunu işaretle."
        "incorrect_client_credentials" -> "Client ID yanlış. GitHub'daki OAuth uygulamasının Client ID'sini kontrol et."
        "expired_token" -> "Kodun süresi doldu. Yeniden dene."
        "access_denied" -> "Giriş GitHub'da reddedildi."
        else -> "GitHub girişi başarısız: $error"
    }

    /** `access_token` yanıtını yorumlar. GitHub bekleme durumlarını da HTTP 200 ile, `error` alanında bildirir. */
    fun devicePoll(accessToken: String?, error: String?, interval: Int?): DevicePoll = when {
        !accessToken.isNullOrBlank() -> DevicePoll.Token(accessToken)
        error == "authorization_pending" -> DevicePoll.Pending
        error == "slow_down" -> DevicePoll.SlowDown(interval ?: 10)
        error == "expired_token" || error == "token_expired" -> DevicePoll.Expired
        error == "access_denied" -> DevicePoll.Denied
        error != null -> DevicePoll.Failed(deviceErrorMessage(error))
        else -> DevicePoll.Failed("GitHub'ın yanıtı okunamadı.")
    }

    /** Kodun okunuşu: GitHub kodu `WDJB-MJHT` biçiminde verir; tire yoksa ortadan bölünür. */
    fun formatUserCode(code: String): String {
        val c = code.trim().uppercase()
        return if ('-' in c || c.length != 8) c else c.take(4) + "-" + c.drop(4)
    }
}
