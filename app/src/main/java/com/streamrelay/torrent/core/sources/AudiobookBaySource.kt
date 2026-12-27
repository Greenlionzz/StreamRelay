package com.streamrelay.torrent.core.sources

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup

/**
 * Scraper for AudioBookBay (`audiobookbay.lu` or configurable mirror domain).
 * Parses search cards and lazily resolves magnet links from detail pages.
 */
class AudiobookBaySource(
    private val pageFetcher: (String) -> Pair<String, String> = SourceHttp::fetchHtmlWithUrl
) : AudiobookSource {

    override val id: String = ID
    override val name: String = "AudioBookBay"

    override suspend fun search(baseUrl: String, query: String): List<SourceResult> =
        withContext(Dispatchers.IO) {
            val cleanBase = baseUrl.trim().trimEnd('/')
            val normalizedQuery = SourceHttp.cleanSearchQuery(query)
                .ifBlank { query.trim().lowercase() }
            val encoded = URLEncoder.encode(normalizedQuery, StandardCharsets.UTF_8.name())
            val url = "$cleanBase/?s=$encoded&tt=1"
            val (finalUrl, html) = pageFetcher(url)
            if (normalizedQuery.isNotBlank() && !finalUrl.contains("s=")) {
                throw IllegalStateException("AudioBookBay redirected search to homepage")
            }
            parseSearchHtml(cleanBase, html)
        }

    override suspend fun resolveMagnet(result: SourceResult): String = withContext(Dispatchers.IO) {
        if (!result.magnetUri.isNullOrBlank()) return@withContext result.magnetUri
        val (_, html) = pageFetcher(result.detailUrl)
        parseDetailMagnet(html, result.title)
            ?: throw IllegalStateException("No info hash found on AudioBookBay page")
    }

    internal fun parseSearchHtml(baseUrl: String, html: String): List<SourceResult> {
        val doc = Jsoup.parse(html, baseUrl)
        val posts = doc.select("div.post")
        return posts.mapNotNull { post ->
            val link = post.selectFirst("div.postTitle h2 a, .postTitle a") ?: return@mapNotNull null
            val title = link.text().trim()
            val href = link.attr("href").trim()
            if (title.isBlank() || href.isBlank()) return@mapNotNull null

            val detailUrl = SourceHttp.normalizeUrl(baseUrl, href)
            val contentText = post.selectFirst("div.postContent")?.text().orEmpty()
            val sizeMatch = SIZE_REGEX.find(contentText)?.groupValues?.getOrNull(1)?.trim()
            val formatMatch = FORMAT_REGEX.find(contentText)?.groupValues?.getOrNull(1)?.trim()
            val coverSrc = post.selectFirst("div.postContent img")?.attr("src")
                ?.takeIf { it.isNotBlank() && !it.contains("default") }
                ?.let { SourceHttp.normalizeUrl(baseUrl, it) }

            SourceResult(
                sourceId = ID,
                sourceName = name,
                title = title,
                detailUrl = detailUrl,
                magnetUri = null,
                sizeText = sizeMatch,
                formatText = formatMatch,
                coverUrl = coverSrc
            )
        }
    }

    internal fun parseDetailMagnet(html: String, fallbackTitle: String): String? {
        val doc = Jsoup.parse(html)
        var infoHash: String? = null
        val trackers = mutableListOf<String>()

        for (row in doc.select("tr")) {
            val cells = row.select("td")
            if (cells.size < 2) continue
            val label = cells[0].text().trim().lowercase()
            val value = cells[1].text().trim()
            when {
                label.startsWith("info hash") -> {
                    val match = HASH_REGEX.find(value)
                    if (match != null) infoHash = match.value.lowercase()
                }

                label.startsWith("tracker") && value.isNotBlank() -> {
                    trackers += value
                }
            }
        }

        if (infoHash == null) {
            infoHash = INFO_HASH_FALLBACK_REGEX.find(html)?.groupValues?.getOrNull(1)?.lowercase()
        }
        val hash = infoHash ?: return null

        val encodedTitle = URLEncoder.encode(fallbackTitle.ifBlank { hash }, StandardCharsets.UTF_8.name())
        val sb = StringBuilder("magnet:?xt=urn:btih:")
            .append(hash)
            .append("&dn=")
            .append(encodedTitle)
        val trackerList = trackers.distinct().ifEmpty { DEFAULT_TRACKERS }
        for (tr in trackerList) {
            sb.append("&tr=").append(URLEncoder.encode(tr, StandardCharsets.UTF_8.name()))
        }
        return sb.toString()
    }

    companion object {
        const val ID = "abb"
        private val SIZE_REGEX = Regex("""(?i)File\s*Size\s*:\s*([0-9.,]+\s*[KMGT]?i?B)""")
        private val FORMAT_REGEX = Regex("""(?i)Format\s*:\s*([A-Za-z0-9/,\s]{2,20})""")
        private val HASH_REGEX = Regex("""[a-fA-F0-9]{40}""")
        private val INFO_HASH_FALLBACK_REGEX = Regex("""(?is)Info\s*Hash\s*:?\s*</td>\s*<td[^>]*>\s*([a-fA-F0-9]{40})""")
        private val DEFAULT_TRACKERS = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce"
        )
    }
}
