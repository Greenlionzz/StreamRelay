package com.streamrelay.torrent.core.discover

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup

data class DiscoverBook(
    val id: String,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val summary: String?,
    val genre: String?,
    val releaseDate: String? = null
)

/**
 * Fetches trending/bestselling audiobooks and search results from Apple iTunes public endpoints
 * (no API key required) with a lightweight in-memory cache.
 */
class DiscoverRepository(
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val json = Json { ignoreUnknownKeys = true }
    private data class CacheEntry(val timestamp: Long, val books: List<DiscoverBook>)
    private val cache = ConcurrentHashMap<String, CacheEntry>()

    suspend fun getTopAudiobooks(
        country: String = "us",
        forceRefresh: Boolean = false
    ): List<DiscoverBook> = withContext(Dispatchers.IO) {
        val normCountry = country.trim().lowercase().ifBlank { "us" }
        val key = "top:$normCountry"
        if (!forceRefresh) {
            cache[key]?.takeIf { clock() - it.timestamp < CACHE_TTL_MS }?.let { return@withContext it.books }
        }
        val url = "https://itunes.apple.com/$normCountry/rss/topaudiobooks/limit=50/json"
        val body = httpGet(url)
        val parsed = parseTopRssJson(body)
        cache[key] = CacheEntry(clock(), parsed)
        parsed
    }

    suspend fun searchAudiobooks(
        query: String,
        country: String = "us",
        forceRefresh: Boolean = false
    ): List<DiscoverBook> = withContext(Dispatchers.IO) {
        val normQuery = query.trim()
        if (normQuery.isBlank()) return@withContext getTopAudiobooks(country, forceRefresh)
        val normCountry = country.trim().lowercase().ifBlank { "us" }
        val key = "search:$normCountry:${normQuery.lowercase()}"
        if (!forceRefresh) {
            cache[key]?.takeIf { clock() - it.timestamp < CACHE_TTL_MS }?.let { return@withContext it.books }
        }
        val encoded = URLEncoder.encode(normQuery, StandardCharsets.UTF_8.name())
        val url = "https://itunes.apple.com/search?term=$encoded&media=audiobook&entity=audiobook&country=$normCountry&limit=30"
        val body = httpGet(url)
        val parsed = parseSearchJson(body)
        cache[key] = CacheEntry(clock(), parsed)
        parsed
    }

    internal fun parseTopRssJson(body: String): List<DiscoverBook> {
        val root = json.parseToJsonElement(body).jsonObject
        val feed = root["feed"]?.jsonObject ?: return emptyList()
        val entries = feed["entry"] as? JsonArray ?: return emptyList()
        return entries.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val title = obj.nestedLabel("im:name") ?: return@mapNotNull null
            val author = obj.nestedLabel("im:artist").orEmpty()
            val images = obj["im:image"]?.jsonArray
            val cover = images?.lastOrNull()?.jsonObject?.get("label")?.jsonPrimitive?.contentOrNull
                ?.let { upgradeArtworkUrl(it) }
            val id = obj["id"]?.jsonObject?.get("attributes")?.jsonObject?.get("im:id")
                ?.jsonPrimitive?.contentOrNull
                ?: "$title:$author"
            val summary = obj.nestedLabel("summary")?.let { stripHtml(it) }
            val genre = obj["category"]?.jsonObject?.get("attributes")?.jsonObject?.get("label")
                ?.jsonPrimitive?.contentOrNull
            val releaseDate = obj["im:releaseDate"]?.jsonObject?.get("attributes")?.jsonObject
                ?.get("label")?.jsonPrimitive?.contentOrNull

            DiscoverBook(
                id = "itunes:$id",
                title = title,
                author = author,
                coverUrl = cover,
                summary = summary,
                genre = genre,
                releaseDate = releaseDate
            )
        }
    }

    internal fun parseSearchJson(body: String): List<DiscoverBook> {
        val root = json.parseToJsonElement(body).jsonObject
        val results = root["results"] as? JsonArray ?: return emptyList()
        return results.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val title = obj["collectionName"]?.jsonPrimitive?.contentOrNull
                ?: obj["trackName"]?.jsonPrimitive?.contentOrNull
                ?: return@mapNotNull null
            val author = obj["artistName"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val cover = obj["artworkUrl100"]?.jsonPrimitive?.contentOrNull
                ?.let { upgradeArtworkUrl(it) }
            val id = obj["collectionId"]?.jsonPrimitive?.contentOrNull ?: "$title:$author"
            val summary = obj["description"]?.jsonPrimitive?.contentOrNull?.let { stripHtml(it) }
            val genre = obj["primaryGenreName"]?.jsonPrimitive?.contentOrNull
            val releaseDate = obj["releaseDate"]?.jsonPrimitive?.contentOrNull?.take(10)

            DiscoverBook(
                id = "itunes:$id",
                title = title,
                author = author,
                coverUrl = cover,
                summary = summary,
                genre = genre,
                releaseDate = releaseDate
            )
        }
    }

    private fun JsonObject.nestedLabel(key: String): String? =
        (this[key] as? JsonObject)?.get("label")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun httpGet(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Discover API returned HTTP $code")
            }
            conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val CACHE_TTL_MS = 10L * 60L * 1000L
        private const val TIMEOUT_MS = 15_000
        private const val USER_AGENT = "StreamRelay/2.0 (Android)"

        val GENRE_FILTERS = listOf(
            "Top Charts" to "",
            "Sci-Fi" to "science fiction audiobook",
            "Fantasy" to "fantasy audiobook",
            "Thriller" to "thriller mystery audiobook",
            "Non-Fiction" to "bestselling nonfiction audiobook",
            "History" to "history audiobook",
            "Self-Help" to "self improvement audiobook",
            "Biography" to "biography memoir audiobook"
        )

        fun upgradeArtworkUrl(url: String): String =
            url.replace(Regex("""\d+x\d+bb\.(jpg|png)"""), "600x600bb.$1")

        fun stripHtml(raw: String): String =
            Jsoup.parse(raw).text().trim()
    }
}
