package com.streamrelay.torrent.core.rss

import com.streamrelay.torrent.data.local.RssDao
import com.streamrelay.torrent.data.local.RssFeedEntity
import com.streamrelay.torrent.data.local.RssItemEntity
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class RssRepository(
    private val rssDao: RssDao,
    private val fetcher: (String) -> String = ::fetchXml,
    private val clock: () -> Long = System::currentTimeMillis
) {
    val feeds: Flow<List<RssFeedEntity>> = rssDao.observeFeeds()
    val items: Flow<List<RssItemEntity>> = rssDao.observeAllItems()

    suspend fun addFeed(rawUrl: String): RssFeedEntity = withContext(Dispatchers.IO) {
        val url = rawUrl.trim()
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "Enter a valid http:// or https:// feed URL"
        }
        val feed = RssFeedEntity(
            id = UUID.randomUUID().toString(),
            url = url,
            title = url.substringAfter("://").substringBefore('/'),
            addedAt = clock()
        )
        rssDao.upsertFeed(feed)
        refreshFeed(feed.id)
        rssDao.feedById(feed.id) ?: feed
    }

    suspend fun deleteFeed(feedId: String) = withContext(Dispatchers.IO) {
        rssDao.deleteFeed(feedId)
    }

    suspend fun markRead(itemId: String) = withContext(Dispatchers.IO) {
        rssDao.markRead(itemId)
    }

    suspend fun markEpisodePlayed(itemId: String, played: Boolean) = withContext(Dispatchers.IO) {
        rssDao.markEpisodePlayed(itemId, played)
    }

    suspend fun updateEpisodeProgress(itemId: String, positionMs: Long, durationMs: Long, played: Boolean) =
        withContext(Dispatchers.IO) {
            rssDao.updateEpisodeProgress(itemId, positionMs, durationMs, played)
        }

    suspend fun refreshFeed(feedId: String): Result<Int> = withContext(Dispatchers.IO) {
        val feed = rssDao.feedById(feedId)
            ?: return@withContext Result.failure(IllegalArgumentException("Feed not found"))
        val now = clock()
        try {
            val xml = fetcher(feed.url)
            val parsed = RssParser.parse(feed.url, xml)
            rssDao.updateFeedStatus(
                id = feed.id,
                title = parsed.title.ifBlank { feed.title },
                fetchedAt = now,
                error = null,
                feedType = if (parsed.isPodcast) RssFeedEntity.FEED_TYPE_PODCAST else RssFeedEntity.FEED_TYPE_TORRENT,
                coverUrl = parsed.coverUrl,
                author = parsed.author
            )
            val entities = parsed.items.map { item ->
                RssItemEntity(
                    id = item.id,
                    feedId = feed.id,
                    title = item.title,
                    link = item.link,
                    magnetUri = item.magnetUri,
                    audioUrl = item.audioUrl,
                    summary = item.summary,
                    publishedAt = item.publishedAt,
                    coverUrl = item.coverUrl,
                    author = item.author,
                    formatTag = item.formatTag,
                    bitrateTag = item.bitrateTag,
                    durationMs = item.durationMs
                )
            }
            if (entities.isNotEmpty()) {
                rssDao.insertItems(entities)
                // Backfill newly parsed poster/metadata fields on previously stored rows without resetting isRead.
                for (item in entities) {
                    rssDao.updateItemMetadata(
                        id = item.id,
                        link = item.link,
                        magnetUri = item.magnetUri,
                        audioUrl = item.audioUrl,
                        summary = item.summary,
                        coverUrl = item.coverUrl,
                        author = item.author,
                        formatTag = item.formatTag,
                        bitrateTag = item.bitrateTag,
                        durationMs = item.durationMs
                    )
                }
            }
            Result.success(entities.size)
        } catch (t: Throwable) {
            val msg = t.message ?: "Failed to refresh feed"
            rssDao.updateFeedError(feed.id, msg, now)
            Result.failure(t)
        }
    }

    suspend fun refreshAll(): List<String> = withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()
        for (feed in rssDao.getFeeds()) {
            refreshFeed(feed.id).onFailure {
                errors += "${feed.title}: ${it.message ?: "error"}"
            }
        }
        errors
    }

    /**
     * Fetches page [page] (>= 2) of a WordPress / AudioBookBay RSS feed and returns how many
     * genuinely new items were inserted into Room.
     */
    suspend fun loadMorePage(feedId: String, page: Int): Result<Int> = withContext(Dispatchers.IO) {
        val feed = rssDao.feedById(feedId)
            ?: return@withContext Result.failure(IllegalArgumentException("Feed not found"))
        if (page < 2) return@withContext Result.success(0)

        val existingIds = rssDao.existingItemIds(feedId).toSet()
        val candidates = buildPageUrls(feed.url, page)
        var lastError: Throwable? = null

        for (candidateUrl in candidates) {
            try {
                val xml = fetcher(candidateUrl)
                // Key item IDs under the canonical feed.url so refresh & pagination deduplicate identically.
                val parsed = RssParser.parse(feed.url, xml)
                if (parsed.items.isEmpty()) continue

                val entities = parsed.items.map { item ->
                    RssItemEntity(
                        id = item.id,
                        feedId = feed.id,
                        title = item.title,
                        link = item.link,
                        magnetUri = item.magnetUri,
                        audioUrl = item.audioUrl,
                        summary = item.summary,
                        publishedAt = item.publishedAt,
                        coverUrl = item.coverUrl,
                        author = item.author,
                        formatTag = item.formatTag,
                        bitrateTag = item.bitrateTag,
                        durationMs = item.durationMs
                    )
                }
                val newItems = entities.filter { it.id !in existingIds }
                if (newItems.isNotEmpty()) {
                    rssDao.insertItems(newItems)
                    return@withContext Result.success(newItems.size)
                }
            } catch (t: Throwable) {
                lastError = t
            }
        }

        if (lastError != null) {
            Result.failure(lastError)
        } else {
            Result.success(0)
        }
    }

    companion object {
        private const val TIMEOUT_MS = 15_000
        private const val USER_AGENT = "StreamRelay/2.0 (Android RSS Reader)"

        /** Builds candidate pagination URLs for WordPress / AudioBookBay RSS feeds. */
        fun buildPageUrls(feedUrl: String, page: Int): List<String> {
            val trimmed = feedUrl.trim()
            if (page < 2 || trimmed.isBlank()) return emptyList()

            val candidates = linkedSetOf<String>()
            val qIdx = trimmed.indexOf('?')
            if (qIdx >= 0) {
                val basePath = trimmed.substring(0, qIdx).trimEnd('/')
                val query = trimmed.substring(qIdx + 1)
                val cleanQuery = query.split('&')
                    .filter { it.isNotBlank() && !it.startsWith("paged=", ignoreCase = true) }
                    .joinToString("&")
                val baseWithPage = if (Regex("/page/\\d+$").containsMatchIn(basePath)) {
                    basePath.replace(Regex("/page/\\d+$"), "/page/$page")
                } else {
                    "$basePath/page/$page"
                }
                candidates += "$baseWithPage/?$query"
                candidates += if (cleanQuery.isNotEmpty()) {
                    "$basePath/?$cleanQuery&paged=$page"
                } else {
                    "$basePath/?paged=$page"
                }
            } else {
                val cleanBase = trimmed.trimEnd('/')
                candidates += "$cleanBase/?paged=$page"
                candidates += "$cleanBase/page/$page/"
            }
            return candidates.toList()
        }

        fun fetchXml(url: String): String {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*")
            }
            return try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Feed returned HTTP $code")
                }
                conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }
    }
}
