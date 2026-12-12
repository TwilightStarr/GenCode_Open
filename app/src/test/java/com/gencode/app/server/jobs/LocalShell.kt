package com.gencode.app.server.jobs

import com.gencode.app.server.git.GitExec
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Betiği bu makinedeki bash ile çalıştırır (CI'da ve geliştirici makinesinde git kuruludur). */
class LocalShell : ShellRunner {
    override suspend fun sh(script: String, timeoutMs: Long): GitExec = withContext(Dispatchers.IO) {
        val p = ProcessBuilder("bash", "-c", script).apply {
            environment()["GIT_CONFIG_NOSYSTEM"] = "1"
            environment()["HOME"] = System.getProperty("java.io.tmpdir")
        }.start()
        val out = p.inputStream.bufferedReader().readText()
        val err = p.errorStream.bufferedReader().readText()
        p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        GitExec(p.exitValue(), out, err)
    }
}

/** Test deposu: komutları yerel git ile çalıştırır. */
class TempRepo(val dir: File) {
    fun git(vararg args: String): String {
        val p = ProcessBuilder(listOf("git", "-c", "user.name=Test", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false") + args)
            .directory(dir).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "git ${args.joinToString(" ")} başarısız: $out" }
        return out.trim()
    }

    fun write(path: String, text: String) = File(dir, path).apply { parentFile.mkdirs() }.writeText(text)
    fun read(path: String): String? = File(dir, path).takeIf { it.exists() }?.readText()
    fun exists(path: String) = File(dir, path).exists()

    companion object {
        fun create(): TempRepo {
            val d = kotlin.io.path.createTempDirectory("gencode-cp").toFile()
            return TempRepo(d).apply { git("init", "-q", "-b", "main") }
        }
    }
}
