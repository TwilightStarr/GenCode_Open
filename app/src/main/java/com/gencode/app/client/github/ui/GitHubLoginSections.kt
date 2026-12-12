package com.gencode.app.client.github.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gencode.app.R
import com.gencode.app.client.github.GitHubUiState
import com.gencode.app.client.github.data.GitHubAuth
import com.gencode.app.client.github.data.GitHubLogic
import com.gencode.app.ui.browser.InAppBrowserController
import com.gencode.app.ui.browser.LocalInAppBrowser
import com.gencode.app.ui.components.AmoledCard

/**
 * GitHub'a bağlanma kartı. Önerilen yol cihaz kodu ile giriş: GenCode kısa bir kod gösterir, kod GitHub'ın
 * uygulama içi tarayıcıda açılan sayfasına girilir. Tarayıcı uygulamaya ait olduğu için GitHub'a orada hangi hesapla
 * girilirse o hesap bağlanır (telefonun varsayılan tarayıcısına gitmek gerekmez). Alternatif: token yapıştırma.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LoginCard(
    ui: GitHubUiState,
    onSetClientId: (String) -> Unit,
    onClearClientId: () -> Unit,
    onStartLogin: () -> Unit,
    onCancelLogin: () -> Unit,
    onSaveToken: (String) -> Unit,
    onCancel: (() -> Unit)?,
) {
    val uri = LocalUriHandler.current
    val browser = LocalInAppBrowser.current
    var showToken by rememberSaveable { mutableStateOf(false) }

    AmoledCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.gh_login_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.gh_login_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            val login = ui.deviceLogin
            when {
                ui.clientId.isBlank() -> ClientIdSetup(onSetClientId, onOpen = { uri.openSafely(GitHubAuth.NEW_OAUTH_APP_URL) })
                login != null -> {
                    Text(stringResource(R.string.gh_login_code_label), style = MaterialTheme.typography.labelMedium)
                    SelectionContainer {
                        Text(
                            login.userCode,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 32.sp,
                            letterSpacing = 4.sp,
                        )
                    }
                    Step(1, stringResource(R.string.gh_login_step1))
                    Step(2, stringResource(R.string.gh_login_step2))
                    Step(3, stringResource(R.string.gh_login_step3))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Button(
                            onClick = {
                                browser?.copy(login.userCode)
                                uri.openSafely(login.verificationUri)
                            },
                            enabled = !login.finishing,
                        ) { Text(stringResource(R.string.gh_login_open)) }
                        OutlinedButton(onClick = { InAppBrowserController.clearSession(); browser?.copy(login.userCode); uri.openSafely(login.verificationUri) }, enabled = !login.finishing) {
                            Text(stringResource(R.string.gh_login_other_account))
                        }
                        TextButton(onClick = onCancelLogin) { Text(stringResource(R.string.gh_cancel)) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(if (login.finishing) R.string.gh_login_finishing else R.string.gh_login_waiting),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Button(onClick = onStartLogin) { Text(stringResource(R.string.gh_login_start)) }
                        if (!ui.clientIdBuiltIn) {
                            TextButton(onClick = onClearClientId) { Text(stringResource(R.string.gh_login_change_client)) }
                        }
                    }
                }
            }
            ui.deviceError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            if (!showToken) {
                TextButton(onClick = { showToken = true }) { Text(stringResource(R.string.gh_login_use_token)) }
            } else {
                TokenSection(saving = ui.saving, error = ui.tokenError, onSave = onSaveToken)
            }
            if (onCancel != null) TextButton(onClick = onCancel, enabled = !ui.saving) { Text(stringResource(R.string.gh_cancel)) }
        }
    }
}

@Composable
private fun ClientIdSetup(onSave: (String) -> Unit, onOpen: () -> Unit) {
    var id by rememberSaveable { mutableStateOf("") }
    Text(stringResource(R.string.gh_client_title), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.gh_client_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Step(1, stringResource(R.string.gh_client_step1))
    Step(2, stringResource(R.string.gh_client_step2))
    Step(3, stringResource(R.string.gh_client_step3))
    OutlinedButton(onClick = onOpen) { Text(stringResource(R.string.gh_client_open)) }
    OutlinedTextField(
        value = id,
        onValueChange = { id = it },
        singleLine = true,
        label = { Text(stringResource(R.string.gh_client_field)) },
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = { onSave(id) }, enabled = id.isNotBlank()) { Text(stringResource(R.string.gh_client_save)) }
}

/** Token yapıştırarak bağlanma (cihaz kodu kullanılamıyorsa). */
@Composable
private fun TokenSection(saving: Boolean, error: String?, onSave: (String) -> Unit) {
    val uri = LocalUriHandler.current
    var token by rememberSaveable { mutableStateOf("") }
    val kind = GitHubLogic.tokenKind(GitHubLogic.cleanToken(token))
    Text(stringResource(R.string.gh_setup_title), style = MaterialTheme.typography.titleSmall)
    Step(1, stringResource(R.string.gh_setup_step1))
    Step(2, stringResource(R.string.gh_setup_step2))
    Step(3, stringResource(R.string.gh_setup_step3))
    OutlinedButton(onClick = { uri.openSafely(GitHubLogic.NEW_TOKEN_URL) }) { Text(stringResource(R.string.gh_setup_open_github)) }
    OutlinedTextField(
        value = token,
        onValueChange = { token = it },
        singleLine = true,
        enabled = !saving,
        label = { Text(stringResource(R.string.gh_setup_token)) },
        visualTransformation = PasswordVisualTransformation(),
        supportingText = {
            if (kind == GitHubLogic.TokenKind.CLASSIC) Text(stringResource(R.string.gh_setup_classic_warning))
        },
        isError = error != null,
        modifier = Modifier.fillMaxWidth(),
    )
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = { onSave(token) }, enabled = !saving && token.isNotBlank()) {
            if (saving) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(stringResource(R.string.gh_setup_save))
        }
        PasteButton(enabled = !saving) { pasted -> token = pasted }
    }
}

/** Panodaki metni alana yapıştırır (WebView'da kopyalanan token için). */
@Composable
private fun PasteButton(enabled: Boolean, onPaste: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    TextButton(
        onClick = {
            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
            val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
            if (!text.isNullOrBlank()) onPaste(text.trim())
        },
        enabled = enabled,
    ) { Text(stringResource(R.string.gh_setup_paste)) }
}

/**
 * Token'ı silme penceresi. Varsayılan: GitHub'da da iptal et (token başka bir yerde kalmışsa bile çalışmaz) ve uygulama
 * içi tarayıcıdaki GitHub oturumunu kapat.
 */
@Composable
internal fun RemoveAccessDialog(
    kind: GitHubLogic.TokenKind?,
    onConfirm: (revoke: Boolean, signOutBrowser: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var revoke by rememberSaveable { mutableStateOf(true) }
    var signOut by rememberSaveable { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gh_remove_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.gh_remove_body))
                CheckRow(stringResource(R.string.gh_remove_revoke), revoke) { revoke = it }
                CheckRow(stringResource(R.string.gh_remove_browser), signOut) { signOut = it }
                if (kind == GitHubLogic.TokenKind.OAUTH) {
                    Text(
                        stringResource(R.string.gh_remove_oauth_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(revoke, signOut) }) { Text(stringResource(R.string.gh_remove_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gh_cancel)) } },
    )
}

@Composable
private fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Token silindikten sonra: ne yapıldığı ve GitHub'da kontrol edilecek sayfalar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RemovedNoticeCard(message: String) {
    val uri = LocalUriHandler.current
    AmoledCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { uri.openSafely(GitHubAuth.AUTHORIZED_APPS_URL) }) { Text(stringResource(R.string.gh_removed_apps)) }
                TextButton(onClick = { uri.openSafely(GitHubAuth.TOKENS_URL) }) { Text(stringResource(R.string.gh_removed_tokens)) }
            }
        }
    }
}
