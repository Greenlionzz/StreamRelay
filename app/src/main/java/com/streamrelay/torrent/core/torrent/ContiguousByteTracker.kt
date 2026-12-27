package com.streamrelay.torrent.core.torrent

/**
 * Computes contiguous verified bytes from offset 0 per file inside a torrent.
 * Handles gaps, out-of-order pieces, shorter final pieces, and multi-file piece boundaries.
 */
class ContiguousByteTracker(
    private val pieceLength: Long,
    private val totalTorrentSize: Long,
    private val files: List<TorrentFileRange>
) {
    data class TorrentFileRange(
        val index: Int,
        val torrentOffset: Long,
        val sizeBytes: Long
    )

    val numPieces: Int =
        if (pieceLength <= 0L || totalTorrentSize <= 0L) {
            0
        } else {
            ((totalTorrentSize + pieceLength - 1L) / pieceLength).toInt()
        }

    fun computeContiguousPerFile(hasPiece: (pieceIndex: Int) -> Boolean): Map<Int, Long> {
        val result = LinkedHashMap<Int, Long>(files.size)
        for (file in files) {
            result[file.index] = computeContiguousForFile(file, hasPiece)
        }
        return result
    }

    fun computeDownloadedPerFile(hasPiece: (pieceIndex: Int) -> Boolean): Map<Int, Long> {
        val result = LinkedHashMap<Int, Long>(files.size)
        for (file in files) {
            result[file.index] = computeDownloadedForFile(file, hasPiece)
        }
        return result
    }

    fun computeContiguousForFile(
        file: TorrentFileRange,
        hasPiece: (pieceIndex: Int) -> Boolean
    ): Long {
        if (file.sizeBytes <= 0L || pieceLength <= 0L || totalTorrentSize <= 0L) return 0L
        val fileStart = file.torrentOffset.coerceAtLeast(0L)
        val fileEnd = minOf(fileStart + file.sizeBytes, totalTorrentSize)
        if (fileEnd <= fileStart) return 0L

        val firstPiece = (fileStart / pieceLength).toInt()
        val lastPiece = ((fileEnd - 1L) / pieceLength).toInt().coerceAtMost(numPieces - 1)

        var contiguousEnd = fileStart
        for (piece in firstPiece..lastPiece) {
            if (!hasPiece(piece)) break
            val pieceEnd = pieceEndOffset(piece)
            if (pieceEnd > contiguousEnd) {
                contiguousEnd = minOf(pieceEnd, fileEnd)
            }
        }
        return (contiguousEnd - fileStart).coerceIn(0L, file.sizeBytes)
    }

    fun computeDownloadedForFile(
        file: TorrentFileRange,
        hasPiece: (pieceIndex: Int) -> Boolean
    ): Long {
        if (file.sizeBytes <= 0L || pieceLength <= 0L || totalTorrentSize <= 0L) return 0L
        val fileStart = file.torrentOffset.coerceAtLeast(0L)
        val fileEnd = minOf(fileStart + file.sizeBytes, totalTorrentSize)
        if (fileEnd <= fileStart) return 0L

        val firstPiece = (fileStart / pieceLength).toInt()
        val lastPiece = ((fileEnd - 1L) / pieceLength).toInt().coerceAtMost(numPieces - 1)

        var total = 0L
        for (piece in firstPiece..lastPiece) {
            if (!hasPiece(piece)) continue
            val pieceStart = piece * pieceLength
            val pieceEnd = pieceEndOffset(piece)
            val overlapStart = maxOf(fileStart, pieceStart)
            val overlapEnd = minOf(fileEnd, pieceEnd)
            if (overlapEnd > overlapStart) {
                total += (overlapEnd - overlapStart)
            }
        }
        return total.coerceIn(0L, file.sizeBytes)
    }

    private fun pieceEndOffset(pieceIndex: Int): Long =
        minOf((pieceIndex + 1L) * pieceLength, totalTorrentSize)
}
