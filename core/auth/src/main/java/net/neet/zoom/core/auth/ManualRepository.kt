package net.neet.zoom.core.auth

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.common.friendlyMessage
import net.neet.zoom.core.model.ManualDoc
import net.neet.zoom.core.model.forSeries
import net.neet.zoom.core.network.client.IovClient
import net.neet.zoom.core.network.json.dataList
import net.neet.zoom.core.network.json.str
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 驾驶指南：
 * `GET /app-third/api/car/manual`，只带 `token` / `carId`，返回 `data` 是数组。
 *
 * 返回的是全车系列表，得按 `seriesCode == itemCode` 过滤——
 * 直接取 `first()` 会给用户别的车型的说明书。
 *
 * PDF 不走 IOV 那条带签名的 OkHttp：CDN 不认 `vcs-*` 头，而且说明书文件可以到十几 MB。
 * 用系统 `HttpURLConnection` 直拉，UA 是 `Java/x`，不含包名。
 */
@Singleton
class ManualRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: IovClient,
    private val store: SessionStore,
) {
    suspend fun load(): Outcome<List<ManualDoc>> {
        val session = store.current() ?: return Outcome.Err("未登录")
        if (session.token.isBlank() || session.carId.isBlank()) return Outcome.Err("未绑定车辆")
        val r = client.get(
            "/app-third/api/car/manual",
            mapOf("token" to session.token, "carId" to session.carId),
        )
        val all = when (r) {
            is Outcome.Ok -> r.value.dataList().map {
                ManualDoc(
                    contentId = it.str("contentId"),
                    contentName = it.str("contentName"),
                    contentImg = it.str("contentImg"),
                    ext = it.str("ext"),
                    itemCode = it.str("itemCode"),
                    manualUrl = it.str("manualUrl"),
                )
            }
            is Outcome.Err -> return r
        }
        val mine = all.forSeries(session.seriesCode)
        return if (mine.isEmpty()) Outcome.Err("本车暂无驾驶指南") else Outcome.Ok(mine)
    }

    suspend fun cachePdf(doc: ManualDoc): Outcome<File> = withContext(Dispatchers.IO) {
        if (!doc.readable) return@withContext Outcome.Err("没有阅读地址")
        val dir = File(context.cacheDir, "manuals").apply { mkdirs() }
        val name = doc.contentId.ifBlank { doc.manualUrl.hashCode().toUInt().toString() }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val file = File(dir, "$name.pdf")
        if (file.isFile && file.length() > 1024) return@withContext Outcome.Ok(file)
        val tmp = File(dir, "$name.tmp")
        try {
            val conn = URI(doc.manualUrl).toURL().openConnection() as HttpURLConnection
            conn.connectTimeout = 20_000
            conn.readTimeout = 120_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
            )
            conn.connect()
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return@withContext Outcome.Err("下载失败 HTTP $code")
            }
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            conn.disconnect()
            if (tmp.length() < 64) {
                tmp.delete()
                return@withContext Outcome.Err("说明书是空的")
            }
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            Outcome.Ok(file)
        } catch (t: Throwable) {
            tmp.delete()
            Outcome.Err(friendlyMessage(t, fallback = "说明书下载失败"))
        }
    }
}
