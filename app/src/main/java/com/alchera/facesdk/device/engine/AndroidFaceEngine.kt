package com.alchera.facesdk.device.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import com.alcherainc.facesdk.AntispoofingExtension
import com.alcherainc.facesdk.AttributeExtension
import com.alcherainc.facesdk.FaceSDK
import com.alcherainc.facesdk.FeatureExtension
import com.alchera.facesdk.device.core.DetectedFace
import com.alchera.facesdk.device.core.DetectionReport
import com.alchera.facesdk.device.core.CroppedFaceImage
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineErrorCode
import com.alchera.facesdk.device.core.EngineInfo
import com.alchera.facesdk.device.core.EngineObserver
import com.alchera.facesdk.device.core.EngineProgress
import com.alchera.facesdk.device.core.EngineResult
import com.alchera.facesdk.device.core.EngineStage
import com.alchera.facesdk.device.core.EngineState
import com.alchera.facesdk.device.core.FaceBox
import com.alchera.facesdk.device.core.FaceEngine
import com.alchera.facesdk.device.core.FaceFeature
import com.alchera.facesdk.device.core.FaceFrame
import com.alchera.facesdk.device.core.FacePose
import com.alchera.facesdk.device.core.FaceValidationEvaluator
import com.alchera.facesdk.device.core.effectiveValidationRules
import com.alchera.facesdk.device.core.SdkConfig
import com.alchera.facesdk.device.core.SdkConfigValidator
import com.alchera.facesdk.device.core.StageTiming
import com.alchera.facesdk.device.core.WarmupMode
import com.alchera.facesdk.device.model.ModelStore
import com.alcherainc.facesdk.error.Error as NativeError
import com.alcherainc.facesdk.type.Face as NativeFace
import com.alcherainc.facesdk.type.InputImage
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    private var livenessExtension: AntispoofingExtension? = null
    private var activeConfig: SdkConfig? = null
    private var engineInfo: EngineInfo? = null
    private var livenessFrameCount = 0
    private var lastTrackingId: Int? = null

    override suspend fun initialize(
        config: SdkConfig,
        observer: EngineObserver,
    ): EngineResult<EngineInfo> = operationMutex.withLock {
        engineInfo?.takeIf { state == EngineState.READY && activeConfig == config }?.let {
            return@withLock EngineResult.Success(it)
        }
        if (state !in setOf(EngineState.NEW)) {
            return@withLock failure(
                code = EngineErrorCode.INVALID_STATE,
                stage = EngineStage.CORE_INITIALIZE,
                message = "현재 상태($state)에서는 initialize할 수 없습니다.",
                recoveryHint = "close() 후 새 engine instance를 사용하세요.",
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

            state = EngineState.INITIALIZING_CORE
            observer.progress(state, EngineStage.NATIVE_LOAD, "native library를 로드합니다.")
            timed(EngineStage.NATIVE_LOAD, timings) {
                System.loadLibrary("AlcheraFaceSDK")
                System.loadLibrary("AlcheraFaceSDKJava")
            }

            observer.progress(state, EngineStage.CORE_INITIALIZE, "FaceSDK core를 초기화합니다.")
            val createdSdk = FaceSDK()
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

            applyDetectionConfig(createdSdk, snapshot)?.let { error ->
                state = EngineState.FAILED
                cleanupNative()
                return@withLock error
            }

            state = EngineState.ENABLING_FEATURES
            observer.progress(state, EngineStage.FEATURE_ENABLE, "선택한 extension만 활성화합니다.")
            val enableError = timed(EngineStage.FEATURE_ENABLE, timings) {
                enableFeatures(createdSdk, snapshot.enabledFeatures)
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
                modelSetId = prepared.manifest.id,
                modelDirectory = prepared.directory.absolutePath,
                enabledFeatures = snapshot.enabledFeatures,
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

    override suspend fun detectFace(frame: FaceFrame): EngineResult<DetectionReport> = operationMutex.withLock {
        if (state != EngineState.READY) {
            return@withLock failure(
                EngineErrorCode.INVALID_STATE,
                EngineStage.INFERENCE,
                "READY 상태에서만 추론할 수 있습니다. 현재 상태=$state",
            )
        }
        frame.validate()?.let {
            return@withLock failure(
                EngineErrorCode.INVALID_INPUT,
                EngineStage.INFERENCE,
                "${it.field}: ${it.message}",
            )
        }

        val currentSdk = sdk ?: return@withLock failure(
            EngineErrorCode.INVALID_STATE,
            EngineStage.INFERENCE,
            "READY 상태지만 SDK instance가 없습니다.",
        )
        val config = activeConfig ?: return@withLock failure(
            EngineErrorCode.INVALID_STATE,
            EngineStage.INFERENCE,
            "READY 상태지만 Config snapshot이 없습니다.",
        )

        try {
            val started = SystemClock.elapsedRealtimeNanos()
            val direction = frame.rotationDegrees / 90
            val input = FaceSDK.GetInputImageFromNV21Buffer(
                frame.nv21,
                frame.width,
                frame.height,
                direction,
                frame.mirrored,
            ) ?: return@withLock failure(
                EngineErrorCode.INVALID_INPUT,
                EngineStage.INFERENCE,
                "NV21 입력을 FaceSDK InputImage로 변환하지 못했습니다.",
            )
            val nativeFaces = currentSdk.DetectFaceInContinuousImage(input)
                ?: return@withLock failure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "DetectFaceInContinuousImage가 null을 반환했습니다.",
                )
            if (nativeFaces.last_error != NativeError.NoError) {
                return@withLock nativeFailure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "안면 검출에 실패했습니다.",
                    nativeFaces.last_error,
                )
            }

            val faceArray = nativeFaces.faces?.filterNotNull().orEmpty()
            if (faceArray.isEmpty()) {
                resetLivenessState()
                return@withLock EngineResult.Success(
                    DetectionReport(
                        faces = emptyList(),
                        inferenceMs = elapsedMs(started),
                    ),
                )
            }

            val firstFace = faceArray.first()
            val detectedFaces = faceArray.mapNotNull(::mapFace)
            val validation = detectedFaces.firstOrNull()?.let {
                FaceValidationEvaluator.evaluate(
                    profile = config.policy.validationProfile,
                    rules = config.policy.effectiveValidationRules(),
                    face = it,
                    imageWidth = input.width,
                    imageHeight = input.height,
                )
            }
            if (lastTrackingId != null && lastTrackingId != firstFace.id) resetLivenessState()
            lastTrackingId = firstFace.id

            val featureQuality = analyzeFeatureQuality(input, firstFace)?.getOrFailure()?.let {
                if (it is EngineResult.Failure) return@withLock it
                (it as EngineResult.Success).value
            }
            val maskConfidence = analyzeMask(input, firstFace)?.getOrFailure()?.let {
                if (it is EngineResult.Failure) return@withLock it
                (it as EngineResult.Success).value
            }
            val livenessConfidence = analyzeLiveness(input, firstFace)?.getOrFailure()?.let {
                if (it is EngineResult.Failure) return@withLock it
                (it as EngineResult.Success).value
            }

            EngineResult.Success(
                DetectionReport(
                    faces = detectedFaces,
                    inferenceMs = elapsedMs(started),
                    featureQuality = featureQuality,
                    passesFeatureQuality = featureQuality?.let { it >= config.policy.featureQualityThreshold },
                    maskConfidence = maskConfidence,
                    isMasked = maskConfidence?.let { it >= config.policy.maskThreshold },
                    livenessConfidence = livenessConfidence,
                    passesLiveness = livenessConfidence?.let { it >= config.policy.livenessThreshold },
                    validation = validation,
                ),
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

    override suspend fun cropFace(
        jpeg: ByteArray,
        resizeWidth: Int,
        marginRatio: Float,
    ): EngineResult<CroppedFaceImage> = operationMutex.withLock {
        if (state != EngineState.READY) {
            return@withLock failure(
                EngineErrorCode.INVALID_STATE,
                EngineStage.INFERENCE,
                "READY 상태에서만 기준 얼굴을 crop할 수 있습니다. 현재 상태=$state",
            )
        }
        if (jpeg.isEmpty() || resizeWidth !in 1..2048 || !marginRatio.isFinite() || marginRatio !in 0f..2f) {
            return@withLock failure(
                EngineErrorCode.INVALID_INPUT,
                EngineStage.INFERENCE,
                "jpeg, resizeWidth(1~2048), marginRatio(0.0~2.0)를 확인하세요.",
            )
        }
        val currentSdk = sdk ?: return@withLock failure(
            EngineErrorCode.INVALID_STATE,
            EngineStage.INFERENCE,
            "READY 상태지만 SDK instance가 없습니다.",
        )

        try {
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
                    "기준 이미지 얼굴 검출 결과가 null입니다.",
                )
            if (faces.last_error != NativeError.NoError) {
                return@withLock nativeFailure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "기준 이미지 얼굴 검출에 실패했습니다.",
                    faces.last_error,
                )
            }
            val face = faces.faces?.firstOrNull()
                ?: return@withLock failure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "선택 이미지에서 얼굴을 찾지 못했습니다.",
                    recoveryHint = "정면 얼굴이 선명한 이미지를 다시 선택하세요.",
                )
            val box = face.box
                ?: return@withLock failure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "검출된 얼굴 box가 null입니다.",
                )
            val bgr = input.bgr_image_buffer
                ?: return@withLock failure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "InputImage BGR buffer가 null입니다.",
                )
            val pixelCount = input.width.toLong() * input.height.toLong()
            if (input.width <= 0 || input.height <= 0 || pixelCount > Int.MAX_VALUE || bgr.size < pixelCount * 3L) {
                return@withLock failure(
                    EngineErrorCode.INVALID_INPUT,
                    EngineStage.INFERENCE,
                    "InputImage 크기 또는 BGR buffer가 올바르지 않습니다.",
                )
            }

            val expandedWidth = kotlin.math.round(box.width * (1f + marginRatio * 2f))
                .toInt().coerceIn(1, input.width)
            val expandedHeight = kotlin.math.round(box.height * (1f + marginRatio * 2f))
                .toInt().coerceIn(1, input.height)
            val startX = kotlin.math.round(box.x - (expandedWidth - box.width) / 2f).toInt()
            val startY = kotlin.math.round(box.y - (expandedHeight - box.height) / 2f).toInt()
            val outputHeight = kotlin.math.round(resizeWidth * expandedHeight.toFloat() / expandedWidth)
                .toInt().coerceAtLeast(1)

            val argb = IntArray(pixelCount.toInt())
            var sourceIndex = 0
            for (index in argb.indices) {
                val blue = bgr[sourceIndex].toInt() and 0xFF
                val green = bgr[sourceIndex + 1].toInt() and 0xFF
                val red = bgr[sourceIndex + 2].toInt() and 0xFF
                argb[index] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
                sourceIndex += 3
            }

            val source = Bitmap.createBitmap(argb, input.width, input.height, Bitmap.Config.ARGB_8888)
            var cropped: Bitmap? = null
            var resized: Bitmap? = null
            try {
                cropped = Bitmap.createBitmap(expandedWidth, expandedHeight, Bitmap.Config.ARGB_8888)
                Canvas(cropped).drawBitmap(
                    source,
                    Rect(startX, startY, startX + expandedWidth, startY + expandedHeight),
                    Rect(0, 0, expandedWidth, expandedHeight),
                    null,
                )
                resized = Bitmap.createScaledBitmap(cropped, resizeWidth, outputHeight, true)
                val outputBitmap = requireNotNull(resized)
                val output = ByteArrayOutputStream()
                val compressed = output.use { stream ->
                    check(outputBitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)) {
                        "cropped face JPEG 압축에 실패했습니다."
                    }
                    stream.toByteArray()
                }
                EngineResult.Success(CroppedFaceImage(compressed, resizeWidth, outputHeight))
            } finally {
                if (resized != null && resized !== cropped) resized.recycle()
                cropped?.recycle()
                source.recycle()
            }
        } catch (error: Throwable) {
            failure(
                EngineErrorCode.INFERENCE_FAILED,
                EngineStage.INFERENCE,
                error.message ?: "기준 얼굴 crop 중 알 수 없는 오류가 발생했습니다.",
                cause = error,
            )
        }
    }

    override suspend fun close(): EngineResult<Unit> = operationMutex.withLock {
        if (state == EngineState.CLOSED || (state == EngineState.NEW && sdk == null)) {
            state = EngineState.CLOSED
            return@withLock EngineResult.Success(Unit)
        }

        val currentSdk = sdk
        if (currentSdk == null) {
            clearReferences()
            state = EngineState.CLOSED
            return@withLock EngineResult.Success(Unit)
        }

        return@withLock try {
            val result = currentSdk.Deinitialize()
            if (!result.result || result.last_error != NativeError.NoError) {
                state = EngineState.FAILED
                nativeFailure(
                    EngineErrorCode.SDK_CLOSE_FAILED,
                    EngineStage.DEINITIALIZE,
                    "FaceSDK Deinitialize에 실패했습니다.",
                    result.last_error,
                )
            } else {
                clearReferences()
                state = EngineState.CLOSED
                EngineResult.Success(Unit)
            }
        } catch (error: Throwable) {
            state = EngineState.FAILED
            failure(
                EngineErrorCode.SDK_CLOSE_FAILED,
                EngineStage.DEINITIALIZE,
                error.message ?: "SDK 종료 중 알 수 없는 오류가 발생했습니다.",
                cause = error,
            )
        }
    }

    private fun applyDetectionConfig(sdk: FaceSDK, config: SdkConfig): EngineResult.Failure? {
        val count = sdk.SetMaxDetectableCount(config.detection.maxFaceCount)
        if (!count.result || count.last_error != NativeError.NoError) {
            return nativeFailure(
                EngineErrorCode.SDK_INITIALIZE_FAILED,
                EngineStage.CORE_INITIALIZE,
                "maxFaceCount 적용에 실패했습니다.",
                count.last_error,
            )
        }
        val size = sdk.SetDetectableSize(config.detection.minFaceSizePx, config.detection.maxFaceSizePx)
        if (!size.result || size.last_error != NativeError.NoError) {
            return nativeFailure(
                EngineErrorCode.SDK_INITIALIZE_FAILED,
                EngineStage.CORE_INITIALIZE,
                "detectableSize 적용에 실패했습니다.",
                size.last_error,
            )
        }
        val interval = sdk.SetDetectingInterval(config.detection.detectingInterval)
        return if (!interval.result || interval.last_error != NativeError.NoError) {
            nativeFailure(
                EngineErrorCode.SDK_INITIALIZE_FAILED,
                EngineStage.CORE_INITIALIZE,
                "detectingInterval 적용에 실패했습니다.",
                interval.last_error,
            )
        } else {
            null
        }
    }

    private fun enableFeatures(sdk: FaceSDK, features: Set<FaceFeature>): EngineResult.Failure? {
        if (FaceFeature.FEATURE in features) {
            val extension = sdk.GetFeatureExtension()
                ?: return featureFailure("FeatureExtension을 가져오지 못했습니다.")
            extension.Enable().let { result ->
                if (!result.result || result.last_error != NativeError.NoError) {
                    return featureFailure("FeatureExtension Enable에 실패했습니다.", result.last_error)
                }
            }
            featureExtension = extension
        }
        if (FaceFeature.ATTRIBUTE in features) {
            val extension = sdk.GetAttributeExtension()
                ?: return featureFailure("AttributeExtension을 가져오지 못했습니다.")
            extension.Enable().let { result ->
                if (!result.result || result.last_error != NativeError.NoError) {
                    return featureFailure("AttributeExtension Enable에 실패했습니다.", result.last_error)
                }
            }
            attributeExtension = extension
        }
        if (FaceFeature.LIVENESS in features) {
            val extension = sdk.GetAntispoofingExtension()
                ?: return featureFailure("AntispoofingExtension을 가져오지 못했습니다.")
            extension.Enable().let { result ->
                if (!result.result || result.last_error != NativeError.NoError) {
                    return featureFailure("AntispoofingExtension Enable에 실패했습니다.", result.last_error)
                }
            }
            livenessExtension = extension
        }
        return null
    }

    private fun warmup(sdk: FaceSDK, mode: WarmupMode): EngineResult.Failure? {
        val jpeg = appContext.assets.open("warmup/min_face.jpg").use { it.readBytes() }
        val input = FaceSDK.CreateInputImageFromJPEGBinary(jpeg)
            ?: return warmupFailure("warm-up image 변환에 실패했습니다.")
        val faces = sdk.DetectFaceInSingleImage(input)
            ?: return warmupFailure("warm-up detection이 null을 반환했습니다.")
        if (faces.last_error != NativeError.NoError) {
            return warmupFailure("warm-up detection에 실패했습니다.", faces.last_error)
        }
        // Detection 호출 자체로 core model 예열은 완료됩니다. 배포사가 교체한
        // warm-up image에서 얼굴이 검출되지 않아도 SDK 사용 가능 상태를 막지 않습니다.
        val face = faces.faces?.firstOrNull() ?: return null
        if (mode == WarmupMode.DETECTION) return null

        featureExtension?.EstimateFaceQuality(input, face, false)?.let {
            if (it.last_error != NativeError.NoError) return warmupFailure("Feature warm-up에 실패했습니다.", it.last_error)
        }
        attributeExtension?.CheckMask(input, face)?.let {
            if (it.last_error != NativeError.NoError) return warmupFailure("Attribute warm-up에 실패했습니다.", it.last_error)
        }
        livenessExtension?.EstimateFaceQualityFromBGRImage(input, face)?.let {
            if (it.last_error != NativeError.NoError) return warmupFailure("Liveness warm-up에 실패했습니다.", it.last_error)
        }
        return null
    }

    private fun analyzeFeatureQuality(input: InputImage, face: NativeFace): OptionalAnalysis<Float>? {
        val extension = featureExtension ?: return null
        val result = extension.EstimateFaceQuality(input, face, false)
        return if (result == null || result.last_error != NativeError.NoError) {
            OptionalAnalysis(
                nativeFailure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "feature quality 분석에 실패했습니다.",
                    result?.last_error,
                ),
            )
        } else {
            OptionalAnalysis(EngineResult.Success(result.quality))
        }
    }

    private fun analyzeMask(input: InputImage, face: NativeFace): OptionalAnalysis<Float>? {
        val extension = attributeExtension ?: return null
        val result = extension.CheckMask(input, face)
        return if (result == null || result.last_error != NativeError.NoError || result.mask == null) {
            OptionalAnalysis(
                nativeFailure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "mask 분석에 실패했습니다.",
                    result?.last_error,
                ),
            )
        } else {
            OptionalAnalysis(EngineResult.Success(result.mask.confidence))
        }
    }

    private fun analyzeLiveness(input: InputImage, face: NativeFace): OptionalAnalysis<Float?>? {
        val extension = livenessExtension ?: return null
        val result = extension.CheckLivenessFromBGRImage(input, face)
        if (result == null || result.last_error != NativeError.NoError) {
            return OptionalAnalysis(
                nativeFailure(
                    EngineErrorCode.INFERENCE_FAILED,
                    EngineStage.INFERENCE,
                    "liveness 분석에 실패했습니다.",
                    result?.last_error,
                ),
            )
        }
        livenessFrameCount += 1
        return OptionalAnalysis(EngineResult.Success(result.confidence.takeIf { livenessFrameCount >= 4 }))
    }

    private fun resetLivenessState() {
        livenessFrameCount = 0
        lastTrackingId = null
        runCatching { livenessExtension?.ResetInputBGRLivenessChecker() }
    }

    private fun mapFace(face: NativeFace): DetectedFace? {
        val box = face.box ?: return null
        val pose = face.pose ?: return null
        return DetectedFace(
            trackingId = face.id,
            box = FaceBox(box.x, box.y, box.width, box.height),
            pose = FacePose(pose.yaw_degree, pose.pitch_degree, pose.roll_degree),
        )
    }

    private fun cleanupNative() {
        runCatching { sdk?.Deinitialize() }
        clearReferences()
    }

    private fun clearReferences() {
        sdk = null
        featureExtension = null
        attributeExtension = null
        livenessExtension = null
        activeConfig = null
        engineInfo = null
        resetLivenessState()
    }

    private fun featureFailure(message: String, error: NativeError? = null) = nativeFailure(
        EngineErrorCode.FEATURE_ENABLE_FAILED,
        EngineStage.FEATURE_ENABLE,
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
        recoveryHint = "model/license와 활성화한 feature 구성을 확인하세요.",
        nativeCode = nativeError?.toString(),
    )

    private fun failure(
        code: EngineErrorCode,
        stage: EngineStage,
        message: String,
        recoveryHint: String? = null,
        nativeCode: String? = null,
        cause: Throwable? = null,
    ): EngineResult.Failure = EngineResult.Failure(
        EngineError(code, stage, message, recoveryHint, nativeCode, cause),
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
        (SystemClock.elapsedRealtimeNanos() - startedNanos) / 1_000_000L

    private fun EngineObserver.progress(
        state: EngineState,
        stage: EngineStage,
        message: String,
        elapsedMs: Long? = null,
    ) = onProgress(EngineProgress(state, stage, message, elapsedMs))

    private fun stageFor(state: EngineState): EngineStage = when (state) {
        EngineState.PREPARING_MODEL -> EngineStage.MODEL_PREPARE
        EngineState.INITIALIZING_CORE -> EngineStage.CORE_INITIALIZE
        EngineState.ENABLING_FEATURES -> EngineStage.FEATURE_ENABLE
        EngineState.WARMING_UP -> EngineStage.WARMUP
        EngineState.CLOSED -> EngineStage.DEINITIALIZE
        else -> EngineStage.CORE_INITIALIZE
    }

    private data class OptionalAnalysis<T>(val result: EngineResult<T>) {
        fun getOrFailure(): EngineResult<T> = result
    }
}
