package com.streamrelay.torrent.di

import androidx.room.Room
import com.streamrelay.torrent.core.backup.BackupManager
import com.streamrelay.torrent.core.discover.AudnexusClient
import com.streamrelay.torrent.core.discover.BookCoverLookup
import com.streamrelay.torrent.core.discover.DiscoverRepository
import com.streamrelay.torrent.core.localfile.LocalFileEngine
import com.streamrelay.torrent.core.pipeline.TorrentUploadCoordinator
import com.streamrelay.torrent.core.player.ChannelLibrarySync
import com.streamrelay.torrent.core.player.PlayerController
import com.streamrelay.torrent.core.player.SharedChunkCache
import com.streamrelay.torrent.core.rss.RssRepository
import com.streamrelay.torrent.core.seedr.RoutingTorrentEngine
import com.streamrelay.torrent.core.seedr.SeedrClient
import com.streamrelay.torrent.core.seedr.SeedrEngine
import com.streamrelay.torrent.core.sources.AudiobookBaySource
import com.streamrelay.torrent.core.sources.ExttoSource
import com.streamrelay.torrent.core.sources.SourceSearchManager
import com.streamrelay.torrent.core.sync.GistSyncManager
import com.streamrelay.torrent.core.telegram.TdLibTelegramClient
import com.streamrelay.torrent.core.telegram.TelegramClient
import com.streamrelay.torrent.core.telegram.TelegramLimits
import com.streamrelay.torrent.core.torrent.LibTorrentEngine
import com.streamrelay.torrent.core.torrent.TorrentEngine
import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.StreamRelayDatabase
import com.streamrelay.torrent.ui.MainViewModel
import com.streamrelay.torrent.ui.discover.DiscoverViewModel
import com.streamrelay.torrent.ui.library.LibraryViewModel
import com.streamrelay.torrent.ui.rss.RssViewModel
import java.io.File
import kotlinx.coroutines.flow.first
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val appModule = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            StreamRelayDatabase::class.java,
            StreamRelayDatabase.NAME
        )
            .addMigrations(
                StreamRelayDatabase.MIGRATION_1_2,
                StreamRelayDatabase.MIGRATION_2_3,
                StreamRelayDatabase.MIGRATION_3_4,
                StreamRelayDatabase.MIGRATION_4_5,
                StreamRelayDatabase.MIGRATION_5_6
            )
            .build()
    }
    single { get<StreamRelayDatabase>().torrentTaskDao() }
    single { get<StreamRelayDatabase>().channelDao() }
    single { get<StreamRelayDatabase>().audiobookDao() }
    single { get<StreamRelayDatabase>().bookmarkDao() }
    single { get<StreamRelayDatabase>().rssDao() }
    single { get<StreamRelayDatabase>().collectionDao() }
    single { get<StreamRelayDatabase>().listenEventDao() }
    single { get<StreamRelayDatabase>().listeningSessionDao() }
    single { AppPreferences(androidContext()) }

    single<TelegramClient> { TdLibTelegramClient(androidContext()) }
    single { SharedChunkCache() }
    single { LibTorrentEngine(stateDir = File(androidContext().filesDir, "libtorrent")) }
    single { LocalFileEngine() }
    single { SeedrClient() }
    single { SeedrEngine(seedrClient = get(), appPreferences = get()) }
    single {
        RoutingTorrentEngine(
            torrentEngine = get<LibTorrentEngine>(),
            seedrEngine = get<SeedrEngine>(),
            torrentTaskDao = get(),
            localFileEngine = get<LocalFileEngine>()
        )
    }
    single<TorrentEngine> { get<RoutingTorrentEngine>() }

    single {
        val telegram = get<TelegramClient>()
        val prefs = get<AppPreferences>()
        TorrentUploadCoordinator(
            torrentEngine = get(),
            telegramClient = telegram,
            torrentTaskDao = get(),
            limitsProvider = { runCatching { telegram.getLimits() }.getOrDefault(TelegramLimits.REGULAR) },
            maxConcurrentUploadsProvider = { prefs.prefs.first().uploadConcurrency }
        )
    }

    single { DiscoverRepository() }
    single { AudnexusClient() }
    single {
        val discover = get<DiscoverRepository>()
        BookCoverLookup(itunesSearch = { q, country -> discover.searchAudiobooks(q, country = country) })
    }
    single {
        BackupManager(
            audiobookDao = get(),
            bookmarkDao = get(),
            collectionDao = get(),
            rssDao = get(),
            listeningSessionDao = get(),
            appPreferences = get()
        )
    }
    single {
        GistSyncManager(
            audiobookDao = get(),
            bookmarkDao = get(),
            appPreferences = get(),
            listeningSessionDao = get()
        )
    }
    single {
        val prefs = get<AppPreferences>()
        ChannelLibrarySync(
            telegramClient = get(),
            audiobookDao = get(),
            bookCoverLookup = get(),
            countryProvider = { prefs.prefs.first().discoverCountry }
        )
    }
    single {
        PlayerController(
            context = androidContext(),
            audiobookDao = get(),
            appPreferences = get(),
            gistSyncManager = get()
        )
    }
    single { AudiobookBaySource() }
    single { ExttoSource() }
    single { SourceSearchManager(abbSource = get(), exttoSource = get(), appPreferences = get()) }
    single { RssRepository(rssDao = get()) }

    viewModelOf(::MainViewModel)
    viewModelOf(::DiscoverViewModel)
    viewModelOf(::LibraryViewModel)
    viewModelOf(::RssViewModel)
}
