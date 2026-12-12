package com.gencode.app.client.jobs.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gencode.app.R
import com.gencode.app.client.jobs.data.JobLogic
import com.gencode.app.core.api.AgentJob
import com.gencode.app.core.api.JobDecision
import com.gencode.app.core.api.JobState
import com.gencode.app.core.api.TestOutcome
import kotlinx.coroutines.delay

/** Yeşil / kırmızı vurgular: temanın hata rengi ve sabit bir yeşil (tek renkli temada da okunur). */
private val PassGreen = Color(0xFF3FB950)

@Composable
private fun stateLabel(job: AgentJob): String = when (job.state) {
    JobState.RUNNING -> stringResource(R.string.job_running)
    JobState.DONE -> stringResource(R.string.job_done)
    JobState.FAILED -> stringResource(R.string.job_failed)
    JobState.ABORTED -> stringResource(R.string.job_aborted)
}

@Composable
private fun durationText(job: AgentJob): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (job.state == JobState.RUNNING) {
        LaunchedEffect(job.id) {
            while (true) {
                delay(1_000)
                now = System.currentTimeMillis()
            }
        }
    }
    val s = JobLogic.durationSeconds(job, now)
    return if (s >= 60) stringResource(R.string.job_duration_m, (s / 60).toInt(), (s % 60).toInt())
    else stringResource(R.string.job_duration_s, s.toInt())
}

@Composable
private fun TestsText(job: AgentJob) {
    val (text, color) = when (job.tests.outcome) {
        TestOutcome.PASSED -> stringResource(R.string.job_tests_passed) to PassGreen
        TestOutcome.FAILED -> stringResource(R.string.job_tests_failed) to MaterialTheme.colorScheme.error
        TestOutcome.NONE -> stringResource(R.string.job_tests_none) to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        text + (job.tests.summary?.let { " · $it" } ?: ""),
        style = MaterialTheme.typography.labelMedium,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobFacts(job: AgentJob) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Text(
            if (job.files.isEmpty()) stringResource(R.string.job_no_files)
            else stringResource(R.string.job_files, job.files.size, job.additions, job.deletions),
            style = MaterialTheme.typography.labelMedium,
        )
        TestsText(job)
        val cost = listOfNotNull(
            JobLogic.formatCost(job.cost),
            job.tokens?.takeIf { it > 0 }?.let { stringResource(R.string.job_tokens, JobLogic.formatTokens(it)) },
        ).joinToString(" · ")
        if (cost.isNotEmpty()) Text(cost, style = MaterialTheme.typography.labelMedium, color = muted)
    }
}

/**
 * Sohbette yazı kutusunun üstünde duran iş özeti: ajan çalışırken kontrol noktasının alındığını, iş bitince
 * değişen dosyaları, testlerin sonucunu ve maliyeti gösterir. Onayla / Geri al / Farkı gör buradan yapılır.
 */
@Composable
fun JobSummaryCard(
    job: AgentJob,
    busy: Boolean,
    laterCount: Int,
    onApprove: () -> Unit,
    onRollback: () -> Unit,
    onShowDiff: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirm by remember { mutableStateOf(false) }
    if (confirm) {
        RollbackDialog(laterCount, onConfirm = { confirm = false; onRollback() }, onDismiss = { confirm = false })
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (job.state) {
                    JobState.RUNNING -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    JobState.DONE -> Icon(Icons.Filled.CheckCircle, null, Modifier.size(16.dp), tint = PassGreen)
                    else -> Icon(Icons.Filled.Warning, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.width(8.dp))
                Text(stateLabel(job), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text(durationText(job), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (job.prompt.isNotBlank()) {
                Text(
                    job.prompt.lineSequence().first(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            CheckpointLine(job)
            if (job.state != JobState.RUNNING) {
                job.message?.takeIf { job.state != JobState.DONE }?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                JobFacts(job)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (job.files.isNotEmpty()) TextButton(onClick = onShowDiff) { Text(stringResource(R.string.job_show_diff)) }
                    Spacer(Modifier.weight(1f))
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    OutlinedButton(onClick = { confirm = true }, enabled = job.canRollback && !busy) {
                        Text(stringResource(R.string.job_rollback))
                    }
                    Button(onClick = onApprove, enabled = !busy) { Text(stringResource(R.string.job_approve)) }
                }
            }
        }
    }
}

@Composable
private fun CheckpointLine(job: AgentJob) {
    if (job.checkpoint != null) {
        if (job.state == JobState.RUNNING) {
            Text(stringResource(R.string.job_checkpoint_ok), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Info, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
            Text(
                stringResource(R.string.job_checkpoint_missing, job.checkpointError.orEmpty()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RollbackDialog(laterCount: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.job_rollback_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.job_rollback_body))
                if (laterCount > 0) {
                    Text(stringResource(R.string.job_rollback_later, laterCount), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { Button(onClick = onConfirm) { Text(stringResource(R.string.job_rollback)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.job_cancel)) } },
    )
}

/** Oturumun tüm işleri: her birinin durumu, kararı ve geri alma / geri almayı geri alma düğmeleri. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobHistorySheet(
    jobs: List<AgentJob>,
    busy: Set<String>,
    onRollback: (AgentJob) -> Unit,
    onUndoRollback: (AgentJob) -> Unit,
    onApprove: (AgentJob) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var confirmFor by remember { mutableStateOf<AgentJob?>(null) }
    confirmFor?.let { j ->
        RollbackDialog(
            laterCount = JobLogic.laterJobs(jobs, j).size,
            onConfirm = { confirmFor = null; onRollback(j) },
            onDismiss = { confirmFor = null },
        )
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.job_history), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.job_close)) }
            }
            Text(
                stringResource(R.string.job_history_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.padding(4.dp))
            if (jobs.isEmpty()) {
                Text(stringResource(R.string.job_history_empty), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 24.dp))
            }
            LazyColumn(Modifier.weight(1f)) {
                items(jobs, key = { it.id }) { job ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stateLabel(job), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when (job.decision) {
                                    JobDecision.APPROVED -> stringResource(R.string.job_approved)
                                    JobDecision.ROLLED_BACK -> stringResource(R.string.job_rolled_back)
                                    JobDecision.PENDING -> if (job.state == JobState.RUNNING) "" else stringResource(R.string.job_pending)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (job.decision == JobDecision.ROLLED_BACK) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(job.startedAt)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (job.prompt.isNotBlank()) {
                            Text(job.prompt, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (job.state != JobState.RUNNING) JobFacts(job)
                        CheckpointLine(job)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.weight(1f))
                            val isBusy = job.id in busy
                            if (isBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            if (job.canUndoRollback) {
                                OutlinedButton(onClick = { onUndoRollback(job) }, enabled = !isBusy) { Text(stringResource(R.string.job_undo_rollback)) }
                            }
                            if (job.canRollback) {
                                OutlinedButton(onClick = { confirmFor = job }, enabled = !isBusy) { Text(stringResource(R.string.job_rollback)) }
                            }
                            if (job.state != JobState.RUNNING && job.decision == JobDecision.PENDING) {
                                TextButton(onClick = { onApprove(job) }, enabled = !isBusy) { Text(stringResource(R.string.job_approve)) }
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
