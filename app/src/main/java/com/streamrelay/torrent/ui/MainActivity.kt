package com.streamrelay.torrent.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.streamrelay.torrent.ui.discover.DiscoverViewModel
import com.streamrelay.torrent.ui.library.LibraryViewModel
import com.streamrelay.torrent.ui.rss.RssViewModel
import com.streamrelay.torrent.ui.theme.StreamRelayTheme
import org.koin.androidx.viewmodel.ext.android.viewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModel()
    private val discoverViewModel: DiscoverViewModel by viewModel()
    private val libraryViewModel: LibraryViewModel by viewModel()
    private val rssViewModel: RssViewModel by viewModel()

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        handleIntent(intent)

        setContent {
            StreamRelayTheme {
                StreamRelayAppNav(
                    mainViewModel = viewModel,
                    discoverViewModel = discoverViewModel,
                    libraryViewModel = libraryViewModel,
                    rssViewModel = rssViewModel
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onAppResumed()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: return
        when (data.scheme?.lowercase()) {
            "magnet" -> viewModel.onIncomingMagnet(data.toString())
            "content", "file" -> {
                if (intent.type == "application/x-bittorrent" ||
                    data.toString().endsWith(".torrent", ignoreCase = true)
                ) {
                    viewModel.onIncomingTorrentUri(data)
                }
            }
        }
    }
}
