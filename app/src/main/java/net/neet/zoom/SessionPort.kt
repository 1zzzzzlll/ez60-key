package net.neet.zoom

import android.content.Context
import android.os.Looper
import net.neet.zoom.core.auth.SessionStore
import net.neet.zoom.core.model.Session
import org.json.JSONObject
import java.io.File

/**
 * 给 root 机把正式包的登录态搬到 `net.neet.zoom.dev`。
 *
 * 会话在 EncryptedSharedPreferences 里，密钥挂在 Android Keystore、按 UID 隔离，
 * 拷 xml 没用。必须用正式包的 UID 跑 [main] 才能解开，再写到测试包的数据目录。
 *
 * 用法（不要把输出往聊天或 git 里贴）：
 * `app_process … net.neet.zoom.SessionPort dump|import <包名> <json路径>`
 */
object SessionPort {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size < 3) {
            System.err.println("usage: dump|import <package> <file>")
            return
        }
        val op = args[0]
        val pkg = args[1]
        val file = File(args[2])
        val ctx = systemContext().createPackageContext(pkg, Context.CONTEXT_IGNORE_SECURITY)
        val store = SessionStore(ctx)
        when (op) {
            "dump" -> {
                val session = store.current() ?: error("no session")
                file.parentFile?.mkdirs()
                file.writeText(toJson(session).toString())
                println("dumped")
            }
            "import" -> {
                val session = fromJson(JSONObject(file.readText()))
                if (session.communityToken.isBlank()) error("json has no community token")
                if (!store.persistNow(session)) error("persist failed")
                println("imported")
            }
            else -> error("unknown op")
        }
    }

    private fun systemContext(): Context {
        Looper.prepareMainLooper()
        val at = Class.forName("android.app.ActivityThread")
        val thread = at.getMethod("systemMain").invoke(null)
        return at.getMethod("getSystemContext").invoke(thread) as Context
    }

    private fun toJson(s: Session) = JSONObject().apply {
        put("token", s.token)
        put("refreshToken", s.refreshToken)
        put("communityToken", s.communityToken)
        put("mobile", s.mobile)
        put("communityUserId", s.communityUserId)
        put("iovUserId", s.iovUserId)
        put("nickname", s.nickname)
        put("avatarUrl", s.avatarUrl)
        put("carId", s.carId)
        put("vin", s.vin)
        put("plate", s.plate)
        put("carName", s.carName)
        put("seriesName", s.seriesName)
        put("seriesCode", s.seriesCode)
        put("featuresRaw", s.featuresRaw)
        put("isNev", s.isNev)
    }

    private fun fromJson(o: JSONObject) = Session(
        token = o.optString("token"),
        refreshToken = o.optString("refreshToken"),
        communityToken = o.optString("communityToken"),
        mobile = o.optString("mobile"),
        communityUserId = o.optString("communityUserId"),
        iovUserId = o.optString("iovUserId"),
        nickname = o.optString("nickname"),
        avatarUrl = o.optString("avatarUrl"),
        carId = o.optString("carId"),
        vin = o.optString("vin"),
        plate = o.optString("plate"),
        carName = o.optString("carName"),
        seriesName = o.optString("seriesName"),
        seriesCode = o.optString("seriesCode"),
        featuresRaw = o.optString("featuresRaw"),
        isNev = o.optBoolean("isNev"),
    )
}
