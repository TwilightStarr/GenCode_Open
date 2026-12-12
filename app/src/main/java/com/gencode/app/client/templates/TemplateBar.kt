package com.gencode.app.client.templates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gencode.app.R

/**
 * Yazı kutusunun üstündeki hazır görev şablonları. Dokununca şablon, kutudaki metinle birleşip kutuya yazılır
 * (gönderilmez; kullanıcı düzenleyip gönderir). Sondaki "+" kendi şablonlarını ekleme / silme penceresini açar.
 */
@Composable
fun TemplateBar(
    templates: List<TaskTemplate>,
    enabled: Boolean,
    onApply: (TaskTemplate) -> Unit,
    onAdd: (title: String, body: String) -> Boolean,
    onDelete: (TaskTemplate) -> Unit,
    modifier: Modifier = Modifier,
) {
    var manage by rememberSaveable { mutableStateOf(false) }
    if (manage) {
        TemplateDialog(
            custom = templates.filterNot { it.builtIn },
            onAdd = onAdd,
            onDelete = onDelete,
            onDismiss = { manage = false },
        )
    }
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(templates, key = { it.id }) { t ->
            AssistChip(
                onClick = { onApply(t) },
                enabled = enabled,
                label = { Text(t.title, maxLines = 1) },
            )
        }
        item(key = "add") {
            AssistChip(
                onClick = { manage = true },
                label = { Text(stringResource(R.string.templates_manage)) },
                leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(16.dp)) },
            )
        }
    }
}

@Composable
private fun TemplateDialog(
    custom: List<TaskTemplate>,
    onAdd: (String, String) -> Boolean,
    onDelete: (TaskTemplate) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.templates_title)) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.templates_help, TemplateLogic.SLOT),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(TemplateLogic.MAX_TITLE); invalid = false },
                    label = { Text(stringResource(R.string.templates_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it.take(TemplateLogic.MAX_BODY); invalid = false },
                    label = { Text(stringResource(R.string.templates_body)) },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (invalid) Text(stringResource(R.string.templates_invalid), color = MaterialTheme.colorScheme.error)
                Button(
                    onClick = {
                        if (onAdd(title, body)) { title = ""; body = "" } else invalid = true
                    },
                    modifier = Modifier.align(Alignment.End),
                ) { Text(stringResource(R.string.templates_add)) }
                if (custom.isNotEmpty()) {
                    HorizontalDivider()
                    Text(stringResource(R.string.templates_mine), style = MaterialTheme.typography.titleSmall)
                    custom.forEach { t ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.title, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    t.body, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onDelete(t) }) { Icon(Icons.Filled.Delete, stringResource(R.string.templates_delete)) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.templates_close)) } },
    )
}
