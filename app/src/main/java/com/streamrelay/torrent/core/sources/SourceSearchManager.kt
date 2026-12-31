package com.streamrelay.torrent.core.sources

import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.UserPrefs
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fans out audiobook searches in parallel across enabled sources, ranks results by
 * token overlap against the requested title/author, and isolates per-source failures.
 */
class SourceSearchManager(
    private val abbSource: AudiobookBaySource,
    private val exttoSource: ExttoSource,
    private val appPreferences: AppPreferences,
    private val trackerScraper: TrackerScraper = TrackerScraper()
) {
    suspend fun search(query: String, author: String = ""): SourceSearchBundle {
        val prefs = appPreferences.prefs.first()
        return searchWithPrefs(query = query, author = author, prefs = prefs)
    }

    suspend fun searchWithPrefs(
        query: String,
        author: String = "",
        prefs: UserPrefs
    ): SourceSearchBundle = supervisorScope {
        val cleanQuery = listOf(query.trim(), author.trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val queryTokens = SourceHttp.tokenize(cleanQuery)

        val targets = buildList {
            if (prefs.abbEnabled) add(abbSource to prefs.abbBaseUrl)
            if (prefs.exttoEnabled) add(exttoSource to prefs.exttoBaseUrl)
        }
        if (targets.isEmpty()) {
            return@supervisorScope SourceSearchBundle(cleanQuery, emptyList(), emptyList())
        }

        val deferred = targets.map { (source, baseUrl) ->
            async {
                try {
                    val found = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                        source.search(baseUrl, query.trim())
                    } ?: throw IllegalStateException("Timed out")
                    val scored = found.map { item ->
                        item.copy(relevanceScore = SourceHttp.scoreMatch(queryTokens, item.title))
                    }
                    SourceSearchOutcome(
                        sourceId = source.id,
                        sourceName = source.name,
                        results = scored
                    )
                } catch (t: Throwable) {
                    SourceSearchOutcome(
                        sourceId = source.id,
                        sourceName = source.name,
                        error = t.message ?: "Search failed"
                    )
                }
            }
        }

        val outcomes = deferred.map { it.await() }
        val allResults = outcomes.flatMap { it.results }
        val relevantOnly = if (queryTokens.isNotEmpty()) {
            allResults.filter { it.relevanceScore > 0 }
        } else {
            allResults
        }
        val ranked = relevantOnly
            .sortedWith(
                compareByDescending<SourceResult> { it.relevanceScore }
                    .thenByDescending { it.seeders ?: -1 }
                    .thenByDescending { it.magnetUri != null }
            )
        SourceSearchBundle(query = cleanQuery, results = ranked, outcomes = outcomes)
    }

    suspend fun resolveMagnet(result: SourceResult): String = when (result.sourceId) {
        AudiobookBaySource.ID -> abbSource.resolveMagnet(result)
        ExttoSource.ID -> exttoSource.resolveMagnet(result)
        else -> result.magnetUri ?: throw IllegalStateException("Unsupported source: ${result.sourceId}")
    }

    suspend fun checkSeeders(magnetUri: String, sourceReportedSeeders: Int? = null): TrackerScrapeSummary =
        trackerScraper.scrape(
            magnetUri = magnetUri,
            sourceReportedSeeders = sourceReportedSeeders
        )

    private companion object {
        const val SOURCE_TIMEOUT_MS = 18_000L
    }
}
