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
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    val DEFAULT_TRACKERS = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://open.demonii.com:1337/announce",
        "udp://explodie.org:6969/announce"
    )

    fun fetchHtml(url: String, referer: String? = null): String =
        fetchHtmlWithUrl(url, referer).second

    fun fetchHtmlWithUrl(url: String, referer: String? = null): Pair<String, String> {
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            if (!referer.isNullOrBlank()) {
                setRequestProperty("Referer", referer)
            }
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

    fun postForm(url: String, formBody: String, referer: String? = null): String? {
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            instanceFollowRedirects = true
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setRequestProperty("X-Requested-With", "XMLHttpRequest")
            if (!referer.isNullOrBlank()) {
                setRequestProperty("Referer", referer)
            }
        }
        return try {
            conn.outputStream.use { it.write(formBody.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    /** Appends public UDP trackers if the magnet link doesn't already include any. */
    fun ensureTrackers(magnetUri: String, trackers: List<String> = DEFAULT_TRACKERS): String {
        val trimmed = magnetUri.trim()
        if (!trimmed.startsWith("magnet:?", ignoreCase = true)) return trimmed
        if (trimmed.contains("&tr=", ignoreCase = true)) return trimmed
        val sb = StringBuilder(trimmed)
        for (tr in trackers) {
            sb.append("&tr=").append(java.net.URLEncoder.encode(tr, Charsets.UTF_8.name()))
        }
        return sb.toString()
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
