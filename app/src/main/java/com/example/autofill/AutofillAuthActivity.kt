package com.example.autofill

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import androidx.activity.compose.setContent
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.data.local.VaultDatabase
import com.example.data.local.VaultPreferencesStore
import com.example.model.VaultCredential
import com.example.security.BiometricKeyManager
import com.example.security.VaultCryptoManager
import com.example.security.VaultSessionHolder
import com.example.ui.theme.PasswordVaultTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.crypto.SecretKey

@RequiresApi(Build.VERSION_CODES.O)
class AutofillAuthActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )

        val usernameId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_USERNAME_ID, AutofillId::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_USERNAME_ID)
        }
        val passwordId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_PASSWORD_ID, AutofillId::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_PASSWORD_ID)
        }
        val webDomain = intent.getStringExtra(EXTRA_WEB_DOMAIN)
        val targetPackage = intent.getStringExtra(EXTRA_PACKAGE_NAME)

        setContent {
            PasswordVaultTheme {
                AutofillUnlockSheet(
                    activity = this,
                    webDomain = webDomain,
                    targetPackage = targetPackage,
                    onCredentialPicked = { cred ->
                        val dataset = VaultAutofillService.buildCredentialDataset(
                            context = this,
                            credential = cred,
                            usernameId = usernameId,
                            passwordId = passwordId,
                        )
                        if (dataset != null) {
                            val reply = Intent().apply {
                                putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset)
                            }
                            setResult(Activity.RESULT_OK, reply)
                        } else {
                            setResult(Activity.RESULT_CANCELED)
                        }
                        finish()
                    },
                    onCancel = {
                        setResult(Activity.RESULT_CANCELED)
                        finish()
                    },
                )
            }
        }
    }

    companion object {
        const val EXTRA_USERNAME_ID = "extra_username_id"
        const val EXTRA_PASSWORD_ID = "extra_password_id"
        const val EXTRA_WEB_DOMAIN = "extra_web_domain"
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
    }
}

@RequiresApi(Build.VERSION_CODES.O)
@Composable
private fun AutofillUnlockSheet(
    activity: FragmentActivity,
    webDomain: String?,
    targetPackage: String?,
    onCredentialPicked: (VaultCredential) -> Unit,
    onCancel: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val prefs = remember { VaultPreferencesStore(activity.applicationContext) }
    val dao = remember { VaultDatabase.getInstance(activity.applicationContext).vaultDao() }

    var passphrase by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var unlockedCredentials by remember { mutableStateOf<List<VaultCredential>?>(null) }
    var hasBiometricWrapped by remember { mutableStateOf(false) }

    suspend fun loadDecryptedForUid(uid: String, key: SecretKey) {
        val entities = withContext(Dispatchers.IO) { dao.getActiveItemsOnce(uid) }
        val decrypted = withContext(Dispatchers.Default) {
            entities.mapNotNull { entity ->
                try {
                    VaultCryptoManager.decryptCredential(
                        id = entity.id,
                        ciphertextBase64 = entity.ciphertext,
                        ivBase64 = entity.iv,
                        updatedAtMs = entity.clientUpdatedAtMs,
                        key = key,
                    )
                } catch (_: Exception) {
                    null
                }
            }
        }
        VaultSessionHolder.unlock(uid, key)
        VaultSessionHolder.updateCachedCredentials(decrypted)
        val matched = VaultAutofillService.findMatchingCredentials(decrypted, webDomain, targetPackage)
        unlockedCredentials = if (matched.isNotEmpty()) matched else decrypted
    }

    fun triggerBiometric() {
        BiometricKeyManager.authenticateAndRun(
            activity = activity,
            title = "Unlock Password Vault",
            subtitle = webDomain ?: targetPackage ?: "Authenticate to autofill credentials",
            onAuthenticated = {
                scope.launch {
                    val uid = prefs.getLastActiveUserId()
                    val wrapped = uid?.let { prefs.getWrappedMasterKey(it) }
                    if (uid == null || wrapped == null) {
                        errorMsg = "Unlock with Master Passphrase once to re-enable biometric autofill."
                        return@launch
                    }
                    val key = BiometricKeyManager.unwrapMasterKey(wrapped.first, wrapped.second)
                    if (key == null) {
                        errorMsg = "Biometric key expired. Please enter Master Passphrase."
                        return@launch
                    }
                    loadDecryptedForUid(uid, key)
                }
            },
            onError = { msg -> errorMsg = msg },
        )
    }

    LaunchedEffect(Unit) {
        val uid = prefs.getLastActiveUserId()
        if (uid != null) {
            val wrapped = prefs.getWrappedMasterKey(uid)
            hasBiometricWrapped = wrapped != null
            if (wrapped != null) {
                triggerBiometric()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.85f))
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Vault Lock",
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "PASSWORD VAULT",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("autofill_close_button"),
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel autofill")
                    }
                }

                Text(
                    text = webDomain ?: targetPackage ?: "Select credential to autofill",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(16.dp))

                val creds = unlockedCredentials
                if (creds == null) {
                    if (hasBiometricWrapped) {
                        Button(
                            onClick = { triggerBiometric() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("autofill_biometric_button"),
                        ) {
                            Icon(
                                Icons.Default.Fingerprint,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.size(8.dp))
                            Text("Unlock with Biometrics")
                        }
                        Spacer(Modifier.height(12.dp))
                    }

                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = {
                            passphrase = it
                            errorMsg = null
                        },
                        label = { Text("Master Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("autofill_passphrase_input"),
                    )

                    if (errorMsg != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = errorMsg.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val uid = prefs.getLastActiveUserId()
                                val meta = uid?.let { withContext(Dispatchers.IO) { dao.getMeta(it) } }
                                if (uid == null || meta == null) {
                                    errorMsg = "Open Password Vault and initialize your vault first."
                                    return@launch
                                }
                                val derived = withContext(Dispatchers.Default) {
                                    VaultCryptoManager.deriveMasterKey(
                                        passphrase.toCharArray(),
                                        meta.kdfSalt,
                                        meta.kdfIterations,
                                    )
                                }
                                val valid = VaultCryptoManager.verifyKey(
                                    derived,
                                    meta.verifierCiphertext,
                                    meta.verifierIv,
                                )
                                if (valid) {
                                    loadDecryptedForUid(uid, derived)
                                } else {
                                    errorMsg = "Incorrect Master Passphrase."
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("autofill_unlock_button"),
                    ) {
                        Text("Unlock with Passphrase")
                    }
                } else if (creds.isEmpty()) {
                    Text(
                        text = "No saved credentials found in your vault yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(creds, key = { it.id }) { item ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onCredentialPicked(item) }
                                    .testTag("autofill_pick_${item.id}"),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    Text(
                                        text = item.username.ifBlank { item.category },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
