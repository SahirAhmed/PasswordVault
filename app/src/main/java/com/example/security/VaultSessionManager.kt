package com.example.security

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import com.example.model.VaultCredential
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.crypto.SecretKey

object VaultSessionHolder {
    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    @Volatile
    private var activeMasterKey: SecretKey? = null

    @Volatile
    private var activeUserId: String? = null

    @Volatile
    private var cachedCredentials: List<VaultCredential> = emptyList()

    @Volatile
    private var lastBackgroundTimestampMs: Long = 0L

    fun unlock(userId: String, masterKey: SecretKey) {
        activeUserId = userId
        activeMasterKey = masterKey
        lastBackgroundTimestampMs = 0L
        _isUnlocked.value = true
    }

    fun updateCachedCredentials(credentials: List<VaultCredential>) {
        cachedCredentials = credentials
    }

    fun getMasterKey(): SecretKey? = activeMasterKey

    fun getActiveUserId(): String? = activeUserId

    fun getCachedCredentials(): List<VaultCredential> = cachedCredentials

    fun markBackgrounded(nowMs: Long = System.currentTimeMillis()) {
        if (_isUnlocked.value) {
            lastBackgroundTimestampMs = nowMs
        }
    }

    fun checkAutoLockOnForeground(autoLockSeconds: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!_isUnlocked.value || lastBackgroundTimestampMs == 0L) return false
        if (autoLockSeconds == 0) {
            lock()
            return true
        }
        val elapsedSeconds = (nowMs - lastBackgroundTimestampMs) / 1000L
        lastBackgroundTimestampMs = 0L
        if (autoLockSeconds > 0 && elapsedSeconds >= autoLockSeconds) {
            lock()
            return true
        }
        return false
    }

    fun lock() {
        activeMasterKey = null
        cachedCredentials = emptyList()
        lastBackgroundTimestampMs = 0L
        _isUnlocked.value = false
    }

    fun clearAll() {
        lock()
        activeUserId = null
    }
}

data class ClipboardCountdown(
    val label: String,
    val remainingSeconds: Int,
    val totalSeconds: Int,
)

object ClipboardAutoClearManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var clearJob: Job? = null
    private var lastCopiedSecret: String? = null

    private val _countdown = MutableStateFlow<ClipboardCountdown?>(null)
    val countdown: StateFlow<ClipboardCountdown?> = _countdown.asStateFlow()

    fun copySensitive(
        context: Context,
        label: String,
        value: String,
        clearAfterSeconds: Int,
    ) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, value).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
        }
        clipboard.setPrimaryClip(clip)
        lastCopiedSecret = value

        clearJob?.cancel()
        if (clearAfterSeconds <= 0) {
            _countdown.value = null
            return
        }

        val appContext = context.applicationContext
        clearJob = scope.launch {
            for (remaining in clearAfterSeconds downTo 1) {
                _countdown.value = ClipboardCountdown(
                    label = label,
                    remainingSeconds = remaining,
                    totalSeconds = clearAfterSeconds,
                )
                delay(1000L)
            }
            wipeClipboardNow(appContext)
        }
    }

    fun wipeClipboardNow(context: Context) {
        clearJob?.cancel()
        clearJob = null
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        try {
            val currentText = clipboard?.primaryClip?.getItemAt(0)?.text?.toString()
            if (lastCopiedSecret == null || currentText == lastCopiedSecret) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    clipboard?.clearPrimaryClip()
                } else {
                    clipboard?.setPrimaryClip(ClipData.newPlainText("", ""))
                }
            }
        } catch (_: Exception) {
            // Ignore platform clipboard access exceptions when backgrounded
        } finally {
            lastCopiedSecret = null
            _countdown.value = null
        }
    }
}
