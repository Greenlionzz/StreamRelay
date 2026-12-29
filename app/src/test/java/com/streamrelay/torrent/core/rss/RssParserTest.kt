package com.streamrelay.torrent.core.rss

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RssParserTest {

    @Test
    fun `parses rss 2_0 items with inline magnets, enclosures, and html summary`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <title>Audiobook Picks</title>
                <item>
                  <title>Dune (Unabridged)</title>
                  <guid>item-1</guid>
                  <link>https://example.com/dune</link>
                  <description><![CDATA[<p>Classic sci-fi. magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&amp;dn=Dune</p>]]></description>
                  <pubDate>Mon, 20 Dec 2026 10:00:00 +0000</pubDate>
                </item>
                <item>
                  <title>Public Domain Essay</title>
                  <guid>item-2</guid>
                  <enclosure url="https://example.com/essay.mp3" type="audio/mpeg" length="12345" />
                  <description><![CDATA[<b>Free</b> audio recording.]]></description>
                  <pubDate>Tue, 21 Dec 2026 12:00:00 +0000</pubDate>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val feed = RssParser.parse("https://example.com/rss.xml", xml)
        assertEquals("Audiobook Picks", feed.title)
        assertEquals(2, feed.items.size)

        val dune = feed.items[0]
        assertEquals("Dune (Unabridged)", dune.title)
        assertNotNull(dune.magnetUri)
        assertTrue(dune.magnetUri!!.contains("0123456789abcdef"))
        assertTrue(dune.summary!!.contains("Classic sci-fi."))

        val essay = feed.items[1]
        assertEquals("https://example.com/essay.mp3", essay.audioUrl)
        assertEquals("Free audio recording.", essay.summary)
    }

    @Test
    fun `parses atom entries with magnet link and iso 8601 date`() {
        val atom = """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Atom Books</title>
              <entry>
                <id>tag:example.com,2026:1</id>
                <title>Foundation</title>
                <link rel="enclosure" href="magnet:?xt=urn:btih:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb&amp;dn=Foundation" />
                <updated>2026-12-22T08:30:00Z</updated>
                <summary><![CDATA[<em>Asimov</em> classic.]]></summary>
              </entry>
            </feed>
        """.trimIndent()

        val feed = RssParser.parse("https://example.com/atom.xml", atom)
        assertEquals("Atom Books", feed.title)
        assertEquals(1, feed.items.size)
        assertEquals("Foundation", feed.items[0].title)
        assertEquals(
            "magnet:?xt=urn:btih:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb&dn=Foundation",
            feed.items[0].magnetUri
        )
        assertEquals("Asimov classic.", feed.items[0].summary)
        assertTrue(feed.items[0].publishedAt > 0L)
    }

    @Test
    fun `extracts abb poster from media_content and cleans metadata header into pills`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"
                 xmlns:media="http://search.yahoo.com/mrss/"
                 xmlns:content="http://purl.org/rss/1.0/modules/content/">
              <channel>
                <title>AudioBook Bay (ABB)</title>
                <link>https://audiobookbay.lu</link>
                <item>
                  <title>Fair Princess - Macronomicon</title>
                  <link>https://audiobookbay.lu/abss/fair-princess-macronomicon/</link>
                  <media:content url="/covers/fair-princess.jpg" medium="image" />
                  <description><![CDATA[Shared by:Pinkmann11 Written by: Macronomicon Read by: Jesse Vilinsky Format: M4B Bitrate: 128 Kbps Unabridged Squirrel is a hard-hitting orphan raised in a traveling circus.]]></description>
                  <pubDate>Sun, 27 Dec 2026 10:00:00 +0000</pubDate>
                </item>
                <item>
                  <title>Fallback Poster Book</title>
                  <link>https://audiobookbay.lu/abss/fallback-book/</link>
                  <content:encoded><![CDATA[<p><img src="https://cdn.example.com/poster.webp" width="300" height="300" /></p><p>Story summary here.</p>]]></content:encoded>
                  <pubDate>Sun, 27 Dec 2026 11:00:00 +0000</pubDate>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val feed = RssParser.parse("https://audiobookbay.lu/?feed=rss2&s=", xml)
        assertEquals(2, feed.items.size)

        val first = feed.items[0]
        assertEquals("https://audiobookbay.lu/covers/fair-princess.jpg", first.coverUrl)
        assertEquals("Macronomicon", first.author)
        assertEquals("M4B", first.formatTag)
        assertEquals("128 Kbps", first.bitrateTag)
        assertTrue(first.summary!!.startsWith("Squirrel is a hard-hitting orphan"))

        val second = feed.items[1]
        assertEquals("https://cdn.example.com/poster.webp", second.coverUrl)
        assertEquals("Story summary here.", second.summary)
    }

    @Test
    fun `builds wordpress and abb pagination urls for page 2`() {
        val abbUrls = RssRepository.buildPageUrls("https://audiobookbay.lu/?feed=rss2&s=", 2)
        assertEquals(
            listOf(
                "https://audiobookbay.lu/page/2/?feed=rss2&s=",
                "https://audiobookbay.lu/?feed=rss2&s=&paged=2"
            ),
            abbUrls
        )

        val pagedUrls = RssRepository.buildPageUrls("http://audiobookbay.is/?feed=rss2&s=dune&paged=1", 3)
        assertTrue(pagedUrls.contains("http://audiobookbay.is/page/3/?feed=rss2&s=dune&paged=1"))
        assertTrue(pagedUrls.contains("http://audiobookbay.is/?feed=rss2&s=dune&paged=3"))

        val simpleFeed = RssRepository.buildPageUrls("https://example.com/feed/", 2)
        assertEquals(
            listOf(
                "https://example.com/feed/?paged=2",
                "https://example.com/feed/page/2/"
            ),
            simpleFeed
        )
        assertTrue(RssRepository.buildPageUrls("https://audiobookbay.lu/?feed=rss2&s=", 1).isEmpty())
    }

    @Test
    fun `detects podcast feed and parses itunes duration and cover`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
              <channel>
                <title>Tech Stories Podcast</title>
                <itunes:author>Jane Doe</itunes:author>
                <itunes:image href="https://cdn.example.com/pod-cover.jpg" />
                <item>
                  <title>Episode 1: Audio Engines</title>
                  <guid>ep-1</guid>
                  <enclosure url="https://cdn.example.com/ep1.mp3" type="audio/mpeg" length="99999" />
                  <itunes:duration>1:05:30</itunes:duration>
                  <pubDate>Tue, 29 Dec 2026 10:00:00 +0000</pubDate>
                </item>
                <item>
                  <title>Episode 2: Short Note</title>
                  <guid>ep-2</guid>
                  <enclosure url="https://cdn.example.com/ep2.mp3" type="audio/mpeg" length="5555" />
                  <itunes:duration>95</itunes:duration>
                  <pubDate>Tue, 29 Dec 2026 11:00:00 +0000</pubDate>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val feed = RssParser.parse("https://example.com/podcast.xml", xml)
        assertTrue(feed.isPodcast)
        assertEquals("https://cdn.example.com/pod-cover.jpg", feed.coverUrl)
        assertEquals("Jane Doe", feed.author)
        assertEquals(2, feed.items.size)
        assertEquals(3_930_000L, feed.items[0].durationMs)
        assertEquals(95_000L, feed.items[1].durationMs)
        assertEquals("https://cdn.example.com/ep1.mp3", feed.items[0].audioUrl)
    }
}
