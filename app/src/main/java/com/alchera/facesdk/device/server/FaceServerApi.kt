package com.alchera.facesdk.device.server

import okhttp3.MultipartBody
import retrofit2.Response
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part

/**
 * Face Server multipart API.
 *
 * 경로는 상대 경로로 선언해 `baseUrl`에 하위 path가 있어도 유지되도록 한다.
 * `@Part` 이름은 Retrofit이 사용하지 않으며, 실제 form field 이름은
 * [MultipartBody.Part.createFormData]에 전달한 값이다. [FaceServerRepository] 참고.
 */
interface FaceServerApi {
    /** 두 얼굴 이미지의 매칭을 요청한다. */
    @Multipart
    @POST(FaceServerContract.COMPARE_PATH)
    suspend fun compare(
        @Part imageA: MultipartBody.Part,
        @Part imageB: MultipartBody.Part,
        @Part imageAValidate: MultipartBody.Part,
        @Part imageBValidate: MultipartBody.Part,
    ): Response<FaceCompareResponse>

    /** 연속 촬영한 frame들을 zip으로 묶어 liveness 판정을 요청한다. */
    @Multipart
    @POST(FaceServerContract.LIVENESS_MULTIFRAME_PATH)
    suspend fun livenessMultiFrame(
        @Part images: MultipartBody.Part,
        @Part frameCounts: MultipartBody.Part,
        @Part filenameExtension: MultipartBody.Part,
    ): Response<FaceLivenessMultiFrameResponse>
}
