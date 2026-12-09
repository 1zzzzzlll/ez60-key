package net.neet.zoom.widget

import android.app.KeyguardManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.neet.zoom.MainActivity
import net.neet.zoom.R
import net.neet.zoom.core.auth.SessionStore
import net.neet.zoom.core.auth.VehicleRepository
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.common.friendlyMessage
import net.neet.zoom.core.control.CloudControlImpl
import net.neet.zoom.core.control.VehicleController
import net.neet.zoom.core.model.ControlChannel
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.WidgetButton
import net.neet.zoom.core.model.resolveRequest
import javax.inject.Inject

/** 2×2：只读车况 + 刷新。 */
class ZoomWidgetSmall : ZoomWidgetBase() {
    override val wide = false
}

/** 4×2：车况 + 自定义快捷控车按钮。 */
class ZoomWidgetWide : ZoomWidgetBase() {
    override val wide = true
}

/**
 * 小组件优先读 [WidgetSnapshot] 渲染；`onUpdate` 仅异步静默读取云端车况缓存（不发 `UpCarCondition`），
 * 避免系统 30 分钟一次的定时刷新把休眠中的车辆唤醒。真正向车辆请求只在用户点「刷新」时发生。
 */
abstract class ZoomWidgetBase : AppWidgetProvider() {
    abstract val wide: Boolean

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = renderWidget(context, wide)
        ids.forEach { id -> manager.updateAppWidget(id, views) }
        syncWidgetShadowAsync(context, goAsync())
    }
}

private val shadowScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val shadowMutex = Mutex()
@Volatile
private var lastShadowSyncAt = 0L
private const val SHADOW_SYNC_DEBOUNCE_MS = 15_000L

private fun syncWidgetShadowAsync(context: Context, pending: BroadcastReceiver.PendingResult) {
    val appCtx = context.applicationContext
    shadowScope.launch {
        try {
            val deps = runCatching { widgetDeps(appCtx) }.getOrNull() ?: return@launch
            val session = deps.sessions().current() ?: return@launch
            if (!session.iovReady) return@launch
            shadowMutex.withLock {
                val now = System.currentTimeMillis()
                if (now - lastShadowSyncAt < SHADOW_SYNC_DEBOUNCE_MS) return@withLock
                val r = withTimeoutOrNull(5_000L) { deps.vehicleRepo().refresh() }
                if (r is Outcome.Ok) {
                    lastShadowSyncAt = System.currentTimeMillis()
                    val cur = WidgetSnapshot.read(appCtx)
                    val remote = r.value.toWidgetData(plate = session.plate, signedIn = true)
                    WidgetSnapshot.write(appCtx, WidgetSnapshot.mergeRemoteWithOptimistic(cur, remote))
                    refreshWidgets(appCtx)
                }
            }
        } finally {
            pending.finish()
        }
    }
}

/**
 * 桌面小组件按钮点击处理（`exported=false`）。
 *
 * 与 [ZoomWidgetBase] 拆开的原因：
 * - `AppWidgetProvider` 必须 `exported=true` 才能稳定收到系统/桌面的 `APPWIDGET_UPDATE`；
 * - 实际控车广播留在未导出的接收器里，只接受本应用发出的 PendingIntent。
 */
@AndroidEntryPoint
class ZoomWidgetActionReceiver : BroadcastReceiver() {
    @Inject lateinit var vehicleRepo: VehicleRepository

    @Inject lateinit var controller: VehicleController

    @Inject lateinit var sessions: SessionStore

    override fun onReceive(context: Context, intent: Intent) {
        val wide = intent.getBooleanExtra(EXTRA_WIDE, true)
        when (intent.action) {
            ACTION_REFRESH -> handleRefresh(context, wide)
            ACTION_BUTTON -> handleButton(context, intent, wide)
            ACTION_CMD -> handleLegacyCommand(context, wide, intent.getStringExtra(EXTRA_CMD))
        }
    }

    private fun handleRefresh(context: Context, wide: Boolean) {
        Diag.i("widget", "tap refresh wide=$wide")
        val session = sessions.current()
        if (session == null || !session.iovReady) {
            openApp(context)
            return
        }
        markWidgetBusy(context, wide, R.id.widget_refresh, "同步中…")
        val pending = goAsync()
        scope.launch {
            var refreshOk = false
            try {
                // 和下拉刷新一样：先让车主动上传，再读。车睡着就只更新缓存里的旧值。
                controller.submitSilent(ControlRequest(ControlCmd.UpCarCondition), timeoutMs = 4_000)
                when (val r = vehicleRepo.refresh()) {
                    is Outcome.Ok -> {
                        refreshOk = true
                        val cur = WidgetSnapshot.read(context)
                        val remote = r.value.toWidgetData(plate = session.plate, signedIn = true)
                        WidgetSnapshot.write(context, WidgetSnapshot.mergeRemoteWithOptimistic(cur, remote))
                    }
                    is Outcome.Err -> {
                        Diag.w("widget", "refresh err ${r.message}")
                        showToast(context, "刷新失败：${friendlyMessage(r.message)}")
                    }
                }
                refreshWidgets(context)
            } finally {
                pending.finish()
            }
            if (refreshOk) {
                scheduleSettledRefresh(context.applicationContext, delayMs = 6_000L)
            }
        }
    }

    private fun handleButton(context: Context, intent: Intent, wide: Boolean) {
        val button = WidgetButton.fromKey(intent.getStringExtra(EXTRA_BUTTON)) ?: return
        val slotIndex = intent.getIntExtra(EXTRA_SLOT, -1)
        val renderedKnown = intent.getBooleanExtra(EXTRA_RENDERED_KNOWN, false)
        val renderedCmdName = intent.getStringExtra(EXTRA_RENDERED_CMD)
        val renderedStateArg = intent.getStringExtra(EXTRA_RENDERED_STATE).orEmpty()
        val iconId = widgetSlotIconId(slotIndex)
        Diag.i("widget", "tap btn=${button.key} slot=$slotIndex")

        val session = sessions.current()
        if (session == null || !session.iovReady) {
            openApp(context)
            return
        }

        var cur = WidgetSnapshot.read(context)
        if (renderedKnown) {
            val renderedCmd = ControlCmd.entries.firstOrNull { it.name == renderedCmdName }
            if (renderedCmd != null && renderedCmd.opensCar && isDeviceLocked(context)) {
                postToast(context, "请先解锁手机")
                openApp(context, button.resolveRequest(cur.toVehicleState()))
                return
            }
        }

        val pending = goAsync()
        scope.launch {
            var shouldSettle = false
            try {
                val now = System.currentTimeMillis()
                if (button.stateful &&
                    now >= cur.optimisticUntil &&
                    (!cur.known || now - cur.updatedAt > STATE_VERIFY_STALE_MS)
                ) {
                    markWidgetBusy(context, wide, iconId, "获取状态…")
                    val fresh = withTimeoutOrNull(2_500L) { vehicleRepo.refresh() }
                    if (fresh is Outcome.Ok) {
                        val freshData = fresh.value.toWidgetData(plate = session.plate, signedIn = true)
                        WidgetSnapshot.write(context, freshData)
                        cur = freshData
                        val freshReq = button.resolveRequest(freshData.toVehicleState())
                        if (renderedKnown && !renderedCmdName.isNullOrBlank() &&
                            intentChanged(freshReq, renderedCmdName, renderedStateArg)
                        ) {
                            refreshWidgets(context)
                            val msg = when (button) {
                                WidgetButton.LockToggle ->
                                    if (freshData.locked) "车辆已锁车，已同步最新状态" else "车辆未锁车，已同步最新状态"
                                else -> "状态已变更，已同步最新车况"
                            }
                            Diag.i("widget", "skip ${button.key}: state already changed")
                            showToast(context, msg)
                            return@launch
                        }
                    } else {
                        Diag.w("widget", "verify state fallback cache for ${button.key}")
                    }
                }

                val request = button.resolveRequest(cur.toVehicleState())
                if (request.cmd.opensCar && isDeviceLocked(context)) {
                    refreshWidgets(context)
                    showToast(context, "请先解锁手机")
                    openApp(context, request)
                    return@launch
                }

                markWidgetBusy(context, wide, iconId, "${request.cmd.label}中…")
                when (
                    val r = controller.submitQuick(request, onWaiting = {
                        markWidgetBusy(context, wide, iconId, "等待上条…")
                        showToast(context, "上一条指令未完成，等待后自动执行「${request.cmd.label}」")
                    })
                ) {
                    is Outcome.Ok -> {
                        val channel = r.value
                        WidgetSnapshot.write(context, cur.applyOptimistic(request))
                        refreshWidgets(context)
                        val tip = if (channel == ControlChannel.Ble) {
                            "${request.cmd.label}成功（近车蓝牙）"
                        } else {
                            "${request.cmd.label}已下发"
                        }
                        showToast(context, tip)
                        shouldSettle = true
                    }
                    is Outcome.Err -> handleControlError(context, wide, request, r)
                }
            } finally {
                pending.finish()
            }
            if (shouldSettle) {
                scheduleSettledRefresh(context.applicationContext, delayMs = 7_000L)
            }
        }
    }

    /** 兼容旧版桌面保留未更新的 `ACTION_CMD` 广播。 */
    private fun handleLegacyCommand(context: Context, wide: Boolean, raw: String?) {
        val cmd = ControlCmd.entries.firstOrNull { it.name == raw } ?: return
        val session = sessions.current()
        if (session == null || !session.iovReady) {
            openApp(context)
            return
        }
        val request = ControlRequest(cmd)
        if (cmd.opensCar && isDeviceLocked(context)) {
            postToast(context, "请先解锁手机")
            openApp(context, request)
            return
        }
        val pending = goAsync()
        scope.launch {
            try {
                when (val r = controller.submitQuick(request)) {
                    is Outcome.Ok -> {
                        val cur = WidgetSnapshot.read(context)
                        WidgetSnapshot.write(context, cur.applyOptimistic(request))
                        refreshWidgets(context)
                        showToast(context, "${cmd.label}已下发")
                    }
                    is Outcome.Err -> handleControlError(context, wide, request, r)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handleControlError(
        context: Context,
        wide: Boolean,
        request: ControlRequest,
        err: Outcome.Err,
    ) {
        when (err.message) {
            CloudControlImpl.PIN_REQUIRED -> {
                refreshWidgets(context)
                markWidgetBusy(context, wide, null, "需输 PIN · 点此打开")
                showToast(context, "需要控车 PIN，正在打开 zoom")
                openApp(context, request)
            }
            CloudControlImpl.SMS_REQUIRED -> {
                refreshWidgets(context)
                markWidgetBusy(context, wide, null, "需短信验证")
                showToast(context, "需要短信验证，正在打开 zoom")
                openApp(context, request)
            }
            else -> {
                refreshWidgets(context)
                showToast(context, "${request.cmd.label}失败：${friendlyMessage(err.message)}")
            }
        }
    }

    private fun scheduleSettledRefresh(appContext: Context, delayMs: Long) {
        scope.launch {
            delay(delayMs)
            val s = sessions.current() ?: return@launch
            if (!s.iovReady) return@launch
            val settled = withTimeoutOrNull(5_000L) { vehicleRepo.refresh() } as? Outcome.Ok ?: return@launch
            val cur = WidgetSnapshot.read(appContext)
            val remote = settled.value.toWidgetData(plate = s.plate, signedIn = true)
            WidgetSnapshot.write(appContext, WidgetSnapshot.mergeRemoteWithOptimistic(cur, remote))
            refreshWidgets(appContext)
        }
    }

    private fun intentChanged(freshReq: ControlRequest, renderedCmdName: String, renderedStateArg: String): Boolean {
        val freshStateArg = (freshReq.args["frontDefrostStatus"]
            ?: freshReq.args["openOrClose"]
            ?: freshReq.args["sendSentryModeSwitchSts"]).orEmpty()
        return freshReq.cmd.name != renderedCmdName || freshStateArg != renderedStateArg
    }

    private fun isDeviceLocked(context: Context): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true

    private fun openApp(context: Context, request: ControlRequest? = null) {
        val intent = if (request != null) {
            MainActivity.widgetCommandIntent(context, request).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { Diag.w("widget", "openApp blocked: ${it.message}") }
    }

    private fun postToast(context: Context, message: String) {
        runCatching { Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show() }
    }

    private suspend fun showToast(context: Context, message: String) {
        withContext(Dispatchers.Main.immediate) {
            postToast(context, message)
        }
    }

    internal companion object {
        const val ACTION_REFRESH = "net.neet.zoom.widget.REFRESH"
        const val ACTION_BUTTON = "net.neet.zoom.widget.BUTTON"
        const val ACTION_CMD = "net.neet.zoom.widget.CMD"
        const val EXTRA_CMD = "cmd"
        const val EXTRA_WIDE = "wide"
        const val EXTRA_SLOT = "slot"
        const val EXTRA_BUTTON = "button"
        const val EXTRA_RENDERED_KNOWN = "rendered_known"
        const val EXTRA_RENDERED_CMD = "rendered_cmd"
        const val EXTRA_RENDERED_STATE = "rendered_state"

        private const val STATE_VERIFY_STALE_MS = 5_000L

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** 会让车「开起来」或拔掉充电枪的操作：锁屏时不允许直接从小组件下发。 */
private val ControlCmd.opensCar: Boolean
    get() = this == ControlCmd.UnLockDoor ||
        this == ControlCmd.OpenTrunk ||
        this == ControlCmd.OpenWindow ||
        this == ControlCmd.WindowSlit ||
        this == ControlCmd.StartEngine ||
        this == ControlCmd.UnlockKeyDriving ||
        this == ControlCmd.UnlockChargingGun

/** App 拉到新车况后同步给桌面：写缓存，再按缓存重绘。 */
fun pushWidgetSnapshot(context: Context, data: WidgetSnapshot.Data) {
    WidgetSnapshot.write(context, data)
    refreshWidgets(context)
}
