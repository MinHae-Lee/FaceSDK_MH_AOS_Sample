package com.alchera.facesdk.device.server

import com.google.gson.GsonBuilder
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

/**
 * Face Server 접속 설정.
 *
 * @property baseUrl `http://` 또는 `https://`로 시작하고 `/`로 끝나야 한다.
 *  비워두면 [FaceServerContract.DEFAULT_BASE_URL]을 사용한다.
 * @property writeTimeoutSeconds liveness multiframe zip 업로드가 OkHttp 기본 write timeout(10초)을
 *  넘길 수 있어 별도로 늘려 잡는다.
 */
data class FaceServerConfig(
    val baseUrl: String = FaceServerContract.DEFAULT_BASE_URL,
    val connectTimeoutSeconds: Long = 30,
    val readTimeoutSeconds: Long = 30,
    val writeTimeoutSeconds: Long = 60,
) {
    /** 실제 요청에 사용할 주소. 입력을 지우면 기본 주소로 되돌아간다. */
    val resolvedBaseUrl: String get() = baseUrl.ifBlank { FaceServerContract.DEFAULT_BASE_URL }

    val isConfigured: Boolean get() = validate() == null

    /** 설정이 올바르지 않으면 사용자에게 보여줄 사유를 반환한다. 올바르면 null. */
    fun validate(): String? = when {
        !resolvedBaseUrl.startsWith("http://") && !resolvedBaseUrl.startsWith("https://") ->
            "Server URL은 http:// 또는 https://로 시작해야 합니다."
        !resolvedBaseUrl.endsWith("/") -> "Server URL은 '/'로 끝나야 합니다."
        connectTimeoutSeconds !in 1..300 || readTimeoutSeconds !in 1..300 || writeTimeoutSeconds !in 1..300 ->
            "timeout은 1~300초 범위여야 합니다."
        else -> null
    }
}

/**
 * [FaceServerConfig]로 Retrofit [FaceServerApi]를 만든다.
 *
 * HTTP body logging은 붙이지 않는다. 이 채널로 얼굴 이미지가 오가므로 logcat에 남기면
 * 개인정보가 단말에 평문으로 쌓인다. 통신을 들여다봐야 할 때만 일시적으로
 * `HttpLoggingInterceptor`를 debug build에 추가하고, 반드시 되돌린다.
 */
object FaceServerClient {
    fun create(config: FaceServerConfig): FaceServerApi {
        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(config.connectTimeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(config.readTimeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(config.writeTimeoutSeconds, TimeUnit.SECONDS)
            .build()
        val gson = GsonBuilder().setLenient().create()
        return Retrofit.Builder()
            .baseUrl(config.resolvedBaseUrl)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(FaceServerApi::class.java)
    }
}
