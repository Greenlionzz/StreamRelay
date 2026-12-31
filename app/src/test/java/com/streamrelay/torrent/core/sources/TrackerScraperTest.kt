package com.streamrelay.torrent.core.sources

import java.nio.charset.StandardCharsets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackerScraperTest {

    @Test
    fun `parses hex and base32 magnets with tracker URLs`() {
        val hexMagnet = "magnet:?xt=urn:btih:0123456789ABCDEF0123456789abcdef01234567&dn=Dune&tr=udp%3A%2F%2Ftracker.example.org%3A1337%2Fannounce"
        val parsedHex = TrackerScraper.parseMagnet(hexMagnet)
        assertNotNull(parsedHex)
        assertEquals("0123456789abcdef0123456789abcdef01234567", parsedHex!!.infoHashHex)
        assertEquals(20, parsedHex.infoHashBytes.size)
        assertEquals(listOf("udp://tracker.example.org:1337/announce"), parsedHex.trackers)

        // Base32 for 20 bytes of 0x00 is 32 'A's
        val b32Magnet = "magnet:?xt=urn:btih:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        val parsedB32 = TrackerScraper.parseMagnet(b32Magnet)
        assertNotNull(parsedB32)
        assertEquals("0".repeat(40), parsedB32!!.infoHashHex)
        assertEquals(20, parsedB32.infoHashBytes.size)

        assertNull(TrackerScraper.parseMagnet("https://example.com/not-a-magnet"))
    }

    @Test
    fun `rewrites HTTP announce URLs to BEP 48 scrape URLs with percent-encoded hash`() {
        val hash = ByteArray(20) { it.toByte() }
        val scrapeUrl = TrackerScraper.toHttpScrapeUrl("https://tracker.example.org:443/announce?passkey=abc", hash)
        assertNotNull(scrapeUrl)
        assertTrue(scrapeUrl!!.startsWith("https://tracker.example.org:443/scrape?passkey=abc&info_hash="))
        assertTrue(scrapeUrl.contains("%00%01%02"))
        assertNull(TrackerScraper.toHttpScrapeUrl("udp://tracker.opentrackr.org:1337/announce", hash))
        assertNull(TrackerScraper.toHttpScrapeUrl("https://tracker.example.org/status", hash))
    }

    @Test
    fun `decodes bencoded HTTP scrape dictionary with binary 20-byte infohash key`() {
        val hash = ByteArray(20) { (0xA0 + it).toByte() }
        val payload = buildList {
            addAll("d5:filesd20:".toByteArray(StandardCharsets.US_ASCII).toList())
            addAll(hash.toList())
            addAll("d8:completei17e10:downloadedi245e10:incompletei4eeee".toByteArray(StandardCharsets.US_ASCII).toList())
        }.toByteArray()

        val parsed = TrackerScraper.parseHttpScrapeResponse(payload, hash)
        assertEquals(Triple(17, 245, 4), parsed)
    }

    @Test
    fun `aggregates parallel UDP and HTTP tracker responses and handles failures`() = runBlocking {
        val scraper = TrackerScraper(
            udpExecutor = { url, _, _ ->
                when {
                    url.contains("opentrackr") -> TrackerStatus(url, "tracker.opentrackr.org", seeders = 14, leechers = 3, completed = 90, latencyMs = 85L)
                    url.contains("stealth") -> TrackerStatus(url, "open.stealth.si", latencyMs = 3500L, error = "Timed out")
                    else -> TrackerStatus(url, "other", seeders = 6, leechers = 1, completed = 40, latencyMs = 120L)
                }
            },
            httpExecutor = { url, _, _ ->
                TrackerStatus(url, "http.tracker", seeders = 21, leechers = 5, completed = 130, latencyMs = 200L)
            }
        )

        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&tr=https%3A%2F%2Fhttp.tracker%2Fannounce"
        val summary = scraper.scrape(magnet, sourceReportedSeeders = 12)
        assertEquals(21, summary.activeSeeders)
        assertEquals(5, summary.leechers)
        assertEquals(130, summary.completedDownloads)
        assertEquals(12, summary.sourceReportedSeeders)
        assertTrue(summary.trackers.first().ok)
        assertEquals(21, summary.trackers.first().seeders)
        assertTrue(summary.trackers.any { !it.ok && it.error == "Timed out" })
    }
}
