package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.VaultSecuritySettings
import com.example.security.BiometricCapability
import com.example.security.BiometricKeyManager
import com.example.ui.components.MonochromeTag
import com.example.ui.components.VaultSectionHeader
import com.example.viewmodel.SyncBannerState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    accountLabel: String,
    isLocalAccount: Boolean,
    credentialCount: Int,
    settings: VaultSecuritySettings,
    syncState: SyncBannerState,
    onToggleBiometrics: (enable: Boolean) -> Unit,
    onAutoLockChanged: (seconds: Int) -> Unit,
    onClipboardClearChanged: (seconds: Int) -> Unit,
    onToggleCloudSync: (enabled: Boolean) -> Unit,
    onConnectGoogleForCloudSync: () -> Unit,
    onSyncNow: () -> Unit,
    onExportEncryptedCsv: (uri: Uri, passphrase: String) -> Unit,
    onRestoreEncryptedCsv: (uri: Uri, passphrase: String) -> Unit,
    onLockNow: () -> Unit,
    onSignOutOrSwitchMode: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val biometricCap = remember(context) { BiometricKeyManager.checkCapability(context) }

    var isAutofillEnabled by remember { mutableStateOf(checkAutofillEnabled(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isAutofillEnabled = checkAutofillEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var pendingExportPassphrase by remember { mutableStateOf<String?>(null) }
    var showExportDialog by remember { mutableStateOf(false) }
    var exportPassInput by remember { mutableStateOf("") }

    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var restorePassInput by remember { mutableStateOf("") }

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val pass = pendingExportPassphrase
        pendingExportPassphrase = null
        if (uri != null && !pass.isNullOrBlank()) {
            onExportEncryptedCsv(uri, pass)
        }
    }

    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            restorePassInput = ""
            pendingRestoreUri = uri
        }
    }

    val autofillSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        isAutofillEnabled = checkAutofillEnabled(context)
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Encrypt CSV Backup", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Enter a passphrase to protect your AES-256-GCM encrypted CSV backup file (you can reuse your Master Passphrase or choose a dedicated backup passphrase).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = exportPassInput,
                        onValueChange = { exportPassInput = it },
                        label = { Text("Backup Passphrase (min. 6 chars)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("export_passphrase_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (exportPassInput.length >= 6) {
                            pendingExportPassphrase = exportPassInput
                            exportPassInput = ""
                            showExportDialog = false
                            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                            createBackupLauncher.launch("password-vault-$stamp.pvault.csv")
                        }
                    },
                    enabled = exportPassInput.length >= 6,
                    modifier = Modifier.testTag("confirm_export_button"),
                ) {
                    Text("CHOOSE LOCATION")
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) { Text("CANCEL") }
            },
        )
    }

    if (pendingRestoreUri != null) {
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Decrypt & Restore Backup", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Enter the passphrase used when exporting this encrypted CSV backup.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = restorePassInput,
                        onValueChange = { restorePassInput = it },
                        label = { Text("Backup Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("restore_passphrase_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val uri = pendingRestoreUri
                        val pass = restorePassInput
                        pendingRestoreUri = null
                        restorePassInput = ""
                        if (uri != null && pass.isNotEmpty()) {
                            onRestoreEncryptedCsv(uri, pass)
                        }
                    },
                    enabled = restorePassInput.isNotEmpty(),
                    modifier = Modifier.testTag("confirm_restore_button"),
                ) {
                    Text("DECRYPT & IMPORT")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreUri = null }) { Text("CANCEL") }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 720.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        VaultSectionHeader(
            eyebrow = "ZERO-KNOWLEDGE CONFIGURATION",
            title = "Vault Settings",
        )

        // Biometrics & Auto-Lock Card
        SettingsCard(title = "SECURITY & ACCESS") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Fingerprint, contentDescription = null)
                    Column {
                        Text("Biometric Quick Unlock", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (biometricCap == BiometricCapability.UNAVAILABLE) {
                                "Enroll a fingerprint or screen lock in Android Settings"
                            } else {
                                "Hardware Keystore wrapped master key"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(
                    checked = settings.biometricEnabled && settings.hasWrappedKey,
                    enabled = biometricCap != BiometricCapability.UNAVAILABLE,
                    onCheckedChange = onToggleBiometrics,
                    modifier = Modifier.testTag("settings_biometric_switch"),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text("AUTO-LOCK TIMER", style = MaterialTheme.typography.labelSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    0 to "IMMEDIATE",
                    30 to "30S",
                    60 to "1 MIN",
                    300 to "5 MIN",
                    900 to "15 MIN",
                ).forEach { (sec, lbl) ->
                    val selected = settings.autoLockSeconds == sec
                    FilterChip(
                        selected = selected,
                        onClick = { onAutoLockChanged(sec) },
                        label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text("CLIPBOARD AUTO-CLEAR", style = MaterialTheme.typography.labelSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    15 to "15S",
                    30 to "30S",
                    60 to "60S",
                    0 to "OFF",
                ).forEach { (sec, lbl) ->
                    val selected = settings.clipboardClearSeconds == sec
                    FilterChip(
                        selected = selected,
                        onClick = { onClipboardClearChanged(sec) },
                        label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
        }

        // System Autofill Card
        SettingsCard(title = "SYSTEM AUTOFILL") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Default.Password, contentDescription = null)
                    Text("Apps & Browsers Autofill", style = MaterialTheme.typography.titleSmall)
                }
                MonochromeTag(
                    text = if (isAutofillEnabled) "ACTIVE" else "INACTIVE",
                    inverted = isAutofillEnabled,
                )
            }
            Text(
                text = "Auto-fill usernames and passwords across Chrome, browsers, and native Android apps with biometric verification.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val intent = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { autofillSettingsLauncher.launch(intent) }
                            .onFailure {
                                runCatching {
                                    autofillSettingsLauncher.launch(Intent(Settings.ACTION_SETTINGS))
                                }
                            }
                    }
                },
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("settings_enable_autofill_button"),
            ) {
                Text(
                    text = if (isAutofillEnabled) "MANAGE SYSTEM AUTOFILL" else "ENABLE SYSTEM AUTOFILL",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }

        // Storage & Optional E2EE Cloud Sync Card
        SettingsCard(title = "STORAGE & CLOUD SYNC") {
            if (isLocalAccount) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Smartphone, contentDescription = null)
                        Column {
                            Text("On-Device Encrypted Vault", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Saved locally only · No cloud uploads",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    MonochromeTag(text = "LOCAL ONLY", inverted = true)
                }
                Text(
                    text = "Your credentials remain strictly on this device in an AES-256-GCM encrypted local database. Use Encrypted CSV Backup below or connect Google anytime for optional cloud sync.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = onConnectGoogleForCloudSync,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_connect_cloud_button"),
                ) {
                    Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("ENABLE GOOGLE CLOUD SYNC (OPTIONAL)", style = MaterialTheme.typography.labelMedium)
                }
            } else {
                val formattedSync = remember(settings.lastSyncMs) {
                    if (settings.lastSyncMs <= 0L) "Not synced yet"
                    else SimpleDateFormat("MMM dd · HH:mm:ss", Locale.getDefault()).format(Date(settings.lastSyncMs))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(accountLabel, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (settings.cloudSyncEnabled) {
                                "Last E2EE sync: $formattedSync"
                            } else {
                                "Cloud sync paused · Saving locally only"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    MonochromeTag(
                        text = when (syncState) {
                            SyncBannerState.LocalOnly -> "LOCAL ONLY"
                            SyncBannerState.Syncing -> "SYNCING"
                            is SyncBannerState.Synced -> "SYNCED"
                            is SyncBannerState.Error -> "RETRY"
                            SyncBannerState.Idle -> "READY"
                        },
                        inverted = syncState is SyncBannerState.Synced || syncState is SyncBannerState.LocalOnly,
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Save to Cloud (E2EE Sync)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Turn off to keep credentials stored locally on this device only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.cloudSyncEnabled,
                        onCheckedChange = onToggleCloudSync,
                        modifier = Modifier.testTag("settings_cloud_sync_switch"),
                    )
                }

                if (settings.cloudSyncEnabled) {
                    OutlinedButton(
                        onClick = onSyncNow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_sync_now_button"),
                    ) {
                        Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("SYNC ENCRYPTED VAULT NOW", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // Encrypted CSV Export & Restore Card
        SettingsCard(title = "ENCRYPTED CSV BACKUP") {
            Text(
                text = "Export all $credentialCount credentials into an AES-256-GCM encrypted CSV archive, or restore a previous encrypted backup.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        exportPassInput = ""
                        showExportDialog = true
                    },
                    enabled = credentialCount > 0,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("settings_export_csv_button"),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("EXPORT", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { openBackupLauncher.launch(arrayOf("*/*")) },
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("settings_restore_csv_button"),
                ) {
                    Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("RESTORE", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // Session Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onLockNow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("settings_lock_vault_button"),
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("LOCK VAULT", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = onSignOutOrSwitchMode,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("settings_sign_out_button"),
            ) {
                Icon(Icons.Default.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isLocalAccount) "EXIT LOCAL" else "SIGN OUT",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        Spacer(Modifier.height(90.dp))
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            content()
        }
    }
}

private fun checkAutofillEnabled(context: android.content.Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    return try {
        val manager = context.getSystemService(AutofillManager::class.java)
        manager?.hasEnabledAutofillServices() == true
    } catch (_: Exception) {
        false
    }
}
