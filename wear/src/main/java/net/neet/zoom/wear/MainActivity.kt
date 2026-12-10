package net.neet.zoom.wear

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dagger.hilt.android.AndroidEntryPoint
import net.neet.zoom.wear.ui.WatchRoot
import net.neet.zoom.wear.ui.WatchTheme
import net.neet.zoom.wear.ui.WatchViewModel

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        PreviewSeed.run(applicationContext, intent)
        super.onCreate(savedInstanceState)
        setContent {
            val viewModel: WatchViewModel = viewModel()
            val theme by viewModel.theme.collectAsStateWithLifecycle()
            val accent by viewModel.accent.collectAsStateWithLifecycle()
            WatchTheme(theme, accent) { WatchRoot(viewModel) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        PreviewSeed.run(applicationContext, intent)
    }
}
