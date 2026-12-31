package com.example.data

import com.example.security.SecureTokenStore
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

class CapitainRepository(private val database: CapitainDatabase) {
    val recentEpisodes: Flow<List<EpisodeEntity>> = database.episodeDao().observeRecent(60)
    val facts: Flow<List<FactEntity>> = database.factDao().observeAll()
    val consents: Flow<List<ConsentRecordEntity>> = database.consentDao().observeAll()
    val auditLogs: Flow<List<AuditEntryEntity>> = database.auditDao().observeRecent(200)

    suspend fun getRecentEpisodes(limit: Int = 10): List<EpisodeEntity> {
        return database.episodeDao().getRecent(limit).reversed()
    }

    suspend fun addEpisode(
        userInput: String,
        assistantOutput: String,
        modelUsed: String,
        sources: List<Pair<String, String>> = emptyList()
    ) {
        val sourcesArray = JSONArray()
        sources.forEach { (title, url) ->
            sourcesArray.put(JSONObject().put("title", title).put("url", url))
        }
        database.episodeDao().insert(
            EpisodeEntity(
                timestamp = System.currentTimeMillis(),
                userInput = userInput,
                assistantOutput = assistantOutput,
                modelUsed = modelUsed,
                sourcesJson = sourcesArray.toString()
            )
        )
    }

    suspend fun getAllFacts(): List<FactEntity> = database.factDao().getAll()

    suspend fun upsertFact(key: String, value: String) {
        database.factDao().upsert(
            FactEntity(
                key = key.trim().lowercase(),
                value = value.trim(),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun forgetFact(key: String) {
        database.factDao().deleteByKey(key.trim().lowercase())
    }

    suspend fun clearMemory() {
        database.episodeDao().clearAll()
        database.factDao().clearAll()
    }

    suspend fun getCachedSearch(cacheKey: String): SearchCacheEntity? {
        val now = System.currentTimeMillis()
        database.searchCacheDao().purgeExpired(now)
        return database.searchCacheDao().getValid(cacheKey, now)
    }

    suspend fun putCachedSearch(
        cacheKey: String,
        sourceEngine: String,
        url: String,
        title: String,
        content: String,
        ttlMillis: Long
    ) {
        val now = System.currentTimeMillis()
        database.searchCacheDao().put(
            SearchCacheEntity(
                cacheKey = cacheKey,
                sourceEngine = sourceEngine,
                url = url,
                title = title,
                content = content,
                fetchedAt = now,
                expiresAt = now + ttlMillis
            )
        )
    }

    suspend fun clearScraperCache() {
        database.searchCacheDao().clearAll()
    }

    suspend fun isConsentAccepted(category: String): Boolean {
        return database.consentDao().getByCategory(category)?.accepted == true
    }

    suspend fun getAcceptedConsentIds(): Set<String> {
        return database.consentDao().getAcceptedCategories().toSet()
    }

    suspend fun recordConsent(category: String, disclosureVersion: String, accepted: Boolean) {
        val now = System.currentTimeMillis()
        val proof = SecureTokenStore.sha256Hex("$category|$disclosureVersion|$accepted|$now")
        database.consentDao().upsert(
            ConsentRecordEntity(
                category = category,
                disclosureVersion = disclosureVersion,
                accepted = accepted,
                updatedAt = now,
                proofHash = proof
            )
        )
        appendAudit(
            actor = "UI",
            toolName = if (accepted) "consent_grant" else "consent_revoke",
            canonicalArgs = "category=$category,version=$disclosureVersion",
            modelUsed = "local",
            transport = "STANDARD_API",
            status = if (accepted) "OK" else "REVOKED",
            detail = "hash=${proof.take(12)}"
        )
    }

    suspend fun revokeAllConsents() {
        database.consentDao().revokeAll(System.currentTimeMillis())
        appendAudit(
            actor = "UI",
            toolName = "kill_switch",
            canonicalArgs = "scope=all_shizuku_consents",
            modelUsed = "local",
            transport = "STANDARD_API",
            status = "REVOKED",
            detail = "Todos los consentimientos revocados"
        )
    }

    suspend fun appendAudit(
        actor: String,
        toolName: String,
        canonicalArgs: String,
        modelUsed: String,
        transport: String,
        status: String,
        detail: String
    ) {
        val now = System.currentTimeMillis()
        val prevHash = database.auditDao().getLatest()?.entryHash ?: GENESIS_HASH
        val payload = "$prevHash|$now|$actor|$toolName|$canonicalArgs|$modelUsed|$transport|$status|$detail"
        val entryHash = SecureTokenStore.sha256Hex(payload)
        database.auditDao().insert(
            AuditEntryEntity(
                timestamp = now,
                actor = actor,
                toolName = toolName,
                canonicalArgs = canonicalArgs,
                modelUsed = modelUsed,
                transport = transport,
                status = status,
                detail = detail.take(240),
                prevHash = prevHash,
                entryHash = entryHash
            )
        )
    }

    suspend fun exportAuditJson(): String {
        val entries = database.auditDao().getAllChronological()
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("timestamp", entry.timestamp)
                    .put("actor", entry.actor)
                    .put("tool", entry.toolName)
                    .put("args", entry.canonicalArgs)
                    .put("model", entry.modelUsed)
                    .put("transport", entry.transport)
                    .put("status", entry.status)
                    .put("detail", entry.detail)
                    .put("prevHash", entry.prevHash)
                    .put("entryHash", entry.entryHash)
            )
        }
        return array.toString(2)
    }

    companion object {
        private const val GENESIS_HASH = "0000000000000000000000000000000000000000000000000000000000000000"
    }
}
