package net.neet.zoom.core.auth

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.SignKind
import net.neet.zoom.core.network.client.CommunityClient
import net.neet.zoom.core.network.json.dataBool
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 每日签到：
 * 先 `POST /api-user/user/checkUserSignin`，没有再 `POST /api-user/userSign/userSign`。
 *
 * 没有交互，失败只记一行文案。重复签到（「已签到」）当成功。
 */
@Singleton
class SignInRepository @Inject constructor(
    private val community: CommunityClient,
    private val sessionStore: SessionStore,
    private val store: SignStore,
) {
    val state = store.state

    suspend fun ensureToday(): Outcome<SignKind> {
        val session = sessionStore.current()
        if (session == null || !session.loggedIn) {
            store.hide()
            return Outcome.Ok(SignKind.Hidden)
        }
        val userId = session.communityUserId
        if (userId.isBlank()) {
            store.hide()
            return Outcome.Ok(SignKind.Hidden)
        }
        if (store.alreadyToday()) return Outcome.Ok(SignKind.Signed)

        store.checking()
        return when (val checked = alreadySigned(userId)) {
            is Outcome.Ok -> {
                if (checked.value) {
                    store.signed()
                    Outcome.Ok(SignKind.Signed)
                } else {
                    sign(userId)
                }
            }
            is Outcome.Err -> sign(userId)
        }
    }

    fun reset() = store.clear()

    private suspend fun alreadySigned(userId: String): Outcome<Boolean> {
        val body = buildJsonObject { put("userId", userId) }.toString()
        return when (val r = community.postJson("/api-user/user/checkUserSignin", body)) {
            is Outcome.Ok -> Outcome.Ok(r.value.dataBool() == true)
            is Outcome.Err -> r
        }
    }

    private suspend fun sign(userId: String): Outcome<SignKind> {
        val body = buildJsonObject {
            put("userId", userId)
            put("source", "app")
            put("isSupply", "0")
        }.toString()
        return when (val r = community.postJson("/api-user/userSign/userSign", body)) {
            is Outcome.Ok -> {
                store.signed()
                Diag.i("sign", "ok")
                Outcome.Ok(SignKind.Signed)
            }
            is Outcome.Err -> {
                val msg = r.message
                if (ALREADY.any { it in msg }) {
                    store.signed()
                    Outcome.Ok(SignKind.Signed)
                } else {
                    Diag.w("sign", "fail ${r.message}")
                    store.failed(msg)
                    r
                }
            }
        }
    }

    private companion object {
        val ALREADY = listOf("已签到", "已经签到", "重复签到")
    }
}
