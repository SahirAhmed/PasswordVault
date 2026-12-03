package com.example.security

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
private const val BIOMETRIC_WRAP_ALIAS = "password_vault_keystore_wrap_v1"
private const val TAG = "BiometricKeyManager"

enum class BiometricCapability {
    STRONG_AVAILABLE,
    DEVICE_AUTH_AVAILABLE,
    UNAVAILABLE,
}

object BiometricKeyManager {

    fun checkCapability(context: Context): BiometricCapability {
        val manager = BiometricManager.from(context)
        val strong = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        if (strong == BiometricManager.BIOMETRIC_SUCCESS) {
            return BiometricCapability.STRONG_AVAILABLE
        }
        val fallback = manager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
        return if (fallback == BiometricManager.BIOMETRIC_SUCCESS) {
            BiometricCapability.DEVICE_AUTH_AVAILABLE
        } else {
            BiometricCapability.UNAVAILABLE
        }
    }

    private fun getOrCreateKeystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(BIOMETRIC_WRAP_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val builder = KeyGenParameterSpec.Builder(
            BIOMETRIC_WRAP_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setInvalidatedByBiometricEnrollment(false)
        }
        keyGenerator.init(builder.build())
        return keyGenerator.generateKey()
    }

    fun wrapMasterKey(masterKey: SecretKey): EncryptedBlob {
        val wrapKey = getOrCreateKeystoreKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, wrapKey)
        val encrypted = cipher.doFinal(masterKey.encoded)
        return EncryptedBlob(
            ciphertextBase64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP),
        )
    }

    fun unwrapMasterKey(wrappedCiphertext: String, wrappedIv: String): SecretKey? {
        return try {
            val wrapKey = getOrCreateKeystoreKey()
            val iv = Base64.decode(wrappedIv, Base64.NO_WRAP)
            val encrypted = Base64.decode(wrappedCiphertext, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, wrapKey, GCMParameterSpec(128, iv))
            val rawMasterKey = cipher.doFinal(encrypted)
            VaultCryptoManager.secretKeyFromBytes(rawMasterKey)
        } catch (e: KeyPermanentlyInvalidatedException) {
            Log.w(TAG, "Keystore key invalidated after biometric enrollment change", e)
            deleteKeystoreKey()
            null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to unwrap master key", e)
            null
        }
    }

    fun deleteKeystoreKey() {
        try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (keyStore.containsAlias(BIOMETRIC_WRAP_ALIAS)) {
                keyStore.deleteEntry(BIOMETRIC_WRAP_ALIAS)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to delete keystore alias", e)
        }
    }

    fun authenticateAndRun(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        onAuthenticated: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val capability = checkCapability(activity)
        if (capability == BiometricCapability.UNAVAILABLE) {
            onError("No biometrics or screen lock enrolled on this device.")
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onAuthenticated()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                        errorCode != BiometricPrompt.ERROR_CANCELED
                    ) {
                        onError(errString.toString())
                    }
                }
            },
        )

        val promptBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            promptBuilder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            @Suppress("DEPRECATION")
            promptBuilder.setDeviceCredentialAllowed(true)
        }

        prompt.authenticate(promptBuilder.build())
    }
}
