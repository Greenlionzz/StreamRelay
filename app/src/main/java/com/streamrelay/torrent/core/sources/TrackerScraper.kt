package com.streamrelay.torrent.core.sources

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class TrackerStatus(
    val trackerUrl: String,
    val host: String,
    val seeders: Int? = null,
    val leechers: Int? = null,
    val completed: Int? = null,
    val latencyMs: Long = 0L,
    val error: String? = null
) {
    val ok: Boolean get() = seeders != null && error == null
}

data class TrackerScrapeSummary(
    val infoHashHex: String,
    val activeSeeders: Int? = null,
    val leechers: Int? = null,
    val completedDownloads: Int? = null,
    val sourceReportedSeeders: Int? = null,
    val trackers: List<TrackerStatus> = emptyList(),
    val checkedAtMs: Long = System.currentTimeMillis()
)

data class ParsedMagnet(
    val infoHashHex: String,
    val infoHashBytes: ByteArray,
    val trackers: List<String>
)

/**
 * Pure JVM tracker scraper supporting BEP 15 (UDP scrape) and BEP 48 (HTTP/HTTPS scrape)
 * so StreamRelay can check real active seeders on both AudioBookBay and Extto torrents
 * without touching the libtorrent4j session.
 */
class TrackerScraper(
    private val udpExecutor: (trackerUrl: String, infoHash: ByteArray, timeoutMs: Int) -> TrackerStatus = ::scrapeUdp,
    private val httpExecutor: (trackerUrl: String, infoHash: ByteArray, timeoutMs: Int) -> TrackerStatus = ::scrapeHttp
) {
    suspend fun scrape(
        magnetUri: String,
        sourceReportedSeeders: Int? = null,
        maxTrackers: Int = DEFAULT_MAX_TRACKERS,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS
    ): TrackerScrapeSummary = withContext(Dispatchers.IO) {
        val parsed = parseMagnet(magnetUri)
            ?: throw IllegalArgumentException("Could not parse info hash from magnet link")

        val mergedTrackers = (parsed.trackers + SourceHttp.DEFAULT_TRACKERS)
            .map { it.trim() }
            .filter { it.startsWith("udp://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .take(maxTrackers.coerceIn(1, 12))

        val statuses = coroutineScope {
            mergedTrackers.map { trackerUrl ->
                async(Dispatchers.IO) {
                    val host = extractHost(trackerUrl)
                    withTimeoutOrNull(timeoutMs + 750L) {
                        if (trackerUrl.startsWith("udp://", ignoreCase = true)) {
                            udpExecutor(trackerUrl, parsed.infoHashBytes, timeoutMs)
                        } else {
                            httpExecutor(trackerUrl, parsed.infoHashBytes, timeoutMs)
                        }
                    } ?: TrackerStatus(
                        trackerUrl = trackerUrl,
                        host = host,
                        latencyMs = timeoutMs.toLong(),
                        error = "Timed out"
                    )
                }
            }.awaitAll()
        }

        val sorted = statuses.sortedWith(
            compareByDescending<TrackerStatus> { it.ok }
                .thenByDescending { it.seeders ?: -1 }
                .thenBy { it.latencyMs }
        )
        val okResults = sorted.filter { it.ok }

        TrackerScrapeSummary(
            infoHashHex = parsed.infoHashHex,
            activeSeeders = okResults.maxOfOrNull { it.seeders ?: 0 },
            leechers = okResults.maxOfOrNull { it.leechers ?: 0 },
            completedDownloads = okResults.maxOfOrNull { it.completed ?: 0 },
            sourceReportedSeeders = sourceReportedSeeders,
            trackers = sorted
        )
    }

    companion object {
        private const val UDP_PROTOCOL_ID = 0x41727101980L
        private const val UDP_ACTION_CONNECT = 0
        private const val UDP_ACTION_SCRAPE = 2
        private const val DEFAULT_TIMEOUT_MS = 3_500
        private const val DEFAULT_MAX_TRACKERS = 8

        private val HEX_HASH_REGEX = Regex("""(?i)xt=urn:btih:([0-9a-f]{40})(?:&|$)""")
        private val BASE32_HASH_REGEX = Regex("""(?i)xt=urn:btih:([a-z2-7]{32})(?:&|$)""")
        private val TRACKER_PARAM_REGEX = Regex("""(?i)[?&]tr=([^&]+)""")

        fun parseMagnet(magnetUri: String): ParsedMagnet? {
            val trimmed = magnetUri.trim()
            if (!trimmed.startsWith("magnet:?", ignoreCase = true)) return null

            val hashBytes: ByteArray
            val hashHex: String
            val hexMatch = HEX_HASH_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
            if (hexMatch != null) {
                hashHex = hexMatch.lowercase()
                hashBytes = hexToBytes(hashHex) ?: return null
            } else {
                val b32Match = BASE32_HASH_REGEX.find(trimmed)?.groupValues?.getOrNull(1) ?: return null
                hashBytes = decodeBase32(b32Match) ?: return null
                if (hashBytes.size != 20) return null
                hashHex = bytesToHex(hashBytes)
            }

            val trackers = TRACKER_PARAM_REGEX.findAll(trimmed)
                .mapNotNull { match ->
                    runCatching {
                        URLDecoder.decode(match.groupValues[1], StandardCharsets.UTF_8.name()).trim()
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                }
                .toList()

            return ParsedMagnet(
                infoHashHex = hashHex,
                infoHashBytes = hashBytes,
                trackers = trackers
            )
        }

        internal fun toHttpScrapeUrl(announceUrl: String, infoHashBytes: ByteArray): String? {
            val trimmed = announceUrl.trim()
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            val path = uri.rawPath.orEmpty()
            val lastSlash = path.lastIndexOf('/')
            val lastSeg = if (lastSlash >= 0) path.substring(lastSlash + 1) else path
            val scrapePath = if (lastSeg.startsWith("announce", ignoreCase = true)) {
                val prefix = if (lastSlash >= 0) path.substring(0, lastSlash + 1) else "/"
                prefix + lastSeg.replaceFirst(Regex("(?i)^announce"), "scrape")
            } else if (lastSeg.startsWith("scrape", ignoreCase = true)) {
                path
            } else {
                return null
            }
            val authority = uri.rawAuthority ?: return null
            val sep = if (uri.rawQuery.isNullOrBlank()) "?" else "?${uri.rawQuery}&"
            return "$scheme://$authority$scrapePath${sep}info_hash=${percentEncodeBytes(infoHashBytes)}"
        }

        internal fun parseHttpScrapeResponse(body: ByteArray, infoHashBytes: ByteArray): Triple<Int, Int, Int>? {
            val root = BencodeReader(body).readValue() as? Map<*, *> ?: return null
            val files = root["files"] as? Map<*, *> ?: return null
            val targetKey = ByteKey(infoHashBytes)
            val entry = files[targetKey] as? Map<*, *>
                ?: files.entries.firstOrNull()?.value as? Map<*, *>
                ?: return null
            val complete = (entry["complete"] as? Long)?.toInt()?.coerceAtLeast(0) ?: return null
            val downloaded = (entry["downloaded"] as? Long)?.toInt()?.coerceAtLeast(0) ?: 0
            val incomplete = (entry["incomplete"] as? Long)?.toInt()?.coerceAtLeast(0) ?: 0
            return Triple(complete, downloaded, incomplete)
        }

        internal fun percentEncodeBytes(bytes: ByteArray): String {
            val sb = StringBuilder(bytes.size * 3)
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                if ((v in 'a'.code..'z'.code) || (v in 'A'.code..'Z'.code) || (v in '0'.code..'9'.code) ||
                    v == '-'.code || v == '_'.code || v == '.'.code || v == '~'.code
                ) {
                    sb.append(v.toChar())
                } else {
                    sb.append('%')
                    sb.append("0123456789ABCDEF"[v ushr 4])
                    sb.append("0123456789ABCDEF"[v and 0x0F])
                }
            }
            return sb.toString()
        }

        private fun scrapeUdp(trackerUrl: String, infoHash: ByteArray, timeoutMs: Int): TrackerStatus {
            val startMs = System.currentTimeMillis()
            val host = extractHost(trackerUrl)
            return try {
                val uri = URI(trackerUrl)
                val port = if (uri.port > 0) uri.port else 80
                val address = InetAddress.getByName(uri.host ?: throw IllegalArgumentException("Invalid host"))

                DatagramSocket().use { socket ->
                    socket.soTimeout = timeoutMs

                    // Step 1: Connect
                    val connectTx = Random.nextInt()
                    val connectReq = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
                        .putLong(UDP_PROTOCOL_ID)
                        .putInt(UDP_ACTION_CONNECT)
                        .putInt(connectTx)
                        .array()
                    socket.send(DatagramPacket(connectReq, connectReq.size, address, port))

                    val connectRespBuf = ByteArray(16)
                    val connectRespPkt = DatagramPacket(connectRespBuf, connectRespBuf.size)
                    socket.receive(connectRespPkt)
                    if (connectRespPkt.length < 16) error("Short connect response")

                    val cBuf = ByteBuffer.wrap(connectRespBuf, 0, connectRespPkt.length).order(ByteOrder.BIG_ENDIAN)
                    val cAction = cBuf.int
                    val cTx = cBuf.int
                    val connectionId = cBuf.long
                    if (cAction != UDP_ACTION_CONNECT || cTx != connectTx) error("Invalid connect reply")

                    // Step 2: Scrape
                    val scrapeTx = Random.nextInt()
                    val scrapeReq = ByteBuffer.allocate(36).order(ByteOrder.BIG_ENDIAN)
                        .putLong(connectionId)
                        .putInt(UDP_ACTION_SCRAPE)
                        .putInt(scrapeTx)
                        .put(infoHash)
                        .array()
                    socket.send(DatagramPacket(scrapeReq, scrapeReq.size, address, port))

                    val scrapeRespBuf = ByteArray(64)
                    val scrapeRespPkt = DatagramPacket(scrapeRespBuf, scrapeRespBuf.size)
                    socket.receive(scrapeRespPkt)
                    if (scrapeRespPkt.length < 20) error("Short scrape response")

                    val sBuf = ByteBuffer.wrap(scrapeRespBuf, 0, scrapeRespPkt.length).order(ByteOrder.BIG_ENDIAN)
                    val sAction = sBuf.int
                    val sTx = sBuf.int
                    if (sAction != UDP_ACTION_SCRAPE || sTx != scrapeTx) error("Scrape rejected")

                    val seeders = sBuf.int.coerceAtLeast(0)
                    val completed = sBuf.int.coerceAtLeast(0)
                    val leechers = sBuf.int.coerceAtLeast(0)
                    TrackerStatus(
                        trackerUrl = trackerUrl,
                        host = host,
                        seeders = seeders,
                        leechers = leechers,
                        completed = completed,
                        latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                    )
                }
            } catch (e: Exception) {
                TrackerStatus(
                    trackerUrl = trackerUrl,
                    host = host,
                    latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                    error = friendlyError(e)
                )
            }
        }

        private fun scrapeHttp(trackerUrl: String, infoHash: ByteArray, timeoutMs: Int): TrackerStatus {
            val startMs = System.currentTimeMillis()
            val host = extractHost(trackerUrl)
            val scrapeUrl = toHttpScrapeUrl(trackerUrl, infoHash)
                ?: return TrackerStatus(trackerUrl, host, error = "Scrape unsupported")
            var conn: HttpURLConnection? = null
            return try {
                conn = (URL(scrapeUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", SourceHttp.USER_AGENT)
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    return TrackerStatus(
                        trackerUrl = trackerUrl,
                        host = host,
                        latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                        error = "HTTP $code"
                    )
                }
                val body = conn.inputStream.use { it.readBytes() }
                val parsed = parseHttpScrapeResponse(body, infoHash)
                    ?: return TrackerStatus(
                        trackerUrl = trackerUrl,
                        host = host,
                        latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                        error = "No torrent data"
                    )
                TrackerStatus(
                    trackerUrl = trackerUrl,
                    host = host,
                    seeders = parsed.first,
                    completed = parsed.second,
                    leechers = parsed.third,
                    latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                )
            } catch (e: Exception) {
                TrackerStatus(
                    trackerUrl = trackerUrl,
                    host = host,
                    latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                    error = friendlyError(e)
                )
            } finally {
                conn?.disconnect()
            }
        }

        private fun friendlyError(e: Exception): String {
            val msg = e.message.orEmpty()
            return when {
                e is java.net.SocketTimeoutException || msg.contains("timed out", ignoreCase = true) -> "Timed out"
                e is java.net.UnknownHostException -> "Host unreachable"
                msg.isNotBlank() -> msg.take(36)
                else -> "Unavailable"
            }
        }

        private fun extractHost(url: String): String = runCatching {
            URI(url).host?.takeIf { it.isNotBlank() } ?: url
        }.getOrDefault(url)

        private fun hexToBytes(hex: String): ByteArray? {
            if (hex.length % 2 != 0) return null
            val out = ByteArray(hex.length / 2)
            for (i in out.indices) {
                val hi = hex[i * 2].digitToIntOrNull(16) ?: return null
                val lo = hex[i * 2 + 1].digitToIntOrNull(16) ?: return null
                out[i] = ((hi shl 4) or lo).toByte()
            }
            return out
        }

        private fun bytesToHex(bytes: ByteArray): String =
            bytes.joinToString("") { "%02x".format(it) }

        private fun decodeBase32(input: String): ByteArray? {
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
            val clean = input.uppercase().trimEnd('=')
            var buffer = 0
            var bitsLeft = 0
            val out = ArrayList<Byte>((clean.length * 5) / 8)
            for (ch in clean) {
                val idx = alphabet.indexOf(ch)
                if (idx < 0) return null
                buffer = (buffer shl 5) or idx
                bitsLeft += 5
                if (bitsLeft >= 8) {
                    bitsLeft -= 8
                    out += ((buffer ushr bitsLeft) and 0xFF).toByte()
                }
            }
            return out.toByteArray()
        }

        private class ByteKey(val bytes: ByteArray) {
            override fun equals(other: Any?): Boolean =
                other is ByteKey && bytes.contentEquals(other.bytes)
            override fun hashCode(): Int = bytes.contentHashCode()
        }

        /** Minimal byte-accurate bencode decoder for BEP 48 HTTP tracker scrape responses. */
        private class BencodeReader(private val data: ByteArray) {
            private var pos = 0

            fun readValue(): Any? {
                if (pos >= data.size) return null
                return when (data[pos].toInt().toChar()) {
                    'i' -> readInt()
                    'l' -> readList()
                    'd' -> readDict()
                    in '0'..'9' -> readBytes()
                    else -> null
                }
            }

            private fun readInt(): Long {
                pos++ // skip 'i'
                val end = data.indexOfByte('e'.code.toByte(), pos)
                val num = String(data, pos, end - pos, StandardCharsets.US_ASCII).toLongOrNull() ?: 0L
                pos = end + 1
                return num
            }

            private fun readBytes(): ByteArray {
                val colon = data.indexOfByte(':'.code.toByte(), pos)
                val len = String(data, pos, colon - pos, StandardCharsets.US_ASCII).toInt()
                pos = colon + 1
                val slice = data.copyOfRange(pos, pos + len)
                pos += len
                return slice
            }

            private fun readList(): List<Any?> {
                pos++ // skip 'l'
                val list = mutableListOf<Any?>()
                while (pos < data.size && data[pos] != 'e'.code.toByte()) {
                    list += readValue()
                }
                if (pos < data.size) pos++
                return list
            }

            private fun readDict(): Map<Any, Any?> {
                pos++ // skip 'd'
                val map = LinkedHashMap<Any, Any?>()
                while (pos < data.size && data[pos] != 'e'.code.toByte()) {
                    val keyBytes = readBytes()
                    val value = readValue()
                    // Store both UTF-8 string lookup (for ASCII keys like "files"/"complete")
                    // and raw ByteKey (for 20-byte binary info_hash keys).
                    if (keyBytes.size == 20 && keyBytes.any { it < 0 || it < 32 }) {
                        map[ByteKey(keyBytes)] = value
                    } else {
                        val keyStr = String(keyBytes, StandardCharsets.UTF_8)
                        map[keyStr] = value
                        if (keyBytes.size == 20) {
                            map[ByteKey(keyBytes)] = value
                        }
                    }
                }
                if (pos < data.size) pos++
                return map
            }

            private fun ByteArray.indexOfByte(target: Byte, start: Int): Int {
                for (i in start until size) {
                    if (this[i] == target) return i
                }
                throw IllegalArgumentException("Malformed bencode")
            }
        }
    }
}
