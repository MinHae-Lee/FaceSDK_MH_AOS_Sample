package com.alchera.facesdk.device.core

interface FaceEngine {
    val state: EngineState

    suspend fun initialize(
        config: SdkConfig,
        observer: EngineObserver = EngineObserver.None,
    ): EngineResult<EngineInfo>

    suspend fun detectFace(frame: FaceFrame): EngineResult<DetectionReport>

    suspend fun cropFace(
        jpeg: ByteArray,
        resizeWidth: Int = 150,
        marginRatio: Float = 0.25f,
    ): EngineResult<CroppedFaceImage>

    suspend fun close(): EngineResult<Unit>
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
    ENABLING_FEATURES,
    WARMING_UP,
    READY,
    FAILED,
    CLOSED,
}

enum class EngineStage {
    MODEL_PREPARE,
    NATIVE_LOAD,
    CORE_INITIALIZE,
    FEATURE_ENABLE,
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

data class EngineInfo(
    val sdkVersion: String,
    val modelSetId: String,
    val modelDirectory: String,
    val enabledFeatures: Set<FaceFeature>,
    val timings: List<StageTiming>,
)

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

data class FaceBox(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
)

data class FacePose(
    val yaw: Float,
    val pitch: Float,
    val roll: Float,
)

data class DetectedFace(
    val trackingId: Int,
    val box: FaceBox,
    val pose: FacePose,
)

data class DetectionReport(
    val faces: List<DetectedFace>,
    val inferenceMs: Long,
    val featureQuality: Float? = null,
    val passesFeatureQuality: Boolean? = null,
    val maskConfidence: Float? = null,
    val isMasked: Boolean? = null,
    val livenessConfidence: Float? = null,
    val passesLiveness: Boolean? = null,
    val validation: FaceValidationResult? = null,
)

data class CroppedFaceImage(
    val jpeg: ByteArray,
    val width: Int,
    val height: Int,
)
