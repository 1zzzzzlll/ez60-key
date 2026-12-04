package net.neet.zoom.core.auth

import kotlinx.serialization.json.JsonObject
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.OtaInfo
import net.neet.zoom.core.network.client.IovClient
import net.neet.zoom.core.network.json.int
import net.neet.zoom.core.network.json.str
import net.neet.zoom.core.network.json.unwrapData
import javax.inject.Inject
import javax.inject.Singleton

/**
 * OTA 查询（`get-upgrade-detail` / `get-progress` / `get-ota-upgrade-result`）：
 * 三条都是 **GET**，只带 `token` / `carId`，进度那条额外带 `taskId`。
 *
 * 只查不发：升级确认留在车机上。
 */
@Singleton
class OtaRepository @Inject constructor(
    private val client: IovClient,
    private val store: SessionStore,
) {
    suspend fun load(): Outcome<OtaInfo> {
        val session = store.current() ?: return Outcome.Err("未登录")
        if (session.token.isBlank() || session.carId.isBlank()) return Outcome.Err("未绑定车辆")
        val base = mapOf("token" to session.token, "carId" to session.carId)
        val detail = get("get-upgrade-detail", base)
            ?: return Outcome.Err("没读到升级信息")
        val info = OtaInfo(
            currentVersion = detail.str("currentCarVersion"),
            targetVersion = detail.str("targetCarVersion"),
            versionDetail = detail.str("carVersionDetail", "carVersionDesc"),
            taskId = detail.str("taskId"),
            status = detail.optInt("status"),
            upgradeTime = detail.str("upgradeTime"),
            newUpgradeTime = detail.str("newUpgradeTime"),
            latestCmdResult = detail.str("latestCmdResult"),
            totalInstallMinutes = detail.optInt("totalInstallTime"),
            fileSize = detail.str("fileSize"),
            loaded = true,
        )
        // 没有任务号就没有进度可查，别白发一次请求。
        val progress = info.taskId.takeIf { it.isNotBlank() }
            ?.let { get("get-progress", base + ("taskId" to it)) }
            ?: return Outcome.Ok(info)
        return Outcome.Ok(
            info.copy(
                installStatus = progress.str("installStatus"),
                installProgress = progress.str("installProgress"),
                rollbackStatus = progress.str("rollbackStatus"),
                rollbackProgress = progress.str("rollbackProgress"),
            ),
        )
    }

    private suspend fun get(path: String, q: Map<String, String>): JsonObject? =
        when (val r = client.get("/app-third/api/ota/$path", q)) {
            is Outcome.Ok -> unwrapData(r.value)
            is Outcome.Err -> null
        }

    /** 字段缺失和「值就是 0」得区分开，否则没有升级任务会显示成 status=0。 */
    private fun JsonObject.optInt(key: String): Int? =
        if (containsKey(key)) int(key) else null
}
