package com.streamrelay.torrent.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TorrentTaskEntity::class,
        ChannelEntity::class,
        AudiobookEntity::class,
        BookmarkEntity::class,
        RssFeedEntity::class,
        RssItemEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class StreamRelayDatabase : RoomDatabase() {
    abstract fun torrentTaskDao(): TorrentTaskDao
    abstract fun channelDao(): ChannelDao
    abstract fun audiobookDao(): AudiobookDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun rssDao(): RssDao

    companion object {
        const val NAME = "streamrelay.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `audiobooks` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `author` TEXT NOT NULL,
                        `coverUrl` TEXT,
                        `summary` TEXT,
                        `genre` TEXT,
                        `shelf` TEXT NOT NULL,
                        `sourceChatId` INTEGER,
                        `taskId` TEXT,
                        `infoHash` TEXT,
                        `tracksJson` TEXT NOT NULL,
                        `currentTrackIndex` INTEGER NOT NULL,
                        `positionMs` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `totalSizeBytes` INTEGER NOT NULL,
                        `playbackSpeed` REAL NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        `lastPlayedAt` INTEGER,
                        `finishedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audiobooks_shelf` ON `audiobooks` (`shelf`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audiobooks_sourceChatId` ON `audiobooks` (`sourceChatId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audiobooks_lastPlayedAt` ON `audiobooks` (`lastPlayedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audiobooks_addedAt` ON `audiobooks` (`addedAt`)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `bookmarks` (
                        `id` TEXT NOT NULL,
                        `audiobookId` TEXT NOT NULL,
                        `trackIndex` INTEGER NOT NULL,
                        `positionMs` INTEGER NOT NULL,
                        `label` TEXT NOT NULL,
                        `note` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`audiobookId`) REFERENCES `audiobooks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bookmarks_audiobookId` ON `bookmarks` (`audiobookId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bookmarks_createdAt` ON `bookmarks` (`createdAt`)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `rss_feeds` (
                        `id` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `lastFetchedAt` INTEGER,
                        `lastError` TEXT,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_rss_feeds_url` ON `rss_feeds` (`url`)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `rss_items` (
                        `id` TEXT NOT NULL,
                        `feedId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `link` TEXT,
                        `magnetUri` TEXT,
                        `audioUrl` TEXT,
                        `summary` TEXT,
                        `publishedAt` INTEGER NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`feedId`) REFERENCES `rss_feeds`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_rss_items_feedId` ON `rss_items` (`feedId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_rss_items_publishedAt` ON `rss_items` (`publishedAt`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `rss_items` ADD COLUMN `coverUrl` TEXT")
                db.execSQL("ALTER TABLE `rss_items` ADD COLUMN `author` TEXT")
                db.execSQL("ALTER TABLE `rss_items` ADD COLUMN `formatTag` TEXT")
                db.execSQL("ALTER TABLE `rss_items` ADD COLUMN `bitrateTag` TEXT")
            }
        }
    }
}
