package net.neet.zoom.core.auth

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import net.neet.zoom.core.common.DefaultDispatchers
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.DispatcherProvider
import net.neet.zoom.core.network.interceptor.MmsTokenRefresh
import net.neet.zoom.core.network.session.CommunityTokenSource
import net.neet.zoom.core.network.session.SessionInvalidator
import net.neet.zoom.core.network.session.TokenRefresher
import net.neet.zoom.core.network.session.TokenSource
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AuthBindingsModule {
    @Provides
    @Singleton
    fun dispatchers(): DispatcherProvider = DefaultDispatchers

    @Provides
    @Singleton
    fun tokenSource(store: SessionStore): TokenSource = TokenSource {
        store.current()?.token.orEmpty()
    }

    @Provides
    @Singleton
    fun communityTokenSource(store: SessionStore): CommunityTokenSource = CommunityTokenSource {
        val raw = store.current()?.communityToken.orEmpty().trim()
        when {
            raw.isBlank() -> ""
            raw.startsWith("Bearer ", ignoreCase = true) -> raw
            else -> "Bearer $raw"
        }
    }

    @Provides
    @Singleton
    fun refresher(store: SessionStore, invalidator: SessionInvalidator): TokenRefresher = MmsTokenRefresh(
        communityToken = { store.current()?.communityToken.orEmpty() },
        vin = { store.current()?.vin.orEmpty() },
        onNewMms = { store.updateMmsToken(it) },
        onCommunityExpired = { invalidator.onExpired(it) },
    )

    @Provides
    @Singleton
    fun invalidator(store: SessionStore): SessionInvalidator = SessionInvalidator { reason ->
        if (store.current() == null) return@SessionInvalidator
        Diag.w("auth", "登录失效 $reason，清会话回登录页")
        store.expire()
    }
}
