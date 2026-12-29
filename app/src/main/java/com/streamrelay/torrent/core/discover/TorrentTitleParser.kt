package com.streamrelay.torrent.core.discover

import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class ParsedBookQuery(
    val title: String,
    val author: String = "",
    val searchQuery: String = title
)

/**
 * Extracts human-readable book names and info hashes from magnet URIs and `.torrent` files
 * without requiring native libtorrent4j loading, then strips release noise for cover lookup.
 */
object TorrentTitleParser {

    private val MAGNET_DN_REGEX = Regex("""[?&]dn=([^&]+)""", RegexOption.IGNORE_CASE)
    private val MAGNET_BTIH_REGEX = Regex("""xt=urn:btih:([a-zA-Z0-9]{32,40})""", RegexOption.IGNORE_CASE)

    private val EXTENSION_REGEX = Regex(
        """(?i)\.(?:m4b|mp3|m4a|flac|ogg|opus|aac|wav|wma|zip|rar|7z|torrent)$"""
    )
    private val BRACKETED_REGEX = Regex("""[\[\(\{][^\]\)\}]*[\]\)\}]""")
    private val NOISE_TOKENS_REGEX = Regex(
        """(?i)\b(?:\d{2,4}\s*kbps|\d{2,3}\s*k|audiobook|audio\s*book|unabridged|abridged|retail|m4b|mp3|m4a|flac|ogg|opus|aac|cbr|vbr|kbps|complete|full|series|book\s*\d+|ch\s*\d+|part\s*\d+|disc\s*\d+|cd\s*\d+|abb|audiobookbay|read\s+by\s+[a-z0-9\s.'-]+|narrated\s+by\s+[a-z0-9\s.'-]+)\b"""
    )
    private val STANDALONE_YEAR_REGEX = Regex("""\b(?:19\d{2}|20\d{2})\b""")
    private val BY_SPLIT_REGEX = Regex("""(?i)\s+by\s+""")
    private val DASH_SPLIT_REGEX = Regex("""\s+[-–—]\s+""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    fun extractDisplayNameFromMagnet(magnetUri: String): String? {
        val raw = MAGNET_DN_REGEX.find(magnetUri.trim())?.groupValues?.getOrNull(1) ?: return null
        val decoded = decodePercentSafe(raw).trim()
        return decoded.takeIf { it.isNotBlank() }
    }

    fun extractInfoHashFromMagnet(magnetUri: String): String? =
        MAGNET_BTIH_REGEX.find(magnetUri.trim())?.groupValues?.getOrNull(1)?.lowercase()

    fun extractNameFromTorrentFile(file: File): String? {
        if (!file.isFile || !file.canRead()) return null
        // Cap read size at 5 MiB so malformed huge files can never OOM.
        if (file.length() > MAX_TORRENT_READ_BYTES) return null
        return runCatching { extractNameFromTorrentBytes(file.readBytes()) }.getOrNull()
    }

    fun extractNameFromTorrentBytes(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        return runCatching {
            val reader = BencodeReader(bytes)
            reader.findInfoName()
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun extractRawName(sourceUri: String, isTorrentFile: Boolean): String? {
        val trimmed = sourceUri.trim()
        if (trimmed.isEmpty()) return null
        return if (isTorrentFile) {
            val file = File(trimmed)
            extractNameFromTorrentFile(file)
                ?: file.nameWithoutExtension
                    .takeUnless { UUID_FILENAME_REGEX.matches(it) }
                    ?.takeIf { it.isNotBlank() }
        } else if (trimmed.startsWith("magnet:", ignoreCase = true)) {
            extractDisplayNameFromMagnet(trimmed)
        } else {
            null
        }
    }

    fun parseBookQuery(rawName: String): ParsedBookQuery {
        val stripped = rawName
            .trim()
            .replace(EXTENSION_REGEX, "")
            .replace(BRACKETED_REGEX, " ")
            .replace('_', ' ')
            .replace('.', ' ')
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

        if (stripped.isBlank()) return ParsedBookQuery(title = "")

        val withoutNoise = stripped
            .replace(NOISE_TOKENS_REGEX, " ")
            .replace(STANDALONE_YEAR_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .trim('-', '–', '—', ',', ':', ';')
            .trim()

        val candidate = withoutNoise.ifBlank { stripped }

        // Prefer "Title by Author"
        val byParts = candidate.split(BY_SPLIT_REGEX, limit = 2)
        if (byParts.size == 2) {
            val left = byParts[0].trim().trimEnd('-', '–', '—', ',')
            val right = byParts[1].trim().trimStart('-', '–', '—', ',')
            if (left.length >= 2 && right.length >= 2) {
                return ParsedBookQuery(
                    title = left,
                    author = right,
                    searchQuery = "$left $right".trim()
                )
            }
        }

        // Next check "Left - Right" (e.g. "Author - Title" or "Title - Author")
        val dashParts = candidate.split(DASH_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotBlank() }
        if (dashParts.size == 2 && dashParts[0].length >= 2 && dashParts[1].length >= 2) {
            val left = dashParts[0]
            val right = dashParts[1]
            // Heuristic: if left looks like a 2-3 word person name and right has more words, or just keep both in search.
            val leftWords = left.split(' ').size
            val rightWords = right.split(' ').size
            val (title, author) = if (leftWords in 2..3 && rightWords >= 3) {
                right to left
            } else {
                left to right
            }
            return ParsedBookQuery(
                title = title,
                author = author,
                searchQuery = "$title $author".trim()
            )
        }

        return ParsedBookQuery(
            title = candidate,
            author = "",
            searchQuery = candidate
        )
    }

    private fun decodePercentSafe(value: String): String =
        runCatching {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        }.getOrElse {
            value.replace('+', ' ').replace("%20", " ")
        }

    private const val MAX_TORRENT_READ_BYTES = 5 * 1024 * 1024
    private val UUID_FILENAME_REGEX = Regex(
        """^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"""
    )

    /** Minimal bounds-checked bencode reader that extracts `info["name.utf-8"]` or `info["name"]`. */
    private class BencodeReader(private val data: ByteArray) {
        private var pos = 0

        fun findInfoName(): String? {
            if (pos >= data.size || data[pos].toInt().toChar() != 'd') return null
            pos++ // skip 'd'
            while (pos < data.size && data[pos].toInt().toChar() != 'e') {
                val key = readByteString()?.toString(StandardCharsets.UTF_8) ?: return null
                if (key == "info") {
                    return readInfoDictName()
                }
                skipValue(depth = 0)
            }
            return null
        }

        private fun readInfoDictName(): String? {
            if (pos >= data.size || data[pos].toInt().toChar() != 'd') return null
            pos++ // skip 'd'
            var nameUtf8: String? = null
            var nameFallback: String? = null
            while (pos < data.size && data[pos].toInt().toChar() != 'e') {
                val key = readByteString()?.toString(StandardCharsets.UTF_8) ?: return null
                when (key) {
                    "name.utf-8" -> nameUtf8 = readByteString()?.toString(StandardCharsets.UTF_8)
                    "name" -> nameFallback = readByteString()?.toString(StandardCharsets.UTF_8)
                    else -> skipValue(depth = 0)
                }
                if (nameUtf8 != null && nameFallback != null) break
            }
            return nameUtf8?.takeIf { it.isNotBlank() } ?: nameFallback?.takeIf { it.isNotBlank() }
        }

        private fun readByteString(): ByteArray? {
            val start = pos
            while (pos < data.size && data[pos].toInt().toChar() != ':') {
                val c = data[pos].toInt().toChar()
                if (c !in '0'..'9') return null
                pos++
            }
            if (pos == start || pos >= data.size) return null
            val lenStr = String(data, start, pos - start, StandardCharsets.US_ASCII)
            val len = lenStr.toIntOrNull() ?: return null
            if (len < 0 || pos + 1 + len > data.size) return null
            pos++ // skip ':'
            val slice = data.copyOfRange(pos, pos + len)
            pos += len
            return slice
        }

        private fun skipValue(depth: Int) {
            if (depth > MAX_DEPTH || pos >= data.size) {
                pos = data.size
                return
            }
            when (val c = data[pos].toInt().toChar()) {
                'i' -> {
                    pos++
                    while (pos < data.size && data[pos].toInt().toChar() != 'e') pos++
                    if (pos < data.size) pos++
                }
                'l', 'd' -> {
                    pos++
                    while (pos < data.size && data[pos].toInt().toChar() != 'e') {
                        skipValue(depth + 1)
                    }
                    if (pos < data.size) pos++
                }
                in '0'..'9' -> readByteString() ?: run { pos = data.size }
                else -> pos = data.size
            }
        }

        private companion object {
            const val MAX_DEPTH = 32
        }
    }
}
