package net.neet.zoom

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import android.graphics.Color
import dagger.hilt.android.AndroidEntryPoint
import net.neet.zoom.core.model.AlertTarget
import net.neet.zoom.ui.ZoomRoot

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val launchShortcut = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        consumeLaunch(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
        setContent {
            val shortcut by launchShortcut
            ZoomRoot(
                openShortcut = shortcut,
                onConsumedShortcut = { launchShortcut.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeLaunch(intent)
    }

    private fun consumeLaunch(intent: Intent?) {
        if (intent == null) return
        val shortcut = intent.getStringExtra(EXTRA_SHORTCUT).orEmpty().ifBlank {
            if (intent.getBooleanExtra(EXTRA_MEMBER_DAY, false)) SHORTCUT_MEMBER_DAY else ""
        }
        if (shortcut.isBlank()) return
        launchShortcut.value = shortcut
        intent.removeExtra(EXTRA_SHORTCUT)
        intent.removeExtra(EXTRA_MEMBER_DAY)
    }

    companion object {
        const val EXTRA_MEMBER_DAY = "open_member_day"
        const val EXTRA_SHORTCUT = "shortcut"
        const val SHORTCUT_LOCK = "lock"
        const val SHORTCUT_UNLOCK = "unlock"
        const val SHORTCUT_SEARCH = "search"
        const val SHORTCUT_CLIMATE = "climate"
        const val SHORTCUT_MEMBER_DAY = "member_day"
        const val SHORTCUT_HOME = "home"
        const val SHORTCUT_ENERGY = "energy"
        const val SHORTCUT_GUARD = "guard"

        fun launchMemberDay(context: Context): Intent =
            shortcutIntent(context, SHORTCUT_MEMBER_DAY)

        fun launchTarget(context: Context, target: AlertTarget): Intent = shortcutIntent(
            context,
            when (target) {
                AlertTarget.Home -> SHORTCUT_HOME
                AlertTarget.Energy -> SHORTCUT_ENERGY
                AlertTarget.Guard -> SHORTCUT_GUARD
            },
        )

        fun shortcutIntent(context: Context, action: String): Intent =
            Intent(context, MainActivity::class.java)
                .setAction("net.neet.zoom.SHORTCUT")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_SHORTCUT, action)
    }
}
