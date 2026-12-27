package com.streamrelay.torrent

import android.app.Application
import com.streamrelay.torrent.core.logging.CrashLogger
import com.streamrelay.torrent.core.torrent.LibTorrentEngine
import com.streamrelay.torrent.di.appModule
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class StreamRelayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        startKoin {
            androidContext(this@StreamRelayApp)
            modules(appModule)
        }
        get<LibTorrentEngine>().warmUp()
    }
}
