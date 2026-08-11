package com.alchera.facesdk.device.server

import com.google.gson.annotations.SerializedName

/**
 * Face Server REST API의 contract.
 *
 * 값은 Alchera Face Trust Lite Android sample(FaceSDKLite-CS-Kotlin 2.0.9)의 `Constants`,
 * `RetrofitService`, response DTO에서 그대로 옮겼다. 암호화 mode(`encrypt_mode`,
 * `encrypted_image_*`, `encrypted_images`)는 이 sample의 범위에서 제외한다.
 */
object FaceServerContract {
    /** Lite sample `Constants.SERVER_URL`. 실제 운영 주소는 고객사에서 지정한다. */
    const val DEFAULT_BASE_URL = "https://stg-face.useb.co.kr/"

    /** Lite sample `Constants.SERVER_SUCCESS_RETURN_CODE`. */
    const val SUCCESS_RETURN_CODE = "SUCC-0000"

    const val COMPARE_PATH = "compare"
    const val LIVENESS_MULTIFRAME_PATH = "liveness/multiframe/v2"

    /** `/compare`의 `image_a_validate`. 기준(등록) 사진은 서버 validation을 수행하지 않는다. */
    const val IMAGE_A_VALIDATE = "N"

    /** `/compare`의 `image_b_validate`. 촬영한 셀피는 서버 validation을 수행한다. */
    const val IMAGE_B_VALIDATE = "Y"

    /** liveness multiframe zip에 담는 frame의 확장자. `filename_extension` 파트로도 전송한다. */
    const val FRAME_EXTENSION = "jpg"

    const val LIVENESS_ZIP_FILE_NAME = "multiframe.zip"
}

/**
 * `/compare` 응답의 `match_result`.
 *
 * Lite Guide: "match_result 값은 각각 자동승인(1), 수동확인(2), 자동거부(3) 로 구분된다."
 * Lite sample의 `SimilarityConfidenceResult.isMatch`는 `matchResult == 1`이다.
 */
enum class MatchResult(val code: Int) {
    AUTO_APPROVE(1),
    MANUAL_REVIEW(2),
    AUTO_REJECT(3),
    UNKNOWN(-1),
    ;

    val isMatch: Boolean get() = this == AUTO_APPROVE

    companion object {
        fun from(code: Int): MatchResult = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/**
 * 서버가 `return_code`로 내려주는 실패 사유를 사용자 문구로 변환한다.
 * Lite sample `Constants.convertFromFaceCompareReturnCodeToMessage` /
 * `convertFromLivenessReturnCodeToMessage`와 동일한 매핑이다.
 */
object ServerReturnCode {
    private const val BAD_ENVIRONMENT_MESSAGE =
        "촬영 환경이 좋지 않습니다.\n역광환경을 벗어나주시거나 얼굴이 머리카락 등에 의해 가려졌는지 확인해주세요."

    /** `image_a`(기준 사진)에서 발생한 실패 코드. */
    val COMPARE_IMAGE_A_FAIL_CODES = listOf("FAIL-A000")

    /** `image_b`(촬영 셀피)에서 발생한 실패 코드. */
    val COMPARE_IMAGE_B_FAIL_CODES = listOf(
        "FAIL-B000",
        "FAIL-B001",
        "FAIL-B002",
        "FAIL-B003",
        "FAIL-B004",
        "FAIL-B005",
        "FAIL-B006",
    )

    fun isSuccess(returnCode: String?): Boolean =
        returnCode.equals(FaceServerContract.SUCCESS_RETURN_CODE, ignoreCase = true)

    fun compareMessage(returnCode: String?): String? = when (returnCode) {
        "FAIL-A000", "FAIL-B000" -> "얼굴이 감지되지 않았습니다."
        "FAIL-B001" -> "좀 더 가까이 촬영해주세요."
        "FAIL-B002" -> "좀 더 떨어져서 촬영해주세요"
        "FAIL-B003" -> "정면을 바라봐 주세요."
        "FAIL-B004" -> "마스크를 벗어 주세요."
        "FAIL-B005", "FAIL-B006" -> BAD_ENVIRONMENT_MESSAGE
        else -> null
    }

    fun livenessMessage(returnCode: String?): String? = when (returnCode) {
        "FAIL-0000" -> "얼굴이 감지되지 않았습니다."
        "FAIL-0001" -> "조금 더 다가오세요"
        "FAIL-0002" -> "조금 멀리 떨어지세요"
        "FAIL-0003" -> "정면을 바라봐 주세요"
        "FAIL-0004" -> "마스크를 벗어 주세요."
        "FAIL-0005", "FAIL-0007" -> BAD_ENVIRONMENT_MESSAGE
        "FAIL-0006" -> "가운데로 오세요."
        "FAIL-0008" -> "고개를 들어주세요."
        "FAIL-0009" -> "고개를 숙여주세요."
        "FAIL-0010" -> "고개를 기울이지 말아주세요."
        else -> null
    }
}

data class ReturnMessage(
    @SerializedName("return_code") val returnCode: String? = null,
    @SerializedName("return_msg") val returnMsg: String? = null,
)

data class ThresholdRange(
    @SerializedName("min") val min: Float = 0f,
)

data class ThresholdInfo(
    /** Face Server에 설정된 "자동승인" 기준 임계치. */
    @SerializedName("auto_approve") val autoApprove: ThresholdRange = ThresholdRange(),
)

data class FaceCompareResponse(
    @SerializedName("similarity_confidence") val similarityConfidence: Float = 0f,
    @SerializedName("match_result") val matchResult: Int = 0,
    @SerializedName("return_msg") val returnMessage: ReturnMessage? = null,
    @SerializedName("threshold_info") val thresholdInfo: ThresholdInfo = ThresholdInfo(),
)

data class FaceLivenessMultiFrameResponse(
    @SerializedName("confidence") val confidence: Float = 0f,
    @SerializedName("is_live") val isLive: Boolean = false,
    @SerializedName("return_msg") val returnMessage: ReturnMessage? = null,
    @SerializedName("threshold_info") val thresholdInfo: ThresholdInfo = ThresholdInfo(),
)
