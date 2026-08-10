package com.alchera.facesdk.device.engine

import android.content.Context
import com.alchera.facesdk.device.core.DetectionReport
import com.alchera.facesdk.device.core.CroppedFaceImage
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineErrorCode
import com.alchera.facesdk.device.core.EngineInfo
import com.alchera.facesdk.device.core.EngineObserver
import com.alchera.facesdk.device.core.EngineResult
import com.alchera.facesdk.device.core.EngineStage
import com.alchera.facesdk.device.core.EngineState
import com.alchera.facesdk.device.core.FaceEngine
import com.alchera.facesdk.device.core.FaceFrame
import com.alchera.facesdk.device.core.SdkConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
            if (engine.state in setOf(EngineState.CLOSED, EngineState.FAILED)) {
                engine = factory()
            }
            engine.initialize(config, observer)
        }

    suspend fun detectFace(frame: FaceFrame): EngineResult<DetectionReport> = engine.detectFace(frame)

    suspend fun cropFace(
        jpeg: ByteArray,
        resizeWidth: Int = 150,
        marginRatio: Float = 0.25f,
    ): EngineResult<CroppedFaceImage> = engine.cropFace(jpeg, resizeWidth, marginRatio)

    suspend fun close(): EngineResult<Unit> = ownerMutex.withLock { engine.close() }

    fun notReadyFailure(): EngineResult.Failure = EngineResult.Failure(
        EngineError(
            EngineErrorCode.INVALID_STATE,
            EngineStage.INFERENCE,
            "SDK가 READY 상태가 아닙니다. 현재 상태=${engine.state}",
            "initialize(config)를 먼저 호출하세요.",
        ),
    )
}
