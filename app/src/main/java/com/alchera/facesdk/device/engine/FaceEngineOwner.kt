package com.alchera.facesdk.device.engine

import android.content.Context
import com.alchera.facesdk.device.core.CapturedBundle
import com.alchera.facesdk.device.core.DetectedFace
import com.alchera.facesdk.device.core.DetectionReport
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineErrorCode
import com.alchera.facesdk.device.core.EngineInfo
import com.alchera.facesdk.device.core.EngineObserver
import com.alchera.facesdk.device.core.EngineResult
import com.alchera.facesdk.device.core.EngineStage
import com.alchera.facesdk.device.core.EngineState
import com.alchera.facesdk.device.core.FaceBox
import com.alchera.facesdk.device.core.FaceCropSpec
import com.alchera.facesdk.device.core.FaceEngine
import com.alchera.facesdk.device.core.FaceFrame
import com.alchera.facesdk.device.core.SdkConfig
import com.alchera.facesdk.device.core.SingleImageReport
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * [FaceEngine] instance의 소유자. `DEINITIALIZED` 또는 `FAILED` instance는 재사용하지 않고 새로 만든다.
 */
class FaceEngineOwner(
    context: Context,
    private val factory: () -> FaceEngine = { AndroidFaceEngine(context.applicationContext) },
) {
    private val ownerMutex = Mutex()
    private var engine: FaceEngine = factory()

    val state: EngineState
        get() = engine.state

    suspend fun initialize(config: SdkConfig, observer: EngineObserver): EngineResult<EngineInfo> =
        ownerMutex.withLock {
            if (engine.state in setOf(EngineState.DEINITIALIZED, EngineState.FAILED)) {
                engine = factory()
            }
            engine.initialize(config, observer)
        }

    suspend fun reconfigure(config: SdkConfig): EngineResult<EngineInfo> =
        ownerMutex.withLock { engine.reconfigure(config) }

    suspend fun detectFaceInContinuousImage(frame: FaceFrame, retainLimit: Int): EngineResult<DetectionReport> =
        engine.detectFaceInContinuousImage(frame, retainLimit)

    suspend fun probeFaces(frame: FaceFrame): EngineResult<List<DetectedFace>> = engine.probeFaces(frame)

    suspend fun detectFaceInSingleImage(
        jpeg: ByteArray,
        crop: FaceCropSpec = FaceCropSpec.REFERENCE,
    ): EngineResult<SingleImageReport> = engine.detectFaceInSingleImage(jpeg, crop)

    suspend fun finalizeRetainedFrames(
        crop: FaceCropSpec = FaceCropSpec.SELFIE,
    ): EngineResult<CapturedBundle> = engine.finalizeRetainedFrames(crop)

    suspend fun discardRetainedFrames() = engine.discardRetainedFrames()

    suspend fun resetTrackState(): EngineResult<Unit> = engine.resetTrackState()

    suspend fun deinitialize(): EngineResult<Unit> = ownerMutex.withLock { engine.deinitialize() }

    fun notReadyFailure(): EngineResult.Failure = EngineResult.Failure(
        EngineError(
            EngineErrorCode.INVALID_STATE,
            EngineStage.INFERENCE,
            "SDK가 READY 상태가 아닙니다. 현재 상태=${engine.state}",
            "initialize(config)를 먼저 호출하세요.",
        ),
    )
}
