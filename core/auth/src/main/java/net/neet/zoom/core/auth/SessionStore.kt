package net.neet.zoom.core.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.neet.zoom.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs: SharedPreferences = runCatching {
        val master = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context,
            "zoom_session",
            master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrElse {
        context.getSharedPreferences("zoom_session_plain", Context.MODE_PRIVATE)
    }

    private val _session = MutableStateFlow(read())
    val session: StateFlow<Session?> = _session.asStateFlow()

    fun current(): Session? = _session.value

    fun save(session: Session) {
        prefs.edit()
            .putString(TOKEN, session.token)
            .putString(REFRESH, session.refreshToken)
            .putString(COMMUNITY, session.communityToken)
            .putString(MOBILE, session.mobile)
            .putString(COMMUNITY_USER, session.communityUserId)
            .putString(MEMBER, session.memberId)
            .putString(IOV_USER, session.iovUserId)
            .putString(NICKNAME, session.nickname)
            .putString(AVATAR, session.avatarUrl)
            .putString(CAR, session.carId)
            .putString(VIN, session.vin)
            .putString(PLATE, session.plate)
            .putString(NAME, session.carName)
            .putString(SERIES, session.seriesName)
            .putString(SERIES_CODE, session.seriesCode)
            .putInt(NET_LINK_CAR, session.netLinkCar)
            .putString(FEATURES, session.featuresRaw)
            .putBoolean(NEV, session.isNev)
            .putBoolean(PREVIEW, false)
            .apply()
        _session.value = session
    }

    /** `app_process` 拷会话时进程马上退出，必须 [SharedPreferences.Editor.commit]。 */
    fun persistNow(session: Session): Boolean {
        val ok = prefs.edit()
            .putString(TOKEN, session.token)
            .putString(REFRESH, session.refreshToken)
            .putString(COMMUNITY, session.communityToken)
            .putString(MOBILE, session.mobile)
            .putString(COMMUNITY_USER, session.communityUserId)
            .putString(MEMBER, session.memberId)
            .putString(IOV_USER, session.iovUserId)
            .putString(NICKNAME, session.nickname)
            .putString(AVATAR, session.avatarUrl)
            .putString(CAR, session.carId)
            .putString(VIN, session.vin)
            .putString(PLATE, session.plate)
            .putString(NAME, session.carName)
            .putString(SERIES, session.seriesName)
            .putString(SERIES_CODE, session.seriesCode)
            .putInt(NET_LINK_CAR, session.netLinkCar)
            .putString(FEATURES, session.featuresRaw)
            .putBoolean(NEV, session.isNev)
            .putBoolean(PREVIEW, false)
            .commit()
        if (ok) _session.value = session
        return ok
    }

    fun updateTokens(access: String, refresh: String) {
        val cur = _session.value ?: return
        save(cur.copy(token = access, refreshToken = refresh.ifBlank { cur.refreshToken }))
    }

    fun updateMmsToken(mms: String) {
        val cur = _session.value ?: return
        save(cur.copy(token = mms))
    }

    fun updateCar(carId: String, vin: String, plate: String, name: String, isNev: Boolean) {
        val cur = _session.value ?: return
        save(cur.copy(carId = carId, vin = vin, plate = plate, carName = name, isNev = isNev))
    }

    fun androidId(): String {
        val raw = android.provider.Settings.Secure.getString(
            context.contentResolver,
            android.provider.Settings.Secure.ANDROID_ID,
        ).orEmpty().replace("+", "1")
        return raw.ifBlank { deviceId() }
    }

    fun deviceId(): String {
        val stored = prefs.getString(DEVICE, "").orEmpty()
        if (stored.isNotBlank()) return stored
        val created = androidId().ifBlank { java.util.UUID.randomUUID().toString().replace("-", "") }
        prefs.edit().putString(DEVICE, created).apply()
        return created
    }

    fun clear() {
        val keepDevice = prefs.getString(DEVICE, "")
        prefs.edit().clear().apply()
        if (!keepDevice.isNullOrBlank()) prefs.edit().putString(DEVICE, keepDevice).apply()
        _session.value = null
    }

    private val _expired = MutableStateFlow(false)

    /** 服务端判定登录失效、会话被清掉了。登录页据此告诉用户为什么回来了。 */
    val expired: StateFlow<Boolean> = _expired.asStateFlow()

    /** 和主动退出不同：要留下手机号给登录页回填，并亮起 [expired]。 */
    fun expire() {
        val mobile = _session.value?.mobile.orEmpty()
        _expired.value = true
        clear()
        if (mobile.isNotBlank()) prefs.edit().putString(LAST_MOBILE, mobile).apply()
    }

    fun ackExpired() {
        _expired.value = false
    }

    fun lastMobile(): String = prefs.getString(LAST_MOBILE, "").orEmpty()

    private fun read(): Session? {
        val token = prefs.getString(TOKEN, "").orEmpty()
        val community = prefs.getString(COMMUNITY, "").orEmpty()
        val preview = prefs.getBoolean(PREVIEW, false)
        if (preview || token == "preview") {
            prefs.edit().remove(TOKEN).remove(PREVIEW).apply()
            return null
        }
        // 旧版曾把 ANDROID_ID 存成 IOV token。没有社区票就不能当已登录，否则首页会拿假票去打 IOV，报「token错误或过期」。
        if (community.isBlank()) {
            if (token.isNotBlank()) {
                prefs.edit().remove(TOKEN).remove(REFRESH).remove(CAR).apply()
            }
            return null
        }
        return Session(
            token = token,
            refreshToken = prefs.getString(REFRESH, "").orEmpty(),
            communityToken = community,
            mobile = prefs.getString(MOBILE, "").orEmpty(),
            communityUserId = prefs.getString(COMMUNITY_USER, "").orEmpty(),
            memberId = prefs.getString(MEMBER, "").orEmpty(),
            iovUserId = prefs.getString(IOV_USER, "").orEmpty(),
            nickname = prefs.getString(NICKNAME, "").orEmpty(),
            avatarUrl = prefs.getString(AVATAR, "").orEmpty(),
            carId = prefs.getString(CAR, "").orEmpty(),
            vin = prefs.getString(VIN, "").orEmpty(),
            plate = prefs.getString(PLATE, "").orEmpty(),
            carName = prefs.getString(NAME, "").orEmpty(),
            seriesName = prefs.getString(SERIES, "").orEmpty(),
            seriesCode = prefs.getString(SERIES_CODE, "").orEmpty(),
            netLinkCar = prefs.getInt(NET_LINK_CAR, 1),
            featuresRaw = prefs.getString(FEATURES, "").orEmpty(),
            isNev = prefs.getBoolean(NEV, false),
            preview = false,
        )
    }

    private companion object {
        const val TOKEN = "token"
        const val REFRESH = "refresh"
        const val COMMUNITY = "community"
        const val MOBILE = "mobile"

        /**
         * 旧版把社区 id 存在 `user` 里，还当成 DK userId 用过。
         * 换成两个新 key，旧值就不会被当作 IOV 身份读回来。
         */
        const val COMMUNITY_USER = "community_user"
        const val IOV_USER = "iov_user"
        const val MEMBER = "member_id"
        const val NICKNAME = "nickname"
        const val AVATAR = "avatar"
        const val CAR = "car"
        const val VIN = "vin"
        const val PLATE = "plate"
        const val NAME = "name"
        const val SERIES = "series"
        const val SERIES_CODE = "series_code"
        const val NET_LINK_CAR = "net_link_car"
        const val FEATURES = "features_json"
        const val NEV = "nev"
        const val PREVIEW = "preview"
        const val DEVICE = "device"
        const val LAST_MOBILE = "last_mobile"
    }
}
