package com.example.scraper

import android.content.Context
import android.net.Uri
import com.example.data.CapitainRepository
import com.example.security.SecureTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.dankito.readability4j.Readability4J
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class WebResult(
    val title: String,
    val url: String,
    val snippet: String,
    val engine: String
)

data class ExtractedPage(
    val url: String,
    val title: String,
    val byline: String,
    val content: String,
    val engine: String,
    val truncated: Boolean
)

data class SearchResponse(
    val query: String,
    val results: List<WebResult>,
    val engineUsed: String,
    val fromCache: Boolean,
    val warning: String? = null
)

class WebScraperEngine(
    context: Context,
    private val repository: CapitainRepository
) {
    private val jsDomFetcher = JsDomFetcher(context)
    private val hostLastRequest = ConcurrentHashMap<String, Long>()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun search(
        query: String,
        maxResults: Int = 6,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): SearchResponse = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            return@withContext SearchResponse(cleanQuery, emptyList(), "none", false, "Consulta vacía")
        }

        val cacheKey = "search:${SecureTokenStore.sha256Hex(cleanQuery.lowercase())}"
        repository.getCachedSearch(cacheKey)?.let { cached ->
            val items = parseCachedResults(cached.content)
            if (items.isNotEmpty()) {
                onProgress(1f, "Caché local")
                return@withContext SearchResponse(cleanQuery, items.take(maxResults), cached.sourceEngine, true)
            }
        }

        val errors = mutableListOf<String>()

        onProgress(0.15f, "Buscando en web")
        val ddg = runCatching { searchDuckDuckGo(cleanQuery, maxResults) }
            .onFailure { errors.add("ddg:${it.message}") }
            .getOrNull()
        if (!ddg.isNullOrEmpty()) {
            saveSearchCache(cacheKey, "duckduckgo_html", ddg)
            onProgress(0.65f, "Resultados obtenidos")
            return@withContext SearchResponse(cleanQuery, ddg, "duckduckgo_html", false)
        }

        onProgress(0.32f, "Consultando índice de noticias")
        val news = runCatching { searchGoogleNewsRss(cleanQuery, maxResults) }
            .onFailure { errors.add("rss:${it.message}") }
            .getOrNull()
        if (!news.isNullOrEmpty()) {
            saveSearchCache(cacheKey, "news_rss", news)
            onProgress(0.65f, "Fuentes RSS obtenidas")
            return@withContext SearchResponse(cleanQuery, news, "news_rss", false, "Respaldo RSS activo")
        }

        onProgress(0.48f, "Consultando Wikipedia")
        val wiki = runCatching { searchWikipedia(cleanQuery, maxResults) }
            .onFailure { errors.add("wiki:${it.message}") }
            .getOrNull()
        if (!wiki.isNullOrEmpty()) {
            saveSearchCache(cacheKey, "wikipedia_api", wiki)
            onProgress(0.65f, "Referencias Wikipedia obtenidas")
            return@withContext SearchResponse(cleanQuery, wiki, "wikipedia_api", false, "Respaldo enciclopédico")
        }

        SearchResponse(
            query = cleanQuery,
            results = emptyList(),
            engineUsed = "unavailable",
            fromCache = false,
            warning = errors.joinToString("; ").ifBlank { "Sin resultados accesibles" }
        )
    }

    suspend fun extractArticle(
        rawUrl: String,
        allowJsFallback: Boolean = true,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): Result<ExtractedPage> = withContext(Dispatchers.IO) {
        val url = validateHttpsUrl(rawUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Solo se permiten URLs HTTPS válidas"))

        val cacheKey = "page:${SecureTokenStore.sha256Hex(url)}"
        repository.getCachedSearch(cacheKey)?.let { cached ->
            onProgress(1f, "Artículo en caché")
            return@withContext Result.success(
                ExtractedPage(
                    url = cached.url,
                    title = cached.title,
                    byline = "",
                    content = cached.content,
                    engine = cached.sourceEngine,
                    truncated = cached.content.length >= MAX_TEXT_CHARS
                )
            )
        }

        onProgress(0.25f, "Descargando documento")
        val staticHtml = runCatching { fetchText(url, ACCEPT_HTML) }.getOrNull()
        var parsed = staticHtml?.let { parseReadable(url, it, "readability4j") }

        if ((parsed == null || parsed.content.length < MIN_SPA_TEXT_CHARS) && allowJsFallback) {
            onProgress(0.55f, "Renderizando contenido dinámico")
            val rendered = jsDomFetcher.fetchRenderedHtml(url)
            if (!rendered.isNullOrBlank()) {
                parsed = parseReadable(url, rendered, "webview_readability")
            }
        }

        val finalPage = parsed ?: return@withContext Result.failure(
            IllegalStateException("No fue posible extraer contenido legible de $url")
        )

        repository.putCachedSearch(
            cacheKey = cacheKey,
            sourceEngine = finalPage.engine,
            url = finalPage.url,
            title = finalPage.title,
            content = finalPage.content,
            ttlMillis = PAGE_CACHE_TTL_MS
        )
        onProgress(0.9f, "Extracción lista")
        Result.success(finalPage)
    }

    suspend fun readFeed(rawUrl: String, maxItems: Int = 8): Result<List<WebResult>> = withContext(Dispatchers.IO) {
        val url = validateHttpsUrl(rawUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("URL de feed inválida"))
        runCatching {
            val xml = fetchText(url, ACCEPT_XML)
            parseFeedXml(xml, maxItems, "feed_rss")
        }
    }

    private suspend fun searchDuckDuckGo(query: String, maxResults: Int): List<WebResult> {
        val encoded = Uri.encode(query)
        val url = "https://html.duckduckgo.com/html/?q=$encoded"
        val html = fetchText(url, ACCEPT_HTML)
        if (html.contains("anomaly-modal") || html.contains("Unfortunately, bots use DuckDuckGo")) {
            throw IllegalStateException("Desafío anti-bot detectado")
        }
        val doc = Jsoup.parse(html, url)
        val elements = doc.select("div.result")
        val results = mutableListOf<WebResult>()
        for (el in elements) {
            if (results.size >= maxResults) break
            val linkEl = el.selectFirst("a.result__a") ?: continue
            val title = linkEl.text().trim()
            val resolvedUrl = resolveDuckDuckGoHref(linkEl.attr("href"))
            val snippet = el.selectFirst("a.result__snippet")?.text()?.trim()
                ?: el.selectFirst("div.result__snippet")?.text()?.trim()
                ?: ""
            if (title.isNotBlank() && resolvedUrl.startsWith("https://")) {
                results.add(WebResult(title, resolvedUrl, snippet, "duckduckgo_html"))
            }
        }
        return results
    }

    private suspend fun searchGoogleNewsRss(query: String, maxResults: Int): List<WebResult> {
        val encoded = Uri.encode(query)
        val url = "https://news.google.com/rss/search?q=$encoded&hl=es-419&gl=US&ceid=US:es-419"
        val xml = fetchText(url, ACCEPT_XML)
        return parseFeedXml(xml, maxResults, "news_rss")
    }

    private suspend fun searchWikipedia(query: String, maxResults: Int): List<WebResult> {
        val encoded = Uri.encode(query)
        val url = "https://es.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=$maxResults&format=json&utf8=1"
        val jsonRaw = fetchText(url, ACCEPT_JSON)
        val array = JSONObject(jsonRaw).optJSONObject("query")?.optJSONArray("search") ?: return emptyList()
        val results = mutableListOf<WebResult>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val title = item.optString("title").trim()
            val snippet = Jsoup.parse(item.optString("snippet")).text().trim()
            if (title.isNotBlank()) {
                val pageUrl = "https://es.wikipedia.org/wiki/${Uri.encode(title.replace(" ", "_"))}"
                results.add(WebResult(title, pageUrl, snippet, "wikipedia_api"))
            }
        }
        return results
    }

    private fun parseFeedXml(xml: String, maxItems: Int, engine: String): List<WebResult> {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val out = mutableListOf<WebResult>()
        val items = doc.select("item")
        if (items.isNotEmpty()) {
            for (item in items) {
                if (out.size >= maxItems) break
                val title = item.selectFirst("title")?.text()?.trim().orEmpty()
                val link = item.selectFirst("link")?.text()?.trim().orEmpty()
                val desc = Jsoup.parse(item.selectFirst("description")?.text().orEmpty()).text().trim()
                if (title.isNotBlank() && link.startsWith("https://")) {
                    out.add(WebResult(title, link, desc.take(360), engine))
                }
            }
            return out
        }
        val entries = doc.select("entry")
        for (entry in entries) {
            if (out.size >= maxItems) break
            val title = entry.selectFirst("title")?.text()?.trim().orEmpty()
            val link = entry.selectFirst("link")?.attr("href")?.trim().orEmpty()
            val summary = Jsoup.parse(entry.selectFirst("summary")?.text() ?: entry.selectFirst("content")?.text().orEmpty()).text().trim()
            if (title.isNotBlank() && link.startsWith("https://")) {
                out.add(WebResult(title, link, summary.take(360), engine))
            }
        }
        return out
    }

    private fun parseReadable(url: String, html: String, engine: String): ExtractedPage? {
        val doc = Jsoup.parse(html, url)
        doc.select("script, style, noscript, iframe, svg, nav, footer, aside, form, [role=banner], [role=navigation], .cookie, .cookies, #cookie").remove()
        val article = runCatching { Readability4J(url, doc.html()).parse() }.getOrNull()
        val rawTitle = article?.title?.takeIf { it.isNotBlank() } ?: doc.title()
        val rawText = article?.textContent?.trim()?.takeIf { it.length >= 120 }
            ?: doc.body()?.text()?.trim()
            ?: ""
        if (rawText.isBlank()) return null
        val normalized = rawText.replace(Regex("\\s+"), " ").trim()
        val truncated = normalized.length > MAX_TEXT_CHARS
        return ExtractedPage(
            url = url,
            title = rawTitle.ifBlank { url },
            byline = article?.byline?.trim().orEmpty(),
            content = if (truncated) normalized.take(MAX_TEXT_CHARS) else normalized,
            engine = engine,
            truncated = truncated
        )
    }

    private suspend fun fetchText(url: String, acceptHeader: String): String {
        val host = Uri.parse(url).host.orEmpty()
        enforceRateLimit(host)
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", MOBILE_USER_AGENT)
            .header("Accept", acceptHeader)
            .header("Accept-Language", "es-419,es;q=0.9,en;q=0.7")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}")
            }
            val body = response.body ?: throw IllegalStateException("Respuesta vacía")
            val source = body.source()
            source.request(MAX_DOWNLOAD_BYTES.toLong())
            val buffer = source.buffer.clone()
            val bytes = if (buffer.size > MAX_DOWNLOAD_BYTES) {
                buffer.readByteArray(MAX_DOWNLOAD_BYTES.toLong())
            } else {
                buffer.readByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        }
    }

    private suspend fun enforceRateLimit(host: String) {
        if (host.isBlank()) return
        val now = System.currentTimeMillis()
        val previous = hostLastRequest[host] ?: 0L
        val elapsed = now - previous
        if (elapsed in 0 until MIN_HOST_INTERVAL_MS) {
            delay(MIN_HOST_INTERVAL_MS - elapsed)
        }
        hostLastRequest[host] = System.currentTimeMillis()
    }

    private fun resolveDuckDuckGoHref(href: String): String {
        if (href.startsWith("https://")) return href
        val candidate = if (href.startsWith("//")) "https:$href" else href
        val parsed = runCatching { Uri.parse(candidate) }.getOrNull() ?: return candidate
        val uddg = parsed.getQueryParameter("uddg")
        if (!uddg.isNullOrBlank()) {
            return runCatching { URLDecoder.decode(uddg, "UTF-8") }.getOrDefault(uddg)
        }
        return candidate
    }

    private fun validateHttpsUrl(raw: String): String? {
        val trimmed = raw.trim()
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return trimmed
    }

    private suspend fun saveSearchCache(cacheKey: String, engine: String, results: List<WebResult>) {
        val arr = JSONArray()
        results.forEach {
            arr.put(
                JSONObject()
                    .put("title", it.title)
                    .put("url", it.url)
                    .put("snippet", it.snippet)
                    .put("engine", it.engine)
            )
        }
        repository.putCachedSearch(
            cacheKey = cacheKey,
            sourceEngine = engine,
            url = results.firstOrNull()?.url.orEmpty(),
            title = results.firstOrNull()?.title.orEmpty(),
            content = arr.toString(),
            ttlMillis = SEARCH_CACHE_TTL_MS
        )
    }

    private fun parseCachedResults(json: String): List<WebResult> {
        return runCatching {
            val arr = JSONArray(json)
            val list = mutableListOf<WebResult>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    WebResult(
                        title = obj.optString("title"),
                        url = obj.optString("url"),
                        snippet = obj.optString("snippet"),
                        engine = obj.optString("engine")
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    companion object {
        const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; SM-G981U) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private const val ACCEPT_HTML = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        private const val ACCEPT_XML = "application/rss+xml,application/atom+xml,application/xml,text/xml;q=0.9,*/*;q=0.8"
        private const val ACCEPT_JSON = "application/json,text/plain;q=0.9,*/*;q=0.8"
        private const val MAX_DOWNLOAD_BYTES = 2 * 1024 * 1024
        private const val MAX_TEXT_CHARS = 14000
        private const val MIN_SPA_TEXT_CHARS = 240
        private const val MIN_HOST_INTERVAL_MS = 650L
        private const val SEARCH_CACHE_TTL_MS = 15L * 60L * 1000L
        private const val PAGE_CACHE_TTL_MS = 60L * 60L * 1000L
    }
}
