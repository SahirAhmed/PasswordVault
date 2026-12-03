package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.vaultPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "password_vault_prefs",
)

const val LOCAL_VAULT_UID = "local_device_vault"

data class VaultSecuritySettings(
    val biometricEnabled: Boolean = false,
    val autoLockSeconds: Int = 60,
    val clipboardClearSeconds: Int = 30,
    val lastSyncMs: Long = 0L,
    val hasWrappedKey: Boolean = false,
    val cloudSyncEnabled: Boolean = false,
)

class VaultPreferencesStore(private val context: Context) {
    private val dataStore = context.applicationContext.vaultPreferencesDataStore

    private fun keyBiometricEnabled(uid: String) = booleanPreferencesKey("biometric_enabled_$uid")
    private fun keyWrappedMasterKey(uid: String) = stringPreferencesKey("wrapped_mvk_$uid")
    private fun keyWrappedMasterKeyIv(uid: String) = stringPreferencesKey("wrapped_mvk_iv_$uid")
    private fun keyLastSyncMs(uid: String) = longPreferencesKey("last_sync_ms_$uid")
    private fun keyCloudSyncEnabled(uid: String) = booleanPreferencesKey("cloud_sync_enabled_$uid")

    private val keyAutoLockSeconds = intPreferencesKey("auto_lock_seconds")
    private val keyClipboardClearSeconds = intPreferencesKey("clipboard_clear_seconds")
    private val keyActiveUid = stringPreferencesKey("last_active_uid")
    private val keyLocalOnlyMode = booleanPreferencesKey("local_only_vault_mode")

    fun observeLocalOnlyMode(): Flow<Boolean> {
        return dataStore.data.map { prefs -> prefs[keyLocalOnlyMode] ?: false }
    }

    suspend fun getLocalOnlyModeOnce(): Boolean {
        return dataStore.data.first()[keyLocalOnlyMode] ?: false
    }

    suspend fun setLocalOnlyMode(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[keyLocalOnlyMode] = enabled }
    }

    fun observeSettings(uid: String): Flow<VaultSecuritySettings> {
        val defaultCloudSync = uid != LOCAL_VAULT_UID
        return dataStore.data.map { prefs ->
            VaultSecuritySettings(
                biometricEnabled = prefs[keyBiometricEnabled(uid)] ?: false,
                autoLockSeconds = prefs[keyAutoLockSeconds] ?: 60,
                clipboardClearSeconds = prefs[keyClipboardClearSeconds] ?: 30,
                lastSyncMs = prefs[keyLastSyncMs(uid)] ?: 0L,
                hasWrappedKey = !prefs[keyWrappedMasterKey(uid)].isNullOrBlank() &&
                    !prefs[keyWrappedMasterKeyIv(uid)].isNullOrBlank(),
                cloudSyncEnabled = if (uid == LOCAL_VAULT_UID) {
                    false
                } else {
                    prefs[keyCloudSyncEnabled(uid)] ?: defaultCloudSync
                },
            )
        }
    }

    suspend fun getSettingsOnce(uid: String): VaultSecuritySettings {
        return observeSettings(uid).first()
    }

    suspend fun setCloudSyncEnabled(uid: String, enabled: Boolean) {
        if (uid == LOCAL_VAULT_UID) return
        dataStore.edit { prefs -> prefs[keyCloudSyncEnabled(uid)] = enabled }
    }

    suspend fun saveLastActiveUserId(uid: String) {
        dataStore.edit { prefs -> prefs[keyActiveUid] = uid }
    }

    suspend fun getLastActiveUserId(): String? {
        return dataStore.data.first()[keyActiveUid]
    }

    suspend fun saveWrappedMasterKey(uid: String, ciphertextBase64: String, ivBase64: String) {
        dataStore.edit { prefs ->
            prefs[keyWrappedMasterKey(uid)] = ciphertextBase64
            prefs[keyWrappedMasterKeyIv(uid)] = ivBase64
            prefs[keyBiometricEnabled(uid)] = true
        }
    }

    suspend fun getWrappedMasterKey(uid: String): Pair<String, String>? {
        val prefs = dataStore.data.first()
        val ct = prefs[keyWrappedMasterKey(uid)]
        val iv = prefs[keyWrappedMasterKeyIv(uid)]
        return if (!ct.isNullOrBlank() && !iv.isNullOrBlank()) ct to iv else null
    }

    suspend fun clearBiometricEnrollment(uid: String) {
        dataStore.edit { prefs ->
            prefs[keyBiometricEnabled(uid)] = false
            prefs.remove(keyWrappedMasterKey(uid))
            prefs.remove(keyWrappedMasterKeyIv(uid))
        }
    }

    suspend fun setAutoLockSeconds(seconds: Int) {
        dataStore.edit { prefs -> prefs[keyAutoLockSeconds] = seconds }
    }

    suspend fun setClipboardClearSeconds(seconds: Int) {
        dataStore.edit { prefs -> prefs[keyClipboardClearSeconds] = seconds }
    }

    suspend fun setLastSyncMs(uid: String, timestampMs: Long) {
        dataStore.edit { prefs -> prefs[keyLastSyncMs(uid)] = timestampMs }
    }
}
