package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        EpisodeEntity::class,
        FactEntity::class,
        SearchCacheEntity::class,
        ConsentRecordEntity::class,
        AuditEntryEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class CapitainDatabase : RoomDatabase() {
    abstract fun episodeDao(): EpisodeDao
    abstract fun factDao(): FactDao
    abstract fun searchCacheDao(): SearchCacheDao
    abstract fun consentDao(): ConsentDao
    abstract fun auditDao(): AuditDao

    companion object {
        @Volatile
        private var instance: CapitainDatabase? = null

        fun getInstance(context: Context): CapitainDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CapitainDatabase::class.java,
                    "capitain_local.db"
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { instance = it }
            }
        }
    }
}
