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
import kotlinx.coroutines.flow.Flow

/**
 * All sensitive payloads stored locally in Room are AES-256-GCM encrypted at rest via AndroidKeyStore
 * (encryptedBlob + iv) so offline persistence remains end-to-end encrypted on disk.
 */
@Entity(tableName = "cached_circles")
data class CachedCircleEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val name: String,
    val inviteCode: String,
    val keyFingerprint: String,
    val memberUidsCsv: String,
    val updatedAtMillis: Long
)

@Entity(tableName = "cached_members")
data class CachedMemberEntity(
    @PrimaryKey val compositeId: String, // "$circleId:$userId"
    val circleId: String,
    val userId: String,
    val displayName: String,
    val encryptedBlob: String,
    val localIv: String,
    val updatedAtMillis: Long,
    val pendingSync: Boolean = false
)

@Entity(tableName = "cached_zones")
data class CachedZoneEntity(
    @PrimaryKey val id: String,
    val circleId: String,
    val creatorId: String,
    val encryptedBlob: String,
    val localIv: String,
    val updatedAtMillis: Long,
    val pendingSync: Boolean = false
)

@Entity(tableName = "cached_activity_logs")
data class CachedLocationLogEntity(
    @PrimaryKey val id: String,
    val circleId: String,
    val userId: String,
    val eventType: String,
    val activityStatus: String,
    val encryptedBlob: String,
    val localIv: String,
    val circleCiphertext: String,
    val circleIv: String,
    val createdAtMillis: Long,
    val pendingSync: Boolean = false
)

@Entity(tableName = "cached_messages")
data class CachedMessageEntity(
    @PrimaryKey val id: String,
    val circleId: String,
    val senderId: String,
    val senderName: String,
    val messageType: String,
    val encryptedBlob: String,
    val localIv: String,
    val circleCiphertext: String,
    val circleIv: String,
    val keyFingerprint: String,
    val createdAtMillis: Long,
    val pendingSync: Boolean = false
)

@Dao
interface PulseDao {
    @Query("SELECT * FROM cached_circles ORDER BY updatedAtMillis DESC")
    fun observeCircles(): Flow<List<CachedCircleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCircles(items: List<CachedCircleEntity>)

    @Query("SELECT * FROM cached_members WHERE circleId = :circleId ORDER BY updatedAtMillis DESC")
    fun observeMembers(circleId: String): Flow<List<CachedMemberEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMembers(items: List<CachedMemberEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMember(item: CachedMemberEntity)

    @Query("SELECT * FROM cached_members WHERE pendingSync = 1")
    suspend fun getPendingMembers(): List<CachedMemberEntity>

    @Query("UPDATE cached_members SET pendingSync = 0 WHERE compositeId = :compositeId")
    suspend fun markMemberSynced(compositeId: String)

    @Query("SELECT * FROM cached_zones WHERE circleId = :circleId ORDER BY updatedAtMillis DESC")
    fun observeZones(circleId: String): Flow<List<CachedZoneEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertZones(items: List<CachedZoneEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertZone(item: CachedZoneEntity)

    @Query("DELETE FROM cached_zones WHERE id = :zoneId")
    suspend fun deleteZone(zoneId: String)

    @Query("SELECT * FROM cached_activity_logs WHERE circleId = :circleId ORDER BY createdAtMillis DESC LIMIT 150")
    fun observeActivityLogs(circleId: String): Flow<List<CachedLocationLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertActivityLogs(items: List<CachedLocationLogEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertActivityLog(item: CachedLocationLogEntity)

    @Query("SELECT * FROM cached_activity_logs WHERE pendingSync = 1")
    suspend fun getPendingLogs(): List<CachedLocationLogEntity>

    @Query("UPDATE cached_activity_logs SET pendingSync = 0 WHERE id = :id")
    suspend fun markLogSynced(id: String)

    @Query("SELECT * FROM cached_messages WHERE circleId = :circleId ORDER BY createdAtMillis ASC LIMIT 200")
    fun observeMessages(circleId: String): Flow<List<CachedMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(items: List<CachedMessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(item: CachedMessageEntity)

    @Query("SELECT * FROM cached_messages WHERE pendingSync = 1")
    suspend fun getPendingMessages(): List<CachedMessageEntity>

    @Query("UPDATE cached_messages SET pendingSync = 0 WHERE id = :id")
    suspend fun markMessageSynced(id: String)

    @Query("SELECT (SELECT COUNT(*) FROM cached_members WHERE pendingSync = 1) + (SELECT COUNT(*) FROM cached_activity_logs WHERE pendingSync = 1) + (SELECT COUNT(*) FROM cached_messages WHERE pendingSync = 1)")
    fun observePendingSyncCount(): Flow<Int>
}

@Database(
    entities = [
        CachedCircleEntity::class,
        CachedMemberEntity::class,
        CachedZoneEntity::class,
        CachedLocationLogEntity::class,
        CachedMessageEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PulseDatabase : RoomDatabase() {
    abstract fun pulseDao(): PulseDao

    companion object {
        @Volatile
        private var INSTANCE: PulseDatabase? = null

        fun getInstance(context: Context): PulseDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PulseDatabase::class.java,
                    "pulsecircle_encrypted_vault.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
