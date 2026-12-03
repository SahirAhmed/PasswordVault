package com.example

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.VaultRepository
import com.example.data.local.LOCAL_VAULT_UID
import com.example.data.local.VaultPreferencesStore
import com.example.data.remote.configureAppCheck
import com.example.data.remote.onGoogleSignInClicked
import com.example.data.remote.signOutUser
import com.example.model.VaultCredential
import com.example.security.BiometricCapability
import com.example.security.BiometricKeyManager
import com.example.security.ClipboardAutoClearManager
import com.example.security.VaultSessionHolder
import com.example.ui.components.ClipboardCountdownBanner
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CredentialDetailScreen
import com.example.ui.screens.CredentialEditorScreen
import com.example.ui.screens.GeneratorScreen
import com.example.ui.screens.HealthAuditScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SmartImportScreen
import com.example.ui.screens.SupportScreen
import com.example.ui.screens.VaultHomeScreen
import com.example.ui.screens.VaultLockScreen
import com.example.ui.screens.VaultSetupScreen
import com.example.ui.theme.PasswordVaultTheme
import com.example.viewmodel.VaultLockState
import com.example.viewmodel.VaultViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI, ViewModels, or Firebase operations.
        configureAppCheck(this, intent)

        // Enforce screenshot & app-switcher thumbnail privacy for sensitive credentials.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
        )

        setContent {
            PasswordVaultTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    PasswordVaultRoot(activity = this)
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        VaultSessionHolder.markBackgrounded()
    }
}

private enum class VaultTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
) {
    VAULT("Vault", Icons.Filled.Lock, Icons.Outlined.Lock, "nav_tab_vault"),
    GENERATOR("Generate", Icons.Filled.Casino, Icons.Outlined.Casino, "nav_tab_generator"),
    HEALTH("Health", Icons.Filled.HealthAndSafety, Icons.Outlined.HealthAndSafety, "nav_tab_health"),
    SUPPORT("Support", Icons.Filled.SupportAgent, Icons.Outlined.SupportAgent, "nav_tab_support"),
    SETTINGS("Settings", Icons.Filled.Tune, Icons.Outlined.Tune, "nav_tab_settings"),
}

private sealed interface VaultSubRoute {
    data object None : VaultSubRoute
    data class Detail(val credentialId: String) : VaultSubRoute
    data class Editor(val existing: VaultCredential?, val prefilledPassword: String? = null) : VaultSubRoute
    data object SmartImport : VaultSubRoute
}

@Composable
private fun PasswordVaultRoot(activity: FragmentActivity) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefsStore = remember(context) { VaultPreferencesStore(context.applicationContext) }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var localOnlyMode by remember { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(Unit) {
        prefsStore.observeLocalOnlyMode().collect { enabled ->
            localOnlyMode = enabled
        }
    }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    val isLocalMode = localOnlyMode

    when {
        isLocalMode == null -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            }
        }

        user != null -> {
            val uid = user.uid
            val email = user.email ?: "Signed-in Google Account"
            key(uid) {
                AuthenticatedVaultHost(
                    activity = activity,
                    uid = uid,
                    accountLabel = email,
                    signedInEmail = user.email,
                    isLocalAccount = false,
                    onExitLocalMode = {
                        scope.launch { prefsStore.setLocalOnlyMode(false) }
                    },
                    onCloudAccountConnected = {
                        currentUser = Firebase.auth.currentUser
                    },
                )
            }
        }

        isLocalMode -> {
            key(LOCAL_VAULT_UID) {
                AuthenticatedVaultHost(
                    activity = activity,
                    uid = LOCAL_VAULT_UID,
                    accountLabel = "Local Device Vault (No Cloud)",
                    signedInEmail = null,
                    isLocalAccount = true,
                    onExitLocalMode = {
                        scope.launch { prefsStore.setLocalOnlyMode(false) }
                    },
                    onCloudAccountConnected = {
                        currentUser = Firebase.auth.currentUser
                    },
                )
            }
        }

        else -> {
            AuthScreen(
                onAuthSuccess = {
                    scope.launch { prefsStore.setLocalOnlyMode(false) }
                    currentUser = Firebase.auth.currentUser
                },
                onContinueLocalOnly = {
                    scope.launch { prefsStore.setLocalOnlyMode(true) }
                },
            )
        }
    }
}

@Composable
private fun AuthenticatedVaultHost(
    activity: FragmentActivity,
    uid: String,
    accountLabel: String,
    signedInEmail: String?,
    isLocalAccount: Boolean,
    onExitLocalMode: () -> Unit,
    onCloudAccountConnected: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val repository = remember(context) { VaultRepository(context.applicationContext) }

    val viewModel: VaultViewModel = viewModel(
        key = uid,
        factory = viewModelFactory {
            initializer {
                VaultViewModel(
                    uid = uid,
                    repository = repository,
                )
            }
        },
    )

    // Enforce auto-lock timer when returning from background
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                viewModel.checkAutoLock()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val lockState by viewModel.lockState.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val credentials by viewModel.credentials.collectAsStateWithLifecycle()
    val securityReport by viewModel.securityReport.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val smartImportState by viewModel.smartImportState.collectAsStateWithLifecycle()
    val supportState by viewModel.supportState.collectAsStateWithLifecycle()
    val supportHistory by viewModel.supportHistory.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val clipboardCountdown by ClipboardAutoClearManager.countdown.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusBanner) {
        val msg = statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.dismissStatusBanner()
    }

    val performSignOutOrSwitchMode: () -> Unit = {
        if (isLocalAccount) {
            viewModel.prepareForSignOut(context)
            onExitLocalMode()
        } else {
            signOutUser(
                credentialManager = credentialManager,
                scope = scope,
                beforeSignOut = { viewModel.prepareForSignOut(context) },
            )
        }
    }

    val connectGoogleForCloudSync: () -> Unit = {
        onGoogleSignInClicked(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {
                scope.launch {
                    val newUid = Firebase.auth.currentUser?.uid
                    if (!newUid.isNullOrBlank()) {
                        val activeKey = VaultSessionHolder.getMasterKey()
                        val migrateResult = repository.migrateLocalVaultToCloudAccount(newUid)
                        if (migrateResult.getOrDefault(false) && activeKey != null) {
                            // Keep the newly migrated cloud vault seamlessly unlocked with the same key.
                            VaultSessionHolder.unlock(newUid, activeKey)
                        } else {
                            VaultSessionHolder.clearAll()
                        }
                        onCloudAccountConnected()
                    }
                }
            },
            onAuthError = { msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
            },
            scope = scope,
            onAuthCancelled = { /* Stay in local vault */ },
        )
    }

    val triggerBiometricUnlock: () -> Unit = {
        BiometricKeyManager.authenticateAndRun(
            activity = activity,
            title = "Unlock Password Vault",
            subtitle = if (isLocalAccount) {
                "Authenticate to decrypt your local vault"
            } else {
                "Authenticate to decrypt your encrypted vault"
            },
            onAuthenticated = { viewModel.completeBiometricUnlock() },
            onError = { /* Surface gracefully via fallback passphrase UI */ },
        )
    }

    when (val state = lockState) {
        VaultLockState.Loading -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                    Spacer(Modifier.height(14.dp))
                    Text("VERIFYING ENCRYPTED VAULT...", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        VaultLockState.NeedsSetup -> {
            VaultSetupScreen(
                accountLabel = accountLabel,
                isLocalMode = isLocalAccount,
                isBusy = isBusy,
                onCreateVault = { passphrase, enableBio ->
                    viewModel.setupMasterPassphrase(passphrase, enableBio)
                },
                onSwitchModeOrAccount = performSignOutOrSwitchMode,
            )
        }

        is VaultLockState.Locked -> {
            val bioAvailable = BiometricKeyManager.checkCapability(context) != BiometricCapability.UNAVAILABLE
            VaultLockScreen(
                accountLabel = accountLabel,
                isLocalMode = isLocalAccount,
                canUseBiometrics = bioAvailable && settings.biometricEnabled && settings.hasWrappedKey,
                isBusy = isBusy,
                errorMessage = state.errorMessage,
                onUnlockPassphrase = { pass ->
                    viewModel.unlockWithPassphrase(pass, enrollBiometricsIfMissing = bioAvailable)
                },
                onTriggerBiometrics = triggerBiometricUnlock,
                onSwitchModeOrAccount = performSignOutOrSwitchMode,
            )
        }

        is VaultLockState.Error -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text("VAULT CONNECTION ISSUE", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = { viewModel.bootstrapVaultState() },
                        modifier = Modifier.testTag("vault_error_retry_button"),
                    ) {
                        Text("RETRY")
                    }
                }
            }
        }

        VaultLockState.Unlocked -> {
            var activeTab by remember { mutableStateOf(VaultTab.VAULT) }
            var subRoute by remember { mutableStateOf<VaultSubRoute>(VaultSubRoute.None) }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavRail = maxWidth >= 600.dp

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    bottomBar = {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            ClipboardCountdownBanner(
                                countdown = clipboardCountdown,
                                onWipeNow = { ClipboardAutoClearManager.wipeClipboardNow(context) },
                            )
                            if (!useNavRail && subRoute == VaultSubRoute.None) {
                                Surface(
                                    color = MaterialTheme.colorScheme.background,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                ) {
                                    NavigationBar(
                                        containerColor = MaterialTheme.colorScheme.background,
                                        modifier = Modifier.navigationBarsPadding(),
                                    ) {
                                        VaultTab.entries.forEach { tab ->
                                            val selected = activeTab == tab
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = { activeTab = tab },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = tab.label,
                                                        modifier = Modifier.size(22.dp),
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = tab.label.uppercase(),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        maxLines = 1,
                                                    )
                                                },
                                                colors = NavigationBarItemDefaults.colors(
                                                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                                    indicatorColor = MaterialTheme.colorScheme.primary,
                                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                ),
                                                modifier = Modifier.testTag(tab.testTag),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    },
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    ) {
                        if (useNavRail && subRoute == VaultSubRoute.None) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.background,
                                modifier = Modifier.fillMaxHeight(),
                            ) {
                                VaultTab.entries.forEach { tab ->
                                    val selected = activeTab == tab
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { activeTab = tab },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label,
                                            )
                                        },
                                        label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                            indicatorColor = MaterialTheme.colorScheme.primary,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                        modifier = Modifier.testTag(tab.testTag),
                                    )
                                }
                            }
                            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            when (val route = subRoute) {
                                is VaultSubRoute.Detail -> {
                                    val cred = credentials.firstOrNull { it.id == route.credentialId }
                                    if (cred == null) {
                                        subRoute = VaultSubRoute.None
                                    } else {
                                        CredentialDetailScreen(
                                            credential = cred,
                                            onBack = { subRoute = VaultSubRoute.None },
                                            onEdit = { subRoute = VaultSubRoute.Editor(existing = cred) },
                                            onDelete = {
                                                viewModel.deleteCredential(cred) {
                                                    subRoute = VaultSubRoute.None
                                                }
                                            },
                                            onToggleFavorite = { viewModel.toggleFavorite(cred) },
                                            onCopyField = { label, value ->
                                                viewModel.copySecret(context, label, value)
                                            },
                                        )
                                    }
                                }

                                is VaultSubRoute.Editor -> {
                                    CredentialEditorScreen(
                                        existing = route.existing,
                                        prefilledPassword = route.prefilledPassword,
                                        existingCategories = credentials.map { it.category }.distinct(),
                                        onBack = { subRoute = VaultSubRoute.None },
                                        onSave = { cred ->
                                            viewModel.saveCredential(cred) {
                                                subRoute = VaultSubRoute.None
                                            }
                                        },
                                    )
                                }

                                VaultSubRoute.SmartImport -> {
                                    SmartImportScreen(
                                        state = smartImportState,
                                        onBack = { subRoute = VaultSubRoute.None },
                                        onAnalyze = { rawText, attachments ->
                                            viewModel.analyzeWithAi(context, rawText, attachments)
                                        },
                                        onAnswerQuestion = { qId, ans ->
                                            viewModel.updateQuestionAnswer(qId, ans)
                                        },
                                        onSubmitAnswers = { viewModel.submitAnswersToAi() },
                                        onUpdateDraft = { viewModel.updateDraft(it) },
                                        onSetConflictAction = { tempId, act ->
                                            viewModel.setDraftConflictAction(tempId, act)
                                        },
                                        onRemoveDraft = { viewModel.removeDraft(it) },
                                        onCommitDrafts = { viewModel.commitSmartImportDrafts() },
                                        onReset = { viewModel.resetSmartImport() },
                                    )
                                }

                                VaultSubRoute.None -> {
                                    when (activeTab) {
                                        VaultTab.VAULT -> VaultHomeScreen(
                                            credentials = credentials,
                                            syncState = syncState,
                                            onCredentialClick = { cred ->
                                                subRoute = VaultSubRoute.Detail(cred.id)
                                            },
                                            onQuickCopyPassword = { cred ->
                                                viewModel.copySecret(context, "${cred.title} Password", cred.password)
                                            },
                                            onAddManualClick = {
                                                subRoute = VaultSubRoute.Editor(existing = null)
                                            },
                                            onOpenAiImport = {
                                                viewModel.resetSmartImport()
                                                subRoute = VaultSubRoute.SmartImport
                                            },
                                            onLockVault = { viewModel.lockVault() },
                                            onSyncNow = { viewModel.syncNow() },
                                        )

                                        VaultTab.GENERATOR -> GeneratorScreen(
                                            onCopyPassword = { pwd ->
                                                viewModel.copySecret(context, "Generated Password", pwd)
                                            },
                                            onCreateCredentialWithPassword = { pwd ->
                                                subRoute = VaultSubRoute.Editor(
                                                    existing = null,
                                                    prefilledPassword = pwd,
                                                )
                                            },
                                        )

                                        VaultTab.HEALTH -> HealthAuditScreen(
                                            report = securityReport,
                                            onFixCredential = { cred ->
                                                subRoute = VaultSubRoute.Editor(existing = cred)
                                            },
                                        )

                                        VaultTab.SUPPORT -> SupportScreen(
                                            accountEmail = signedInEmail,
                                            submissionState = supportState,
                                            history = supportHistory,
                                            onSubmitSupport = { payload ->
                                                viewModel.submitSupportRequest(payload)
                                            },
                                            onResetSubmission = { viewModel.resetSupportState() },
                                        )

                                        VaultTab.SETTINGS -> SettingsScreen(
                                            accountLabel = accountLabel,
                                            isLocalAccount = isLocalAccount,
                                            credentialCount = credentials.size,
                                            settings = settings,
                                            syncState = syncState,
                                            onToggleBiometrics = { enable ->
                                                if (enable) {
                                                    BiometricKeyManager.authenticateAndRun(
                                                        activity = activity,
                                                        title = "Enable Biometric Unlock",
                                                        subtitle = "Verify biometrics to wrap your vault key",
                                                        onAuthenticated = { viewModel.enableBiometricsFromUnlocked() },
                                                        onError = { /* Ignored on cancel */ },
                                                    )
                                                } else {
                                                    viewModel.disableBiometrics()
                                                }
                                            },
                                            onAutoLockChanged = { viewModel.setAutoLockSeconds(it) },
                                            onClipboardClearChanged = { viewModel.setClipboardClearSeconds(it) },
                                            onToggleCloudSync = { enabled ->
                                                viewModel.setCloudSyncEnabled(enabled)
                                            },
                                            onConnectGoogleForCloudSync = connectGoogleForCloudSync,
                                            onSyncNow = { viewModel.syncNow() },
                                            onExportEncryptedCsv = { uri, pass ->
                                                viewModel.exportEncryptedCsv(context, uri, pass)
                                            },
                                            onRestoreEncryptedCsv = { uri, pass ->
                                                viewModel.restoreEncryptedCsv(context, uri, pass)
                                            },
                                            onLockNow = { viewModel.lockVault() },
                                            onSignOutOrSwitchMode = performSignOutOrSwitchMode,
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
}
