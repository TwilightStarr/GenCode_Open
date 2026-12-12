package com.gencode.app.client.github.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gencode.app.R
import com.gencode.app.client.github.GitHubUiState
import com.gencode.app.client.github.data.GhIssue
import com.gencode.app.client.github.data.GhPull
import com.gencode.app.client.github.data.GitHubLogic
import com.gencode.app.client.github.data.GitHubTask
import com.gencode.app.client.github.RunStepsState
import com.gencode.app.client.github.data.RunState
import com.gencode.app.client.github.data.TaskEvent
import com.gencode.app.client.github.data.TaskEventKind
import com.gencode.app.client.github.data.UndoStep
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.gencode.app.ui.components.AmoledCard

/** Seçili issue/PR'a `/opencode <talimat>` yorumu atan kart. */
@Composable
internal fun SendInstructionCard(
    ui: GitHubUiState,
    onPick: (Int?) -> Unit,
    onReload: () -> Unit,
    onSend: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var menu by rememberSaveable { mutableStateOf(false) }
    // Gönderim başarılı olunca alan temizlenir.
    LaunchedEffect(ui.sentVersion) { if (ui.sentVersion > 0) text = "" }
    val target = ui.items.firstOrNull { it.number == ui.target }

    AmoledCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.gh_send_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onReload, enabled = !ui.loadingItems) {
                    if (ui.loadingItems) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Refresh, stringResource(R.string.gh_send_reload))
                    }
                }
            }
            Text(stringResource(R.string.gh_send_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            ui.itemsError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (ui.items.isEmpty() && !ui.loadingItems && ui.itemsError == null) {
                Text(stringResource(R.string.gh_send_no_items), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Box {
                OutlinedButton(
                    onClick = { menu = true },
                    enabled = ui.items.isNotEmpty() && !ui.sending,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        target?.let { itemLabel(it) } ?: stringResource(R.string.gh_send_pick),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    ui.items.forEach { item ->
                        DropdownMenuItem(
                            text = { Text(itemLabel(item), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            onClick = { menu = false; onPick(item.number) },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                enabled = !ui.sending,
                label = { Text(stringResource(R.string.gh_send_instruction)) },
                placeholder = { Text(stringResource(R.string.gh_send_hint)) },
                prefix = { Text(GitHubLogic.COMMAND + " ", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                minLines = 2,
                maxLines = 6,
                isError = ui.sendError != null,
                modifier = Modifier.fillMaxWidth(),
            )
            ui.sendError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                onClick = { onSend(text) },
                enabled = !ui.sending && target != null && text.isNotBlank(),
            ) {
                if (ui.sending) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.gh_send_button))
            }
        }
    }
}

@Composable
private fun itemLabel(item: GhIssue): String {
    val kind = stringResource(if (item.isPullRequest) R.string.gh_send_kind_pr else R.string.gh_send_kind_issue)
    return "#${item.number} · $kind · ${item.title}"
}

/** Gönderilen talimatlar ve her birinin Actions durumu. */
@Composable
internal fun TasksHeader(tracking: Boolean, onRefresh: () -> Unit) {
    Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.gh_tasks_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        if (tracking) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, stringResource(R.string.gh_tasks_refresh)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskCard(
    task: GitHubTask,
    nowMillis: Long,
    undoing: Boolean,
    steps: RunStepsState?,
    onRemove: () -> Unit,
    onUndo: () -> Unit,
    onLoadSteps: () -> Unit,
) {
    val uri = LocalUriHandler.current
    var expanded by rememberSaveable(task.commentId) { mutableStateOf(false) }
    var confirmUndo by rememberSaveable(task.commentId) { mutableStateOf(false) }

    if (confirmUndo) {
        UndoDialog(task, onConfirm = { confirmUndo = false; onUndo() }, onDismiss = { confirmUndo = false })
    }

    AmoledCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "#${task.number} · ${task.title}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                if (task.undone) {
                    Text(
                        stringResource(R.string.gh_task_undone),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                    )
                } else {
                    RunStateLabel(task)
                }
            }
            Text(
                task.instruction,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
            )
            // Son adım: ne olduğu bir bakışta görülsün.
            task.events.lastOrNull()?.let { last ->
                Text(
                    "${eventTime(last.atMillis)} · ${eventText(last)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (last.kind == TaskEventKind.UNDO_STEP_FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!task.undone && !GitHubLogic.isTerminal(task.runState) && !GitHubLogic.needsPolling(task, nowMillis)) {
                Text(stringResource(R.string.gh_task_stale), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
            if (undoing) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.gh_undo_running), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (expanded) TaskDetails(task, steps, onLoadSteps)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    expanded = !expanded
                    if (expanded && task.runId != null && steps == null) onLoadSteps()
                }) {
                    Text(stringResource(if (expanded) R.string.gh_task_hide_details else R.string.gh_task_details))
                }
                if (!task.undone) {
                    TextButton(onClick = { uri.openSafely(task.commentUrl) }) { Text(stringResource(R.string.gh_task_open_comment)) }
                }
                task.runUrl?.let { url -> TextButton(onClick = { uri.openSafely(url) }) { Text(stringResource(R.string.gh_task_open_run)) } }
                if (task.prUrl != null && task.prNumber != null) {
                    TextButton(onClick = { uri.openSafely(task.prUrl) }) { Text(stringResource(R.string.gh_task_open_pr, task.prNumber)) }
                }
                if (!task.undone) {
                    TextButton(onClick = { confirmUndo = true }, enabled = !undoing) {
                        Text(stringResource(R.string.gh_undo), color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onRemove, enabled = !undoing) {
                    Text(stringResource(R.string.gh_task_remove), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Görevin adım adım geçmişi ve Actions çalışmasının işleri/adımları. */
@Composable
private fun TaskDetails(task: GitHubTask, steps: RunStepsState?, onLoadSteps: () -> Unit) {
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.gh_history_title), style = MaterialTheme.typography.labelLarge)
        if (task.events.isEmpty()) {
            Text(stringResource(R.string.gh_history_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        task.events.forEach { e ->
            Row {
                Text(
                    eventTime(e.atMillis),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    eventText(e),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (e.kind == TaskEventKind.UNDO_STEP_FAILED || e.kind == TaskEventKind.RUN_FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
        if (task.runId != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.gh_steps_title), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                if (steps?.loading == true) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = onLoadSteps) { Icon(Icons.Filled.Refresh, stringResource(R.string.gh_steps_refresh)) }
                }
            }
            steps?.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            steps?.jobs?.forEach { job ->
                Text(
                    "${GitHubLogic.stepSymbol(job.status, job.conclusion)} ${job.name}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                job.steps.forEach { st ->
                    Text(
                        "   ${GitHubLogic.stepSymbol(st.status, st.conclusion)} ${st.name}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = if (st.status == "completed" && st.conclusion == "failure") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (steps != null && !steps.loading && steps.error == null && steps.jobs.isEmpty()) {
                Text(stringResource(R.string.gh_steps_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Geri almadan önce ne yapılacağını listeler. */
@Composable
private fun UndoDialog(task: GitHubTask, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val plan = GitHubLogic.undoPlan(task)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gh_undo_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.gh_undo_intro))
                plan.forEach { step ->
                    val text = when (step) {
                        UndoStep.CANCEL_RUN -> stringResource(R.string.gh_undo_step_cancel)
                        UndoStep.DELETE_REPLIES -> stringResource(R.string.gh_undo_step_replies)
                        UndoStep.DELETE_COMMENT -> stringResource(R.string.gh_undo_step_comment)
                        UndoStep.CLOSE_PR -> stringResource(R.string.gh_undo_step_close, task.prNumber ?: 0)
                        UndoStep.DELETE_BRANCH -> stringResource(R.string.gh_undo_step_branch)
                    }
                    Text("• $text", style = MaterialTheme.typography.bodyMedium)
                }
                if (task.isPullRequest) {
                    Text(stringResource(R.string.gh_undo_pr_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.gh_undo_confirm), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gh_cancel)) } },
    )
}

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss")

private fun eventTime(millis: Long): String = timeFormat.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

@Composable
private fun eventText(e: TaskEvent): String {
    val d = e.detail
    return when (e.kind) {
        TaskEventKind.SENT -> stringResource(R.string.gh_ev_sent)
        TaskEventKind.RUN_QUEUED -> stringResource(R.string.gh_ev_run_queued)
        TaskEventKind.RUN_STARTED -> stringResource(R.string.gh_ev_run_started)
        TaskEventKind.RUN_SUCCEEDED -> stringResource(R.string.gh_ev_run_succeeded)
        TaskEventKind.RUN_FAILED -> stringResource(R.string.gh_ev_run_failed, d ?: "failure")
        TaskEventKind.PR_FOUND -> stringResource(R.string.gh_ev_pr_found, d.orEmpty())
        TaskEventKind.UNDO_STARTED -> stringResource(R.string.gh_ev_undo_started)
        TaskEventKind.RUN_CANCELLED -> stringResource(R.string.gh_ev_run_cancelled) + (d?.let { " ($it)" } ?: "")
        TaskEventKind.REPLIES_DELETED -> stringResource(R.string.gh_ev_replies_deleted, d.orEmpty())
        TaskEventKind.COMMENT_DELETED -> stringResource(R.string.gh_ev_comment_deleted) + (d?.let { " ($it)" } ?: "")
        TaskEventKind.PR_CLOSED -> stringResource(R.string.gh_ev_pr_closed, d.orEmpty())
        TaskEventKind.BRANCH_DELETED -> stringResource(R.string.gh_ev_branch_deleted, d.orEmpty())
        TaskEventKind.UNDO_STEP_FAILED -> d.orEmpty()
        TaskEventKind.UNDO_DONE -> stringResource(R.string.gh_ev_undo_done)
    }
}

@Composable
private fun RunStateLabel(task: GitHubTask) {
    val colors = MaterialTheme.colorScheme
    val (text, color: Color) = when (task.runState) {
        RunState.WAITING -> stringResource(R.string.gh_task_waiting) to colors.onSurfaceVariant
        RunState.RUNNING -> stringResource(R.string.gh_task_running) to colors.primary
        RunState.SUCCESS -> stringResource(R.string.gh_task_success) to colors.secondary
        RunState.FAILED -> (
            task.runConclusion?.let { stringResource(R.string.gh_task_failed_reason, it) }
                ?: stringResource(R.string.gh_task_failed)
            ) to colors.error
    }
    Text(text, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.SemiBold)
}

/** OpenCode'un repoda açtığı son PR'lar. */
@Composable
internal fun PullCard(pr: GhPull) {
    val uri = LocalUriHandler.current
    AmoledCard(Modifier.fillMaxWidth(), onClick = { uri.openSafely(pr.htmlUrl) }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "#${pr.number} · ${pr.title}",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            val (label, color) = when {
                pr.mergedAt != null -> stringResource(R.string.gh_pull_merged) to MaterialTheme.colorScheme.secondary
                pr.state == "open" -> stringResource(R.string.gh_pull_open) to MaterialTheme.colorScheme.primary
                else -> stringResource(R.string.gh_pull_closed) to MaterialTheme.colorScheme.onSurfaceVariant
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = color)
        }
    }
}
