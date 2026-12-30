package com.streamrelay.torrent.core.torrent

enum class SelectionState {
    CHECKED,
    INDETERMINATE,
    UNCHECKED
}

sealed interface TorrentTreeNode {
    val key: String
    val name: String
    val totalSizeBytes: Long
    val fileCount: Int
    val allFileIndices: Set<Int>
}

data class TorrentFolderNode(
    override val key: String,
    override val name: String,
    val children: List<TorrentTreeNode>,
    override val totalSizeBytes: Long,
    override val fileCount: Int,
    override val allFileIndices: Set<Int>
) : TorrentTreeNode

data class TorrentFileNode(
    override val key: String,
    override val name: String,
    val file: TorrentFileInfo
) : TorrentTreeNode {
    override val totalSizeBytes: Long = file.sizeBytes
    override val fileCount: Int = 1
    override val allFileIndices: Set<Int> = setOf(file.index)
}

/**
 * Pure helper for organizing flat torrent file entries into an expandable folder/subfolder tree,
 * computing tri-state folder selections, filtering audio files, and encoding selected paths.
 */
object TorrentFileTree {

    private val AUDIO_EXTENSIONS = setOf(
        "m4b", "mp3", "m4a", "flac", "ogg", "opus", "aac", "wma", "wav"
    )

    fun isAudioFile(pathOrName: String): Boolean {
        val ext = pathOrName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return ext in AUDIO_EXTENSIONS
    }

    fun normalizePath(raw: String): String =
        raw.replace('\\', '/').trim('/').replace(Regex("/+"), "/")

    fun build(files: List<TorrentFileInfo>): List<TorrentTreeNode> {
        class MutableFolder(val key: String, val name: String) {
            val folders = sortedMapOf<String, MutableFolder>(String.CASE_INSENSITIVE_ORDER)
            val leafFiles = mutableListOf<TorrentFileInfo>()

            fun freeze(): TorrentFolderNode {
                val childFolders = folders.values.map { it.freeze() }
                val childFiles = leafFiles
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                    .map { f ->
                        TorrentFileNode(
                            key = "f:${f.index}",
                            name = f.name,
                            file = f
                        )
                    }
                val allChildren = childFolders + childFiles
                val totalBytes = allChildren.sumOf { it.totalSizeBytes }
                val count = allChildren.sumOf { it.fileCount }
                val indices = buildSet {
                    allChildren.forEach { addAll(it.allFileIndices) }
                }
                return TorrentFolderNode(
                    key = "d:$key",
                    name = name,
                    children = allChildren,
                    totalSizeBytes = totalBytes,
                    fileCount = count,
                    allFileIndices = indices
                )
            }
        }

        val root = MutableFolder(key = "", name = "")
        for (file in files) {
            val normalized = normalizePath(file.path.ifBlank { file.name })
            val parts = normalized.split('/').filter { it.isNotBlank() }
            if (parts.isEmpty()) continue
            var current = root
            var runningKey = ""
            for (i in 0 until parts.lastIndex) {
                val segment = parts[i]
                runningKey = if (runningKey.isEmpty()) segment else "$runningKey/$segment"
                current = current.folders.getOrPut(segment) {
                    MutableFolder(key = runningKey, name = segment)
                }
            }
            val leafName = parts.last()
            current.leafFiles += if (file.name.isBlank()) file.copy(name = leafName) else file
        }
        return root.freeze().children
    }

    fun hasFolders(files: List<TorrentFileInfo>): Boolean =
        files.any { normalizePath(it.path).contains('/') }

    fun selectionState(node: TorrentTreeNode, selectedIndices: Set<Int>): SelectionState {
        val indices = node.allFileIndices
        if (indices.isEmpty()) return SelectionState.UNCHECKED
        var checked = 0
        for (idx in indices) {
            if (idx in selectedIndices) checked++
        }
        return when (checked) {
            0 -> SelectionState.UNCHECKED
            indices.size -> SelectionState.CHECKED
            else -> SelectionState.INDETERMINATE
        }
    }

    fun toggleNode(node: TorrentTreeNode, selectedIndices: Set<Int>): Set<Int> {
        val state = selectionState(node, selectedIndices)
        return if (state == SelectionState.CHECKED) {
            selectedIndices - node.allFileIndices
        } else {
            selectedIndices + node.allFileIndices
        }
    }

    fun audioIndices(files: List<TorrentFileInfo>): Set<Int> =
        files.filter { isAudioFile(it.name.ifBlank { it.path }) }.map { it.index }.toSet()

    fun selectedSizeBytes(files: List<TorrentFileInfo>, selectedIndices: Set<Int>): Long =
        files.filter { it.index in selectedIndices }.sumOf { it.sizeBytes }

    fun encodePaths(paths: Collection<String>): String =
        paths.map { normalizePath(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .joinToString("\n")

    fun decodePaths(encoded: String): Set<String> =
        if (encoded.isBlank()) {
            emptySet()
        } else {
            encoded.lineSequence()
                .map { normalizePath(it) }
                .filter { it.isNotBlank() }
                .toSet()
        }
}
