package com.gencode.app.server.jobs

import com.gencode.app.core.api.GenCodeJson
import com.gencode.app.core.api.JobActionResponse
import com.gencode.app.core.api.JobDecision
import com.gencode.app.core.api.JobListResponse
import com.gencode.app.core.api.SessionInfo
import com.gencode.app.core.api.SessionRunState
import com.gencode.app.core.api.GenCodeEvent
import com.gencode.app.server.api.ApiDeps
import com.gencode.app.server.api.OpenCodeSnapshot
import com.gencode.app.server.api.gencodeModule
import com.gencode.app.server.proxy.FakeGateway
import com.gencode.app.server.proxy.FakeLauncher
import com.gencode.app.server.proxy.FakeSource
import com.gencode.app.server.proxy.OpenCodeEventHub
import com.gencode.app.server.proxy.OpenCodeSupervisor
import com.gencode.app.server.proxy.OpenCodeUnavailableException
import com.gencode.app.server.proxy.ProxyDeps
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JobRoutesTest {
    private val repo = TempRepo.create().apply {
        write("a.txt", "bir\n")
        git("add", "-A")
        git("commit", "-q", "-m", "ilk")
    }
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private val gateway = FakeGateway().apply { sessions = { listOf(SessionInfo("ses_1", directory = repo.dir.absolutePath)) } }
    private val supervisor = OpenCodeSupervisor(FakeLauncher(), scope)
    private val hub = OpenCodeEventHub(FakeSource(), gateway, supervisor)
    private var n = 0
    private val tracker = JobTracker(InMemoryJobStore(), gateway, CheckpointService(LocalShell()), hub::publish, newId = { "job_${++n}" })
    private val deps = ApiDeps(
        token = "t", version = "test", deviceName = "d", startedAtMillis = 0,
        snapshot = { OpenCodeSnapshot(true, null) },
        proxy = ProxyDeps(gateway, hub, supervisor, jobs = tracker),
    )

    @After fun tearDown() {
        scope.cancel()
        repo.dir.deleteRecursively()
    }

    private fun json() = GenCodeJson.instance

    @Test fun promptCreatesJobAndRollbackRestoresProject() = testApplication {
        application { gencodeModule(deps) }
        val sent = client.post("/api/sessions/ses_1/prompt") {
            header(HttpHeaders.Authorization, "Bearer t")
            contentType(ContentType.Application.Json)
            setBody("""{"text":"a.txt'yi değiştir"}""")
        }
        assertEquals(HttpStatusCode.Accepted, sent.status)
        val list = json().decodeFromString(JobListResponse.serializer(), client.get("/api/jobs?sessionId=ses_1") {
            header(HttpHeaders.Authorization, "Bearer t")
        }.bodyAsText())
        val job = list.jobs.single()
        assertTrue(job.checkpoint != null)

        // Çalışırken geri alma reddedilir.
        val busy = client.post("/api/jobs/${job.id}/rollback") { header(HttpHeaders.Authorization, "Bearer t") }
        assertEquals(HttpStatusCode.Conflict, busy.status)

        repo.write("a.txt", "ajan değiştirdi\n")
        tracker.onEvent(GenCodeEvent.SessionState("ses_1", SessionRunState.BUSY))
        tracker.onEvent(GenCodeEvent.SessionState("ses_1", SessionRunState.IDLE))

        val r = client.post("/api/jobs/${job.id}/rollback") { header(HttpHeaders.Authorization, "Bearer t") }
        assertEquals(HttpStatusCode.OK, r.status)
        val body = json().decodeFromString(JobActionResponse.serializer(), r.bodyAsText())
        assertEquals(JobDecision.ROLLED_BACK, body.job.decision)
        assertEquals("bir\n", repo.read("a.txt"))
    }

    @Test fun errorsAreClear() = testApplication {
        application { gencodeModule(deps) }
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/jobs").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/jobs/job_yok") { header(HttpHeaders.Authorization, "Bearer t") }.status)
        assertEquals(HttpStatusCode.BadRequest, client.post("/api/jobs/x.y/approve") { header(HttpHeaders.Authorization, "Bearer t") }.status)
    }

    @Test fun failedPromptClosesTheJob() = testApplication {
        application { gencodeModule(deps) }
        gateway.promptFailure = OpenCodeUnavailableException()
        val sent = client.post("/api/sessions/ses_1/prompt") {
            header(HttpHeaders.Authorization, "Bearer t")
            contentType(ContentType.Application.Json)
            setBody("""{"text":"x"}""")
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, sent.status)
        assertEquals(com.gencode.app.core.api.JobState.FAILED, tracker.list("ses_1").single().state)
    }
}
