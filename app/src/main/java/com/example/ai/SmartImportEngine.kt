package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.example.model.VaultCategories
import com.example.model.VaultCredential
import com.example.security.VaultCryptoManager
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID

private const val TAG = "SmartImportEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_INLINE_BYTES = 18 * 1024 * 1024 // Stay safely below 20MB limit

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

enum class ConflictAction {
    CREATE_NEW,
    UPDATE_EXISTING,
    SKIP,
}

data class UploadedAttachment(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val isImage: Boolean,
)

data class ImportedCredentialDraft(
    val tempId: String,
    val title: String,
    val username: String,
    val password: String,
    val url: String,
    val category: String,
    val notes: String,
    val confidence: String,
    val ambiguityNote: String,
    val matchedExistingId: String? = null,
    val matchedExistingTitle: String? = null,
    val conflictDescription: String? = null,
    val conflictAction: ConflictAction = ConflictAction.CREATE_NEW,
)

data class AiClarifyingQuestion(
    val id: String,
    val relatedTempId: String,
    val question: String,
    val reason: String,
    val suggestedAnswers: List<String>,
    val userAnswer: String = "",
)

data class SmartImportAnalysis(
    val summary: String,
    val drafts: List<ImportedCredentialDraft>,
    val questions: List<AiClarifyingQuestion>,
    val createdCategories: List<String>,
)

class SmartImportEngine {

    private val importResponseSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "Brief 1-sentence summary of extracted accounts and detected issues"),
            "entries" to Schema.array(
                description = "Extracted individual login credentials separated into clean entries",
                items = Schema.obj(
                    properties = mapOf(
                        "tempId" to Schema.string(description = "Unique short identifier such as entry_1"),
                        "title" to Schema.string(description = "Clean service or account name, e.g. Netflix, Chase Bank, GitHub"),
                        "username" to Schema.string(description = "Email, username, phone, or account ID"),
                        "password" to Schema.string(description = "Extracted password exactly as written without modifying characters"),
                        "url" to Schema.string(description = "Inferred or extracted website URL such as https://github.com, or empty string if unknown"),
                        "category" to Schema.string(description = "Logical category such as Banking, Work, Email, Social, Shopping, Developer, Streaming, Travel, or a custom category name"),
                        "notes" to Schema.string(description = "Any extra details like PIN, security Q&A, recovery hints, or context"),
                        "confidence" to Schema.enumeration(
                            values = listOf("HIGH", "MEDIUM", "LOW"),
                            description = "Confidence level of this parsed entry",
                        ),
                        "ambiguityNote" to Schema.string(description = "Short note describing any uncertainty or internal conflict for this entry, or empty string"),
                    ),
                ),
            ),
            "questions" to Schema.array(
                description = "Clarifying questions to ask the user whenever an upload has conflicts, duplicates with different passwords, missing service names, unreadable screenshot regions, or ambiguous fields. Empty list if everything is unambiguous.",
                items = Schema.obj(
                    properties = mapOf(
                        "id" to Schema.string(description = "Unique question ID such as q_1"),
                        "relatedTempId" to Schema.string(description = "tempId of the related entry, or empty string if general"),
                        "question" to Schema.string(description = "Clear, concise question for the user"),
                        "reason" to Schema.string(description = "Why this needs clarification (e.g. Duplicate account, Missing password, Ambiguous label)"),
                        "suggestedAnswers" to Schema.array(
                            items = Schema.string(),
                            description = "2 to 3 short quick-reply options the user can tap",
                        ),
                    ),
                ),
            ),
        ),
    )

    private val systemPrompt = content {
        text(
            """
            You are the AI Credential Organizer inside Password Vault.
            Your job is to take ANY unformatted user input — messy pasted notes, screenshots/photos of handwritten or digital notes, exported CSV/JSON/TXT/PDF files, or mixed dumps — and cleanly separate them into structured login credentials grouped into intuitive categories.

            Strict rules:
            1. Preserve passwords and usernames EXACTLY character-for-character. Never invent or hallucinate a password.
            2. Organize entries into clean, useful categories (prefer existing categories: ${VaultCategories.PRESET.joinToString(", ")}, or create a clean concise custom category when clearly appropriate, e.g. "Crypto", "Healthcare", "Education").
            3. Detect conflicts and ambiguities proactively! If the uploaded content contains:
               - Two different passwords for the same service/account
               - A username + password without a clear service/site name
               - Partially obscured, blurry, or cut-off text in a screenshot or file
               - Ambiguous labels where it is unclear whether a string is a password, PIN, or recovery code
               - A file format or content that cannot be cleanly resolved
               ALWAYS add a concise, actionable question to the `questions` array with 2-3 helpful `suggestedAnswers` AND still include your best-effort draft in `entries` with `confidence` set to "MEDIUM" or "LOW" and an `ambiguityNote`.
            4. If an uploaded image or file contains no credentials at all, return an empty `entries` list and add a helpful question explaining what was seen and asking how the user wants to proceed.
            5. Output valid JSON strictly adhering to the response schema.
            """.trimIndent(),
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = importResponseSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt,
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt,
        )
    }

    suspend fun analyzeUnformattedInput(
        context: Context,
        rawText: String,
        attachments: List<UploadedAttachment>,
        existingCredentials: List<VaultCredential>,
    ): Result<SmartImportAnalysis> = withContext(Dispatchers.IO) {
        try {
            // Only send non-secret existing category names & service titles (NEVER existing passwords!)
            val existingCategories = existingCredentials.map { it.category }.distinct().take(20)
            val existingServiceNames = existingCredentials.map { it.title }.distinct().take(40)

            val preparedBitmaps = mutableListOf<Pair<String, Bitmap>>()
            val preparedBinaryFiles = mutableListOf<Triple<String, String, ByteArray>>()
            val extractedFileTexts = mutableListOf<Pair<String, String>>()

            for (att in attachments) {
                val mime = att.mimeType.lowercase()
                if (att.isImage || mime.startsWith("image/")) {
                    val bitmap = decodeScaledBitmap(context, att.uri, maxDim = 1600)
                    if (bitmap != null) {
                        preparedBitmaps.add(att.displayName to bitmap)
                    }
                } else if (isTextLikeMime(mime, att.displayName)) {
                    val textBody = readTextFromUri(context, att.uri)
                    if (textBody.isNotBlank()) {
                        extractedFileTexts.add(att.displayName to textBody)
                    }
                } else {
                    val bytes = readBytesBounded(context, att.uri)
                    if (bytes != null && bytes.isNotEmpty()) {
                        val effectiveMime = mime.ifBlank { "application/octet-stream" }
                        preparedBinaryFiles.add(Triple(att.displayName, effectiveMime, bytes))
                    }
                }
            }

            val promptContent = content {
                text(
                    buildString {
                        appendLine("Analyze and organize the following unformatted credential input.")
                        if (existingCategories.isNotEmpty()) {
                            appendLine("User's existing vault categories: ${existingCategories.joinToString(", ")}")
                        }
                        if (existingServiceNames.isNotEmpty()) {
                            appendLine("Existing account titles in vault (for conflict awareness only): ${existingServiceNames.joinToString(", ")}")
                        }
                        if (rawText.isNotBlank()) {
                            appendLine("\n--- PASTED RAW NOTES ---")
                            appendLine(rawText.take(30_000))
                        }
                        for ((fileName, body) in extractedFileTexts) {
                            appendLine("\n--- UPLOADED FILE: $fileName ---")
                            appendLine(body.take(30_000))
                        }
                    },
                )
                for ((name, bitmap) in preparedBitmaps) {
                    text("Attached image/screenshot: $name")
                    image(bitmap)
                }
                for ((name, mime, bytes) in preparedBinaryFiles) {
                    text("Attached document: $name ($mime)")
                    inlineData(bytes, mime)
                }
            }

            val jsonString = streamWithFailover { model ->
                val buffer = StringBuilder()
                model.generateContentStream(promptContent).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }

            if (jsonString.isBlank()) {
                return@withContext Result.failure(IllegalStateException("AI returned an empty analysis."))
            }

            val parsed = parseAnalysisJson(jsonString, existingCredentials)
            Result.success(parsed)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Smart import timed out", e)
            Result.failure(Exception("AI analysis timed out. Try a smaller batch or tap Retry."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Smart import failed", e)
            Result.failure(Exception(e.localizedMessage ?: "Failed to analyze credentials with AI."))
        }
    }

    suspend fun resolveWithAnswers(
        previousDrafts: List<ImportedCredentialDraft>,
        answeredQuestions: List<AiClarifyingQuestion>,
        existingCredentials: List<VaultCredential>,
    ): Result<SmartImportAnalysis> = withContext(Dispatchers.IO) {
        try {
            val draftsJson = JSONArray().apply {
                previousDrafts.forEach { d ->
                    put(
                        JSONObject().apply {
                            put("tempId", d.tempId)
                            put("title", d.title)
                            put("username", d.username)
                            put("password", d.password)
                            put("url", d.url)
                            put("category", d.category)
                            put("notes", d.notes)
                            put("confidence", d.confidence)
                            put("ambiguityNote", d.ambiguityNote)
                        },
                    )
                }
            }

            val qaBlock = buildString {
                answeredQuestions.forEachIndexed { idx, q ->
                    appendLine("Q${idx + 1} (for ${q.relatedTempId.ifBlank { "general" }}): ${q.question}")
                    appendLine("User answer: ${q.userAnswer.ifBlank { "(No answer provided)" }}")
                }
            }

            val refinementPrompt = content {
                text(
                    """
                    Update and finalize the credential drafts below using the user's answers to your clarifying questions.
                    - Apply every user answer accurately (rename services, resolve duplicates, remove discarded entries, move fields, assign categories).
                    - Only include new questions if a genuine ambiguity still remains; otherwise return an empty `questions` array.
                    - Preserve all unaffected entries exactly as they were.

                    Current drafts JSON:
                    $draftsJson

                    User's answers:
                    $qaBlock
                    """.trimIndent(),
                )
            }

            val jsonString = streamWithFailover { model ->
                val buffer = StringBuilder()
                model.generateContentStream(refinementPrompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }

            if (jsonString.isBlank()) {
                return@withContext Result.failure(IllegalStateException("AI returned an empty refinement."))
            }

            val parsed = parseAnalysisJson(jsonString, existingCredentials)
            Result.success(parsed)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Refinement timed out", e)
            Result.failure(Exception("Refinement timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Refinement failed", e)
            Result.failure(Exception(e.localizedMessage ?: "Failed to apply answers with AI."))
        }
    }

    private fun parseAnalysisJson(
        jsonString: String,
        existingCredentials: List<VaultCredential>,
    ): SmartImportAnalysis {
        val root = JSONObject(jsonString)
        val summary = root.optString("summary", "Organized credentials ready for review.")
        val entriesArr = root.optJSONArray("entries") ?: JSONArray()
        val questionsArr = root.optJSONArray("questions") ?: JSONArray()

        val drafts = mutableListOf<ImportedCredentialDraft>()
        val categories = linkedSetOf<String>()
        val seenKeys = mutableMapOf<String, Int>()

        for (i in 0 until entriesArr.length()) {
            val obj = entriesArr.optJSONObject(i) ?: continue
            val tempId = obj.optString("tempId", "entry_${i + 1}").ifBlank { "entry_${i + 1}" }
            val title = obj.optString("title", "").trim().ifBlank { "Untitled Account" }
            val username = obj.optString("username", "").trim()
            val password = obj.optString("password", "")
            val url = obj.optString("url", "").trim()
            val category = obj.optString("category", "General").trim().ifBlank { "General" }
            val notes = obj.optString("notes", "").trim()
            val confidence = obj.optString("confidence", "MEDIUM").uppercase()
            val ambiguityNote = obj.optString("ambiguityNote", "").trim()

            categories.add(category)

            // Local-only conflict detection against existing decrypted vault (passwords stay 100% local)
            val existingMatch = findLocalVaultConflict(title, username, url, existingCredentials)
            val internalKey = "${title.lowercase()}|${username.lowercase()}"
            val isInternalDuplicate = seenKeys.containsKey(internalKey)
            seenKeys[internalKey] = i

            val conflictDesc = when {
                existingMatch != null && existingMatch.password == password ->
                    "Matches existing vault entry \"${existingMatch.title}\" with identical password."
                existingMatch != null ->
                    "Conflicts with existing vault entry \"${existingMatch.title}\" (different password)."
                isInternalDuplicate ->
                    "Duplicate entry found within this upload for \"$title\"."
                else -> null
            }

            val defaultAction = when {
                existingMatch != null && existingMatch.password == password -> ConflictAction.SKIP
                existingMatch != null -> ConflictAction.UPDATE_EXISTING
                else -> ConflictAction.CREATE_NEW
            }

            drafts.add(
                ImportedCredentialDraft(
                    tempId = tempId,
                    title = title,
                    username = username,
                    password = password,
                    url = url,
                    category = category,
                    notes = notes,
                    confidence = confidence,
                    ambiguityNote = ambiguityNote,
                    matchedExistingId = existingMatch?.id,
                    matchedExistingTitle = existingMatch?.title,
                    conflictDescription = conflictDesc,
                    conflictAction = defaultAction,
                ),
            )
        }

        val questions = mutableListOf<AiClarifyingQuestion>()
        for (i in 0 until questionsArr.length()) {
            val qObj = questionsArr.optJSONObject(i) ?: continue
            val qText = qObj.optString("question", "").trim()
            if (qText.isBlank()) continue
            val suggestionsArr = qObj.optJSONArray("suggestedAnswers") ?: JSONArray()
            val suggestions = (0 until suggestionsArr.length())
                .map { suggestionsArr.optString(it).trim() }
                .filter { it.isNotBlank() }
                .take(4)
            questions.add(
                AiClarifyingQuestion(
                    id = qObj.optString("id", "q_${i + 1}").ifBlank { "q_${i + 1}" },
                    relatedTempId = qObj.optString("relatedTempId", "").trim(),
                    question = qText,
                    reason = qObj.optString("reason", "Clarification needed").trim(),
                    suggestedAnswers = suggestions,
                ),
            )
        }

        return SmartImportAnalysis(
            summary = summary,
            drafts = drafts,
            questions = questions,
            createdCategories = categories.toList(),
        )
    }

    private fun findLocalVaultConflict(
        title: String,
        username: String,
        url: String,
        existing: List<VaultCredential>,
    ): VaultCredential? {
        val normTitle = title.trim().lowercase()
        val normUser = username.trim().lowercase()
        val normHost = VaultCryptoManager.normalizeHost(url)
        return existing.firstOrNull { item ->
            val sameHost = normHost != null && VaultCryptoManager.normalizeHost(item.url) == normHost
            val sameTitle = item.title.trim().equals(normTitle, ignoreCase = true)
            val sameUser = normUser.isNotBlank() && item.username.trim().equals(normUser, ignoreCase = true)
            (sameTitle && sameUser) || (sameHost && sameUser) || (sameTitle && normUser.isBlank())
        }
    }

    private suspend fun <T> streamWithFailover(
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; failing over to gemini-3.5-flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient failure; failing over to gemini-3.5-flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private fun isTextLikeMime(mime: String, fileName: String): Boolean {
        val lowerName = fileName.lowercase()
        return mime.startsWith("text/") ||
            mime == "application/json" ||
            mime == "application/xml" ||
            lowerName.endsWith(".txt") ||
            lowerName.endsWith(".csv") ||
            lowerName.endsWith(".md") ||
            lowerName.endsWith(".json") ||
            lowerName.endsWith(".tsv") ||
            lowerName.endsWith(".log")
    }

    private fun readTextFromUri(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = stream.readBytes().take(512 * 1024).toByteArray()
                String(bytes, StandardCharsets.UTF_8)
            }.orEmpty()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read text URI $uri", e)
            ""
        }
    }

    private fun readBytesBounded(context: Context, uri: Uri): ByteArray? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = stream.read(chunk)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_INLINE_BYTES) {
                        throw IllegalArgumentException("File exceeds 18 MB upload limit.")
                    }
                    buffer.write(chunk, 0, read)
                }
                buffer.toByteArray()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read binary URI $uri", e)
            null
        }
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            var sampleSize = 1
            val longest = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
            while (longest / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to decode bitmap $uri", e)
            null
        }
    }

    companion object {
        fun resolveDisplayName(context: Context, uri: Uri): String {
            return try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    } ?: uri.lastPathSegment ?: "Uploaded File"
            } catch (_: Exception) {
                uri.lastPathSegment ?: "Uploaded File"
            }
        }
    }
}
