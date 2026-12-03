package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.data.remote.attemptAutoSignIn
import com.example.data.remote.onGoogleSignInClicked
import com.example.security.BiometricCapability
import com.example.security.BiometricKeyManager
import com.example.security.PasswordGenerator
import com.example.ui.components.StrengthMeterBar
import com.example.ui.components.VaultArchitecturalEmblem

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit,
    onContinueLocalOnly: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var isLoading by remember { mutableStateOf(false) }
    var isCheckingSession by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {
                isCheckingSession = false
                onAuthSuccess()
            },
            onUnauthenticated = {
                isCheckingSession = false
            },
            scope = scope,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            VaultArchitecturalEmblem(size = 88.dp)
            Spacer(Modifier.height(24.dp))
            Text(
                text = "PASSWORD VAULT",
                style = MaterialTheme.typography.headlineLarge,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "End-to-end encrypted credentials with biometric quick unlock, system autofill, and AI organization.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(28.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SecurityPillarRow(
                        icon = Icons.Default.EnhancedEncryption,
                        title = "AES-256-GCM Zero Knowledge",
                        detail = "Encrypted locally with PBKDF2 before touching disk or cloud.",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SecurityPillarRow(
                        icon = Icons.Default.Fingerprint,
                        title = "Biometrics + Master Passphrase",
                        detail = "Instant hardware-backed unlock with offline passphrase access.",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SecurityPillarRow(
                        icon = Icons.Default.CloudDone,
                        title = "Local-Only or Encrypted Cloud Sync",
                        detail = "Keep your vault strictly on this device or opt into E2EE Google sync anytime.",
                    )
                }
            }

            Spacer(Modifier.height(28.dp))

            if (errorMessage != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
            }

            Button(
                onClick = {
                    errorMessage = null
                    isLoading = true
                    onGoogleSignInClicked(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = {
                            isLoading = false
                            onAuthSuccess()
                        },
                        onAuthError = { msg ->
                            isLoading = false
                            errorMessage = msg
                        },
                        scope = scope,
                        onAuthCancelled = {
                            isLoading = false
                        },
                    )
                },
                enabled = !isLoading && !isCheckingSession,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("google_sign_in_button"),
            ) {
                if (isLoading || isCheckingSession) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(
                        text = "CONTINUE WITH GOOGLE (CLOUD SYNC)",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            OutlinedButton(
                onClick = onContinueLocalOnly,
                enabled = !isLoading,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("continue_local_only_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.Smartphone,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "USE LOCAL VAULT (NO CLOUD)",
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = "Local vault stores AES-256 encrypted credentials strictly on this device with optional encrypted CSV backups.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun SecurityPillarRow(
    icon: ImageVector,
    title: String,
    detail: String,
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp),
        )
        Column {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(2.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun VaultSetupScreen(
    accountLabel: String,
    isLocalMode: Boolean,
    isBusy: Boolean,
    onCreateVault: (passphrase: String, enableBiometrics: Boolean) -> Unit,
    onSwitchModeOrAccount: () -> Unit,
) {
    val context = LocalContext.current
    val biometricCap = remember(context) { BiometricKeyManager.checkCapability(context) }

    var passphrase by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var revealPassphrase by remember { mutableStateOf(false) }
    var enableBiometrics by remember { mutableStateOf(biometricCap != BiometricCapability.UNAVAILABLE) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val strength = remember(passphrase) { PasswordGenerator.evaluateStrength(passphrase) }
    val entropy = remember(passphrase) { PasswordGenerator.estimateEntropyBits(passphrase) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .imePadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            VaultArchitecturalEmblem(size = 72.dp)
            Spacer(Modifier.height(20.dp))
            Text(
                text = "CREATE MASTER PASSPHRASE",
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = accountLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (isLocalMode) {
                    "Your Master Passphrase encrypts your on-device vault with AES-256-GCM. Nothing is uploaded to the cloud, and it cannot be reset if forgotten."
                } else {
                    "Your Master Passphrase derives your 256-bit AES vault key locally. It is never sent to any server and cannot be reset if forgotten."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(24.dp))

            OutlinedTextField(
                value = passphrase,
                onValueChange = {
                    passphrase = it
                    validationError = null
                },
                label = { Text("Master Passphrase (min. 10 chars)") },
                singleLine = true,
                visualTransformation = if (revealPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { revealPassphrase = !revealPassphrase }) {
                        Icon(
                            imageVector = if (revealPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "Toggle passphrase visibility",
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_passphrase_input"),
            )

            if (passphrase.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                StrengthMeterBar(strength = strength, entropyBits = entropy)
            }

            Spacer(Modifier.height(14.dp))

            OutlinedTextField(
                value = confirm,
                onValueChange = {
                    confirm = it
                    validationError = null
                },
                label = { Text("Confirm Master Passphrase") },
                singleLine = true,
                visualTransformation = if (revealPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_confirm_passphrase_input"),
            )

            if (biometricCap != BiometricCapability.UNAVAILABLE) {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = enableBiometrics,
                        onCheckedChange = { enableBiometrics = it },
                        modifier = Modifier.testTag("setup_biometrics_checkbox"),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Enable Biometric Quick Unlock on this device",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            if (validationError != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = validationError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(22.dp))

            Button(
                onClick = {
                    when {
                        passphrase.length < 10 ->
                            validationError = "Use at least 10 characters for strong AES key derivation."
                        passphrase != confirm ->
                            validationError = "Passphrases do not match."
                        else -> onCreateVault(passphrase, enableBiometrics)
                    }
                },
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("initialize_vault_button"),
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(
                        text = if (isLocalMode) "INITIALIZE LOCAL VAULT" else "INITIALIZE ENCRYPTED VAULT",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            TextButton(
                onClick = onSwitchModeOrAccount,
                modifier = Modifier.testTag("setup_sign_out_button"),
            ) {
                Text(
                    text = if (isLocalMode) "USE GOOGLE CLOUD SYNC INSTEAD" else "SWITCH ACCOUNT OR USE LOCAL VAULT",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
fun VaultLockScreen(
    accountLabel: String,
    isLocalMode: Boolean,
    canUseBiometrics: Boolean,
    isBusy: Boolean,
    errorMessage: String?,
    onUnlockPassphrase: (String) -> Unit,
    onTriggerBiometrics: () -> Unit,
    onSwitchModeOrAccount: () -> Unit,
) {
    var passphrase by remember { mutableStateOf("") }
    var revealPassphrase by remember { mutableStateOf(false) }

    LaunchedEffect(canUseBiometrics) {
        if (canUseBiometrics) {
            onTriggerBiometrics()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .imePadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            VaultArchitecturalEmblem(size = 84.dp)
            Spacer(Modifier.height(22.dp))
            Text(
                text = "VAULT LOCKED",
                style = MaterialTheme.typography.headlineLarge,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = accountLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(28.dp))

            if (canUseBiometrics) {
                Button(
                    onClick = onTriggerBiometrics,
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("lock_biometric_unlock_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Fingerprint,
                        contentDescription = "Biometric unlock",
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("UNLOCK WITH BIOMETRICS", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = "OR PASSPHRASE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
                }
                Spacer(Modifier.height(18.dp))
            }

            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = { Text("Master Passphrase") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = { revealPassphrase = !revealPassphrase }) {
                        Icon(
                            imageVector = if (revealPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "Toggle visibility",
                        )
                    }
                },
                visualTransformation = if (revealPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onUnlockPassphrase(passphrase) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lock_passphrase_input"),
            )

            if (!errorMessage.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            OutlinedButton(
                onClick = { onUnlockPassphrase(passphrase) },
                enabled = !isBusy && passphrase.isNotEmpty(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("lock_passphrase_unlock_button"),
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("UNLOCK VAULT", style = MaterialTheme.typography.labelLarge)
                }
            }

            Spacer(Modifier.height(16.dp))
            TextButton(
                onClick = onSwitchModeOrAccount,
                modifier = Modifier.testTag("lock_sign_out_button"),
            ) {
                Text(
                    text = if (isLocalMode) "BACK TO STORAGE OPTIONS" else "SIGN OUT",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
