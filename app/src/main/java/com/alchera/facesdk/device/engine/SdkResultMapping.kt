package com.alchera.facesdk.device.engine

import android.os.SystemClock
import com.alchera.facesdk.device.core.DetectedFace
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineErrorCode
import com.alchera.facesdk.device.core.EngineResult
import com.alchera.facesdk.device.core.EngineStage
import com.alchera.facesdk.device.core.EngineState
import com.alchera.facesdk.device.core.FaceBox
import com.alchera.facesdk.device.core.FacePose
import com.alchera.facesdk.device.core.FaceSdkError
import com.alchera.facesdk.device.core.StageTiming
import com.alcherainc.facesdk.error.Error as NativeError
import com.alcherainc.facesdk.type.Face as NativeFace

/*
 * SDK가 돌려준 것을 이 sample의 타입으로 옮기는 함수들. 상태를 갖지 않으므로
 * [AndroidFaceEngine] 밖에 두고, engine 파일에는 "언제 무엇을 호출하는가"만 남긴다.
 *
 * - 실패: native `Error`와 단계 정보를 [EngineResult.Failure]로
 * - 얼굴: native `Face`를 [DetectedFace]로
 * - 시간: 단계별 소요 시간을 [StageTiming]으로
 */

internal fun notReady(stage: EngineStage, state: EngineState): EngineResult.Failure = failure(
    EngineErrorCode.INVALID_STATE,
    stage,
    "READY 상태에서만 호출할 수 있습니다. 현재 상태=$state",
    recoveryHint = "initialize(config)를 먼저 호출하세요.",
)

internal fun toDetectedFace(face: NativeFace): DetectedFace? {
    val box = face.box ?: return null
    val pose = face.pose ?: return null
    return DetectedFace(
        id = face.id,
        box = FaceBox(box.x, box.y, box.width, box.height),
        pose = FacePose(pose.yaw_degree, pose.pitch_degree, pose.roll_degree),
    )
}

internal fun extensionFailure(message: String, error: NativeError? = null) = nativeFailure(
    EngineErrorCode.EXTENSION_ENABLE_FAILED,
    EngineStage.EXTENSION_ENABLE,
    message,
    error,
)

internal fun warmupFailure(message: String, error: NativeError? = null) = nativeFailure(
    EngineErrorCode.WARMUP_FAILED,
    EngineStage.WARMUP,
    message,
    error,
)

internal fun nativeFailure(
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

internal fun failure(
    code: EngineErrorCode,
    stage: EngineStage,
    message: String,
    recoveryHint: String? = null,
    nativeError: FaceSdkError? = null,
    cause: Throwable? = null,
): EngineResult.Failure = EngineResult.Failure(
    EngineError(code, stage, message, recoveryHint, nativeError, cause),
)

internal inline fun <T> timed(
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

internal fun elapsedMs(startedNanos: Long): Long =
    elapsedMs(startedNanos, SystemClock.elapsedRealtimeNanos())

internal fun elapsedMs(startedNanos: Long, endedNanos: Long): Long =
    (endedNanos - startedNanos) / 1_000_000L

internal fun stageFor(state: EngineState): EngineStage = when (state) {
    EngineState.PREPARING_MODEL -> EngineStage.MODEL_PREPARE
    EngineState.ACTIVATING -> EngineStage.DEVICE_ACTIVATION
    EngineState.INITIALIZING_CORE -> EngineStage.CORE_INITIALIZE
    EngineState.ENABLING_EXTENSIONS -> EngineStage.EXTENSION_ENABLE
    EngineState.WARMING_UP -> EngineStage.WARMUP
    EngineState.DEINITIALIZED -> EngineStage.DEINITIALIZE
    else -> EngineStage.CORE_INITIALIZE
}
