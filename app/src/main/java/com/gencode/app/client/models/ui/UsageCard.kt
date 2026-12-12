package com.gencode.app.client.models.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gencode.app.R
import com.gencode.app.client.models.data.UsageLogic
import com.gencode.app.client.models.data.UsagePeriod
import com.gencode.app.client.models.data.UsageRow
import com.gencode.app.core.api.ModelStatus
import com.gencode.app.core.api.UsageSummary

/** Modeller ekranının başındaki harcama sayacı: dönem seçimi, toplam, model başına çubuk ve kota durumu. */
@Composable
internal fun UsageCard(
    summary: UsageSummary,
    rows: List<UsageRow>,
    period: UsagePeriod,
    onPeriod: (UsagePeriod) -> Unit,
    timeLabel: @Composable (Long) -> String,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.usage_title), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                UsagePeriod.entries.forEach { p ->
                    FilterChip(
                        selected = p == period,
                        onClick = { onPeriod(p) },
                        label = { Text(stringResource(periodLabel(p))) },
                    )
                }
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(UsageLogic.formatCost(summary.totalCost), style = MaterialTheme.typography.headlineSmall)
                Text(
                    stringResource(R.string.usage_totals, UsageLogic.formatTokens(summary.totalTokens), summary.sessionCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            if (rows.isEmpty()) {
                Text(
                    stringResource(R.string.usage_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            rows.forEach { row -> UsageBar(row, timeLabel) }
            Text(
                stringResource(if (summary.truncated) R.string.usage_note_truncated else R.string.usage_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UsageBar(row: UsageRow, timeLabel: @Composable (Long) -> String) {
    val u = row.usage
    val exhausted = row.status == ModelStatus.EXHAUSTED
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (u.modelId == "unknown") stringResource(R.string.usage_unknown_model) else "${u.providerId}/${u.modelId}",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                UsageLogic.formatCost(u.cost) + " · " + UsageLogic.formatTokens(u.tokens),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        val barColor = if (exhausted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        Box(
            Modifier.fillMaxWidth().height(6.dp).clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(Modifier.fillMaxWidth(row.fraction.coerceAtLeast(0.02f)).fillMaxHeight().background(barColor))
        }
        val quota = when (row.status) {
            ModelStatus.EXHAUSTED -> row.reopensAtMillis?.let { stringResource(R.string.usage_quota_exhausted_until, timeLabel(it)) }
                ?: stringResource(R.string.usage_quota_exhausted)
            ModelStatus.ACTIVE -> stringResource(R.string.usage_quota_active)
            ModelStatus.READY -> stringResource(R.string.usage_quota_ready)
            null -> null
        }
        if (quota != null) {
            Text(
                quota,
                style = MaterialTheme.typography.labelSmall,
                color = if (exhausted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun periodLabel(p: UsagePeriod): Int = when (p) {
    UsagePeriod.QUOTA -> R.string.usage_period_quota
    UsagePeriod.WEEK -> R.string.usage_period_week
    UsagePeriod.ALL -> R.string.usage_period_all
}
