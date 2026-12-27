package com.streamrelay.torrent.core.sources

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup

/**
 * Scraper for `extto.org` (or configurable mirror domain).
 * Appends `audiobook` to queries so results stay focused on audiobooks.
 */
class ExttoSource(
    private val htmlFetcher: (String) -> String = SourceHttp::fetchHtml
) : AudiobookSource {
    override val id: String = ID
    override val name: String = "Extto"

    override suspend fun search(baseUrl: String, query: String): List<SourceResult> =
        withContext(Dispatchers.IO) {
            val cleanBase = baseUrl.trim().trimEnd('/')
            val cleaned = SourceHttp.cleanSearchQuery(query).ifBlank { query.trim() }
            val effectiveQuery = if (cleaned.contains("audiobook", ignoreCase = true)) {
                cleaned
            } else {
                "$cleaned audiobook"
            }
            val encoded = URLEncoder.encode(effectiveQuery, StandardCharsets.UTF_8.name())
            val url = "$cleanBase/browse/?q=$encoded"
            val html = htmlFetcher(url)
            parseSearchHtml(cleanBase, html)
        }

    override suspend fun resolveMagnet(result: SourceResult): String = withContext(Dispatchers.IO) {
        if (!result.magnetUri.isNullOrBlank()) return@withContext result.magnetUri
        val html = htmlFetcher(result.detailUrl)
        val doc = Jsoup.parse(html, result.detailUrl)
        val magnet = doc.selectFirst("a[href^=magnet:?]")?.attr("href")?.trim()
        magnet?.takeIf { it.startsWith("magnet:?") }
            ?: throw IllegalStateException("No magnet link found on Extto page")
    }

    internal fun parseSearchHtml(baseUrl: String, html: String): List<SourceResult> {
        val doc = Jsoup.parse(html, baseUrl)
        val titleLinks = doc.select("a.torrent-title-link")
        if (titleLinks.isEmpty()) {
            // Fallback for table/list variants
            return doc.select("tr").mapNotNull { row ->
                val link = row.selectFirst("a[href*=/post-detail/], a[href*=/torrent/]") ?: return@mapNotNull null
                val title = link.text().trim()
                if (title.isBlank()) return@mapNotNull null
                val magnet = row.selectFirst("a[href^=magnet:?]")?.attr("href")?.trim()
                val sizeText = SIZE_REGEX.find(row.text())?.value
                SourceResult(
                    sourceId = ID,
                    sourceName = name,
                    title = title,
                    detailUrl = SourceHttp.normalizeUrl(baseUrl, link.attr("href")),
                    magnetUri = magnet,
                    sizeText = sizeText
                )
            }
        }

        return titleLinks.mapNotNull { link ->
            val title = link.text().trim()
            val href = link.attr("href").trim()
            if (title.isBlank() || href.isBlank()) return@mapNotNull null

            val container = link.closest("tr") ?: link.closest("div.search-item") ?: link.parent()?.parent()
            val magnet = container?.selectFirst("a.search-magnet-btn[href^=magnet:?], a[href^=magnet:?]")
                ?.attr("href")?.trim()
            val containerText = container?.text().orEmpty()
            val sizeText = SIZE_REGEX.find(containerText)?.value
            val seeders = container?.selectFirst(".seeders, td.text-success, span.seed, .seeds")
                ?.text()?.trim()?.replace(",", "")?.toIntOrNull()

            SourceResult(
                sourceId = ID,
                sourceName = name,
                title = title,
                detailUrl = SourceHttp.normalizeUrl(baseUrl, href),
                magnetUri = magnet,
                sizeText = sizeText,
                seeders = seeders
            )
        }
    }

    companion object {
        const val ID = "extto"
        private val SIZE_REGEX = Regex("""\b\d+(?:\.\d+)?\s*(?:GiB|MiB|KiB|GB|MB|KB)\b""")
    }
}
