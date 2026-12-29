package com.streamrelay.torrent.core.discover

import com.streamrelay.torrent.core.player.AudioChapter
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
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
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

data class RichBookMetadata(
    val provider: String,
    val title: String,
    val author: String = "",
    val narrator: String = "",
    val seriesName: String? = null,
    val seriesIndex: Float? = null,
    val releaseYear: Int? = null,
    val genre: String? = null,
    val summary: String? = null,
    val coverUrl: String? = null,
    val asin: String? = null
)

/**
 * Fetches rich audiobook metadata (narrator, series, release year, HD covers, ASIN) and chapter
 * markers from Audible's public catalog API and Audnexus (`api.audnex.us`).
 */
class AudnexusClient(
    private val httpGet: (url: String) -> String = Companion::defaultGet
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun searchBooks(
        title: String,
        author: String = "",
        region: String = "us",
        limit: Int = 6
    ): List<RichBookMetadata> = withContext(Dispatchers.IO) {
        val cleanTitle = TorrentTitleParser.parseBookQuery(title).title.ifBlank { title.trim() }
        if (cleanTitle.isBlank()) return@withContext emptyList()
        val domain = regionToDomain(region)
        val encodedTitle = URLEncoder.encode(cleanTitle, StandardCharsets.UTF_8.name())
        val authorParam = author.trim().takeIf { it.isNotBlank() }?.let {
            "&author=${URLEncoder.encode(it, StandardCharsets.UTF_8.name())}"
        }.orEmpty()
        val url = "https://api.audible.$domain/1.0/catalog/products" +
            "?title=$encodedTitle$authorParam&num_results=$limit&response_groups=contributors,media,series,category_ladders,product_desc"
        runCatching { parseAudibleCatalogJson(httpGet(url)) }.getOrDefault(emptyList())
    }

    suspend fun lookupBookByAsin(asin: String, region: String = "us"): RichBookMetadata? =
        withContext(Dispatchers.IO) {
            val cleanAsin = asin.trim().uppercase()
            if (cleanAsin.length < 8) return@withContext null
            val url = "https://api.audnex.us/books/$cleanAsin?region=${region.lowercase().ifBlank { "us" }}"
            runCatching { parseAudnexusBookJson(httpGet(url)) }.getOrNull()
        }

    suspend fun lookupChaptersByAsin(asin: String, region: String = "us"): List<AudioChapter> =
        withContext(Dispatchers.IO) {
            val cleanAsin = asin.trim().uppercase()
            if (cleanAsin.length < 8) return@withContext emptyList()
            val url = "https://api.audnex.us/books/$cleanAsin/chapters?region=${region.lowercase().ifBlank { "us" }}"
            runCatching { parseAudnexusChaptersJson(httpGet(url)) }.getOrDefault(emptyList())
        }

    internal fun parseAudibleCatalogJson(body: String): List<RichBookMetadata> {
        val root = json.parseToJsonElement(body).jsonObject
        val products = root["products"] as? JsonArray ?: return emptyList()
        return products.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val asin = obj["asin"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val authors = (obj["authors"] as? JsonArray)
                ?.mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
                ?.joinToString(", ")
                .orEmpty()
            val narrators = (obj["narrators"] as? JsonArray)
                ?.mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
                ?.joinToString(", ")
                .orEmpty()
            val firstSeries = (obj["series"] as? JsonArray)?.firstOrNull() as? JsonObject
            val seriesName = firstSeries?.get("title")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val seriesIndex = firstSeries?.get("sequence")?.jsonPrimitive?.contentOrNull
                ?.let { parseSequence(it) }
            val images = obj["product_images"] as? JsonObject
            val coverUrl = images?.get("500")?.jsonPrimitive?.contentOrNull
                ?: images?.values?.firstOrNull()?.jsonPrimitive?.contentOrNull
            val year = obj["release_date"]?.jsonPrimitive?.contentOrNull?.take(4)?.toIntOrNull()
            val summary = obj["publisher_summary"]?.jsonPrimitive?.contentOrNull
                ?.let { Jsoup.parse(it).text().trim() }
                ?.takeIf { it.isNotBlank() }
            val genre = (obj["category_ladders"] as? JsonArray)
                ?.firstOrNull()?.let { it as? JsonObject }
                ?.get("ladder")?.let { it as? JsonArray }
                ?.firstOrNull()?.let { it as? JsonObject }
                ?.get("name")?.jsonPrimitive?.contentOrNull

            RichBookMetadata(
                provider = "Audible",
                title = title,
                author = authors,
                narrator = narrators,
                seriesName = seriesName,
                seriesIndex = seriesIndex,
                releaseYear = year,
                genre = genre,
                summary = summary,
                coverUrl = coverUrl,
                asin = asin
            )
        }
    }

    internal fun parseAudnexusBookJson(body: String): RichBookMetadata? {
        val obj = json.parseToJsonElement(body).jsonObject
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val authors = (obj["authors"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
            ?.joinToString(", ")
            .orEmpty()
        val narrators = (obj["narrators"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
            ?.joinToString(", ")
            .orEmpty()
        val primarySeries = obj["seriesPrimary"] as? JsonObject
        val seriesName = primarySeries?.get("name")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val seriesIndex = primarySeries?.get("position")?.jsonPrimitive?.contentOrNull
            ?.let { parseSequence(it) }
        val year = obj["releaseDate"]?.jsonPrimitive?.contentOrNull?.take(4)?.toIntOrNull()
        val genre = (obj["genres"] as? JsonArray)
            ?.firstOrNull()?.let { it as? JsonObject }
            ?.get("name")?.jsonPrimitive?.contentOrNull
        val summary = obj["summary"]?.jsonPrimitive?.contentOrNull
            ?.let { Jsoup.parse(it).text().trim() }
            ?.takeIf { it.isNotBlank() }
        return RichBookMetadata(
            provider = "Audnexus",
            title = title,
            author = authors,
            narrator = narrators,
            seriesName = seriesName,
            seriesIndex = seriesIndex,
            releaseYear = year,
            genre = genre,
            summary = summary,
            coverUrl = obj["image"]?.jsonPrimitive?.contentOrNull,
            asin = obj["asin"]?.jsonPrimitive?.contentOrNull
        )
    }

    internal fun parseAudnexusChaptersJson(body: String): List<AudioChapter> {
        val obj = json.parseToJsonElement(body).jsonObject
        val chapters = obj["chapters"] as? JsonArray ?: return emptyList()
        return chapters.mapNotNull { elem ->
            val c = elem as? JsonObject ?: return@mapNotNull null
            val title = c["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val startMs = c["startOffsetMs"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val lengthMs = c["lengthMs"]?.jsonPrimitive?.longOrNull ?: 0L
            AudioChapter(
                title = title,
                startMs = startMs.coerceAtLeast(0L),
                lengthMs = lengthMs.coerceAtLeast(0L),
                trackIndex = 0
            )
        }
    }

    private fun parseSequence(raw: String): Float? =
        Regex("""\d+(?:\.\d+)?""").find(raw)?.value?.toFloatOrNull()

    private fun regionToDomain(region: String): String = when (region.lowercase().trim()) {
        "uk", "gb" -> "co.uk"
        "ca" -> "ca"
        "au" -> "com.au"
        "de" -> "de"
        "fr" -> "fr"
        "in" -> "in"
        "jp" -> "co.jp"
        else -> "com"
    }

    companion object {
        private val client = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        fun defaultGet(url: String): String {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "StreamRelay/2.8 (Android)")
                .get()
                .build()
            return client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Audnexus/Audible HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
        }
    }
}
