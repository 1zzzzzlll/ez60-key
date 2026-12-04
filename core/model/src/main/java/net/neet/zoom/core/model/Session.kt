package net.neet.zoom.core.model

/**
 * 两套账号，别再混：
 *
 * - [communityUserId]：社区 `GET /api-auth/oauth/current/user` 的 `data.id`。
 *   只用于昵称/头像这类资料展示。
 * - [iovUserId]：车控侧 `GET /app-third/api/v2/car/get-detail-by-vin` 的 `data.userId`。
 *   数字钥匙 `dk/key` 系列、MQTT 鉴权只认这个。
 *
 * 两者格式都可能带或不带 `-`，**不要**靠格式反推是哪一套。
 * 曾经把社区 id 当成 DK userId，结果 `download-share-key` 一律回 `40000 验签失败`。
 */
data class Session(
    val token: String,
    val refreshToken: String,
    val mobile: String,
    val communityUserId: String = "",
    /**
     * 社区资料 `data.memberId`（会员号，本机样本 `789829`），和 [communityUserId] 不是一个东西。
     * 积分接口 `getUserPointInfo` 只认它。
     */
    val memberId: String = "",
    val iovUserId: String = "",
    val nickname: String = "",
    val avatarUrl: String = "",
    val carId: String = "",
    val vin: String = "",
    val plate: String = "",
    val carName: String = "",
    val seriesName: String = "",
    /**
     * `get-detail-by-vin` → `data.seriesCode`（普通版 `J90K`，激光版 `J90K-26CY2`）。
     * 驾驶指南接口一次返回全车系的说明书，需与 `itemCode` 匹配出本车对应条目。
     */
    val seriesCode: String = "",
    /** `get-detail-by-vin` → `data.netLinkCar`：1 走 HTTP 车况，0 走 VDP MQTT 车况。 */
    val netLinkCar: Int = 1,
    val isNev: Boolean = false,
    val preview: Boolean = false,
    val communityToken: String = "",
    /** `get-detail-by-vin` → `data.json` 原样存，用 [CarFeatures.parse] 解。 */
    val featuresRaw: String = "",
) {
    val features: CarFeatures get() = CarFeatures.parse(featuresRaw)

    val loggedIn: Boolean
        get() = !preview && communityToken.isNotBlank()

    /** 车控相关请求都要它；缺了就别发 DK 请求。 */
    val iovReady: Boolean
        get() = token.isNotBlank() && carId.isNotBlank() && iovUserId.isNotBlank()

    /** 是否为 26 款 EZ-60 激光版（车系代号含 `26CY2`）。 */
    val isLaserEdition: Boolean
        get() = isLaserSeries(seriesCode, seriesName)

    /** 激光版与 `netLinkCar=0` 的车型车况走 VDP MQTT 通道。 */
    val useMqttCondition: Boolean
        get() = netLinkCar == 0 || isLaserEdition

    /** 规范化后的车型名：区分 EZ-60 普通版与激光版。 */
    val displaySeries: String
        get() = formatModelTitle(seriesCode = seriesCode, seriesName = seriesName)

    /** 首页顶部默认名称：未设置本地昵称时默认「我的爱车」。 */
    val displayName: String
        get() = carName.trim().ifBlank { "我的爱车" }

    /** 「我的」页标题：社区昵称优先，退到打码手机号。 */
    val accountName: String
        get() = nickname.ifBlank { maskedMobile }.ifBlank { "未命名用户" }

    val maskedMobile: String
        get() = if (mobile.length == 11) "${mobile.take(3)}****${mobile.takeLast(4)}" else mobile

    /**
     * 社区返回的头像可能是相对路径，本机样本里被打码看不出前缀。
     * 只认绝对 http(s)，其它一律当没有，退回首字占位，不去猜 CDN 前缀。
     */
    val avatarHttpUrl: String
        get() = avatarUrl.trim().takeIf {
            it.startsWith("http://", true) || it.startsWith("https://", true)
        }.orEmpty()
}

data class AuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val bindToken: String = "",
    val communityUserId: String = "",
)

/** 车系代号是否属于 26 款 EZ-60 激光版（`J90K-26CY2`）。 */
fun isLaserSeries(vararg raw: String): Boolean =
    raw.any { it.contains("26CY2", ignoreCase = true) }

/** 统一把车系代号格式化为可读车型名，区分 EZ-60 普通版与激光版。 */
fun formatModelTitle(
    seriesCode: String = "",
    seriesName: String = "",
    modelName: String = "",
    series: String = "",
): String {
    if (isLaserSeries(seriesCode, seriesName, modelName, series)) {
        return "EZ-60 激光版"
    }
    if (seriesCode.equals("J90K", ignoreCase = true) ||
        seriesName.equals("J90K", ignoreCase = true) ||
        seriesName.equals("Mazda EZ-60", ignoreCase = true) ||
        seriesName.equals("EZ-60", ignoreCase = true) ||
        series.equals("EZ60", ignoreCase = true)
    ) {
        return "EZ-60"
    }
    return seriesName.ifBlank { modelName }.ifBlank { series }.ifBlank { seriesCode }
}
