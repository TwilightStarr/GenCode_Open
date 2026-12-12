package com.gencode.app.server.jobs

import com.gencode.app.core.api.FileChange
import com.gencode.app.core.api.GenCodeEvent
import com.gencode.app.core.api.JobDecision
import com.gencode.app.core.api.JobState
import com.gencode.app.core.api.SessionInfo
import com.gencode.app.core.api.SessionRunState
import com.gencode.app.core.api.SessionUsage
import com.gencode.app.core.api.TokenUsage
import com.gencode.app.server.proxy.FakeGateway
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class JobTrackerTest {
    private val repo = TempRepo.create()
    private val published = mutableListOf<GenCodeEvent>()
    private var cost = 0.10
    private val gateway = FakeGateway().apply {
        sessions = { listOf(SessionInfo("ses_1", directory = repo.dir.absolutePath), SessionInfo("ses_2", directory = "/yok/klasor")) }
        usage = { SessionUsage(it, cost = cost, tokens = TokenUsage(input = (cost * 10_000).toLong())) }
        diffs = { _, whole -> if (whole) emptyList() else listOf(FileChange("a.txt", "modified", 2, 1)) }
    }
    private var ids = 0
    private val store = InMemoryJobStore()
    private val tracker = JobTracker(
        store, gateway, CheckpointService(LocalShell()), publish = { published += it },
        clock = { 1_000L + ids }, newId = { "job_${++ids}" },
    )

    @After fun tearDown() { repo.dir.deleteRecursively() }

    private fun commitBase() {
        repo.write("a.txt", "bir\n")
        repo.git("add", "-A")
        repo.git("commit", "-q", "-m", "ilk")
    }

    private suspend fun finishRun(sid: String = "ses_1") {
        tracker.onEvent(GenCodeEvent.SessionState(sid, SessionRunState.BUSY))
        tracker.onEvent(GenCodeEvent.SessionState(sid, SessionRunState.IDLE))
    }

    @Test fun promptOpensJobWithCheckpointAndIdleSummarisesIt() = runBlocking {
        commitBase()
        val job = tracker.beforePrompt("ses_1", "Hatayı düzelt\nayrıntı\nüç\ndört")!!
        assertEquals(JobState.RUNNING, job.state)
        assertNotNull(job.checkpoint)
        assertEquals("Hatayı düzelt\nayrıntı\nüç", job.prompt)
        // Çalışırken gelen ikinci yönerge yeni iş açmaz.
        assertNull(tracker.beforePrompt("ses_1", "bir de şunu yap"))

        cost = 0.35
        finishRun()

        val done = tracker.get(job.id)
        assertEquals(JobState.DONE, done.state)
        assertEquals(1, done.files.size)
        assertEquals(2, done.additions)
        assertEquals(0.25, done.cost!!, 1e-9)
        assertEquals(2_500L, done.tokens)
        assertEquals(JobDecision.PENDING, done.decision)
        assertTrue(published.filterIsInstance<GenCodeEvent.JobUpdated>().any { it.job.state == JobState.DONE })
        assertEquals(done, store.jobs.single())
    }

    @Test fun idleBeforeBusyDoesNotFinish() = runBlocking {
        commitBase()
        val job = tracker.beforePrompt("ses_1", "x")!!
        tracker.onEvent(GenCodeEvent.SessionState("ses_1", SessionRunState.IDLE))
        assertEquals(JobState.RUNNING, tracker.get(job.id).state)
    }

    @Test fun checkpointFailureStillOpensJob() = runBlocking {
        val job = tracker.beforePrompt("ses_2", "x")!!
        assertNull(job.checkpoint)
        assertEquals("Proje klasörü bulunamadı.", job.checkpointError)
        finishRun("ses_2")
        try {
            tracker.rollback(job.id)
            fail("geri alma reddedilmeliydi")
        } catch (e: JobConflictException) {
            assertEquals("no_checkpoint", e.code)
        }
    }

    @Test fun failuresAndInterruptsCloseTheJob() = runBlocking {
        commitBase()
        val a = tracker.beforePrompt("ses_1", "x")!!
        tracker.onEvent(GenCodeEvent.SessionState("ses_1", SessionRunState.FAILED, message = "API anahtarı geçersiz"))
        assertEquals(JobState.FAILED, tracker.get(a.id).state)
        assertEquals("API anahtarı geçersiz", tracker.get(a.id).message)
        val b = tracker.beforePrompt("ses_1", "y")!!
        tracker.onEvent(GenCodeEvent.SessionState("ses_1", SessionRunState.INTERRUPTED, message = "user"))
        assertEquals(JobState.ABORTED, tracker.get(b.id).state)
    }

    @Test fun quotaFailureWaitsForFailoverResend() = runBlocking {
        commitBase()
        val failover = JobTracker(
            store, gateway, CheckpointService(LocalShell()), publish = {}, newId = { "job_f${++ids}" }, failoverEnabled = { true },
        )
        val job = failover.beforePrompt("ses_1", "x")!!
        failover.onEvent(GenCodeEvent.SessionState("ses_1", SessionRunState.BUSY))
        failover.onEvent(
            GenCodeEvent.SessionState("ses_1", SessionRunState.FAILED, message = "quota", errorKind = "provider.quota", errorStatus = 429),
        )
        assertEquals(JobState.RUNNING, failover.get(job.id).state)
        val entry = com.gencode.app.core.api.ModelEntry("google", "gemini")
        failover.onEvent(GenCodeEvent.ProviderSwitched("ses_1", entry, entry.copy(providerId = "groq"), "quota", "geçildi", resent = true))
        failover.onEvent(GenCodeEvent.SessionState("ses_1", SessionRunState.BUSY))
        failover.onEvent(GenCodeEvent.SessionState("ses_1", SessionRunState.IDLE))
        assertEquals(JobState.DONE, failover.get(job.id).state)
    }

    @Test fun approveAndRollback() = runBlocking {
        commitBase()
        val first = tracker.beforePrompt("ses_1", "birinci")!!
        try { tracker.approve(first.id); fail() } catch (e: JobConflictException) { assertEquals("job_running", e.code) }
        repo.write("a.txt", "birinci iş\n")
        finishRun()
        val second = tracker.beforePrompt("ses_1", "ikinci")!!
        repo.write("b.txt", "ikinci iş\n")
        finishRun()

        assertEquals(JobDecision.APPROVED, tracker.approve(second.id).decision)

        val (rolled, also) = tracker.rollback(first.id)
        assertEquals(JobDecision.ROLLED_BACK, rolled.decision)
        assertNotNull(rolled.undoCheckpoint)
        assertEquals(listOf(second.id), also)
        assertEquals(JobDecision.ROLLED_BACK, tracker.get(second.id).decision)
        assertEquals("bir\n", repo.read("a.txt"))
        assertTrue(!repo.exists("b.txt"))
        try { tracker.rollback(first.id); fail() } catch (e: JobConflictException) { assertEquals("rolled_back", e.code) }
        try { tracker.approve(first.id); fail() } catch (e: JobConflictException) { assertEquals("rolled_back", e.code) }
        assertEquals(listOf(second.id, first.id), tracker.list("ses_1").map { it.id })

        // Geri almayı geri al: iki işin değişiklikleri de döner, ikisi yeniden karar bekler.
        val (redone, back) = tracker.undoRollback(first.id)
        assertEquals(JobDecision.PENDING, redone.decision)
        assertEquals(listOf(second.id), back)
        assertEquals(JobDecision.PENDING, tracker.get(second.id).decision)
        assertEquals("birinci iş\n", repo.read("a.txt"))
        assertEquals("ikinci iş\n", repo.read("b.txt"))
        try { tracker.undoRollback(first.id); fail() } catch (e: JobConflictException) { assertEquals("not_rolled_back", e.code) }
    }

    @Test fun promptFailureClosesJob() = runBlocking {
        commitBase()
        val job = tracker.beforePrompt("ses_1", "x")!!
        tracker.promptFailed(job.id, "OpenCode kapalı")
        val j = tracker.get(job.id)
        assertEquals(JobState.FAILED, j.state)
        assertTrue(j.message!!.contains("OpenCode kapalı"))
        // Kapanan işten sonra yeni yönerge yeni iş açar.
        assertNotNull(tracker.beforePrompt("ses_1", "tekrar"))
    }

    @Test fun runningJobsFromPreviousLaunchAreMarkedAborted() = runBlocking {
        val old = InMemoryJobStore(listOf(com.gencode.app.core.api.AgentJob("job_old", "ses_1", state = JobState.RUNNING)))
        val t = JobTracker(old, gateway, null, publish = {})
        assertEquals(JobState.ABORTED, t.get("job_old").state)
        try { t.get("yok"); fail() } catch (_: JobNotFoundException) {}
    }
}
