package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ConflictAction
import com.example.ai.ImportedCredentialDraft
import com.example.ai.SmartImportAnalysis
import com.example.ai.SmartImportEngine
import com.example.ai.UploadedAttachment
import com.example.data.VaultRepository
import com.example.data.local.LOCAL_VAULT_UID
import com.example.data.local.VaultMetaEntity
import com.example.data.local.VaultSecuritySettings
import com.example.data.remote.SupportEmailService
import com.example.data.remote.SupportInquiryPayload
import com.example.model.SupportRequestDocument
import com.example.model.VaultCredential
import com.example.security.BiometricKeyManager
import com.example.security.ClipboardAutoClearManager
import com.example.security.SecurityAuditEngine
import com.example.security.VaultCryptoManager
import com.example.security.VaultSecurityReport
import com.example.security.VaultSessionHolder
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.crypto.SecretKey

private const val TAG = "VaultViewModel"

sealed interface VaultLockState {
    data object Loading : VaultLockState
    data object NeedsSetup : VaultLockState
    data class Locked(val meta: VaultMetaEntity, val errorMessage: String? = null) : VaultLockState
    data object Unlocked : VaultLockState
    data class Error(val message: String) : VaultLockState
}

sealed interface SyncBannerState {
    data object Idle : SyncBannerState
    data object LocalOnly : SyncBannerState
    data object Syncing : SyncBannerState
    data class Synced(val count: Int) : SyncBannerState
    data class Error(val message: String) : SyncBannerState
}

sealed interface SmartImportUiState {
    data object Input : SmartImportUiState
    data object Analyzing : SmartImportUiState
    data class Review(
        val analysis: SmartImportAnalysis,
        val isRefining: Boolean = false,
        val isSaving: Boolean = false,
        val inlineError: String? = null,
    ) : SmartImportUiState

    data class Completed(val savedCount: Int, val updatedCount: Int, val skippedCount: Int) : SmartImportUiState
    data class Error(val message: String) : SmartImportUiState
}

sealed interface SupportSubmissionState {
    data object Idle : SupportSubmissionState
    data object Sending : SupportSubmissionState
    data class Sent(val message: String) : SupportSubmissionState
    data class Error(val message: String) : SupportSubmissionState
}

class VaultViewModel(
    val uid: String,
    private val repository: VaultRepository,
    private val smartImportEngine: SmartImportEngine = SmartImportEngine(),
) : ViewModel() {

    val isLocalAccount: Boolean = uid == LOCAL_VAULT_UID

    private val _lockState = MutableStateFlow<VaultLockState>(VaultLockState.Loading)
    val lockState: StateFlow<VaultLockState> = _lockState.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _syncState = MutableStateFlow<SyncBannerState>(
        if (isLocalAccount) SyncBannerState.LocalOnly else SyncBannerState.Idle,
    )
    val syncState: StateFlow<SyncBannerState> = _syncState.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _smartImportState = MutableStateFlow<SmartImportUiState>(SmartImportUiState.Input)
    val smartImportState: StateFlow<SmartImportUiState> = _smartImportState.asStateFlow()

    private val _supportState = MutableStateFlow<SupportSubmissionState>(SupportSubmissionState.Idle)
    val supportState: StateFlow<SupportSubmissionState> = _supportState.asStateFlow()

    private val _activeKeyFlow = MutableStateFlow<SecretKey?>(null)
    private var cachedMeta: VaultMetaEntity? = null
    private var cloudSyncJob: Job? = null

    val settings: StateFlow<VaultSecuritySettings> = repository.preferencesStore
        .observeSettings(uid)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = VaultSecuritySettings(cloudSyncEnabled = !isLocalAccount),
        )

    val credentials: StateFlow<List<VaultCredential>> = combine(
        repository.observeLocalItems(uid),
        _activeKeyFlow,
    ) { entities, key ->
        if (key == null) {
            emptyList()
        } else {
            val decrypted = withContext(Dispatchers.Default) {
                repository.decryptEntities(entities, key)
            }.sortedWith(compareByDescending<VaultCredential> { it.favorite }.thenBy { it.title.lowercase() })
            VaultSessionHolder.updateCachedCredentials(decrypted)
            decrypted
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = emptyList(),
    )

    val securityReport: StateFlow<VaultSecurityReport> = credentials
        .combine(_activeKeyFlow) { list, key ->
            if (key == null) SecurityAuditEngine.analyze(emptyList())
            else SecurityAuditEngine.analyze(list)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = SecurityAuditEngine.analyze(emptyList()),
        )

    val supportHistory: StateFlow<List<SupportRequestDocument>> = repository
        .observeSupportRequests(uid)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList(),
        )

    init {
        viewModelScope.launch {
            repository.preferencesStore.saveLastActiveUserId(uid)
            bootstrapVaultState()
        }
    }

    private suspend fun isCloudSyncActive(): Boolean {
        if (isLocalAccount) return false
        return repository.preferencesStore.getSettingsOnce(uid).cloudSyncEnabled
    }

    fun bootstrapVaultState() {
        viewModelScope.launch {
            _lockState.value = VaultLockState.Loading
            val existingKey = VaultSessionHolder.getMasterKey()
            val existingUid = VaultSessionHolder.getActiveUserId()
            val cloudEnabled = isCloudSyncActive()

            val metaResult = repository.loadVaultMeta(uid, cloudSyncEnabled = cloudEnabled)
            metaResult.fold(
                onSuccess = { meta ->
                    cachedMeta = meta
                    when {
                        meta == null -> {
                            _lockState.value = VaultLockState.NeedsSetup
                        }
                        existingKey != null && existingUid == uid && VaultSessionHolder.isUnlocked.value -> {
                            _activeKeyFlow.value = existingKey
                            _lockState.value = VaultLockState.Unlocked
                            refreshSyncListener(cloudEnabled)
                        }
                        else -> {
                            _lockState.value = VaultLockState.Locked(meta)
                        }
                    }
                },
                onFailure = { error ->
                    _lockState.value = VaultLockState.Error(
                        error.localizedMessage ?: "Unable to reach encrypted vault metadata.",
                    )
                },
            )
        }
    }

    fun setupMasterPassphrase(passphrase: String, enableBiometrics: Boolean) {
        if (passphrase.length < 10) {
            _statusBanner.value = "Master Passphrase must be at least 10 characters."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            val cloudEnabled = isCloudSyncActive()
            val result = repository.initializeVault(
                uid = uid,
                passphrase = passphrase.toCharArray(),
                cloudSyncEnabled = cloudEnabled,
            )
            _isBusy.value = false
            result.fold(
                onSuccess = { (meta, key) ->
                    cachedMeta = meta
                    VaultSessionHolder.unlock(uid, key)
                    _activeKeyFlow.value = key
                    if (enableBiometrics) {
                        runCatching {
                            val wrapped = BiometricKeyManager.wrapMasterKey(key)
                            repository.preferencesStore.saveWrappedMasterKey(
                                uid = uid,
                                ciphertextBase64 = wrapped.ciphertextBase64,
                                ivBase64 = wrapped.ivBase64,
                            )
                        }.onFailure {
                            Log.w(TAG, "Biometric key wrapping skipped: ${it.message}")
                        }
                    }
                    _lockState.value = VaultLockState.Unlocked
                    refreshSyncListener(cloudEnabled)
                    _statusBanner.value = if (cloudEnabled) {
                        "AES-256-GCM vault initialized and synced."
                    } else {
                        "AES-256-GCM local vault initialized on this device."
                    }
                },
                onFailure = { err ->
                    _statusBanner.value = err.localizedMessage ?: "Failed to initialize vault."
                },
            )
        }
    }

    fun unlockWithPassphrase(passphrase: String, enrollBiometricsIfMissing: Boolean = false) {
        val meta = cachedMeta ?: return
        if (passphrase.isEmpty()) {
            _lockState.value = VaultLockState.Locked(meta, "Enter your Master Passphrase.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            val derived = withContext(Dispatchers.Default) {
                VaultCryptoManager.deriveMasterKey(
                    passphrase = passphrase.toCharArray(),
                    saltBase64 = meta.kdfSalt,
                    iterations = meta.kdfIterations,
                )
            }
            val valid = withContext(Dispatchers.Default) {
                VaultCryptoManager.verifyKey(derived, meta.verifierCiphertext, meta.verifierIv)
            }
            _isBusy.value = false

            if (valid) {
                VaultSessionHolder.unlock(uid, derived)
                _activeKeyFlow.value = derived
                if (enrollBiometricsIfMissing && !settings.value.hasWrappedKey) {
                    runCatching {
                        val wrapped = BiometricKeyManager.wrapMasterKey(derived)
                        repository.preferencesStore.saveWrappedMasterKey(
                            uid,
                            wrapped.ciphertextBase64,
                            wrapped.ivBase64,
                        )
                    }
                }
                _lockState.value = VaultLockState.Unlocked
                refreshSyncListener(isCloudSyncActive())
            } else {
                _lockState.value = VaultLockState.Locked(meta, "Incorrect Master Passphrase. Try again.")
            }
        }
    }

    fun completeBiometricUnlock() {
        val meta = cachedMeta ?: return
        viewModelScope.launch {
            val wrapped = repository.preferencesStore.getWrappedMasterKey(uid)
            if (wrapped == null) {
                _lockState.value = VaultLockState.Locked(
                    meta,
                    "Unlock once with your Master Passphrase to bind Biometrics on this device.",
                )
                return@launch
            }
            val key = withContext(Dispatchers.Default) {
                BiometricKeyManager.unwrapMasterKey(wrapped.first, wrapped.second)
            }
            if (key == null) {
                repository.preferencesStore.clearBiometricEnrollment(uid)
                _lockState.value = VaultLockState.Locked(
                    meta,
                    "Biometric key expired. Please unlock with your Master Passphrase.",
                )
                return@launch
            }
            val verified = withContext(Dispatchers.Default) {
                VaultCryptoManager.verifyKey(key, meta.verifierCiphertext, meta.verifierIv)
            }
            if (verified) {
                VaultSessionHolder.unlock(uid, key)
                _activeKeyFlow.value = key
                _lockState.value = VaultLockState.Unlocked
                refreshSyncListener(isCloudSyncActive())
            } else {
                repository.preferencesStore.clearBiometricEnrollment(uid)
                _lockState.value = VaultLockState.Locked(
                    meta,
                    "Stored biometric key does not match vault. Enter Master Passphrase.",
                )
            }
        }
    }

    fun lockVault() {
        cloudSyncJob?.cancel()
        cloudSyncJob = null
        VaultSessionHolder.lock()
        _activeKeyFlow.value = null
        cachedMeta?.let { meta ->
            _lockState.value = VaultLockState.Locked(meta)
        }
    }

    fun checkAutoLock() {
        val locked = VaultSessionHolder.checkAutoLockOnForeground(settings.value.autoLockSeconds)
        if (locked) {
            cloudSyncJob?.cancel()
            cloudSyncJob = null
            _activeKeyFlow.value = null
            cachedMeta?.let { _lockState.value = VaultLockState.Locked(it) }
        }
    }

    fun prepareForSignOut(context: Context) {
        cloudSyncJob?.cancel()
        cloudSyncJob = null
        ClipboardAutoClearManager.wipeClipboardNow(context)
        VaultSessionHolder.clearAll()
        _activeKeyFlow.value = null
    }

    fun setCloudSyncEnabled(enabled: Boolean) {
        if (isLocalAccount) return
        viewModelScope.launch {
            repository.preferencesStore.setCloudSyncEnabled(uid, enabled)
            if (enabled) {
                _syncState.value = SyncBannerState.Syncing
                val res = repository.syncNow(uid)
                res.fold(
                    onSuccess = { count ->
                        _syncState.value = SyncBannerState.Synced(count)
                        startCloudSyncListener()
                        _statusBanner.value = "End-to-end encrypted cloud sync enabled."
                    },
                    onFailure = { err ->
                        _syncState.value = SyncBannerState.Error(err.localizedMessage ?: "Sync paused.")
                        startCloudSyncListener()
                        _statusBanner.value = "Cloud sync enabled (will sync when connected)."
                    },
                )
            } else {
                cloudSyncJob?.cancel()
                cloudSyncJob = null
                _syncState.value = SyncBannerState.LocalOnly
                _statusBanner.value = "Cloud sync paused. Credentials will be saved locally only."
            }
        }
    }

    private fun refreshSyncListener(cloudEnabled: Boolean) {
        if (!cloudEnabled || isLocalAccount) {
            cloudSyncJob?.cancel()
            cloudSyncJob = null
            _syncState.value = SyncBannerState.LocalOnly
            return
        }
        startCloudSyncListener()
    }

    private fun startCloudSyncListener() {
        if (isLocalAccount) {
            _syncState.value = SyncBannerState.LocalOnly
            return
        }
        cloudSyncJob?.cancel()
        cloudSyncJob = viewModelScope.launch {
            _syncState.value = SyncBannerState.Syncing
            repository.observeCloudSync(uid)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    _syncState.value = SyncBannerState.Error(
                        root.message ?: "Cloud sync paused (offline).",
                    )
                }
                .collect { count ->
                    _syncState.value = SyncBannerState.Synced(count)
                }
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            if (!isCloudSyncActive()) {
                _syncState.value = SyncBannerState.LocalOnly
                _statusBanner.value = "Vault is in Local-Only mode. Enable Cloud Sync in Settings to back up to the cloud."
                return@launch
            }
            _syncState.value = SyncBannerState.Syncing
            val res = repository.syncNow(uid)
            res.fold(
                onSuccess = { count ->
                    _syncState.value = SyncBannerState.Synced(count)
                    _statusBanner.value = "End-to-end encrypted cloud sync complete."
                },
                onFailure = { err ->
                    _syncState.value = SyncBannerState.Error(err.localizedMessage ?: "Sync failed.")
                    _statusBanner.value = "Sync failed: ${err.localizedMessage ?: "Check connection"}"
                },
            )
        }
    }

    fun saveCredential(credential: VaultCredential, onDone: () -> Unit = {}) {
        val key = _activeKeyFlow.value ?: return
        viewModelScope.launch {
            val cloudEnabled = isCloudSyncActive()
            val res = repository.saveCredential(uid, credential, key, cloudSyncEnabled = cloudEnabled)
            res.fold(
                onSuccess = { syncedToCloud ->
                    _statusBanner.value = if (syncedToCloud) {
                        "Saved & encrypted \"${credential.title}\"."
                    } else {
                        "Saved & encrypted \"${credential.title}\" locally."
                    }
                    onDone()
                },
                onFailure = { err ->
                    _statusBanner.value = "Saved locally; cloud sync pending (${err.localizedMessage ?: "offline"})."
                    onDone()
                },
            )
        }
    }

    fun deleteCredential(credential: VaultCredential, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val cloudEnabled = isCloudSyncActive()
            val res = repository.deleteCredential(uid, credential.id, cloudSyncEnabled = cloudEnabled)
            res.fold(
                onSuccess = {
                    _statusBanner.value = "Deleted \"${credential.title}\"."
                    onDone()
                },
                onFailure = {
                    _statusBanner.value = "Deleted locally; cloud sync will update when online."
                    onDone()
                },
            )
        }
    }

    fun toggleFavorite(credential: VaultCredential) {
        saveCredential(credential.copy(favorite = !credential.favorite))
    }

    fun enableBiometricsFromUnlocked() {
        val key = _activeKeyFlow.value ?: return
        viewModelScope.launch {
            runCatching {
                val wrapped = BiometricKeyManager.wrapMasterKey(key)
                repository.preferencesStore.saveWrappedMasterKey(
                    uid,
                    wrapped.ciphertextBase64,
                    wrapped.ivBase64,
                )
            }.onSuccess {
                _statusBanner.value = "Biometric Quick Unlock enabled."
            }.onFailure { err ->
                _statusBanner.value = "Could not enable biometrics: ${err.localizedMessage}"
            }
        }
    }

    fun disableBiometrics() {
        viewModelScope.launch {
            repository.preferencesStore.clearBiometricEnrollment(uid)
            _statusBanner.value = "Biometric Quick Unlock disabled."
        }
    }

    fun setAutoLockSeconds(seconds: Int) {
        viewModelScope.launch {
            repository.preferencesStore.setAutoLockSeconds(seconds)
        }
    }

    fun setClipboardClearSeconds(seconds: Int) {
        viewModelScope.launch {
            repository.preferencesStore.setClipboardClearSeconds(seconds)
        }
    }

    fun copySecret(context: Context, label: String, value: String) {
        ClipboardAutoClearManager.copySensitive(
            context = context,
            label = label,
            value = value,
            clearAfterSeconds = settings.value.clipboardClearSeconds,
        )
    }

    fun exportEncryptedCsv(context: Context, targetUri: Uri, exportPassphrase: String) {
        if (exportPassphrase.length < 6) {
            _statusBanner.value = "Backup passphrase must be at least 6 characters."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            val list = credentials.value
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val encryptedBytes = VaultCryptoManager.encryptCsvBackup(
                        credentials = list,
                        passphrase = exportPassphrase.toCharArray(),
                    )
                    context.contentResolver.openOutputStream(targetUri)?.use { out ->
                        out.write(encryptedBytes)
                        out.flush()
                    } ?: throw IllegalStateException("Could not open backup destination.")
                    list.size
                }
            }
            _isBusy.value = false
            result.fold(
                onSuccess = { count ->
                    _statusBanner.value = "Exported $count encrypted credentials to backup file."
                },
                onFailure = { err ->
                    _statusBanner.value = "Export failed: ${err.localizedMessage}"
                },
            )
        }
    }

    fun restoreEncryptedCsv(context: Context, sourceUri: Uri, backupPassphrase: String) {
        val key = _activeKeyFlow.value ?: return
        if (backupPassphrase.isEmpty()) {
            _statusBanner.value = "Enter the passphrase used to encrypt this backup."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            val cloudEnabled = isCloudSyncActive()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val rawBytes = context.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Unable to read backup file.")
                    val restored = VaultCryptoManager.decryptCsvBackup(rawBytes, backupPassphrase.toCharArray())
                    var imported = 0
                    for (cred in restored) {
                        repository.saveCredential(uid, cred, key, cloudSyncEnabled = cloudEnabled)
                        imported++
                    }
                    imported
                }
            }
            _isBusy.value = false
            result.fold(
                onSuccess = { count ->
                    _statusBanner.value = "Restored & encrypted $count credentials from backup."
                },
                onFailure = { err ->
                    _statusBanner.value = "Restore failed: ${err.localizedMessage ?: "Wrong passphrase or invalid file"}"
                },
            )
        }
    }

    // --- Support Requests ---

    fun submitSupportRequest(payload: SupportInquiryPayload) {
        val trimmedSubject = payload.subject.trim()
        val trimmedMessage = payload.message.trim()
        if (trimmedSubject.length < 2) {
            _supportState.value = SupportSubmissionState.Error("Please enter a brief subject (at least 2 characters).")
            return
        }
        if (trimmedMessage.length < 5) {
            _supportState.value = SupportSubmissionState.Error("Please describe your question or issue (at least 5 characters).")
            return
        }
        viewModelScope.launch {
            _supportState.value = SupportSubmissionState.Sending
            val deliveryResult = SupportEmailService.dispatchSupportEmail(payload)
            deliveryResult.fold(
                onSuccess = { result ->
                    repository.recordSupportRequest(
                        uid = uid,
                        payload = payload,
                        status = "SENT",
                    )
                    _supportState.value = SupportSubmissionState.Sent(result.statusNote)
                    _statusBanner.value = "Support message sent."
                },
                onFailure = { err ->
                    _supportState.value = SupportSubmissionState.Error(
                        err.localizedMessage ?: "Could not deliver support message. Check your connection and try again.",
                    )
                },
            )
        }
    }

    fun resetSupportState() {
        _supportState.value = SupportSubmissionState.Idle
    }

    // --- AI Smart Import Flows ---

    fun resetSmartImport() {
        _smartImportState.value = SmartImportUiState.Input
    }

    fun analyzeWithAi(context: Context, rawText: String, attachments: List<UploadedAttachment>) {
        if (rawText.isBlank() && attachments.isEmpty()) {
            _smartImportState.value = SmartImportUiState.Error("Paste notes or attach a screenshot/file first.")
            return
        }
        viewModelScope.launch {
            _smartImportState.value = SmartImportUiState.Analyzing
            val result = smartImportEngine.analyzeUnformattedInput(
                context = context,
                rawText = rawText,
                attachments = attachments,
                existingCredentials = credentials.value,
            )
            result.fold(
                onSuccess = { analysis ->
                    _smartImportState.value = SmartImportUiState.Review(analysis)
                },
                onFailure = { err ->
                    _smartImportState.value = SmartImportUiState.Error(
                        err.localizedMessage ?: "AI analysis failed.",
                    )
                },
            )
        }
    }

    fun updateQuestionAnswer(questionId: String, answer: String) {
        val current = _smartImportState.value as? SmartImportUiState.Review ?: return
        val updatedQuestions = current.analysis.questions.map { q ->
            if (q.id == questionId) q.copy(userAnswer = answer) else q
        }
        _smartImportState.value = current.copy(
            analysis = current.analysis.copy(questions = updatedQuestions),
            inlineError = null,
        )
    }

    fun submitAnswersToAi() {
        val current = _smartImportState.value as? SmartImportUiState.Review ?: return
        val answered = current.analysis.questions.filter { it.userAnswer.isNotBlank() }
        if (answered.isEmpty()) {
            _smartImportState.value = current.copy(inlineError = "Select or type an answer to refine with AI.")
            return
        }
        viewModelScope.launch {
            _smartImportState.value = current.copy(isRefining = true, inlineError = null)
            val result = smartImportEngine.resolveWithAnswers(
                previousDrafts = current.analysis.drafts,
                answeredQuestions = current.analysis.questions,
                existingCredentials = credentials.value,
            )
            result.fold(
                onSuccess = { refined ->
                    _smartImportState.value = SmartImportUiState.Review(refined)
                },
                onFailure = { err ->
                    _smartImportState.value = current.copy(
                        isRefining = false,
                        inlineError = err.localizedMessage ?: "Could not refine drafts with AI.",
                    )
                },
            )
        }
    }

    fun updateDraft(updated: ImportedCredentialDraft) {
        val current = _smartImportState.value as? SmartImportUiState.Review ?: return
        val newList = current.analysis.drafts.map { if (it.tempId == updated.tempId) updated else it }
        _smartImportState.value = current.copy(
            analysis = current.analysis.copy(drafts = newList),
        )
    }

    fun setDraftConflictAction(tempId: String, action: ConflictAction) {
        val current = _smartImportState.value as? SmartImportUiState.Review ?: return
        val newList = current.analysis.drafts.map {
            if (it.tempId == tempId) it.copy(conflictAction = action) else it
        }
        _smartImportState.value = current.copy(
            analysis = current.analysis.copy(drafts = newList),
        )
    }

    fun removeDraft(tempId: String) {
        val current = _smartImportState.value as? SmartImportUiState.Review ?: return
        val newList = current.analysis.drafts.filterNot { it.tempId == tempId }
        _smartImportState.value = current.copy(
            analysis = current.analysis.copy(drafts = newList),
        )
    }

    fun commitSmartImportDrafts() {
        val current = _smartImportState.value as? SmartImportUiState.Review ?: return
        val key = _activeKeyFlow.value ?: return
        viewModelScope.launch {
            _smartImportState.value = current.copy(isSaving = true, inlineError = null)
            val cloudEnabled = isCloudSyncActive()
            var saved = 0
            var updated = 0
            var skipped = 0
            val now = System.currentTimeMillis()
            val existingById = credentials.value.associateBy { it.id }

            for (draft in current.analysis.drafts) {
                when (draft.conflictAction) {
                    ConflictAction.SKIP -> {
                        skipped++
                    }
                    ConflictAction.UPDATE_EXISTING -> {
                        val existing = draft.matchedExistingId?.let { existingById[it] }
                        val targetId = existing?.id ?: UUID.randomUUID().toString()
                        val cred = VaultCredential(
                            id = targetId,
                            title = draft.title.ifBlank { existing?.title ?: "Account" },
                            username = draft.username.ifBlank { existing?.username.orEmpty() },
                            password = draft.password.ifBlank { existing?.password.orEmpty() },
                            url = draft.url.ifBlank { existing?.url.orEmpty() },
                            packageName = existing?.packageName.orEmpty(),
                            category = draft.category.ifBlank { existing?.category ?: "General" },
                            notes = draft.notes.ifBlank { existing?.notes.orEmpty() },
                            favorite = existing?.favorite ?: false,
                            passwordUpdatedAtMs = now,
                            updatedAtMs = now,
                        )
                        repository.saveCredential(uid, cred, key, cloudSyncEnabled = cloudEnabled)
                        if (existing != null) updated++ else saved++
                    }
                    ConflictAction.CREATE_NEW -> {
                        val cred = VaultCredential(
                            id = UUID.randomUUID().toString(),
                            title = draft.title.ifBlank { "Imported Login" },
                            username = draft.username,
                            password = draft.password,
                            url = draft.url,
                            category = draft.category.ifBlank { "General" },
                            notes = draft.notes,
                            passwordUpdatedAtMs = now,
                            updatedAtMs = now,
                        )
                        repository.saveCredential(uid, cred, key, cloudSyncEnabled = cloudEnabled)
                        saved++
                    }
                }
            }
            _smartImportState.value = SmartImportUiState.Completed(saved, updated, skipped)
            _statusBanner.value = "Encrypted & imported ${saved + updated} credentials into your vault."
        }
    }

    fun dismissStatusBanner() {
        _statusBanner.value = null
    }

    override fun onCleared() {
        cloudSyncJob?.cancel()
        super.onCleared()
    }
}
