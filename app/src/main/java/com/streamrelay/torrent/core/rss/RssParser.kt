package com.streamrelay.torrent.core.rss

import java.io.StringReader
import java.net.URI
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.jsoup.Jsoup
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

data class ParsedRssItem(
    val id: String,
    val title: String,
    val link: String?,
    val magnetUri: String?,
    val audioUrl: String?,
    val summary: String?,
    val publishedAt: Long,
    val coverUrl: String? = null,
    val author: String? = null,
    val formatTag: String? = null,
    val bitrateTag: String? = null,
    val durationMs: Long = 0L
)

data class ParsedRssFeed(
    val title: String,
    val items: List<ParsedRssItem>,
    val isPodcast: Boolean = false,
    val coverUrl: String? = null,
    val author: String? = null
)

/**
 * Dependency-free RSS 2.0 and Atom parser using JDK [DocumentBuilderFactory] (works on both
 * Android and plain JVM unit tests without Robolectric). Extracts inline `magnet:` URIs,
 * poster images (`media:content`, `media:thumbnail`, `enclosure` image, `itunes:image`, and
 * inline `<img>` tags), audio/torrent `<enclosure>` links, and AudioBookBay metadata pills.
 */
object RssParser {

    private val MAGNET_REGEX = Regex("""magnet:\?[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val WRITTEN_BY_REGEX = Regex(
        """(?i)Written\s+by\s*:\s*(.+?)(?=\s+(?:Read\s+by|Format|Bitrate|Category|Language|Abridged|Unabridged)\s*:|\s+(?:Unabridged|Abridged)\b|$)"""
    )
    private val FORMAT_REGEX = Regex("""(?i)Format\s*:\s*([A-Za-z0-9/]+(?:\s*,\s*[A-Za-z0-9/]+)?)""")
    private val BITRATE_REGEX = Regex("""(?i)Bitrate\s*:\s*([0-9]+\s*(?:kbps|mbps))""")
    private val ABB_HEADER_END_REGEX = Regex(
        """(?i)^(?:Shared\s+by\s*:.*?)?(?:Unabridged|Abridged)\s+"""
    )
    private val ABB_HEADER_ALT_END_REGEX = Regex(
        """(?i)^(?:Shared\s+by\s*:.*?)?(?:Bitrate\s*:\s*[0-9]+\s*(?:kbps|mbps)|Format\s*:\s*[A-Za-z0-9/]+)\s+"""
    )
    private val RFC822_FORMATS = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss z",
        "dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm Z"
    )

    fun parse(feedUrl: String, xml: String): ParsedRssFeed {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(
            InputSource(StringReader(xml.trimStart('\uFEFF', ' ', '\n', '\r', '\t')))
        )
        val root = doc.documentElement ?: return ParsedRssFeed(title = feedUrl, items = emptyList())

        return when (root.localName?.lowercase(Locale.ROOT) ?: root.tagName.lowercase(Locale.ROOT)) {
            "feed" -> parseAtom(feedUrl, root)
            else -> parseRss(feedUrl, root)
        }
    }

    private fun parseRss(feedUrl: String, root: Element): ParsedRssFeed {
        val channel = firstChildByName(root, "channel") ?: root
        val baseUrl = baseOrigin(childText(channel, "link") ?: feedUrl)
        val feedTitle = childText(channel, "title")?.takeIf { it.isNotBlank() } ?: feedUrl
        val feedCover = extractFeedCover(channel, baseUrl)
        val feedAuthor = childText(channel, "author")?.let(::cleanText)?.takeIf { it.isNotBlank() }

        val items = childrenByName(channel, "item").mapIndexed { idx, item ->
            val title = childText(item, "title")?.let(::cleanText).orEmpty().ifBlank { "Untitled Item" }
            val guid = childText(item, "guid")?.trim()
            val link = childText(item, "link")?.trim()?.takeIf { it.isNotBlank() }
            val rawContentEncoded = childText(item, "encoded")
            val rawDesc = childText(item, "description")
            val combinedRaw = listOfNotNull(rawContentEncoded, rawDesc).joinToString("\n")
            val rawSummary = combinedRaw.ifBlank { childText(item, "summary").orEmpty() }
            val plainSummary = rawSummary.takeIf { it.isNotBlank() }?.let(::cleanText)

            val enclosure = firstChildByName(item, "enclosure")
            val encUrl = enclosure?.getAttribute("url")?.trim()?.takeIf { it.isNotBlank() }
            val encType = enclosure?.getAttribute("type")?.trim()?.lowercase(Locale.ROOT).orEmpty()

            val magnet = sequenceOf(
                link?.takeIf { it.startsWith("magnet:", ignoreCase = true) },
                encUrl?.takeIf { it.startsWith("magnet:", ignoreCase = true) },
                childText(item, "magnetURI")?.trim()?.takeIf { it.startsWith("magnet:", ignoreCase = true) },
                MAGNET_REGEX.find(combinedRaw)?.value
            ).firstOrNull { !it.isNullOrBlank() }?.let(::unescapeAmp)

            val audioUrl = encUrl?.takeIf {
                encType.startsWith("audio/") || isAudioUrl(it)
            }
            val torrentLink = encUrl?.takeIf {
                encType.contains("bittorrent") || it.lowercase(Locale.ROOT).endsWith(".torrent")
            }
            val coverUrl = extractCoverUrl(
                element = item,
                rawHtml = combinedRaw,
                baseUrl = link?.let(::baseOrigin) ?: baseUrl,
                enclosureUrl = encUrl,
                enclosureType = encType
            ) ?: feedCover

            val author = plainSummary?.let { WRITTEN_BY_REGEX.find(it)?.groupValues?.getOrNull(1)?.trim() }
                ?.takeIf { it.isNotBlank() }
                ?: childText(item, "author")?.let(::cleanText)?.takeIf { it.isNotBlank() }
                ?: feedAuthor
                ?: title.substringAfterLast(" - ", "").trim().takeIf { it.isNotBlank() && title.contains(" - ") }
            val formatTag = plainSummary?.let { FORMAT_REGEX.find(it)?.groupValues?.getOrNull(1)?.trim()?.uppercase(Locale.ROOT) }
            val bitrateTag = plainSummary?.let { BITRATE_REGEX.find(it)?.groupValues?.getOrNull(1)?.trim() }
            val summary = plainSummary?.let(::stripAbbMetadataHeader)?.takeIf { it.isNotBlank() }
            val durationMs = parseDurationMs(childText(item, "duration"))

            val dateStr = childText(item, "pubDate") ?: childText(item, "date")
            val publishedAt = parseDate(dateStr) ?: System.currentTimeMillis()
            val stableId = "$feedUrl|${guid ?: link ?: magnet ?: "$title:$idx"}"

            ParsedRssItem(
                id = stableId,
                title = title,
                link = link ?: torrentLink,
                magnetUri = magnet,
                audioUrl = audioUrl,
                summary = summary,
                publishedAt = publishedAt,
                coverUrl = coverUrl,
                author = author,
                formatTag = formatTag,
                bitrateTag = bitrateTag,
                durationMs = durationMs
            )
        }
        val audioCount = items.count { !it.audioUrl.isNullOrBlank() && it.magnetUri.isNullOrBlank() }
        val isPodcast = audioCount > 0 && audioCount >= (items.size + 1) / 2
        return ParsedRssFeed(
            title = feedTitle,
            items = items,
            isPodcast = isPodcast,
            coverUrl = feedCover,
            author = feedAuthor
        )
    }

    private fun parseAtom(feedUrl: String, root: Element): ParsedRssFeed {
        val baseUrl = baseOrigin(feedUrl)
        val feedTitle = childText(root, "title")?.let(::cleanText)?.takeIf { it.isNotBlank() } ?: feedUrl
        val items = childrenByName(root, "entry").mapIndexed { idx, entry ->
            val title = childText(entry, "title")?.let(::cleanText).orEmpty().ifBlank { "Untitled Entry" }
            val entryId = childText(entry, "id")?.trim()
            val links = childrenByName(entry, "link")
            val altLink = links.firstOrNull {
                it.getAttribute("rel").isBlank() || it.getAttribute("rel") == "alternate"
            }?.getAttribute("href")?.trim()?.takeIf { it.isNotBlank() }
            val encLink = links.firstOrNull { it.getAttribute("rel") == "enclosure" }
            val encUrl = encLink?.getAttribute("href")?.trim()?.takeIf { it.isNotBlank() }
            val encType = encLink?.getAttribute("type")?.trim()?.lowercase(Locale.ROOT).orEmpty()

            val rawContent = listOfNotNull(childText(entry, "content"), childText(entry, "summary"))
                .joinToString("\n")
            val plainSummary = rawContent.takeIf { it.isNotBlank() }?.let(::cleanText)

            val magnet = sequenceOf(
                altLink?.takeIf { it.startsWith("magnet:", ignoreCase = true) },
                encUrl?.takeIf { it.startsWith("magnet:", ignoreCase = true) },
                links.mapNotNull { it.getAttribute("href").takeIf { h -> h.startsWith("magnet:", ignoreCase = true) } }.firstOrNull(),
                MAGNET_REGEX.find(rawContent)?.value
            ).firstOrNull { !it.isNullOrBlank() }?.let(::unescapeAmp)

            val audioUrl = encUrl?.takeIf { encType.startsWith("audio/") || isAudioUrl(it) }
            val coverUrl = extractCoverUrl(
                element = entry,
                rawHtml = rawContent,
                baseUrl = altLink?.let(::baseOrigin) ?: baseUrl,
                enclosureUrl = encUrl,
                enclosureType = encType
            )
            val author = firstChildByName(entry, "author")?.let { childText(it, "name") }
                ?.takeIf { it.isNotBlank() }
                ?: plainSummary?.let { WRITTEN_BY_REGEX.find(it)?.groupValues?.getOrNull(1)?.trim() }
            val formatTag = plainSummary?.let { FORMAT_REGEX.find(it)?.groupValues?.getOrNull(1)?.trim()?.uppercase(Locale.ROOT) }
            val bitrateTag = plainSummary?.let { BITRATE_REGEX.find(it)?.groupValues?.getOrNull(1)?.trim() }
            val summary = plainSummary?.let(::stripAbbMetadataHeader)?.takeIf { it.isNotBlank() }

            val dateStr = childText(entry, "published") ?: childText(entry, "updated")
            val publishedAt = parseDate(dateStr) ?: System.currentTimeMillis()
            val stableId = "$feedUrl|${entryId ?: altLink ?: magnet ?: "$title:$idx"}"

            ParsedRssItem(
                id = stableId,
                title = title,
                link = altLink,
                magnetUri = magnet,
                audioUrl = audioUrl,
                summary = summary,
                publishedAt = publishedAt,
                coverUrl = coverUrl,
                author = author,
                formatTag = formatTag,
                bitrateTag = bitrateTag
            )
        }
        return ParsedRssFeed(title = feedTitle, items = items)
    }

    private fun extractCoverUrl(
        element: Element,
        rawHtml: String,
        baseUrl: String,
        enclosureUrl: String?,
        enclosureType: String
    ): String? {
        // 1. <media:content url="..." medium="image"|type="image/*" />
        for (node in childrenByName(element, "content")) {
            val url = node.getAttribute("url").trim()
            if (url.isBlank()) continue
            val medium = node.getAttribute("medium").lowercase(Locale.ROOT)
            val type = node.getAttribute("type").lowercase(Locale.ROOT)
            if (medium == "image" || type.startsWith("image/") || isImageUrl(url)) {
                return normalizeImageUrl(baseUrl, url)
            }
        }
        // 2. <media:thumbnail url="..." />
        for (node in childrenByName(element, "thumbnail")) {
            val url = node.getAttribute("url").trim()
            if (url.isNotBlank()) return normalizeImageUrl(baseUrl, url)
        }
        // 3. <itunes:image href="..." />
        for (node in childrenByName(element, "image")) {
            val href = node.getAttribute("href").trim()
            if (href.isNotBlank()) return normalizeImageUrl(baseUrl, href)
        }
        // 4. <enclosure type="image/*" url="..." />
        if (!enclosureUrl.isNullOrBlank() && (enclosureType.startsWith("image/") || isImageUrl(enclosureUrl))) {
            return normalizeImageUrl(baseUrl, enclosureUrl)
        }
        // 5. First non-tracking <img src="..."> inside description / content:encoded
        if (rawHtml.contains("<img", ignoreCase = true)) {
            val doc = Jsoup.parseBodyFragment(rawHtml, baseUrl)
            for (img in doc.select("img")) {
                val src = img.attr("src").ifBlank { img.attr("data-src") }.trim()
                if (src.isBlank() || src.startsWith("data:", ignoreCase = true)) continue
                val width = img.attr("width").toIntOrNull()
                val height = img.attr("height").toIntOrNull()
                if ((width != null && width <= 4) || (height != null && height <= 4)) continue
                return normalizeImageUrl(baseUrl, src)
            }
        }
        return null
    }

    private fun extractFeedCover(channel: Element, baseUrl: String): String? {
        for (node in childrenByName(channel, "image")) {
            val href = node.getAttribute("href").trim()
            if (href.isNotBlank()) return normalizeImageUrl(baseUrl, href)
            val urlText = childText(node, "url")?.trim()
            if (!urlText.isNullOrBlank()) return normalizeImageUrl(baseUrl, urlText)
        }
        return null
    }

    internal fun parseDurationMs(raw: String?): Long {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return 0L
        val parts = text.split(':').mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            1 -> (parts[0] * 1_000L).coerceAtLeast(0L)
            2 -> ((parts[0] * 60L + parts[1]) * 1_000L).coerceAtLeast(0L)
            3 -> ((parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1_000L).coerceAtLeast(0L)
            else -> 0L
        }
    }

    private fun stripAbbMetadataHeader(plain: String): String {
        val trimmed = plain.trim()
        val hasAbbHeader = trimmed.contains("Shared by:", ignoreCase = true) ||
            trimmed.contains("Written by:", ignoreCase = true) ||
            (trimmed.contains("Format:", ignoreCase = true) && trimmed.contains("Read by:", ignoreCase = true))
        if (!hasAbbHeader) return trimmed
        val afterAbridged = ABB_HEADER_END_REGEX.replaceFirst(trimmed, "").trim()
        if (afterAbridged != trimmed && afterAbridged.isNotBlank()) return afterAbridged
        val afterFormat = ABB_HEADER_ALT_END_REGEX.replaceFirst(trimmed, "").trim()
        return afterFormat.ifBlank { trimmed }
    }

    private fun normalizeImageUrl(baseUrl: String, raw: String): String {
        val trimmed = raw.trim().replace("&amp;", "&")
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "${baseUrl.trimEnd('/')}$trimmed"
            else -> "${baseUrl.trimEnd('/')}/$trimmed"
        }
    }

    private fun baseOrigin(url: String): String = runCatching {
        val uri = URI(url)
        if (!uri.scheme.isNullOrBlank() && !uri.authority.isNullOrBlank()) {
            "${uri.scheme}://${uri.authority}"
        } else {
            url.trimEnd('/')
        }
    }.getOrDefault(url.trimEnd('/'))

    private fun isImageUrl(url: String): Boolean {
        val path = url.substringBefore('?').lowercase(Locale.ROOT)
        return path.endsWith(".jpg") || path.endsWith(".jpeg") ||
            path.endsWith(".png") || path.endsWith(".webp") || path.endsWith(".gif")
    }

    internal fun parseDate(raw: String?): Long? {
        val text = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        runCatching { return OffsetDateTime.parse(text).toInstant().toEpochMilli() }
        runCatching { return Instant.parse(text).toEpochMilli() }
        for (pattern in RFC822_FORMATS) {
            runCatching {
                val fmt = SimpleDateFormat(pattern, Locale.US)
                val parsed = fmt.parse(text)
                if (parsed != null) return parsed.time
            }
        }
        return null
    }

    private fun firstChildByName(parent: Element, name: String): Element? =
        childrenByName(parent, name).firstOrNull()

    private fun childrenByName(parent: Element, name: String): List<Element> {
        val out = mutableListOf<Element>()
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType == Node.ELEMENT_NODE && node is Element) {
                val local = node.localName ?: node.tagName.substringAfter(':')
                if (local.equals(name, ignoreCase = true)) {
                    out += node
                }
            }
        }
        return out
    }

    private fun childText(parent: Element, name: String): String? =
        firstChildByName(parent, name)?.textContent?.trim()

    private fun cleanText(raw: String): String =
        Jsoup.parse(raw).text().replace(Regex("\\s+"), " ").trim()

    private fun unescapeAmp(raw: String): String =
        raw.replace("&amp;", "&").trim()

    private fun isAudioUrl(url: String): Boolean {
        val path = url.substringBefore('?').lowercase(Locale.ROOT)
        return path.endsWith(".mp3") || path.endsWith(".m4b") || path.endsWith(".m4a") ||
            path.endsWith(".aac") || path.endsWith(".ogg") || path.endsWith(".opus")
    }
}
