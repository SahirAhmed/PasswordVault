package com.example.security

import android.util.Base64
import com.example.model.VaultCredential
import org.json.JSONObject
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedBlob(
    val ciphertextBase64: String,
    val ivBase64: String,
)

object VaultCryptoManager {
    const val DEFAULT_KDF_ITERATIONS = 310_000
    const val SCHEMA_VERSION = 1
    private const val AES_KEY_BITS = 256
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val SALT_BYTES = 32
    private const val VERIFIER_SENTINEL = "PASSWORD_VAULT_ZERO_KNOWLEDGE_VERIFIER_V1"
    private const val CSV_BACKUP_PREFIX = "PV1"

    private val secureRandom = SecureRandom()

    fun generateSaltBase64(): String {
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)
        return Base64.encodeToString(salt, Base64.NO_WRAP)
    }

    fun deriveMasterKey(
        passphrase: CharArray,
        saltBase64: String,
        iterations: Int = DEFAULT_KDF_ITERATIONS,
    ): SecretKey {
        val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
        val spec = PBEKeySpec(passphrase, salt, iterations, AES_KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val keyBytes = factory.generateSecret(spec).encoded
            SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun secretKeyFromBytes(rawKey: ByteArray): SecretKey {
        require(rawKey.size == 32) { "AES-256 key must be 32 bytes." }
        return SecretKeySpec(rawKey.copyOf(), "AES")
    }

    fun encryptBytes(plaintext: ByteArray, key: SecretKey): EncryptedBlob {
        val iv = ByteArray(GCM_IV_BYTES)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedBlob(
            ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
        )
    }

    fun decryptBytes(ciphertextBase64: String, ivBase64: String, key: SecretKey): ByteArray {
        val ciphertext = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
        val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    fun createVerifier(key: SecretKey): EncryptedBlob {
        return encryptBytes(VERIFIER_SENTINEL.toByteArray(StandardCharsets.UTF_8), key)
    }

    fun verifyKey(key: SecretKey, verifierCiphertext: String, verifierIv: String): Boolean {
        return try {
            val decrypted = decryptBytes(verifierCiphertext, verifierIv, key)
            val expected = VERIFIER_SENTINEL.toByteArray(StandardCharsets.UTF_8)
            MessageDigest.isEqual(decrypted, expected)
        } catch (_: Exception) {
            false
        }
    }

    fun encryptCredential(credential: VaultCredential, key: SecretKey): EncryptedBlob {
        val json = JSONObject().apply {
            put("title", credential.title)
            put("username", credential.username)
            put("password", credential.password)
            put("url", credential.url)
            put("packageName", credential.packageName)
            put("category", credential.category)
            put("notes", credential.notes)
            put("favorite", credential.favorite)
            put("passwordUpdatedAtMs", credential.passwordUpdatedAtMs)
        }
        return encryptBytes(json.toString().toByteArray(StandardCharsets.UTF_8), key)
    }

    fun decryptCredential(
        id: String,
        ciphertextBase64: String,
        ivBase64: String,
        updatedAtMs: Long,
        key: SecretKey,
    ): VaultCredential {
        val plaintext = decryptBytes(ciphertextBase64, ivBase64, key)
        val json = JSONObject(String(plaintext, StandardCharsets.UTF_8))
        return VaultCredential(
            id = id,
            title = json.optString("title", ""),
            username = json.optString("username", ""),
            password = json.optString("password", ""),
            url = json.optString("url", ""),
            packageName = json.optString("packageName", ""),
            category = json.optString("category", "General").ifBlank { "General" },
            notes = json.optString("notes", ""),
            favorite = json.optBoolean("favorite", false),
            passwordUpdatedAtMs = json.optLong("passwordUpdatedAtMs", updatedAtMs),
            updatedAtMs = updatedAtMs,
        )
    }

    fun computeMatchTokens(
        url: String,
        packageName: String,
        title: String,
        key: SecretKey,
    ): List<String> {
        val candidates = linkedSetOf<String>()
        normalizeHost(url)?.let { host ->
            candidates.add("dom:$host")
            val parts = host.split('.')
            if (parts.size >= 2) {
                val baseDomain = parts.takeLast(2).joinToString(".")
                candidates.add("dom:$baseDomain")
                candidates.add("brand:${parts[parts.size - 2]}")
            }
        }
        val cleanPkg = packageName.trim().lowercase()
        if (cleanPkg.isNotBlank()) {
            candidates.add("pkg:$cleanPkg")
            cleanPkg.split('.').filter { it.length >= 3 && it !in setOf("com", "org", "net", "app", "android") }
                .forEach { token -> candidates.add("brand:$token") }
        }
        val cleanTitle = title.trim().lowercase().replace(Regex("[^a-z0-9]"), "")
        if (cleanTitle.length >= 3) {
            candidates.add("brand:$cleanTitle")
        }
        return candidates.take(12).map { hmacToken(it, key) }
    }

    fun computeQueryMatchTokens(
        webDomain: String?,
        packageName: String?,
        key: SecretKey,
    ): Set<String> {
        val candidates = linkedSetOf<String>()
        webDomain?.let { dom ->
            normalizeHost(dom)?.let { host ->
                candidates.add("dom:$host")
                val parts = host.split('.')
                if (parts.size >= 2) {
                    candidates.add("dom:${parts.takeLast(2).joinToString(".")}")
                    candidates.add("brand:${parts[parts.size - 2]}")
                }
            }
        }
        packageName?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { pkg ->
            candidates.add("pkg:$pkg")
            pkg.split('.').filter { it.length >= 3 && it !in setOf("com", "org", "net", "app", "android") }
                .forEach { token -> candidates.add("brand:$token") }
        }
        return candidates.map { hmacToken(it, key) }.toSet()
    }

    fun normalizeHost(rawUrl: String): String? {
        val trimmed = rawUrl.trim().lowercase()
        if (trimmed.isBlank()) return null
        return try {
            val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            val host = URI(withScheme).host?.removePrefix("www.")?.trim()
            host?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            trimmed.removePrefix("https://").removePrefix("http://").removePrefix("www.")
                .substringBefore('/').substringBefore(':').takeIf { it.isNotBlank() }
        }
    }

    private fun hmacToken(value: String, key: SecretKey): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.encoded, "HmacSHA256"))
        val digest = mac.doFinal("pv_match:$value".toByteArray(StandardCharsets.UTF_8))
        return Base64.encodeToString(digest, Base64.NO_WRAP).take(32)
    }

    fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun encryptCsvBackup(
        credentials: List<VaultCredential>,
        passphrase: CharArray,
    ): ByteArray {
        val csv = buildCsv(credentials)
        val salt = generateSaltBase64()
        val key = deriveMasterKey(passphrase, salt, DEFAULT_KDF_ITERATIONS)
        val blob = encryptBytes(csv.toByteArray(StandardCharsets.UTF_8), key)
        val payload = listOf(
            CSV_BACKUP_PREFIX,
            DEFAULT_KDF_ITERATIONS.toString(),
            salt,
            blob.ivBase64,
            blob.ciphertextBase64,
        ).joinToString("|")
        return payload.toByteArray(StandardCharsets.UTF_8)
    }

    fun decryptCsvBackup(
        rawBytes: ByteArray,
        passphrase: CharArray,
    ): List<VaultCredential> {
        val content = String(rawBytes, StandardCharsets.UTF_8).trim()
        val parts = content.split('|')
        require(parts.size == 5 && parts[0] == CSV_BACKUP_PREFIX) {
            "Unsupported or corrupted encrypted backup file."
        }
        val iterations = parts[1].toIntOrNull()
            ?: throw IllegalArgumentException("Invalid backup key derivation header.")
        require(iterations in 10_000..1_000_000) { "Invalid backup iteration count." }
        val key = deriveMasterKey(passphrase, parts[2], iterations)
        val decryptedBytes = decryptBytes(parts[4], parts[3], key)
        val csvText = String(decryptedBytes, StandardCharsets.UTF_8)
        return parseCsv(csvText)
    }

    private fun buildCsv(credentials: List<VaultCredential>): String {
        val sb = StringBuilder()
        sb.appendLine("title,username,password,url,category,notes,packageName,favorite")
        credentials.forEach { item ->
            sb.append(csvEscape(item.title)).append(',')
            sb.append(csvEscape(item.username)).append(',')
            sb.append(csvEscape(item.password)).append(',')
            sb.append(csvEscape(item.url)).append(',')
            sb.append(csvEscape(item.category)).append(',')
            sb.append(csvEscape(item.notes)).append(',')
            sb.append(csvEscape(item.packageName)).append(',')
            sb.appendLine(item.favorite.toString())
        }
        return sb.toString()
    }

    private fun csvEscape(field: String): String {
        val needsQuotes = field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) {
            "\"${field.replace("\"", "\"\"")}\""
        } else {
            field
        }
    }

    private fun parseCsv(csv: String): List<VaultCredential> {
        val rows = parseCsvRows(csv)
        if (rows.isEmpty()) return emptyList()
        val dataRows = if (rows.first().firstOrNull()?.equals("title", ignoreCase = true) == true) {
            rows.drop(1)
        } else {
            rows
        }
        val now = System.currentTimeMillis()
        return dataRows.mapNotNull { cols ->
            val title = cols.getOrNull(0).orEmpty().trim()
            val username = cols.getOrNull(1).orEmpty().trim()
            val password = cols.getOrNull(2).orEmpty()
            if (title.isBlank() && username.isBlank() && password.isBlank()) return@mapNotNull null
            VaultCredential(
                id = java.util.UUID.randomUUID().toString(),
                title = title.ifBlank { username.ifBlank { "Imported Login" } },
                username = username,
                password = password,
                url = cols.getOrNull(3).orEmpty().trim(),
                category = cols.getOrNull(4).orEmpty().trim().ifBlank { "General" },
                notes = cols.getOrNull(5).orEmpty().trim(),
                packageName = cols.getOrNull(6).orEmpty().trim(),
                favorite = cols.getOrNull(7)?.equals("true", ignoreCase = true) == true,
                passwordUpdatedAtMs = now,
                updatedAtMs = now,
            )
        }
    }

    private fun parseCsvRows(input: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val currentField = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < input.length && input[i + 1] == '"') {
                        currentField.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    currentField.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(currentField.toString())
                        currentField.clear()
                    }
                    '\n' -> {
                        currentRow.add(currentField.toString())
                        currentField.clear()
                        if (currentRow.any { it.isNotEmpty() }) rows.add(currentRow)
                        currentRow = mutableListOf()
                    }
                    '\r' -> Unit
                    else -> currentField.append(ch)
                }
            }
            i++
        }
        if (currentField.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(currentField.toString())
            if (currentRow.any { it.isNotEmpty() }) rows.add(currentRow)
        }
        return rows
    }
}
