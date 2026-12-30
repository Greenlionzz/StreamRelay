package com.streamrelay.torrent.core.localfile

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.streamrelay.torrent.core.discover.TorrentTitleParser

data class LocalAudioFileMeta(
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val title: String = "",
    val album: String = "",
    val author: String = "",
    val genre: String? = null,
    val releaseYear: Int? = null,
    val durationMs: Long = 0L
)

data class DerivedLocalBookQuery(
    val title: String,
    val author: String,
    val genre: String? = null,
    val releaseYear: Int? = null
)

/**
 * Reads display names, sizes, and embedded ID3/MP4 tags directly from Android `content://` URIs
 * without copying file payloads during preview, and derives a clean book title/author query.
 */
object LocalAudioMetadataReader {

    private val AUDIO_EXTENSIONS = setOf(
        "m4b", "mp3", "m4a", "flac", "ogg", "opus", "aac", "wma", "wav", "webm"
    )

    private val NATURAL_TOKEN = Regex("(\\d+|\\D+)")

    fun isSupportedAudioName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in AUDIO_EXTENSIONS
    }

    fun inspectUri(context: Context, uri: Uri): LocalAudioFileMeta {
        var displayName = ""
        var sizeBytes = 0L

        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx).orEmpty()
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                    }
                }
            }
        }
        if (displayName.isBlank()) {
            displayName = uri.lastPathSegment?.substringAfterLast('/').orEmpty().ifBlank { "audiobook.m4b" }
        }

        var title = ""
        var album = ""
        var author = ""
        var genre: String? = null
        var releaseYear: Int? = null
        var durationMs = 0L

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim().orEmpty()
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty()
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim().orEmpty()
            val albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim().orEmpty()
            author = albumArtist.ifBlank { artist }
            genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.trim()?.takeIf { it.isNotBlank() }
            releaseYear = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                ?.trim()?.take(4)?.toIntOrNull()
                ?.takeIf { it in 1900..2100 }
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.trim()?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        } catch (_: Throwable) {
            // Fall back to filename parsing when MediaMetadataRetriever can't read a container.
        } finally {
            runCatching { retriever.release() }
        }

        return LocalAudioFileMeta(
            uriString = uri.toString(),
            displayName = displayName,
            sizeBytes = sizeBytes,
            title = title,
            album = album,
            author = author,
            genre = genre,
            releaseYear = releaseYear,
            durationMs = durationMs
        )
    }

    /** Sorts multi-file chapters naturally so `Chapter 2.mp3` precedes `Chapter 10.mp3`. */
    fun sortNaturally(files: List<LocalAudioFileMeta>): List<LocalAudioFileMeta> =
        files.sortedWith { a, b -> compareNatural(a.displayName, b.displayName) }

    fun compareNatural(a: String, b: String): Int {
        val tokensA = NATURAL_TOKEN.findAll(a.lowercase()).map { it.value }.toList()
        val tokensB = NATURAL_TOKEN.findAll(b.lowercase()).map { it.value }.toList()
        val limit = minOf(tokensA.size, tokensB.size)
        for (i in 0 until limit) {
            val ta = tokensA[i]
            val tb = tokensB[i]
            val na = ta.toLongOrNull()
            val nb = tb.toLongOrNull()
            val cmp = if (na != null && nb != null) {
                na.compareTo(nb)
            } else {
                ta.compareTo(tb)
            }
            if (cmp != 0) return cmp
        }
        return tokensA.size.compareTo(tokensB.size)
    }

    /** Derives the best audiobook title/author query from embedded tags with filename fallback. */
    fun deriveBookQuery(files: List<LocalAudioFileMeta>): DerivedLocalBookQuery {
        if (files.isEmpty()) return DerivedLocalBookQuery(title = "", author = "")
        val first = files.first()
        val taggedAlbum = files.firstNotNullOfOrNull { it.album.takeIf { s -> s.isNotBlank() } }
        val taggedTitle = first.title.takeIf { it.isNotBlank() }
        val taggedAuthor = files.firstNotNullOfOrNull { it.author.takeIf { s -> s.isNotBlank() } }
        val taggedGenre = files.firstNotNullOfOrNull { it.genre?.takeIf { s -> s.isNotBlank() } }
        val taggedYear = files.firstNotNullOfOrNull { it.releaseYear }

        val parsedFromFile = TorrentTitleParser.parseBookQuery(first.displayName)
        val chosenTitle = when {
            files.size > 1 && !taggedAlbum.isNullOrBlank() -> taggedAlbum
            !taggedAlbum.isNullOrBlank() && taggedAlbum.length >= (taggedTitle?.length ?: 0) -> taggedAlbum
            !taggedTitle.isNullOrBlank() -> taggedTitle
            else -> parsedFromFile.title.ifBlank { first.displayName.substringBeforeLast('.') }
        }.trim()

        val chosenAuthor = taggedAuthor ?: parsedFromFile.author
        return DerivedLocalBookQuery(
            title = chosenTitle,
            author = chosenAuthor.trim(),
            genre = taggedGenre,
            releaseYear = taggedYear
        )
    }

    fun sanitizeFileName(raw: String, fallbackIndex: Int): String {
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim()
            .trim('.')
        return cleaned.ifBlank { "audio_part_${fallbackIndex + 1}.m4b" }
    }
}
