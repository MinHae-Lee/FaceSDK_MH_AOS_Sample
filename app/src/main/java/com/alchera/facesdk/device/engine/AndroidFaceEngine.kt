package com.alchera.facesdk.device.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import com.alchera.facesdk.device.core.CapturedBundle
import com.alchera.facesdk.device.core.DetectedFace
import com.alchera.facesdk.device.core.DetectionReport
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineErrorCode
import com.alchera.facesdk.device.core.EngineInfo
import com.alchera.facesdk.device.core.EngineObserver
import com.alchera.facesdk.device.core.EngineProgress
import com.alchera.facesdk.device.core.EngineResult
import com.alchera.facesdk.device.core.EngineStage
import com.alchera.facesdk.device.core.EngineState
import com.alchera.facesdk.device.core.FaceBox
import com.alchera.facesdk.device.core.FaceCropSpec
import com.alchera.facesdk.device.core.FaceEngine
import com.alchera.facesdk.device.core.FaceFrame
import com.alchera.facesdk.device.core.FaceImage
import com.alchera.facesdk.device.core.FacePose
import com.alchera.facesdk.device.core.FaceResultCode
import com.alchera.facesdk.device.core.FaceResultEvaluator
import com.alchera.facesdk.device.core.FaceSdkError
import com.alchera.facesdk.device.core.FaceSdkLimits
import com.alchera.facesdk.device.core.FaceValidationEvaluator
import com.alchera.facesdk.device.core.InferenceStages
import com.alchera.facesdk.device.core.LivenessCheck
import com.alchera.facesdk.device.core.MaskCheck
import com.alchera.facesdk.device.core.SdkConfig
import com.alchera.facesdk.device.core.SdkConfigValidator
import com.alchera.facesdk.device.core.SdkExtension
import com.alchera.facesdk.device.core.SingleImageReport
import com.alchera.facesdk.device.core.StageTiming
import com.alchera.facesdk.device.core.ThresholdCheck
import com.alchera.facesdk.device.core.WarmupMode
import com.alchera.facesdk.device.core.effectiveValidationRules
import com.alchera.facesdk.device.diagnostics.logInfo
import com.alchera.facesdk.device.diagnostics.logWarn
import com.alchera.facesdk.device.model.ModelStore
import com.alchera.facesdk.device.model.PreparedModel
import com.alcherainc.facesdk.AntispoofingExtension
import com.alcherainc.facesdk.AttributeExtension
import com.alcherainc.facesdk.FaceSDK
import com.alcherainc.facesdk.FeatureExtension
import com.alcherainc.facesdk.error.Error as NativeError
import com.alcherainc.facesdk.type.Face as NativeFace
import com.alcherainc.facesdk.type.InputImage
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * `AlcheraFaceSDK.jar`(FaceSDK 1.16.4 API)을 감싼 [FaceEngine] 구현.
 *
 * SDK 함수 호출 순서와 `last_error` 확인 규칙은 Alchera FaceSDK Developer Guide를 따른다.
 * 같은 SDK instance에 대한 native 호출은 [operationMutex]로 직렬화한다.
 */
class AndroidFaceEngine(
    context: Context,
    private val modelStore: ModelStore = ModelStore(context),
) : FaceEngine {
    private val appContext = context.applicationContext
    private val operationMutex = Mutex()

    @Volatile
    override var state: EngineState = EngineState.NEW
        private set

    private var sdk: FaceSDK? = null
    private var featureExtension: FeatureExtension? = null
    private var attributeExtension: AttributeExtension? = null
    private var antispoofingExtension: AntispoofingExtension? = null
    private var activeConfig: SdkConfig? = null
    private var engineInfo: EngineInfo? = null
    private var livenessFrameCount = 0

    /** `DetectFaceInContinuousImage`가 주는 추적 ID. 대상이 바뀌었는지 판단하는 데만 쓴다. */
    private var lastFaceId: Int? = null

    /**
     * 모든 검사를 통과해 촬영본으로 확정된 frame.
     *
     * 원본 BGR([InputImage])과 native [NativeFace]를 함께 들고 있다. liveness와 JPEG 인코딩은
     * [finalizeRetainedFrames]가 이것으로 처리하므로 NV21 재변환도 재검출도 필요 없다.
     * 장당 `width * height * 3` byte(1280x720이면 약 2.7MB)를 잡으므로 보관 장수는 호출자가 제한한다.
     */
    private val retainedFrames = mutableListOf<RetainedFrame>()

    private class RetainedFrame(val input: InputImage, val face: NativeFace)

    /** 직전에 log로 남긴 SDK 입력 규격. 같은 규격이 이어지는 동안에는 다시 남기지 않는다. */
    private var lastInputSignature: String? = null

    override suspend fun initialize(
        config: SdkConfig,
        observer: EngineObserver,
    ): EngineResult<EngineInfo> = operationMutex.withLock {
        engineInfo?.takeIf { state == EngineState.READY && activeConfig == config }?.let {
            return@withLock EngineResult.Success(it)
        }
        if (state != EngineState.NEW) {
            return@withLock failure(
                code = EngineErrorCode.INVALID_STATE,
                stage = EngineStage.CORE_INITIALIZE,
                message = "현재 상태($state)에서는 initialize할 수 없습니다.",
                recoveryHint = "deinitialize() 후 새 engine instance를 사용하세요.",
            )
        }

        val snapshot = config.snapshot()
        val violations = SdkConfigValidator.validate(snapshot)
        if (violations.isNotEmpty()) {
            state = EngineState.FAILED
            return@withLock failure(
                code = EngineErrorCode.INVALID_CONFIG,
                stage = EngineStage.CORE_INITIALIZE,
                message = violations.joinToString { "${it.field}: ${it.message}" },
                recoveryHint = "Config 값을 수정한 뒤 새 engine instance로 다시 초기화하세요.",
            )
        }

        val timings = mutableListOf<StageTiming>()
        try {
            state = EngineState.PREPARING_MODEL
            observer.progress(state, EngineStage.MODEL_PREPARE, "model/license를 준비합니다.")
            val preparedResult = timed(EngineStage.MODEL_PREPARE, timings) {
                modelStore.prepare(snapshot.modelSetId)
            }
            val prepared = when (preparedResult) {
                is EngineResult.Success -> preparedResult.value
                is EngineResult.Failure -> {
                    state = EngineState.FAILED
                    return@withLock preparedResult
                }
            }
            observer.progress(
                state,
                EngineStage.MODEL_PREPARE,
                if (prepared.reused) "검증된 model cache를 재사용합니다." else "model을 검증하고 설치했습니다.",
                timings.last().elapsedMs,
            )
            logInstalledModels(prepared)

            state = EngineState.INITIALIZING_CORE
            observer.progress(state, EngineStage.NATIVE_LOAD, "native library를 로드합니다.")
            timed(EngineStage.NATIVE_LOAD, timings) {
                System.loadLibrary("AlcheraFaceSDK")
                System.loadLibrary("AlcheraFaceSDKJava")
            }

            observer.progress(state, EngineStage.CORE_INITIALIZE, "FaceSDK Initialize를 호출합니다.")
            val createdSdk = FaceSDK()
            // Guide: model_directory는 "모델 파일과 라이선스 파일이 존재하는 디렉토리"다.
            val initializeResult = timed(EngineStage.CORE_INITIALIZE, timings) {
                createdSdk.Initialize(prepared.directory.absolutePath)
            }
            if (!initializeResult.result || initializeResult.last_error != NativeError.NoError) {
                state = EngineState.FAILED
                runCatching { createdSdk.Deinitialize() }
                return@withLock nativeFailure(
                    code = EngineErrorCode.SDK_INITIALIZE_FAILED,
                    stage = EngineStage.CORE_INITIALIZE,
                    message = "FaceSDK Initialize에 실패했습니다.",
                    nativeError = initializeResult.last_error,
                )
            }
            sdk = createdSdk

            // `ALCFaceSDK.installModel`은 extension Enable과 모델 유효성 확인을 마친 뒤 마지막에
            // 검출 설정을 넣지만, 여기서는 warm-up도 실제 운영과 같은 설정으로 돌도록 먼저 적용한다.
            applyDetectionConfig(createdSdk, snapshot)?.let { error ->
                state = EngineState.FAILED
                cleanupNative()
                return@withLock error
            }

            state = EngineState.ENABLING_EXTENSIONS
            observer.progress(state, EngineStage.EXTENSION_ENABLE, "선택한 extension만 Enable합니다.")
            val enableError = timed(EngineStage.EXTENSION_ENABLE, timings) {
                enableExtensions(createdSdk, snapshot)
            }
            enableError?.let {
                state = EngineState.FAILED
                cleanupNative()
                return@withLock it
            }

            if (snapshot.warmupMode != WarmupMode.NONE) {
                state = EngineState.WARMING_UP
                observer.progress(state, EngineStage.WARMUP, "선택한 범위로 warm-up을 수행합니다.")
                val warmupError = timed(EngineStage.WARMUP, timings) {
                    warmup(createdSdk, snapshot.warmupMode)
                }
                warmupError?.let {
                    state = EngineState.FAILED
                    cleanupNative()
                    return@withLock it
                }
            }

            activeConfig = snapshot
            engineInfo = EngineInfo(
                sdkVersion = createdSdk.GetSDKVersion().orEmpty(),
                licenseExpireDate = readLicenseExpireDate(createdSdk),
                modelSetId = prepared.manifest.id,
                modelDirectory = prepared.directory.absolutePath,
                enabledExtensions = usableExtensions(),
                timings = timings.toList(),
            )
            state = EngineState.READY
            observer.progress(state, EngineStage.WARMUP, "FaceSDK가 준비되었습니다.")
            EngineResult.Success(requireNotNull(engineInfo))
        } catch (error: UnsatisfiedLinkError) {
            state = EngineState.FAILED
            cleanupNative()
            failure(
                code = EngineErrorCode.NATIVE_LIBRARY_LOAD_FAILED,
                stage = EngineStage.NATIVE_LOAD,
                message = error.message ?: "native library를 로드할 수 없습니다.",
                recoveryHint = "장비 ABI와 APK의 armeabi-v7a/arm64-v8a library 구성을 확인하세요.",
                cause = error,
            )
        } catch (error: Throwable) {
            state = EngineState.FAILED
            cleanupNative()
            failure(
                code = EngineErrorCode.INTERNAL,
                stage = stageFor(state),
                message = error.message ?: "SDK 초기화 중 알 수 없는 오류가 발생했습니다.",
                cause = error,
            )
        }
    }

    override suspend fun reconfigure(config: SdkConfig): EngineResult<EngineInfo> = operationMutex.withLock {
        val currentSdk = requireReadySdk() ?: return@withLock notReady(EngineStage.CORE_INITIALIZE)
        val current = activeConfig ?: return@withLock notReady(EngineStage.CORE_INITIALIZE)
        val snapshot = config.snapshot()

        SdkConfigValidator.validate(snapshot).takeIf { it.isNotEmpty() }?.let { violations ->
            return@withLock failure(
                EngineErrorCode.INVALID_CONFIG,
                EngineStage.CORE_INITIALIZE,
                violations.joinToString { "${it.field}: ${it.message}" },
            )
        }
        if (snapshot.modelSetId != current.modelSetId) {
            return@withLock failure(
                EngineErrorCode.INVALID_CONFIG,
                EngineStage.MODEL_PREPARE,
                "model set이 달라 재초기화가 필요합니다: ${current.modelSetId} -> ${snapshot.modelSetId}",
                recoveryHint = "deinitialize() 후 initialize(config)를 호출하세요.",
            )
        }

        try {
            if (snapshot.detection != current.detection) {
                applyDetectionConfig(currentSdk, snapshot)?.let { return@withLock it }
            }
            // 이미 켠 extension은 되돌릴 수 없으므로 부족한 것만 켠다. 추론에서 무엇을 쓸지는
            // activeConfig가 정하므로, 남아 있는 extension이 결과에 섞이지는 않는다.
            val missing = snapshot.enabledExtensions - verifyEnabledExtensions()
            if (missing.isNotEmpty()) {
                enableExtensions(currentSdk, snapshot.copy(enabledExtensions = missing))
                    ?.let { return@withLock it }
                if (snapshot.warmupMode != WarmupMode.NONE) {
                    warmup(currentSdk, snapshot.warmupMode)?.let { return@withLock it }
                }
            }

            activeConfig = snapshot
            lastFaceId = null
            resetLivenessBuffer()
            engineInfo = requireNotNull(engineInfo).copy(enabledExtensions = usableExtensions())
            EngineResult.Success(requireNotNull(engineInfo))
        } catch (error: Throwable) {
            state = EngineState.FAILED
            cleanupNative()
            failure(
                EngineErrorCode.INTERNAL,
                EngineStage.EXTENSION_ENABLE,
                error.message ?: "Config 재적용 중 알 수 없는 오류가 발생했습니다.",
                cause = error,
            )
        }
    }

    override suspend fun detectFaceInContinuousImage(
        frame: FaceFrame,
        retainLimit: Int,
    ): EngineResult<DetectionReport> = operationMutex.withLock {
        val currentSdk = requireReadySdk()
            ?: return@withLock notReady(EngineStage.INFERENCE)
        val config = activeConfig
            ?: return@withLock failure(
                EngineErrorCode.INVALID_STATE,
                EngineStage.INFERENCE,
                "READY 상태지만 Config snapshot이 없습니다.",
            )
        frame.validate()?.let {
            return@withLock failure(
                EngineErrorCode.INVALID_INPUT,
                EngineStage.INFERENCE,
                "${it.field}: ${it.message}",
            )
        }

        try {
            // 각 단계는 별도의 SDK 호출이라 어느 것이 느린지 나누어 재야 손댈 곳을 정할 수 있다.
            // 단계 사이의 Kotlin 코드는 순수 계산이라 측정에서 뺀다.
            val started = SystemClock.elapsedRealtimeNanos()
            val input = createInputImage(frame)
                ?: return@withLock failure(
                    EngineErrorCode.INVALID_INPUT,
                    EngineStage.INFERENCE,
                    "NV21 입력을 FaceSDK InputImage로 변환하지 못했습니다.",
                )
            val afterInput = SystemClock.elapsedRealtimeNanos()
            val nativeFaces = currentSdk.DetectFaceInContinuousImage(input)
                ?: return@withLock failure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "DetectFaceInContinuousImage가 null을 반환했습니다.",
                )
            val afterDetect = SystemClock.elapsedRealtimeNanos()
            if (nativeFaces.last_error != NativeError.NoError) {
                return@withLock nativeFailure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "camera frame 얼굴 검출에 실패했습니다.",
                    nativeFaces.last_error,
                )
            }
            val stages = InferenceStages(
                inputMs = elapsedMs(started, afterInput),
                detectMs = elapsedMs(afterInput, afterDetect),
            )

            // 얼굴이 사라진 frame을 새 입력 영상의 경계로 본다.
            val nativeFaceList = nativeFaces.faces?.filterNotNull().orEmpty()
            if (nativeFaceList.isEmpty()) {
                lastFaceId = null
                clearRetainedFrames()
                return@withLock EngineResult.Success(
                    DetectionReport(
                        faces = emptyList(),
                        inferenceMs = elapsedMs(started),
                        stages = stages,
                    ),
                )
            }

            val primaryNativeFace = nativeFaceList.first()
            // 추적 ID가 바뀌면 다른 사람이다. 앞사람의 frame이 섞인 채로 판정하지 않는다.
            if (lastFaceId != null && lastFaceId != primaryNativeFace.id) clearRetainedFrames()
            lastFaceId = primaryNativeFace.id
            val faces = nativeFaceList.mapNotNull(::toDetectedFace)
            val validation = faces.firstOrNull()?.let {
                FaceValidationEvaluator.evaluate(
                    profile = config.policy.validationProfile,
                    rules = config.policy.effectiveValidationRules(),
                    face = it,
                    imageWidth = input.width,
                    imageHeight = input.height,
                )
            }

            // 단계마다 비용이 크게 다르다. 실측(1280x720, IoT 장비)은
            // landmark 28 / mask 24 / fasQuality 298 / quality 812 / liveness 405ms였다.
            // 이미 탈락이 확정된 frame에 남은 단계를 얹으면 안내 문구가 그만큼 늦게 바뀌어
            // 사용자가 자세를 고칠 기회를 놓친다. 그래서 싼 단계부터 계산하고 탈락이 보이면 멈춘다.
            //
            // 어디서 멈출지는 [FaceResultEvaluator]에 그대로 맡긴다. 우선순위를 여기에 다시 적으면
            // 두 곳이 어긋났을 때 "화면에는 A라고 나오는데 B 때문에 멈춘" 상태를 디버깅하게 된다.
            var report = DetectionReport(
                faces = faces,
                inferenceMs = 0,
                stages = stages,
                validation = validation,
            )
            var mark = afterDetect
            fun stamp(update: (DetectionReport, Long) -> DetectionReport) {
                val now = SystemClock.elapsedRealtimeNanos()
                report = update(report, elapsedMs(mark, now))
                mark = now
            }
            /** 남은 단계를 건너뛴 frame. 보관본도 함께 버린다. liveness는 연속 frame을 전제로 한다. */
            fun abandoned(): EngineResult<DetectionReport> {
                clearRetainedFrames()
                return EngineResult.Success(report.copy(inferenceMs = elapsedMs(started)))
            }

            when (val result = computeLandmarkConfidence(currentSdk, input, primaryNativeFace, config)) {
                is EngineResult.Success -> stamp { r, ms ->
                    r.copy(landmark = result.value, stages = r.stages.copy(landmarkMs = ms))
                }
                is EngineResult.Failure -> return@withLock result
            }
            extensionFor(SdkExtension.ATTRIBUTE, attributeExtension)?.let { extension ->
                when (val result = checkMask(extension, input, primaryNativeFace, config)) {
                    is EngineResult.Success -> stamp { r, ms ->
                        r.copy(mask = result.value, stages = r.stages.copy(maskMs = ms))
                    }
                    is EngineResult.Failure -> return@withLock result
                }
            }
            if (FaceResultEvaluator.evaluate(report) != FaceResultCode.OK) return@withLock abandoned()

            val antispoofing = extensionFor(SdkExtension.ANTISPOOFING, antispoofingExtension)
            antispoofing?.let { extension ->
                when (val result = estimateAntispoofingFaceQuality(extension, input, primaryNativeFace, config)) {
                    is EngineResult.Success -> stamp { r, ms ->
                        r.copy(antispoofingFaceQuality = result.value, stages = r.stages.copy(antispoofingQualityMs = ms))
                    }
                    is EngineResult.Failure -> return@withLock result
                }
            }
            if (FaceResultEvaluator.evaluate(report) != FaceResultCode.OK) return@withLock abandoned()

            extensionFor(SdkExtension.FEATURE, featureExtension)?.let { extension ->
                val masked = report.mask?.isMasked == true
                when (val result = estimateFaceQuality(extension, input, primaryNativeFace, masked, config)) {
                    is EngineResult.Success -> stamp { r, ms ->
                        r.copy(faceQuality = result.value, stages = r.stages.copy(faceQualityMs = ms))
                    }
                    is EngineResult.Failure -> return@withLock result
                }
            }
            if (FaceResultEvaluator.evaluate(report) != FaceResultCode.OK) return@withLock abandoned()

            // 통과한 frame이다. liveness와 JPEG 인코딩은 여기서 하지 않고, 원본 BGR과 native Face만
            // 들고 있다가 [finalizeRetainedFrames]에서 한 번에 처리한다. 촬영 루프에서 frame마다
            // 400ms(liveness) + 200ms 안팎(인코딩)을 더 쓰면 "수집중" 구간이 그만큼 길어진다.
            if (retainLimit > 0 && retainedFrames.size < retainLimit) {
                retainedFrames += RetainedFrame(input, primaryNativeFace)
            }
            EngineResult.Success(
                report.copy(inferenceMs = elapsedMs(started), retainedFrames = retainedFrames.size),
            )
        } catch (error: Throwable) {
            failure(
                EngineErrorCode.INFERENCE_FAILED,
                EngineStage.INFERENCE,
                error.message ?: "추론 중 알 수 없는 오류가 발생했습니다.",
                cause = error,
            )
        }
    }

    /**
     * 방향 자동 보정용 검출 전용 경로.
     *
     * 보정은 촬영과 무관하게 돌아가야 하므로, 얼굴을 찾지 못해도 모아 둔 liveness frame을 버리지 않는다.
     * 같은 이유로 [detectFaceInContinuousImage]와 달리 `DetectFaceInSingleImage`를 쓴다.
     * 보정은 같은 frame을 네 방향으로 돌려 가며 넣으므로, 추적을 쓰면 실제 촬영의 추적 상태가 망가진다.
     */
    override suspend fun probeFaces(frame: FaceFrame): EngineResult<List<DetectedFace>> =
        operationMutex.withLock {
            val currentSdk = requireReadySdk()
                ?: return@withLock notReady(EngineStage.INFERENCE)
            frame.validate()?.let {
                return@withLock failure(
                    EngineErrorCode.INVALID_INPUT,
                    EngineStage.INFERENCE,
                    "${it.field}: ${it.message}",
                )
            }

            try {
                val input = createInputImage(frame)
                    ?: return@withLock failure(
                        EngineErrorCode.INVALID_INPUT,
                        EngineStage.INFERENCE,
                        "NV21 입력을 FaceSDK InputImage로 변환하지 못했습니다.",
                    )
                val nativeFaces = currentSdk.DetectFaceInSingleImage(input)
                    ?: return@withLock failure(
                        EngineErrorCode.INFERENCE_FAILED,
                        EngineStage.INFERENCE,
                        "DetectFaceInSingleImage가 null을 반환했습니다.",
                    )
                if (nativeFaces.last_error != NativeError.NoError) {
                    return@withLock nativeFailure(
                        EngineErrorCode.INFERENCE_FAILED,
                        EngineStage.INFERENCE,
                        "방향 보정용 얼굴 검출에 실패했습니다.",
                        nativeFaces.last_error,
                    )
                }
                EngineResult.Success(nativeFaces.faces?.filterNotNull().orEmpty().mapNotNull(::toDetectedFace))
            } catch (error: Throwable) {
                failure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    error.message ?: "방향 보정 중 알 수 없는 오류가 발생했습니다.",
                    cause = error,
                )
            }
        }

    override suspend fun detectFaceInSingleImage(
        jpeg: ByteArray,
        crop: FaceCropSpec,
    ): EngineResult<SingleImageReport> = operationMutex.withLock {
        val currentSdk = requireReadySdk()
            ?: return@withLock notReady(EngineStage.INFERENCE)
        if (jpeg.isEmpty()) {
            return@withLock failure(EngineErrorCode.INVALID_INPUT, EngineStage.INFERENCE, "jpeg가 비어 있습니다.")
        }
        validateCropSpec(crop)?.let { return@withLock it }

        try {
            val started = SystemClock.elapsedRealtimeNanos()
            val input = FaceSDK.CreateInputImageFromJPEGBinary(jpeg)
                ?: return@withLock failure(
                    EngineErrorCode.INVALID_INPUT,
                    EngineStage.INFERENCE,
                    "선택 이미지를 FaceSDK InputImage로 변환하지 못했습니다.",
                )
            val faces = currentSdk.DetectFaceInSingleImage(input)
                ?: return@withLock failure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "DetectFaceInSingleImage가 null을 반환했습니다.",
                )
            if (faces.last_error != NativeError.NoError) {
                return@withLock nativeFailure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "기준 이미지 얼굴 검출에 실패했습니다.",
                    faces.last_error,
                )
            }
            val nativeFace = faces.faces?.filterNotNull()?.firstOrNull()
                ?: return@withLock failure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "선택 이미지에서 얼굴을 찾지 못했습니다.",
                    recoveryHint = "정면 얼굴이 선명한 이미지를 다시 선택하세요.",
                )
            val face = toDetectedFace(nativeFace)
                ?: return@withLock failure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "검출된 얼굴의 box 또는 pose가 null입니다.",
                )

            val source = toBitmap(input)
                ?: return@withLock failure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "InputImage BGR buffer를 Bitmap으로 변환하지 못했습니다.",
                )
            val croppedFace = try {
                cropFaceToJpeg(source, face.box, crop)
            } finally {
                source.recycle()
            }
            EngineResult.Success(SingleImageReport(face, croppedFace, elapsedMs(started)))
        } catch (error: Throwable) {
            failure(
                EngineErrorCode.INFERENCE_FAILED,
                EngineStage.INFERENCE,
                error.message ?: "기준 이미지 처리 중 알 수 없는 오류가 발생했습니다.",
                cause = error,
            )
        }
    }

    override suspend fun finalizeRetainedFrames(
        crop: FaceCropSpec,
    ): EngineResult<CapturedBundle> = operationMutex.withLock {
        requireReadySdk() ?: return@withLock notReady(EngineStage.INFERENCE)
        val config = activeConfig
            ?: return@withLock failure(
                EngineErrorCode.INVALID_STATE,
                EngineStage.INFERENCE,
                "READY 상태지만 Config snapshot이 없습니다.",
            )
        validateCropSpec(crop)?.let { return@withLock it }
        if (retainedFrames.isEmpty()) {
            return@withLock failure(
                EngineErrorCode.INVALID_INPUT,
                EngineStage.INFERENCE,
                "보관한 촬영 frame이 없습니다.",
                recoveryHint = "detectFaceInContinuousImage에 retainLimit을 넘겨 frame을 모으세요.",
            )
        }

        try {
            // liveness는 보관한 순서대로 넣어야 한다. `CheckLivenessFromBGRImage`가 연속 입력을
            // 전제로 판단하므로, 직전 촬영의 buffer가 남아 있으면 먼저 비운다.
            var liveness: LivenessCheck? = null
            extensionFor(SdkExtension.ANTISPOOFING, antispoofingExtension)?.let { extension ->
                resetLivenessBuffer()
                for (retained in retainedFrames) {
                    when (val result = checkLivenessFromBgrImage(extension, retained.input, retained.face, config)) {
                        is EngineResult.Success -> liveness = result.value
                        is EngineResult.Failure -> return@withLock result
                    }
                }
            }

            val frames = mutableListOf<FaceImage>()
            var compareFace: FaceImage? = null
            for (retained in retainedFrames) {
                val nativeBox = retained.face.box
                    ?: return@withLock failure(
                        EngineErrorCode.INFERENCE_FAILED,
                        EngineStage.INFERENCE,
                        "보관한 frame에 얼굴 box가 없습니다.",
                    )
                val bitmap = toBitmap(retained.input)
                    ?: return@withLock failure(
                        EngineErrorCode.INFERENCE_FAILED,
                        EngineStage.INFERENCE,
                        "InputImage BGR buffer를 Bitmap으로 변환하지 못했습니다.",
                    )
                try {
                    frames += FaceImage(bitmap.toJpeg(), bitmap.width, bitmap.height)
                    // `image_b`는 마지막 장의 crop이어야 하므로 매번 덮어쓴다.
                    compareFace = cropFaceToJpeg(
                        bitmap,
                        FaceBox(nativeBox.x, nativeBox.y, nativeBox.width, nativeBox.height),
                        crop,
                    )
                } finally {
                    bitmap.recycle()
                }
            }
            EngineResult.Success(CapturedBundle(frames, compareFace, liveness))
        } catch (error: Throwable) {
            failure(
                EngineErrorCode.INFERENCE_FAILED,
                EngineStage.INFERENCE,
                error.message ?: "촬영 frame 처리 중 알 수 없는 오류가 발생했습니다.",
                cause = error,
            )
        } finally {
            clearRetainedFrames()
        }
    }

    override suspend fun discardRetainedFrames() = operationMutex.withLock { clearRetainedFrames() }

    override suspend fun resetTrackState(): EngineResult<Unit> = operationMutex.withLock {
        val currentSdk = requireReadySdk() ?: return@withLock notReady(EngineStage.INFERENCE)
        val result = currentSdk.ResetTrackState()
        lastFaceId = null
        clearRetainedFrames()
        resetLivenessBuffer()
        if (!result.result || result.last_error != NativeError.NoError) {
            nativeFailure(
                EngineErrorCode.INFERENCE_FAILED,
                EngineStage.INFERENCE,
                "ResetTrackState에 실패했습니다.",
                result.last_error,
            )
        } else {
            EngineResult.Success(Unit)
        }
    }

    override suspend fun deinitialize(): EngineResult<Unit> = operationMutex.withLock {
        if (state == EngineState.DEINITIALIZED || (state == EngineState.NEW && sdk == null)) {
            state = EngineState.DEINITIALIZED
            return@withLock EngineResult.Success(Unit)
        }

        val currentSdk = sdk
        if (currentSdk == null) {
            clearReferences()
            state = EngineState.DEINITIALIZED
            return@withLock EngineResult.Success(Unit)
        }

        return@withLock try {
            val result = currentSdk.Deinitialize()
            if (!result.result || result.last_error != NativeError.NoError) {
                state = EngineState.FAILED
                nativeFailure(
                    EngineErrorCode.SDK_DEINITIALIZE_FAILED,
                    EngineStage.DEINITIALIZE,
                    "FaceSDK Deinitialize에 실패했습니다.",
                    result.last_error,
                )
            } else {
                clearReferences()
                state = EngineState.DEINITIALIZED
                EngineResult.Success(Unit)
            }
        } catch (error: Throwable) {
            state = EngineState.FAILED
            failure(
                EngineErrorCode.SDK_DEINITIALIZE_FAILED,
                EngineStage.DEINITIALIZE,
                error.message ?: "SDK 종료 중 알 수 없는 오류가 발생했습니다.",
                cause = error,
            )
        }
    }

    // region SDK 설정

    private fun applyDetectionConfig(sdk: FaceSDK, config: SdkConfig): EngineResult.Failure? {
        val count = sdk.SetMaxDetectableCount(config.detection.maxDetectableCount)
        if (!count.result || count.last_error != NativeError.NoError) {
            return nativeFailure(
                EngineErrorCode.SDK_INITIALIZE_FAILED,
                EngineStage.CORE_INITIALIZE,
                "SetMaxDetectableCount 적용에 실패했습니다.",
                count.last_error,
            )
        }
        val size = sdk.SetDetectableSize(config.detection.minDetectableSize, config.detection.maxDetectableSize)
        if (!size.result || size.last_error != NativeError.NoError) {
            return nativeFailure(
                EngineErrorCode.SDK_INITIALIZE_FAILED,
                EngineStage.CORE_INITIALIZE,
                "SetDetectableSize 적용에 실패했습니다.",
                size.last_error,
            )
        }
        val interval = sdk.SetDetectingInterval(config.detection.detectingInterval)
        if (!interval.result || interval.last_error != NativeError.NoError) {
            return nativeFailure(
                EngineErrorCode.SDK_INITIALIZE_FAILED,
                EngineStage.CORE_INITIALIZE,
                "SetDetectingInterval 적용에 실패했습니다.",
                interval.last_error,
            )
        }
        logEffectiveDetectionConfig(sdk)
        return null
    }

    /**
     * `Initialize`에 넘길 directory에 실제로 들어 있는 파일을 남긴다.
     *
     * model directory는 asset 전체가 아니라 manifest에 등재된 파일만 복사되므로, 여기 나오는 목록이
     * SDK가 볼 수 있는 model의 전부다. 추론 단계에서 `CanNotReadModel`이 나오면 필요한 파일이
     * 이 목록에 없는지부터 확인한다.
     */
    private fun logInstalledModels(prepared: PreparedModel) {
        val installed = prepared.directory.listFiles()?.filter { it.isFile }?.map { it.name }?.sorted().orEmpty()
        logInfo(
            "model 준비 완료 id=${prepared.manifest.id} reused=${prepared.reused}" +
                " dir=${prepared.directory.absolutePath}" +
                " files=${installed.size} [${installed.joinToString(",")}]",
        )
    }

    /**
     * 설정한 값이 아니라 SDK가 실제로 들고 있는 값을 다시 읽어 남긴다.
     * 얼굴이 검출되지 않을 때 `minSize`가 화면 속 얼굴보다 크게 잡혀 있는지 바로 확인할 수 있다.
     */
    private fun logEffectiveDetectionConfig(sdk: FaceSDK) {
        val count = runCatching { sdk.GetMaxDetectableCount() }.getOrNull()
        val size = runCatching { sdk.GetDetectableSize() }.getOrNull()
        val interval = runCatching { sdk.GetDetectingInterval() }.getOrNull()
        logInfo(
            "detection 설정 반영값 maxCount=${count?.count}" +
                " minSize=${size?.min_size} maxSize=${size?.max_size}" +
                " interval=${interval?.interval}",
        )
    }

    /**
     * `ALCFaceSDK.installModel`의 extension Enable 구간에 대응한다.
     *
     * 원본은 `Enable()`이 실패하면 해당 extension 참조만 null로 두고 초기화를 계속하므로,
     * 나중에 그 extension을 쓰는 지점에서 NPE로 드러난다. 이 sample은 Enable할 extension을
     * config로 명시하게 하고, 실패하면 그 자리에서 native error와 함께 초기화를 중단한다.
     */
    private fun enableExtensions(sdk: FaceSDK, config: SdkConfig): EngineResult.Failure? {
        val initializeModel = config.initializeExtensionModels
        if (SdkExtension.FEATURE in config.enabledExtensions) {
            val extension = sdk.GetFeatureExtension()
                ?: return extensionFailure("GetFeatureExtension이 null을 반환했습니다.")
            extension.Enable(initializeModel).let { result ->
                if (!result.result || result.last_error != NativeError.NoError) {
                    return extensionFailure("FeatureExtension.Enable에 실패했습니다.", result.last_error)
                }
            }
            featureExtension = extension
        }
        if (SdkExtension.ATTRIBUTE in config.enabledExtensions) {
            val extension = sdk.GetAttributeExtension()
                ?: return extensionFailure("GetAttributeExtension이 null을 반환했습니다.")
            extension.Enable(initializeModel).let { result ->
                if (!result.result || result.last_error != NativeError.NoError) {
                    return extensionFailure("AttributeExtension.Enable에 실패했습니다.", result.last_error)
                }
            }
            attributeExtension = extension
        }
        if (SdkExtension.ANTISPOOFING in config.enabledExtensions) {
            val extension = sdk.GetAntispoofingExtension()
                ?: return extensionFailure("GetAntispoofingExtension이 null을 반환했습니다.")
            extension.Enable(initializeModel).let { result ->
                if (!result.result || result.last_error != NativeError.NoError) {
                    return extensionFailure("AntispoofingExtension.Enable에 실패했습니다.", result.last_error)
                }
            }
            antispoofingExtension = extension
        }
        return null
    }

    /** `IsEnabled()`로 SDK에 실제로 올라간 extension을 확인한다. [reconfigure]가 되돌리지 못하는 집합이다. */
    private fun verifyEnabledExtensions(): Set<SdkExtension> = buildSet {
        if (featureExtension?.IsEnabled()?.result == true) add(SdkExtension.FEATURE)
        if (attributeExtension?.IsEnabled()?.result == true) add(SdkExtension.ATTRIBUTE)
        if (antispoofingExtension?.IsEnabled()?.result == true) add(SdkExtension.ANTISPOOFING)
    }

    /**
     * 추론에서 실제로 호출할 extension.
     *
     * SDK에 올라간 것 중 현재 config가 요청한 것만 쓴다. `Disable()`이 없어 한 번 켠 extension은
     * 남지만, Mode를 오갈 때 재초기화 없이 결과 구성을 바꾸려면 이 구분이 필요하다.
     */
    private fun usableExtensions(): Set<SdkExtension> =
        verifyEnabledExtensions() intersect activeConfig?.enabledExtensions.orEmpty()

    /** 현재 config가 요청하지 않은 extension은 SDK에 올라가 있어도 호출하지 않는다. */
    private fun <T> extensionFor(extension: SdkExtension, handle: T?): T? =
        handle?.takeIf { extension in activeConfig?.enabledExtensions.orEmpty() }

    private fun readLicenseExpireDate(sdk: FaceSDK): String? = runCatching {
        sdk.GetLicenseExpireDate()?.takeIf { !it.isError }?.result
    }.getOrNull()

    /**
     * `ALCFaceSDK.checkModelValidation()`과 같은 일을 한다.
     *
     * 원본도 `min_face` 이미지 한 장을 `DetectFaceInSingleImage`에 넣고 활성화한 extension을 한 번씩
     * 호출해 모델이 실제로 동작하는지 확인한다. 이 과정에서 model이 메모리에 올라가므로 첫 추론 지연도 사라진다.
     */
    private fun warmup(sdk: FaceSDK, mode: WarmupMode): EngineResult.Failure? {
        val jpeg = appContext.assets.open(WARMUP_ASSET).use { it.readBytes() }
        val input = FaceSDK.CreateInputImageFromJPEGBinary(jpeg)
            ?: return warmupFailure("warm-up image 변환에 실패했습니다.")
        val faces = sdk.DetectFaceInSingleImage(input)
            ?: return warmupFailure("warm-up detection이 null을 반환했습니다.")
        if (faces.last_error != NativeError.NoError) {
            return warmupFailure("warm-up detection에 실패했습니다.", faces.last_error)
        }
        // Detection 호출 자체로 core model 예열은 완료됩니다. 배포사가 교체한
        // warm-up image에서 얼굴이 검출되지 않아도 SDK 사용 가능 상태를 막지 않습니다.
        val face = faces.faces?.filterNotNull()?.firstOrNull() ?: return null
        if (mode == WarmupMode.DETECTION) return null

        featureExtension?.EstimateFaceQuality(input, face, false)?.let {
            if (it.last_error != NativeError.NoError) {
                return warmupFailure("FeatureExtension warm-up에 실패했습니다.", it.last_error)
            }
        }
        attributeExtension?.CheckMask(input, face)?.let {
            if (it.last_error != NativeError.NoError) {
                return warmupFailure("AttributeExtension warm-up에 실패했습니다.", it.last_error)
            }
        }
        antispoofingExtension?.EstimateFaceQualityFromBGRImage(input, face)?.let {
            if (it.last_error != NativeError.NoError) {
                return warmupFailure("AntispoofingExtension warm-up에 실패했습니다.", it.last_error)
            }
        }
        // warm-up으로 채워진 liveness frame이 실제 촬영 판정에 섞이지 않도록 비운다.
        resetLivenessBuffer()
        return null
    }

    // endregion

    // region 개별 추론 호출

    private fun computeLandmarkConfidence(
        sdk: FaceSDK,
        input: InputImage,
        face: NativeFace,
        config: SdkConfig,
    ): EngineResult<ThresholdCheck> {
        val result = sdk.ComputeLandmarkConfidence(input, face)
        if (result == null || result.last_error != NativeError.NoError) {
            return nativeFailure(
                EngineErrorCode.INFERENCE_FAILED,
                EngineStage.INFERENCE,
                "ComputeLandmarkConfidence에 실패했습니다.",
                result?.last_error,
            )
        }
        return EngineResult.Success(
            ThresholdCheck.atLeast(result.confidence, config.policy.landmarkThreshold),
        )
    }

    private fun checkMask(
        extension: AttributeExtension,
        input: InputImage,
        face: NativeFace,
        config: SdkConfig,
    ): EngineResult<MaskCheck> {
        val result = extension.CheckMask(input, face)
        if (result == null || result.last_error != NativeError.NoError || result.mask == null) {
            return nativeFailure(
                EngineErrorCode.INFERENCE_FAILED,
                EngineStage.INFERENCE,
                "AttributeExtension.CheckMask에 실패했습니다.",
                result?.last_error,
            )
        }
        return EngineResult.Success(MaskCheck.of(result.mask.confidence, config.policy.faceMaskThreshold))
    }

    /**
     * `ALCFaceSDK.extractFaceQuality`에 대응한다.
     *
     * 원본은 `isMasked`에 항상 `false`를 넘기지만, 여기서는 같은 frame의 `CheckMask` 결과를 넘겨
     * 마스크 착용 시에도 SDK가 의도한 기준으로 품질을 계산하게 한다.
     */
    private fun estimateFaceQuality(
        extension: FeatureExtension,
        input: InputImage,
        face: NativeFace,
        isMaskedFace: Boolean,
        config: SdkConfig,
    ): EngineResult<ThresholdCheck> {
        val result = extension.EstimateFaceQuality(input, face, isMaskedFace)
        if (result == null || result.last_error != NativeError.NoError) {
            return nativeFailure(
                EngineErrorCode.INFERENCE_FAILED,
                EngineStage.INFERENCE,
                "FeatureExtension.EstimateFaceQuality에 실패했습니다.",
                result?.last_error,
            )
        }
        return EngineResult.Success(
            ThresholdCheck.atLeast(result.quality, config.policy.faceQualityThreshold),
        )
    }

    private fun estimateAntispoofingFaceQuality(
        extension: AntispoofingExtension,
        input: InputImage,
        face: NativeFace,
        config: SdkConfig,
    ): EngineResult<ThresholdCheck> {
        val result = extension.EstimateFaceQualityFromBGRImage(input, face)
        if (result == null || result.last_error != NativeError.NoError) {
            return nativeFailure(
                EngineErrorCode.INFERENCE_FAILED,
                EngineStage.INFERENCE,
                "AntispoofingExtension.EstimateFaceQualityFromBGRImage에 실패했습니다.",
                result?.last_error,
            )
        }
        return EngineResult.Success(
            ThresholdCheck.atLeast(result.quality, config.policy.antispoofingFaceQualityThreshold),
        )
    }

    /**
     * Guide: "4장의 연속된 얼굴을 기준으로 판단한다. ... 최소 4회 이상 호출하여야 유효한 값을 얻을 수 있다."
     * 따라서 [FaceSdkLimits.REQUIRED_BGR_LIVENESS_FRAMES] 미만에서는 confidence를 노출하지 않는다.
     */
    private fun checkLivenessFromBgrImage(
        extension: AntispoofingExtension,
        input: InputImage,
        face: NativeFace,
        config: SdkConfig,
    ): EngineResult<LivenessCheck> {
        val result = extension.CheckLivenessFromBGRImage(input, face)
        if (result == null || result.last_error != NativeError.NoError) {
            return nativeFailure(
                EngineErrorCode.INFERENCE_FAILED,
                EngineStage.INFERENCE,
                "AntispoofingExtension.CheckLivenessFromBGRImage에 실패했습니다.",
                result?.last_error,
            )
        }
        livenessFrameCount += 1
        val check = if (livenessFrameCount >= FaceSdkLimits.REQUIRED_BGR_LIVENESS_FRAMES) {
            ThresholdCheck.atLeast(result.confidence, config.policy.livenessThreshold)
        } else {
            null
        }
        return EngineResult.Success(LivenessCheck(livenessFrameCount, check))
    }

    /** SDK가 살아 있을 때만 부를 것. 종료 후 경로는 [clearReferences]를 쓴다. */
    private fun resetLivenessBuffer() {
        livenessFrameCount = 0
        runCatching { antispoofingExtension?.ResetInputBGRLivenessChecker() }
    }

    /** 보관본을 비운다. native 자원이 아니라 Java `byte[]`이므로 참조만 놓으면 GC가 회수한다. */
    private fun clearRetainedFrames() {
        retainedFrames.clear()
    }

    // endregion

    // region 이미지 변환

    /**
     * NV21 buffer를 SDK 입력으로 변환한다.
     *
     * `direction`이 잘못되면 SDK는 옆으로 누운 영상을 받게 되고 얼굴이 전혀 검출되지 않는다.
     * 변환 결과의 폭·높이가 뒤바뀌었는지로 회전이 실제 적용됐는지 확인할 수 있으므로,
     * 입력 규격이 바뀔 때마다 한 줄씩 남긴다.
     */
    private fun createInputImage(frame: FaceFrame): InputImage? {
        val direction = frame.rotationDegrees / 90
        val input = FaceSDK.GetInputImageFromNV21Buffer(
            frame.nv21,
            frame.width,
            frame.height,
            direction,
            frame.mirrored,
        )
        val signature = "nv21 ${frame.width}x${frame.height} direction=$direction" +
            " mirrored=${frame.mirrored} -> InputImage ${input?.width}x${input?.height}"
        if (signature != lastInputSignature) {
            lastInputSignature = signature
            logInfo("GetInputImageFromNV21Buffer $signature")
        }
        return input
    }

    /** `InputImage.bgr_image_buffer`(BGR 3채널)를 ARGB_8888 [Bitmap]으로 변환한다. */
    private fun toBitmap(input: InputImage): Bitmap? {
        val bgr = input.bgr_image_buffer ?: return null
        val pixelCount = input.width.toLong() * input.height.toLong()
        if (input.width <= 0 || input.height <= 0 || pixelCount > Int.MAX_VALUE || bgr.size < pixelCount * 3L) {
            return null
        }
        val argb = IntArray(pixelCount.toInt())
        var sourceIndex = 0
        for (index in argb.indices) {
            val blue = bgr[sourceIndex].toInt() and 0xFF
            val green = bgr[sourceIndex + 1].toInt() and 0xFF
            val red = bgr[sourceIndex + 2].toInt() and 0xFF
            argb[index] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
            sourceIndex += 3
        }
        return Bitmap.createBitmap(argb, input.width, input.height, Bitmap.Config.ARGB_8888)
    }

    /** 기존 AAR의 `ALCImageUtil.croppedFace(bitmap, face, ratio, resizeWidth)`와 동일한 계산. */
    private fun cropFaceToJpeg(source: Bitmap, box: FaceBox, crop: FaceCropSpec): FaceImage {
        val expandedWidth = (box.width * (1f + crop.marginRatio * 2f))
            .roundToInt().coerceIn(1, source.width)
        val expandedHeight = (box.height * (1f + crop.marginRatio * 2f))
            .roundToInt().coerceIn(1, source.height)
        val startX = (box.x - (expandedWidth - box.width) / 2f)
            .roundToInt().coerceIn(0, source.width - expandedWidth)
        val startY = (box.y - (expandedHeight - box.height) / 2f)
            .roundToInt().coerceIn(0, source.height - expandedHeight)
        val outputHeight = (crop.resizeWidth * expandedHeight.toFloat() / expandedWidth)
            .roundToInt().coerceAtLeast(1)

        var cropped: Bitmap? = null
        var resized: Bitmap? = null
        return try {
            cropped = Bitmap.createBitmap(expandedWidth, expandedHeight, Bitmap.Config.ARGB_8888)
            Canvas(cropped).drawBitmap(
                source,
                Rect(startX, startY, startX + expandedWidth, startY + expandedHeight),
                Rect(0, 0, expandedWidth, expandedHeight),
                null,
            )
            resized = Bitmap.createScaledBitmap(cropped, crop.resizeWidth, outputHeight, true)
            FaceImage(resized.toJpeg(), crop.resizeWidth, outputHeight)
        } finally {
            if (resized != null && resized !== cropped) resized.recycle()
            cropped?.recycle()
        }
    }

    private fun Bitmap.toJpeg(): ByteArray = ByteArrayOutputStream().use { stream ->
        check(compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) { "JPEG 압축에 실패했습니다." }
        stream.toByteArray()
    }

    // endregion

    // region 공통 helper

    private fun requireReadySdk(): FaceSDK? = sdk.takeIf { state == EngineState.READY }

    private fun notReady(stage: EngineStage): EngineResult.Failure = failure(
        EngineErrorCode.INVALID_STATE,
        stage,
        "READY 상태에서만 호출할 수 있습니다. 현재 상태=$state",
        recoveryHint = "initialize(config)를 먼저 호출하세요.",
    )

    private fun validateCropSpec(crop: FaceCropSpec): EngineResult.Failure? {
        val valid = crop.resizeWidth in 1..2048 && crop.marginRatio.isFinite() && crop.marginRatio in 0f..2f
        return if (valid) {
            null
        } else {
            failure(
                EngineErrorCode.INVALID_INPUT,
                EngineStage.INFERENCE,
                "FaceCropSpec의 resizeWidth(1~2048)와 marginRatio(0.0~2.0)를 확인하세요.",
            )
        }
    }

    private fun toDetectedFace(face: NativeFace): DetectedFace? {
        val box = face.box ?: return null
        val pose = face.pose ?: return null
        return DetectedFace(
            id = face.id,
            box = FaceBox(box.x, box.y, box.width, box.height),
            pose = FacePose(pose.yaw_degree, pose.pitch_degree, pose.roll_degree),
        )
    }

    private fun cleanupNative() {
        runCatching { sdk?.Deinitialize() }
        clearReferences()
    }

    /**
     * 이 함수는 `Deinitialize()` 뒤에 불린다. 그래서 native를 건드리면 안 된다.
     *
     * `ResetInputBGRLivenessChecker()`처럼 extension을 만지면 SDK가 이미 context pool을 비운 뒤라
     * C++에서 `std::runtime_error("There is no Context registered in context pool")`가 던져진다.
     * 이건 Java 예외가 아니라 std::terminate로 이어지므로 `runCatching`으로 막을 수 없고
     * 프로세스가 SIGABRT로 죽는다. 여기서는 Kotlin 쪽 상태만 비운다.
     */
    private fun clearReferences() {
        livenessFrameCount = 0
        lastFaceId = null
        clearRetainedFrames()
        sdk = null
        featureExtension = null
        attributeExtension = null
        antispoofingExtension = null
        activeConfig = null
        engineInfo = null
        lastInputSignature = null
    }

    private fun extensionFailure(message: String, error: NativeError? = null) = nativeFailure(
        EngineErrorCode.EXTENSION_ENABLE_FAILED,
        EngineStage.EXTENSION_ENABLE,
        message,
        error,
    )

    private fun warmupFailure(message: String, error: NativeError? = null) = nativeFailure(
        EngineErrorCode.WARMUP_FAILED,
        EngineStage.WARMUP,
        message,
        error,
    )

    private fun nativeFailure(
        code: EngineErrorCode,
        stage: EngineStage,
        message: String,
        nativeError: NativeError?,
    ): EngineResult.Failure = failure(
        code = code,
        stage = stage,
        message = message,
        recoveryHint = "model/license와 Enable한 extension 구성을 확인하세요.",
        nativeError = FaceSdkError.fromSdkName(nativeError?.name),
    )

    private fun failure(
        code: EngineErrorCode,
        stage: EngineStage,
        message: String,
        recoveryHint: String? = null,
        nativeError: FaceSdkError? = null,
        cause: Throwable? = null,
    ): EngineResult.Failure = EngineResult.Failure(
        EngineError(code, stage, message, recoveryHint, nativeError, cause),
    )

    private inline fun <T> timed(
        stage: EngineStage,
        timings: MutableList<StageTiming>,
        block: () -> T,
    ): T {
        val started = SystemClock.elapsedRealtimeNanos()
        return try {
            block()
        } finally {
            timings += StageTiming(stage, elapsedMs(started))
        }
    }

    private fun elapsedMs(startedNanos: Long): Long =
        elapsedMs(startedNanos, SystemClock.elapsedRealtimeNanos())

    private fun elapsedMs(startedNanos: Long, endedNanos: Long): Long =
        (endedNanos - startedNanos) / 1_000_000L

    private fun EngineObserver.progress(
        state: EngineState,
        stage: EngineStage,
        message: String,
        elapsedMs: Long? = null,
    ) = onProgress(EngineProgress(state, stage, message, elapsedMs))

    private fun stageFor(state: EngineState): EngineStage = when (state) {
        EngineState.PREPARING_MODEL -> EngineStage.MODEL_PREPARE
        EngineState.INITIALIZING_CORE -> EngineStage.CORE_INITIALIZE
        EngineState.ENABLING_EXTENSIONS -> EngineStage.EXTENSION_ENABLE
        EngineState.WARMING_UP -> EngineStage.WARMUP
        EngineState.DEINITIALIZED -> EngineStage.DEINITIALIZE
        else -> EngineStage.CORE_INITIALIZE
    }

    // endregion

    private companion object {
        const val WARMUP_ASSET = "warmup/min_face.jpg"

        /**
         * Lite Guide의 모든 서버 전송 예제가 `compress(Bitmap.CompressFormat.JPEG, 100, baos)`를
         * 사용하므로 동일하게 맞춘다.
         */
        const val JPEG_QUALITY = 100
    }
}
