package com.gencode.app.client.github.data

import kotlinx.coroutines.CancellationException

/**
 * Yanlış gönderilen bir talimatın GitHub'daki izini kaldırır: süren çalışmayı iptal eder, OpenCode'un yanıt
 * yorumlarını ve gönderilen `/opencode` yorumunu siler, OpenCode'un issue'dan açtığı PR'ı kapatıp dalını siler.
 * Adımlar sırayla denenir; biri başarısız olsa da diğerleri yapılır. Her adım görevin geçmişine yazılır.
 */
class GitHubUndo(private val api: GitHubApi) {

    data class Result(val task: GitHubTask, val failures: List<String>)

    suspend fun undo(
        token: String,
        owner: String,
        repo: String,
        task: GitHubTask,
        clock: () -> Long,
    ): Result {
        if (task.undone) return Result(task, emptyList())
        var out = GitHubLogic.addEvent(task, TaskEventKind.UNDO_STARTED, clock())
        val failures = mutableListOf<String>()

        // PR'ın durumu ve dalı (bilinmiyorsa) GitHub'dan okunur.
        var prOpen: Boolean? = null
        val prNumber = out.prNumber
        if (!out.isPullRequest && prNumber != null) {
            try {
                val pr = api.pull(token, owner, repo, prNumber)
                prOpen = pr.state == "open"
                if (out.prBranch == null) out = out.copy(prBranch = pr.head?.ref)
            } catch (e: CancellationException) {
                throw e
            } catch (_: GitHubException) {
                // PR okunamadıysa kapatma yine denenir.
            }
        }

        for (step in GitHubLogic.undoPlan(out, prOpen)) {
            try {
                out = when (step) {
                    UndoStep.CANCEL_RUN -> {
                        val runId = out.runId ?: continue
                        val cancelled = api.cancelRun(token, owner, repo, runId)
                        GitHubLogic.addEvent(out, TaskEventKind.RUN_CANCELLED, clock(), if (cancelled) null else "zaten bitmişti")
                    }
                    UndoStep.DELETE_REPLIES -> {
                        val since = GitHubLogic.runSearchSince(out.commentedAt)
                        val replies = GitHubLogic.openCodeReplies(
                            api.issueComments(token, owner, repo, out.number, since),
                            out.commentId,
                            out.commentedAt,
                        )
                        replies.forEach { api.deleteComment(token, owner, repo, it.id) }
                        if (replies.isEmpty()) out else GitHubLogic.addEvent(out, TaskEventKind.REPLIES_DELETED, clock(), replies.size.toString())
                    }
                    UndoStep.DELETE_COMMENT -> {
                        val deleted = api.deleteComment(token, owner, repo, out.commentId)
                        GitHubLogic.addEvent(out, TaskEventKind.COMMENT_DELETED, clock(), if (deleted) null else "zaten silinmişti")
                    }
                    UndoStep.CLOSE_PR -> {
                        val number = out.prNumber ?: continue
                        api.closePull(token, owner, repo, number)
                        GitHubLogic.addEvent(out, TaskEventKind.PR_CLOSED, clock(), "#$number")
                    }
                    UndoStep.DELETE_BRANCH -> {
                        val branch = out.prBranch?.takeIf(GitHubLogic::isOpenCodeBranch) ?: continue
                        val deleted = api.deleteBranch(token, owner, repo, branch)
                        GitHubLogic.addEvent(out, TaskEventKind.BRANCH_DELETED, clock(), if (deleted) branch else "$branch (zaten yoktu)")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GitHubException) {
                val msg = "${stepName(step)}: ${e.userMessage}"
                failures += msg
                out = GitHubLogic.addEvent(out, TaskEventKind.UNDO_STEP_FAILED, clock(), msg)
            }
        }

        if (failures.isEmpty()) {
            out = GitHubLogic.addEvent(out, TaskEventKind.UNDO_DONE, clock()).copy(undone = true)
        }
        return Result(out, failures)
    }

    private fun stepName(step: UndoStep): String = when (step) {
        UndoStep.CANCEL_RUN -> "Çalışma iptal edilemedi"
        UndoStep.DELETE_REPLIES -> "OpenCode yanıtları silinemedi"
        UndoStep.DELETE_COMMENT -> "Yorum silinemedi"
        UndoStep.CLOSE_PR -> "PR kapatılamadı"
        UndoStep.DELETE_BRANCH -> "Dal silinemedi"
    }
}
