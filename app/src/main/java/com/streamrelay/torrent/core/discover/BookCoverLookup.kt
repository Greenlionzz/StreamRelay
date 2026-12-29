package com.streamrelay.torrent.core.discover

import com.streamrelay.torrent.core.sources.SourceHttp
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class CoverMatchResult(
    val matches: List<DiscoverBook>,
    val sourceLabel: String? = null
)

/**
 * Resolves audiobook covers and metadata from raw torrent names, magnet `dn=` strings, or manual
 * title/author queries using Apple iTunes Audiobooks first and Open Library as a fallback.
 */
class BookCoverLookup(
    private val itunesSearch: suspend (query: String, country: String) -> List<DiscoverBook>,
    private val openLibraryGet: (url: String) -> String = Companion::httpGet
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun lookup(
        rawQuery: String,
        authorHint: String = "",
        country: String = "us",
        limit: Int = MAX_MATCHES
    ): CoverMatchResult = withContext(Dispatchers.IO) {
        val parsed = TorrentTitleParser.parseBookQuery(rawQuery)
        val effectiveTitle = parsed.title.trim()
        val effectiveAuthor = authorHint.trim().ifBlank { parsed.author.trim() }
        if (effectiveTitle.isBlank()) {
            return@withContext CoverMatchResult(emptyList(), null)
        }

        val candidates = buildQueryCandidates(effectiveTitle, effectiveAuthor)
        val targetTitleTokens = SourceHttp.tokenize(effectiveTitle)
        val targetAuthorTokens = SourceHttp.tokenize(effectiveAuthor)

        for (query in candidates) {
            val itunesHits = runCatching { itunesSearch(query, country) }.getOrDefault(emptyList())
            val ranked = rankAndDedupe(itunesHits, targetTitleTokens, targetAuthorTokens, limit)
            if (ranked.isNotEmpty()) {
                return@withContext CoverMatchResult(ranked, "iTunes")
            }
        }

        // Fallback to Open Library if iTunes returned no audiobook matches (e.g. older/indie editions).
        for (query in candidates.take(2)) {
            val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
            val url = "https://openlibrary.org/search.json?q=$encoded&limit=8&fields=key,title,author_name,cover_i,first_publish_year,subject"
            val hits = runCatching { parseOpenLibraryJson(openLibraryGet(url)) }.getOrDefault(emptyList())
            val ranked = rankAndDedupe(hits, targetTitleTokens, targetAuthorTokens, limit)
            if (ranked.isNotEmpty()) {
                return@withContext CoverMatchResult(ranked, "Open Library")
            }
        }

        CoverMatchResult(emptyList(), null)
    }

    internal fun buildQueryCandidates(title: String, author: String): List<String> = buildList {
        val cleanTitle = title.trim()
        val cleanAuthor = author.trim()
        if (cleanAuthor.isNotBlank()) {
            add("$cleanTitle $cleanAuthor")
        }
        if (cleanTitle.isNotBlank() && cleanTitle !in this) {
            add(cleanTitle)
        }
        val words = cleanTitle.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size > 4) {
            val shortened = words.take(4).joinToString(" ")
            if (shortened !in this) add(shortened)
        }
    }

    internal fun parseOpenLibraryJson(body: String): List<DiscoverBook> {
        val root = json.parseToJsonElement(body).jsonObject
        val docs = root["docs"] as? JsonArray ?: return emptyList()
        return docs.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val coverId = obj["cover_i"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val author = (obj["author_name"] as? JsonArray)
                ?.firstOrNull()?.jsonPrimitive?.contentOrNull.orEmpty()
            val key = obj["key"]?.jsonPrimitive?.contentOrNull ?: "$title:$author"
            val year = obj["first_publish_year"]?.jsonPrimitive?.intOrNull?.toString()
            val genre = (obj["subject"] as? JsonArray)
                ?.firstOrNull()?.jsonPrimitive?.contentOrNull

            DiscoverBook(
                id = "ol:$key",
                title = title,
                author = author,
                coverUrl = "https://covers.openlibrary.org/b/id/$coverId-L.jpg",
                summary = null,
                genre = genre,
                releaseDate = year
            )
        }
    }

    private fun rankAndDedupe(
        books: List<DiscoverBook>,
        targetTitleTokens: Set<String>,
        targetAuthorTokens: Set<String>,
        limit: Int
    ): List<DiscoverBook> {
        val seen = mutableSetOf<String>()
        return books
            .filter { !it.coverUrl.isNullOrBlank() }
            .filter { seen.add("${it.title.lowercase().trim()}|${it.author.lowercase().trim()}") }
            .sortedByDescending { book ->
                val titleTokens = SourceHttp.tokenize(book.title)
                val authorTokens = SourceHttp.tokenize(book.author)
                val titleOverlap = if (targetTitleTokens.isEmpty()) 0 else titleTokens.intersect(targetTitleTokens).size
                val authorOverlap = if (targetAuthorTokens.isEmpty()) 0 else authorTokens.intersect(targetAuthorTokens).size
                val exactTitleBonus = if (targetTitleTokens.isNotEmpty() && titleTokens == targetTitleTokens) 5 else 0
                (titleOverlap * 4) + (authorOverlap * 3) + exactTitleBonus
            }
            .take(limit)
    }

    companion object {
        private const val MAX_MATCHES = 6
        private const val TIMEOUT_MS = 12_000
        private const val USER_AGENT = "StreamRelay/2.6 (Android)"

        fun httpGet(url: String): String {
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
                    throw IllegalStateException("Open Library API returned HTTP $code")
                }
                conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }
    }
}
