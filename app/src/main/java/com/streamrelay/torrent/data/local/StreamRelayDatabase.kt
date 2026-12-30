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
        RssItemEntity::class,
        CollectionEntity::class,
        CollectionBookEntity::class,
        ListenEventEntity::class,
        ListeningSessionEntity::class
    ],
    version = 6,
    exportSchema = true
)
abstract class StreamRelayDatabase : RoomDatabase() {
    abstract fun torrentTaskDao(): TorrentTaskDao
    abstract fun channelDao(): ChannelDao
    abstract fun audiobookDao(): AudiobookDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun rssDao(): RssDao
    abstract fun collectionDao(): CollectionDao
    abstract fun listenEventDao(): ListenEventDao
    abstract fun listeningSessionDao(): ListeningSessionDao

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

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `audiobooks` ADD COLUMN `narrator` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `audiobooks` ADD COLUMN `seriesName` TEXT")
                db.execSQL("ALTER TABLE `audiobooks` ADD COLUMN `seriesIndex` REAL")
                db.execSQL("ALTER TABLE `audiobooks` ADD COLUMN `releaseYear` INTEGER")
                db.execSQL("ALTER TABLE `audiobooks` ADD COLUMN `asin` TEXT")
                db.execSQL("ALTER TABLE `audiobooks` ADD COLUMN `chaptersJson` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE `audiobooks` ADD COLUMN `queueOrder` INTEGER")

                db.execSQL("ALTER TABLE `rss_feeds` ADD COLUMN `feedType` TEXT NOT NULL DEFAULT 'TORRENT'")
                db.execSQL("ALTER TABLE `rss_feeds` ADD COLUMN `coverUrl` TEXT")
                db.execSQL("ALTER TABLE `rss_feeds` ADD COLUMN `author` TEXT")

                db.execSQL("ALTER TABLE `rss_items` ADD COLUMN `durationMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `rss_items` ADD COLUMN `positionMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `rss_items` ADD COLUMN `isPodcastPlayed` INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `collections` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_collections_name` ON `collections` (`name`)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `collection_books` (
                        `collectionId` TEXT NOT NULL,
                        `audiobookId` TEXT NOT NULL,
                        `position` INTEGER NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`collectionId`, `audiobookId`),
                        FOREIGN KEY(`collectionId`) REFERENCES `collections`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`audiobookId`) REFERENCES `audiobooks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_collection_books_collectionId` ON `collection_books` (`collectionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_collection_books_audiobookId` ON `collection_books` (`audiobookId`)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `listen_events` (
                        `id` TEXT NOT NULL,
                        `audiobookId` TEXT NOT NULL,
                        `bookTitle` TEXT NOT NULL,
                        `eventType` TEXT NOT NULL,
                        `trackIndex` INTEGER NOT NULL,
                        `positionMs` INTEGER NOT NULL,
                        `sourceDevice` TEXT NOT NULL,
                        `note` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_listen_events_audiobookId` ON `listen_events` (`audiobookId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_listen_events_createdAt` ON `listen_events` (`createdAt`)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `listening_sessions` (
                        `dateKey` TEXT NOT NULL,
                        `audiobookId` TEXT NOT NULL,
                        `secondsListened` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`dateKey`, `audiobookId`)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_listening_sessions_dateKey` ON `listening_sessions` (`dateKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_listening_sessions_audiobookId` ON `listening_sessions` (`audiobookId`)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `torrent_tasks` ADD COLUMN `engineType` TEXT NOT NULL DEFAULT 'TORRENT'")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `torrent_tasks` ADD COLUMN `selectedFilePaths` TEXT NOT NULL DEFAULT ''")
            }
        }
    }
}
