package com.gencode.app.core.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Ajan işleri: kumandadan gönderilen her yönerge bir "iş"tir. Sunucu işten önce projenin git deposunda otomatik
 * bir kontrol noktası alır, iş bitince neyin değiştiğini, testlerin sonucunu ve maliyeti tek bir özette toplar.
 * Kullanıcı özeti onaylar ya da tek dokunuşla kontrol noktasına geri döner.
 */

/** İşin çalışma durumu. */
@Serializable
enum class JobState {
    @SerialName("running") RUNNING,
    @SerialName("done") DONE,
    @SerialName("failed") FAILED,
    @SerialName("aborted") ABORTED,
}

/** Kullanıcının iş hakkındaki kararı. */
@Serializable
enum class JobDecision {
    /** Henüz karar verilmedi. */
    @SerialName("pending") PENDING,
    @SerialName("approved") APPROVED,
    /** Kontrol noktasına geri dönüldü (ya da daha önceki bir işin geri alınması bu işi de geri aldı). */
    @SerialName("rolled_back") ROLLED_BACK,
}

/** Ajanın bu işte çalıştırdığı testlerin sonucu. */
@Serializable
enum class TestOutcome {
    @SerialName("passed") PASSED,
    @SerialName("failed") FAILED,
    /** Ajan test çalıştırmadı (ya da sonucu anlaşılamadı). */
    @SerialName("none") NONE,
}

@Serializable
data class JobTests(
    val outcome: TestOutcome = TestOutcome.NONE,
    /** Son çalıştırılan test komutu. */
    val command: String? = null,
    /** Çıktıdan özet satır (ör. "12 passed, 1 failed"). */
    val summary: String? = null,
)

/**
 * Projenin iş başlamadan önceki hali. [commit] çalışma ağacının tamamını (izlenmeyen dosyalar dahil, .gitignore
 * hariç) içeren ve `refs/gencode/checkpoints/<id>` altında saklanan commit'tir; kullanıcının dalına, sahnelemesine
 * (index) ve çalışma ağacına dokunulmadan alınır.
 */
@Serializable
data class Checkpoint(
    val id: String,
    val commit: String,
    /** Alındığı andaki HEAD; depoda henüz commit yoksa null. */
    val head: String? = null,
    val branch: String? = null,
    /** Deponun kök klasörü (sunucudaki yol). */
    val repoRoot: String,
    val createdAt: Long = 0,
)

@Serializable
data class JobFile(
    val path: String,
    /** `added`, `deleted` ya da `modified`. */
    val status: String = "modified",
    val additions: Int = 0,
    val deletions: Int = 0,
)

@Serializable
data class AgentJob(
    val id: String,
    val sessionId: String,
    /** Oturumun proje klasörü (biliniyorsa). */
    val directory: String? = null,
    /** Yönergenin ilk satırları (kısaltılmış). */
    val prompt: String = "",
    val state: JobState = JobState.RUNNING,
    val decision: JobDecision = JobDecision.PENDING,
    val startedAt: Long = 0,
    val finishedAt: Long? = null,
    /** İşten önce alınan kontrol noktası; alınamadıysa null ve neden [checkpointError]'da. */
    val checkpoint: Checkpoint? = null,
    val checkpointError: String? = null,
    /** Ajanın bu işte değiştirdiği dosyalar. */
    val files: List<JobFile> = emptyList(),
    val tests: JobTests = JobTests(),
    /** Bu işin maliyeti (USD) ve token harcaması (iş öncesi ile sonrası arasındaki fark). */
    val cost: Double? = null,
    val tokens: Long? = null,
    /** Hata / kesilme nedeni. */
    val message: String? = null,
    /** Geri almadan hemen önce alınan güvenlik kaydı: geri alma da geri alınabilsin diye. */
    val undoCheckpoint: Checkpoint? = null,
    /** Bu iş, daha önceki bir işin geri alınmasıyla birlikte geri alındıysa o işin kimliği. */
    val rolledBackBy: String? = null,
) {
    val additions: Int get() = files.sumOf { it.additions }
    val deletions: Int get() = files.sumOf { it.deletions }
    val canRollback: Boolean get() = checkpoint != null && state != JobState.RUNNING && decision != JobDecision.ROLLED_BACK

    /** Geri alma, kendi güvenlik kaydıyla geri alınabilir (birlikte geri alınan işler de döner). */
    val canUndoRollback: Boolean get() = decision == JobDecision.ROLLED_BACK && undoCheckpoint != null
}

@Serializable
data class JobListResponse(val jobs: List<AgentJob>)

@Serializable
data class JobActionResponse(
    val job: AgentJob,
    /** Kullanıcıya gösterilecek kısa sonuç. */
    val message: String,
    /** Geri almada birlikte geri alınan sonraki işlerin kimlikleri. */
    val alsoRolledBack: List<String> = emptyList(),
)
