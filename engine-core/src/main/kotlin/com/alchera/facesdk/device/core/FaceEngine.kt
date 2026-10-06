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
 * | [detectFaceInContinuousImage] | `DetectFaceInContinuousImage(InputImage image)` | `ALCFaceDetection.detect(ImageProxy)` |
 * | [detectFaceInSingleImage] | `DetectFaceInSingleImage(InputImage image)` | `ALCFaceDetection.detect(byte[])` |
 * | [resetTrackState] | `ResetTrackState()` | (없음) |
 * | [deinitialize] | `Deinitialize()` | `deInitialize()` |
 *
 * `ALCFaceSDK.startSDK()`는 model 설치, `Initialize`, extension `Enable`, 모델 유효성 확인,
 * `SetMaxDetectableCount` / `SetDetectableSize`까지 한 번에 처리하고 결과를
 * `SDKInstallCallBack.setInstallResult(int)`로 알린다(성공 0, 실패 1).
 * 이 sample은 같은 순서를 [initialize] 안에서 수행하되, 진행 상황은 [EngineObserver]로,
 * 실패 사유는 [EngineResult]의 [EngineError]로 돌려준다.
 *
 * [finalizeRetainedFrames]는 SDK 함수 하나에 대응하지 않는다. 촬영이 끝난 뒤 liveness 판정과
 * 서버 전송용 JPEG 인코딩을 한 번에 처리하는 sample 전용 단계다.
 */
interface FaceEngine {
    val state: EngineState

    suspend fun initialize(
        config: SdkConfig,
        observer: EngineObserver = EngineObserver.None,
    ): EngineResult<EngineInfo>

    /**
     * camera frame 한 장을 `DetectFaceInContinuousImage`로 검출한다.
     *
     * 연속 영상에서는 SDK가 추적을 쓰므로 매 frame 전체 검출을 도는 `DetectFaceInSingleImage`보다 싸다.
     * 새 얼굴을 찾는 간격은 `SetDetectingInterval(n)`으로 정한다.
     *
     * 한때 이 경로가 `CanNotReadModel`로 실패해 single로 우회했는데, 원인은 당시 model manifest에
     * 40개 중 19개만 등재해 추적 model이 설치되지 않은 것이었다. 지금은 manifest 없이 `assets/bin` 전체를 복사한다.
     *
     * 추적이 동작하므로 [DetectedFace.id]가 실제 값을 가진다. ID가 바뀌면 다른 사람이므로
     * liveness frame buffer를 비운다. 얼굴이 사라진 frame도 같은 경계로 본다.
     */
    /**
     * @param retainLimit 모든 검사를 통과한 frame을 engine 안에 몇 장까지 보관할지. `0`이면 보관하지 않는다.
     *  보관한 frame은 [finalizeRetainedFrames]가 쓴다. 촬영 화면이 아닐 때는 `0`을 넘긴다.
     */
    suspend fun detectFaceInContinuousImage(
        frame: FaceFrame,
        retainLimit: Int = 0,
    ): EngineResult<DetectionReport>

    /**
     * 보관한 frame으로 liveness를 판정하고 전송·저장용 JPEG를 만든다. 촬영이 끝난 뒤 한 번 호출한다.
     *
     * 이 두 작업을 촬영 루프 안에서 하면 frame마다 400ms(liveness)와 200ms 안팎(인코딩)이 붙어
     * "수집중" 구간이 그만큼 길어진다. 참고 구현인 Lite sample도 촬영 루프에서는 검사만 하고
     * liveness와 인코딩은 결과 화면에서 처리한다.
     *
     * 보관한 것은 원본 BGR과 native Face다. 그래서 NV21 재변환도, 재검출도 하지 않는다.
     * 호출 후 보관본은 비운다.
     */
    suspend fun finalizeRetainedFrames(crop: FaceCropSpec = FaceCropSpec.SELFIE): EngineResult<CapturedBundle>

    /**
     * 보관본을 버린다. 조건을 벗어난 frame이 나와 처음부터 다시 모을 때 호출한다.
     *
     * liveness가 연속 frame을 전제로 판단하므로 보관본도 연속이어야 한다.
     */
    suspend fun discardRetainedFrames()

    /**
     * 이미 초기화된 SDK에 새 [SdkConfig]를 적용한다. 가능한 한 재초기화를 피한다.
     *
     * 설정을 바꿀 때마다 `Deinitialize` → `Initialize` → warm-up을 다시 돌면 매번 수 초를 기다려야 한다.
     * 실제로 다시 초기화해야 하는 변경은 model set 교체뿐이다. threshold와 검사 기준은 SDK에 넣지 않고
     * Kotlin에서 비교하므로 SDK 호출이 아예 필요 없고, 검출 설정은 `SetMaxDetectableCount` 같은
     * 실시간 setter가 있으며, extension은 살아 있는 instance에도 `Enable()`할 수 있다.
     *
     * SDK에는 extension을 되돌리는 `Disable()`이 없다. 그래서 한 번 켠 extension은 그대로 두고,
     * 추론에서 쓸지 여부만 [SdkConfig.enabledExtensions]로 정한다. 덕분에 Mode를 오가도 초기화가 없다.
     *
     * @return model set이 달라 재초기화가 필요하면 [EngineErrorCode.INVALID_CONFIG] 실패.
     */
    suspend fun reconfigure(config: SdkConfig): EngineResult<EngineInfo>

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
     * 앨범에서 고른 기준 사진에 사용한다. 한 장짜리 입력이라 추적이 의미 없으므로
     * camera frame의 `DetectFaceInContinuousImage`와 달리 `DetectFaceInSingleImage`를 호출한다.
     */
    suspend fun detectFaceInSingleImage(
        jpeg: ByteArray,
        crop: FaceCropSpec = FaceCropSpec.REFERENCE,
    ): EngineResult<SingleImageReport>

    /**
     * 두 얼굴이 같은 사람인지 기기 안에서 판정한다. `FeatureExtension.ComputeDistance`.
     *
     * 특징 vector는 [detectFaceInSingleImage]와 [finalizeRetainedFrames]가 이미 뽑아 둔 것을 쓴다.
     * 이 함수는 거리 계산만 하므로 model 추론이 없고 비용이 사실상 없다.
     *
     * server의 `/compare`와 달리 network가 필요 없지만, **다른 model을 쓰므로 두 결과의
     * 수치를 직접 비교하면 안 된다**. 판정이 엇갈릴 수 있다.
     *
     * @return FEATURE extension이 꺼져 있으면 [EngineErrorCode.INVALID_CONFIG] 실패.
     */
    suspend fun compareFeatures(
        reference: FaceFeature,
        captured: FaceFeature,
    ): EngineResult<FaceMatch>

    /**
     * 새 입력 영상을 시작할 때 호출한다. `ResetTrackState`와 BGR liveness frame buffer를 함께 비운다.
     *
     * Guide(`ResetInputBGRLivenessChecker`): "기존 입력 영상과 다른 새로운 입력 영상이 들어올 시
     * 본 함수를 반드시 호출하여 이전 영상의 프레임을 제거해야 한다."
     *
     * camera frame에 `DetectFaceInContinuousImage`를 쓰므로 SDK가 추적 상태를 들고 있다.
     * 앞사람의 추적 상태가 다음 사람 판정에 섞이지 않도록 함께 비운다.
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
    /** COUNTER 라이선스 활성화. 첫 실행이면 보안키 터치와 PIN 입력을 기다린다. */
    ACTIVATING,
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
    DEVICE_ACTIVATION,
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
    val activation: ActivationInfo? = null,
)

/**
 * COUNTER 라이선스 활성화. `Initialize(model_directory)` 직전에 매번 호출된다.
 *
 * 구현은 `FaceSDK.SetDeviceBinding(device_id, trust_key)`를 반드시 호출해야 한다.
 * 호출하지 않으면 `Initialize`가 `DeviceBindingNotSet`으로 실패한다.
 * - 이미 활성화된 기기(model directory에 파일 `2`가 있음): `trust_key = ""`
 * - 첫 활성화: 보안키 사용 횟수 1회를 차감(credential 삭제)한 뒤 그 credId(hex)
 *
 * 성패의 최종 판정은 `Initialize`가 한다. 여기서는 횟수 차감까지 끝났는지만 돌려준다.
 */
fun interface DeviceActivator {
    suspend fun activate(modelDirectory: java.io.File, progress: (String) -> Unit): EngineResult<ActivationInfo>

    /** COUNTER가 아닌 SDK 빌드용. binding을 호출하지 않는다. */
    data object None : DeviceActivator {
        override suspend fun activate(
            modelDirectory: java.io.File,
            progress: (String) -> Unit,
        ): EngineResult<ActivationInfo> = EngineResult.Success(ActivationInfo(deviceId = "", alreadyActivated = true))
    }
}

data class ActivationInfo(
    val deviceId: String,
    /** 파일 `2`가 이미 있어 보안키를 쓰지 않았다. */
    val alreadyActivated: Boolean,
    /** 이번에 차감한 credential의 credId(hex). 재실행이면 null. */
    val consumedSlotHex: String? = null,
    /** 삭제 후 보안키에 남은 이 라이선스의 사용 가능 횟수. 재실행이면 null(키를 읽지 않음). */
    val remainingSlots: Int? = null,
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
 *  추적이 동작하는 `DetectFaceInContinuousImage`에서만 실제 값이고,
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
 * [FaceEngine.finalizeRetainedFrames]의 결과. 촬영 한 번으로 얻는 것 전부다.
 *
 * @property frames 조건을 통과한 원본 전체 화면. 보관한 순서 그대로다.
 * @property compareFace [frames]의 **마지막 장**을 잘라낸 것. `/compare`의 `image_b`.
 * @property liveness 보관한 frame을 순서대로 넣어 얻은 판정. ANTISPOOFING을 쓰지 않으면 null.
 * @property feature [frames]의 **마지막 장**에서 뽑은 특징 vector. FEATURE를 쓰지 않으면 null.
 *  [FaceEngine.compareFeatures]로 기준 사진과 비교한다.
 */
data class CapturedBundle(
    val frames: List<FaceImage>,
    val compareFace: FaceImage?,
    val liveness: LivenessCheck?,
    val feature: FaceFeature? = null,
)

/**
 * `FeatureExtension.ExtractFeature`가 돌려준 얼굴 특징 vector.
 *
 * 값 자체는 사람이 읽을 수 없고 [FaceEngine.compareFeatures]에 넣는 용도로만 쓴다.
 * 생체정보이므로 화면에 내보내거나 로그로 남기지 않는다.
 */
@JvmInline
value class FaceFeature(val vector: FloatArray)

/**
 * 두 얼굴이 같은 사람인지에 대한 on-device 판정. `FeatureExtension.ComputeDistance` 결과다.
 *
 * server의 `/compare`가 주는 `similarity_confidence`와 **방향이 반대**다.
 * [distance]는 0에 가까울수록 닮은 것이고, server의 similarity는 1에 가까울수록 닮은 것이다.
 * 두 수치를 같은 칸에 나란히 놓으면 오해를 부르므로 화면에서 구분해 표시한다.
 *
 * @property distance 특징 vector 사이의 거리(0~1). 낮을수록 같은 사람이다.
 * @property threshold 같은 사람으로 볼 최대 거리. [SdkConfig.faceMatchThreshold].
 * @property confidence 같은 사람일 확률(0~1). [distance]를 다른 사람 분포와 비교해 환산한 값이다.
 */
data class FaceMatch(
    val distance: Float,
    val threshold: Float,
    val confidence: Float,
) {
    val isMatch: Boolean get() = distance <= threshold

    companion object {
        /** [confidence]는 [distance]에서 유도되는 값이므로 따로 넘겨받지 않는다. */
        fun of(distance: Float, threshold: Float): FaceMatch =
            FaceMatch(distance, threshold, FaceMatchConfidence.of(distance))
    }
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
    /**
     * `AntispoofingExtension.CheckLivenessFromBGRImage`.
     *
     * 촬영 루프에서는 항상 null이다. liveness는 수집이 끝난 뒤
     * [FaceEngine.finalizeRetainedFrames]에서 한 번에 판정한다.
     */
    val liveness: LivenessCheck? = null,
    /** 이 frame까지 engine이 보관한 통과 frame 수. 촬영 진행률로 쓴다. */
    val retainedFrames: Int = 0,
)

/**
 * [detectFaceInSingleImage] 결과.
 *
 * @property feature 이 얼굴의 특징 vector. FEATURE extension을 쓰지 않으면 null.
 */
data class SingleImageReport(
    val face: DetectedFace,
    val croppedFace: FaceImage,
    val inferenceMs: Long,
    val feature: FaceFeature? = null,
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
