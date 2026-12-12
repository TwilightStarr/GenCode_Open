package com.gencode.app.server.jobs

import com.gencode.app.core.api.AgentJob
import com.gencode.app.core.api.Checkpoint
import com.gencode.app.core.api.GenCodeEvent
import com.gencode.app.core.api.JobDecision
import com.gencode.app.core.api.JobFile
import com.gencode.app.core.api.JobState
import com.gencode.app.core.api.JobTests
import com.gencode.app.core.api.SessionRunState
import com.gencode.app.core.api.SessionUsage
import com.gencode.app.server.models.QuotaDetector
import com.gencode.app.server.proxy.OpenCodeGateway
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** İş bulunamadı (404) ya da işlem şu an yapılamaz (409). */
class JobNotFoundException(id: String) : RuntimeException("İş bulunamadı: $id")
class JobConflictException(val code: String, override val message: String) : RuntimeException(message)

/**
 * Ajan işlerini izler: her yönergeden önce kontrol noktası alır ([beforePrompt]), oturum boşa düşünce işi kapatıp
 * özetini çıkarır ([onEvent]), kullanıcının onayını ya da geri alma isteğini uygular.
 *
 * [com.gencode.app.server.team.TeamRelay] ile aynı yapıdadır: kayıtlar [store]'da, olaylar sırayla işlenir, her
 * değişiklik `job.updated` olayıyla kumandaya bildirilir.
 */
class JobTracker(
    private val store: JobStore,
    private val gateway: OpenCodeGateway,
    /** Null ise kontrol noktası alınmaz (iş yine izlenir ve özetlenir). */
    private val checkpoints: CheckpointService?,
    private val publish: (GenCodeEvent) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { "job_" + UUID.randomUUID().toString().replace("-", "").take(16) },
    /** Kota hatasında sağlayıcı geçişi yönergeyi yeniden gönderecek mi (o zaman hata işi bitirmez). */
    private val failoverEnabled: suspend () -> Boolean = { false },
    private val checkpointTimeoutMs: Long = 45_000,
    private val log: (String) -> Unit = {},
) {
    private val mutex = Mutex()
    private var jobs: MutableList<AgentJob>? = null

    /** Çalışan işlerin olay takibi (bellekte). */
    private class Track(val baseCost: Double?, val baseTokens: Long?) {
        var sawBusy = false
        var failoverPending = false
    }

    private val tracks = HashMap<String, Track>()

    private suspend fun all(): MutableList<AgentJob> {
        jobs?.let { return it }
        val loaded = store.load().map {
            // Uygulama kapanırken çalışan işler: sonucu bilinmiyor.
            if (it.state == JobState.RUNNING) it.copy(state = JobState.ABORTED, message = "Sunucu yeniden başladı; iş izlenemedi.") else it
        }.toMutableList()
        jobs = loaded
        return loaded
    }

    suspend fun list(sessionId: String? = null): List<AgentJob> = mutex.withLock {
        all().filter { sessionId == null || it.sessionId == sessionId }.reversed()
    }

    suspend fun get(id: String): AgentJob = mutex.withLock { all().firstOrNull { it.id == id } } ?: throw JobNotFoundException(id)

    /**
     * Yönerge gönderilmeden hemen önce çağrılır. Oturumda çalışan bir iş varsa (çalışırken yönlendirme / sıraya
     * ekleme) yeni iş açılmaz ve null döner. Kontrol noktası alınamazsa iş yine açılır, neden kaydedilir.
     */
    suspend fun beforePrompt(sessionId: String, text: String): AgentJob? {
        mutex.withLock { if (all().any { it.sessionId == sessionId && it.state == JobState.RUNNING }) return null }
        val directory = sessionDirectory(sessionId)
        val usage = safely { gateway.sessionUsage(sessionId) }
        val id = newId()
        var checkpoint: Checkpoint? = null
        var checkpointError: String? = null
        when {
            checkpoints == null -> checkpointError = "Kontrol noktası bu sunucuda kapalı."
            directory == null -> checkpointError = "Oturumun proje klasörü bilinmiyor; kontrol noktası alınmadı."
            else -> try {
                checkpoint = withTimeoutOrNull(checkpointTimeoutMs) { checkpoints.create(directory, id) }
                if (checkpoint == null) checkpointError = "Kontrol noktası zaman aşımına uğradı."
            } catch (e: CancellationException) {
                throw e
            } catch (e: CheckpointException) {
                checkpointError = e.message
                log("Kontrol noktası alınamadı ($sessionId): ${e.code} ${e.detail.orEmpty().take(200)}")
            } catch (e: Exception) {
                checkpointError = "Kontrol noktası alınamadı: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        val job = AgentJob(
            id = id,
            sessionId = sessionId,
            directory = directory,
            prompt = text.trim().lineSequence().take(3).joinToString("\n").take(MAX_PROMPT_CHARS),
            state = JobState.RUNNING,
            startedAt = clock(),
            checkpoint = checkpoint,
            checkpointError = checkpointError,
        )
        mutex.withLock {
            val list = all()
            // Kontrol noktası alınırken başka bir yönerge aynı oturumda iş açtıysa onu kullan.
            list.firstOrNull { it.sessionId == sessionId && it.state == JobState.RUNNING }?.let { return null }
            list += job
            tracks[job.id] = Track(usage?.cost, usage?.tokens?.total)
            trimAndSave(list)
        }
        publish(GenCodeEvent.JobUpdated(job))
        return job
    }

    /** Yönerge OpenCode'a iletilemediyse açılan iş geri çekilir. */
    suspend fun promptFailed(jobId: String, message: String) {
        finish(jobId, JobState.FAILED, "Yönerge gönderilemedi: $message", summarize = false)
    }

    /** OpenCode olaylarını sırayla işler (bkz. [com.gencode.app.server.proxy.launchJobTracker]). */
    suspend fun onEvent(event: GenCodeEvent) {
        val sid = event.sessionId ?: return
        val running = mutex.withLock { all().lastOrNull { it.sessionId == sid && it.state == JobState.RUNNING } } ?: return
        val track = mutex.withLock { tracks.getOrPut(running.id) { Track(null, null) } }
        when (event) {
            is GenCodeEvent.ToolStarted, is GenCodeEvent.ToolCalled, is GenCodeEvent.TextDelta -> track.sawBusy = true
            is GenCodeEvent.SessionState -> when (event.state) {
                SessionRunState.BUSY, SessionRunState.RETRYING -> {
                    track.sawBusy = true
                    if (event.state == SessionRunState.RETRYING && isQuota(event)) track.failoverPending = true
                }
                SessionRunState.IDLE -> if (track.sawBusy) finish(running.id, JobState.DONE, null)
                SessionRunState.FAILED -> {
                    if ((track.failoverPending || isQuota(event)) && failoverEnabled()) {
                        track.failoverPending = true // geçiş yönergeyi yeni modelle yeniden gönderecek
                    } else {
                        finish(running.id, JobState.FAILED, event.message ?: "Ajan hata verdi.")
                    }
                }
                SessionRunState.INTERRUPTED -> if (!track.failoverPending) finish(running.id, JobState.ABORTED, "İş durduruldu.")
            }
            is GenCodeEvent.ProviderSwitched -> if (event.resent) {
                track.failoverPending = false
                track.sawBusy = false
            } else {
                finish(running.id, JobState.FAILED, event.message)
            }
            is GenCodeEvent.ProvidersExhausted -> finish(running.id, JobState.FAILED, event.message)
            is GenCodeEvent.SessionDeleted -> finish(running.id, JobState.ABORTED, "Oturum silindi.", summarize = false)
            else -> Unit
        }
    }

    suspend fun approve(id: String): AgentJob {
        val job = update(id) { j ->
            if (j.state == JobState.RUNNING) throw JobConflictException("job_running", "İş hâlâ çalışıyor; bitince onaylayabilirsin.")
            if (j.decision == JobDecision.ROLLED_BACK) throw JobConflictException("rolled_back", "Bu iş geri alındı; onaylanamaz.")
            j.copy(decision = JobDecision.APPROVED)
        }
        publish(GenCodeEvent.JobUpdated(job))
        return job
    }

    /**
     * Projeyi işin kontrol noktasına döndürür. Aynı depoda bu işten sonra başlayan işlerin değişiklikleri de geri
     * alınır; onlar da [JobDecision.ROLLED_BACK] işaretlenir ve kimlikleri ikinci değerde döner.
     */
    suspend fun rollback(id: String): Pair<AgentJob, List<String>> {
        val service = checkpoints ?: throw JobConflictException("no_checkpoint", "Kontrol noktası bu sunucuda kapalı.")
        val job = get(id)
        val cp = job.checkpoint ?: throw JobConflictException("no_checkpoint", job.checkpointError ?: "Bu iş için kontrol noktası yok.")
        if (job.decision == JobDecision.ROLLED_BACK) throw JobConflictException("rolled_back", "Bu iş zaten geri alındı.")
        val later = mutex.withLock {
            all().filter { it.id != id && it.startedAt >= job.startedAt && it.checkpoint?.repoRoot == cp.repoRoot }
        }
        if (job.state == JobState.RUNNING || later.any { it.state == JobState.RUNNING }) {
            throw JobConflictException("job_running", "Bu projede çalışan bir iş var; önce onu durdur.")
        }
        val undo = try {
            service.rollback(cp, newId().replace("job_", "undo_"))
        } catch (e: CheckpointException) {
            throw JobConflictException(e.code, e.message)
        }
        val alsoIds = later.filter { it.decision != JobDecision.ROLLED_BACK }.map { it.id }
        val updated = mutex.withLock {
            val list = all()
            var result: AgentJob? = null
            for (i in list.indices) {
                val j = list[i]
                when {
                    j.id == id -> list[i] = j.copy(decision = JobDecision.ROLLED_BACK, undoCheckpoint = undo).also { result = it }
                    j.id in alsoIds -> list[i] = j.copy(decision = JobDecision.ROLLED_BACK, rolledBackBy = id)
                }
            }
            save(list)
            result ?: throw JobNotFoundException(id)
        }
        publish(GenCodeEvent.JobUpdated(updated))
        mutex.withLock { all().filter { it.id in alsoIds } }.forEach { publish(GenCodeEvent.JobUpdated(it)) }
        return updated to alsoIds
    }

    /**
     * Geri almayı geri alır: proje, geri almadan hemen önceki güvenlik kaydına döner. Bu iş ve onunla birlikte geri
     * alınan işler yeniden "karar bekliyor" olur. Dönüşten önce şimdiki hal de kaydedilir (kaybolan bir şey olmaz).
     */
    suspend fun undoRollback(id: String): Pair<AgentJob, List<String>> {
        val service = checkpoints ?: throw JobConflictException("no_checkpoint", "Kontrol noktası bu sunucuda kapalı.")
        val job = get(id)
        val undo = job.undoCheckpoint
        if (job.decision != JobDecision.ROLLED_BACK || undo == null) {
            throw JobConflictException("not_rolled_back", "Bu iş geri alınmadı; geri almayı geri alacak bir şey yok.")
        }
        val running = mutex.withLock { all().any { it.state == JobState.RUNNING && it.checkpoint?.repoRoot == undo.repoRoot } }
        if (running) throw JobConflictException("job_running", "Bu projede çalışan bir iş var; önce onu durdur.")
        try {
            service.rollback(undo, newId().replace("job_", "redo_"))
        } catch (e: CheckpointException) {
            throw JobConflictException(e.code, e.message)
        }
        val (updated, others) = mutex.withLock {
            val list = all()
            val also = ArrayList<AgentJob>()
            var result: AgentJob? = null
            for (i in list.indices) {
                val j = list[i]
                when {
                    j.id == id -> list[i] = j.copy(decision = JobDecision.PENDING, undoCheckpoint = null).also { result = it }
                    j.rolledBackBy == id -> list[i] = j.copy(decision = JobDecision.PENDING, rolledBackBy = null).also { also += it }
                }
            }
            save(list)
            (result ?: throw JobNotFoundException(id)) to also
        }
        publish(GenCodeEvent.JobUpdated(updated))
        others.forEach { publish(GenCodeEvent.JobUpdated(it)) }
        return updated to others.map { it.id }
    }

    // ---- iç ------------------------------------------------------------------------------------

    private suspend fun finish(id: String, state: JobState, message: String?, summarize: Boolean = true) {
        val track = mutex.withLock {
            val j = all().firstOrNull { it.id == id } ?: return
            if (j.state != JobState.RUNNING) return
            tracks.remove(id)
        }
        val job = mutex.withLock { all().first { it.id == id } }
        var files: List<JobFile> = emptyList()
        var tests = JobTests()
        var usage: SessionUsage? = null
        if (summarize) {
            files = safely { gateway.sessionDiff(job.sessionId, wholeSession = false) }.orEmpty()
                .map { JobFile(it.path, it.status, it.additions, it.deletions) }
            tests = safely { TestDetector.fromHistory(gateway.sessionHistory(job.sessionId, HISTORY_LIMIT).entries) } ?: JobTests()
            usage = safely { gateway.sessionUsage(job.sessionId) }
        }
        val cost = usage?.cost?.let { c -> track?.baseCost?.let { (c - it).coerceAtLeast(0.0) } ?: c }
        val tokens = usage?.tokens?.total?.let { t -> track?.baseTokens?.let { (t - it).coerceAtLeast(0) } ?: t }
        val done = update(id) { j ->
            if (j.state != JobState.RUNNING) j
            else j.copy(state = state, finishedAt = clock(), message = message, files = files, tests = tests, cost = cost, tokens = tokens)
        }
        publish(GenCodeEvent.JobUpdated(done))
    }

    private suspend fun update(id: String, change: (AgentJob) -> AgentJob): AgentJob = mutex.withLock {
        val list = all()
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) throw JobNotFoundException(id)
        val next = change(list[i])
        if (next != list[i]) {
            list[i] = next
            save(list)
        }
        next
    }

    private suspend fun trimAndSave(list: MutableList<AgentJob>) {
        while (list.size > MAX_JOBS) list.removeAt(0)
        save(list)
    }

    private suspend fun save(list: List<AgentJob>) {
        try {
            store.save(list.toList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("İş kayıtları yazılamadı: ${e.message}")
        }
    }

    private suspend fun sessionDirectory(sessionId: String): String? =
        safely { gateway.listSessions(limit = SESSION_LOOKUP_LIMIT).firstOrNull { it.id == sessionId }?.directory }
            ?.takeIf { it.startsWith("/") }

    private suspend fun <T> safely(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log("İş özeti için OpenCode okunamadı: ${e.message}")
        null
    }

    private fun isQuota(e: GenCodeEvent.SessionState) =
        QuotaDetector.classify(e.errorKind, e.message, e.errorStatus, e.retryAfterMs) != null

    companion object {
        const val MAX_JOBS = 200
        const val MAX_PROMPT_CHARS = 300
        private const val HISTORY_LIMIT = 60
        private const val SESSION_LOOKUP_LIMIT = 500
    }
}
