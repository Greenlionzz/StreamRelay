package com.streamrelay.torrent.ui

import java.util.Locale

object ByteFormat {
    private val units = arrayOf("B", "KB", "MB", "GB", "TB")

    fun bytes(value: Long): String {
        if (value <= 0L) return "0 B"
        var size = value.toDouble()
        var idx = 0
        while (size >= 1024.0 && idx < units.lastIndex) {
            size /= 1024.0
            idx++
        }
        return if (idx == 0) {
            "${value} B"
        } else {
            String.format(Locale.US, "%.1f %s", size, units[idx])
        }
    }

    fun speed(bytesPerSec: Long): String = "${bytes(bytesPerSec)}/s"
}
