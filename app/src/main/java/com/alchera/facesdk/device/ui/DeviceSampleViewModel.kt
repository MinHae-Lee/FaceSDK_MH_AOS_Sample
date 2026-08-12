package com.alchera.facesdk.device.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alchera.facesdk.device.core.DetectionConfig
import com.alchera.facesdk.device.core.DetectionReport
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineInfo
import com.alchera.facesdk.device.core.EngineObserver
import com.alchera.facesdk.device.core.EngineProgress
import com.alchera.facesdk.device.core.EngineResult
import com.alchera.facesdk.device.core.EngineState
import com.alchera.facesdk.device.core.FaceCropSpec
import com.alchera.facesdk.device.core.FaceFrame
import com.alchera.facesdk.device.core.FaceResultCode
import com.alchera.facesdk.device.core.FaceResultEvaluator
import com.alchera.facesdk.device.core.FaceSdkLimits
import com.alchera.facesdk.device.core.FaceValidationRules
import com.alchera.facesdk.device.core.FrameOrientation
import com.alchera.facesdk.device.core.GENERAL_VALIDATION_RULES
import com.alchera.facesdk.device.core.PolicyConfig
import com.alchera.facesdk.device.core.effectiveValidationRules
import com.alchera.facesdk.device.core.SdkConfig
import com.alchera.facesdk.device.core.SdkExtension
import com.alchera.facesdk.device.core.ThresholdCheck
import com.alchera.facesdk.device.core.ValidationProfile
import com.alchera.facesdk.device.core.WarmupMode
import com.alchera.facesdk.device.diagnostics.FrameDropReason
import com.alchera.facesdk.device.diagnostics.FramePipelineTrace
import com.alchera.facesdk.device.diagnostics.logInfo
import com.alchera.facesdk.device.diagnostics.logWarn
import com.alchera.facesdk.device.engine.FaceEngineOwner
import com.alchera.facesdk.device.engine.OrientationCalibrator
import com.alchera.facesdk.device.server.FaceCompareResult
import com.alchera.facesdk.device.server.FaceServerConfig
import com.alchera.facesdk.device.server.FaceServerRepository
import com.alchera.facesdk.device.server.LivenessMultiFrameResult
import com.alchera.facesdk.device.server.ServerError
import com.alchera.facesdk.device.server.ServerResult
import com.alchera.facesdk.device.settings.DeviceSettingsStore
import com.alchera.facesdk.device.storage.CapturedImage
import com.alchera.facesdk.device.storage.CapturedImageGallery
import com.alchera.facesdk.device.storage.GallerySaveResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

class DeviceSampleViewModel(
    private val owner: FaceEngineOwner,
    private val serverRepository: FaceServerRepository,
    private val gallery: CapturedImageGallery,
    private val settings: DeviceSettingsStore,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        DeviceSampleUiState(
            orientation = FrameOrientation(userRotationDegrees = settings.userRotationDegrees() ?: 0),
        ),
    )
    val uiState: StateFlow<DeviceSampleUiState> = _uiState.asStateFlow()

    private val calibrator = OrientationCalibrator(owner)
    private val trace = FramePipelineTrace()
    private val inferenceBusy = AtomicBoolean(false)
    /** 수집 완료 처리를 한 번만 실행하기 위한 표시. 완료 시점에 in-flight frame이 여러 개 남아 있다. */
    private val finalizeStarted = AtomicBoolean(false)
    private val captureLock = Any()
    private val capturedFrames = mutableListOf<ByteArray>()
    private var capturedFaceJpeg: ByteArray? = null
    private val fileNameTimestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    /** API 28 이하에서 앨범 저장 전에 요청해야 하는 권한. 그 이상에서는 null. */
    val galleryPermission: String? get() = gallery.requiredPermission

    fun hasGalleryPermission(): Boolean = gallery.hasPermission()

    fun startJourney() {
        val config = baseConfig()
        if (_uiState.value.engineState == EngineState.READY && _uiState.value.activeConfig == config) {
            _uiState.update { it.copy(step = SampleStep.REFERENCE) }
        } else {
            initialize(config, SampleStep.REFERENCE)
        }
    }

    fun openSettings() {
        if (!_uiState.value.isInitializing) _uiState.update { it.copy(step = SampleStep.SETTINGS) }
    }

    fun goToStart() {
        clearCapture()
        _uiState.update {
            it.copy(
                step = SampleStep.START,
                referenceUri = null,
                referenceFaceJpeg = null,
                mode = null,
                report = null,
                referenceError = null,
                server = ServerVerification(),
                capturedFrameCount = 0,
                capturedSave = CaptureSaveState(),
            )
        }
    }

    fun beginReferenceProcessing(uri: String) = _uiState.update {
        it.copy(
            referenceUri = uri,
            referenceFaceJpeg = null,
            isReferenceProcessing = true,
            referenceError = null,
            error = null,
            report = null,
        )
    }

    /** 앨범 이미지를 `DetectFaceInSingleImage`로 검출하고 비교용 crop을 만든다. */
    fun processReferenceImage(uri: String, jpeg: ByteArray) {
        if (!_uiState.value.isReferenceProcessing) return
        viewModelScope.launch(Dispatchers.IO) {
            when (val result = owner.detectFaceInSingleImage(jpeg, FaceCropSpec.REFERENCE)) {
                is EngineResult.Success -> _uiState.update {
                    it.copy(
                        referenceUri = uri,
                        referenceFaceJpeg = result.value.croppedFace.jpeg,
                        isReferenceProcessing = false,
                        error = null,
                    )
                }
                is EngineResult.Failure -> _uiState.update {
                    it.copy(isReferenceProcessing = false, referenceFaceJpeg = null, error = result.error)
                }
            }
        }
    }

    fun referenceImageError(error: Throwable) = _uiState.update {
        it.copy(
            isReferenceProcessing = false,
            referenceFaceJpeg = null,
            referenceError = error.message ?: error.javaClass.simpleName,
        )
    }

    fun continueToMode() {
        if (_uiState.value.referenceFaceJpeg != null) {
            _uiState.update { it.copy(step = SampleStep.MODE, report = null) }
        }
    }

    fun selectMode(mode: SampleMode) {
        val config = configFor(mode)
        if (_uiState.value.engineState == EngineState.READY && _uiState.value.activeConfig == config) {
            _uiState.update { it.copy(mode = mode) }
            enterCapture()
        } else {
            initialize(config, SampleStep.CAPTURE, mode)
        }
    }

    fun retryCapture() = enterCapture()

    fun navigateBack() {
        if (_uiState.value.isInitializing) return
        _uiState.update { state ->
            state.copy(
                step = when (state.step) {
                    SampleStep.START -> SampleStep.START
                    SampleStep.REFERENCE -> SampleStep.START
                    SampleStep.MODE -> SampleStep.REFERENCE
                    SampleStep.CAPTURE -> SampleStep.MODE
                    SampleStep.RESULT -> SampleStep.CAPTURE
                    SampleStep.SETTINGS -> SampleStep.START
                },
            )
        }
    }

    // region 설정

    fun setExtension(extension: SdkExtension, enabled: Boolean) {
        if (extension !in OPTIONAL_CLIENT_EXTENSIONS) return
        updateDraft { current ->
            val extensions = current.enabledExtensions.toMutableSet().apply {
                if (enabled) add(extension) else remove(extension)
            }
            current.copy(enabledExtensions = extensions)
        }
    }

    fun setValidationProfile(profile: ValidationProfile) = updateDraft {
        it.copy(policy = it.policy.copy(validationProfile = profile))
    }

    fun setCustomValidationRules(rules: FaceValidationRules) = updateDraft {
        it.copy(policy = it.policy.copy(validationProfile = ValidationProfile.CUSTOM, customValidationRules = rules))
    }

    /**
     * 현재 preset 값을 그대로 복사해 CUSTOM으로 전환한다.
     *
     * preset은 `ALCFaceValidationConfig.setByType`의 고정값이라 값을 바꿀 수 없으므로,
     * "GENERAL에서 yaw만 완화" 같은 조정은 preset 값을 시작점으로 하는 CUSTOM에서만 가능하다.
     * DISABLED에서 전환할 때는 기준값이 없으므로 GENERAL을 시작점으로 쓴다.
     */
    fun editValidationRulesFromCurrentProfile() = updateDraft {
        val baseline = it.policy.effectiveValidationRules() ?: GENERAL_VALIDATION_RULES
        it.copy(
            policy = it.policy.copy(
                validationProfile = ValidationProfile.CUSTOM,
                customValidationRules = baseline,
            ),
        )
    }

    fun setFaceQualityThreshold(value: Float) = updateDraft {
        it.copy(policy = it.policy.copy(faceQualityThreshold = value))
    }

    fun setAntispoofingFaceQualityThreshold(value: Float) = updateDraft {
        it.copy(policy = it.policy.copy(antispoofingFaceQualityThreshold = value))
    }

    fun setFaceMaskThreshold(value: Float) = updateDraft {
        it.copy(policy = it.policy.copy(faceMaskThreshold = value))
    }

    fun setLandmarkThreshold(value: Float) = updateDraft {
        it.copy(policy = it.policy.copy(landmarkThreshold = value))
    }

    /** 모든 threshold와 validation preset을 `PolicyConfig` 기본값으로 되돌린다. */
    fun resetPolicyToDefault() = updateDraft { it.copy(policy = PolicyConfig()) }

    fun setMaxDetectableCount(value: Int) = updateDraft {
        it.copy(detection = it.detection.copy(maxDetectableCount = value))
    }

    fun setMinDetectableSize(value: Float) = updateDraft {
        it.copy(detection = it.detection.copy(minDetectableSize = value))
    }

    fun setLivenessThreshold(value: Float) = updateDraft {
        it.copy(policy = it.policy.copy(livenessThreshold = value))
    }

    fun setServerBaseUrl(value: String) {
        if (_uiState.value.isInitializing) return
        _uiState.update { it.copy(serverConfig = it.serverConfig.copy(baseUrl = value.trim())) }
    }

    fun setCapturedFrameTarget(value: Int) {
        if (_uiState.value.isInitializing) return
        _uiState.update { it.copy(capturedFrameTarget = value.coerceIn(MIN_CAPTURE_FRAMES, MAX_CAPTURE_FRAMES)) }
    }

    // endregion

    // region 촬영

    /**
     * analyzer가 넘긴 frame을 추론에 쓸 수 있는지 확인하고 점유한다.
     *
     * false를 돌려준 frame은 SDK까지 가지 않으므로, 얼굴이 잡히지 않을 때 원인을 구분할 수 있도록
     * 사유를 [FramePipelineTrace]에 남긴다.
     */
    fun tryAcquireFrame(): Boolean {
        trace.onFrameArrived()
        val engineState = owner.state
        if (engineState != EngineState.READY) {
            trace.onFrameDropped(FrameDropReason.ENGINE_NOT_READY, engineState.name)
            return false
        }
        if (!inferenceBusy.compareAndSet(false, true)) {
            trace.onFrameDropped(FrameDropReason.PREVIOUS_FRAME_BUSY)
            return false
        }
        return true
    }

    /**
     * 화면과 SDK 입력을 함께 시계 방향으로 90도 돌린다.
     *
     * 자동 보정이 돌고 있었다면 사용자의 판단을 우선하므로 중단한다.
     */
    fun rotatePreview() {
        val rotated = _uiState.updateAndGet {
            it.copy(
                orientation = it.orientation.rotated(),
                calibration = OrientationCalibration(status = OrientationCalibration.Status.DONE),
            )
        }
        applyOrientation(rotated.orientation, "수동 보정")
    }

    /** 저장된 보정을 지우고 자동 보정을 다시 실행한다. */
    fun recalibrateOrientation() {
        settings.clearUserRotationDegrees()
        calibrator.reset()
        _uiState.update {
            it.copy(
                orientation = it.orientation.withUser(0),
                calibration = OrientationCalibration(status = OrientationCalibration.Status.RUNNING),
            )
        }
        trace.reset("자동 보정 재시작")
    }

    /**
     * 촬영 화면에 들어갈 때 보정이 필요한지 정한다.
     * 저장된 값이 있으면 그대로 쓰고, 없을 때만 4방향 탐색을 돌린다.
     */
    private fun startCalibrationIfNeeded() {
        val saved = settings.userRotationDegrees()
        if (saved != null) {
            _uiState.update {
                it.copy(
                    orientation = it.orientation.withUser(saved),
                    calibration = OrientationCalibration(status = OrientationCalibration.Status.DONE),
                )
            }
            return
        }
        calibrator.reset()
        _uiState.update {
            it.copy(calibration = OrientationCalibration(status = OrientationCalibration.Status.RUNNING))
        }
        logInfo("화면 방향 자동 보정을 시작합니다.")
    }

    /**
     * 같은 frame을 네 방향으로 시도해 방향을 고른다.
     *
     * 보정 중에는 판정 결과를 화면에 올리지 않는다. 잘못된 방향에서 나온 `ERR_NO_FACE`가
     * 안내 문구에 섞이면 사용자가 무엇을 해야 할지 알 수 없기 때문이다.
     */
    private suspend fun runCalibration(frame: FaceFrame, orientation: FrameOrientation) {
        when (val outcome = calibrator.offer(frame, orientation)) {
            is OrientationCalibrator.CalibrationOutcome.NeedMoreFrames -> _uiState.update {
                it.copy(calibration = it.calibration.copy(analyzedFrames = outcome.analyzed))
            }

            is OrientationCalibrator.CalibrationOutcome.Decided -> {
                _uiState.update {
                    it.copy(calibration = OrientationCalibration(status = OrientationCalibration.Status.DONE))
                }
                applyOrientation(orientation.withUser(outcome.userRotationDegrees), "자동 보정")
            }

            OrientationCalibrator.CalibrationOutcome.Failed -> _uiState.update {
                it.copy(calibration = OrientationCalibration(status = OrientationCalibration.Status.FAILED))
            }
        }
    }

    /**
     * 회전이 바뀌면 입력 영상의 방향이 달라지므로 촬영 진행 상황을 모두 버린다.
     * 자동 보정과 수동 보정이 같은 뒷정리를 해야 하므로 한 곳에 모은다.
     */
    private fun applyOrientation(orientation: FrameOrientation, reason: String) {
        _uiState.update {
            it.copy(
                orientation = orientation,
                lastLiveness = null,
                capturedFrameCount = 0,
                report = null,
                resultCode = null,
            )
        }
        clearCapture()
        settings.saveUserRotationDegrees(orientation.userRotationDegrees)
        trace.reset("$reason ${orientation.describe()}")
        logInfo("회전 보정 적용($reason) ${orientation.describe()}")
        viewModelScope.launch {
            if (owner.state == EngineState.READY) owner.resetTrackState()
        }
    }

    /**
     * @param orientation 이 frame에 실제로 적용된 회전. 자동 보정이 다른 후보를 시도할 때 기준각으로 쓴다.
     */
    fun submitFrame(frame: FaceFrame, orientation: FrameOrientation) {
        trace.onFrameSubmitted(frame, orientation)
        viewModelScope.launch(Dispatchers.Default) {
            try {
                if (_uiState.value.calibration.isRunning) {
                    runCalibration(frame, orientation)
                    return@launch
                }
                val snapshot = _uiState.value
                // 촬영 화면에서만 통과 frame을 보관한다. 보관은 engine이 하고 인코딩은 하지 않는다.
                val retainLimit = if (snapshot.step == SampleStep.CAPTURE) snapshot.requiredCaptureFrames else 0
                val report = when (val result = owner.detectFaceInContinuousImage(frame, retainLimit)) {
                    is EngineResult.Success -> result.value
                    is EngineResult.Failure -> {
                        trace.onDetectionFailed(result.error)
                        _uiState.update {
                            it.copy(error = result.error, inferenceFailures = it.inferenceFailures + 1)
                        }
                        return@launch
                    }
                }
                publishReport(report, FaceResultEvaluator.evaluate(report))
            } finally {
                inferenceBusy.set(false)
            }
        }
    }

    private fun publishReport(report: DetectionReport, resultCode: FaceResultCode) {
        val updated = _uiState.updateAndGet { state ->
            state.copy(
                report = report,
                resultCode = resultCode,
                analyzedFrames = state.analyzedFrames + 1,
                capturedFrameCount = if (state.step == SampleStep.CAPTURE) {
                    report.retainedFrames
                } else {
                    state.capturedFrameCount
                },
                error = null,
            )
        }
        trace.onDetection(report, updated.resultCode, resultCode == FaceResultCode.OK)
        // 필요한 장수를 채우면 촬영을 끝내고 liveness 판정과 인코딩으로 넘어간다.
        // in-flight frame이 남아 있어도 한 번만 통과시킨다.
        if (updated.step == SampleStep.CAPTURE &&
            report.retainedFrames >= updated.requiredCaptureFrames &&
            finalizeStarted.compareAndSet(false, true)
        ) {
            finalizeCapture()
        }
    }

    /**
     * 수집을 끝내고 liveness 판정과 JPEG 인코딩을 한 번에 처리한다.
     *
     * 이 두 작업을 촬영 루프에 두면 frame마다 400ms + 200ms 안팎이 붙어 "수집중"이 그만큼 길어진다.
     * 참고 구현인 Lite sample도 촬영 루프에서는 검사만 하고 결과 화면에서 이 둘을 처리한다.
     */
    private fun finalizeCapture() {
        _uiState.update { it.copy(step = SampleStep.RESULT, isFinalizingCapture = true) }
        viewModelScope.launch(Dispatchers.Default) {
            when (val result = owner.finalizeRetainedFrames(FaceCropSpec.SELFIE)) {
                is EngineResult.Success -> {
                    val bundle = result.value
                    synchronized(captureLock) {
                        capturedFrames.clear()
                        capturedFrames += bundle.frames.map { it.jpeg }
                        capturedFaceJpeg = bundle.compareFace?.jpeg
                    }
                    logInfo(
                        "촬영 확정 frames=${bundle.frames.size}" +
                            " liveness=${bundle.liveness?.check?.confidence ?: "-"}",
                    )
                    _uiState.update {
                        it.copy(
                            isFinalizingCapture = false,
                            capturedFrameCount = bundle.frames.size,
                            lastLiveness = bundle.liveness?.check ?: it.lastLiveness,
                            error = null,
                        )
                    }
                }
                is EngineResult.Failure -> {
                    logWarn("촬영 확정 실패 [${result.error.code}] ${result.error.message}", result.error.cause)
                    _uiState.update { it.copy(isFinalizingCapture = false, error = result.error) }
                }
            }
            if (_uiState.value.mode == SampleMode.SERVER) runServerVerification()
        }
    }

    /** 수집한 frame과 비교에 사용한 얼굴 이미지를 기기 앨범에 저장한다. */
    fun saveCapturedFrames() {
        if (_uiState.value.capturedSave.isSaving) return
        val (frames, faceJpeg) = synchronized(captureLock) { capturedFrames.toList() to capturedFaceJpeg }
        val snapshot = _uiState.value
        val images = buildCapturedImages(snapshot, frames, faceJpeg)
        if (images.isEmpty()) {
            _uiState.update { it.copy(capturedSave = CaptureSaveState(error = "저장할 촬영 frame이 없습니다.")) }
            return
        }

        _uiState.update { it.copy(capturedSave = CaptureSaveState(isSaving = true)) }
        viewModelScope.launch {
            val state = when (val result = gallery.save(images)) {
                is GallerySaveResult.Success ->
                    CaptureSaveState(savedCount = result.savedCount, location = result.location)
                is GallerySaveResult.Failure -> CaptureSaveState(error = result.message)
            }
            _uiState.update { it.copy(capturedSave = state) }
        }
    }

    fun capturedSaveDenied() = _uiState.update {
        it.copy(capturedSave = CaptureSaveState(error = "앨범 저장 권한이 거부되어 저장하지 못했습니다."))
    }

    /**
     * 앨범에 남길 이미지 목록. 기본 구성은 liveness 원본 4장 + compare 2장 = 6장이다.
     *
     * 파일 이름에 역할을 그대로 적어, 앨범만 보고도 어떤 이미지가 어디에 쓰였는지 구분할 수 있게 한다.
     * `image_b`는 [frames]의 마지막 장을 crop한 것이므로 `liveness{n}`의 마지막 번호와 짝을 이룬다.
     */
    private fun buildCapturedImages(
        state: DeviceSampleUiState,
        frames: List<ByteArray>,
        faceJpeg: ByteArray?,
    ): List<CapturedImage> {
        val prefix = "facesdk_${fileNameTimestamp.format(Date())}"
        val description = captureSummary(state)
        return buildList {
            frames.forEachIndexed { index, jpeg ->
                add(CapturedImage("${prefix}_liveness${index + 1}.jpg", jpeg, description))
            }
            faceJpeg?.let {
                add(CapturedImage("${prefix}_compare_image_b_liveness${frames.size}.jpg", it, description))
            }
            state.referenceFaceJpeg?.let {
                add(CapturedImage("${prefix}_compare_image_a_reference.jpg", it, description))
            }
        }
    }

    /** 앨범 항목 설명에 남길 판정 요약. 어떤 조건에서 찍힌 frame인지 나중에 구분할 수 있게 한다. */
    private fun captureSummary(state: DeviceSampleUiState): String = buildList {
        add("mode=${state.mode?.name ?: "-"}")
        add("result=${state.resultCode?.name ?: "-"}")
        state.report?.faceQuality?.let { add("faceQuality=%.4f".format(Locale.US, it.confidence)) }
        state.report?.antispoofingFaceQuality?.let {
            add("antispoofingQuality=%.4f".format(Locale.US, it.confidence))
        }
        state.report?.mask?.let { add("mask=%.4f".format(Locale.US, it.confidence)) }
        state.report?.liveness?.check?.let { add("liveness=%.4f".format(Locale.US, it.confidence)) }
        state.server.compare?.let { add("similarity=%.6f".format(Locale.US, it.similarityConfidence)) }
        state.server.liveness?.let { add("serverLiveness=%.6f".format(Locale.US, it.confidence)) }
    }.joinToString(" ")

    fun releaseFrameWithError(message: String) {
        inferenceBusy.set(false)
        trace.onFrameDropped(FrameDropReason.CONVERSION_FAILED, message)
        _uiState.update { it.copy(cameraError = message) }
    }

    fun cameraError(error: Throwable) {
        logWarn("camera 오류", error)
        _uiState.update { it.copy(cameraError = error.message ?: error.javaClass.simpleName) }
    }

    fun clearCameraError() {
        _uiState.update { it.copy(cameraError = null) }
    }

    // endregion

    // region Server Mode

    fun retryServerVerification() {
        if (_uiState.value.server.isRunning) return
        runServerVerification()
    }

    private fun runServerVerification() {
        val snapshot = _uiState.value
        val referenceJpeg = snapshot.referenceFaceJpeg
        val (frames, selfieJpeg) = synchronized(captureLock) { capturedFrames.toList() to capturedFaceJpeg }
        if (referenceJpeg == null || selfieJpeg == null || frames.isEmpty()) {
            _uiState.update {
                it.copy(
                    server = ServerVerification(
                        inputError = "서버로 보낼 기준 사진 또는 촬영 frame이 준비되지 않았습니다.",
                    ),
                )
            }
            return
        }

        _uiState.update { it.copy(server = ServerVerification(isRunning = true)) }
        viewModelScope.launch {
            val config = _uiState.value.serverConfig
            val results = listOf(
                async { serverRepository.compare(config, referenceJpeg, selfieJpeg) },
                async { serverRepository.livenessMultiFrame(config, frames) },
            ).awaitAll()

            @Suppress("UNCHECKED_CAST")
            val compare = results[0] as ServerResult<FaceCompareResult>

            @Suppress("UNCHECKED_CAST")
            val liveness = results[1] as ServerResult<LivenessMultiFrameResult>

            _uiState.update {
                it.copy(
                    server = ServerVerification(
                        isRunning = false,
                        compare = (compare as? ServerResult.Success)?.value,
                        compareError = (compare as? ServerResult.Failure)?.error,
                        liveness = (liveness as? ServerResult.Success)?.value,
                        livenessError = (liveness as? ServerResult.Failure)?.error,
                    ),
                )
            }
        }
    }

    // endregion

    private fun enterCapture() {
        clearCapture()
        trace.reset("enterCapture mode=${_uiState.value.mode?.name ?: "-"}")
        _uiState.update {
            it.copy(
                step = SampleStep.CAPTURE,
                report = null,
                resultCode = null,
                cameraError = null,
                lastLiveness = null,
                server = ServerVerification(),
                capturedFrameCount = 0,
                capturedSave = CaptureSaveState(),
            )
        }
        startCalibrationIfNeeded()
        // Guide: 새로운 입력 영상을 시작하기 전에 추적 상태와 liveness frame buffer를 초기화한다.
        viewModelScope.launch { owner.resetTrackState() }
    }

    private fun clearCapture() {
        finalizeStarted.set(false)
        synchronized(captureLock) {
            capturedFrames.clear()
            capturedFaceJpeg = null
        }
        viewModelScope.launch { owner.discardRetainedFrames() }
    }

    /**
     * 살아 있는 SDK에는 config만 다시 적용하고, 그럴 수 없을 때만 전체 초기화로 되돌아간다.
     *
     * 최초 init과 warm-up은 한 번이면 되고 그 뒤 Mode 전환이나 설정 변경은 기다릴 일이 아니다.
     * 되돌아가는 경우는 model set 교체처럼 SDK를 새로 올려야 하는 변경뿐이다.
     */
    private suspend fun applyConfig(config: SdkConfig, observer: EngineObserver): EngineResult<EngineInfo> {
        if (owner.state == EngineState.READY) {
            when (val reconfigured = owner.reconfigure(config)) {
                is EngineResult.Success -> return reconfigured
                is EngineResult.Failure -> {
                    logInfo("reconfigure 불가, 전체 초기화로 진행합니다: ${reconfigured.error.message}")
                    val closed = owner.deinitialize()
                    if (closed is EngineResult.Failure) return closed
                }
            }
        }
        return owner.initialize(config, observer)
    }

    private fun initialize(
        config: SdkConfig,
        nextStep: SampleStep,
        selectedMode: SampleMode? = null,
    ) {
        if (_uiState.value.isInitializing) return
        clearCapture()
        _uiState.update {
            it.copy(
                isInitializing = true,
                error = null,
                progress = emptyList(),
                report = null,
                resultCode = null,
                mode = selectedMode ?: it.mode,
                lastLiveness = null,
                server = ServerVerification(),
                capturedFrameCount = 0,
                capturedSave = CaptureSaveState(),
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val observer = EngineObserver { progress ->
                logInfo("init ${progress.state}/${progress.stage} ${progress.message}")
                _uiState.update { state ->
                    state.copy(engineState = progress.state, progress = (state.progress + progress).takeLast(12))
                }
            }
            when (val result = applyConfig(config, observer)) {
                is EngineResult.Success -> {
                    logInfo(
                        "init 완료 sdk=${result.value.sdkVersion}" +
                            " license=${result.value.licenseExpireDate ?: "-"}" +
                            " extensions=${result.value.enabledExtensions.joinToString("+")}" +
                            " detection=${config.detection}",
                    )
                    _uiState.update {
                        it.copy(
                            isInitializing = false,
                            engineState = EngineState.READY,
                            engineInfo = result.value,
                            activeConfig = config,
                            step = nextStep,
                            error = null,
                        )
                    }
                }
                is EngineResult.Failure -> {
                    logWarn("init 실패 [${result.error.code}] ${result.error.message}", result.error.cause)
                    _uiState.update {
                        it.copy(isInitializing = false, engineState = owner.state, error = result.error)
                    }
                }
            }
        }
    }

    private fun updateDraft(transform: (SdkConfig) -> SdkConfig) {
        if (_uiState.value.isInitializing) return
        _uiState.update { it.copy(configDraft = transform(it.configDraft).snapshot()) }
    }

    /**
     * 시작 시 한 번 거는 초기화 config. Client Mode와 같은 확장 구성을 쓴다.
     *
     * 예전에는 여기서 필수 확장만 켜서, Client Mode를 고를 때마다 deinit + init + warm-up을 다시 했다.
     * 기준 사진 단계는 확장을 더 켜도 비용이 거의 늘지 않는 반면 Client 진입은 통째로 공짜가 되므로,
     * 흔한 경로의 초기화 횟수가 2번에서 1번으로 준다.
     * Server Mode는 확장이 적어 추론이 빠른 쪽이 이득이라 진입할 때 한 번 다시 초기화한다.
     */
    private fun baseConfig(): SdkConfig = configFor(SampleMode.CLIENT)

    private fun configFor(mode: SampleMode): SdkConfig {
        val optional = if (mode == SampleMode.CLIENT) {
            _uiState.value.configDraft.enabledExtensions.intersect(OPTIONAL_CLIENT_EXTENSIONS)
        } else {
            emptySet()
        }
        return _uiState.value.configDraft.copy(
            enabledExtensions = SdkConfig.REQUIRED_EXTENSIONS + optional,
            warmupMode = WarmupMode.ENABLED_EXTENSIONS,
        ).snapshot()
    }

    companion object {
        val OPTIONAL_CLIENT_EXTENSIONS = setOf(SdkExtension.FEATURE, SdkExtension.ANTISPOOFING)

        /** 한 번의 촬영에서 모을 원본 frame 수의 범위. */
        const val MIN_CAPTURE_FRAMES = 1
        const val MAX_CAPTURE_FRAMES = 20
    }
}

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
    /** 한 번의 촬영에서 모을 원본 frame 수. 설정에서 1~20으로 바꾼다. */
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
     * 결과 화면으로 넘어가기 전에 모아야 하는 원본 frame 수. 두 mode가 같은 값을 쓴다.
     *
     * SDK의 liveness는 연속 [FaceSdkLimits.REQUIRED_BGR_LIVENESS_FRAMES]장을 요구하므로,
     * 이 값이 그보다 작으면 판정에 쓸 frame이 부족해 liveness 값이 나오지 않는다.
     */
    val requiredCaptureFrames: Int
        get() = capturedFrameTarget

    /**
     * 앨범에 저장될 이미지 수. [requiredCaptureFrames]가 기본값 4일 때 6장이다.
     *
     * | 구분 | 장수 | 출처 |
     * |---|---|---|
     * | liveness 원본 | [requiredCaptureFrames] | 조건을 만족한 촬영 frame 전체 |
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
