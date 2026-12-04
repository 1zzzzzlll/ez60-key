package net.neet.zoom.core.auth

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.network.client.CommunityClient
import net.neet.zoom.core.network.json.dataList
import net.neet.zoom.core.network.json.str
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 品牌积分余额：
 * `POST /api-user/point/getUserPointInfo`，body `{"memberId": …}`，
 * 返回按账户拆开的列表，「我的」只取 `pointType == "CMA"` 那条的 `usablePoint`（经销商积分 DLR 不算）。
 *
 * 上次的值落盘，冷启动先显示旧数，拉到新的再换；拉失败不清旧值，没有值就不显示。
 */
@Singleton
class PointsRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val community: CommunityClient,
    private val sessionStore: SessionStore,
) {
    private val prefs = context.getSharedPreferences("zoom_points", Context.MODE_PRIVATE)
    private val _points = MutableStateFlow(prefs.getLong(KEY, -1L).takeIf { it >= 0 })
    val points: StateFlow<Long?> = _points.asStateFlow()

    suspend fun refresh() {
        val memberId = sessionStore.current()?.takeIf { it.loggedIn }?.memberId.orEmpty()
        if (memberId.isBlank()) return
        val body = buildJsonObject { put("memberId", memberId) }.toString()
        when (val r = community.postJson("/api-user/point/getUserPointInfo", body)) {
            is Outcome.Ok -> {
                val cma = r.value.dataList().firstOrNull { it.str("pointType") == "CMA" } ?: return
                val usable = cma.str("usablePoint").toBigDecimalOrNull()?.toLong() ?: return
                prefs.edit().putLong(KEY, usable).apply()
                _points.value = usable
            }
            is Outcome.Err -> Diag.w("points", "fail ${r.message}")
        }
    }

    fun clear() {
        prefs.edit().clear().apply()
        _points.value = null
    }

    private companion object {
        const val KEY = "usable"
    }
}
