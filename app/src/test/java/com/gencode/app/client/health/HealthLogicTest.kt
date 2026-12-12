package com.gencode.app.client.health

import com.gencode.app.client.health.data.HealthLogic
import com.gencode.app.core.api.CheckStatus
import com.gencode.app.core.api.HealthCheck
import com.gencode.app.core.api.HealthFix
import org.junit.Assert.assertEquals
import org.junit.Test

class HealthLogicTest {
    private fun c(id: String, s: CheckStatus) = HealthCheck(id, id, s)

    @Test fun mergeOrdersByWizardSteps() {
        val merged = HealthLogic.merge(
            listOf(c("github", CheckStatus.OK)),
            listOf(c("git", CheckStatus.OK), c("opencode", CheckStatus.OK), c("extra", CheckStatus.OK)),
            listOf(c("connection", CheckStatus.OK)),
        )
        assertEquals(listOf("connection", "opencode", "git", "github", "extra"), merged.map { it.id })
    }

    @Test fun firstProblemAndOverall() {
        val list = listOf(c("connection", CheckStatus.OK), c("opencode", CheckStatus.OK), c("git", CheckStatus.WARN), c("github", CheckStatus.FAIL))
        assertEquals(2, HealthLogic.firstProblem(list))
        assertEquals(CheckStatus.FAIL, HealthLogic.overall(list))
        assertEquals(0, HealthLogic.firstProblem(list.take(2)))
        assertEquals(CheckStatus.OK, HealthLogic.overall(list.take(2)))
        assertEquals(CheckStatus.WARN, HealthLogic.overall(listOf(c("x", CheckStatus.UNKNOWN))))
        assertEquals(CheckStatus.UNKNOWN, HealthLogic.overall(emptyList()))
    }

    @Test fun githubChecks() {
        val day = 86_400_000L
        assertEquals(CheckStatus.OK, HealthLogic.githubOk("tugra", null, 0).status)
        assertEquals(CheckStatus.OK, HealthLogic.githubOk("tugra", 30 * day, 0).status)
        val soon = HealthLogic.githubOk("tugra", 3 * day, 0)
        assertEquals(CheckStatus.WARN, soon.status)
        assertEquals(HealthFix.OPEN_GITHUB, soon.fixAction)
        assertEquals(HealthFix.OPEN_GITHUB, HealthLogic.githubMissing().fixAction)
        assertEquals(CheckStatus.FAIL, HealthLogic.githubInvalid(null).status)
        assertEquals(HealthFix.OPEN_SERVERS, HealthLogic.connection(false, null, null).fixAction)
        assertEquals("Tablet sunucusuna bağlı.", HealthLogic.connection(true, "Tablet", null).detail)
    }
}
