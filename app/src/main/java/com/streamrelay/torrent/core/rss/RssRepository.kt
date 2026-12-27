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
                error = null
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
                    bitrateTag = item.bitrateTag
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
                        bitrateTag = item.bitrateTag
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

    companion object {
        private const val TIMEOUT_MS = 15_000
        private const val USER_AGENT = "StreamRelay/2.0 (Android RSS Reader)"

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
