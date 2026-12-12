package com.gencode.app.server.usage

import com.gencode.app.core.api.GenCodeJson
import com.gencode.app.core.api.ModelRef
import com.gencode.app.core.api.SessionInfo
import com.gencode.app.core.api.UsageSummary
import com.gencode.app.server.api.ApiDeps
import com.gencode.app.server.api.OpenCodeSnapshot
import com.gencode.app.server.api.gencodeModule
import com.gencode.app.server.proxy.FakeGateway
import com.gencode.app.server.proxy.FakeLauncher
import com.gencode.app.server.proxy.FakeSource
import com.gencode.app.server.proxy.OpenCodeEventHub
import com.gencode.app.server.proxy.OpenCodeSupervisor
import com.gencode.app.server.proxy.ProxyDeps
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageRoutesTest {
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private val gateway = FakeGateway().apply {
        sessions = {
            listOf(
                SessionInfo("ses_1", model = ModelRef("g", "gemini"), cost = 0.4, updatedAt = 100),
                SessionInfo("ses_2", model = ModelRef("g", "gemini"), cost = 0.1, updatedAt = 5),
            )
        }
    }
    private val supervisor = OpenCodeSupervisor(FakeLauncher(), scope)
    private val deps = ApiDeps(
        token = "t", version = "test", deviceName = "d", startedAtMillis = 0,
        snapshot = { OpenCodeSnapshot(true, null) },
        proxy = ProxyDeps(gateway, OpenCodeEventHub(FakeSource(), gateway, supervisor), supervisor),
    )

    @After fun tearDown() = scope.cancel()

    @Test fun summaryHonoursSinceAndValidates() = testApplication {
        application { gencodeModule(deps) }
        val r = client.get("/api/usage/summary?sinceMillis=50") { header(HttpHeaders.Authorization, "Bearer t") }
        assertEquals(HttpStatusCode.OK, r.status)
        val body = GenCodeJson.instance.decodeFromString(UsageSummary.serializer(), r.bodyAsText())
        assertEquals(1, body.sessionCount)
        assertEquals(0.4, body.totalCost, 1e-9)

        val all = GenCodeJson.instance.decodeFromString(
            UsageSummary.serializer(),
            client.get("/api/usage/summary") { header(HttpHeaders.Authorization, "Bearer t") }.bodyAsText(),
        )
        assertEquals(2, all.sessionCount)

        assertEquals(HttpStatusCode.BadRequest, client.get("/api/usage/summary?sinceMillis=-1") { header(HttpHeaders.Authorization, "Bearer t") }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/usage/summary").status)
    }
}
