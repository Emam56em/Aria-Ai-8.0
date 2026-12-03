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

@Entity(tableName = "cached_messages")
data class CachedMessageEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val role: String,
    val content: String,
    val languageTag: String,
    val greetingPeriod: String?,
    val status: String,
    val sourcesJson: String = "",
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(tableName = "cached_memories")
data class CachedMemoryEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val category: String,
    val title: String,
    val content: String,
    val pinned: Boolean,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(tableName = "cached_decisions")
data class CachedDecisionEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val topic: String,
    val verdict: String,
    val category: String,
    val score: Int,
    val summary: String,
    val createdAtMillis: Long
)

@Dao
interface MessageCacheDao {
    @Query("SELECT * FROM cached_messages WHERE userId = :userId ORDER BY createdAtMillis ASC")
    fun observeMessages(userId: String): Flow<List<CachedMessageEntity>>

    @Query("SELECT COUNT(*) FROM cached_messages WHERE userId = :userId")
    suspend fun countForUser(userId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: CachedMessageEntity)

    @Query("DELETE FROM cached_messages WHERE userId = :userId")
    suspend fun deleteForUser(userId: String)
}

@Dao
interface MemoryCacheDao {
    @Query("SELECT * FROM cached_memories WHERE userId = :userId ORDER BY pinned DESC, updatedAtMillis DESC")
    fun observeMemories(userId: String): Flow<List<CachedMemoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(memory: CachedMemoryEntity)

    @Query(
        "UPDATE cached_memories SET category = :category, title = :title, content = :content, pinned = :pinned, updatedAtMillis = :updatedAtMillis WHERE id = :id"
    )
    suspend fun updateMemory(
        id: String,
        category: String,
        title: String,
        content: String,
        pinned: Boolean,
        updatedAtMillis: Long
    )

    @Query("UPDATE cached_memories SET pinned = :pinned, updatedAtMillis = :updatedAtMillis WHERE id = :id")
    suspend fun updateMemoryPinned(id: String, pinned: Boolean, updatedAtMillis: Long)

    @Query("DELETE FROM cached_memories WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface DecisionCacheDao {
    @Query("SELECT * FROM cached_decisions WHERE userId = :userId ORDER BY createdAtMillis DESC")
    fun observeDecisions(userId: String): Flow<List<CachedDecisionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDecision(decision: CachedDecisionEntity)

    @Query("DELETE FROM cached_decisions WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(
    entities = [CachedMessageEntity::class, CachedMemoryEntity::class, CachedDecisionEntity::class],
    version = 3,
    exportSchema = false
)
abstract class AriaDatabase : RoomDatabase() {
    abstract fun messageCacheDao(): MessageCacheDao
    abstract fun memoryCacheDao(): MemoryCacheDao
    abstract fun decisionCacheDao(): DecisionCacheDao

    companion object {
        @Volatile
        private var INSTANCE: AriaDatabase? = null

        fun getInstance(context: Context): AriaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AriaDatabase::class.java,
                    "aria_ai_local_cache.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
