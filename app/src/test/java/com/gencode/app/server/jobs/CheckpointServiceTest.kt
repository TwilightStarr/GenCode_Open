package com.gencode.app.server.jobs

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Kontrol noktası betikleri gerçek git ile sınanır: kullanıcının dalı/index'i bozulmamalı, geri alma tam olmalı. */
class CheckpointServiceTest {
    private val repo = TempRepo.create()
    private val service = CheckpointService(LocalShell(), clock = { 42 })

    @After fun tearDown() { repo.dir.deleteRecursively() }

    private fun base() {
        repo.write("a.txt", "bir\n")
        repo.write("silinecek.txt", "x\n")
        repo.write(".gitignore", "build/\n")
        repo.git("add", "-A")
        repo.git("commit", "-q", "-m", "ilk")
    }

    @Test fun checkpointLeavesWorktreeAndIndexUntouched() = runBlocking {
        base()
        repo.write("a.txt", "bir\niki\n")
        repo.write("yeni-izlenmeyen.txt", "kullanıcının taslağı\n")
        repo.write("sahnelenmis.txt", "staged\n")
        repo.git("add", "sahnelenmis.txt")
        val before = repo.git("status", "--porcelain")
        val head = repo.git("rev-parse", "HEAD")

        val cp = service.create(repo.dir.absolutePath, "job_1")

        assertEquals(before, repo.git("status", "--porcelain"))
        assertEquals(head, cp.head)
        assertEquals("main", cp.branch)
        assertEquals(repo.dir.canonicalPath, java.io.File(cp.repoRoot).canonicalPath)
        assertEquals(42L, cp.createdAt)
        assertEquals(cp.commit, repo.git("rev-parse", "refs/gencode/checkpoints/job_1"))
        // Kayıt izlenmeyen dosyayı da içerir.
        assertEquals("kullanıcının taslağı", repo.git("show", "${cp.commit}:yeni-izlenmeyen.txt"))
        assertEquals("bir\niki", repo.git("show", "${cp.commit}:a.txt"))
    }

    @Test fun checkpointFromSubfolderFindsRepoRoot() = runBlocking {
        base()
        repo.write("alt/b.txt", "b\n")
        val cp = service.create(java.io.File(repo.dir, "alt").absolutePath, "job_2")
        assertEquals(repo.dir.canonicalPath, java.io.File(cp.repoRoot).canonicalPath)
    }

    @Test fun rollbackRevertsAllAgentChangesAndCommits() = runBlocking {
        base()
        repo.write("taslak.txt", "izlenmeyen\n")
        val cp = service.create(repo.dir.absolutePath, "job_3")
        // Ajan: dosya değiştirir, siler, yeni dosya açar, commit atar, sonra bir değişiklik daha yapar.
        repo.write("a.txt", "bozuldu\n")
        java.io.File(repo.dir, "silinecek.txt").delete()
        repo.write("ajan/yeni.kt", "fun x() = 1\n")
        repo.git("add", "-A")
        repo.git("commit", "-q", "-m", "ajan commit")
        repo.write("a.txt", "daha da bozuldu\n")
        repo.write("build/cikti.bin", "yok sayılan\n")

        val undo = service.rollback(cp, "undo_1")

        assertEquals("bir\n", repo.read("a.txt"))
        assertEquals("x\n", repo.read("silinecek.txt"))
        assertFalse(repo.exists("ajan/yeni.kt"))
        assertEquals("izlenmeyen\n", repo.read("taslak.txt"))
        assertEquals(cp.head, repo.git("rev-parse", "HEAD"))
        // Taslak yine izlenmeyen dosya; başka değişiklik yok (yok sayılan build/ dokunulmaz).
        assertEquals("?? taslak.txt", repo.git("status", "--porcelain"))
        assertTrue(repo.exists("build/cikti.bin"))
        // Geri almadan önceki hal güvenlik kaydında: ajanın commit'i ve son değişiklik kaybolmadı.
        assertEquals("daha da bozuldu", repo.git("show", "${undo.commit}:a.txt"))
        assertEquals("fun x() = 1", repo.git("show", "${undo.commit}:ajan/yeni.kt"))
        assertEquals("ajan commit", repo.git("log", "-1", "--format=%s", undo.head!!))
    }

    @Test fun rollingBackToUndoCheckpointRestoresAgentWork() = runBlocking {
        base()
        val cp = service.create(repo.dir.absolutePath, "job_4")
        repo.write("a.txt", "ajanın işi\n")
        repo.write("yeni.txt", "yeni\n")
        val undo = service.rollback(cp, "undo_2")
        assertEquals("bir\n", repo.read("a.txt"))
        service.rollback(undo, "undo_3")
        assertEquals("ajanın işi\n", repo.read("a.txt"))
        assertEquals("yeni\n", repo.read("yeni.txt"))
    }

    @Test fun worksInRepoWithoutCommits() = runBlocking {
        repo.write("a.txt", "ilk\n")
        val cp = service.create(repo.dir.absolutePath, "job_5")
        assertNull(cp.head)
        repo.write("a.txt", "değişti\n")
        repo.write("b.txt", "yeni\n")
        service.rollback(cp, "undo_4")
        assertEquals("ilk\n", repo.read("a.txt"))
        assertFalse(repo.exists("b.txt"))
    }

    @Test fun nonRepoFolderGivesClearError() = runBlocking {
        val plain = kotlin.io.path.createTempDirectory("gencode-plain").toFile()
        try {
            service.create(plain.absolutePath, "job_6")
            fail("hata bekleniyordu")
        } catch (e: CheckpointException) {
            assertEquals("not_repo", e.code)
        } finally {
            plain.deleteRecursively()
        }
    }

    @Test fun missingFolderGivesClearError() = runBlocking {
        try {
            service.create("/yok/boyle/bir/klasor", "job_7")
            fail("hata bekleniyordu")
        } catch (e: CheckpointException) {
            assertEquals("no_dir", e.code)
        }
    }

    @Test fun pathsWithQuotesAreEscaped() {
        val script = CheckpointScripts.create("/root/it's; rm -rf ~", "job_8")
        assertTrue(script.contains("cd -- '/root/it'\\''s; rm -rf ~'"))
    }

    @Test fun invalidIdAndCommitAreRejected() {
        try { CheckpointScripts.create("/root", "a b"); fail() } catch (_: IllegalArgumentException) {}
        val cp = com.gencode.app.core.api.Checkpoint("x", "HEAD; rm -rf /", null, null, "/root")
        try { CheckpointScripts.rollback(cp, "u"); fail() } catch (_: IllegalArgumentException) {}
    }

    @Test fun parsesSnapshotOutput() {
        val sha = "a".repeat(40)
        val cp = CheckpointScripts.parseSnapshot(
            com.gencode.app.server.git.GitExec(0, "uyarı\nGENCODE_OK\t$sha\t\t/root/p\t\n", ""), "id", 7,
        )
        assertEquals(sha, cp.commit)
        assertNull(cp.head)
        assertNull(cp.branch)
        assertEquals("/root/p", cp.repoRoot)
        assertNotNull(cp)
    }
}
