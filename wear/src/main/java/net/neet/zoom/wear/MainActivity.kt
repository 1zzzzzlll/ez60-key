package net.neet.zoom.wear

import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import net.neet.zoom.wear.tile.CarTileAction
import net.neet.zoom.wear.tile.CarTileLinks
import net.neet.zoom.wear.ui.WatchRoot
import net.neet.zoom.wear.ui.WatchTheme
import net.neet.zoom.wear.ui.WatchViewModel

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var tileLinks: CarTileLinks
    private val viewModel: WatchViewModel by viewModels()
    private var tileAction: CarTileAction? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        PreviewSeed.run(applicationContext, intent)
        super.onCreate(savedInstanceState)
        val action = tileLinks.consume(intent)
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            tileAction = action
        }
        setContent {
            val theme by viewModel.theme.collectAsStateWithLifecycle()
            val accent by viewModel.accent.collectAsStateWithLifecycle()
            WatchTheme(theme, accent) { WatchRoot(viewModel) }
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        dispatchTileAction()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        PreviewSeed.run(applicationContext, intent)
        val action = tileLinks.consume(intent)
        tileAction = action.takeIf { intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 }
        setIntent(intent)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) dispatchTileAction()
    }

    private fun dispatchTileAction() {
        val action = tileAction ?: return
        tileAction = null
        if (getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false) {
            viewModel.onTileAction(action)
        }
    }
}
