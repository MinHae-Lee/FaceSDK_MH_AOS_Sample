package com.alchera.facesdk.device.core

/**
 * FaceSDK lifecycle을 감싼 contract.
 *
 * 함수 이름은 Alchera FaceSDK Developer Guide v1.16.4의 Java API를 그대로 따르고,
 * AAR wrapper인 `ALCFaceSDK`가 같은 일을 하는 함수는 세 번째 열에 적었다.
 *
 * | [FaceEngine] | FaceSDK Java API | `ALCFaceSDK` |
 * |---|---|---|
 * | [initialize] | `Initialize(String model_directory)` + 각 extension `Enable(boolean)` | `startSDK()` → `installModel()` |
 * | [detectFaceInSingleImage] | `DetectFaceInSingleImage(InputImage image)` | `ALCFaceDetection.detect(ImageProxy)` / `detect(byte[], Camera.Parameters)` |
 * | [resetTrackState] | `ResetTrackState()` | (없음) |
 * | [deinitialize] | `Deinitialize()` | `deInitialize()` |
 *
 * `ALCFaceSDK.startSDK()`는 model 설치, `Initialize`, extension `Enable`, 모델 유효성 확인,
 * `SetMaxDetectableCount` / `SetDetectableSize`까지 한 번에 처리하고 결과를
 * `SDKInstallCallBack.setInstallResult(int)`로 알린다(성공 0, 실패 1).
 * 이 sample은 같은 순서를 [initialize] 안에서 수행하되, 진행 상황은 [EngineObserver]로,
 * 실패 사유는 [EngineResult]의 [EngineError]로 돌려준다.
 *
 * [captureFaceImage]는 SDK 함수가 아니라, 이미 검출이 끝난 frame을 서버 전송용 JPEG로 인코딩하는
 * sample 전용 helper다.
 */
interface FaceEngine {
    val state: EngineState

    suspend fun initialize(
        config: SdkConfig,
        observer: EngineObserver = EngineObserver.None,
    ): EngineResult<EngineInfo>

    /**
     * camera frame 한 장을 `DetectFaceInSingleImage`로 검출한다.
     *
     * Guide는 연속 영상에 `DetectFaceInContinuousImage`를 권하지만, 이 sample은 참고 구현인
     * `ALCFaceDetection.detect(ImageProxy)`와 동일하게 매 frame `DetectFaceInSingleImage`를 호출한다.
     * 이 sample이 사용하는 model package에서 추적 경로가 동작하지 않기 때문이며, 추적을 쓰지 않아도
     * 판정에 필요한 box/pose/landmark는 모두 얻을 수 있다.
     *
     * Guide: "추적이 작동할 수 없는 환경이므로 얼굴 ID는 -1로 할당된다."
     * 따라서 [DetectedFace.id]로 얼굴이 바뀌었는지 구분할 수 없고, liveness frame buffer는
     * 얼굴이 검출되지 않은 frame을 기준으로 비운다.
     */
    suspend fun detectFaceInSingleImage(frame: FaceFrame): EngineResult<DetectionReport>

    /**
     * 검출 결과만 필요한 경로. `DetectFaceInSingleImage`까지만 호출하고 extension 계산은 건너뛴다.
     *
     * 화면 방향 자동 보정은 같은 frame을 네 방향으로 돌려 가며 검출을 시도하므로 frame당 추론이
     * 4배가 된다. landmark/mask/quality/liveness는 방향 판정에 쓰이지 않으므로 여기서는 계산하지 않는다.
     * liveness frame buffer도 건드리지 않아 보정이 촬영 진행 상황에 영향을 주지 않는다.
     */
    suspend fun probeFaces(frame: FaceFrame): EngineResult<List<DetectedFace>>

    /**
     * 단일 JPEG에서 얼굴을 검출하고 [crop] 기준으로 잘라낸 JPEG를 함께 반환한다.
     * 앨범에서 고른 기준 사진에 사용하며, camera frame과 같은 `DetectFaceInSingleImage`를 호출한다.
     */
    suspend fun detectFaceInSingleImage(
        jpeg: ByteArray,
        crop: FaceCropSpec = FaceCropSpec.REFERENCE,
    ): EngineResult<SingleImageReport>

    /**
     * 이미 검출이 끝난 camera frame을 서버 전송용 JPEG로 인코딩한다.
     * [box]는 같은 frame의 [DetectionReport]에서 얻은 값이어야 좌표계가 일치한다.
     */
    suspend fun captureFaceImage(
        frame: FaceFrame,
        box: FaceBox,
        crop: FaceCropSpec = FaceCropSpec.SELFIE,
    ): EngineResult<CapturedFaceImage>

    /**
     * 새 입력 영상을 시작할 때 호출한다. `ResetTrackState`와 BGR liveness frame buffer를 함께 비운다.
     *
     * Guide(`ResetInputBGRLivenessChecker`): "기존 입력 영상과 다른 새로운 입력 영상이 들어올 시
     * 본 함수를 반드시 호출하여 이전 영상의 프레임을 제거해야 한다."
     *
     * 이 sample은 추적을 쓰지 않으므로 `ResetTrackState` 자체는 사실상 무해한 호출이지만,
     * SDK가 들고 있을 수 있는 이전 추적 상태까지 확실히 비우기 위해 함께 호출한다.
     */
    suspend fun resetTrackState(): EngineResult<Unit>

    /** `Deinitialize()`를 호출해 SDK가 점유한 자원을 반납한다. `ALCFaceSDK.deInitialize()`와 같다. */
    suspend fun deinitialize(): EngineResult<Unit>
}

fun interface EngineObserver {
    fun onProgress(progress: EngineProgress)

    data object None : EngineObserver {
        override fun onProgress(progress: EngineProgress) = Unit
    }
}

enum class EngineState {
    NEW,
    PREPARING_MODEL,
    INITIALIZING_CORE,
    ENABLING_EXTENSIONS,
    WARMING_UP,
    READY,
    FAILED,
    DEINITIALIZED,
}

enum class EngineStage {
    MODEL_PREPARE,
    NATIVE_LOAD,
    CORE_INITIALIZE,
    EXTENSION_ENABLE,
    WARMUP,
    INFERENCE,
    DEINITIALIZE,
}

data class EngineProgress(
    val state: EngineState,
    val stage: EngineStage,
    val message: String,
    val elapsedMs: Long? = null,
)

data class StageTiming(
    val stage: EngineStage,
    val elapsedMs: Long,
)

/**
 * @property sdkVersion `FaceSDK.GetSDKVersion()`
 * @property licenseExpireDate `FaceSDK.GetLicenseExpireDate()`. 조회에 실패하면 null.
 *  `ALCFaceSDK.getLicenseExpireDate()`는 같은 값을 static 함수
 *  `FaceSDK.GetLicenseExpireDateFromLicFileDir(licenseDir)`로 읽는다. 이 sample은 `Initialize` 이후에만
 *  조회하므로 license 경로를 다시 넘길 필요가 없는 instance 함수를 쓴다.
 * @property enabledExtensions `IsEnabled()`로 활성화가 확인된 extension 목록
 */
data class EngineInfo(
    val sdkVersion: String,
    val licenseExpireDate: String?,
    val modelSetId: String,
    val modelDirectory: String,
    val enabledExtensions: Set<SdkExtension>,
    val timings: List<StageTiming>,
)

/** Guide 상 SDK가 고정으로 정의한 값 및 호출 규칙. */
object FaceSdkLimits {
    /**
     * `CheckLivenessFromBGRImage(InputImage, Face)` 사용 시 필요한 연속 호출 횟수.
     *
     * Guide: "4장의 연속된 얼굴을 기준으로 판단한다. ... 한 개의 image를 매개변수로 받는 인터페이스
     * 사용 시 최소 4회 이상 호출하여야 유효한 값을 얻을 수 있다."
     */
    const val REQUIRED_BGR_LIVENESS_FRAMES = 4

    /** `AlignFaceImage`가 생성하는 정렬 얼굴 영상의 고정 크기(폭 112, 높이 112). */
    const val ALIGNED_FACE_IMAGE_SIZE = 112
}

/**
 * CameraX frame을 `FaceSDK.GetInputImageFromNV21Buffer(byte[], int, int, int, boolean)`에 전달하기 위한 입력.
 *
 * @property rotationDegrees SDK의 `direction` 인자로 변환된다(`rotationDegrees / 90`).
 * @property mirrored 전면 camera 좌우 반전 여부.
 */
data class FaceFrame(
    val nv21: ByteArray,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val mirrored: Boolean,
    val timestampNanos: Long,
) {
    fun validate(): ConfigViolation? {
        if (width <= 0 || height <= 0) {
            return ConfigViolation("frame.size", "width와 height는 0보다 커야 합니다.")
        }
        if (rotationDegrees !in setOf(0, 90, 180, 270)) {
            return ConfigViolation("frame.rotationDegrees", "0, 90, 180, 270 중 하나여야 합니다.")
        }
        val expected = width.toLong() * height.toLong() * 3L / 2L
        if (expected > Int.MAX_VALUE || nv21.size < expected.toInt()) {
            return ConfigViolation("frame.nv21", "NV21 buffer 크기가 ${width}x$height 입력보다 작습니다.")
        }
        return null
    }
}

/** `com.alcherainc.facesdk.type.Box`. 좌상단 좌표와 크기. */
data class FaceBox(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
)

/** `com.alcherainc.facesdk.type.Pose`. 필드 이름은 SDK의 `yaw_degree` / `pitch_degree` / `roll_degree`와 대응한다. */
data class FacePose(
    val yawDegree: Float,
    val pitchDegree: Float,
    val rollDegree: Float,
)

/**
 * `com.alcherainc.facesdk.type.Face`.
 *
 * @property id "이전 장면에서 추적된 얼굴을 구분할 수 있는 얼굴의 고유한 ID".
 *  `DetectFaceInSingleImage`로 검출한 경우 `-1`이다.
 */
data class DetectedFace(
    val id: Int,
    val box: FaceBox,
    val pose: FacePose,
)

/**
 * confidence와 기준값, 판정 결과를 함께 담는 타입.
 * Lite Guide의 `ALCFaceQuality` / `ALCFaceLandmark`(threshold, confidence, isValid)와 동일한 구성이다.
 */
data class ThresholdCheck(
    val confidence: Float,
    val threshold: Float,
    val isValid: Boolean,
) {
    companion object {
        /** confidence가 threshold 이상일 때 통과. quality / landmark / liveness가 이 방향을 사용한다. */
        fun atLeast(confidence: Float, threshold: Float) =
            ThresholdCheck(confidence, threshold, confidence >= threshold)
    }
}

/**
 * `AttributeExtension.CheckMask`의 결과.
 *
 * Lite Guide `faceMaskThreshold`: "Threshold 보다 낮을 경우 마스크 착용으로 판단".
 * 즉 [confidence]가 낮을수록 마스크 착용으로 본다. 다른 check와 판정 방향이 반대이므로 별도 타입으로 둔다.
 */
data class MaskCheck(
    val confidence: Float,
    val threshold: Float,
    val isMasked: Boolean,
) {
    companion object {
        fun of(confidence: Float, threshold: Float) =
            MaskCheck(confidence, threshold, confidence < threshold)
    }
}

/**
 * `AntispoofingExtension.CheckLivenessFromBGRImage`의 결과.
 *
 * @property collectedFrames 현재까지 연속 입력된 frame 수.
 *  [FaceSdkLimits.REQUIRED_BGR_LIVENESS_FRAMES] 미만이면 [check]는 null이다.
 */
data class LivenessCheck(
    val collectedFrames: Int,
    val check: ThresholdCheck?,
) {
    val isLive: Boolean get() = check?.isValid == true
}

/**
 * 추론 한 번을 SDK 호출 단위로 나눈 소요 시간(ms).
 *
 * 저사양 장비에서 frame 처리가 느릴 때 "추론이 느리다"만으로는 손댈 곳을 정할 수 없다.
 * 각 단계는 별도의 SDK 호출이고 extension 구성으로 켜고 끌 수 있으므로, 어느 호출이 시간을 쓰는지
 * 알면 그 extension을 끄거나 호출 빈도를 낮추는 판단을 할 수 있다.
 *
 * extension이 꺼져 있어 호출하지 않은 단계는 0이다.
 */
data class InferenceStages(
    /** `GetInputImageFromNV21Buffer`. NV21 회전과 BGR 변환. */
    val inputMs: Long = 0,
    /** `DetectFaceInSingleImage`. */
    val detectMs: Long = 0,
    /** `ComputeLandmarkConfidence`. */
    val landmarkMs: Long = 0,
    /** `AttributeExtension.CheckMask`. */
    val maskMs: Long = 0,
    /** `FeatureExtension.EstimateFaceQuality`. */
    val faceQualityMs: Long = 0,
    /** `AntispoofingExtension.EstimateFaceQualityFromBGRImage`. */
    val antispoofingQualityMs: Long = 0,
    /** `AntispoofingExtension.CheckLivenessFromBGRImage`. */
    val livenessMs: Long = 0,
) {
    /** 단계 이름과 소요 시간. 표시 순서는 실제 호출 순서와 같다. */
    val entries: List<Pair<String, Long>>
        get() = listOf(
            "input" to inputMs,
            "detect" to detectMs,
            "landmark" to landmarkMs,
            "mask" to maskMs,
            "quality" to faceQualityMs,
            "fasQuality" to antispoofingQualityMs,
            "liveness" to livenessMs,
        )

    /** 가장 오래 걸린 단계. 모든 단계가 0이면 null. */
    val slowest: Pair<String, Long>?
        get() = entries.filter { it.second > 0 }.maxByOrNull { it.second }

    /** 호출한 단계만 나열한다. 꺼져 있는 extension까지 적으면 읽기 어렵다. */
    fun describe(): String = entries
        .filter { it.second > 0 }
        .joinToString(" ") { "${it.first}=${it.second}" }
        .ifEmpty { "-" }

    operator fun plus(other: InferenceStages) = InferenceStages(
        inputMs = inputMs + other.inputMs,
        detectMs = detectMs + other.detectMs,
        landmarkMs = landmarkMs + other.landmarkMs,
        maskMs = maskMs + other.maskMs,
        faceQualityMs = faceQualityMs + other.faceQualityMs,
        antispoofingQualityMs = antispoofingQualityMs + other.antispoofingQualityMs,
        livenessMs = livenessMs + other.livenessMs,
    )

    /** window 평균을 낼 때 쓴다. [count]가 0이면 0으로 채운 값을 준다. */
    fun averagedOver(count: Int): InferenceStages {
        if (count <= 0) return InferenceStages()
        return InferenceStages(
            inputMs = inputMs / count,
            detectMs = detectMs / count,
            landmarkMs = landmarkMs / count,
            maskMs = maskMs / count,
            faceQualityMs = faceQualityMs / count,
            antispoofingQualityMs = antispoofingQualityMs / count,
            livenessMs = livenessMs / count,
        )
    }
}

/** camera frame 1장에 대한 검출·판정 결과. */
data class DetectionReport(
    val faces: List<DetectedFace>,
    val inferenceMs: Long,
    /** [inferenceMs]를 SDK 호출 단위로 나눈 값. */
    val stages: InferenceStages = InferenceStages(),
    val validation: FaceValidationResult? = null,
    /** `FeatureExtension.EstimateFaceQuality` (0 ~ 100). FEATURE extension이 꺼져 있으면 null. */
    val faceQuality: ThresholdCheck? = null,
    /** `AntispoofingExtension.EstimateFaceQualityFromBGRImage` (0.0 ~ 1.0). ANTISPOOFING이 꺼져 있으면 null. */
    val antispoofingFaceQuality: ThresholdCheck? = null,
    /** `FaceSDK.ComputeLandmarkConfidence` (0.0 ~ 1.0). */
    val landmark: ThresholdCheck? = null,
    /** `AttributeExtension.CheckMask`. ATTRIBUTE extension이 꺼져 있으면 null. */
    val mask: MaskCheck? = null,
    /** `AntispoofingExtension.CheckLivenessFromBGRImage`. ANTISPOOFING이 꺼져 있으면 null. */
    val liveness: LivenessCheck? = null,
)

/** [detectFaceInSingleImage] 결과. */
data class SingleImageReport(
    val face: DetectedFace,
    val croppedFace: FaceImage,
    val inferenceMs: Long,
)

/** [captureFaceImage] 결과. 서버 전송에 그대로 사용한다. */
data class CapturedFaceImage(
    /** liveness multiframe 전송용 전체 화면 JPEG. */
    val fullFrame: FaceImage,
    /** `/compare` 전송용 얼굴 crop JPEG. */
    val croppedFace: FaceImage,
)

data class FaceImage(
    val jpeg: ByteArray,
    val width: Int,
    val height: Int,
)

/**
 * 얼굴 box 주변을 잘라 지정한 폭으로 resize하는 규격.
 * 기존 AAR의 `ALCImageUtil.croppedFace(bitmap, face, ratio, resizeWidth)` 계산과 동일하다.
 *
 * @property resizeWidth 결과 JPEG의 폭. 높이는 원본 비율을 유지한다.
 * @property marginRatio 얼굴 box 상하좌우에 추가할 여백 비율.
 */
data class FaceCropSpec(
    val resizeWidth: Int,
    val marginRatio: Float,
) {
    companion object {
        /** 앨범에서 고른 기준 사진용. Lite sample의 `COMPARING_IMAGE_RESIZE_WIDTH`(150) / `COMPARING_FACE_RATIO`(0.25). */
        val REFERENCE = FaceCropSpec(resizeWidth = 150, marginRatio = 0.25f)

        /** 촬영한 셀피용. Lite sample의 `DETECTED_FACE_IMAGE_RESIZE_WIDTH`(200) / `DETECTED_FACE_RATIO`(0.33). */
        val SELFIE = FaceCropSpec(resizeWidth = 200, marginRatio = 0.33f)
    }
}
