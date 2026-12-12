package com.gencode.app.client.github

import com.gencode.app.client.github.data.DevicePoll
import com.gencode.app.client.github.data.GitHubAuth
import com.gencode.app.client.github.data.GitHubException
import com.gencode.app.client.github.data.GitHubLogic
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Cihaz kodu ile giriş ve token iptali; ağa çıkmadan, sahte GitHub yanıtlarıyla. */
class GitHubAuthTest {

    private class Reply(val code: Int, val body: String)

    private val requests = mutableListOf<Request>()
    private val bodies = mutableListOf<String>()

    private fun auth(route: (Request) -> Reply): GitHubAuth {
        val client = OkHttpClient.Builder().addInterceptor(
            Interceptor { chain ->
                val req = chain.request()
                requests += req
                bodies += req.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }.orEmpty()
                val r = route(req)
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(r.code).message("x")
                    .body(r.body.toResponseBody("application/json".toMediaType())).build()
            },
        ).build()
        return GitHubAuth(client, webBaseUrl = "https://web.example.test", apiBaseUrl = "https://api.example.test")
    }

    @Test fun startRequestsCodeWithClientIdAndScope() = runBlocking {
        val gh = auth {
            Reply(200, """{"device_code":"dev123","user_code":"WDJB-MJHT","verification_uri":"https://github.com/login/device","expires_in":900,"interval":5}""")
        }
        val code = gh.startDeviceLogin("Ov23liABCDEFGHIJ")
        assertEquals("dev123", code.deviceCode)
        assertEquals("WDJB-MJHT", code.userCode)
        assertEquals(5, code.interval)
        val req = requests.single()
        assertEquals("/login/device/code", req.url.encodedPath)
        assertEquals("POST", req.method)
        assertEquals("application/json", req.header("Accept"))
        assertNull("Cihaz kodu isteğinde token gönderilmez", req.header("Authorization"))
        assertEquals("client_id=Ov23liABCDEFGHIJ&scope=repo", bodies.single())
    }

    @Test fun startReportsDisabledDeviceFlow() = runBlocking {
        val gh = auth { Reply(200, """{"error":"device_flow_disabled","error_description":"x"}""") }
        try {
            gh.startDeviceLogin("Ov23liABCDEFGHIJ")
            fail()
        } catch (e: GitHubException) {
            assertTrue(e.userMessage.contains("Enable Device Flow"))
        }
    }

    @Test fun pollMapsGitHubAnswers() = runBlocking {
        var next = """{"error":"authorization_pending"}"""
        val gh = auth { Reply(200, next) }
        assertEquals(DevicePoll.Pending, gh.pollDeviceLogin("cid", "dev"))
        assertEquals(
            "client_id=cid&device_code=dev&grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Adevice_code",
            bodies.last(),
        )
        assertEquals("/login/oauth/access_token", requests.last().url.encodedPath)

        next = """{"error":"slow_down","interval":10}"""
        assertEquals(DevicePoll.SlowDown(10), gh.pollDeviceLogin("cid", "dev"))
        next = """{"error":"expired_token"}"""
        assertEquals(DevicePoll.Expired, gh.pollDeviceLogin("cid", "dev"))
        next = """{"error":"access_denied"}"""
        assertEquals(DevicePoll.Denied, gh.pollDeviceLogin("cid", "dev"))
        next = """{"access_token":"gho_abc","token_type":"bearer","scope":"repo"}"""
        assertEquals(DevicePoll.Token("gho_abc"), gh.pollDeviceLogin("cid", "dev"))
    }

    @Test fun pollNetworkErrorIsUserFacing() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { throw java.io.IOException("down") }.build()
        val gh = GitHubAuth(client, webBaseUrl = "https://web.example.test")
        try {
            gh.pollDeviceLogin("cid", "dev")
            fail()
        } catch (e: GitHubException) {
            assertEquals(0, e.status)
        }
    }

    @Test fun revokeSendsTokenUnauthenticated() = runBlocking {
        val gh = auth { Reply(202, "") }
        gh.revoke("gho_secret")
        val req = requests.single()
        assertEquals("/credentials/revoke", req.url.encodedPath)
        assertEquals("POST", req.method)
        assertNull("GitHub kimlik doğrulamalı iptal isteğini 403 ile reddeder", req.header("Authorization"))
        assertEquals("""{"credentials":["gho_secret"]}""", bodies.single())
    }

    @Test fun revokeFailureIsReported() = runBlocking {
        val gh = auth { Reply(422, """{"message":"Validation Failed"}""") }
        try {
            gh.revoke("gho_secret")
            fail()
        } catch (e: GitHubException) {
            assertEquals(422, e.status)
            assertFalse(e.userMessage.contains("gho_secret"))
        }
    }

    @Test fun logicHelpers() {
        assertTrue(GitHubLogic.isValidClientId("Ov23liABCDEFGHIJKLMN"))
        assertTrue(GitHubLogic.isValidClientId(" Iv1.0123456789abcdef "))
        assertFalse(GitHubLogic.isValidClientId("kısa"))
        assertFalse(GitHubLogic.isValidClientId("Ov23li ABCDEFGHIJKLMN"))
        assertEquals("WDJB-MJHT", GitHubLogic.formatUserCode("wdjbmjht"))
        assertEquals("WDJB-MJHT", GitHubLogic.formatUserCode("WDJB-MJHT"))
        assertEquals(GitHubLogic.TokenKind.OAUTH, GitHubLogic.tokenKind("gho_x"))
        assertTrue(GitHubLogic.devicePoll(null, "weird", null) is DevicePoll.Failed)
        assertTrue(GitHubLogic.devicePoll(null, null, null) is DevicePoll.Failed)
    }

    @Test fun tokenTemplateHasNeededPermissions() {
        val url = GitHubLogic.NEW_TOKEN_URL
        listOf("issues=write", "pull_requests=write", "actions=write", "contents=write", "name=GenCode").forEach {
            assertTrue(it, url.contains(it))
        }
        assertTrue(url.startsWith("https://github.com/settings/personal-access-tokens/new?"))
    }
}
