package com.streamrelay.torrent.core.sources

/** Candidate audiobook torrent found on a configured source. */
data class SourceResult(
    val sourceId: String,
    val sourceName: String,
    val title: String,
    val detailUrl: String,
    val magnetUri: String? = null,
    val sizeText: String? = null,
    val formatText: String? = null,
    val seeders: Int? = null,
    val coverUrl: String? = null,
    val relevanceScore: Int = 0
)

data class SourceSearchOutcome(
    val sourceId: String,
    val sourceName: String,
    val results: List<SourceResult> = emptyList(),
    val error: String? = null
)

data class SourceSearchBundle(
    val query: String,
    val results: List<SourceResult>,
    val outcomes: List<SourceSearchOutcome>
)

interface AudiobookSource {
    val id: String
    val name: String

    suspend fun search(baseUrl: String, query: String): List<SourceResult>

    /** Resolves a magnet URI for a result (may fetch the detail page lazily). */
    suspend fun resolveMagnet(result: SourceResult): String
}

object SourceHttp {
    const val TIMEOUT_MS = 15_000
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    fun fetchHtml(url: String): String = fetchHtmlWithUrl(url).second

    fun fetchHtmlWithUrl(url: String): Pair<String, String> {
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        }
        return try {
            val code = conn.responseCode
            val finalUrl = conn.url?.toString() ?: url
            val body = runCatching {
                (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
            }.getOrDefault("")
            if (code == 403 || code == 503 || looksLikeChallenge(body)) {
                throw IllegalStateException("Site returned anti-bot challenge or HTTP $code")
            }
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            finalUrl to body
        } finally {
            conn.disconnect()
        }
    }

    /** Strips edition noise like `(Unabridged)`, subtitles after `:`, and punctuation for cleaner search queries. */
    fun cleanSearchQuery(raw: String): String =
        raw.substringBefore(':')
            .replace(Regex("""\([^)]*\)"""), " ")
            .replace(Regex("""\[[^\]]*\]"""), " ")
            .replace(Regex("""[^a-zA-Z0-9\s]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .lowercase()

    private fun looksLikeChallenge(html: String): Boolean {
        val lower = html.lowercase()
        return lower.contains("cf-browser-verification") ||
            lower.contains("challenge-platform") ||
            lower.contains("just a moment...") && lower.contains("cloudflare")
    }

    fun normalizeUrl(baseUrl: String, href: String): String {
        val trimmed = href.trim()
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "${baseUrl.trimEnd('/')}$trimmed"
            else -> "${baseUrl.trimEnd('/')}/$trimmed"
        }
    }

    fun tokenize(text: String): Set<String> =
        text.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .toSet()

    fun scoreMatch(queryTokens: Set<String>, title: String): Int {
        if (queryTokens.isEmpty()) return 0
        val titleTokens = tokenize(title)
        val overlap = queryTokens.count { it in titleTokens }
        val ratio = (overlap * 100) / queryTokens.size
        return ratio + (overlap * 5)
    }

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "book", "audiobook", "unabridged", "novel", "by", "of", "in", "to"
    )
}
