package com.specktest.chat.data.remote

import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Streaming

interface ModelApiService {
    @Streaming
    @POST("chat/completions")
    @Headers("Accept: text/event-stream")
    fun streamChat(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody,
    ): Call<ResponseBody>

    @POST("chat/completions")
    @Headers("Accept: application/json")
    fun completeChat(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody,
    ): Call<ResponseBody>
}
