package com.alchera.facesdk.device.ui

import com.alchera.facesdk.device.core.DetectionConfig
import com.alchera.facesdk.device.core.DetectionReport
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineInfo
import com.alchera.facesdk.device.core.EngineProgress
import com.alchera.facesdk.device.core.EngineState
import com.alchera.facesdk.device.core.FaceMatch
import com.alchera.facesdk.device.core.FaceResultCode
import com.alchera.facesdk.device.core.FaceSdkLimits
import com.alchera.facesdk.device.core.FrameOrientation
import com.alchera.facesdk.device.core.PolicyConfig
import com.alchera.facesdk.device.core.SdkConfig
import com.alchera.facesdk.device.core.SdkExtension
import com.alchera.facesdk.device.core.ThresholdCheck
import com.alchera.facesdk.device.core.WarmupMode
import com.alchera.facesdk.device.license.PinRequestRelay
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
    /**
     * SDK 준비가 끝나면 이동할 화면. 아직 요청이 없으면 null이다.
     *
     * app이 켜지면 화면 이동 없이 SDK를 미리 올리므로, [isInitializing]이 곧 "사용자가 기다리는 중"은
     * 아니다. 준비 도중에 누른 버튼을 삼키지 않으려고 목적지를 적어 두고 끝나는 즉시 이동한다.
     */
    val pendingStep: SampleStep? = null,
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
     * 기준 사진과 촬영 얼굴의 on-device 비교 결과. 수집이 끝난 뒤 한 번 계산한다.
     *
     * 기준 사진이 없거나 FEATURE extension이 꺼져 있으면 null이며, 이는 실패가 아니라
     * "비교하지 않음"이다. Server Mode에서는 서버도 따로 비교하므로 두 결과가 함께 표시된다.
     */
    val faceMatch: FaceMatch? = null,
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
    /** COUNTER 첫 활성화 중 보안키 PIN을 기다리는 요청. 없으면 null. PIN 값 자체는 상태에 싣지 않는다. */
    val pinRequest: PinRequestRelay.Request? = null,
    /** 활성화 단계에서 사용자가 해야 할 일(키 연결·터치·PIN). 활성화가 아니면 null. */
    val activationMessage: String? = null,
) {
    val isCaptureReady: Boolean
        get() = resultCode == FaceResultCode.OK && capturedFrameCount > 0

    /** 사용자가 이동을 요청해 놓고 SDK 준비를 기다리는 중. 이때만 화면에 대기 표시를 낸다. */
    val isAwaitingEngine: Boolean get() = pendingStep != null

    /**
     * Client Mode 최종 판정. 살아 있는 사람인지(liveness)와 기준 사진과 같은 사람인지(match)를 모두 본다.
     *
     * 촬영이 끝나 [isFinalizingCapture]가 내려간 뒤에만 성공일 수 있다.
     * 쓰지 않는 검사는 조건에서 빠진다. ANTISPOOFING을 끄면 [lastLiveness]가,
     * FEATURE를 끄거나 기준 사진이 없으면 [faceMatch]가 null이 되고 그 검사는 없는 것으로 본다.
     */
    val isClientAuthenticated: Boolean
        get() = capturedFrameCount > 0 &&
            !isFinalizingCapture &&
            lastLiveness?.isValid != false &&
            faceMatch?.isMatch != false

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
