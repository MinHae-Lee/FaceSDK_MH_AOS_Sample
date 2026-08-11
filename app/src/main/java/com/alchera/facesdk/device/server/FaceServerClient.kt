package com.alchera.facesdk.device.server

import com.google.gson.GsonBuilder
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

/**
 * Face Server 접속 설정.
 *
 * @property baseUrl `http://` 또는 `https://`로 시작하고 `/`로 끝나야 한다.
 *  비워두면 [FaceServerContract.DEFAULT_BASE_URL]을 사용한다.
 * @property writeTimeoutSeconds liveness multiframe zip 업로드가 OkHttp 기본 write timeout(10초)을
 *  넘길 수 있어 별도로 늘려 잡는다.
 * @property logLevel [HttpLogLevel.BODY]는 얼굴 이미지 multipart 전체를 logcat에 남기므로 사용하지 않는다.
 */
data class FaceServerConfig(
    val baseUrl: String = FaceServerContract.DEFAULT_BASE_URL,
    val connectTimeoutSeconds: Long = 30,
    val readTimeoutSeconds: Long = 30,
    val writeTimeoutSeconds: Long = 60,
    val logLevel: HttpLogLevel = HttpLogLevel.NONE,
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

enum class HttpLogLevel {
    NONE,
    BASIC,
    HEADERS,
    BODY,
}

/** [FaceServerConfig]로 Retrofit [FaceServerApi]를 만든다. */
object FaceServerClient {
    fun create(config: FaceServerConfig): FaceServerApi {
        val logging = HttpLoggingInterceptor().apply {
            level = when (config.logLevel) {
                HttpLogLevel.NONE -> HttpLoggingInterceptor.Level.NONE
                HttpLogLevel.BASIC -> HttpLoggingInterceptor.Level.BASIC
                HttpLogLevel.HEADERS -> HttpLoggingInterceptor.Level.HEADERS
                HttpLogLevel.BODY -> HttpLoggingInterceptor.Level.BODY
            }
        }
        val okHttpClient = OkHttpClient.Builder()
            .addInterceptor(logging)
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
