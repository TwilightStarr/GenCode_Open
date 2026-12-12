package com.gencode.app.client.github

import com.gencode.app.client.github.data.GhComment
import com.gencode.app.client.github.data.GhOwner
import com.gencode.app.client.github.data.GitHubApi
import com.gencode.app.client.github.data.GitHubLogic
import com.gencode.app.client.github.data.GitHubTask
import com.gencode.app.client.github.data.GitHubUndo
import com.gencode.app.client.github.data.RunState
import com.gencode.app.client.github.data.TaskEventKind
import com.gencode.app.client.github.data.UndoStep
import java.time.Instant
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
import org.junit.Assert.assertTrue
import org.junit.Test

/** Geri alma planı, durum geçmişi ve geri almanın GitHub'a giden istekleri. */
class GitHubUndoTest {

    private val t0 = "2026-12-12T09:00:00Z"
    private val t0Millis = Instant.parse(t0).toEpochMilli()
    private fun at(s: Long) = Instant.parse(t0).plusSeconds(s).toString()

    private fun task(
        isPr: Boolean = false,
        runId: Long? = 5,
        state: RunState = RunState.RUNNING,
        prNumber: Int? = null,
        prBranch: String? = null,
    ) = GitHubTask(
        repo = "me/app", number = 7, title = "Hata", isPullRequest = isPr, instruction = "düzelt",
        commentId = 100, commentUrl = "https://github.com/me/app/issues/7#issuecomment-100", commentedAt = t0,
        runId = runId, runState = state, prNumber = prNumber, prUrl = prNumber?.let { "https://github.com/me/app/pull/$it" },
        prBranch = prBranch,
    )

    // ---- plan ----

    @Test fun planForRunningIssueTask() {
        assertEquals(
            listOf(UndoStep.CANCEL_RUN, UndoStep.DELETE_REPLIES, UndoStep.DELETE_COMMENT),
            GitHubLogic.undoPlan(task()),
        )
    }

    @Test fun planForFinishedIssueTaskWithPull() {
        val t = task(state = RunState.SUCCESS, prNumber = 9, prBranch = "opencode/issue7-1")
        assertEquals(
            listOf(UndoStep.DELETE_REPLIES, UndoStep.DELETE_COMMENT, UndoStep.CLOSE_PR, UndoStep.DELETE_BRANCH),
            GitHubLogic.undoPlan(t),
        )
        // PR zaten kapalıysa yalnızca dal silinir.
        assertEquals(
            listOf(UndoStep.DELETE_REPLIES, UndoStep.DELETE_COMMENT, UndoStep.DELETE_BRANCH),
            GitHubLogic.undoPlan(t, prOpen = false),
        )
    }

    @Test fun planNeverClosesUsersOwnPullOrForeignBranch() {
        val onPr = task(isPr = true, state = RunState.SUCCESS, prNumber = 7, prBranch = "feature/x")
        assertEquals(listOf(UndoStep.DELETE_REPLIES, UndoStep.DELETE_COMMENT), GitHubLogic.undoPlan(onPr))
        val foreignBranch = task(state = RunState.SUCCESS, prNumber = 9, prBranch = "main")
        assertFalse(UndoStep.DELETE_BRANCH in GitHubLogic.undoPlan(foreignBranch))
        assertTrue(GitHubLogic.undoPlan(task().copy(undone = true)).isEmpty())
    }

    @Test fun undoneTasksAreNotPolled() {
        assertTrue(GitHubLogic.needsPolling(task(), t0Millis + 1000))
        assertFalse(GitHubLogic.needsPolling(task().copy(undone = true), t0Millis + 1000))
    }

    // ---- geçmiş ----

    @Test fun transitionsAreRecordedOnce() {
        val waiting = task(runId = null, state = RunState.WAITING)
        val queued = waiting.copy(runId = 5)
        var t = GitHubLogic.withTransitions(waiting, queued, 1)
        assertEquals(listOf(TaskEventKind.RUN_QUEUED), t.events.map { it.kind })
        val running = t.copy(runState = RunState.RUNNING)
        t = GitHubLogic.withTransitions(t, running, 2)
        t = GitHubLogic.withTransitions(t, t, 3) // değişiklik yok
        val failed = t.copy(runState = RunState.FAILED, runConclusion = "timed_out")
        t = GitHubLogic.withTransitions(t, failed, 4)
        assertEquals(listOf(TaskEventKind.RUN_QUEUED, TaskEventKind.RUN_STARTED, TaskEventKind.RUN_FAILED), t.events.map { it.kind })
        assertEquals("timed_out", t.events.last().detail)
        assertEquals(listOf(1L, 2L, 4L), t.events.map { it.atMillis })
    }

    @Test fun pullFoundIsRecorded() {
        val before = task(state = RunState.SUCCESS)
        val after = before.copy(prNumber = 9, prUrl = "u")
        assertEquals("#9", GitHubLogic.withTransitions(before, after, 1).events.single { it.kind == TaskEventKind.PR_FOUND }.detail)
    }

    @Test fun historyIsCapped() {
        var t = task()
        repeat(GitHubLogic.MAX_EVENTS + 5) { t = GitHubLogic.addEvent(t, TaskEventKind.SENT, it.toLong()) }
        assertEquals(GitHubLogic.MAX_EVENTS, t.events.size)
        assertEquals((GitHubLogic.MAX_EVENTS + 4).toLong(), t.events.last().atMillis)
    }

    @Test fun onlyOpenCodeRepliesAfterTheCommentAreSelected() {
        fun c(id: Long, login: String, created: String, body: String = "x") =
            GhComment(id = id, htmlUrl = "u$id", createdAt = created, body = body, user = GhOwner(login))
        val comments = listOf(
            c(100, "me", t0), // kendi talimatımız
            c(101, "opencode-agent[bot]", at(30)),
            c(102, "someone", at(40)),
            c(103, "github-actions[bot]", at(50), "opencode finished: ..."),
            c(104, "github-actions[bot]", at(50), "CI passed"),
            c(105, "opencode-agent[bot]", at(-3600)), // önceki bir talimatın yanıtı
        )
        assertEquals(listOf(101L, 103L), GitHubLogic.openCodeReplies(comments, 100, t0).map { it.id })
    }

    @Test fun stepSymbols() {
        assertEquals("✓", GitHubLogic.stepSymbol("completed", "success"))
        assertEquals("✗", GitHubLogic.stepSymbol("completed", "failure"))
        assertEquals("⟳", GitHubLogic.stepSymbol("in_progress", null))
        assertEquals("·", GitHubLogic.stepSymbol("queued", null))
        assertEquals("–", GitHubLogic.stepSymbol("completed", "skipped"))
    }

    // ---- GitHub istekleri ----

    private class Reply(val code: Int, val body: String = "")

    private val calls = mutableListOf<String>()
    private val bodies = mutableListOf<String>()

    private fun api(route: (Request) -> Reply): GitHubApi {
        val client = OkHttpClient.Builder().addInterceptor(
            Interceptor { chain ->
                val req = chain.request()
                calls += "${req.method} ${req.url.encodedPath}"
                bodies += req.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }.orEmpty()
                val r = route(req)
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(r.code).message("x")
                    .body(r.body.toResponseBody("application/json".toMediaType())).build()
            },
        ).build()
        return GitHubApi(client, baseUrl = "https://api.example.test")
    }

    private val pullJson = """{"id":1,"number":9,"title":"t","html_url":"u","state":"open","head":{"ref":"opencode/issue7-1"},"created_at":"$t0"}"""

    @Test fun fullUndoOfIssueTask() = runBlocking {
        var clock = 1000L
        val gh = api { req ->
            val p = req.url.encodedPath
            when {
                req.method == "GET" && p == "/repos/me/app/pulls/9" -> Reply(200, pullJson)
                req.method == "GET" && p == "/repos/me/app/issues/7/comments" -> Reply(
                    200,
                    """[{"id":100,"html_url":"a","created_at":"$t0","user":{"login":"me"}},
                       {"id":101,"html_url":"b","created_at":"${at(20)}","user":{"login":"opencode-agent[bot]"}}]""",
                )
                req.method == "POST" && p == "/repos/me/app/actions/runs/5/cancel" -> Reply(202, "{}")
                req.method == "DELETE" && p.startsWith("/repos/me/app/issues/comments/") -> Reply(204)
                req.method == "PATCH" && p == "/repos/me/app/pulls/9" -> Reply(200, pullJson.replace("\"open\"", "\"closed\""))
                req.method == "DELETE" && p == "/repos/me/app/git/refs/heads/opencode/issue7-1" -> Reply(204)
                else -> Reply(500, "{}")
            }
        }
        val result = GitHubUndo(gh).undo("tok", "me", "app", task(prNumber = 9), clock = { clock++ })
        assertTrue(result.failures.toString(), result.failures.isEmpty())
        assertTrue(result.task.undone)
        assertEquals("opencode/issue7-1", result.task.prBranch)
        assertEquals(
            listOf(
                "GET /repos/me/app/pulls/9",
                "POST /repos/me/app/actions/runs/5/cancel",
                "GET /repos/me/app/issues/7/comments",
                "DELETE /repos/me/app/issues/comments/101",
                "DELETE /repos/me/app/issues/comments/100",
                "PATCH /repos/me/app/pulls/9",
                "DELETE /repos/me/app/git/refs/heads/opencode/issue7-1",
            ),
            calls,
        )
        assertEquals("""{"state":"closed"}""", bodies[5])
        assertEquals(
            listOf(
                TaskEventKind.UNDO_STARTED, TaskEventKind.RUN_CANCELLED, TaskEventKind.REPLIES_DELETED,
                TaskEventKind.COMMENT_DELETED, TaskEventKind.PR_CLOSED, TaskEventKind.BRANCH_DELETED, TaskEventKind.UNDO_DONE,
            ),
            result.task.events.map { it.kind },
        )
    }

    @Test fun alreadyFinishedOrDeletedIsNotAFailure() = runBlocking {
        val gh = api { req ->
            when {
                req.method == "POST" -> Reply(409, """{"message":"Cannot cancel a workflow run that is completed."}""")
                req.method == "GET" -> Reply(200, "[]")
                req.method == "DELETE" -> Reply(404, """{"message":"Not Found"}""")
                else -> Reply(500)
            }
        }
        val result = GitHubUndo(gh).undo("tok", "me", "app", task(), clock = { 1 })
        assertTrue(result.failures.isEmpty())
        assertTrue(result.task.undone)
        assertEquals("zaten bitmişti", result.task.events.single { it.kind == TaskEventKind.RUN_CANCELLED }.detail)
        assertEquals("zaten silinmişti", result.task.events.single { it.kind == TaskEventKind.COMMENT_DELETED }.detail)
    }

    @Test fun failedStepIsRecordedAndOthersStillRun() = runBlocking {
        val gh = api { req ->
            when {
                req.method == "POST" -> Reply(403, """{"message":"Resource not accessible by personal access token"}""")
                req.method == "GET" -> Reply(200, "[]")
                req.method == "DELETE" -> Reply(204)
                else -> Reply(500)
            }
        }
        val result = GitHubUndo(gh).undo("tok", "me", "app", task(), clock = { 1 })
        assertEquals(1, result.failures.size)
        assertTrue(result.failures.single().startsWith("Çalışma iptal edilemedi"))
        assertFalse("Başarısız adım varsa yeniden denenebilsin", result.task.undone)
        assertTrue(calls.contains("DELETE /repos/me/app/issues/comments/100"))
        assertTrue(result.task.events.any { it.kind == TaskEventKind.UNDO_STEP_FAILED })
    }

    @Test fun runJobsAreRead() = runBlocking {
        val gh = api {
            Reply(200, """{"total_count":1,"jobs":[{"id":1,"name":"opencode","status":"in_progress","steps":[
                {"name":"Checkout","number":1,"status":"completed","conclusion":"success"},
                {"name":"Run opencode","number":2,"status":"in_progress"}]}]}""")
        }
        val jobs = gh.runJobs("tok", "me", "app", 5)
        assertEquals("GET /repos/me/app/actions/runs/5/jobs", calls.single())
        assertEquals(listOf("Checkout", "Run opencode"), jobs.single().steps.map { it.name })
    }
}
