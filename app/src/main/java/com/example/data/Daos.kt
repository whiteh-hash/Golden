package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface EpisodeDao {
    @Query("SELECT * FROM episodes ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int = 40): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episodes ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 12): List<EpisodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: EpisodeEntity): Long

    @Query("DELETE FROM episodes")
    suspend fun clearAll()
}

@Dao
interface FactDao {
    @Query("SELECT * FROM facts ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<FactEntity>>

    @Query("SELECT * FROM facts ORDER BY updatedAt DESC")
    suspend fun getAll(): List<FactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(fact: FactEntity)

    @Query("DELETE FROM facts WHERE key = :key")
    suspend fun deleteByKey(key: String)

    @Query("DELETE FROM facts")
    suspend fun clearAll()
}

@Dao
interface SearchCacheDao {
    @Query("SELECT * FROM scraper_cache WHERE cacheKey = :cacheKey AND expiresAt > :now LIMIT 1")
    suspend fun getValid(cacheKey: String, now: Long): SearchCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: SearchCacheEntity)

    @Query("DELETE FROM scraper_cache WHERE expiresAt <= :now")
    suspend fun purgeExpired(now: Long)

    @Query("DELETE FROM scraper_cache")
    suspend fun clearAll()
}

@Dao
interface ConsentDao {
    @Query("SELECT * FROM consent_records ORDER BY category ASC")
    fun observeAll(): Flow<List<ConsentRecordEntity>>

    @Query("SELECT * FROM consent_records WHERE category = :category LIMIT 1")
    suspend fun getByCategory(category: String): ConsentRecordEntity?

    @Query("SELECT category FROM consent_records WHERE accepted = 1")
    suspend fun getAcceptedCategories(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: ConsentRecordEntity)

    @Query("UPDATE consent_records SET accepted = 0, updatedAt = :now WHERE accepted = 1")
    suspend fun revokeAll(now: Long)
}

@Dao
interface AuditDao {
    @Query("SELECT * FROM audit_log ORDER BY id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<AuditEntryEntity>>

    @Query("SELECT * FROM audit_log ORDER BY id DESC LIMIT 1")
    suspend fun getLatest(): AuditEntryEntity?

    @Query("SELECT * FROM audit_log ORDER BY id ASC")
    suspend fun getAllChronological(): List<AuditEntryEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: AuditEntryEntity): Long

    @Query("DELETE FROM audit_log")
    suspend fun clearAll()
}
