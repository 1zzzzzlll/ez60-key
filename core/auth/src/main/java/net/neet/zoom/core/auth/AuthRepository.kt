package net.neet.zoom.core.auth

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.common.friendlyMessage
import net.neet.zoom.core.model.AuthTokens
import net.neet.zoom.core.model.BoundCar
import net.neet.zoom.core.model.MemberVehicle
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.network.IovHosts
import net.neet.zoom.core.network.client.CommunityClient
import net.neet.zoom.core.network.client.IovClient
import net.neet.zoom.core.network.json.bool
import net.neet.zoom.core.network.json.obj
import net.neet.zoom.core.network.json.str
import net.neet.zoom.core.network.json.unwrapData
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    private val iov: IovClient,
    private val community: CommunityClient,
    private val store: SessionStore,
) {
    val session = store.session
    val expired = store.expired

    fun ackExpired() = store.ackExpired()

    fun lastMobile(): String = store.lastMobile()

    suspend fun requestSms(mobile: String): Outcome<Unit> {
        val phone = digits(mobile)
        if (phone.length != 11) return Outcome.Err("请输入 11 位手机号")
        val body = buildJsonObject {
            put("phone", phone)
            put("type", "temp01")
        }.toString()
        return when (val r = community.postJson("/api-sms/sms/sendVerificationCode", body)) {
            is Outcome.Ok -> Outcome.Ok(Unit)
            is Outcome.Err -> r
        }
    }

    suspend fun login(mobile: String, code: String): Outcome<Session> {
        val phone = digits(mobile)
        val sms = digits(code)
        if (phone.length != 11) return Outcome.Err("请输入 11 位手机号")
        if (sms.length != 6) return Outcome.Err("请输入 6 位短信验证码")
        val body = buildJsonObject {
            put("mobile", phone)
            put("inviteCode", "")
            put("type", "2")
            put("validateCode", sms)
            put("registrationId", "")
        }.toString()
        val tokens = when (val r = community.postJson("/api-auth/oauth/sms/token", body)) {
            is Outcome.Ok -> parseCommunityTokens(r.value)
            is Outcome.Err -> return r
        } ?: return Outcome.Err("登录未返回社区 token")

        var session = Session(
            token = "",
            refreshToken = tokens.refreshToken,
            communityToken = tokens.accessToken,
            mobile = phone,
            communityUserId = tokens.communityUserId,
        )
        store.save(session)

        session = applyProfile(session)
        store.save(session)

        if (session.vin.isNotBlank() && session.token.isBlank()) {
            when (val mms = exchangeMms(session.vin)) {
                is Outcome.Ok -> {
                    session = session.copy(token = mms.value)
                    store.save(session)
                }
                is Outcome.Err -> Unit
            }
        }

        return when (val bound = completeBinding()) {
            is Outcome.Ok -> bound
            is Outcome.Err -> Outcome.Ok(store.current() ?: session)
        }
    }

    /**
     * 补齐社区资料（昵称 / 头像 / 会员号）。
     *
     * [applyProfile] 原先只在**首次登录**和 VIN 为空时跑，于是升级安装的老会话
     * 永远补不上昵称头像——「我的」页一直是打码手机号加首字母占位。
     * 这里每次启动补一次，已经有值就不发请求。
     */
    suspend fun syncProfile() {
        val cur = store.current() ?: return
        if (cur.communityToken.isBlank()) return
        if (cur.nickname.isNotBlank() && cur.avatarUrl.isNotBlank() && cur.memberId.isNotBlank()) return
        val filled = applyProfile(cur)
        if (filled != cur) store.save(filled)
    }

    /** 已登录时补打一次列表/详情/资料，给 API 文档落真实响应。 */
    suspend fun recordReferenceApis() {
        val cur = store.current() ?: return
        if (cur.communityToken.isNotBlank()) {
            community.get("/api-auth/oauth/current/user")
        }
        if (cur.token.isBlank()) return
        fetchCars(cur.token)
        if (cur.vin.isNotBlank()) {
            when (val d = loadByVin(cur)) {
                is Outcome.Ok -> store.save(d.value)
                is Outcome.Err -> Unit
            }
        }
    }

    suspend fun completeBinding(): Outcome<Session> {
        var cur = store.current() ?: return Outcome.Err("未登录")
        if (cur.vin.isBlank()) {
            cur = applyProfile(cur)
            store.save(cur)
        }
        val primaryErr: Outcome.Err? = if (cur.vin.isNotBlank()) {
            if (cur.token.isBlank()) {
                when (val mms = exchangeMms(cur.vin)) {
                    is Outcome.Ok -> {
                        cur = cur.copy(token = mms.value)
                        store.save(cur)
                    }
                    is Outcome.Err -> return mms
                }
            }
            when (val cars = fetchCars(cur.token)) {
                is Outcome.Ok -> cars.value.firstOrNull()?.let { car ->
                    cur = cur.copy(
                        carId = car.carId,
                        vin = car.vin.ifBlank { cur.vin },
                        plate = car.plate.ifBlank { cur.plate },
                        carName = car.carName.ifBlank { cur.carName },
                        seriesName = car.seriesName.ifBlank { cur.seriesName },
                        isNev = false,
                    )
                    store.save(cur)
                }
                is Outcome.Err -> Unit
            }
            when (val detail = loadByVin(cur)) {
                is Outcome.Ok -> {
                    store.save(detail.value)
                    return detail
                }
                is Outcome.Err -> {
                    if (cur.carId.isNotBlank()) return Outcome.Ok(cur)
                    detail
                }
            }
        } else {
            null
        }

        // 默认 VIN 拉不到详情（例如多车账号默认指到了老油车，或钥匙分享车辆在列表后面）：
        // 自动遍历社区车辆列表里的其他 VIN 逐台尝试。
        val vehicles = (fetchMemberVehicles() as? Outcome.Ok)?.value.orEmpty()
        for (v in vehicles) {
            if (v.vin.equals(cur.vin, ignoreCase = true)) continue
            when (val switched = bindCandidate(cur, v)) {
                is Outcome.Ok -> {
                    store.save(switched.value)
                    return switched
                }
                is Outcome.Err -> Unit
            }
        }
        return primaryErr ?: Outcome.Err("账号资料里没有可用车辆")
    }

    /** 拉取当前账号名下所有车辆（含车主车与钥匙分享授权车），供设置页切换和绑定回退使用。 */
    suspend fun fetchMemberVehicles(): Outcome<List<MemberVehicle>> {
        val cur = store.current() ?: return Outcome.Err("未登录")
        if (cur.communityToken.isBlank()) return Outcome.Err("未登录社区账号")
        val byVin = linkedMapOf<String, MemberVehicle>()

        val listRes = community.get("/api-user/carManager/memberVehicle")
        if (listRes is Outcome.Ok) {
            parseMemberVehicles(listRes.value).forEach { v ->
                byVin[v.vin.uppercase()] = v
            }
        }

        val profileRes = community.get("/api-auth/oauth/current/user")
        if (profileRes is Outcome.Ok) {
            val profile = unwrapData(profileRes.value)
            relations(profile).forEach { rel ->
                val vin = rel.str("vin").trim()
                if (vin.isBlank()) return@forEach
                val key = vin.uppercase()
                if (key !in byVin) {
                    byVin[key] = MemberVehicle(
                        vin = vin,
                        seriesName = rel.str("seriesName", "series"),
                        modelName = rel.str("modelName"),
                        series = rel.str("series"),
                        plate = rel.str("licensePlateNumber", "plateNo", "plate"),
                        isDefault = rel.bool("isDefault"),
                    )
                }
            }
            val topVin = profile.str("vin").trim()
            if (topVin.isNotBlank() && topVin.uppercase() !in byVin) {
                byVin[topVin.uppercase()] = MemberVehicle(
                    vin = topVin,
                    seriesName = cur.seriesName,
                    plate = cur.plate,
                    isDefault = true,
                )
            }
        }

        if (byVin.isEmpty() && listRes is Outcome.Err) {
            return listRes
        }

        val sorted = byVin.values.sortedWith(
            compareByDescending<MemberVehicle> { it.supportsControl }
                .thenByDescending { it.isDefault },
        )
        Diag.i(
            "auth",
            "memberVehicles count=${sorted.size} [" +
                sorted.joinToString { v ->
                    "${v.series.ifBlank { v.seriesName.ifBlank { "?" } }}" +
                        "(def=${v.isDefault},own=${v.isOwner},auth=${v.isAuthorized})"
                } + "]",
        )
        return Outcome.Ok(sorted)
    }

    /** 手动切换到指定车辆：换票并校验详情通过后才落盘，避免切到不支持远控的车辆破坏当前会话。 */
    suspend fun switchVehicle(vehicle: MemberVehicle): Outcome<Session> {
        val cur = store.current() ?: return Outcome.Err("未登录")
        return when (val bound = bindCandidate(cur, vehicle)) {
            is Outcome.Ok -> {
                store.save(bound.value)
                Diag.i("auth", "switched vehicle series=${bound.value.seriesName}")
                bound
            }
            is Outcome.Err -> {
                val msg = if (bound.code == "6") "该车辆暂不支持远程车况与控车" else bound.message
                Outcome.Err(msg, code = bound.code)
            }
        }
    }

    private suspend fun bindCandidate(base: Session, vehicle: MemberVehicle): Outcome<Session> {
        val token = when (val mms = exchangeMms(vehicle.vin)) {
            is Outcome.Ok -> mms.value
            is Outcome.Err -> return mms
        }
        val candidate = base.copy(
            token = token,
            vin = vehicle.vin,
            carId = "",
            iovUserId = "",
            plate = vehicle.plate,
            carName = "",
            seriesName = vehicle.displayTitle,
            seriesCode = "",
            featuresRaw = "",
            isNev = false,
        )
        return when (val detail = loadByVin(candidate)) {
            is Outcome.Ok -> {
                val d = detail.value
                Outcome.Ok(
                    d.copy(
                        plate = d.plate.ifBlank { vehicle.plate },
                        seriesName = d.seriesName.ifBlank { vehicle.displayTitle },
                    ),
                )
            }
            is Outcome.Err -> detail
        }
    }

    suspend fun fetchCars(token: String): Outcome<List<BoundCar>> {
        val r = iov.get(
            "/app-third/api/user/cars",
            mapOf("token" to token, "type" to "0"),
        )
        return when (r) {
            is Outcome.Ok -> Outcome.Ok(parseCars(r.value))
            is Outcome.Err -> r
        }
    }

    fun logout() = store.clear()

    private suspend fun applyProfile(session: Session): Session {
        val profile = when (val r = community.get("/api-auth/oauth/current/user")) {
            is Outcome.Ok -> unwrapData(r.value)
            is Outcome.Err -> return session
        }
        val phone = profile.str("phone", "mobile").ifBlank { session.mobile }
        // 已经绑过具体车辆（含用户手动切换的）时不再被社区默认车覆盖。
        val vin = session.vin.ifBlank { firstVin(profile) }
        val plate = session.plate.ifBlank { firstPlate(profile) }
        // 这里的 id / 昵称 / 头像都是社区资料。绝不能写进 iovUserId：
        // DK 的 userId 只能来自 get-detail-by-vin。
        return session.copy(
            mobile = phone,
            communityUserId = profile.str("id", "userId", "memberId").ifBlank { session.communityUserId },
            memberId = profile.str("memberId")
                .ifBlank { profile.obj("mmsInfo")?.str("memberId").orEmpty() }
                .ifBlank { session.memberId },
            nickname = profile.str("nickname", "wxNickname")
                .ifBlank { extendedNickname(profile) }
                .ifBlank { session.nickname },
            avatarUrl = absoluteUrl(profile.str("headImgUrl", "photoUrl"))
                .ifBlank { session.avatarUrl },
            vin = vin,
            plate = plate,
        )
    }

    /**
     * 昵称也可能只存在 `extendedAttributes` 里——那是一段**再套一层的 JSON 字符串**，
     * 键名是 `nickName`（大写 N），和顶层的 `nickname` 不是同一个。
     */
    private fun extendedNickname(profile: JsonObject): String {
        val raw = profile.str("extendedAttributes")
        if (raw.isBlank()) return ""
        return Regex("\"nickName\"\\s*:\\s*\"([^\"]*)\"").find(raw)?.groupValues?.get(1).orEmpty()
    }

    /** 头像可能是相对路径。社区接口的相对路径就挂在社区域名下。 */
    private fun absoluteUrl(raw: String): String {
        val u = raw.trim()
        return when {
            u.isBlank() -> ""
            u.startsWith("http://", true) || u.startsWith("https://", true) -> u
            else -> IovHosts.COMMUNITY.trimEnd('/') + "/" + u.trimStart('/')
        }
    }

    private suspend fun exchangeMms(vin: String): Outcome<String> {
        val body = buildJsonObject { put("vin", vin) }.toString()
        return when (val r = community.postJson("/api-auth/oauth/user/mmsToken", body)) {
            is Outcome.Ok -> {
                val token = unwrapData(r.value).str("access_token", "accessToken", "token")
                if (token.isBlank()) Outcome.Err("未返回车控 token") else Outcome.Ok(token)
            }
            is Outcome.Err -> r
        }
    }

    private suspend fun loadByVin(session: Session): Outcome<Session> {
        val vin = session.vin
        if (vin.isBlank() || session.token.isBlank()) {
            return Outcome.Err("缺少 VIN 或车控票")
        }
        // 部分车辆（如分享授权车或车端暂无历史车况摘要）详情接口会带 code=1/6，但 data 里仍返回完整 carId 与配置。
        val r = iov.get(
            "/app-third/api/v2/car/get-detail-by-vin",
            mapOf("token" to session.token, "vin" to vin, "type" to "5"),
            allowCodes = setOf("1", "6"),
        )
        val root = when (r) {
            is Outcome.Ok -> r.value
            is Outcome.Err -> return r
        }
        val code = root.str("code")
        val data = unwrapData(root)
        val carId = data.str("carId")
        if (carId.isBlank()) {
            Diag.w("auth", "detail-by-vin no carId code=$code keys=${data.keys.take(10)}")
            return Outcome.Err(
                friendlyMessage(root.str("msg", "message"), fallback = "未获取到车辆 ID"),
                code = code,
            )
        }
        if (code.isNotBlank() && code != "0") {
            Diag.i("auth", "detail-by-vin accepted code=$code belong=${data.str("belong")} series=${data.str("seriesName")}")
        }
        return Outcome.Ok(
            session.copy(
                carId = carId,
                // 数字钥匙使用的 userId 取自这里。
                iovUserId = data.str("userId").ifBlank { session.iovUserId },
                plate = data.str("plateNumber"),
                carName = data.str("carName").ifBlank { session.carName },
                seriesName = data.str("seriesName").ifBlank { session.seriesName },
                seriesCode = data.str("seriesCode").ifBlank { session.seriesCode },
                netLinkCar = data.str("netLinkCar").toIntOrNull() ?: 1,
                isNev = false,
                // 功能开关，决定界面显隐。拿不到就保留上次的，别把已验证的功能藏掉。
                featuresRaw = data.featuresRaw().ifBlank { session.featuresRaw },
            ),
        )
    }

    /** `data.json` 通常是**字符串**，个别环境直接给对象，两种都收。 */
    private fun JsonObject.featuresRaw(): String {
        val v = this["json"] ?: return ""
        return when (v) {
            is JsonObject -> v.toString()
            is kotlinx.serialization.json.JsonPrimitive -> v.content
            else -> ""
        }
    }

    private fun firstVin(profile: JsonObject): String {
        val rels = relations(profile)
        rels.firstOrNull { it.bool("isDefault") }?.str("vin")?.takeIf { it.isNotBlank() }?.let { return it }
        profile.str("vin").takeIf { it.isNotBlank() }?.let { return it }
        rels.forEach { rel ->
            rel.str("vin").takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    private fun parseMemberVehicles(root: JsonObject): List<MemberVehicle> {
        val data = root["data"]
        val list = when (data) {
            is JsonArray -> data
            is JsonObject -> (data["list"] as? JsonArray)
                ?: (data["records"] as? JsonArray)
                ?: (data["data"] as? JsonArray)
            else -> null
        } ?: return emptyList()
        return list.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val vin = o.str("vin").trim()
            if (vin.isBlank()) return@mapNotNull null
            MemberVehicle(
                vin = vin,
                seriesName = o.str("seriesName"),
                modelName = o.str("modelName"),
                series = o.str("series"),
                plate = o.str("plateNo", "plateNumber", "licensePlateNumber"),
                isDefault = o.bool("isDefault"),
                isOwner = o.bool("is90AOwner"),
                isAuthorized = o.bool("is90AAuthorize"),
            )
        }
    }

    private fun firstPlate(profile: JsonObject): String {
        relations(profile).forEach { rel ->
            rel.str("licensePlateNumber", "plateNo", "plate").takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    private fun relations(profile: JsonObject): List<JsonObject> {
        val raw = profile["vehicleUserRelations"] ?: return emptyList()
        val list = raw as? JsonArray ?: return emptyList()
        return list.mapNotNull { it as? JsonObject }
    }

    private fun parseCars(root: JsonObject): List<BoundCar> {
        val data = root["data"]
        val list = when (data) {
            is JsonArray -> data
            is JsonObject -> (data["list"] as? JsonArray)
                ?: (data["records"] as? JsonArray)
                ?: (data["cars"] as? JsonArray)
                ?: (data["carList"] as? JsonArray)
            else -> null
        }
        if (list == null && data is JsonObject && data.str("carId", "id").isNotBlank()) {
            return listOfNotNull(boundCar(data))
        }
        return (list ?: JsonArray(emptyList())).mapNotNull { el ->
            boundCar(el as? JsonObject ?: return@mapNotNull null)
        }
    }

    private fun boundCar(o: JsonObject): BoundCar? {
        val id = o.str("carId", "id")
        if (id.isBlank()) return null
        return BoundCar(
            carId = id,
            vin = o.str("vin"),
            plate = o.str("plateNumber", "carPlate", "plate"),
            carName = o.str("carName"),
            seriesName = o.str("seriesName"),
            isNev = o.str("isNev", "nev").let { it != "0" && it != "false" },
        )
    }

    private fun parseCommunityTokens(root: JsonObject): AuthTokens? {
        val data = unwrapData(root)
        val access = data.str("access_token", "accessToken", "token")
        if (access.isBlank()) return null
        return AuthTokens(
            accessToken = access,
            refreshToken = data.str("refresh_token", "refreshToken"),
            communityUserId = data.str("openid", "userId"),
        )
    }

    private fun digits(raw: String) = raw.filter { it.isDigit() }
}
