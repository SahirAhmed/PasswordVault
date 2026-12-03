package com.example.autofill

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.text.InputType
import android.util.Log
import android.view.View
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import com.example.R
import com.example.data.local.VaultDatabase
import com.example.data.local.VaultPreferencesStore
import com.example.model.VaultCredential
import com.example.security.VaultCryptoManager
import com.example.security.VaultSessionHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID

private const val TAG = "VaultAutofillService"

data class ParsedAutofillFields(
    val usernameId: AutofillId? = null,
    val passwordId: AutofillId? = null,
    val webDomain: String? = null,
    val packageName: String? = null,
) {
    val hasAnyField: Boolean
        get() = usernameId != null || passwordId != null
}

@RequiresApi(Build.VERSION_CODES.O)
class VaultAutofillService : AutofillService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback,
    ) {
        val structure = request.fillContexts.lastOrNull()?.structure
        if (structure == null) {
            callback.onSuccess(null)
            return
        }

        val parsed = parseStructure(structure)
        if (!parsed.hasAnyField) {
            callback.onSuccess(null)
            return
        }

        val callingPkg = parsed.packageName
        if (callingPkg == packageName) {
            callback.onSuccess(null)
            return
        }

        val responseBuilder = FillResponse.Builder()

        if (VaultSessionHolder.isUnlocked.value && VaultSessionHolder.getMasterKey() != null) {
            val allCreds = VaultSessionHolder.getCachedCredentials()
            val matches = findMatchingCredentials(allCreds, parsed.webDomain, parsed.packageName)
            val candidates = if (matches.isNotEmpty()) matches else allCreds.take(4)

            if (candidates.isNotEmpty()) {
                candidates.take(6).forEach { cred ->
                    val dataset = buildCredentialDataset(this, cred, parsed.usernameId, parsed.passwordId)
                    if (dataset != null) {
                        responseBuilder.addDataset(dataset)
                    }
                }
            } else {
                addUnlockDataset(responseBuilder, parsed)
            }
        } else {
            addUnlockDataset(responseBuilder, parsed)
        }

        val saveIds = listOfNotNull(parsed.usernameId, parsed.passwordId).toTypedArray()
        if (saveIds.isNotEmpty()) {
            val saveType = when {
                parsed.usernameId != null && parsed.passwordId != null ->
                    SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD
                parsed.passwordId != null -> SaveInfo.SAVE_DATA_TYPE_PASSWORD
                else -> SaveInfo.SAVE_DATA_TYPE_USERNAME
            }
            responseBuilder.setSaveInfo(SaveInfo.Builder(saveType, saveIds).build())
        }

        callback.onSuccess(responseBuilder.build())
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure
        if (structure == null) {
            callback.onSuccess()
            return
        }

        val key = VaultSessionHolder.getMasterKey()
        val uid = VaultSessionHolder.getActiveUserId()
        if (key == null || uid.isNullOrBlank()) {
            callback.onSuccess()
            return
        }

        val extracted = extractValuesForSave(structure)
        if (extracted.password.isBlank() && extracted.username.isBlank()) {
            callback.onSuccess()
            return
        }

        serviceScope.launch {
            try {
                val dao = VaultDatabase.getInstance(applicationContext).vaultDao()
                val title = extracted.webDomain
                    ?.removePrefix("www.")
                    ?.substringBefore('.')
                    ?.replaceFirstChar { it.uppercaseChar() }
                    ?: extracted.packageName?.substringAfterLast('.')?.replaceFirstChar { it.uppercaseChar() }
                    ?: "Saved Login"
                val now = System.currentTimeMillis()
                val cred = VaultCredential(
                    id = UUID.randomUUID().toString(),
                    title = title,
                    username = extracted.username,
                    password = extracted.password,
                    url = extracted.webDomain?.let { "https://$it" }.orEmpty(),
                    packageName = extracted.packageName.orEmpty(),
                    category = "General",
                    notes = "Captured via Android Autofill",
                    passwordUpdatedAtMs = now,
                    updatedAtMs = now,
                )
                val blob = VaultCryptoManager.encryptCredential(cred, key)
                val tokens = VaultCryptoManager.computeMatchTokens(cred.url, cred.packageName, cred.title, key)
                dao.upsertItem(
                    com.example.data.local.EncryptedVaultItemEntity(
                        id = cred.id,
                        userId = uid,
                        ciphertext = blob.ciphertextBase64,
                        iv = blob.ivBase64,
                        matchTokensCsv = tokens.joinToString(","),
                        schemaVersion = VaultCryptoManager.SCHEMA_VERSION,
                        deleted = false,
                        clientUpdatedAtMs = now,
                        syncedToCloud = false,
                        existsInCloud = false,
                    ),
                )
                val updatedList = VaultSessionHolder.getCachedCredentials() + cred
                VaultSessionHolder.updateCachedCredentials(updatedList)
                VaultPreferencesStore(applicationContext).saveLastActiveUserId(uid)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save autofill credential", e)
            } finally {
                callback.onSuccess()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    private fun addUnlockDataset(builder: FillResponse.Builder, parsed: ParsedAutofillFields) {
        val presentation = RemoteViews(packageName, R.layout.autofill_suggestion_item).apply {
            setTextViewText(R.id.autofill_title, "Unlock Password Vault")
            setTextViewText(
                R.id.autofill_subtitle,
                parsed.webDomain ?: parsed.packageName ?: "Biometric or passphrase required",
            )
        }

        val authIntent = Intent(this, AutofillAuthActivity::class.java).apply {
            putExtra(AutofillAuthActivity.EXTRA_USERNAME_ID, parsed.usernameId)
            putExtra(AutofillAuthActivity.EXTRA_PASSWORD_ID, parsed.passwordId)
            putExtra(AutofillAuthActivity.EXTRA_WEB_DOMAIN, parsed.webDomain)
            putExtra(AutofillAuthActivity.EXTRA_PACKAGE_NAME, parsed.packageName)
        }

        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val sender = PendingIntent.getActivity(this, 1001, authIntent, flags).intentSender

        val datasetBuilder = Dataset.Builder(presentation)
        parsed.usernameId?.let { datasetBuilder.setValue(it, null) }
        parsed.passwordId?.let { datasetBuilder.setValue(it, null) }
        datasetBuilder.setAuthentication(sender)
        builder.addDataset(datasetBuilder.build())
    }

    companion object {
        fun buildCredentialDataset(
            context: Context,
            credential: VaultCredential,
            usernameId: AutofillId?,
            passwordId: AutofillId?,
        ): Dataset? {
            if (usernameId == null && passwordId == null) return null
            val presentation = RemoteViews(context.packageName, R.layout.autofill_suggestion_item).apply {
                setTextViewText(R.id.autofill_title, credential.title)
                setTextViewText(
                    R.id.autofill_subtitle,
                    credential.username.ifBlank { credential.category },
                )
            }
            val builder = Dataset.Builder(presentation)
            usernameId?.let { id ->
                builder.setValue(id, AutofillValue.forText(credential.username))
            }
            passwordId?.let { id ->
                builder.setValue(id, AutofillValue.forText(credential.password))
            }
            return builder.build()
        }

        fun findMatchingCredentials(
            credentials: List<VaultCredential>,
            webDomain: String?,
            packageName: String?,
        ): List<VaultCredential> {
            val normDomain = webDomain?.let { VaultCryptoManager.normalizeHost(it) }
            val normPkg = packageName?.trim()?.lowercase()
            if (normDomain == null && normPkg.isNullOrBlank()) return emptyList()

            return credentials.filter { cred ->
                val credHost = VaultCryptoManager.normalizeHost(cred.url)
                val domainMatch = normDomain != null && credHost != null && (
                    credHost == normDomain ||
                        credHost.endsWith(".$normDomain") ||
                        normDomain.endsWith(".$credHost")
                    )
                val pkgMatch = !normPkg.isNullOrBlank() && cred.packageName.equals(normPkg, ignoreCase = true)
                val titleMatch = normDomain != null &&
                    cred.title.lowercase().replace(" ", "")
                        .contains(normDomain.substringBefore('.'))
                domainMatch || pkgMatch || titleMatch
            }
        }

        fun parseStructure(structure: AssistStructure): ParsedAutofillFields {
            var usernameId: AutofillId? = null
            var passwordId: AutofillId? = null
            var webDomain: String? = null
            val pkg = structure.activityComponent?.packageName

            fun traverse(node: AssistStructure.ViewNode) {
                if (webDomain == null && !node.webDomain.isNullOrBlank()) {
                    webDomain = node.webDomain
                }
                val id = node.autofillId
                if (id != null && node.autofillType != View.AUTOFILL_TYPE_NONE) {
                    val hints = node.autofillHints?.map { it.lowercase() }.orEmpty()
                    val htmlType = node.htmlInfo?.attributes
                        ?.firstOrNull { it.first.equals("type", ignoreCase = true) }
                        ?.second?.lowercase().orEmpty()
                    val hintText = listOfNotNull(node.hint, node.idEntry, node.contentDescription?.toString())
                        .joinToString(" ").lowercase()
                    val inputType = node.inputType
                    val variation = inputType and InputType.TYPE_MASK_VARIATION

                    val isPassword = hints.any { it.contains("password") } ||
                        htmlType == "password" ||
                        variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                        hintText.contains("password") ||
                        hintText.contains("passcode")

                    val isUsername = !isPassword && (
                        hints.any { it.contains("username") || it.contains("email") } ||
                            htmlType == "email" ||
                            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
                            hintText.contains("email") ||
                            hintText.contains("username") ||
                            hintText.contains("login")
                        )

                    if (isPassword && passwordId == null) {
                        passwordId = id
                    } else if (isUsername && usernameId == null) {
                        usernameId = id
                    }
                }
                for (i in 0 until node.childCount) {
                    traverse(node.getChildAt(i))
                }
            }

            for (i in 0 until structure.windowNodeCount) {
                structure.getWindowNodeAt(i).rootViewNode?.let { traverse(it) }
            }

            return ParsedAutofillFields(
                usernameId = usernameId,
                passwordId = passwordId,
                webDomain = webDomain,
                packageName = pkg,
            )
        }
    }

    private data class CapturedSaveValues(
        val username: String,
        val password: String,
        val webDomain: String?,
        val packageName: String?,
    )

    private fun extractValuesForSave(structure: AssistStructure): CapturedSaveValues {
        var username = ""
        var password = ""
        var webDomain: String? = null
        val pkg = structure.activityComponent?.packageName

        fun traverse(node: AssistStructure.ViewNode) {
            if (webDomain == null && !node.webDomain.isNullOrBlank()) {
                webDomain = node.webDomain
            }
            val value = node.autofillValue?.takeIf { it.isText }?.textValue?.toString().orEmpty()
            if (value.isNotBlank()) {
                val hints = node.autofillHints?.map { it.lowercase() }.orEmpty()
                val hintText = listOfNotNull(node.hint, node.idEntry).joinToString(" ").lowercase()
                val variation = node.inputType and InputType.TYPE_MASK_VARIATION
                val isPassword = hints.any { it.contains("password") } ||
                    variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                    hintText.contains("password")
                val isUsername = !isPassword && (
                    hints.any { it.contains("username") || it.contains("email") } ||
                        variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                        hintText.contains("email") ||
                        hintText.contains("username")
                    )
                if (isPassword && password.isBlank()) password = value
                else if (isUsername && username.isBlank()) username = value
            }
            for (i in 0 until node.childCount) {
                traverse(node.getChildAt(i))
            }
        }

        for (i in 0 until structure.windowNodeCount) {
            structure.getWindowNodeAt(i).rootViewNode?.let { traverse(it) }
        }
        return CapturedSaveValues(username, password, webDomain, pkg)
    }
}
