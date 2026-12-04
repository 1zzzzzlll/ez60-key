package net.neet.zoom.widget

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 小组件不能拿 ViewModel，也不该自己去打接口，否则每次桌面刷新都是一次控车网关请求。
 * 所以 App 每次成功拉到车况就往这里写一份，小组件只读。
 *
 * 用普通 SharedPreferences：小组件进程和 App 进程可能不同，
 * EncryptedSharedPreferences 在小组件里初始化很慢，而这里没有敏感信息。
 */
object WidgetSnapshot {
    private const val FILE = "zoom_widget"

    private const val SOC = "soc"
    private const val RANGE = "range"
    private const val LOCKED = "locked"
    private const val CHARGING = "charging"
    private const val AIR = "air"
    private const val PLATE = "plate"
    private const val AT = "at"
    private const val SIGNED_IN = "signed_in"

    data class Data(
        val soc: Int = -1,
        val rangeKm: String = "",
        val locked: Boolean = true,
        val charging: Boolean = false,
        val airOn: Boolean = false,
        val plate: String = "",
        val updatedAt: Long = 0L,
        val signedIn: Boolean = false,
    ) {
        val known: Boolean get() = soc >= 0

        /** 超过 30 分钟就当过期，界面上要标出来，别让用户拿旧电量做决定。 */
        val stale: Boolean
            get() = updatedAt > 0 && System.currentTimeMillis() - updatedAt > 30 * 60_000L

        val timeText: String
            get() = if (updatedAt <= 0) {
                "未同步"
            } else {
                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(updatedAt))
            }
    }

    fun read(context: Context): Data {
        val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return Data(
            soc = p.getInt(SOC, -1),
            rangeKm = p.getString(RANGE, "").orEmpty(),
            locked = p.getBoolean(LOCKED, true),
            charging = p.getBoolean(CHARGING, false),
            airOn = p.getBoolean(AIR, false),
            plate = p.getString(PLATE, "").orEmpty(),
            updatedAt = p.getLong(AT, 0L),
            signedIn = p.getBoolean(SIGNED_IN, false),
        )
    }

    fun write(context: Context, data: Data) {
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putInt(SOC, data.soc)
            .putString(RANGE, data.rangeKm)
            .putBoolean(LOCKED, data.locked)
            .putBoolean(CHARGING, data.charging)
            .putBoolean(AIR, data.airOn)
            .putString(PLATE, data.plate)
            .putLong(AT, data.updatedAt)
            .putBoolean(SIGNED_IN, data.signedIn)
            .apply()
    }

    fun clear(context: Context) = write(context, Data())
}
