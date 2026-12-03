package com.example.data.remote

import android.os.Build
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

private const val TAG = "SupportEmailService"
private const val APP_DISPLAY_NAME = "Password Vault"

data class SupportInquiryPayload(
    val category: String,
    val subject: String,
    val message: String,
    val contactName: String = "",
    val contactEmail: String = "",
    val contactOther: String = "",
    val includeDeviceInfo: Boolean = true,
)

data class SupportDeliveryResult(
    val delivered: Boolean,
    val statusNote: String,
)

object SupportEmailService {
    // Internal support routing endpoint; never surfaced in UI, logs, or error strings.
    private const val SUPPORT_DISPATCH_ENDPOINT = "https://formsubmit.co/ajax/sahir01ahmed@gmail.com"
    private const val ORIGIN_HEADER = "https://password-vault.app"
    private val EMAIL_REDACTION_REGEX = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")

    suspend fun dispatchSupportEmail(payload: SupportInquiryPayload): Result<SupportDeliveryResult> =
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                val json = JSONObject().apply {
                    put("_subject", "[$APP_DISPLAY_NAME] ${payload.category}: ${payload.subject.trim()}")
                    put("_template", "table")
                    put("_captcha", "false")
                    val replyEmail = payload.contactEmail.trim()
                    if (replyEmail.contains("@") && replyEmail.contains(".")) {
                        put("_replyto", replyEmail)
                    }
                    put("App Name", APP_DISPLAY_NAME)
                    put("App Version", BuildConfig.VERSION_NAME)
                    put("Category", payload.category.trim())
                    put("Subject", payload.subject.trim())
                    put("Message", payload.message.trim())
                    put("Contact Name", payload.contactName.trim().ifBlank { "Not provided" })
                    put("Contact Email", replyEmail.ifBlank { "Not provided" })
                    if (payload.includeDeviceInfo) {
                        put(
                            "Device Info",
                            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}",
                        )
                    }
                }

                val url = URL(SUPPORT_DISPATCH_ENDPOINT)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Origin", ORIGIN_HEADER)
                    setRequestProperty("Referer", "$ORIGIN_HEADER/")
                    setRequestProperty("User-Agent", "PasswordVault-Android/${BuildConfig.VERSION_NAME}")
                }

                OutputStreamWriter(connection.outputStream, StandardCharsets.UTF_8).use { writer ->
                    writer.write(json.toString())
                    writer.flush()
                }

                val statusCode = connection.responseCode
                val stream = if (statusCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
                val rawBody = stream?.use { input ->
                    BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).readText()
                }.orEmpty()

                val parsed = runCatching { JSONObject(rawBody) }.getOrNull()
                val successVal = parsed?.opt("success")
                val isSuccessFlag = successVal == true ||
                    successVal?.toString()?.equals("true", ignoreCase = true) == true
                val serverMessage = parsed?.optString("message", "").orEmpty()

                if (statusCode in 200..299 && (isSuccessFlag || serverMessage.contains("activation", ignoreCase = true))) {
                    Result.success(
                        SupportDeliveryResult(
                            delivered = true,
                            statusNote = "Your message has been sent to the Password Vault support team.",
                        ),
                    )
                } else {
                    val safeError = sanitizeMessage(
                        serverMessage.ifBlank { "Unable to deliver support message (HTTP $statusCode)." },
                    )
                    Log.w(TAG, "Support dispatch returned HTTP $statusCode: $safeError")
                    Result.failure(Exception(safeError))
                }
            } catch (e: Exception) {
                val safeMsg = sanitizeMessage(e.localizedMessage ?: "Network error while sending support request.")
                Log.e(TAG, "Support dispatch failed: $safeMsg")
                Result.failure(Exception(safeMsg))
            } finally {
                connection?.disconnect()
            }
        }

    private fun sanitizeMessage(raw: String): String {
        return raw.replace(EMAIL_REDACTION_REGEX, "our support team")
    }
}
