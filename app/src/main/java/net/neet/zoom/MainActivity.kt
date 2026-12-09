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
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.ui.ZoomRoot

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val launchShortcut = mutableStateOf<String?>(null)
    private val launchWidgetCmd = mutableStateOf<ControlRequest?>(null)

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
            val widgetCmd by launchWidgetCmd
            ZoomRoot(
                openShortcut = shortcut,
                onConsumedShortcut = { launchShortcut.value = null },
                pendingWidgetCmd = widgetCmd,
                onConsumedWidgetCmd = { launchWidgetCmd.value = null },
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
        val widgetCmdRaw = intent.getStringExtra(EXTRA_WIDGET_CMD).orEmpty()
        if (widgetCmdRaw.isNotBlank()) {
            val cmd = ControlCmd.entries.firstOrNull { it.name == widgetCmdRaw }
            if (cmd != null) {
                val bundle = intent.getBundleExtra(EXTRA_WIDGET_ARGS)
                val args = bundle?.keySet()?.associateWith { bundle.getString(it).orEmpty() }.orEmpty()
                launchWidgetCmd.value = ControlRequest(cmd, args)
            }
            intent.removeExtra(EXTRA_WIDGET_CMD)
            intent.removeExtra(EXTRA_WIDGET_ARGS)
        }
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
        const val EXTRA_WIDGET_CMD = "widget_cmd"
        const val EXTRA_WIDGET_ARGS = "widget_args"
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

        fun widgetCommandIntent(context: Context, request: ControlRequest): Intent =
            Intent(context, MainActivity::class.java)
                .setAction("net.neet.zoom.WIDGET_CMD")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_WIDGET_CMD, request.cmd.name)
                .apply {
                    if (request.args.isNotEmpty()) {
                        putExtra(
                            EXTRA_WIDGET_ARGS,
                            Bundle().apply { request.args.forEach { (k, v) -> putString(k, v) } },
                        )
                    }
                }
    }
}
