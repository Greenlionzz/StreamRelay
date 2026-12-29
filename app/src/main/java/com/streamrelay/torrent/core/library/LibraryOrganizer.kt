package com.streamrelay.torrent.core.library

import com.streamrelay.torrent.data.local.AudiobookEntity

data class SeriesGroup(
    val name: String,
    val books: List<AudiobookEntity>,
    val finishedCount: Int,
    val nextBook: AudiobookEntity?
) {
    val totalCount: Int get() = books.size
    val progressFraction: Float
        get() = if (totalCount > 0) finishedCount.toFloat() / totalCount.toFloat() else 0f
}

data class FacetGroup(
    val name: String,
    val books: List<AudiobookEntity>
)

/**
 * Pure grouping and sorting logic for Library Series, Authors, Narrators, Genres, and Queue ordering.
 */
object LibraryOrganizer {

    fun groupBySeries(books: List<AudiobookEntity>): List<SeriesGroup> =
        books
            .filter { !it.seriesName.isNullOrBlank() }
            .groupBy { it.seriesName!!.trim() }
            .entries
            .sortedBy { it.key.lowercase() }
            .map { (name, items) ->
                val sorted = items.sortedWith(
                    compareBy<AudiobookEntity> { it.seriesIndex ?: Float.MAX_VALUE }
                        .thenBy { it.title.lowercase() }
                )
                val finished = sorted.count { it.shelf == AudiobookEntity.SHELF_FINISHED }
                val next = sorted.firstOrNull {
                    it.shelf != AudiobookEntity.SHELF_FINISHED && it.hasPlayableAudio
                } ?: sorted.firstOrNull { it.shelf != AudiobookEntity.SHELF_FINISHED }
                SeriesGroup(
                    name = name,
                    books = sorted,
                    finishedCount = finished,
                    nextBook = next
                )
            }

    fun groupByAuthor(books: List<AudiobookEntity>): List<FacetGroup> =
        books
            .flatMap { book ->
                val authors = book.author.split(',').map { it.trim() }.filter { it.isNotBlank() }
                if (authors.isEmpty()) listOf("Unknown Author" to book) else authors.map { it to book }
            }
            .groupBy({ it.first }, { it.second })
            .entries
            .sortedBy { it.key.lowercase() }
            .map { FacetGroup(it.key, it.value.sortedBy { b -> b.title.lowercase() }) }

    fun groupByNarrator(books: List<AudiobookEntity>): List<FacetGroup> =
        books
            .flatMap { book ->
                val narrators = book.narrator.split(',').map { it.trim() }.filter { it.isNotBlank() }
                if (narrators.isEmpty()) emptyList() else narrators.map { it to book }
            }
            .groupBy({ it.first }, { it.second })
            .entries
            .sortedBy { it.key.lowercase() }
            .map { FacetGroup(it.key, it.value.sortedBy { b -> b.title.lowercase() }) }

    fun groupByGenre(books: List<AudiobookEntity>): List<FacetGroup> =
        books
            .filter { !it.genre.isNullOrBlank() }
            .groupBy { it.genre!!.trim() }
            .entries
            .sortedByDescending { it.value.size }
            .map { FacetGroup(it.key, it.value.sortedBy { b -> b.title.lowercase() }) }

    /** Finds the next playable book in the same series after [current]. */
    fun findNextInSeries(
        current: AudiobookEntity,
        allBooks: List<AudiobookEntity>
    ): AudiobookEntity? {
        val series = current.seriesName?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val sorted = allBooks
            .filter { it.seriesName?.trim().equals(series, ignoreCase = true) && it.hasPlayableAudio }
            .sortedWith(
                compareBy<AudiobookEntity> { it.seriesIndex ?: Float.MAX_VALUE }
                    .thenBy { it.title.lowercase() }
            )
        val curIdx = sorted.indexOfFirst { it.id == current.id }
        if (curIdx == -1 || curIdx + 1 >= sorted.size) return null
        return sorted.drop(curIdx + 1).firstOrNull { it.shelf != AudiobookEntity.SHELF_FINISHED }
            ?: sorted[curIdx + 1]
    }
}
