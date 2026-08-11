package com.alchera.facesdk.device.core

import kotlin.math.abs

/**
 * `Box`와 `Pose`만으로 판정할 수 있는 항목의 결과.
 * `ALCFaceValidationInfo`와 같은 항목을 같은 이름으로 노출한다.
 *
 * pitch 항목은 Lite Guide 표의 설명이 서로 어긋나 있어 `ALCFaceSDK`의 구현과
 * `ALCFaceResult` 주석을 기준으로 삼는다. SDK는 고개를 숙일수록 `pitchDegree`가 커진다.
 * - [isValidPitchOver] : `pitchDegree < ` [FaceValidationRules.pitchMax]. 실패하면 고개를 과하게 숙인 상태다.
 * - [isValidPitchUnder] : `pitchDegree > ` [FaceValidationRules.pitchMin]. 실패하면 고개를 과하게 든 상태다.
 */
data class FaceValidationInfo(
    val isFaceDetected: Boolean,
    val isValidYaw: Boolean,
    val isValidPitchOver: Boolean,
    val isValidPitchUnder: Boolean,
    val isValidRoll: Boolean,
    val isValidSizeMin: Boolean,
    val isValidSizeMax: Boolean,
    val isValidPosition: Boolean,
) {
    val isValidPose: Boolean
        get() = isValidYaw && isValidPitchOver && isValidPitchUnder && isValidRoll

    val isValid: Boolean
        get() = isFaceDetected && isValidPose && isValidSizeMin && isValidSizeMax && isValidPosition

    companion object {
        val NO_FACE = FaceValidationInfo(
            isFaceDetected = false,
            isValidYaw = false,
            isValidPitchOver = false,
            isValidPitchUnder = false,
            isValidRoll = false,
            isValidSizeMin = false,
            isValidSizeMax = false,
            isValidPosition = false,
        )

        val ALL_VALID = FaceValidationInfo(
            isFaceDetected = true,
            isValidYaw = true,
            isValidPitchOver = true,
            isValidPitchUnder = true,
            isValidRoll = true,
            isValidSizeMin = true,
            isValidSizeMax = true,
            isValidPosition = true,
        )
    }
}

data class FaceValidationResult(
    val profile: ValidationProfile,
    val info: FaceValidationInfo,
    /** 판정에 실제로 쓰인 실측값. 얼굴을 찾지 못했거나 profile이 `DISABLED`면 null. */
    val measurement: FaceValidationMeasurement? = null,
) {
    val passed: Boolean get() = info.isValid
}

/**
 * [FaceValidationEvaluator]가 [FaceValidationRules]와 비교한 실측값.
 *
 * 기준값을 조정할 때 "얼마나 모자란지"를 알아야 하는데, [FaceValidationInfo]의 통과 여부만으로는
 * 알 수 없다. 각 값의 단위는 대응하는 rule 필드와 같다.
 */
data class FaceValidationMeasurement(
    /** `box.width / imageWidth`. [FaceValidationRules.faceWidthMinRate], [FaceValidationRules.faceWidthMaxRate]와 비교한다. */
    val faceWidthRate: Float,
    /** `box.height / imageHeight`. [FaceValidationRules.faceHeightMaxRate]와 비교한다. */
    val faceHeightRate: Float,
    /** 얼굴 중심과 화면 중심의 가로 거리(px). */
    val centerOffsetXPx: Float,
    /** 얼굴 중심과 화면 중심의 세로 거리(px). */
    val centerOffsetYPx: Float,
    /** `imageWidth / facePositionWidthRate`로 계산한 가로 허용 오차(px). rate가 0이면 null(미검사). */
    val allowedOffsetXPx: Float?,
    /** `imageHeight / facePositionHeightRate`로 계산한 세로 허용 오차(px). rate가 0이면 null(미검사). */
    val allowedOffsetYPx: Float?,
)

/**
 * `ALCFaceValidation.extractFaceStatus`와 같은 항목을 같은 계산식으로 판정한다.
 *
 * 각 계산식은 `ALCFaceSDK`의 `checkValidYaw` / `checkValidPitchUnder` / `checkValidPitchOver` /
 * `checkValidRoll` / `checkFaceMinSize` / `checkFaceMaxSize` / `checkFaceMaxHeightSize` /
 * `checkPosition` 구현을 그대로 옮긴 것이며, 모든 기준값은 `0`이면 검사하지 않는다.
 */
object FaceValidationEvaluator {
    fun evaluate(
        profile: ValidationProfile,
        rules: FaceValidationRules?,
        face: DetectedFace,
        imageWidth: Int,
        imageHeight: Int,
    ): FaceValidationResult {
        rules ?: return FaceValidationResult(profile, FaceValidationInfo.ALL_VALID)
        if (imageWidth <= 0 || imageHeight <= 0) {
            return FaceValidationResult(profile, FaceValidationInfo.NO_FACE)
        }

        val pose = face.pose
        val widthRate = face.box.width / imageWidth
        val heightRate = face.box.height / imageHeight
        val faceCenterX = face.box.x + face.box.width / 2f
        val faceCenterY = face.box.y + face.box.height / 2f

        return FaceValidationResult(
            profile = profile,
            info = FaceValidationInfo(
                isFaceDetected = true,
                isValidYaw = rules.yawMax == 0f || abs(pose.yawDegree) < rules.yawMax,
                isValidPitchOver = rules.pitchMax == 0f || pose.pitchDegree < rules.pitchMax,
                isValidPitchUnder = rules.pitchMin == 0f || pose.pitchDegree > rules.pitchMin,
                isValidRoll = rules.rollMax == 0f || abs(pose.rollDegree) < rules.rollMax,
                isValidSizeMin = rules.faceWidthMinRate == 0f || widthRate >= rules.faceWidthMinRate,
                // `ALCFaceValidation`은 높이 검사와 폭 검사를 OR로 묶는다. 둘 다 초과해야 실패로 본다.
                isValidSizeMax = rules.faceHeightMaxRate == 0f || heightRate <= rules.faceHeightMaxRate ||
                    rules.faceWidthMaxRate == 0f || widthRate <= rules.faceWidthMaxRate,
                isValidPosition = isCentered(rules.facePositionWidthRate, imageWidth, faceCenterX) &&
                    isCentered(rules.facePositionHeightRate, imageHeight, faceCenterY),
            ),
            measurement = FaceValidationMeasurement(
                faceWidthRate = widthRate,
                faceHeightRate = heightRate,
                centerOffsetXPx = abs(imageWidth / 2f - faceCenterX),
                centerOffsetYPx = abs(imageHeight / 2f - faceCenterY),
                allowedOffsetXPx = allowedOffset(rules.facePositionWidthRate, imageWidth),
                allowedOffsetYPx = allowedOffset(rules.facePositionHeightRate, imageHeight),
            ),
        )
    }

    private fun allowedOffset(rate: Float, imageSize: Int): Float? =
        if (rate == 0f) null else imageSize / rate

    private fun isCentered(rate: Float, imageSize: Int, faceCenter: Float): Boolean =
        rate == 0f || abs(imageSize / 2f - faceCenter) < imageSize / rate
}

/**
 * `ALCFaceResult`를 그대로 옮긴 촬영 가이드 코드. 상수 이름과 순서를 원본과 맞춘다.
 *
 * 이 sample의 [FaceResultEvaluator]가 실제로 반환하는 값은 `ALCFaceResult`의 부분집합이다.
 * 나머지는 이 sample이 구현하지 않은 기능(occlusion, eye blink, feature 추출, active liveness)에
 * 속하지만, 고객사가 기능을 추가할 때 이름을 다시 만들지 않도록 열거값을 모두 유지한다.
 */
enum class FaceResultCode {
    /** `ok`. 정상 */
    OK,

    /** `errAuth`. 인증 실패(이 sample에서는 liveness 미통과) */
    ERR_AUTH,

    /** `errInit`. 초기화 오류 */
    ERR_INIT,

    /** `errNoFace`. 추출된 얼굴 없음 */
    ERR_NO_FACE,

    /** `errOffCenter`. 얼굴이 중앙에서 벗어남 */
    ERR_OFF_CENTER,

    /** `errPose`. 얼굴 각도(yaw/pitch/roll을 구분하지 않는 통합 코드) */
    ERR_POSE,

    /** `errSoFar`. 얼굴 최소 크기 미충족 */
    ERR_SO_FAR,

    /** `errSoClose`. 얼굴 최대 크기 초과 */
    ERR_SO_CLOSE,

    /** `errOccluded`. 얼굴이 가려져 있음 */
    ERR_OCCLUDED,

    /** `errOnMask`. 마스크 착용 */
    ERR_ON_MASK,

    /** `errNoMask`. 마스크 미착용 */
    ERR_NO_MASK,

    /** `errQuality`. 이미지 적합성 검사 실패 */
    ERR_QUALITY,

    /** `errLandmark`. 랜드마크 추출 실패 */
    ERR_LANDMARK,

    /** `errNoFeature`. 특징 추출 실패 */
    ERR_NO_FEATURE,

    /** `errYaw`. 얼굴을 좌우로 돌렸을 때 */
    ERR_YAW,

    /** `errPitchOver`. 고개를 내렸을 때 */
    ERR_PITCH_OVER,

    /** `errPitchUnder`. 고개를 올렸을 때 */
    ERR_PITCH_UNDER,

    /** `errRoll`. 고개를 기울였을 때 */
    ERR_ROLL,

    /** `errAntispoofingQuality`. 이미지 위변조 적합성 검사 실패 */
    ERR_ANTISPOOFING_QUALITY,

    /** `errEyeClosed`. 눈을 감았을 때 */
    ERR_EYE_CLOSED,

    /** `errMultipleFaces`. 2개 이상의 얼굴이 탐지됨 */
    ERR_MULTIPLE_FACES,

    /** `unknown` */
    UNKNOWN,
}

/**
 * [DetectionReport]를 Lite sample `VerifyFaceFragment.extractDetectionResult`와 같은 우선순위로
 * [FaceResultCode]에 매핑한다. 활성화하지 않은 extension의 항목은 결과가 null이므로 건너뛴다.
 *
 * liveness([FaceResultCode.ERR_AUTH])만 원본에 없는 단계다. Lite sample은 촬영 중
 * `detectionItemValue`에서 liveness를 빼고 서버에서 판정하지만, 이 sample은 Client Mode에서
 * on-device liveness 결과를 그대로 보여주므로 마지막 순서로 덧붙였다.
 */
object FaceResultEvaluator {
    fun evaluate(report: DetectionReport): FaceResultCode {
        val validation = report.validation
        if (report.faces.isEmpty() || validation?.info?.isFaceDetected == false) return FaceResultCode.ERR_NO_FACE
        if (report.mask?.isMasked == true) return FaceResultCode.ERR_ON_MASK

        validation?.info?.let { info ->
            if (!info.isValidSizeMin) return FaceResultCode.ERR_SO_FAR
            if (!info.isValidSizeMax) return FaceResultCode.ERR_SO_CLOSE
            if (!info.isValidYaw) return FaceResultCode.ERR_YAW
            if (!info.isValidPitchOver) return FaceResultCode.ERR_PITCH_OVER
            if (!info.isValidPitchUnder) return FaceResultCode.ERR_PITCH_UNDER
            if (!info.isValidRoll) return FaceResultCode.ERR_ROLL
        }
        if (report.antispoofingFaceQuality?.isValid == false) return FaceResultCode.ERR_ANTISPOOFING_QUALITY
        if (validation?.info?.isValidPosition == false) return FaceResultCode.ERR_OFF_CENTER
        if (report.faceQuality?.isValid == false) return FaceResultCode.ERR_QUALITY
        if (report.landmark?.isValid == false) return FaceResultCode.ERR_LANDMARK
        if (report.liveness?.check?.isValid == false) return FaceResultCode.ERR_AUTH
        return FaceResultCode.OK
    }

    /**
     * Lite sample `VerifyFaceFragment.faceDetectionResultToString`의 문구를 그대로 사용한다.
     * 원본이 `else`로 처리하는 코드는 [DEFAULT_GUIDE_MESSAGE]를 반환한다.
     */
    fun guideMessage(code: FaceResultCode): String = when (code) {
        FaceResultCode.OK -> "움직이지 말아주세요."
        FaceResultCode.ERR_NO_FACE -> "얼굴이 감지되지 않았습니다."
        FaceResultCode.ERR_ON_MASK -> "마스크를 벗어 주세요."
        FaceResultCode.ERR_SO_FAR -> "조금 더 다가오세요"
        FaceResultCode.ERR_SO_CLOSE -> "조금 멀리 떨어지세요"
        FaceResultCode.ERR_YAW -> "정면을 바라봐 주세요."
        FaceResultCode.ERR_PITCH_OVER -> "고개를 들어주세요."
        FaceResultCode.ERR_PITCH_UNDER -> "고개를 숙여주세요."
        FaceResultCode.ERR_ROLL -> "고개를 기울이지 말아주세요."
        FaceResultCode.ERR_OFF_CENTER -> "가운데로 오세요."
        FaceResultCode.ERR_EYE_CLOSED -> "눈을 크게 떠주세요."
        FaceResultCode.ERR_ANTISPOOFING_QUALITY ->
            "얼굴에 그림자, 블러, 빛반사 등이 있어 위조판별에 적합하지 않습니다.\n환경 개선 후 다시 시도해주세요."
        FaceResultCode.ERR_QUALITY, FaceResultCode.ERR_LANDMARK ->
            "촬영 환경이 좋지 않습니다.\n역광환경을 벗어나주시거나 얼굴이 머리카락 등에 의해 가려졌는지 확인해주세요."
        // 원본에 없는 코드. liveness를 화면에 노출하는 이 sample에서만 쓴다.
        FaceResultCode.ERR_AUTH -> "위변조가 감지되었습니다."
        else -> DEFAULT_GUIDE_MESSAGE
    }

    const val DEFAULT_GUIDE_MESSAGE = "원 안에 얼굴을 위치하세요."
}
