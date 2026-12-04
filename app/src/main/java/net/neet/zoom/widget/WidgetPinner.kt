package net.neet.zoom.widget

import android.app.Activity
import android.app.AppOpsManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 「添加到桌面」。
 *
 * `requestPinAppWidget` 返回 true 只代表系统收下了请求，不代表桌面会弹确认框：
 * 小米 / 红米的 HyperOS 上 zoom 没开「桌面快捷方式」（MIUI 私有 app-op 10017）时，
 * 请求被静默丢掉，什么都不会发生。所以这里：
 * - 发之前先查这个权限，没开就直接走 [State.NeedPermission]，引导去开；
 * - 发的时候带一个成功回调，回调到了才算 [State.Added]；
 * - 桌面一直没把窗口焦点抢走，就算 [State.NoResponse]（请求被吞了）；
 * - 焦点被拿走过（确认框弹出来了）、回到 App 一会儿还没回调，就算 [State.Cancelled]（用户点了取消）。
 *
 * 焦点由弹窗喂进来（[onWindowFocus]），这里不挂 Activity 生命周期。
 */
object WidgetPinner {
    sealed interface State {
        data object Idle : State

        /** MIUI「桌面快捷方式」没开，发了也白发。 */
        data class NeedPermission(val wide: Boolean) : State

        /** 请求已发出，等桌面弹的确认框。 */
        data class Waiting(val wide: Boolean) : State

        data class Added(val wide: Boolean) : State

        /** 桌面没反应：确认框都没弹，请求被系统拦了。 */
        data class NoResponse(val wide: Boolean) : State

        /** 确认框弹过，但没等到「已添加」：多半是用户点了取消。权限没问题，不用再引导去开。 */
        data class Cancelled(val wide: Boolean) : State

        /** 桌面不支持一键添加，只能手动。 */
        data class Unsupported(val wide: Boolean) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watch: Job? = null

    /** 发出请求后 App 窗口有没有失去过焦点（桌面的确认框会把焦点拿走）。 */
    private var leftApp = false

    /** 小米系（MIUI / HyperOS）：只有它们有「桌面快捷方式」这个权限。 */
    val isMiui: Boolean by lazy {
        prop("ro.miui.ui.version.name").isNotBlank() ||
            prop("ro.mi.os.version.name").isNotBlank() ||
            Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")
    }

    /**
     * 「桌面快捷方式」开没开。非小米系、或者反射拿不到（系统改了接口）都返回 null，按「不知道」处理、照常发请求。
     */
    fun shortcutOpAllowed(context: Context): Boolean? {
        if (!isMiui) return null
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return null
        return runCatching {
            val check = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java,
            )
            check.invoke(ops, OP_INSTALL_SHORTCUT, Process.myUid(), context.packageName) as Int ==
                AppOpsManager.MODE_ALLOWED
        }.onFailure { Log.w(TAG, "查不到 MIUI 桌面快捷方式权限", it) }.getOrNull()
    }

    /** 发起添加，返回发起之后的状态（同时写进 [state]）。 */
    fun request(context: Context, wide: Boolean): State {
        watch?.cancel()
        val manager = AppWidgetManager.getInstance(context)
        if (manager == null || !manager.isRequestPinAppWidgetSupported) {
            return set(State.Unsupported(wide))
        }
        if (shortcutOpAllowed(context) == false) return set(State.NeedPermission(wide))

        val provider = ComponentName(
            context,
            if (wide) ZoomWidgetWide::class.java else ZoomWidgetSmall::class.java,
        )
        // 系统要往回调里塞 appWidgetId，S 起必须 MUTABLE；目标是显式的自家接收器，不怕被改写。
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val callback = PendingIntent.getBroadcast(
            context,
            if (wide) 1 else 0,
            Intent(context, WidgetPinnedReceiver::class.java).putExtra(EXTRA_WIDE, wide),
            PendingIntent.FLAG_UPDATE_CURRENT or mutable,
        )
        val accepted = runCatching { manager.requestPinAppWidget(provider, null, callback) }
            .onFailure { Log.w(TAG, "requestPinAppWidget 失败", it) }
            .getOrDefault(false)
        if (!accepted) return set(if (isMiui) State.NoResponse(wide) else State.Unsupported(wide))

        leftApp = false
        set(State.Waiting(wide))
        // 桌面真接了请求会弹确认框、把焦点拿走；一直没动静就是被吞了。
        watch = main.launch {
            delay(QUIET_MS)
            if (!leftApp) giveUp()
        }
        return _state.value
    }

    /**
     * 弹窗把 App 窗口的焦点变化转进来。
     * - 等待中：失焦 = 确认框出来了；回到前台后再等 [SETTLE_MS] 收回调，收不到就算取消了。
     * - 缺权限：从权限页回来发现已经开了，就接着把刚才那次添加发出去。
     */
    fun onWindowFocus(context: Context, focused: Boolean) {
        when (val s = _state.value) {
            is State.Waiting -> {
                if (!focused) {
                    leftApp = true
                    watch?.cancel()
                } else if (leftApp) {
                    watch?.cancel()
                    watch = main.launch {
                        delay(SETTLE_MS)
                        (_state.value as? State.Waiting)?.let { _state.value = State.Cancelled(it.wide) }
                    }
                }
            }
            is State.NeedPermission -> if (focused && shortcutOpAllowed(context) == true) request(context, s.wide)
            else -> Unit
        }
    }

    /** 弹窗关掉时清掉，下次打开从头来。 */
    fun reset() {
        watch?.cancel()
        _state.value = State.Idle
    }

    /**
     * 打开 MIUI 的应用权限页（「桌面快捷方式」就在里面），打不开退回系统的应用信息页。
     */
    fun openPermissionEditor(context: Context) {
        val pkg = context.packageName
        val candidates = listOf(
            Intent("miui.intent.action.APP_PERM_EDITOR")
                .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                .putExtra("extra_pkgname", pkg),
            Intent("miui.intent.action.APP_PERM_EDITOR")
                .setPackage("com.miui.securitycenter")
                .putExtra("extra_pkgname", pkg),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)),
        )
        for (intent in candidates) {
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching { context.startActivity(intent) }
                .onFailure { Log.w(TAG, "打不开 ${intent.component ?: intent.action}", it) }
                .isSuccess
            if (ok) return
        }
    }

    internal fun onPinned(wide: Boolean) {
        watch?.cancel()
        _state.value = State.Added(wide)
    }

    private fun giveUp() {
        (_state.value as? State.Waiting)?.let { _state.value = State.NoResponse(it.wide) }
    }

    private fun set(s: State): State {
        _state.value = s
        return s
    }

    private fun prop(key: String): String = runCatching {
        Class.forName("android.os.SystemProperties")
            .getMethod("get", String::class.java)
            .invoke(null, key) as? String
    }.getOrNull().orEmpty()

    /** MIUI 私有 app-op：桌面快捷方式（也管小组件 pin 请求）。 */
    private const val OP_INSTALL_SHORTCUT = 10017
    private const val QUIET_MS = 2_000L
    private const val SETTLE_MS = 1_500L
    internal const val EXTRA_WIDE = "wide"
    private const val TAG = "WidgetPinner"
}

/** `requestPinAppWidget` 的成功回调：桌面真把小组件放上去了才会来。 */
class WidgetPinnedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val wide = intent.getBooleanExtra(WidgetPinner.EXTRA_WIDE, false)
        Log.i("WidgetPinner", "桌面已添加 wide=$wide id=${intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)}")
        WidgetPinner.onPinned(wide)
    }
}
