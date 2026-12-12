package com.gencode.app.server.jobs

import com.gencode.app.core.api.GenCodeEvent
import com.gencode.app.core.api.HistoryEntry
import com.gencode.app.core.api.JobTests
import com.gencode.app.core.api.TestOutcome
import kotlinx.serialization.json.JsonPrimitive

/**
 * Ajanın son turda çalıştırdığı test komutlarını bulur ve sonucunu çıktıdan çıkarır. Sezgiseldir: yaygın test
 * araçlarının (gradle, npm/yarn/pnpm, pytest, go, cargo, maven, jest, vitest...) komut ve çıktı biçimlerine bakar.
 */
internal object TestDetector {

    private val TEST_COMMAND = Regex(
        "(?i)(^|[\\s;&|/(])(" +
            "pytest|py\\.test|jest|vitest|mocha|rspec|phpunit|ctest|tox|nox|" +
            "go\\s+test|cargo\\s+test|dotnet\\s+test|swift\\s+test|mix\\s+test|" +
            "(npm|pnpm|yarn|bun)(\\s+run)?\\s+test\\S*|" +
            "\\S*gradlew?\\s+[^;&|]*\\btest\\w*|mvnw?\\s+[^;&|]*\\b(test|verify)\\b|" +
            "python3?\\s+-m\\s+(pytest|unittest)|make\\s+(test|check)" +
            ")",
    )

    private val FAIL_MARKERS = listOf(
        Regex("(?i)\\b[1-9]\\d*\\s+(failed|failing|failures?|errors?)\\b"),
        Regex("BUILD FAILED"),
        Regex("(?m)^FAIL(ED)?\\b"),
        Regex("(?i)tests? failed"),
        Regex("(?i)test result: FAILED"),
        Regex("(?i)exit (code|status):?\\s*[1-9]"),
        Regex("(?i)\\bAssertionError\\b"),
        Regex("(?m)^npm ERR!"),
    )

    private val PASS_MARKERS = listOf(
        Regex("(?i)\\b\\d+\\s+(passed|passing)\\b"),
        Regex("BUILD SUCCESSFUL"),
        Regex("(?m)^ok\\b"),
        Regex("(?m)^PASS\\b"),
        Regex("(?i)test result: ok"),
        Regex("(?i)all tests passed"),
        Regex("(?m)^OK( \\(|$)"),
        Regex("(?i)Tests:\\s+\\d+ passed"),
    )

    private val SUMMARY = Regex(
        "(?i)(\\d+\\s+(passed|failed|passing|failing|tests?|errors?)|BUILD (SUCCESSFUL|FAILED)|test result:|Tests:|Ran \\d+ tests?)",
    )

    fun isTestCommand(command: String): Boolean = TEST_COMMAND.containsMatchIn(command)

    /** [entries] oturum geçmişi (eskiden yeniye); yalnızca son kullanıcı yönergesinden sonrası incelenir. */
    fun fromHistory(entries: List<HistoryEntry>): JobTests {
        val lastUser = entries.indexOfLast { it is HistoryEntry.User }
        val turn = if (lastUser >= 0) entries.subList(lastUser + 1, entries.size) else entries
        val commands = HashMap<String, String>()
        var result: JobTests? = null
        for (entry in turn) {
            val e = (entry as? HistoryEntry.Event)?.event ?: continue
            when (e) {
                is GenCodeEvent.ToolCalled -> {
                    val cmd = (e.input["command"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
                    if (isTestCommand(cmd)) commands[e.toolId] = cmd
                }
                is GenCodeEvent.ToolFinished -> {
                    val cmd = commands[e.toolId] ?: continue
                    result = judge(cmd, e.success, e.output ?: e.error.orEmpty())
                }
                else -> Unit
            }
        }
        return result ?: JobTests()
    }

    fun judge(command: String, toolSuccess: Boolean, output: String): JobTests {
        val failed = !toolSuccess || FAIL_MARKERS.any { it.containsMatchIn(output) }
        val passed = !failed && PASS_MARKERS.any { it.containsMatchIn(output) }
        val outcome = when {
            failed -> TestOutcome.FAILED
            passed -> TestOutcome.PASSED
            // Çıktıda işaret yok ama araç başarılı: çoğu test aracı başarıda sessizdir.
            else -> TestOutcome.PASSED
        }
        val summary = output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && SUMMARY.containsMatchIn(it) }
            .lastOrNull()?.take(160)
        return JobTests(outcome, command.trim().take(200), summary)
    }
}
