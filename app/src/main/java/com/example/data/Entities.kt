package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "episodes")
data class EpisodeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestamp: Long,
    val userInput: String,
    val assistantOutput: String,
    val modelUsed: String,
    val sourcesJson: String = "[]"
)

@Entity(
    tableName = "facts",
    indices = [Index(value = ["key"], unique = true)]
)
data class FactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val key: String,
    val value: String,
    val updatedAt: Long
)

@Entity(
    tableName = "scraper_cache",
    indices = [Index(value = ["cacheKey"], unique = true)]
)
data class SearchCacheEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val cacheKey: String,
    val sourceEngine: String,
    val url: String,
    val title: String,
    val content: String,
    val fetchedAt: Long,
    val expiresAt: Long
)

@Entity(
    tableName = "consent_records",
    indices = [Index(value = ["category"], unique = true)]
)
data class ConsentRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val category: String,
    val disclosureVersion: String,
    val accepted: Boolean,
    val updatedAt: Long,
    val proofHash: String
)

@Entity(tableName = "audit_log")
data class AuditEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestamp: Long,
    val actor: String,
    val toolName: String,
    val canonicalArgs: String,
    val modelUsed: String,
    val transport: String,
    val status: String,
    val detail: String,
    val prevHash: String,
    val entryHash: String
)
