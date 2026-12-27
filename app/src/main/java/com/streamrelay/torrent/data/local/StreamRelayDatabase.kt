package com.streamrelay.torrent.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [TorrentTaskEntity::class, ChannelEntity::class],
    version = 1,
    exportSchema = true
)
abstract class StreamRelayDatabase : RoomDatabase() {
    abstract fun torrentTaskDao(): TorrentTaskDao
    abstract fun channelDao(): ChannelDao

    companion object {
        const val NAME = "streamrelay.db"
    }
}
