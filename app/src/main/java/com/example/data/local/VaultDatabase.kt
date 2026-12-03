package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "vault_meta")
data class VaultMetaEntity(
    @PrimaryKey val userId: String,
    val kdfSalt: String,
    val kdfIterations: Int,
    val verifierCiphertext: String,
    val verifierIv: String,
    val schemaVersion: Int,
    val syncedToCloud: Boolean,
    val updatedAtMs: Long,
)

@Entity(tableName = "encrypted_vault_items")
data class EncryptedVaultItemEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val ciphertext: String,
    val iv: String,
    val matchTokensCsv: String,
    val schemaVersion: Int,
    val deleted: Boolean,
    val clientUpdatedAtMs: Long,
    val syncedToCloud: Boolean,
    val existsInCloud: Boolean,
)

@Entity(tableName = "local_support_requests")
data class LocalSupportRequestEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val appName: String,
    val category: String,
    val subject: String,
    val message: String,
    val contactName: String,
    val contactEmail: String,
    val contactOther: String,
    val status: String,
    val createdAtMs: Long,
)

@Dao
interface VaultDao {
    @Query("SELECT * FROM vault_meta WHERE userId = :userId LIMIT 1")
    suspend fun getMeta(userId: String): VaultMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(meta: VaultMetaEntity)

    @Query("SELECT * FROM encrypted_vault_items WHERE userId = :userId AND deleted = 0 ORDER BY clientUpdatedAtMs DESC")
    fun observeActiveItems(userId: String): Flow<List<EncryptedVaultItemEntity>>

    @Query("SELECT * FROM encrypted_vault_items WHERE userId = :userId AND deleted = 0")
    suspend fun getActiveItemsOnce(userId: String): List<EncryptedVaultItemEntity>

    @Query("SELECT * FROM encrypted_vault_items WHERE id = :id LIMIT 1")
    suspend fun getItemById(id: String): EncryptedVaultItemEntity?

    @Query("SELECT * FROM encrypted_vault_items WHERE userId = :userId AND syncedToCloud = 0")
    suspend fun getUnsyncedItems(userId: String): List<EncryptedVaultItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(item: EncryptedVaultItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<EncryptedVaultItemEntity>)

    @Query("DELETE FROM encrypted_vault_items WHERE userId = :userId")
    suspend fun clearItemsForUser(userId: String)

    @Query("DELETE FROM vault_meta WHERE userId = :userId")
    suspend fun clearMetaForUser(userId: String)

    @Query("SELECT * FROM local_support_requests WHERE userId = :userId ORDER BY createdAtMs DESC LIMIT 25")
    fun observeSupportRequests(userId: String): Flow<List<LocalSupportRequestEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSupportRequest(item: LocalSupportRequestEntity)
}

@Database(
    entities = [
        VaultMetaEntity::class,
        EncryptedVaultItemEntity::class,
        LocalSupportRequestEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun vaultDao(): VaultDao

    companion object {
        @Volatile
        private var INSTANCE: VaultDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_support_requests` (
                        `id` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `appName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `subject` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `contactName` TEXT NOT NULL,
                        `contactEmail` TEXT NOT NULL,
                        `contactOther` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        fun getInstance(context: Context): VaultDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VaultDatabase::class.java,
                    "password_vault_encrypted.db",
                ).addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
