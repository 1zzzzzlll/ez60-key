package net.neet.zoom.wear

import android.content.Context
import android.content.Intent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import net.neet.zoom.core.auth.SessionStore
import net.neet.zoom.core.model.Session

@EntryPoint
@InstallIn(SingletonComponent::class)
interface PreviewEntryPoint {
    fun sessionStore(): SessionStore
}

object PreviewSeed {
    // 未绑定车辆的登录态让控车和车况请求都在本机被拒绝，不会发到云端，更不会碰车。
    fun run(context: Context, intent: Intent?) {
        if (intent?.getBooleanExtra("preview", false) != true) return
        // 写入应用自己持有的那份登录态，正在运行的界面才能立即看到。
        val store = EntryPointAccessors.fromApplication(context, PreviewEntryPoint::class.java).sessionStore()
        val current = store.current()
        // 已登录真实账号时不覆盖，否则预览会顶掉真正的登录态。
        if (current?.loggedIn == true && current.communityToken != "ui-preview") return
        store.persistNow(
            Session(
                token = "ui-preview",
                refreshToken = "",
                mobile = "13800001234",
                communityUserId = "preview",
                communityToken = "ui-preview",
                plate = "预览车辆",
                carName = "预览车辆",
            ),
        )
    }
}
