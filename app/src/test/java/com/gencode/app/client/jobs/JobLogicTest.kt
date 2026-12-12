package com.gencode.app.client.jobs

import com.gencode.app.client.jobs.data.JobLogic
import com.gencode.app.core.api.AgentJob
import com.gencode.app.core.api.Checkpoint
import com.gencode.app.core.api.GenCodeEvent
import com.gencode.app.core.api.GenCodeJson
import com.gencode.app.core.api.JobDecision
import com.gencode.app.core.api.JobState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JobLogicTest {
    private fun job(id: String, at: Long, state: JobState = JobState.DONE, decision: JobDecision = JobDecision.PENDING, root: String? = "/root/p") =
        AgentJob(id, "ses", startedAt = at, state = state, decision = decision, checkpoint = root?.let { Checkpoint("c$id", "a".repeat(40), repoRoot = it) })

    @Test fun cardShowsRunningOrUndecidedLastJob() {
        assertNull(JobLogic.cardJob(emptyList()))
        assertEquals("b", JobLogic.cardJob(listOf(job("a", 1), job("b", 2, JobState.RUNNING)))?.id)
        assertEquals("b", JobLogic.cardJob(listOf(job("a", 1), job("b", 2)))?.id)
        assertNull(JobLogic.cardJob(listOf(job("a", 1), job("b", 2, decision = JobDecision.APPROVED))))
        assertNull(JobLogic.cardJob(listOf(job("b", 2, decision = JobDecision.ROLLED_BACK), job("a", 1))))
    }

    @Test fun upsertKeepsNewestFirst() {
        val list = JobLogic.upsert(JobLogic.upsert(emptyList(), job("a", 1)), job("b", 2))
        assertEquals(listOf("b", "a"), list.map { it.id })
        val updated = JobLogic.upsert(list, job("a", 1, decision = JobDecision.APPROVED))
        assertEquals(listOf("b", "a"), updated.map { it.id })
        assertEquals(JobDecision.APPROVED, updated[1].decision)
    }

    @Test fun laterJobsInSameRepo() {
        val all = listOf(job("a", 1), job("b", 2), job("c", 3, root = "/root/baska"), job("d", 4, decision = JobDecision.ROLLED_BACK))
        assertEquals(listOf("b"), JobLogic.laterJobs(all, all[0]).map { it.id })
        assertEquals(emptyList<AgentJob>(), JobLogic.laterJobs(all, job("x", 0, root = null)))
    }

    @Test fun formatting() {
        assertEquals("$0.012", JobLogic.formatCost(0.0123))
        assertEquals("$0.0040", JobLogic.formatCost(0.004))
        assertNull(JobLogic.formatCost(0.0))
        assertEquals("18.4k", JobLogic.formatTokens(18_400))
        assertEquals("950", JobLogic.formatTokens(950))
        assertEquals(65L, JobLogic.durationSeconds(AgentJob("x", "s", startedAt = 1_000, finishedAt = 66_000), 0))
    }

    @Test fun jobEventRoundTrips() {
        val e: GenCodeEvent = GenCodeEvent.JobUpdated(job("a", 1))
        val text = GenCodeJson.instance.encodeToString(GenCodeEvent.serializer(), e)
        val back = GenCodeJson.instance.decodeFromString(GenCodeEvent.serializer(), text) as GenCodeEvent.JobUpdated
        assertEquals("ses", back.sessionId)
        assertEquals(e, back)
        assert(text.contains("\"type\":\"job.updated\""))
    }
}
