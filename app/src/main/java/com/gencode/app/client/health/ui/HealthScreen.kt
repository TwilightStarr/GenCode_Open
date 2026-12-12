package com.gencode.app.client.health.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gencode.app.R
import com.gencode.app.client.health.HealthViewModel
import com.gencode.app.client.health.data.HealthLogic
import com.gencode.app.core.api.CheckStatus
import com.gencode.app.core.api.HealthCheck
import com.gencode.app.core.api.HealthFix

private val Green = Color(0xFF3FB950)
private val Amber = Color(0xFFD29922)

@Composable
private fun statusColor(s: CheckStatus): Color = when (s) {
    CheckStatus.OK -> Green
    CheckStatus.WARN -> Amber
    CheckStatus.FAIL -> MaterialTheme.colorScheme.error
    CheckStatus.UNKNOWN -> MaterialTheme.colorScheme.outline
}

@Composable
private fun statusText(s: CheckStatus): String = when (s) {
    CheckStatus.OK -> stringResource(R.string.health_ok)
    CheckStatus.WARN -> stringResource(R.string.health_warn)
    CheckStatus.FAIL -> stringResource(R.string.health_fail)
    CheckStatus.UNKNOWN -> stringResource(R.string.health_unknown)
}

/**
 * Sağlık ve kurulum: "Durum" sekmesi tüm kontrolleri yeşil/sarı/kırmızı listeler, "Sihirbaz" sekmesi aynı
 * kontrolleri adım adım gezdirir. Her sorunun yanında nedeni ve tek dokunuşla düzeltme düğmesi vardır.
 *
 * [onNavigateFix]: kumandada başka ekrana götüren düzeltmeler (Modeller, GitHub, Sunucular, OpenCode'u yeniden başlat).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthScreen(
    vm: HealthViewModel,
    onBack: () -> Unit,
    onNavigateFix: (String) -> Unit,
    startWithWizard: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }
    var tab by rememberSaveable { mutableIntStateOf(if (startWithWizard) 1 else 0) }
    var identityDialog by rememberSaveable { mutableStateOf(false) }
    var installConfirm by rememberSaveable { mutableStateOf(false) }

    val onFix: (String) -> Unit = { action ->
        when (action) {
            HealthFix.GIT_IDENTITY -> identityDialog = true
            HealthFix.INSTALL_GIT -> installConfirm = true
            else -> onNavigateFix(action)
        }
    }

    if (identityDialog) {
        GitIdentityDialog(
            onSave = { n, e -> identityDialog = false; vm.setGitIdentity(n, e) },
            onDismiss = { identityDialog = false },
        )
    }
    if (installConfirm) {
        AlertDialog(
            onDismissRequest = { installConfirm = false },
            title = { Text(stringResource(R.string.health_install_git_title)) },
            text = { Text(stringResource(R.string.health_install_git_body)) },
            confirmButton = { Button(onClick = { installConfirm = false; vm.installGit() }) { Text(stringResource(R.string.health_install)) } },
            dismissButton = { TextButton(onClick = { installConfirm = false }) { Text(stringResource(R.string.health_cancel)) } },
        )
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.health_back)) }
                },
                title = { Text(stringResource(R.string.health_title)) },
                actions = {
                    IconButton(onClick = vm::refresh, enabled = !ui.loading) { Icon(Icons.Filled.Refresh, stringResource(R.string.health_recheck)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.health_tab_status)) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.health_tab_wizard)) })
            }
            Box(Modifier.fillMaxWidth().height(4.dp)) {
                if (ui.loading || ui.fixing != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (tab == 0) {
                StatusList(ui.checks, ui.fixing, ui.lastOutput, onFix)
            } else {
                Wizard(ui.checks, ui.loading, ui.fixing, ui.lastOutput, onFix, onRecheck = vm::refresh, onDone = onBack)
            }
        }
    }
}

@Composable
private fun StatusList(checks: List<HealthCheck>, fixing: String?, lastOutput: String?, onFix: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val overall = HealthLogic.overall(checks)
        Text(
            when (overall) {
                CheckStatus.OK -> stringResource(R.string.health_overall_ok)
                CheckStatus.FAIL -> stringResource(R.string.health_overall_fail)
                else -> stringResource(R.string.health_overall_warn)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = statusColor(overall),
        )
        checks.forEach { CheckRow(it, fixing, onFix) }
        lastOutput?.let { OutputBox(it) }
    }
}

@Composable
private fun CheckRow(check: HealthCheck, fixing: String?, onFix: (String) -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 5.dp).size(10.dp).clip(CircleShape).background(statusColor(check.status)))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(check.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(statusText(check.status), style = MaterialTheme.typography.labelMedium, color = statusColor(check.status))
                }
                check.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (check.status != CheckStatus.OK) {
                    check.fix?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    check.fixAction?.let { action -> FixButton(action, fixing, onFix) }
                }
            }
        }
    }
}

@Composable
private fun FixButton(action: String, fixing: String?, onFix: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        OutlinedButton(onClick = { onFix(action) }, enabled = fixing == null) { Text(fixLabel(action)) }
        if (fixing == action) {
            Spacer(Modifier.width(8.dp))
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun fixLabel(action: String): String = when (action) {
    HealthFix.RESTART_OPENCODE -> stringResource(R.string.health_fix_restart)
    HealthFix.INSTALL_GIT -> stringResource(R.string.health_fix_install_git)
    HealthFix.GIT_IDENTITY -> stringResource(R.string.health_fix_identity)
    HealthFix.OPEN_MODELS -> stringResource(R.string.health_fix_models)
    HealthFix.OPEN_GITHUB -> stringResource(R.string.health_fix_github)
    HealthFix.OPEN_SERVERS -> stringResource(R.string.health_fix_servers)
    else -> stringResource(R.string.health_fix_generic)
}

@Composable
private fun OutputBox(text: String) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(10.dp))
    }
}

@Composable
private fun Wizard(
    checks: List<HealthCheck>,
    loading: Boolean,
    fixing: String?,
    lastOutput: String?,
    onFix: (String) -> Unit,
    onRecheck: () -> Unit,
    onDone: () -> Unit,
) {
    if (checks.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    var chosen by rememberSaveable { mutableIntStateOf(-1) }
    val step = if (chosen in checks.indices) chosen else HealthLogic.firstProblem(checks)
    val check = checks[step]
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Adım göstergesi: her adım için renkli bir nokta.
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            checks.forEachIndexed { i, c ->
                Box(
                    Modifier.size(if (i == step) 14.dp else 10.dp).clip(CircleShape).background(statusColor(c.status)),
                )
            }
            Spacer(Modifier.weight(1f))
            Text(stringResource(R.string.health_step, step + 1, checks.size), style = MaterialTheme.typography.labelMedium)
        }
        Text(check.title, style = MaterialTheme.typography.headlineSmall)
        Text(statusText(check.status), style = MaterialTheme.typography.titleMedium, color = statusColor(check.status))
        check.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (check.status != CheckStatus.OK) {
            check.fix?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            check.fixAction?.let { FixButton(it, fixing, onFix) }
        }
        lastOutput?.let { OutputBox(it) }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { chosen = step - 1 }, enabled = step > 0) { Text(stringResource(R.string.health_prev)) }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = onRecheck, enabled = !loading) { Text(stringResource(R.string.health_recheck)) }
            if (step < checks.lastIndex) {
                Button(onClick = { chosen = step + 1 }) { Text(stringResource(R.string.health_next)) }
            } else {
                Button(onClick = onDone) { Text(stringResource(R.string.health_finish)) }
            }
        }
    }
}

@Composable
private fun GitIdentityDialog(onSave: (String, String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.health_identity_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.health_identity_help), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.health_identity_name)) }, singleLine = true)
                OutlinedTextField(email, { email = it }, label = { Text(stringResource(R.string.health_identity_email)) }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = { onSave(name, email) }, enabled = name.isNotBlank() && '@' in email) { Text(stringResource(R.string.health_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.health_cancel)) } },
    )
}
