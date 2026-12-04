package net.neet.zoom.core.network

import android.content.Context
import android.content.pm.ApplicationInfo
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import net.neet.zoom.core.network.api.IovApi
import net.neet.zoom.core.network.interceptor.ApiSampleInterceptor
import net.neet.zoom.core.network.interceptor.CommunitySignInterceptor
import net.neet.zoom.core.network.interceptor.DiagHttpInterceptor
import net.neet.zoom.core.network.interceptor.TokenRefreshInterceptor
import net.neet.zoom.core.network.interceptor.VcsSignInterceptor
import net.neet.zoom.core.network.session.CommunityTokenSource
import net.neet.zoom.core.network.session.SessionInvalidator
import net.neet.zoom.core.network.session.TokenRefresher
import net.neet.zoom.core.network.session.TokenSource
import net.neet.zoom.core.network.dns.PreferIpv4Dns
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun okHttp(
        @ApplicationContext context: Context,
        tokens: TokenSource,
        community: CommunityTokenSource,
        refresher: TokenRefresher,
        invalidator: SessionInvalidator,
    ): OkHttpClient {
        // 样本落盘带原样车况（含位置），BASIC 日志会把完整 URL 打进 logcat：都只给 Debug 包。
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        return OkHttpClient.Builder()
            .dns(PreferIpv4Dns)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(CommunitySignInterceptor(community))
            .addInterceptor(TokenRefreshInterceptor(tokens, community, refresher, invalidator))
            .addInterceptor(VcsSignInterceptor())
            .apply { if (debuggable) addInterceptor(ApiSampleInterceptor(context)) }
            .addInterceptor(DiagHttpInterceptor())
            .apply {
                if (debuggable) {
                    addInterceptor(HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC })
                }
            }
            .build()
    }

    @Provides
    @Singleton
    fun retrofit(client: OkHttpClient): Retrofit = Retrofit.Builder()
        .baseUrl(IovHosts.API)
        .client(client)
        .build()

    @Provides
    @Singleton
    fun iovApi(retrofit: Retrofit): IovApi = retrofit.create(IovApi::class.java)
}
