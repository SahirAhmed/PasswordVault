package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

data class VaultCredential(
    val id: String,
    val title: String,
    val username: String,
    val password: String,
    val url: String = "",
    val packageName: String = "",
    val category: String = "General",
    val notes: String = "",
    val favorite: Boolean = false,
    val passwordUpdatedAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

object VaultCategories {
    val PRESET = listOf(
        "Banking",
        "Work",
        "Email",
        "Social",
        "Shopping",
        "Developer",
        "Streaming",
        "Travel",
        "General",
    )
}

@Keep
@IgnoreExtraProperties
data class VaultMetaDocument(
    @DocumentId val id: String = "",
    val userId: String = "",
    val kdfSalt: String = "",
    val kdfIterations: Long = 310_000L,
    val verifierCiphertext: String = "",
    val verifierIv: String = "",
    val schemaVersion: Long = 1L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class EncryptedVaultItemDocument(
    @DocumentId val id: String = "",
    val userId: String = "",
    val ciphertext: String = "",
    val iv: String = "",
    val matchTokens: List<String> = emptyList(),
    val schemaVersion: Long = 1L,
    val deleted: Boolean = false,
    val clientUpdatedAtMs: Long = 0L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class SupportRequestDocument(
    @DocumentId val id: String = "",
    val userId: String = "",
    val appName: String = "Password Vault",
    val category: String = "General",
    val subject: String = "",
    val message: String = "",
    val contactName: String = "",
    val contactEmail: String = "",
    val contactOther: String = "",
    val status: String = "SENT",
    val createdAt: Timestamp? = null,
)

