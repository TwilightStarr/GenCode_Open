package com.gencode.app.client.models

import com.gencode.app.client.models.data.UsageLogic
import com.gencode.app.client.models.data.UsagePeriod
import com.gencode.app.core.api.ModelEntry
import com.gencode.app.core.api.ModelEntryState
import com.gencode.app.core.api.ModelStatus
import com.gencode.app.core.api.ModelUsage
import com.gencode.app.core.api.UsageSummary
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsageLogicTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private fun at(day: Int, hour: Int, minute: Int = 0) =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun quotaPeriodStartsAtLastResetHour() {
        assertEquals(at(12, 3), UsageLogic.periodStart(UsagePeriod.QUOTA, at(12, 10), resetHour = 3, zone = zone))
        assertEquals(at(11, 3), UsageLogic.periodStart(UsagePeriod.QUOTA, at(12, 2, 59), resetHour = 3, zone = zone))
        assertEquals(at(12, 3), UsageLogic.periodStart(UsagePeriod.QUOTA, at(12, 3), resetHour = 3, zone = zone))
    }

    @Test
    fun weekAndAllPeriods() {
        val now = at(12, 10)
        assertEquals(now - 7L * 24 * 60 * 60 * 1000, UsageLogic.periodStart(UsagePeriod.WEEK, now, 3, zone))
        assertEquals(0L, UsageLogic.periodStart(UsagePeriod.ALL, now, 3, zone))
    }

    @Test
    fun rowsScaleByCostAndCarryQuotaStatus() {
        val summary = UsageSummary(
            byModel = listOf(ModelUsage("g", "gemini", cost = 2.0, tokens = 10), ModelUsage("a", "claude", cost = 1.0, tokens = 99)),
        )
        val entries = listOf(
            ModelEntryState(ModelEntry("g", "gemini"), ModelStatus.READY, "G"),
            ModelEntryState(ModelEntry("g", "gemini", variant = "high"), ModelStatus.EXHAUSTED, "G", reopensAtMillis = 42),
        )
        val rows = UsageLogic.rows(summary, entries)
        assertEquals(1f, rows[0].fraction)
        assertEquals(0.5f, rows[1].fraction)
        assertEquals(ModelStatus.EXHAUSTED, rows[0].status)
        assertEquals(42L, rows[0].reopensAtMillis)
        assertNull(rows[1].status)
    }

    @Test
    fun rowsFallBackToTokensWithoutCost() {
        val rows = UsageLogic.rows(
            UsageSummary(byModel = listOf(ModelUsage("a", "x", tokens = 100), ModelUsage("a", "y", tokens = 25))),
            emptyList(),
        )
        assertEquals(0.25f, rows[1].fraction)
    }

    @Test
    fun formatting() {
        assertEquals("$0", UsageLogic.formatCost(0.0))
        assertEquals("$0.0050", UsageLogic.formatCost(0.005))
        assertEquals("$1.25", UsageLogic.formatCost(1.25))
        assertEquals("1.5k", UsageLogic.formatTokens(1500))
    }
}
