package com.streamrelay.torrent.core.sources

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup

/**
 * Audiobooks-only scraper for `extto.org` (or configurable mirror domain).
 *
 * Ported from VyseAudio's working scraper strategy:
 * - Tries strict audiobooks subcategory first (`/browse/?q=...&cat=books&subcat=audio-books`),
 *   then falls back to `/browse/?q=... audiobook&cat=books` and `/search/?q=... audiobook&cat=books`.
 * - Rejects ebooks/video/games/software/adult releases unless explicit audio signals are present.
 * - Uses 3-step magnet resolution: inline/detail-page magnet -> AJAX endpoints
 *   (`/ajax/getTorrentMagnet.php`, `/ajax/getMagnet.php`) -> 40-char SHA-1 infohash fallback,
 *   always appending public trackers.
 */
class ExttoSource(
    private val htmlFetcher: (url: String, referer: String?) -> String = SourceHttp::fetchHtml,
    private val formPoster: (url: String, formBody: String, referer: String?) -> String? = SourceHttp::postForm
) : AudiobookSource {
    override val id: String = ID
    override val name: String = "Extto"

    override suspend fun search(baseUrl: String, query: String): List<SourceResult> =
        withContext(Dispatchers.IO) {
            val cleanBase = baseUrl.trim().trimEnd('/')
            val cleaned = SourceHttp.cleanSearchQuery(query).ifBlank { query.trim() }
            val encodedStrict = URLEncoder.encode(cleaned, StandardCharsets.UTF_8.name())
            val encodedWithAudio = URLEncoder.encode(
                if (cleaned.contains("audiobook", ignoreCase = true)) cleaned else "$cleaned audiobook",
                StandardCharsets.UTF_8.name()
            )
            val referer = "$cleanBase/"
            val candidates = listOf(
                "$cleanBase/browse/?q=$encodedStrict&cat=books&subcat=audio-books",
                "$cleanBase/browse/?q=$encodedWithAudio&cat=books",
                "$cleanBase/search/?q=$encodedWithAudio&cat=books"
            )

            var lastError: Throwable? = null
            for (url in candidates) {
                try {
                    val html = htmlFetcher(url, referer)
                    val parsed = parseSearchHtml(cleanBase, html)
                    if (parsed.isNotEmpty()) {
                        return@withContext parsed.sortedByDescending { it.seeders ?: -1 }
                    }
                } catch (t: Throwable) {
                    lastError = t
                }
            }
            if (lastError != null) {
                throw lastError
            }
            emptyList()
        }

    override suspend fun resolveMagnet(result: SourceResult): String = withContext(Dispatchers.IO) {
        if (!result.magnetUri.isNullOrBlank()) {
            return@withContext SourceHttp.ensureTrackers(result.magnetUri)
        }

        val baseUrl = extractBaseUrl(result.detailUrl)
        val html = htmlFetcher(result.detailUrl, "$baseUrl/")

        // Step 1: Direct magnet link in detail HTML
        extractMagnet(html)?.let { return@withContext SourceHttp.ensureTrackers(it) }

        // Step 2: AJAX magnet endpoints (POST then GET using torrent ID)
        val torrentId = extractTorrentId(result.detailUrl, html)
        if (torrentId != null) {
            for (endpoint in AJAX_MAGNET_ENDPOINTS) {
                val url = "$baseUrl$endpoint"
                val postResp = formPoster(url, "id=$torrentId&torrent_id=$torrentId", result.detailUrl)
                postResp?.let(::extractMagnet)?.let { return@withContext SourceHttp.ensureTrackers(it) }

                val getResp = runCatching {
                    htmlFetcher("$url?id=$torrentId", result.detailUrl)
                }.getOrNull()
                getResp?.let(::extractMagnet)?.let { return@withContext SourceHttp.ensureTrackers(it) }
            }
        }

        // Step 3: Fallback magnet built from any 40-char SHA-1 infohash on the page
        val hash = INFO_HASH_REGEX.find(html)?.value?.lowercase()
            ?: throw IllegalStateException("No magnet link or infohash found on Extto page")
        val encodedName = URLEncoder.encode(result.title.ifBlank { hash }, StandardCharsets.UTF_8.name())
        SourceHttp.ensureTrackers("magnet:?xt=urn:btih:$hash&dn=$encodedName")
    }

    internal fun parseSearchHtml(baseUrl: String, html: String): List<SourceResult> {
        val doc = Jsoup.parse(html, baseUrl)
        val results = mutableListOf<SourceResult>()
        val seenUrls = mutableSetOf<String>()

        val titleLinks = doc.select("a.torrent-title-link")
        if (titleLinks.isNotEmpty()) {
            for (link in titleLinks) {
                val title = link.text().trim()
                val href = link.attr("href").trim()
                if (title.isBlank() || href.isBlank()) continue

                val container = link.closest("tr") ?: link.closest("div.search-item") ?: link.parent()?.parent()
                val containerText = container?.text().orEmpty()
                if (!isLikelyAudiobook(title, containerText)) continue

                val detailUrl = SourceHttp.normalizeUrl(baseUrl, href)
                if (!seenUrls.add(detailUrl)) continue

                val magnet = container?.selectFirst("a.search-magnet-btn[href^=magnet:?], a[href^=magnet:?]")
                    ?.attr("href")?.trim()?.takeIf { it.startsWith("magnet:?", ignoreCase = true) }
                    ?.let { SourceHttp.ensureTrackers(it) }
                val sizeText = SIZE_REGEX.find(containerText)?.value
                val seeders = extractSeeders(container)

                results += SourceResult(
                    sourceId = ID,
                    sourceName = name,
                    title = title,
                    detailUrl = detailUrl,
                    magnetUri = magnet,
                    sizeText = sizeText,
                    seeders = seeders
                )
            }
            return results
        }

        // Fallback for table/list variants
        for (row in doc.select("tr")) {
            val link = row.selectFirst("a[href*=/post-detail/], a[href*=/torrent/]") ?: continue
            val title = link.text().trim()
            if (title.isBlank()) continue
            val rowText = row.text()
            if (!isLikelyAudiobook(title, rowText)) continue

            val detailUrl = SourceHttp.normalizeUrl(baseUrl, link.attr("href"))
            if (!seenUrls.add(detailUrl)) continue

            val magnet = row.selectFirst("a[href^=magnet:?]")?.attr("href")?.trim()
                ?.takeIf { it.startsWith("magnet:?", ignoreCase = true) }
                ?.let { SourceHttp.ensureTrackers(it) }
            val sizeText = SIZE_REGEX.find(rowText)?.value
            val seeders = extractSeeders(row)

            results += SourceResult(
                sourceId = ID,
                sourceName = name,
                title = title,
                detailUrl = detailUrl,
                magnetUri = magnet,
                sizeText = sizeText,
                seeders = seeders
            )
        }
        return results
    }

    internal fun isLikelyAudiobook(title: String, rowContext: String = ""): Boolean {
        val combined = "$title $rowContext".lowercase()
        val hasAudioSignal = AUDIO_SIGNAL_REGEX.containsMatchIn(combined)
        val hasRejectedSignal = REJECTED_EXT_OR_CAT_REGEX.containsMatchIn(combined)
        return when {
            hasRejectedSignal && !hasAudioSignal -> false
            else -> true
        }
    }

    private fun extractSeeders(container: org.jsoup.nodes.Element?): Int? {
        if (container == null) return null
        return container.selectFirst(".seeders, td.text-success, span.seed, .seeds")
            ?.text()?.trim()?.replace(",", "")?.toIntOrNull()
    }

    private fun extractMagnet(text: String): String? {
        val match = MAGNET_REGEX.find(text)?.value ?: return null
        return match.replace("&amp;", "&").trim()
    }

    private fun extractTorrentId(detailUrl: String, html: String): String? {
        // Common patterns: /post-detail/5535fe/..., data-id="12345", torrent_id=12345
        HTML_ID_REGEX.find(html)?.groupValues?.getOrNull(1)?.let { return it }
        return URL_ID_REGEX.find(detailUrl)?.groupValues?.getOrNull(1)
    }

    private fun extractBaseUrl(url: String): String = runCatching {
        val uri = URI(url)
        "${uri.scheme}://${uri.authority}"
    }.getOrDefault("https://extto.org")

    companion object {
        const val ID = "extto"
        private val SIZE_REGEX = Regex("""\b\d+(?:\.\d+)?\s*(?:GiB|MiB|KiB|GB|MB|KB)\b""")
        private val MAGNET_REGEX = Regex("""magnet:\?xt=urn:btih:[a-zA-Z0-9]{32,40}[^"'<>\s]*""", RegexOption.IGNORE_CASE)
        private val INFO_HASH_REGEX = Regex("""\b[a-fA-F0-9]{40}\b""")
        private val HTML_ID_REGEX = Regex("""(?i)(?:data-id|torrent_id|data-torrent-id)\s*[:=]\s*["']?([0-9a-f]{4,16})["']?""")
        private val URL_ID_REGEX = Regex("""/(?:post-detail|torrent)/([0-9a-fA-F]{4,16})(?:/|$)""")
        private val AUDIO_SIGNAL_REGEX = Regex(
            """\b(?:audiobook|audio\s*book|m4b|mp3|m4a|unabridged|narrated|bitrate|kbps|audio-books)\b""",
            RegexOption.IGNORE_CASE
        )
        private val REJECTED_EXT_OR_CAT_REGEX = Regex(
            """\b(?:epub|pdf|mobi|azw3|cbr|cbz|ebook|e-book|mkv|avi|x264|x265|hevc|1080p|720p|2160p|bluray|webrip|dvdrip|exe|apk|iso|dmg|xxx|nsfw)\b""",
            RegexOption.IGNORE_CASE
        )
        private val AJAX_MAGNET_ENDPOINTS = listOf(
            "/ajax/getTorrentMagnet.php",
            "/ajax/getMagnet.php"
        )
    }
}
