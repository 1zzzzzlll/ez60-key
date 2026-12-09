package net.neet.zoom.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import net.neet.zoom.core.model.LauncherIcon

/**
 * 通过 activity-alias 免重启切换桌面图标（「光刃 Z」4 套配色）。
 * 在 debug 与 release 下通过 `context.packageName` 自动适配 `.dev` 后缀。
 */
fun applyLauncherIcon(context: Context, target: LauncherIcon) {
    val pm = context.packageManager
    val pkg = context.packageName
    runCatching {
        pm.setComponentEnabledSetting(
            ComponentName(pkg, target.aliasClass),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        LauncherIcon.entries.filter { it != target }.forEach { other ->
            pm.setComponentEnabledSetting(
                ComponentName(pkg, other.aliasClass),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
}
