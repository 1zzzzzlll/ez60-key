package net.neet.zoom.core.blekey

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BleKeyStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences = runCatching {
        val master = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context,
            "zoom_ble_key",
            master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrElse {
        context.getSharedPreferences("zoom_ble_key_plain", Context.MODE_PRIVATE)
    }

    fun mac(carId: String): String = if (carId.isBlank()) "" else prefs.getString(macKey(carId), "").orEmpty()

    fun publicKeyId(userId: String, fingerprint: String): String {
        if (userId.isBlank() || fingerprint.isBlank()) return ""
        val storedFp = prefs.getString(fpKey(userId), "").orEmpty()
        if (storedFp != fingerprint) return ""
        return prefs.getString(pkKey(userId), "").orEmpty()
    }

    fun savePublicKeyId(userId: String, fingerprint: String, id: String) {
        if (userId.isBlank() || fingerprint.isBlank() || id.isBlank()) return
        prefs.edit()
            .putString(pkKey(userId), id)
            .putString(fpKey(userId), fingerprint)
            .apply()
    }

    fun clearPublicKeyId(userId: String) {
        if (userId.isBlank()) return
        prefs.edit().remove(pkKey(userId)).remove(fpKey(userId)).apply()
    }

    fun saveDownload(
        carId: String,
        mac: String,
        keyId: String = "",
        cardInfoEnc: String = "",
        dkeyEnc: String = "",
    ) {
        if (carId.isBlank()) return
        prefs.edit()
            .putString(macKey(carId), mac)
            .putString(idKey(carId), keyId)
            .putString(cardKey(carId), cardInfoEnc)
            .putString(dkeyKey(carId), dkeyEnc)
            .apply()
    }

    fun cardInfoEnc(carId: String): String =
        if (carId.isBlank()) "" else prefs.getString(cardKey(carId), "").orEmpty()

    fun dkeyEnc(carId: String): String =
        if (carId.isBlank()) "" else prefs.getString(dkeyKey(carId), "").orEmpty()

    /** 材料缺失（老版本只存了 MAC）时要重新下载，否则鉴权必失败。 */
    fun hasKeyMaterial(carId: String): Boolean =
        cardInfoEnc(carId).isNotBlank() && dkeyEnc(carId).isNotBlank()

    fun clearDownload(carId: String) {
        if (carId.isBlank()) return
        prefs.edit()
            .remove(macKey(carId))
            .remove(idKey(carId))
            .remove(cardKey(carId))
            .remove(dkeyKey(carId))
            .apply()
    }

    /**
     * 数字钥匙允许**离线**使用 50 次，联网核对后重置。
     * 用尽后必须联网，否则车端会拒（`RKE_OFFLINE_COUNT_OVER`）。
     */
    fun offlineCount(): Int = prefs.getInt(OFFLINE, OFFLINE_MAX)

    fun resetOffline() = prefs.edit().putInt(OFFLINE, OFFLINE_MAX).apply()

    /**
     * 联网核对过，把额度加满。返回是否真的写了盘。
     *
     * 满额时不写：这个方法挂在 30 秒一次的车况轮询上，而 prefs 是加密的，
     * 每轮都落一次盘纯属浪费。
     */
    fun refillOffline(): Boolean {
        if (offlineCount() >= OFFLINE_MAX) return false
        resetOffline()
        return true
    }

    fun decrementOffline() {
        val left = offlineCount()
        if (left > 0) prefs.edit().putInt(OFFLINE, left - 1).apply()
    }

    private fun macKey(carId: String) = "mac_$carId"
    private fun idKey(carId: String) = "key_$carId"
    private fun cardKey(carId: String) = "card_$carId"
    private fun dkeyKey(carId: String) = "dkey_$carId"

    private companion object {
        const val OFFLINE = "offline_count"
        const val OFFLINE_MAX = 50
    }
    private fun pkKey(userId: String) = "pk5_$userId"
    private fun fpKey(userId: String) = "pkfp5_$userId"
}
