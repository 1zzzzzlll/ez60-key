package net.neet.zoom.wear.tile

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ActionBuilders.LaunchAction
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import net.neet.zoom.wear.MainActivity
import net.neet.zoom.wear.R

internal enum class CarTileAction(
    val id: String,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    val page: Int,
) {
    Door("door", R.string.tile_action_door, R.drawable.ic_tile_lock, 0),
    Unlock("unlock", R.string.tile_action_unlock, R.drawable.ic_tile_unlock, 0),
    Lock("lock", R.string.tile_action_lock, R.drawable.ic_tile_lock, 0),
    Climate("climate", R.string.tile_action_climate, R.drawable.ic_tile_climate, 1),
    Cooler("cooler", R.string.tile_action_cooler, R.drawable.ic_tile_minus, 1),
    Warmer("warmer", R.string.tile_action_warmer, R.drawable.ic_tile_plus, 1),
    Find("find", R.string.tile_action_find, R.drawable.ic_tile_find, 2),
    Trunk("trunk", R.string.tile_action_trunk, R.drawable.ic_tile_trunk, 2),
    Sentry("sentry", R.string.tile_action_sentry, R.drawable.ic_tile_sentry, 2),
    ;

    val needsStatus: Boolean get() = this != Unlock && this != Lock && this != Find
}

/** Wear OS 3 的 LaunchAction 只能打开导出的 Activity。只有系统 Tile 能拿到各按钮的随机凭据。 */
@Singleton
class CarTileLinks @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences("car_tile_links", Context.MODE_PRIVATE)

    internal fun launchAction(action: CarTileAction): LaunchAction {
        val token = prefs.getString(action.id, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(action.id, it).apply()
        }
        return ActionBuilders.launchAction(
            ComponentName(context, MainActivity::class.java),
            mapOf(
                EXTRA_ACTION to ActionBuilders.stringExtra(action.id),
                EXTRA_TOKEN to ActionBuilders.stringExtra(token),
            ),
        )
    }

    internal fun consume(intent: Intent): CarTileAction? {
        val id = intent.getStringExtra(EXTRA_ACTION)
        val received = intent.getStringExtra(EXTRA_TOKEN)
        intent.removeExtra(EXTRA_ACTION)
        intent.removeExtra(EXTRA_TOKEN)
        val action = CarTileAction.entries.firstOrNull { it.id == id } ?: return null
        val expected = prefs.getString(action.id, null) ?: return null
        return action.takeIf {
            received != null && MessageDigest.isEqual(expected.toByteArray(), received.toByteArray())
        }
    }

    private companion object {
        const val EXTRA_ACTION = "net.neet.zoom.tile.ACTION"
        const val EXTRA_TOKEN = "net.neet.zoom.tile.TOKEN"
    }
}
