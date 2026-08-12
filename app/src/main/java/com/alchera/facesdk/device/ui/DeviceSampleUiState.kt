package com.alchera.facesdk.device.ui

import com.alchera.facesdk.device.core.DetectionConfig
import com.alchera.facesdk.device.core.DetectionReport
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineInfo
import com.alchera.facesdk.device.core.EngineProgress
import com.alchera.facesdk.device.core.EngineState
import com.alchera.facesdk.device.core.FaceResultCode
import com.alchera.facesdk.device.core.FaceSdkLimits
import com.alchera.facesdk.device.core.FrameOrientation
import com.alchera.facesdk.device.core.PolicyConfig
import com.alchera.facesdk.device.core.SdkConfig
import com.alchera.facesdk.device.core.SdkExtension
import com.alchera.facesdk.device.core.ThresholdCheck
import com.alchera.facesdk.device.core.WarmupMode
import com.alchera.facesdk.device.server.FaceCompareResult
import com.alchera.facesdk.device.server.FaceServerConfig
import com.alchera.facesdk.device.server.LivenessMultiFrameResult
import com.alchera.facesdk.device.server.ServerError

/*
 * 화면이 보는 상태. [DeviceSampleViewModel]이 유일한 생산자이고 Compose는 읽기만 한다.
 * 어떤 값이 화면에 나가는지 한눈에 보려면 이 파일만 읽으면 된다.
 */

data class CaptureSaveState(
    val isSaving: Boolean = false,
    val savedCount: Int? = null,
    /** 저장된 앨범 경로. 사용자가 어디서 확인할 수 있는지 안내한다. */
    val location: String? = null,
    val error: String? = null,
)

data class ServerVerification(
    val isRunning: Boolean = false,
    val compare: FaceCompareResult? = null,
    val compareError: ServerError? = null,
    val liveness: LivenessMultiFrameResult? = null,
    val livenessError: ServerError? = null,
    val inputError: String? = null,
) {
    val hasResponse: Boolean
        get() = compare != null || compareError != null || liveness != null || livenessError != null

    val isAuthenticated: Boolean
        get() = compare?.isMatch == true && liveness?.isLive == true
}

/**
 * 화면 방향 자동 보정의 진행 상태.
 *
 * `RUNNING` 동안에는 판정 결과를 화면에 올리지 않는다. 아직 방향이 정해지지 않아 나오는
 * `ERR_NO_FACE`는 사용자가 고칠 수 있는 문제가 아니기 때문이다.
 */
data class OrientationCalibration(
    val status: Status = Status.IDLE,
    val analyzedFrames: Int = 0,
) {
    val isRunning: Boolean get() = status == Status.RUNNING

    enum class Status {
        IDLE,
        RUNNING,
        DONE,
        FAILED,
    }
}

data class DeviceSampleUiState(
    val step: SampleStep = SampleStep.START,
    val referenceUri: String? = null,
    /** `DetectFaceInSingleImage` 결과를 `FaceCropSpec.REFERENCE`로 crop한 JPEG. `/compare`의 `image_a`. */
    val referenceFaceJpeg: ByteArray? = null,
    val isReferenceProcessing: Boolean = false,
    val referenceError: String? = null,
    val mode: SampleMode? = null,
    val engineState: EngineState = EngineState.NEW,
    val isInitializing: Boolean = false,
    val configDraft: SdkConfig = SdkConfig(
        enabledExtensions = setOf(SdkExtension.ATTRIBUTE, SdkExtension.FEATURE, SdkExtension.ANTISPOOFING),
        detection = DetectionConfig(maxDetectableCount = 1, minDetectableSize = 24f),
        policy = PolicyConfig(),
        warmupMode = WarmupMode.ENABLED_EXTENSIONS,
    ),
    val activeConfig: SdkConfig? = null,
    val engineInfo: EngineInfo? = null,
    val progress: List<EngineProgress> = emptyList(),
    val report: DetectionReport? = null,
    val resultCode: FaceResultCode? = null,
    val error: EngineError? = null,
    val cameraError: String? = null,
    val analyzedFrames: Long = 0,
    val inferenceFailures: Long = 0,
    /**
     * 마지막으로 실제 계산된 liveness 값.
     *
     * liveness는 다른 검사를 모두 통과한 frame에서만 호출하므로 [report]의 값은 자주 비어 있다.
     * 화면에서 수치가 깜박이지 않도록 마지막 값을 남긴다.
     */
    val lastLiveness: ThresholdCheck? = null,
    /**
     * 화면 preview와 SDK 입력이 공유하는 단일 회전 모델.
     *
     * CameraX가 알려주는 `ImageProxy.imageInfo.rotationDegrees`는 sensor 장착 각도와 display 회전으로
     * 계산되는데, IoT 장비는 이 값이 실제 화면 방향과 어긋나는 경우가 있다.
     * [FrameOrientation.userRotationDegrees]가 그 차이를 메우고, 값은 자동 보정 또는 `↻` 버튼이 정한다.
     */
    val orientation: FrameOrientation = FrameOrientation(),
    val calibration: OrientationCalibration = OrientationCalibration(),
    val serverConfig: FaceServerConfig = FaceServerConfig(),
    /**
     * 결과 화면으로 넘어가기 전에 모아야 하는 원본 frame 수. 설정에서 1~20으로 바꾸며 두 mode가 같은 값을 쓴다.
     *
     * SDK의 liveness는 연속 [FaceSdkLimits.REQUIRED_BGR_LIVENESS_FRAMES]장을 요구하므로,
     * 이 값이 그보다 작으면 판정에 쓸 frame이 부족해 liveness 값이 나오지 않는다.
     */
    val capturedFrameTarget: Int = FaceSdkLimits.REQUIRED_BGR_LIVENESS_FRAMES,
    val server: ServerVerification = ServerVerification(),
    /** 앨범 저장에 사용할 수 있는, 현재 보관 중인 촬영 frame 수. */
    val capturedFrameCount: Int = 0,
    /** 수집을 끝내고 liveness 판정과 JPEG 인코딩을 처리하는 중. */
    val isFinalizingCapture: Boolean = false,
    val capturedSave: CaptureSaveState = CaptureSaveState(),
) {
    val isCaptureReady: Boolean
        get() = resultCode == FaceResultCode.OK && capturedFrameCount > 0

    /**
     * Client Mode 최종 판정.
     *
     * 촬영이 끝나 [isFinalizingCapture]가 내려가고, liveness가 기준을 넘었을 때만 성공이다.
     * ANTISPOOFING을 쓰지 않으면 [lastLiveness]가 null이므로 liveness 조건은 없는 것으로 본다.
     */
    val isClientAuthenticated: Boolean
        get() = capturedFrameCount > 0 && !isFinalizingCapture && lastLiveness?.isValid != false

    /**
     * 앨범에 저장될 이미지 수. [capturedFrameTarget]이 기본값 4일 때 6장이다.
     *
     * | 구분 | 장수 | 출처 |
     * |---|---|---|
     * | liveness 원본 | [capturedFrameTarget] | 조건을 만족한 촬영 frame 전체 |
     * | compare `image_b` | 1 | liveness 원본 중 **마지막 장**을 `croppedFace`한 것 |
     * | compare `image_a` | 1 | 앨범에서 고른 기준 사진을 `croppedFace`한 것 |
     */
    val capturedImageCount: Int
        get() = capturedFrameCount +
            (if (capturedFrameCount > 0) 1 else 0) +
            (if (referenceFaceJpeg != null) 1 else 0)
}

enum class SampleStep {
    START,
    REFERENCE,
    MODE,
    CAPTURE,
    RESULT,
    SETTINGS,
}

enum class SampleMode {
    CLIENT,
    SERVER,
}
