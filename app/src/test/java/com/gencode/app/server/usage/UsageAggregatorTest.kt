package com.gencode.app.server.usage

import com.gencode.app.core.api.ModelRef
import com.gencode.app.core.api.SessionInfo
import com.gencode.app.core.api.TokenUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageAggregatorTest {
    private fun s(id: String, model: ModelRef?, cost: Double?, tokens: Long, updated: Long) =
        SessionInfo(id, model = model, cost = cost, tokens = TokenUsage(input = tokens), createdAt = 0, updatedAt = updated)

    private val a = ModelRef("anthropic", "claude")
    private val g = ModelRef("google", "gemini")

    @Test
    fun groupsByModelAndSortsByCost() {
        val r = UsageAggregator.summarize(
            listOf(s("1", a, 0.5, 100, 10), s("2", g, 1.0, 50, 10), s("3", a, 0.25, 30, 10)),
            sinceMillis = 0,
        )
        assertEquals(1.75, r.totalCost, 1e-9)
        assertEquals(180L, r.totalTokens)
        assertEquals(3, r.sessionCount)
        assertEquals(listOf("gemini", "claude"), r.byModel.map { it.modelId })
        assertEquals(2, r.byModel[1].sessions)
        assertEquals(0.75, r.byModel[1].cost, 1e-9)
    }

    @Test
    fun filtersByPeriodAndSkipsIdleSessions() {
        val r = UsageAggregator.summarize(
            listOf(s("old", a, 3.0, 10, 5), s("new", a, 1.0, 10, 20), s("idle", g, null, 0, 30)),
            sinceMillis = 10,
        )
        assertEquals(1, r.sessionCount)
        assertEquals(1.0, r.totalCost, 1e-9)
        assertEquals(1, r.byModel.size)
    }

    @Test
    fun unknownModelAndDuplicatesAndTruncation() {
        val r = UsageAggregator.summarize(
            listOf(s("1", null, 0.1, 10, 1), s("1", null, 0.1, 10, 1)),
            sinceMillis = 0,
            truncated = true,
        )
        assertEquals(1, r.sessionCount)
        assertEquals(UsageAggregator.UNKNOWN, r.byModel.single().providerId)
        assertTrue(r.truncated)
        assertFalse(UsageAggregator.summarize(emptyList(), 0).truncated)
    }
}
