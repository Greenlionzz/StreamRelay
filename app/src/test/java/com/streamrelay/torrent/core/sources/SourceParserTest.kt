package com.streamrelay.torrent.core.sources

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceParserTest {

    @Test
    fun `audiobookbay parses search cards and builds magnet from detail page`() = runBlocking {
        val searchHtml = """
            <html><body>
              <div class="post">
                <div class="postTitle">
                  <h2><a href="/abss/dune-frank-herbert/" rel="bookmark">Dune - Frank Herbert</a></h2>
                </div>
                <div class="postInfo">Category: Sci-Fi</div>
                <div class="postContent">
                  <img src="/covers/dune.jpg" />
                  <p>Format: M4B · File Size: 650.5 MBs</p>
                </div>
              </div>
              <div class="post">
                <div class="postTitle">
                  <h2><a href="/abss/project-hail-mary/" rel="bookmark">Project Hail Mary</a></h2>
                </div>
                <div class="postContent">
                  <p>Format: MP3 File Size: 420 MB</p>
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val detailHtml = """
            <html><body>
              <table>
                <tr><td>Info Hash:</td><td>0123456789ABCDEF0123456789abcdef01234567</td></tr>
                <tr><td>Tracker:</td><td>udp://tracker.opentrackr.org:1337/announce</td></tr>
                <tr><td>Tracker:</td><td>udp://open.stealth.si:80/announce</td></tr>
              </table>
            </body></html>
        """.trimIndent()

        val source = AudiobookBaySource { url ->
            url to if (url.contains("?s=")) searchHtml else detailHtml
        }
        val results = source.search("https://audiobookbay.lu", "Dune")
        assertEquals(2, results.size)
        assertEquals("Dune - Frank Herbert", results[0].title)
        assertEquals("https://audiobookbay.lu/abss/dune-frank-herbert/", results[0].detailUrl)
        assertEquals("https://audiobookbay.lu/covers/dune.jpg", results[0].coverUrl)
        assertEquals("420 MB", results[1].sizeText)

        val magnet = source.resolveMagnet(results[0])
        assertTrue(magnet.startsWith("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"))
        assertTrue(magnet.contains("dn=Dune"))
        assertTrue(magnet.contains("tracker.opentrackr.org"))
        assertTrue(magnet.contains("open.stealth.si"))
    }

    @Test
    fun `extto parses search results with inline magnet links and filters ebooks`() = runBlocking {
        val html = """
            <html><body>
              <table>
                <tr>
                  <td><a href="/post-detail/dune-epub-999/" class="torrent-title-link"><b>Dune Complete EPUB</b></a></td>
                  <td>12 MB</td>
                  <td class="seeders">100</td>
                </tr>
                <tr>
                  <td><a href="/post-detail/dune-audiobook-123/" class="torrent-title-link"><b>Dune Audiobook Unabridged M4B</b></a></td>
                  <td><a class="dwn-btn search-magnet-btn" rel="nofollow" href="magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa&dn=Dune">Magnet</a></td>
                  <td>680 MB</td>
                  <td class="seeders">42</td>
                </tr>
              </table>
            </body></html>
        """.trimIndent()

        val requested = mutableListOf<String>()
        val source = ExttoSource(
            htmlFetcher = { url, _ ->
                requested += url
                html
            },
            formPoster = { _, _, _ -> null }
        )
        val results = source.search("https://extto.org", "Dune")
        assertTrue(requested.first().contains("subcat=audio-books"))
        assertEquals(1, results.size)
        assertEquals("Dune Audiobook Unabridged M4B", results[0].title)
        assertEquals("https://extto.org/post-detail/dune-audiobook-123/", results[0].detailUrl)
        assertNotNull(results[0].magnetUri)
        assertTrue(results[0].magnetUri!!.startsWith("magnet:?xt=urn:btih:aaa"))
        assertTrue(results[0].magnetUri!!.contains("&tr="))
        assertEquals("680 MB", results[0].sizeText)
        assertEquals(42, results[0].seeders)
    }

    @Test
    fun `extto falls back across endpoints and resolves magnet via ajax`() = runBlocking {
        val requested = mutableListOf<String>()
        val emptyHtml = "<html><body><table></table></body></html>"
        val matchHtml = """
            <html><body>
              <table>
                <tr>
                  <td><a href="/post-detail/5535fe/dune-messiah-m4b/" class="torrent-title-link">Dune Messiah M4B</a></td>
                  <td>410 MB</td>
                  <td class="seeders">15</td>
                </tr>
              </table>
            </body></html>
        """.trimIndent()

        val source = ExttoSource(
            htmlFetcher = { url, _ ->
                requested += url
                when {
                    url.contains("subcat=audio-books") -> emptyHtml
                    url.contains("/browse/?q=") -> matchHtml
                    url.contains("/post-detail/") -> "<html><body>No inline magnet</body></html>"
                    else -> ""
                }
            },
            formPoster = { url, body, _ ->
                if (url.endsWith("/ajax/getTorrentMagnet.php") && body.contains("5535fe")) {
                    """{"magnet":"magnet:?xt=urn:btih:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb&dn=Dune+Messiah"}"""
                } else {
                    null
                }
            }
        )

        val results = source.search("https://extto.org", "Dune Messiah")
        assertEquals(2, requested.size)
        assertEquals(1, results.size)

        val magnet = source.resolveMagnet(results[0])
        assertTrue(magnet.startsWith("magnet:?xt=urn:btih:bbb"))
        assertTrue(magnet.contains("&tr="))
    }

    @Test
    fun `token overlap ranking favors closer matches`() {
        val query = SourceHttp.tokenize("Project Hail Mary Andy Weir")
        val exact = SourceHttp.scoreMatch(query, "Project Hail Mary - Andy Weir (M4B)")
        val partial = SourceHttp.scoreMatch(query, "The Martian - Andy Weir")
        assertTrue("Expected exact ($exact) > partial ($partial)", exact > partial)
    }

    @Test
    fun `audiobookbay normalizes query with lowercase and tt=1`() = runBlocking {
        var requestedUrl = ""
        val source = AudiobookBaySource { url ->
            requestedUrl = url
            url to "<html><body></body></html>"
        }
        source.search("https://audiobookbay.lu", "Dune: Messiah (Unabridged)")
        assertEquals("https://audiobookbay.lu/?s=dune&tt=1", requestedUrl)
    }

    @Test(expected = IllegalStateException::class)
    fun `audiobookbay rejects redirect to homepage instead of returning random books`() = runBlocking {
        val source = AudiobookBaySource { _ ->
            "https://audiobookbay.lu/" to "<html><body><div class='post'><div class='postTitle'><h2><a href='/abss/random/'>Random</a></h2></div></div></body></html>"
        }
        source.search("https://audiobookbay.lu", "Dune")
        Unit
    }
}
