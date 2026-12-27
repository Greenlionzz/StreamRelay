package com.streamrelay.torrent.di

import androidx.room.Room
import com.streamrelay.torrent.core.pipeline.TorrentUploadCoordinator
import com.streamrelay.torrent.core.telegram.TdLibTelegramClient
import com.streamrelay.torrent.core.telegram.TelegramClient
import com.streamrelay.torrent.core.telegram.TelegramLimits
import com.streamrelay.torrent.core.torrent.LibTorrentEngine
import com.streamrelay.torrent.core.torrent.TorrentEngine
import com.streamrelay.torrent.data.local.AppPreferences
import com.streamrelay.torrent.data.local.StreamRelayDatabase
import com.streamrelay.torrent.ui.MainViewModel
import java.io.File
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val appModule = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            StreamRelayDatabase::class.java,
            StreamRelayDatabase.NAME
        ).build()
    }
    single { get<StreamRelayDatabase>().torrentTaskDao() }
    single { get<StreamRelayDatabase>().channelDao() }
    single { AppPreferences(androidContext()) }

    single<TelegramClient> { TdLibTelegramClient(androidContext()) }
    single { LibTorrentEngine(stateDir = File(androidContext().filesDir, "libtorrent")) }
    single<TorrentEngine> { get<LibTorrentEngine>() }

    single {
        val telegram = get<TelegramClient>()
        TorrentUploadCoordinator(
            torrentEngine = get(),
            telegramClient = telegram,
            torrentTaskDao = get(),
            limitsProvider = { runCatching { telegram.getLimits() }.getOrDefault(TelegramLimits.REGULAR) }
        )
    }

    viewModelOf(::MainViewModel)
}
