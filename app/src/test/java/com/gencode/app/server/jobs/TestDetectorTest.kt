package com.gencode.app.server.jobs

import com.gencode.app.core.api.GenCodeEvent
import com.gencode.app.core.api.HistoryEntry
import com.gencode.app.core.api.TestOutcome
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TestDetectorTest {

    @Test fun recognisesCommonTestCommands() {
        listOf(
            "./gradlew :app:testDebugUnitTest", "gradle test", "npm test", "npm run test:unit", "pnpm test", "yarn test",
            "pytest -q", "python -m pytest tests/", "go test ./...", "cargo test", "cd app && npx jest", "mvn -q verify",
            "make test",
        ).forEach { assertTrue(it, TestDetector.isTestCommand(it)) }
        listOf("ls -la", "git status", "cat test.txt", "npm install", "echo testing").forEach {
            assertFalse(it, TestDetector.isTestCommand(it))
        }
    }

    @Test fun judgesOutput() {
        assertEquals(TestOutcome.PASSED, TestDetector.judge("pytest", true, "==== 12 passed in 0.3s ====").outcome)
        assertEquals("==== 12 passed in 0.3s ====", TestDetector.judge("pytest", true, "x\n==== 12 passed in 0.3s ====").summary)
        assertEquals(TestOutcome.FAILED, TestDetector.judge("pytest", true, "==== 1 failed, 11 passed ====").outcome)
        assertEquals(TestOutcome.PASSED, TestDetector.judge("pytest", true, "==== 0 failed, 3 passed ====").outcome)
        assertEquals(TestOutcome.FAILED, TestDetector.judge("./gradlew test", true, "...\nBUILD FAILED in 3s").outcome)
        assertEquals(TestOutcome.PASSED, TestDetector.judge("./gradlew test", true, "BUILD SUCCESSFUL in 9s").outcome)
        assertEquals(TestOutcome.FAILED, TestDetector.judge("go test ./...", false, "").outcome)
        assertEquals(TestOutcome.FAILED, TestDetector.judge("cargo test", true, "test result: FAILED. 1 passed; 2 failed").outcome)
    }

    @Test fun readsOnlyTheLastTurnAndTheLastTestRun() {
        fun call(id: String, cmd: String) =
            HistoryEntry.Event(GenCodeEvent.ToolCalled("s", "m", id, "bash", buildJsonObject { put("command", JsonPrimitive(cmd)) }))
        fun done(id: String, out: String) = HistoryEntry.Event(GenCodeEvent.ToolFinished("s", "m", id, "bash", true, out))
        val entries = listOf(
            HistoryEntry.User("u1", "önceki"),
            call("t0", "npm test"), done("t0", "Tests: 3 failed"),
            HistoryEntry.User("u2", "düzelt"),
            call("t1", "npm test"), done("t1", "Tests: 1 failed, 2 passed"),
            call("t2", "ls"), done("t2", "a b"),
            call("t3", "npm test"), done("t3", "Tests: 3 passed, 3 total"),
        )
        val r = TestDetector.fromHistory(entries)
        assertEquals(TestOutcome.PASSED, r.outcome)
        assertEquals("npm test", r.command)
        assertEquals("Tests: 3 passed, 3 total", r.summary)
        assertEquals(TestOutcome.NONE, TestDetector.fromHistory(listOf(HistoryEntry.User("u", "x"), call("a", "ls"), done("a", ""))).outcome)
    }
}
