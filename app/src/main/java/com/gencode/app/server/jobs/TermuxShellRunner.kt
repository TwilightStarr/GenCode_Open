package com.gencode.app.server.jobs

import com.gencode.app.server.git.GitExec
import com.gencode.app.server.termux.CommandResult
import com.gencode.app.server.termux.FailureReason
import com.gencode.app.server.termux.TermuxBridge

/** Betiği Termux üzerinden OpenCode'un çalıştığı proot Ubuntu içinde `bash -c` ile çalıştırır. */
class TermuxShellRunner(private val bridge: TermuxBridge) : ShellRunner {

    override suspend fun sh(script: String, timeoutMs: Long): GitExec {
        val cmd = "proot-distro login ${bridge.config.distro} -- bash -c " + CheckpointScripts.q(script)
        return when (val r = bridge.runCustomCommand(cmd, timeoutMs)) {
            is CommandResult.Finished -> GitExec(r.exitCode, r.stdout, r.stderr)
            is CommandResult.Failed -> throw CheckpointException(
                code = "termux_unavailable",
                message = when (r.reason) {
                    FailureReason.TIMEOUT -> "Kontrol noktası zaman aşımına uğradı."
                    else -> "Sunucuda Termux'a ulaşılamadı (${r.reason.name})."
                },
                detail = r.detail,
            )
        }
    }
}
