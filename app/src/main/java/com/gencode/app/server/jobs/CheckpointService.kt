package com.gencode.app.server.jobs

import com.gencode.app.core.api.Checkpoint
import com.gencode.app.server.git.GitExec

/**
 * Tek bir bash betiği çalıştırır. Üretimde Termux üzerinden proot Ubuntu içinde ([TermuxShellRunner]), testlerde
 * yerel bash. Kontrol noktası birkaç git komutundan oluşur; hepsi tek çağrıda çalışsın diye betik kullanılır
 * (Termux'a her gidiş yaklaşık bir saniye sürer).
 */
fun interface ShellRunner {
    suspend fun sh(script: String, timeoutMs: Long): GitExec
}

/** Kontrol noktası alınamadı / geri dönülemedi. [message] kullanıcıya gösterilebilir. */
class CheckpointException(val code: String, override val message: String, val detail: String? = null) : RuntimeException(message)

/**
 * İşten önce projenin anlık kaydını alır ve gerekirse ona geri döner.
 *
 * Kayıt, geçici bir index dosyasıyla (`GIT_INDEX_FILE`) alınır: kullanıcının dalı, sahnelediği değişiklikler ve
 * çalışma ağacı değişmez. Commit `refs/gencode/checkpoints/<id>` altında saklanır (git gc silmesin diye).
 */
class CheckpointService(
    private val shell: ShellRunner,
    private val clock: () -> Long = System::currentTimeMillis,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {

    /** [dir] git deposu değilse `not_repo` koduyla [CheckpointException] fırlatır. */
    suspend fun create(dir: String, id: String): Checkpoint {
        val r = shell.sh(CheckpointScripts.create(dir, id), timeoutMs)
        return CheckpointScripts.parseSnapshot(r, id, clock())
    }

    /**
     * Projeyi [cp] anına döndürür. Önce şimdiki hali [undoId] adıyla kaydeder ve onu döndürür: geri alma da geri
     * alınabilir. Ajanın açtığı commit'ler varsa dal [Checkpoint.head]'e geri sarılır (commit'ler güvenlik kaydında
     * kalır).
     */
    suspend fun rollback(cp: Checkpoint, undoId: String): Checkpoint {
        val r = shell.sh(CheckpointScripts.rollback(cp, undoId), timeoutMs)
        val undo = CheckpointScripts.parseSnapshot(r, undoId, clock())
        if (r.stdout.lineSequence().none { it.trim() == CheckpointScripts.DONE }) {
            throw CheckpointException("rollback_failed", "Geri alınamadı: ${CheckpointScripts.firstError(r)}", r.combined)
        }
        return undo
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 60_000L
    }
}

/** Saf betik üreticileri ve çıktı ayrıştırıcıları (birim testinde gerçek git ile doğrulanır). */
internal object CheckpointScripts {
    const val OK = "GENCODE_OK"
    const val ERR = "GENCODE_ERR"
    const val DONE = "GENCODE_DONE"
    const val REF_PREFIX = "refs/gencode/checkpoints/"

    private val ID = Regex("^[A-Za-z0-9_-]{1,64}$")
    private val SHA = Regex("^[0-9a-f]{40,64}$")

    fun q(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun checkId(id: String) = require(ID.matches(id)) { "Geçersiz kontrol noktası kimliği: $id" }

    /** Çalışma ağacının anlık kaydını alan bash işlevi; başarıda `GENCODE_OK<TAB>commit<TAB>head<TAB>kök<TAB>dal` yazar. */
    private val SNAPSHOT_FN = """
        gencode_snap() {
          gd=${'$'}(git rev-parse --absolute-git-dir)
          tmp="${'$'}gd/gencode-index-${'$'}1"
          rm -f "${'$'}tmp"
          if [ -f "${'$'}gd/index" ]; then cp "${'$'}gd/index" "${'$'}tmp"; fi
          head=${'$'}(git rev-parse -q --verify 'HEAD^{commit}' || true)
          GIT_INDEX_FILE="${'$'}tmp" git add -A
          tree=${'$'}(GIT_INDEX_FILE="${'$'}tmp" git write-tree)
          rm -f "${'$'}tmp"
          if [ -n "${'$'}head" ]; then
            c=${'$'}(git -c user.name=GenCode -c user.email=gencode@localhost commit-tree "${'$'}tree" -p "${'$'}head" -m "GenCode kontrol noktası ${'$'}1")
          else
            c=${'$'}(git -c user.name=GenCode -c user.email=gencode@localhost commit-tree "${'$'}tree" -m "GenCode kontrol noktası ${'$'}1")
          fi
          git update-ref "$REF_PREFIX${'$'}1" "${'$'}c"
          branch=${'$'}(git symbolic-ref -q --short HEAD || true)
          printf '$OK\t%s\t%s\t%s\t%s\n' "${'$'}c" "${'$'}head" "${'$'}(pwd)" "${'$'}branch"
        }
    """.trimIndent()

    private fun prelude(dir: String) = """
        export GIT_TERMINAL_PROMPT=0 LC_ALL=C
        command -v git >/dev/null 2>&1 || { echo "$ERR git_missing"; exit 0; }
        cd -- ${q(dir)} 2>/dev/null || { echo "$ERR no_dir"; exit 0; }
        git rev-parse --is-inside-work-tree >/dev/null 2>&1 || { echo "$ERR not_repo"; exit 0; }
        cd -- "${'$'}(git rev-parse --show-toplevel)"
        set -e
    """.trimIndent()

    fun create(dir: String, id: String): String {
        checkId(id)
        return listOf(prelude(dir), SNAPSHOT_FN, "gencode_snap ${q(id)}").joinToString("\n")
    }

    fun rollback(cp: Checkpoint, undoId: String): String {
        checkId(undoId)
        require(SHA.matches(cp.commit)) { "Geçersiz commit: ${cp.commit}" }
        cp.head?.let { require(SHA.matches(it)) { "Geçersiz HEAD: $it" } }
        val target = q(cp.commit)
        val resetHead = cp.head?.let { h ->
            """
            cur=${'$'}(git rev-parse -q --verify 'HEAD^{commit}' || true)
            if [ "${'$'}cur" != ${q(h)} ]; then git reset -q --soft ${q(h)}; fi
            """.trimIndent()
        }.orEmpty()
        return listOf(
            prelude(cp.repoRoot),
            SNAPSHOT_FN,
            "git cat-file -e $target'^{commit}' 2>/dev/null || { echo \"$ERR missing_checkpoint\"; exit 0; }",
            "gencode_snap ${q(undoId)}",
            resetHead,
            // Yeni dosyalar da izlensin ki restore onları silebilsin; sonra index HEAD'e döner (izlenmeyenler yine izlenmez).
            "git add -A",
            "git restore --source=$target --staged --worktree -- .",
            "if git rev-parse -q --verify HEAD >/dev/null; then git reset -q; else git rm -r -q --cached . >/dev/null 2>&1 || true; fi",
            "echo $DONE",
        ).filter { it.isNotEmpty() }.joinToString("\n")
    }

    fun parseSnapshot(r: GitExec, id: String, now: Long): Checkpoint {
        val lines = r.stdout.lineSequence().map { it.trimEnd('\r') }
        lines.firstOrNull { it.startsWith("$ERR ") }?.let { line ->
            val code = line.removePrefix("$ERR ").trim()
            throw CheckpointException(code, messageFor(code), r.combined)
        }
        val ok = lines.firstOrNull { it.startsWith("$OK\t") }
            ?: throw CheckpointException("checkpoint_failed", "Kontrol noktası alınamadı: ${firstError(r)}", r.combined)
        val parts = ok.split('\t')
        val commit = parts.getOrNull(1).orEmpty()
        if (!SHA.matches(commit)) throw CheckpointException("checkpoint_failed", "Kontrol noktası alınamadı.", r.combined)
        return Checkpoint(
            id = id,
            commit = commit,
            head = parts.getOrNull(2)?.takeIf { SHA.matches(it) },
            repoRoot = parts.getOrNull(3).orEmpty(),
            branch = parts.getOrNull(4)?.takeIf { it.isNotBlank() },
            createdAt = now,
        )
    }

    fun messageFor(code: String) = when (code) {
        "git_missing" -> "Sunucuda git kurulu değil (Ubuntu'da: apt install git)."
        "no_dir" -> "Proje klasörü bulunamadı."
        "not_repo" -> "Proje klasörü bir git deposu değil; kontrol noktası alınmadı."
        "missing_checkpoint" -> "Kontrol noktası depoda bulunamadı (silinmiş olabilir)."
        else -> "Kontrol noktası işlemi başarısız oldu ($code)."
    }

    fun firstError(r: GitExec): String =
        r.stderr.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("fatal:") || it.startsWith("error:") }
            ?: r.combined.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
            ?: "çıkış kodu ${r.exitCode}"
}
