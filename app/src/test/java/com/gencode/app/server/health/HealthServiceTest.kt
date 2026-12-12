package com.gencode.app.server.health

import com.gencode.app.core.api.AvailableModel
import com.gencode.app.core.api.CheckStatus
import com.gencode.app.core.api.GenCodeJson
import com.gencode.app.core.api.HealthActionResponse
import com.gencode.app.core.api.HealthFix
import com.gencode.app.core.api.HealthReport
import com.gencode.app.server.api.ApiDeps
import com.gencode.app.server.api.OpenCodeSnapshot
import com.gencode.app.server.api.gencodeModule
import com.gencode.app.server.git.GitExec
import com.gencode.app.server.jobs.ShellRunner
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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthServiceTest {
    private val scripts = mutableListOf<String>()
    private fun shell(out: (String) -> String) = ShellRunner { script, _ -> scripts += script; GitExec(0, out(script), "") }

    private val healthyProbe = """
        GIT_VERSION git version 2.43.0
        GIT_NAME Tuğra
        GIT_EMAIL t@example.com
        SSH_KEY yes
        CRED_HELPER
    """.trimIndent()

    @Test fun allGreen() = runBlocking {
        val s = HealthService({ OpenCodeSnapshot(true, null) }, { listOf(AvailableModel("google", "g1"), AvailableModel("groq", "l")) }, shell { healthyProbe })
        val r = s.report()
        assertEquals(listOf("opencode", "models", "git", "git_identity", "git_auth"), r.checks.map { it.id })
        assertTrue(r.checks.all { it.status == CheckStatus.OK })
        assertEquals("2 sağlayıcı, 2 model kullanılabilir.", r.checks[1].detail)
        assertEquals("Tuğra <t@example.com>", r.checks[3].detail)
    }

    @Test fun problemsComeWithFixes() = runBlocking {
        val down = HealthService({ OpenCodeSnapshot(false, null) }, { error("kapalı") }, shell { "GIT_MISSING\n" })
        val r = down.report().checks.associateBy { it.id }
        assertEquals(CheckStatus.FAIL, r.getValue("opencode").status)
        assertEquals(HealthFix.RESTART_OPENCODE, r.getValue("opencode").fixAction)
        assertEquals(CheckStatus.UNKNOWN, r.getValue("models").status)
        assertEquals(HealthFix.INSTALL_GIT, r.getValue("git").fixAction)

        val noModels = HealthService({ OpenCodeSnapshot(true, null) }, { emptyList() }, shell { "GIT_VERSION git version 2\nGIT_NAME\nGIT_EMAIL\n" })
        val m = noModels.report().checks.associateBy { it.id }
        assertEquals(HealthFix.OPEN_MODELS, m.getValue("models").fixAction)
        assertEquals(CheckStatus.WARN, m.getValue("git_identity").status)
        assertEquals(HealthFix.GIT_IDENTITY, m.getValue("git_identity").fixAction)
        assertEquals(CheckStatus.WARN, m.getValue("git_auth").status)
    }

    @Test fun gitIdentityIsValidatedAndQuoted() = runBlocking {
        val s = HealthService({ OpenCodeSnapshot(true, null) }, { emptyList() }, shell { "DONE\n" })
        assertTrue(s.setGitIdentity(" Ad'ı Soyad ", "a@b.co").ok)
        assertTrue(scripts.last().contains("user.name 'Ad'\\''ı Soyad'"))
        try { s.setGitIdentity("x", "eposta-degil"); throw AssertionError() } catch (_: HealthInputException) {}
        try { s.setGitIdentity("", "a@b.co"); throw AssertionError() } catch (_: HealthInputException) {}
        val missing = HealthService({ OpenCodeSnapshot(true, null) }, { emptyList() }, shell { "GIT_MISSING\n" })
        assertFalse(missing.setGitIdentity("x", "a@b.co").ok)
    }

    @Test fun routes() = testApplication {
        val service = HealthService({ OpenCodeSnapshot(true, null) }, { emptyList() }, shell { if ("apt-get" in it) "git version 2.43.0\nGIT_OK\n" else healthyProbe })
        application {
            gencodeModule(ApiDeps(token = "t", version = "v", deviceName = "d", startedAtMillis = 0, snapshot = { OpenCodeSnapshot(true, null) }, health = service))
        }
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/health/checks").status)
        val report = GenCodeJson.instance.decodeFromString(
            HealthReport.serializer(),
            client.get("/api/health/checks") { header(HttpHeaders.Authorization, "Bearer t") }.bodyAsText(),
        )
        assertEquals(5, report.checks.size)
        val bad = client.post("/api/health/git-identity") {
            header(HttpHeaders.Authorization, "Bearer t")
            contentType(ContentType.Application.Json)
            setBody("""{"name":"x","email":"yok"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        val install = client.post("/api/health/install-git") { header(HttpHeaders.Authorization, "Bearer t") }
        val body = GenCodeJson.instance.decodeFromString(HealthActionResponse.serializer(), install.bodyAsText())
        assertTrue(body.ok)
        assertEquals("git version 2.43.0", body.output)
    }

    @Test fun probeRunsInRealBash() = runBlocking {
        // Betiğin sözdizimi gerçek bash'te doğrulanır (bu makinede git kurulu).
        val local = ShellRunner { script, _ ->
            val p = ProcessBuilder("bash", "-c", script).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            GitExec(p.exitValue(), out, p.errorStream.bufferedReader().readText())
        }
        val r = HealthService({ OpenCodeSnapshot(true, null) }, { emptyList() }, local).report().checks.associateBy { it.id }
        assertEquals(CheckStatus.OK, r.getValue("git").status)
        assertTrue(r.getValue("git").detail!!.startsWith("git version"))
    }
}
