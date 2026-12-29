package com.streamrelay.torrent.core.discover

import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentTitleParserTest {

    @Test
    fun `extracts and url decodes magnet display name and hash`() {
        val magnet = "magnet:?xt=urn:btih:ABCDEF1234567890ABCDEF1234567890ABCDEF12&dn=Project+Hail+Mary%20-%20Andy%20Weir%20%5BM4B%5D&tr=udp%3A%2F%2Ftracker"
        assertEquals("Project Hail Mary - Andy Weir [M4B]", TorrentTitleParser.extractDisplayNameFromMagnet(magnet))
        assertEquals("abcdef1234567890abcdef1234567890abcdef12", TorrentTitleParser.extractInfoHashFromMagnet(magnet))
    }

    @Test
    fun `returns null when magnet has no dn parameter`() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"
        assertNull(TorrentTitleParser.extractDisplayNameFromMagnet(magnet))
        assertEquals("0123456789abcdef0123456789abcdef01234567", TorrentTitleParser.extractInfoHashFromMagnet(magnet))
    }

    @Test
    fun `extracts info name and prefers utf8 name from bencoded torrent bytes`() {
        val torrent = bencodeDict(
            "announce" to bencodeStr("udp://tracker.example:1337"),
            "info" to bencodeDict(
                "name" to bencodeStr("Dune_Ascii.m4b"),
                "name.utf-8" to bencodeStr("Dune — Frank Herbert.m4b"),
                "piece length" to "i16384e"
            )
        )
        assertEquals("Dune — Frank Herbert.m4b", TorrentTitleParser.extractNameFromTorrentBytes(torrent.toByteArray(StandardCharsets.UTF_8)))
    }

    @Test
    fun `handles malformed bencode safely without throwing`() {
        assertNull(TorrentTitleParser.extractNameFromTorrentBytes("d4:infod4:name999:oops".toByteArray(StandardCharsets.UTF_8)))
        assertNull(TorrentTitleParser.extractNameFromTorrentBytes(ByteArray(0)))
    }

    @Test
    fun `cleans noisy audiobook release strings into title and author`() {
        val parsed1 = TorrentTitleParser.parseBookQuery("Project.Hail.Mary.by.Andy.Weir.2021.Unabridged.M4B.128kbps.[ABB].m4b")
        assertEquals("Project Hail Mary", parsed1.title)
        assertEquals("Andy Weir", parsed1.author)

        val parsed2 = TorrentTitleParser.parseBookQuery("Andy Weir - The Martian (Unabridged) [64kbps]")
        assertEquals("Andy Weir", parsed2.title)
        assertEquals("The Martian", parsed2.author)
    }

    private fun bencodeStr(value: String): String {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        return "${bytes.size}:$value"
    }

    private fun bencodeDict(vararg entries: Pair<String, String>): String =
        entries.joinToString(separator = "", prefix = "d", postfix = "e") { (k, v) -> bencodeStr(k) + v }
}
