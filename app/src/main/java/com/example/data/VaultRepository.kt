package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.local.EncryptedVaultItemEntity
import com.example.data.local.LOCAL_VAULT_UID
import com.example.data.local.LocalSupportRequestEntity
import com.example.data.local.VaultDao
import com.example.data.local.VaultDatabase
import com.example.data.local.VaultMetaEntity
import com.example.data.local.VaultPreferencesStore
import com.example.data.remote.OperationType
import com.example.data.remote.SupportInquiryPayload
import com.example.data.remote.handleFirestoreError
import com.example.model.EncryptedVaultItemDocument
import com.example.model.SupportRequestDocument
import com.example.model.VaultCredential
import com.example.model.VaultMetaDocument
import com.example.security.VaultCryptoManager
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.UUID
import javax.crypto.SecretKey

private const val TAG = "VaultRepository"
private const val META_PROFILE_DOC_ID = "profile"

class VaultRepository(
    private val db: FirebaseFirestore,
    private val dao: VaultDao,
    val preferencesStore: VaultPreferencesStore,
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id),
        ),
        dao = VaultDatabase.getInstance(context).vaultDao(),
        preferencesStore = VaultPreferencesStore(context),
    )

    private val auth = Firebase.auth

    private fun isCloudAllowed(uid: String, cloudSyncEnabled: Boolean): Boolean {
        return uid != LOCAL_VAULT_UID && cloudSyncEnabled && auth.currentUser?.uid == uid
    }

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("User must be signed in with Google before accessing the cloud vault.")
        }
        return uid
    }

    private fun metaDocRef(uid: String) =
        db.collection("users").document(uid).collection("vault_meta").document(META_PROFILE_DOC_ID)

    private fun itemsCollection(uid: String) =
        db.collection("users").document(uid).collection("vault_items")

    private fun supportRequestsCollection(uid: String) =
        db.collection("users").document(uid).collection("support_requests")

    suspend fun loadVaultMeta(
        uid: String,
        cloudSyncEnabled: Boolean,
    ): Result<VaultMetaEntity?> = withContext(Dispatchers.IO) {
        if (!isCloudAllowed(uid, cloudSyncEnabled)) {
            return@withContext Result.success(dao.getMeta(uid))
        }
        val docPath = "users/$uid/vault_meta/$META_PROFILE_DOC_ID"
        try {
            val activeUid = requireUserId()
            require(activeUid == uid) { "Authenticated user mismatch." }
            val snapshot = metaDocRef(uid).get().await()
            if (snapshot.exists()) {
                val doc = snapshot.toObject(
                    VaultMetaDocument::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )
                if (doc != null && doc.kdfSalt.isNotBlank() && doc.verifierCiphertext.isNotBlank()) {
                    val entity = VaultMetaEntity(
                        userId = uid,
                        kdfSalt = doc.kdfSalt,
                        kdfIterations = doc.kdfIterations.toInt().coerceIn(100_000, 1_000_000),
                        verifierCiphertext = doc.verifierCiphertext,
                        verifierIv = doc.verifierIv,
                        schemaVersion = doc.schemaVersion.toInt().coerceIn(1, 10),
                        syncedToCloud = true,
                        updatedAtMs = doc.updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
                    )
                    dao.upsertMeta(entity)
                    return@withContext Result.success(entity)
                }
            }
            val local = dao.getMeta(uid)
            Result.success(local)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docPath)
            val local = dao.getMeta(uid)
            if (local != null) {
                Result.success(local)
            } else {
                Result.failure(e)
            }
        }
    }

    suspend fun initializeVault(
        uid: String,
        passphrase: CharArray,
        cloudSyncEnabled: Boolean,
    ): Result<Pair<VaultMetaEntity, SecretKey>> = withContext(Dispatchers.IO) {
        val docPath = "users/$uid/vault_meta/$META_PROFILE_DOC_ID"
        try {
            val salt = VaultCryptoManager.generateSaltBase64()
            val iterations = VaultCryptoManager.DEFAULT_KDF_ITERATIONS
            val masterKey = VaultCryptoManager.deriveMasterKey(passphrase, salt, iterations)
            val verifier = VaultCryptoManager.createVerifier(masterKey)
            val now = System.currentTimeMillis()
            val shouldSyncCloud = isCloudAllowed(uid, cloudSyncEnabled)

            if (shouldSyncCloud) {
                val activeUid = requireUserId()
                require(activeUid == uid) { "Authenticated user mismatch." }
                val payload = mapOf(
                    "userId" to uid,
                    "kdfSalt" to salt,
                    "kdfIterations" to iterations,
                    "verifierCiphertext" to verifier.ciphertextBase64,
                    "verifierIv" to verifier.ivBase64,
                    "schemaVersion" to VaultCryptoManager.SCHEMA_VERSION,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                metaDocRef(uid).set(payload).await()
            }

            val entity = VaultMetaEntity(
                userId = uid,
                kdfSalt = salt,
                kdfIterations = iterations,
                verifierCiphertext = verifier.ciphertextBase64,
                verifierIv = verifier.ivBase64,
                schemaVersion = VaultCryptoManager.SCHEMA_VERSION,
                syncedToCloud = shouldSyncCloud,
                updatedAtMs = now,
            )
            dao.upsertMeta(entity)
            preferencesStore.saveLastActiveUserId(uid)
            if (shouldSyncCloud) {
                preferencesStore.setLastSyncMs(uid, now)
            }
            Result.success(entity to masterKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isCloudAllowed(uid, cloudSyncEnabled)) {
                handleFirestoreError(e, OperationType.CREATE, docPath)
            }
            Result.failure(e)
        }
    }

    fun observeLocalItems(uid: String): Flow<List<EncryptedVaultItemEntity>> =
        dao.observeActiveItems(uid)

    fun observeCloudSync(uid: String): Flow<Int> = flow {
        val activeUid = requireUserId()
        require(activeUid == uid) { "Authenticated user mismatch." }
        val path = "users/$uid/vault_items"
        emitAll(
            itemsCollection(uid)
                .snapshots()
                .map { snapshot ->
                    val docs = snapshot.toObjects(
                        EncryptedVaultItemDocument::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                    var appliedCount = 0
                    withContext(Dispatchers.IO) {
                        for (doc in docs) {
                            if (doc.id.isBlank() || doc.ciphertext.isBlank() || doc.iv.isBlank()) continue
                            val local = dao.getItemById(doc.id)
                            if (local == null || doc.clientUpdatedAtMs >= local.clientUpdatedAtMs || local.syncedToCloud) {
                                dao.upsertItem(
                                    EncryptedVaultItemEntity(
                                        id = doc.id,
                                        userId = uid,
                                        ciphertext = doc.ciphertext,
                                        iv = doc.iv,
                                        matchTokensCsv = doc.matchTokens.joinToString(","),
                                        schemaVersion = doc.schemaVersion.toInt().coerceIn(1, 10),
                                        deleted = doc.deleted,
                                        clientUpdatedAtMs = doc.clientUpdatedAtMs,
                                        syncedToCloud = true,
                                        existsInCloud = true,
                                    ),
                                )
                                appliedCount++
                            }
                        }
                        preferencesStore.setLastSyncMs(uid, System.currentTimeMillis())
                    }
                    appliedCount
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    suspend fun saveCredential(
        uid: String,
        credential: VaultCredential,
        masterKey: SecretKey,
        cloudSyncEnabled: Boolean,
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val docPath = "users/$uid/vault_items/${credential.id}"
        try {
            require(credential.id.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$"))) {
                "Invalid credential document ID."
            }

            val now = System.currentTimeMillis()
            val normalized = credential.copy(updatedAtMs = now)
            val blob = VaultCryptoManager.encryptCredential(normalized, masterKey)
            val tokens = VaultCryptoManager.computeMatchTokens(
                url = normalized.url,
                packageName = normalized.packageName,
                title = normalized.title,
                key = masterKey,
            )

            val existingLocal = dao.getItemById(normalized.id)
            val localEntity = EncryptedVaultItemEntity(
                id = normalized.id,
                userId = uid,
                ciphertext = blob.ciphertextBase64,
                iv = blob.ivBase64,
                matchTokensCsv = tokens.joinToString(","),
                schemaVersion = VaultCryptoManager.SCHEMA_VERSION,
                deleted = false,
                clientUpdatedAtMs = now,
                syncedToCloud = false,
                existsInCloud = existingLocal?.existsInCloud == true,
            )
            dao.upsertItem(localEntity)

            if (isCloudAllowed(uid, cloudSyncEnabled)) {
                ensureMetaInCloud(uid)
                pushEntityToCloud(uid, localEntity)
                Result.success(true)
            } else {
                Result.success(false)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isCloudAllowed(uid, cloudSyncEnabled)) {
                handleFirestoreError(e, OperationType.WRITE, docPath)
            }
            Result.failure(e)
        }
    }

    suspend fun deleteCredential(
        uid: String,
        credentialId: String,
        cloudSyncEnabled: Boolean,
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val docPath = "users/$uid/vault_items/$credentialId"
        try {
            val existingLocal = dao.getItemById(credentialId) ?: return@withContext Result.success(false)
            val now = System.currentTimeMillis()
            val tombstoned = existingLocal.copy(
                deleted = true,
                clientUpdatedAtMs = now,
                syncedToCloud = false,
            )
            dao.upsertItem(tombstoned)

            if (!isCloudAllowed(uid, cloudSyncEnabled)) {
                return@withContext Result.success(false)
            }

            val activeUid = requireUserId()
            require(activeUid == uid) { "Authenticated user mismatch." }
            val docRef = itemsCollection(uid).document(credentialId)
            if (tombstoned.existsInCloud) {
                docRef.update(
                    mapOf(
                        "deleted" to true,
                        "clientUpdatedAtMs" to now,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                val createMap = mapOf(
                    "userId" to uid,
                    "ciphertext" to tombstoned.ciphertext,
                    "iv" to tombstoned.iv,
                    "matchTokens" to tombstoned.matchTokensCsv.split(",").filter { it.isNotBlank() }.take(16),
                    "schemaVersion" to tombstoned.schemaVersion,
                    "deleted" to true,
                    "clientUpdatedAtMs" to now,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(createMap).await()
            }
            dao.upsertItem(tombstoned.copy(syncedToCloud = true, existsInCloud = true))
            preferencesStore.setLastSyncMs(uid, System.currentTimeMillis())
            Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isCloudAllowed(uid, cloudSyncEnabled)) {
                handleFirestoreError(e, OperationType.DELETE, docPath)
            }
            Result.failure(e)
        }
    }

    suspend fun syncNow(uid: String): Result<Int> = withContext(Dispatchers.IO) {
        val path = "users/$uid/vault_items"
        try {
            val activeUid = requireUserId()
            require(activeUid == uid) { "Authenticated user mismatch." }
            ensureMetaInCloud(uid)

            val pending = dao.getUnsyncedItems(uid)
            for (item in pending) {
                pushEntityToCloud(uid, item)
            }
            val remoteSnapshot = itemsCollection(uid).get().await()
            val docs = remoteSnapshot.toObjects(
                EncryptedVaultItemDocument::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
            )
            for (doc in docs) {
                if (doc.id.isBlank() || doc.ciphertext.isBlank() || doc.iv.isBlank()) continue
                val local = dao.getItemById(doc.id)
                if (local == null || doc.clientUpdatedAtMs >= local.clientUpdatedAtMs) {
                    dao.upsertItem(
                        EncryptedVaultItemEntity(
                            id = doc.id,
                            userId = uid,
                            ciphertext = doc.ciphertext,
                            iv = doc.iv,
                            matchTokensCsv = doc.matchTokens.joinToString(","),
                            schemaVersion = doc.schemaVersion.toInt().coerceIn(1, 10),
                            deleted = doc.deleted,
                            clientUpdatedAtMs = doc.clientUpdatedAtMs,
                            syncedToCloud = true,
                            existsInCloud = true,
                        ),
                    )
                }
            }
            preferencesStore.setLastSyncMs(uid, System.currentTimeMillis())
            Result.success(docs.count { !it.deleted })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    /**
     * Migrates a local-only encrypted vault to a newly connected Google account if that account
     * does not yet have a cloud vault, preserving the user's exact Master Passphrase and encrypted items.
     */
    suspend fun migrateLocalVaultToCloudAccount(targetUid: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                val activeUid = requireUserId()
                require(activeUid == targetUid) { "Authenticated user mismatch." }

                val localMeta = dao.getMeta(LOCAL_VAULT_UID) ?: return@withContext Result.success(false)
                val remoteMetaSnap = metaDocRef(targetUid).get().await()
                if (remoteMetaSnap.exists()) {
                    return@withContext Result.success(false)
                }

                val targetMeta = localMeta.copy(userId = targetUid, syncedToCloud = false)
                dao.upsertMeta(targetMeta)
                ensureMetaInCloud(targetUid)

                val localItems = dao.getActiveItemsOnce(LOCAL_VAULT_UID)
                for (item in localItems) {
                    val migratedId = UUID.randomUUID().toString()
                    val migratedItem = item.copy(
                        id = migratedId,
                        userId = targetUid,
                        syncedToCloud = false,
                        existsInCloud = false,
                    )
                    dao.upsertItem(migratedItem)
                    pushEntityToCloud(targetUid, migratedItem)
                }

                val localWrapped = preferencesStore.getWrappedMasterKey(LOCAL_VAULT_UID)
                if (localWrapped != null) {
                    preferencesStore.saveWrappedMasterKey(targetUid, localWrapped.first, localWrapped.second)
                }

                preferencesStore.setCloudSyncEnabled(targetUid, true)
                preferencesStore.setLocalOnlyMode(false)
                preferencesStore.saveLastActiveUserId(targetUid)
                Result.success(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.WRITE, "users/$targetUid/vault_meta/$META_PROFILE_DOC_ID")
                Result.failure(e)
            }
        }

    // --- Support Requests (Local Room + Optional Firestore Sync) ---

    fun observeSupportRequests(uid: String): Flow<List<SupportRequestDocument>> {
        val localFlow = dao.observeSupportRequests(uid).map { entities ->
            entities.map { entity ->
                SupportRequestDocument(
                    id = entity.id,
                    userId = entity.userId,
                    appName = entity.appName,
                    category = entity.category,
                    subject = entity.subject,
                    message = entity.message,
                    contactName = entity.contactName,
                    contactEmail = entity.contactEmail,
                    contactOther = entity.contactOther,
                    status = entity.status,
                    createdAt = Timestamp(Date(entity.createdAtMs)),
                )
            }
        }

        if (uid == LOCAL_VAULT_UID || auth.currentUser?.uid != uid) {
            return localFlow
        }

        val path = "users/$uid/support_requests"
        return flow {
            emitAll(
                supportRequestsCollection(uid)
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .limit(25)
                    .snapshots()
                    .map { snapshot ->
                        val docs = snapshot.toObjects(
                            SupportRequestDocument::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        )
                        withContext(Dispatchers.IO) {
                            for (doc in docs) {
                                if (doc.id.isBlank()) continue
                                dao.upsertSupportRequest(
                                    LocalSupportRequestEntity(
                                        id = doc.id,
                                        userId = uid,
                                        appName = doc.appName.ifBlank { "Password Vault" },
                                        category = doc.category.ifBlank { "General" },
                                        subject = doc.subject,
                                        message = doc.message,
                                        contactName = doc.contactName,
                                        contactEmail = doc.contactEmail,
                                        contactOther = doc.contactOther,
                                        status = doc.status.ifBlank { "SENT" },
                                        createdAtMs = doc.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                                    ),
                                )
                            }
                        }
                        docs
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val exceptionToLog = firestoreError ?: (error as? Exception)
                        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                        }
                        emitAll(localFlow)
                    },
            )
        }
    }

    suspend fun recordSupportRequest(
        uid: String,
        payload: SupportInquiryPayload,
        status: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val requestId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val cleanStatus = if (status == "SENT" || status == "LOGGED") status else "SENT"
        val cleanCategory = payload.category.trim().take(64).ifBlank { "General" }
        val cleanSubject = payload.subject.trim().take(200)
        val cleanMessage = payload.message.trim().take(4000)
        val cleanName = payload.contactName.trim().take(120)
        val cleanEmail = payload.contactEmail.trim().take(200)
        val cleanOther = payload.contactOther.trim().take(120)

        dao.upsertSupportRequest(
            LocalSupportRequestEntity(
                id = requestId,
                userId = uid,
                appName = "Password Vault",
                category = cleanCategory,
                subject = cleanSubject,
                message = cleanMessage,
                contactName = cleanName,
                contactEmail = cleanEmail,
                contactOther = cleanOther,
                status = cleanStatus,
                createdAtMs = now,
            ),
        )

        if (uid == LOCAL_VAULT_UID || auth.currentUser?.uid != uid) {
            return@withContext Result.success(Unit)
        }

        val docPath = "users/$uid/support_requests/$requestId"
        try {
            val activeUid = requireUserId()
            require(activeUid == uid) { "Authenticated user mismatch." }
            val firestorePayload = mapOf(
                "userId" to uid,
                "appName" to "Password Vault",
                "category" to cleanCategory,
                "subject" to cleanSubject,
                "message" to cleanMessage,
                "contactName" to cleanName,
                "contactEmail" to cleanEmail,
                "contactOther" to cleanOther,
                "status" to cleanStatus,
                "createdAt" to FieldValue.serverTimestamp(),
            )
            supportRequestsCollection(uid).document(requestId).set(firestorePayload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            // Local record already succeeded; return success so user isn't shown a spurious failure after email sent.
            Result.success(Unit)
        }
    }

    private suspend fun ensureMetaInCloud(uid: String) {
        val localMeta = dao.getMeta(uid) ?: return
        if (localMeta.syncedToCloud) return
        val remoteSnap = metaDocRef(uid).get().await()
        if (!remoteSnap.exists()) {
            val payload = mapOf(
                "userId" to uid,
                "kdfSalt" to localMeta.kdfSalt,
                "kdfIterations" to localMeta.kdfIterations,
                "verifierCiphertext" to localMeta.verifierCiphertext,
                "verifierIv" to localMeta.verifierIv,
                "schemaVersion" to localMeta.schemaVersion,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            metaDocRef(uid).set(payload).await()
        }
        dao.upsertMeta(localMeta.copy(syncedToCloud = true))
    }

    private suspend fun pushEntityToCloud(uid: String, entity: EncryptedVaultItemEntity) {
        val docRef = itemsCollection(uid).document(entity.id)
        val tokens = entity.matchTokensCsv.split(",").filter { it.isNotBlank() }.take(16)
        if (entity.existsInCloud) {
            docRef.update(
                mapOf(
                    "ciphertext" to entity.ciphertext,
                    "iv" to entity.iv,
                    "matchTokens" to tokens,
                    "schemaVersion" to entity.schemaVersion,
                    "deleted" to entity.deleted,
                    "clientUpdatedAtMs" to entity.clientUpdatedAtMs,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
        } else {
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "ciphertext" to entity.ciphertext,
                    "iv" to entity.iv,
                    "matchTokens" to tokens,
                    "schemaVersion" to entity.schemaVersion,
                    "deleted" to entity.deleted,
                    "clientUpdatedAtMs" to entity.clientUpdatedAtMs,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
        }
        dao.upsertItem(entity.copy(syncedToCloud = true, existsInCloud = true))
        preferencesStore.setLastSyncMs(uid, System.currentTimeMillis())
    }

    fun decryptEntities(
        entities: List<EncryptedVaultItemEntity>,
        masterKey: SecretKey,
    ): List<VaultCredential> {
        return entities.mapNotNull { entity ->
            if (entity.deleted) return@mapNotNull null
            try {
                VaultCryptoManager.decryptCredential(
                    id = entity.id,
                    ciphertextBase64 = entity.ciphertext,
                    ivBase64 = entity.iv,
                    updatedAtMs = entity.clientUpdatedAtMs,
                    key = masterKey,
                )
            } catch (e: Exception) {
                Log.w(TAG, "Skipping undecryptable item ${entity.id}: ${e.message}")
                null
            }
        }
    }
}
