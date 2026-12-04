package net.neet.zoom.core.network.api

import okhttp3.ResponseBody
import retrofit2.http.FieldMap
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.HeaderMap
import retrofit2.http.POST
import retrofit2.http.QueryMap
import retrofit2.http.Url

interface IovApi {
    @GET
    suspend fun get(@Url url: String, @QueryMap query: Map<String, String>): ResponseBody

    @FormUrlEncoded
    @POST
    suspend fun postForm(@Url url: String, @FieldMap fields: Map<String, String>): ResponseBody

    @retrofit2.http.Headers("Content-Type: application/json")
    @POST
    suspend fun postJson(
        @Url url: String,
        @retrofit2.http.Body body: okhttp3.RequestBody,
        @HeaderMap headers: Map<String, String> = emptyMap(),
    ): ResponseBody
}
