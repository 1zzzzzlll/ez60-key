package net.neet.zoom.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.neet.zoom.core.bt.PileAuth
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 用户数据的影子副本，全自动，没有任何界面。
 *
 * 覆盖安装（`install -r`）本来就不清数据，但只要卸载过一次、或者装了一个签名不同的
 * 包，`/data/data/net.neet.zoom` 会被整个删掉，用户那些手填过的东西（电价、电池容量、
 * 家充桩配对码、提醒开关、场景、行程）就全没了。系统自动备份只在云备份或换机迁移时
 * 才动，指望不上。
 *
 * 所以把这几个 prefs 文件镜像到 `Android/media/<包名>/`——这是**卸载时不会被删**的
 * 目录（系统只清 `Android/data` 和 `Android/obb`），而且是本 App 自己的目录，
 * 不需要任何存储权限。任一设置变动后 1.5 秒写一次快照；启动时发现本地某个 prefs
 * 是空的（刚装完就是这样），就从快照里补回来，然后让对应 store 重新读盘。
 *
 * 只镜像用户自己填的东西。刻意不碰：
 * - `zoom_session` / `zoom_ble_key`：控车 token 和数字钥匙材料。这两套是
 *   EncryptedSharedPreferences，主密钥在 Keystore 里，卸载即销毁，搬出去也解不开；
 *   而且它们不该离开沙盒。重新登录本来就会自动拿回来。
 * - `zoom_widget`：车况缓存，下次轮询就重建。
 */
@Singleton
class SettingsMirror @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appearance: AppearanceStore,
    private val alerts: AlertStore,
    private val scenes: SceneStore,
    private val trips: TripStore,
    private val pile: PileAuth,
    private val autoKey: AutoKeyStore,
    private val wash: WashModeStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pending: Job? = null

    /** 系统只持弱引用，不自己留着监听器会被回收，然后就再也不写快照了。 */
    private val listeners = mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    init {
        restoreOnce()
        watch()
        schedule()
    }

    private fun prefs(name: String): SharedPreferences =
        context.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun mirror(): File? {
        val dir = context.externalMediaDirs.filterNotNull().firstOrNull()
            ?: File(Environment.getExternalStorageDirectory(), "Android/media/${context.packageName}")
        if (!dir.isDirectory && !dir.mkdirs()) return null
        return File(dir, FILE_NAME)
    }

    /**
     * 每个数据目录只补一次。
     *
     * 判据是一个自己的标记位而不是「prefs 是不是空的」：`AppearanceStore` 读不到
     * 主题时会顺手写一个默认值，等我们来看的时候文件已经不空了。而这个标记位跟着
     * App 数据一起被删——读不到它就等于「这是一个新的数据目录」，也就是刚装完。
     */
    private fun restoreOnce() {
        val flags = prefs(FLAGS)
        if (flags.getBoolean(KEY_RESTORED, false)) return
        // 拿不到外部存储（还没挂载好）就什么都不做，下次启动再试。
        val file = runCatching { mirror() }.getOrNull() ?: return
        if (!file.isFile) {
            // 从来没写过快照，说明是第一次装，没什么可补的。
            flags.edit().putBoolean(KEY_RESTORED, true).commit()
            return
        }
        val restored = runCatching {
            val root = JSONObject(file.readText())
            if (root.optString(KEY_FORMAT) != FORMAT) return@runCatching 0
            val stored = root.optJSONObject(KEY_PREFS) ?: return@runCatching 0
            var n = 0
            FILES.forEach { name -> stored.optJSONObject(name)?.let { n += load(name, it) } }
            n
        }.getOrDefault(0)
        // 快照读坏了就不落标记，下次启动再试一次。
        if (restored == 0) return
        flags.edit().putBoolean(KEY_RESTORED, true).commit()
        appearance.reload()
        alerts.reload()
        scenes.reload()
        trips.reload()
        pile.reload()
        autoKey.reload()
        wash.reload()
    }

    private fun watch() {
        FILES.forEach { name ->
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> schedule() }
            listeners += listener
            prefs(name).registerOnSharedPreferenceChangeListener(listener)
        }
    }

    /** 攒一下再写：改一个开关会连着触发好几次回调。 */
    private fun schedule() {
        pending?.cancel()
        pending = scope.launch {
            delay(DEBOUNCE_MS)
            save()
        }
    }

    private fun save() {
        val file = runCatching { mirror() }.getOrNull() ?: return
        val stored = JSONObject()
        FILES.forEach { name ->
            val dumped = dump(name)
            if (dumped.length() > 0) stored.put(name, dumped)
        }
        if (stored.length() == 0) return
        val text = JSONObject()
            .put(KEY_FORMAT, FORMAT)
            .put(KEY_AT, System.currentTimeMillis())
            .put(KEY_PREFS, stored)
            .toString()
        runCatching {
            // 先写临时文件再改名，中途断电不会留下半个 JSON 把下次恢复带崩。
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                file.writeText(text)
                tmp.delete()
            }
        }
    }

    /**
     * 键名前面带一个类型标记。SharedPreferences 是强类型的，恢复时用 `putFloat`
     * 写一个原本是 Int 的键，之后 `getFloat` 就会 ClassCastException——
     * JSON 分不清 Int / Long / Float，只能自己记下来。
     */
    private fun dump(name: String): JSONObject {
        val out = JSONObject()
        prefs(name).all.forEach { (key, value) ->
            when (value) {
                is String -> out.put("s:$key", value)
                is Boolean -> out.put("b:$key", value)
                is Int -> out.put("i:$key", value)
                is Long -> out.put("l:$key", value)
                is Float -> out.put("f:$key", value.toDouble())
                else -> Unit
            }
        }
        return out
    }

    private fun load(name: String, values: JSONObject): Int {
        val edit = prefs(name).edit()
        var n = 0
        values.keys().forEach { tagged ->
            val key = tagged.substringAfter(':', "")
            if (key.isEmpty()) return@forEach
            when (tagged.substringBefore(':')) {
                "s" -> edit.putString(key, values.getString(tagged))
                "b" -> edit.putBoolean(key, values.getBoolean(tagged))
                "i" -> edit.putInt(key, values.getInt(tagged))
                "l" -> edit.putLong(key, values.getLong(tagged))
                "f" -> edit.putFloat(key, values.getDouble(tagged).toFloat())
                else -> return@forEach
            }
            n++
        }
        // commit 而不是 apply：下一步就要 reload() 从盘上读回来。
        edit.commit()
        return n
    }

    private companion object {
        const val FILE_NAME = "settings.json"
        const val FORMAT = "net.neet.zoom.settings"
        const val FLAGS = "zoom_mirror"
        const val KEY_RESTORED = "restored"
        const val KEY_FORMAT = "format"
        const val KEY_AT = "at"
        const val KEY_PREFS = "prefs"
        const val DEBOUNCE_MS = 1_500L

        val FILES = listOf(
            "zoom_ui",      // 明暗、车漆、首页排序、电价与电池容量、哨兵默认档
            "zoom_alerts",  // 提醒开关与提醒记录
            "zoom_pile",    // 家充桩配对码、上次配对的桩
            "zoom_scenes",  // 自定义场景
            "zoom_trips",   // 行程记录
            "zoom_auto_key", // 无感开闭锁开关
            "zoom_wash_mode", // 洗车/维修模式开关
        )
    }
}
