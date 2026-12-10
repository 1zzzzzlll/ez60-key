package net.neet.zoom.core.wearsync

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.Session

object SessionSyncPaths {
    const val REQUEST = "/zoom/session-sync/v1"
    const val REPLY = "/zoom/session-sync/v1/reply"
    const val THEME = "/zoom/theme/v1"
}

@Serializable
data class SessionSyncDto(
    val v: Int = VERSION,
    val token: String = "",
    val refreshToken: String = "",
    val mobile: String = "",
    val communityUserId: String = "",
    val memberId: String = "",
    val iovUserId: String = "",
    val nickname: String = "",
    val avatarUrl: String = "",
    val carId: String = "",
    val vin: String = "",
    val plate: String = "",
    val carName: String = "",
    val seriesName: String = "",
    val seriesCode: String = "",
    val netLinkCar: Int = 1,
    val isNev: Boolean = false,
    val communityToken: String = "",
    val featuresRaw: String = "",
) {
    companion object {
        const val VERSION = 1

        fun from(session: Session) = SessionSyncDto(
            v = VERSION,
            token = session.token,
            refreshToken = session.refreshToken,
            mobile = session.mobile,
            communityUserId = session.communityUserId,
            memberId = session.memberId,
            iovUserId = session.iovUserId,
            nickname = session.nickname,
            avatarUrl = session.avatarUrl,
            carId = session.carId,
            vin = session.vin,
            plate = session.plate,
            carName = session.carName,
            seriesName = session.seriesName,
            seriesCode = session.seriesCode,
            netLinkCar = session.netLinkCar,
            isNev = session.isNev,
            communityToken = session.communityToken,
            featuresRaw = session.featuresRaw,
        )
    }

    fun toSession(): Session = Session(
        token = token,
        refreshToken = refreshToken,
        mobile = mobile,
        communityUserId = communityUserId,
        memberId = memberId,
        iovUserId = iovUserId,
        nickname = nickname,
        avatarUrl = avatarUrl,
        carId = carId,
        vin = vin,
        plate = plate,
        carName = carName,
        seriesName = seriesName,
        seriesCode = seriesCode,
        netLinkCar = netLinkCar,
        isNev = isNev,
        preview = false,
        communityToken = communityToken,
        featuresRaw = featuresRaw,
    )
}

@Serializable
data class SessionSyncReply(val ok: Boolean, val plate: String = "", val error: String = "")

object SessionSyncCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(session: Session): ByteArray =
        json.encodeToString(SessionSyncDto.from(session)).toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray): Outcome<Session> {
        val dto = runCatching { json.decodeFromString<SessionSyncDto>(bytes.toString(Charsets.UTF_8)) }
            .getOrElse { return Outcome.Err("同步数据损坏") }
        if (dto.v != SessionSyncDto.VERSION) return Outcome.Err("同步数据版本不符")
        if (dto.communityToken.isBlank()) return Outcome.Err("同步数据缺少登录票据")
        return Outcome.Ok(dto.toSession())
    }

    fun encodeReply(reply: SessionSyncReply): ByteArray =
        json.encodeToString(reply).toByteArray(Charsets.UTF_8)

    fun decodeReply(bytes: ByteArray): SessionSyncReply? =
        runCatching { json.decodeFromString<SessionSyncReply>(bytes.toString(Charsets.UTF_8)) }.getOrNull()
}
