package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.core.model.ProtocolType
import com.example.core.security.RedactedLogger
import com.example.core.vault.VaultSubscriptionItem
import com.example.core.vault.VaultUiState
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.RoyalSurface
import com.example.ui.theme.RoyalSurfaceElevated
import com.example.ui.theme.SilverHairline
import com.example.ui.theme.StatusError
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Private Cloud Vault & Admin Control Panel dialog.
 *
 * - Strictly connects to a user-provided HTTPS vault server with Bearer token auth.
 * - Zero IPTV credentials or activation secrets are embedded in the APK.
 * - Keeps managed subscriptions hidden from normal users by default.
 * - Does not alter old local subscriptions or NISOU KIDS.
 */
@Composable
fun PrivateVaultDialog(
    state: VaultUiState,
    onLoginAndSync: (serverUrl: String, username: String, password: String) -> Unit,
    onSyncNow: () -> Unit,
    onSaveItem: (item: VaultSubscriptionItem, isUpdate: Boolean) -> Unit,
    onDeleteItem: (remoteId: String) -> Unit,
    onToggleAutoSync: (Boolean) -> Unit,
    onToggleShowInMain: (Boolean) -> Unit,
    onLockSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    var serverUrlInput by remember(state.session.serverBaseUrl) { mutableStateOf(state.session.serverBaseUrl) }
    var usernameInput by remember(state.session.accountLabel) { mutableStateOf(state.session.accountLabel) }
    var passwordInput by remember { mutableStateOf("") }
    var editingItem by remember { mutableStateOf<VaultSubscriptionItem?>(null) }
    var isAddingNew by remember { mutableStateOf(false) }
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 700.dp)
                .border(1.dp, SilverHairline, RoundedCornerShape(26.dp))
                .testTag("private_vault_dialog")
        ) {
            Column(
                modifier = Modifier
                    .background(Brush.verticalGradient(listOf(RoyalSurfaceElevated, RoyalDeep, RoyalMidnight)))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (state.isUnlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = if (state.isUnlocked) EmeraldBright else GoldBright
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.vault_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = if (state.isUnlocked) {
                                    stringResource(R.string.vault_status_connected, state.session.accountLabel.ifBlank { "OK" })
                                } else {
                                    stringResource(R.string.vault_status_locked)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.isUnlocked) EmeraldBright else TextSecondary
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("vault_close_button")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close), tint = TextPrimary)
                    }
                }

                // Security honesty banner
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = RoyalSurface.copy(alpha = 0.72f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = GoldBright, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.vault_security_note),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }

                state.errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusError
                    )
                }
                state.statusMessage?.let { ok ->
                    Text(
                        text = ok,
                        style = MaterialTheme.typography.bodySmall,
                        color = EmeraldBright
                    )
                }

                if (!state.isUnlocked) {
                    // Login / Activation Form
                    OutlinedTextField(
                        value = serverUrlInput,
                        onValueChange = { serverUrlInput = it },
                        label = { Text(stringResource(R.string.vault_server_url_label)) },
                        placeholder = { Text("https://vault.example.com") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_server_url_input")
                    )
                    OutlinedTextField(
                        value = usernameInput,
                        onValueChange = { usernameInput = it },
                        label = { Text(stringResource(R.string.vault_username_label)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_username_input")
                    )
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it },
                        label = { Text(stringResource(R.string.vault_password_label)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_password_input")
                    )
                    Button(
                        onClick = {
                            onLoginAndSync(serverUrlInput, usernameInput, passwordInput)
                            passwordInput = ""
                        },
                        enabled = !state.isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = RoyalMidnight),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("vault_login_button")
                    ) {
                        if (state.isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = RoyalMidnight)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.vault_sign_in_sync), fontWeight = FontWeight.Bold)
                    }
                } else {
                    // Unlocked Admin Control Panel
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onSyncNow,
                            enabled = !state.isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = RoyalMidnight),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("vault_sync_now_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.vault_sync_now), fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onLockSignOut,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("vault_lock_button")
                        ) {
                            Text(stringResource(R.string.vault_lock_sign_out), color = TextPrimary, maxLines = 1)
                        }
                    }

                    // Vault Toggles
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.vault_auto_sync), style = MaterialTheme.typography.bodySmall, color = TextPrimary, modifier = Modifier.weight(1f))
                        Switch(
                            checked = state.session.autoSyncOnLaunch,
                            onCheckedChange = onToggleAutoSync,
                            colors = SwitchDefaults.colors(checkedThumbColor = RoyalMidnight, checkedTrackColor = GoldPrimary)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.vault_show_in_main), style = MaterialTheme.typography.bodySmall, color = TextPrimary, modifier = Modifier.weight(1f))
                        Switch(
                            checked = state.session.showInMainList,
                            onCheckedChange = onToggleShowInMain,
                            colors = SwitchDefaults.colors(checkedThumbColor = RoyalMidnight, checkedTrackColor = GoldPrimary)
                        )
                    }
                    Text(
                        text = stringResource(R.string.vault_hidden_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${state.remoteItems.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = GoldBright
                        )
                        Button(
                            onClick = {
                                isAddingNew = true
                                editingItem = VaultSubscriptionItem(
                                    remoteId = "",
                                    name = "",
                                    protocolType = ProtocolType.M3U,
                                    serverUrl = ""
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep, contentColor = EmeraldBright),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("vault_add_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.vault_add_subscription), fontWeight = FontWeight.Bold)
                        }
                    }

                    if (state.remoteItems.isEmpty()) {
                        Text(
                            text = stringResource(R.string.vault_remote_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(state.remoteItems, key = { it.remoteId }) { item ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = RoyalSurface.copy(alpha = 0.85f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CloudDone,
                                            contentDescription = null,
                                            tint = if (item.isEnabled) EmeraldBright else TextSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${item.protocolType.name} · ${RedactedLogger.extractHostOnly(item.serverUrl)} · " +
                                                    stringResource(if (item.isEnabled) R.string.vault_enabled_label else R.string.vault_disabled_label),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = {
                                            isAddingNew = false
                                            editingItem = item
                                        }) {
                                            Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.action_edit), tint = GoldBright)
                                        }
                                        IconButton(onClick = { pendingDeleteId = item.remoteId }) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.action_delete), tint = StatusError)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingItem?.let { current ->
        VaultItemEditorDialog(
            initial = current,
            isNew = isAddingNew,
            onSave = { updated ->
                onSaveItem(updated, !isAddingNew)
                editingItem = null
            },
            onDismiss = { editingItem = null }
        )
    }

    pendingDeleteId?.let { idToDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text(stringResource(R.string.action_delete)) },
            text = { Text(stringResource(R.string.vault_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteItem(idToDelete)
                    pendingDeleteId = null
                }) {
                    Text(stringResource(R.string.action_delete), color = StatusError)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun VaultItemEditorDialog(
    initial: VaultSubscriptionItem,
    isNew: Boolean,
    onSave: (VaultSubscriptionItem) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial.name) }
    var protocol by remember(initial) { mutableStateOf(initial.protocolType) }
    var url by remember(initial) { mutableStateOf(initial.serverUrl) }
    var user by remember(initial) { mutableStateOf(initial.username) }
    var pass by remember(initial) { mutableStateOf(initial.password) }
    var mac by remember(initial) { mutableStateOf(initial.macAddress) }
    var enabled by remember(initial) { mutableStateOf(initial.isEnabled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (isNew) R.string.vault_add_subscription else R.string.vault_edit_subscription))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.sub_name)) }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ProtocolType.M3U, ProtocolType.XTREAM, ProtocolType.STALKER).forEach { p ->
                        FilterChip(
                            selected = protocol == p,
                            onClick = { protocol = p },
                            label = { Text(p.name) }
                        )
                    }
                }
                OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text(stringResource(R.string.sub_server_url)) }, singleLine = true)
                if (protocol == ProtocolType.XTREAM) {
                    OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text(stringResource(R.string.sub_username)) }, singleLine = true)
                    OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text(stringResource(R.string.sub_password)) }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                }
                if (protocol == ProtocolType.STALKER) {
                    OutlinedTextField(value = mac, onValueChange = { mac = it }, label = { Text(stringResource(R.string.sub_mac)) }, singleLine = true)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.vault_enabled_label))
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim(),
                            protocolType = protocol,
                            serverUrl = url.trim(),
                            username = user.trim(),
                            password = pass,
                            macAddress = mac.trim(),
                            isEnabled = enabled
                        )
                    )
                },
                enabled = name.isNotBlank() && url.isNotBlank()
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
