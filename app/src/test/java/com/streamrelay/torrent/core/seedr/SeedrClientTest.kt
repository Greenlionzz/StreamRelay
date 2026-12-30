package com.streamrelay.torrent.core.seedr

import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeedrClientTest {

    private val client = SeedrClient { throw AssertionError("Network should not be hit") }

    @Test
    fun `parses device code and token poll responses`() {
        val deviceJson = """
            {
              "device_code": "dev-123",
              "user_code": "ABCD1234",
              "verification_url": "https://www.seedr.cc/devices",
              "interval": 5,
              "expires_in": 1800
            }
        """.trimIndent()
        val dc = client.parseDeviceCode(deviceJson)
        assertEquals("dev-123", dc.deviceCode)
        assertEquals("ABCD1234", dc.userCode)
        assertEquals("https://www.seedr.cc/devices", dc.verificationUrl)
        assertEquals(5, dc.intervalSeconds)

        assertTrue(client.parseTokenPoll("""{"error":"authorization_pending"}""") is SeedrTokenPollResult.Pending)
        assertTrue(client.parseTokenPoll("""{"error":"slow_down"}""") is SeedrTokenPollResult.Pending)

        val auth = client.parseTokenPoll("""{"access_token":"tok-abc","refresh_token":"ref-xyz"}""")
        assertTrue(auth is SeedrTokenPollResult.Authorized)
        assertEquals("tok-abc", (auth as SeedrTokenPollResult.Authorized).accessToken)
        assertEquals("ref-xyz", auth.refreshToken)

        val denied = client.parseTokenPoll("""{"error":"access_denied"}""") as SeedrTokenPollResult.Error
        assertTrue(denied.isTerminal)

        val missing = client.parseTokenPoll("""{"error":"device doesn't exist"}""", httpCode = 401) as SeedrTokenPollResult.Error
        assertTrue(missing.isTerminal)
        assertTrue(missing.message.contains("401"))
    }

    @Test
    fun `encodes device code and handles unexpected poll payloads without hanging`() {
        val encoded = SeedrClient.buildDeviceAuthUrl("ab+c/d=e&f")
        assertTrue(encoded.contains("device_code=ab%2Bc%2Fd%3De%26f"))
        assertTrue(encoded.contains("client_id=seedr_xbmc"))

        val alias = client.parseTokenPoll("""{"token":"tok-alias"}""") as SeedrTokenPollResult.Authorized
        assertEquals("tok-alias", alias.accessToken)

        val nested = client.parseTokenPoll("""{"data":{"access_token":"tok-nested","refresh_token":"ref-n"}}""") as SeedrTokenPollResult.Authorized
        assertEquals("tok-nested", nested.accessToken)
        assertEquals("ref-n", nested.refreshToken)

        val emptyObj = client.parseTokenPoll("""{}""") as SeedrTokenPollResult.Error
        assertFalse(emptyObj.isTerminal)
        assertTrue(emptyObj.message.contains("Unexpected Seedr response"))

        val blankErr = client.parseTokenPoll("""{"error":""}""") as SeedrTokenPollResult.Error
        assertFalse(blankErr.isTerminal)

        val html = client.parseTokenPoll("<html>Cloudflare challenge</html>", httpCode = 403) as SeedrTokenPollResult.Error
        assertFalse(html.isTerminal)
        assertTrue(html.message.contains("403"))
    }

    @Test
    fun `falls back to POST on GET 405 and uses seedr_chrome for refresh`() = runBlocking {
        val seen = mutableListOf<Request>()
        val fallbackClient = SeedrClient { req ->
            seen += req
            when {
                req.url.encodedPath.endsWith("/api/device/authorize") && req.method == "GET" ->
                    405 to "Method Not Allowed"
                req.url.encodedPath.endsWith("/api/device/authorize") && req.method == "POST" ->
                    200 to """{"access_token":"tok-post","refresh_token":"ref-post"}"""
                req.url.encodedPath.endsWith("/oauth_test/token.php") && req.method == "POST" ->
                    200 to """{"access_token":"tok-refreshed"}"""
                else -> 500 to "{}"
            }
        }

        val polled = fallbackClient.pollDeviceToken("code+1") as SeedrTokenPollResult.Authorized
        assertEquals("tok-post", polled.accessToken)
        assertEquals(2, seen.size)
        assertEquals("GET", seen[0].method)
        assertEquals("POST", seen[1].method)

        fallbackClient.refreshAccessToken("ref-123")
        val refreshBody = Buffer().also { seen.last().body!!.writeTo(it) }.readUtf8()
        assertTrue(refreshBody.contains("client_id=seedr_chrome"))
        assertTrue(refreshBody.contains("grant_type=refresh_token"))
    }

    @Test
    fun `reports null or empty access_token as terminal and supports password login`() = runBlocking {
        val nullTok = client.parseTokenPoll("""{"access_token":null,"token_type":"bearer","expires_in":3600}""") as SeedrTokenPollResult.Error
        assertTrue(nullTok.isTerminal)
        assertTrue(nullTok.message.contains("null access_token"))

        val emptyTok = client.parseTokenPoll("""{"access_token":"","token_type":"bearer","expires_in":3600}""") as SeedrTokenPollResult.Error
        assertTrue(emptyTok.isTerminal)
        assertTrue(emptyTok.message.contains("empty access_token"))

        val objTok = client.parseTokenPoll("""{"access_token":{},"token_type":"bearer"}""") as SeedrTokenPollResult.Error
        assertTrue(objTok.isTerminal)
        assertTrue(objTok.message.contains("object access_token"))

        var capturedBody = ""
        val pwClient = SeedrClient { req ->
            capturedBody = Buffer().also { req.body!!.writeTo(it) }.readUtf8()
            200 to """{"access_token":"tok-pw","refresh_token":"ref-pw"}"""
        }
        val loginRes = pwClient.loginWithPassword(" user@example.com ", "s3cr3t!") as SeedrTokenPollResult.Authorized
        assertEquals("tok-pw", loginRes.accessToken)
        assertEquals("ref-pw", loginRes.refreshToken)
        assertTrue(capturedBody.contains("grant_type=password"))
        assertTrue(capturedBody.contains("client_id=seedr_chrome"))
        assertTrue(capturedBody.contains("type=login"))
        assertTrue(capturedBody.contains("username=user%40example.com"))
    }

    @Test
    fun `addMagnet sends root folder_id 0 and parses V2 add responses`() = runBlocking {
        var capturedBody = ""
        val addClient = SeedrClient { req ->
            capturedBody = Buffer().also { req.body!!.writeTo(it) }.readUtf8()
            200 to """{"result":"success","user_torrent_id":42,"title":"Project Hail Mary"}"""
        }
        val res = addClient.addMagnet("tok-1", "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567")
        assertNull(res.error)
        assertEquals(42L, res.torrentId)
        assertTrue(capturedBody.contains("folder_id=0"))
        assertFalse(capturedBody.contains("folder_id=-1"))

        val codeOk = client.parseAddResult("""{"code":200,"title":"Dune"}""")
        assertNull(codeOk.error)

        val reasonErr = client.parseAddResult("""{"result":false,"reason_phrase":"not_enough_space_added_to_wishlist"}""")
        assertEquals("not_enough_space_added_to_wishlist", reasonErr.error)
    }

    @Test
    fun `parses add torrent and folder contents responses`() {
        val addOk = client.parseAddResult("""{"result":true,"user_torrent_id":99,"title":"Dune","torrent_hash":"AABB"}""")
        assertNull(addOk.error)
        assertEquals(99L, addOk.torrentId)
        assertEquals("aabb", addOk.infoHash)

        val addErr = client.parseAddResult("""{"result":false,"error":"not_enough_space"}""")
        assertEquals("not_enough_space", addErr.error)

        val folderJson = """
            {
              "folder_id": 0,
              "name": "root",
              "space_max": 2147483648,
              "space_used": 500000000,
              "torrents": [{"id": 7, "name": "Dune", "size": 400000000, "progress": "45.5", "hash": "AABB"}],
              "folders": [{"id": 12, "name": "Completed Book", "size": 300000000}],
              "files": [{"folder_file_id": 55, "name": "sample.m4b", "size": 123456}]
            }
        """.trimIndent()
        val root = client.parseFolderContents(folderJson)
        assertEquals(SEEDR_FREE_LIMIT_BYTES, root.spaceMaxBytes)
        assertEquals(1, root.torrents.size)
        assertEquals(45.5, root.torrents.first().progressPercent, 0.01)
        assertEquals(12L, root.folders.first().id)
        assertEquals(55L, root.files.first().id)

        val arrayWarningsJson = """
            {
              "folder_id": "0",
              "name": "root",
              "space_max": "2147483648",
              "space_used": "123",
              "error": {},
              "torrents": [
                {"id": "8", "name": "Book A", "size": "500", "progress": 12.5, "hash": "CCDD", "warnings": []},
                {"id": 9, "name": "Book B", "size": 600, "progress": "99", "hash": "EEFF", "warnings": ["slow", "low seeders"]}
              ],
              "folders": [],
              "files": []
            }
        """.trimIndent()
        val parsed = client.parseFolderContents(arrayWarningsJson)
        assertEquals(2, parsed.torrents.size)
        assertEquals("", parsed.torrents[0].warnings)
        assertEquals("slow; low seeders", parsed.torrents[1].warnings)
        assertEquals(500L, parsed.torrents[0].sizeBytes)
        assertEquals(123L, parsed.spaceUsedBytes)
    }

    @Test
    fun `enforces 2 GB free tier cap and prefers audio files`() {
        val twoGb = SEEDR_FREE_LIMIT_BYTES
        assertNotNull(SeedrEngine.checkFreeLimit(twoGb + 1L, twoGb, 0L))
        assertNotNull(SeedrEngine.checkFreeLimit(900L * 1024 * 1024, twoGb, 1500L * 1024 * 1024))
        assertNull(SeedrEngine.checkFreeLimit(500L * 1024 * 1024, twoGb, 0L))

        val picked = SeedrEngine.pickAudioOrAll(
            listOf(
                SeedrFileItem(1, 10, "cover.jpg", "Book/cover.jpg", 5000),
                SeedrFileItem(2, 10, "02.mp3", "Book/02.mp3", 100000),
                SeedrFileItem(3, 10, "01.m4b", "Book/01.m4b", 100000),
                SeedrFileItem(4, 10, "info.nfo", "Book/info.nfo", 200)
            )
        )
        assertEquals(listOf("01.m4b", "02.mp3"), picked.map { it.name })
    }

    @Test
    fun `filters selected subfolders on Seedr with exact and stripped-root matching`() {
        val seedrFiles = listOf(
            SeedrFileItem(1, 10, "01.mp3", "Collection/Book 1/01.mp3", 1000),
            SeedrFileItem(2, 10, "02.mp3", "Collection/Book 2/Disc 1/02.mp3", 2000),
            SeedrFileItem(3, 10, "03.mp3", "Collection/Book 2/Disc 2/03.mp3", 3000),
            SeedrFileItem(4, 10, "cover.jpg", "Collection/Book 2/cover.jpg", 500)
        )

        // Exact normalized relative path match
        val exact = SeedrEngine.filterSelectedOrAudio(
            seedrFiles,
            setOf("Collection/Book 2/Disc 1/02.mp3")
        )
        assertEquals(listOf("02.mp3"), exact.map { it.name })

        // Stripped root folder name (common when Seedr flattens/renames the outer torrent folder)
        val stripped = seedrFiles.map { it.copy(relativePath = it.relativePath.removePrefix("Collection/")) }
        val matchedStripped = SeedrEngine.filterSelectedOrAudio(
            stripped,
            setOf("Collection/Book 2/Disc 2/03.mp3")
        )
        assertEquals(listOf("03.mp3"), matchedStripped.map { it.name })

        // Empty selection falls back to audio files only
        val fallbackAudio = SeedrEngine.filterSelectedOrAudio(seedrFiles, emptySet())
        assertEquals(listOf("01.mp3", "02.mp3", "03.mp3"), fallbackAudio.map { it.name })

        // Free limit message explicitly notes full-torrent check
        val rejection = SeedrEngine.checkFreeLimit(SEEDR_FREE_LIMIT_BYTES + 10L, SEEDR_FREE_LIMIT_BYTES, 0L)
        assertNotNull(rejection)
        assertTrue(rejection!!.contains("Full torrent"))
    }

    @Test
    fun `excludes active torrent self-reservation without hiding other items`() {
        val twoGb = SEEDR_FREE_LIMIT_BYTES
        val onePointEightGb = 1800L * 1024L * 1024L
        val halfGb = 500L * 1024L * 1024L

        // Empty account, 1.8 GB active torrent already reserved in space_used -> must pass!
        val selfOnlyRoot = SeedrFolderContents(
            folderId = 0L,
            name = "root",
            spaceMaxBytes = twoGb,
            spaceUsedBytes = onePointEightGb,
            torrents = listOf(SeedrTorrentItem(id = 7L, name = "Big Book", sizeBytes = onePointEightGb, progressPercent = 0.0, hash = "abc")),
            folders = emptyList(),
            files = emptyList()
        )
        val effSelfOnly = SeedrEngine.effectiveSpaceUsedExcludingSelf(
            root = selfOnlyRoot,
            selfTorrentId = 7L,
            selfSizeBytes = onePointEightGb
        )
        assertEquals(0L, effSelfOnly)
        assertNull(SeedrEngine.checkFreeLimit(onePointEightGb, selfOnlyRoot.spaceMaxBytes, effSelfOnly))

        // Over 2 GB torrent must still be rejected even when excluded from space_used
        val overLimit = twoGb + 100L * 1024L * 1024L
        val overRoot = selfOnlyRoot.copy(
            spaceUsedBytes = twoGb,
            torrents = listOf(SeedrTorrentItem(id = 7L, name = "Too Big", sizeBytes = overLimit, progressPercent = 0.0, hash = "abc"))
        )
        val effOver = SeedrEngine.effectiveSpaceUsedExcludingSelf(overRoot, selfTorrentId = 7L, selfSizeBytes = overLimit)
        assertNotNull(SeedrEngine.checkFreeLimit(overLimit, overRoot.spaceMaxBytes, effOver))

        // Existing 500 MB folder + 1.8 GB active torrent (even when Seedr caps space_used at 2 GB or counts partial 200 MB) -> must reject
        val partialUsed = halfGb + 200L * 1024L * 1024L
        val sharedRoot = SeedrFolderContents(
            folderId = 0L,
            name = "root",
            spaceMaxBytes = twoGb,
            spaceUsedBytes = partialUsed,
            torrents = listOf(SeedrTorrentItem(id = 7L, name = "Big Book", sizeBytes = onePointEightGb, progressPercent = 10.0, hash = "abc")),
            folders = listOf(SeedrFolderItem(id = 12L, name = "Old Book", sizeBytes = halfGb)),
            files = emptyList()
        )
        val effShared = SeedrEngine.effectiveSpaceUsedExcludingSelf(sharedRoot, selfTorrentId = 7L, selfSizeBytes = onePointEightGb)
        assertEquals(halfGb, effShared)
        assertNotNull(SeedrEngine.checkFreeLimit(onePointEightGb, sharedRoot.spaceMaxBytes, effShared))
    }

    @Test
    fun `deleteItems reports HTTP and JSON failures accurately`() = runBlocking {
        val okClient = SeedrClient { 200 to """{"result":true}""" }
        assertTrue(okClient.deleteItems("tok", listOf(SeedrDeleteEntry("torrent", 1L))))

        val falseClient = SeedrClient { 200 to """{"result":false}""" }
        assertFalse(falseClient.deleteItems("tok", listOf(SeedrDeleteEntry("torrent", 1L))))

        val httpFailClient = SeedrClient { 500 to "Server Error" }
        assertFalse(httpFailClient.deleteItems("tok", listOf(SeedrDeleteEntry("torrent", 1L))))
    }
}
