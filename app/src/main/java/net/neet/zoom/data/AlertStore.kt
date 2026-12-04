package net.neet.zoom.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.neet.zoom.MainActivity
import net.neet.zoom.R
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.model.AlertItem
import net.neet.zoom.core.model.AlertRule
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.core.model.evaluateAlerts
import net.neet.zoom.core.model.resolvedAlerts
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 提醒是本地规则：拿两次轮询的车况做差，命中就落一条记录并发通知。
 * 没有 MQTT 常驻，App 不在前台就收不到——这点在提醒页写清楚，别让用户以为是后台推送。
 *
 * 通知栏里的每条都对应一个「还没解决」的车况。每次拉到车况都会用 [resolvedAlerts]
 * 把已经好了的撤掉（哨兵重新开了、车锁上了……），轮询停了也有 [timeoutFor] 兜底，
 * 不会让一条几小时前的「哨兵退出了」一直挂着。
 */
@Singleton
class AlertStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences("zoom_alerts", Context.MODE_PRIVATE)
    private val _items = MutableStateFlow(readItems())
    val items: StateFlow<List<AlertItem>> = _items.asStateFlow()
    private val _enabled = MutableStateFlow(readEnabled())
    val enabled: StateFlow<Set<AlertRule>> = _enabled.asStateFlow()

    init {
        ensureChannel()
    }

    fun setRule(rule: AlertRule, on: Boolean) {
        val next = if (on) _enabled.value + rule else _enabled.value - rule
        _enabled.value = next
        prefs.edit().putString(KEY_RULES, next.joinToString(",") { it.name }).apply()
        if (!on) withdraw(rule)
    }

    fun clear() {
        _items.value = emptyList()
        prefs.edit().remove(KEY_ITEMS).apply()
        withdrawAll()
    }

    /** 换账号、退出登录：上一台车的提醒不能留在通知栏里。 */
    fun withdrawAll() = AlertRule.entries.forEach(::withdraw)

    /**
     * 返回这轮新增的提醒，交给调用方决定要不要顺手 toast。
     * [gapMs] 见 [evaluateAlerts]。
     */
    fun ingest(prev: VehicleSnapshot, next: VehicleSnapshot, gapMs: Long): List<AlertItem> {
        val resolved = resolvedAlerts(next)
        resolved.forEach(::withdraw)
        // 两次轮询隔得久时，「充电停了」和「枪也拔了」会同一轮出现，前者已经没意义。
        val hits = evaluateAlerts(prev, next, gapMs).filter { it.rule in _enabled.value && it.rule !in resolved }
        if (hits.isEmpty()) return emptyList()
        val stamped = hits.map { it.copy(at = stamp()) }
        // 同一条规则 10 分钟内不重复打扰，否则轮询会把同一状态反复报出来。
        val now = System.currentTimeMillis()
        val fresh = stamped.filter { hit ->
            val last = prefs.getLong(KEY_LAST + hit.rule.name, 0L)
            now - last > QUIET_MS
        }
        if (fresh.isEmpty()) return emptyList()
        prefs.edit().apply {
            fresh.forEach { putLong(KEY_LAST + it.rule.name, now) }
        }.apply()
        _items.value = (fresh + _items.value).take(MAX_ITEMS)
        writeItems(_items.value)
        fresh.forEach(::notify)
        return fresh
    }

    private fun notify(item: AlertItem) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val open = PendingIntent.getActivity(
            context,
            idOf(item.rule),
            MainActivity.launchTarget(context, item.rule.target),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(iconFor(item.rule))
            .setContentTitle(item.title)
            .setContentText(item.body)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(timeoutFor(item.rule))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(idOf(item.rule), n)
        }
    }

    private fun withdraw(rule: AlertRule) {
        runCatching { NotificationManagerCompat.from(context).cancel(idOf(rule)) }
            .onFailure { Diag.w("alert", "withdraw ${rule.name} failed ${it.javaClass.simpleName}") }
    }

    private fun idOf(rule: AlertRule): Int = rule.ordinal + 1000

    @DrawableRes
    private fun iconFor(rule: AlertRule): Int = when (rule) {
        AlertRule.LockedWithWindowOpen, AlertRule.LeftUnlocked -> R.drawable.ic_notify_lock
        AlertRule.ChargeDone, AlertRule.GunUnplugged -> R.drawable.ic_notify_charge
        AlertRule.LowBattery -> R.drawable.ic_notify_battery
        AlertRule.SentryTriggered -> R.drawable.ic_notify_shield
    }

    /** 轮询停了就没人来撤，按这类事情多久后大概率已经不成立来定。 */
    private fun timeoutFor(rule: AlertRule): Long = when (rule) {
        AlertRule.GunUnplugged -> HOUR
        AlertRule.LockedWithWindowOpen, AlertRule.LeftUnlocked, AlertRule.SentryTriggered -> 6 * HOUR
        AlertRule.ChargeDone, AlertRule.LowBattery -> 12 * HOUR
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL, "车辆提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "锁车、充电、低电量等本地提醒"
            },
        )
    }

    /** 从镜像补回数据后重新读一遍盘，见 [SettingsMirror]。 */
    fun reload() {
        _items.value = readItems()
        _enabled.value = readEnabled()
    }

    private fun readEnabled(): Set<AlertRule> {
        val raw = prefs.getString(KEY_RULES, null) ?: return AlertRule.entries.toSet()
        if (raw.isBlank()) return emptySet()
        return raw.split(',').mapNotNull { id -> AlertRule.entries.firstOrNull { it.name == id } }.toSet()
    }

    private fun readItems(): List<AlertItem> = runCatching {
        val arr = JSONArray(prefs.getString(KEY_ITEMS, "[]"))
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val rule = AlertRule.entries.firstOrNull { it.name == o.optString("rule") } ?: return@mapNotNull null
            AlertItem(rule, o.optString("title"), o.optString("body"), o.optString("at"))
        }
    }.getOrDefault(emptyList())

    private fun writeItems(items: List<AlertItem>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(
                JSONObject()
                    .put("rule", it.rule.name)
                    .put("title", it.title)
                    .put("body", it.body)
                    .put("at", it.at),
            )
        }
        prefs.edit().putString(KEY_ITEMS, arr.toString()).apply()
    }

    private fun stamp(): String = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())

    private companion object {
        const val CHANNEL = "zoom_alerts"
        const val KEY_ITEMS = "items"
        const val KEY_RULES = "rules"
        const val KEY_LAST = "last_"
        const val MAX_ITEMS = 50
        const val QUIET_MS = 10 * 60 * 1000L
        const val HOUR = 60 * 60 * 1000L
    }
}
