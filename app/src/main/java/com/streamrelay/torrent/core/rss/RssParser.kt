package com.streamrelay.torrent.core.rss

import java.io.StringReader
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
    val publishedAt: Long
)

data class ParsedRssFeed(
    val title: String,
    val items: List<ParsedRssItem>
)

/**
 * Dependency-free RSS 2.0 and Atom parser using JDK [DocumentBuilderFactory] (works on both
 * Android and plain JVM unit tests without Robolectric). Extracts inline `magnet:` URIs and
 * `<enclosure>` audio or `.torrent` links.
 */
object RssParser {

    private val MAGNET_REGEX = Regex("""magnet:\?[^\s"'<>]+""", RegexOption.IGNORE_CASE)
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
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml.trimStart('\uFEFF', ' ', '\n', '\r', '\t'))))
        val root = doc.documentElement ?: return ParsedRssFeed(title = feedUrl, items = emptyList())

        return when (root.localName?.lowercase(Locale.ROOT) ?: root.tagName.lowercase(Locale.ROOT)) {
            "feed" -> parseAtom(feedUrl, root)
            else -> parseRss(feedUrl, root)
        }
    }

    private fun parseRss(feedUrl: String, root: Element): ParsedRssFeed {
        val channel = firstChildByName(root, "channel") ?: root
        val feedTitle = childText(channel, "title")?.takeIf { it.isNotBlank() } ?: feedUrl
        val items = childrenByName(channel, "item").mapIndexed { idx, item ->
            val title = childText(item, "title")?.let(::cleanText).orEmpty().ifBlank { "Untitled Item" }
            val guid = childText(item, "guid")?.trim()
            val link = childText(item, "link")?.trim()?.takeIf { it.isNotBlank() }
            val rawDesc = childText(item, "description")
                ?: childText(item, "encoded")
                ?: childText(item, "summary")
            val summary = rawDesc?.let(::cleanText)?.takeIf { it.isNotBlank() }

            val enclosure = firstChildByName(item, "enclosure")
            val encUrl = enclosure?.getAttribute("url")?.trim()?.takeIf { it.isNotBlank() }
            val encType = enclosure?.getAttribute("type")?.trim()?.lowercase(Locale.ROOT).orEmpty()

            val magnet = sequenceOf(
                link?.takeIf { it.startsWith("magnet:", ignoreCase = true) },
                encUrl?.takeIf { it.startsWith("magnet:", ignoreCase = true) },
                childText(item, "magnetURI")?.trim()?.takeIf { it.startsWith("magnet:", ignoreCase = true) },
                rawDesc?.let { MAGNET_REGEX.find(it)?.value }
            ).firstOrNull { !it.isNullOrBlank() }?.let(::unescapeAmp)

            val audioUrl = encUrl?.takeIf {
                encType.startsWith("audio/") || isAudioUrl(it)
            }
            val torrentLink = encUrl?.takeIf {
                encType.contains("bittorrent") || it.lowercase(Locale.ROOT).endsWith(".torrent")
            }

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
                publishedAt = publishedAt
            )
        }
        return ParsedRssFeed(title = feedTitle, items = items)
    }

    private fun parseAtom(feedUrl: String, root: Element): ParsedRssFeed {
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

            val rawContent = childText(entry, "content") ?: childText(entry, "summary")
            val summary = rawContent?.let(::cleanText)?.takeIf { it.isNotBlank() }

            val magnet = sequenceOf(
                altLink?.takeIf { it.startsWith("magnet:", ignoreCase = true) },
                encUrl?.takeIf { it.startsWith("magnet:", ignoreCase = true) },
                links.mapNotNull { it.getAttribute("href").takeIf { h -> h.startsWith("magnet:", ignoreCase = true) } }.firstOrNull(),
                rawContent?.let { MAGNET_REGEX.find(it)?.value }
            ).firstOrNull { !it.isNullOrBlank() }?.let(::unescapeAmp)

            val audioUrl = encUrl?.takeIf { encType.startsWith("audio/") || isAudioUrl(it) }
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
                publishedAt = publishedAt
            )
        }
        return ParsedRssFeed(title = feedTitle, items = items)
    }

    internal fun parseDate(raw: String?): Long? {
        val text = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        // ISO 8601 first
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
