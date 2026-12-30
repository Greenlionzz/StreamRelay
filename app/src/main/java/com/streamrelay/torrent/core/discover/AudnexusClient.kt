package com.streamrelay.torrent.core.discover

import com.streamrelay.torrent.core.player.AudioChapter
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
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

data class BookRatingBreakdown(
    val overallAverage: Double,
    val numRatings: Int = 0,
    val numReviews: Int = 0,
    val performanceAverage: Double? = null,
    val storyAverage: Double? = null,
    val fiveStarCount: Int = 0,
    val fourStarCount: Int = 0,
    val threeStarCount: Int = 0,
    val twoStarCount: Int = 0,
    val oneStarCount: Int = 0
)

data class BookReview(
    val title: String,
    val authorName: String,
    val body: String,
    val overallRating: Int? = null,
    val performanceRating: Int? = null,
    val storyRating: Int? = null,
    val submissionDate: String? = null
)

data class BookInfoResult(
    val provider: String,
    val title: String,
    val author: String = "",
    val narrator: String = "",
    val seriesName: String? = null,
    val seriesIndex: Float? = null,
    val releaseDate: String? = null,
    val releaseYear: Int? = null,
    val runtimeMinutes: Int? = null,
    val publisher: String? = null,
    val language: String? = null,
    val formatType: String? = null,
    val genre: String? = null,
    val summary: String? = null,
    val coverUrl: String? = null,
    val asin: String? = null,
    val rating: BookRatingBreakdown? = null,
    val reviews: List<BookReview> = emptyList(),
    val openLibraryRating: Double? = null,
    val openLibraryRatingsCount: Int = 0,
    val firstPublishYear: Int? = null,
    val pagesMedian: Int? = null,
    val subjects: List<String> = emptyList()
)

/**
 * Fetches rich audiobook metadata (narrator, series, release year, HD covers, ASIN), ratings,
 * listener reviews, and chapter markers from Audible's public catalog API, Audnexus
 * (`api.audnex.us`), and Open Library (keyless fallback).
 */
class AudnexusClient(
    private val httpGet: (url: String) -> String = Companion::defaultGet
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val infoCache = ConcurrentHashMap<String, BookInfoResult>()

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

    /**
     * Fetches rich book details, ratings (overall/story/performance + star bars), and listener
     * reviews from Audible's public catalog API, with an Open Library fallback for ratings/pages.
     */
    suspend fun fetchFullBookInfo(
        title: String,
        author: String = "",
        asin: String? = null,
        region: String = "us",
        reviewLimit: Int = 5
    ): BookInfoResult? = withContext(Dispatchers.IO) {
        val parsedQuery = TorrentTitleParser.parseBookQuery(title)
        val cleanTitle = parsedQuery.title.ifBlank { title.trim() }
        val cleanAuthor = author.trim().ifBlank { parsedQuery.author.trim() }
        val cleanAsin = asin?.trim()?.uppercase()?.takeIf { it.length >= 8 }
        if (cleanTitle.isBlank() && cleanAsin == null) return@withContext null

        val normRegion = region.lowercase().ifBlank { "us" }
        val cacheKey = "$normRegion|${cleanAsin.orEmpty()}|${cleanTitle.lowercase()}|${cleanAuthor.lowercase()}"
        infoCache[cacheKey]?.let { return@withContext it }

        val domain = regionToDomain(normRegion)
        val groups = "contributors,rating,series,product_desc,product_attrs,product_extended_attrs,media,category_ladders"

        var info: BookInfoResult? = null
        if (cleanAsin != null) {
            val url = "https://api.audible.$domain/1.0/catalog/products/$cleanAsin?response_groups=$groups"
            info = runCatching {
                val root = json.parseToJsonElement(httpGet(url)).jsonObject
                (root["product"] as? JsonObject)?.let { parseAudibleProductObject(it) }
            }.getOrNull()
        }

        if (info == null && cleanTitle.isNotBlank()) {
            val encodedTitle = URLEncoder.encode(cleanTitle, StandardCharsets.UTF_8.name())
            val authorParam = cleanAuthor.takeIf { it.isNotBlank() }?.let {
                "&author=${URLEncoder.encode(it, StandardCharsets.UTF_8.name())}"
            }.orEmpty()
            val url = "https://api.audible.$domain/1.0/catalog/products" +
                "?title=$encodedTitle$authorParam&num_results=4&response_groups=$groups"
            val hits = runCatching { parseAudibleFullCatalogJson(httpGet(url)) }.getOrDefault(emptyList())
            info = pickBestMatch(hits, cleanTitle, cleanAuthor)

            // Retry without author filter in case Audible formats author differently or torrent had extra text.
            if (info == null && cleanAuthor.isNotBlank()) {
                val titleOnlyUrl = "https://api.audible.$domain/1.0/catalog/products" +
                    "?title=$encodedTitle&num_results=4&response_groups=$groups"
                val fallbackHits = runCatching { parseAudibleFullCatalogJson(httpGet(titleOnlyUrl)) }
                    .getOrDefault(emptyList())
                info = pickBestMatch(fallbackHits, cleanTitle, cleanAuthor)
            }
        }

        // Fetch listener reviews from Audible if we resolved an ASIN.
        val resolvedAsin = info?.asin ?: cleanAsin
        if (info != null && resolvedAsin != null) {
            val reviewsUrl = "https://api.audible.$domain/1.0/catalog/products/$resolvedAsin/reviews" +
                "?num_results=${reviewLimit.coerceIn(1, 10)}"
            val reviews = runCatching { parseAudibleReviewsJson(httpGet(reviewsUrl)) }
                .getOrDefault(emptyList())
            if (reviews.isNotEmpty()) {
                info = info.copy(reviews = reviews)
            }
        }

        // Query Open Library for page count / first publish year / fallback community rating.
        if (cleanTitle.isNotBlank() && (info == null || info.rating == null || info.pagesMedian == null)) {
            val encTitle = URLEncoder.encode(cleanTitle, StandardCharsets.UTF_8.name())
            val encAuthor = cleanAuthor.takeIf { it.isNotBlank() }?.let {
                "&author=${URLEncoder.encode(it, StandardCharsets.UTF_8.name())}"
            }.orEmpty()
            val olUrl = "https://openlibrary.org/search.json?title=$encTitle$encAuthor&limit=1" +
                "&fields=title,ratings_average,ratings_count,first_publish_year,subject,number_of_pages_median"
            val ol = runCatching { parseOpenLibraryInfoJson(httpGet(olUrl)) }.getOrNull()
            if (ol != null) {
                info = if (info == null) {
                    ol.copy(
                        title = cleanTitle,
                        author = cleanAuthor
                    )
                } else {
                    info.copy(
                        openLibraryRating = ol.openLibraryRating,
                        openLibraryRatingsCount = ol.openLibraryRatingsCount,
                        firstPublishYear = ol.firstPublishYear ?: info.firstPublishYear,
                        pagesMedian = ol.pagesMedian ?: info.pagesMedian,
                        subjects = if (info.subjects.isEmpty()) ol.subjects else info.subjects
                    )
                }
            }
        }

        if (info != null) {
            infoCache[cacheKey] = info
        }
        info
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

    internal fun parseAudibleFullCatalogJson(body: String): List<BookInfoResult> {
        val root = json.parseToJsonElement(body).jsonObject
        val products = root["products"] as? JsonArray ?: return emptyList()
        return products.mapNotNull { (it as? JsonObject)?.let(::parseAudibleProductObject) }
    }

    internal fun parseAudibleProductObject(obj: JsonObject): BookInfoResult? {
        val title = obj["title"].asStringSafe()?.takeIf { it.isNotBlank() } ?: return null
        val asin = obj["asin"].asStringSafe()?.takeIf { it.isNotBlank() }
        val authors = (obj["authors"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.get("name").asStringSafe() }
            ?.joinToString(", ")
            .orEmpty()
        val narrators = (obj["narrators"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.get("name").asStringSafe() }
            ?.joinToString(", ")
            .orEmpty()
        val firstSeries = (obj["series"] as? JsonArray)?.firstOrNull() as? JsonObject
        val seriesName = firstSeries?.get("title").asStringSafe()?.takeIf { it.isNotBlank() }
        val seriesIndex = firstSeries?.get("sequence").asStringSafe()?.let(::parseSequence)
        val images = obj["product_images"] as? JsonObject
        val coverUrl = images?.get("500").asStringSafe()
            ?: images?.values?.firstOrNull().asStringSafe()
        val releaseDate = obj["release_date"].asStringSafe()?.takeIf { it.isNotBlank() }
        val year = releaseDate?.take(4)?.toIntOrNull()
        val runtimeMinutes = obj["runtime_length_min"].asIntSafe()?.takeIf { it > 0 }
        val publisher = obj["publisher_name"].asStringSafe()?.takeIf { it.isNotBlank() }
        val language = obj["language"].asStringSafe()
            ?.takeIf { it.isNotBlank() }
            ?.replaceFirstChar { it.uppercase() }
        val formatType = obj["format_type"].asStringSafe()
            ?.takeIf { it.isNotBlank() }
            ?.replaceFirstChar { it.uppercase() }
        val summary = obj["publisher_summary"].asStringSafe()
            ?.let { Jsoup.parse(it).text().trim() }
            ?.takeIf { it.isNotBlank() }
        val genre = (obj["category_ladders"] as? JsonArray)
            ?.firstOrNull()?.let { it as? JsonObject }
            ?.get("ladder")?.let { it as? JsonArray }
            ?.firstOrNull()?.let { it as? JsonObject }
            ?.get("name").asStringSafe()

        val ratingObj = obj["rating"] as? JsonObject
        val overallDist = ratingObj?.get("overall_distribution") as? JsonObject
        val overallAvg = overallDist?.get("average_rating").asDoubleSafe()
            ?: overallDist?.get("display_average_rating").asDoubleSafe()
        val rating = if (overallAvg != null && overallAvg > 0.0) {
            val perfDist = ratingObj?.get("performance_distribution") as? JsonObject
            val storyDist = ratingObj?.get("story_distribution") as? JsonObject
            BookRatingBreakdown(
                overallAverage = overallAvg,
                numRatings = overallDist?.get("num_ratings").asIntSafe() ?: 0,
                numReviews = ratingObj?.get("num_reviews").asIntSafe() ?: 0,
                performanceAverage = (perfDist?.get("average_rating").asDoubleSafe()
                    ?: perfDist?.get("display_average_rating").asDoubleSafe())?.takeIf { it > 0.0 },
                storyAverage = (storyDist?.get("average_rating").asDoubleSafe()
                    ?: storyDist?.get("display_average_rating").asDoubleSafe())?.takeIf { it > 0.0 },
                fiveStarCount = overallDist?.get("num_five_star_ratings").asIntSafe() ?: 0,
                fourStarCount = overallDist?.get("num_four_star_ratings").asIntSafe() ?: 0,
                threeStarCount = overallDist?.get("num_three_star_ratings").asIntSafe() ?: 0,
                twoStarCount = overallDist?.get("num_two_star_ratings").asIntSafe() ?: 0,
                oneStarCount = overallDist?.get("num_one_star_ratings").asIntSafe() ?: 0
            )
        } else {
            null
        }

        return BookInfoResult(
            provider = "Audible",
            title = title,
            author = authors,
            narrator = narrators,
            seriesName = seriesName,
            seriesIndex = seriesIndex,
            releaseDate = releaseDate,
            releaseYear = year,
            runtimeMinutes = runtimeMinutes,
            publisher = publisher,
            language = language,
            formatType = formatType,
            genre = genre,
            summary = summary,
            coverUrl = coverUrl,
            asin = asin,
            rating = rating
        )
    }

    internal fun parseAudibleReviewsJson(body: String): List<BookReview> {
        val root = json.parseToJsonElement(body).jsonObject
        val arr = (root["customer_reviews"] ?: root["reviews"]) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val rawBody = obj["body"].asStringSafe()?.let { Jsoup.parse(it).text().trim() }.orEmpty()
            if (rawBody.isBlank()) return@mapNotNull null
            val ratingsObj = obj["ratings"] as? JsonObject
            BookReview(
                title = obj["title"].asStringSafe()?.trim().orEmpty(),
                authorName = obj["author_name"].asStringSafe()?.trim().orEmpty().ifBlank { "Listener" },
                body = rawBody,
                overallRating = ratingsObj?.get("overall_rating").asIntSafe()
                    ?: obj["overall_rating"].asIntSafe(),
                performanceRating = ratingsObj?.get("performance_rating").asIntSafe(),
                storyRating = ratingsObj?.get("story_rating").asIntSafe(),
                submissionDate = obj["submission_date"].asStringSafe()?.take(10)
            )
        }
    }

    internal fun parseOpenLibraryInfoJson(body: String): BookInfoResult? {
        val root = json.parseToJsonElement(body).jsonObject
        val doc = (root["docs"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val avg = doc["ratings_average"].asDoubleSafe()?.takeIf { it > 0.0 }
        val count = doc["ratings_count"].asIntSafe() ?: 0
        val firstYear = doc["first_publish_year"].asIntSafe()?.takeIf { it > 0 }
        val pages = doc["number_of_pages_median"].asIntSafe()?.takeIf { it > 0 }
        val subjects = (doc["subject"] as? JsonArray)
            ?.mapNotNull { it.asStringSafe()?.trim()?.takeIf { s -> s.isNotBlank() && s.length <= 28 && !s.contains(":") } }
            ?.distinct()
            ?.take(6)
            .orEmpty()
        if (avg == null && firstYear == null && pages == null && subjects.isEmpty()) return null
        return BookInfoResult(
            provider = "Open Library",
            title = doc["title"].asStringSafe().orEmpty(),
            openLibraryRating = avg,
            openLibraryRatingsCount = count,
            firstPublishYear = firstYear,
            pagesMedian = pages,
            subjects = subjects
        )
    }

    private fun pickBestMatch(hits: List<BookInfoResult>, targetTitle: String, targetAuthor: String): BookInfoResult? {
        if (hits.isEmpty()) return null
        val normTitle = normalize(targetTitle)
        val normAuthor = normalize(targetAuthor)
        return hits.maxByOrNull { hit ->
            val ht = normalize(hit.title)
            val ha = normalize(hit.author)
            var score = 0
            if (ht == normTitle) score += 100
            else if (ht.startsWith(normTitle) || normTitle.startsWith(ht)) score += 60
            else if (ht.contains(normTitle) || normTitle.contains(ht)) score += 40
            if (normAuthor.isNotBlank() && ha.isNotBlank()) {
                if (ha.contains(normAuthor) || normAuthor.contains(ha)) score += 50
            }
            if (hit.rating != null) score += 15
            if (!hit.summary.isNullOrBlank()) score += 10
            if (hit.runtimeMinutes != null) score += 5
            score
        }
    }

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun JsonElement?.asStringSafe(): String? =
        (this as? JsonPrimitive)?.contentOrNull

    private fun JsonElement?.asIntSafe(): Int? =
        (this as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }

    private fun JsonElement?.asDoubleSafe(): Double? =
        (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }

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
