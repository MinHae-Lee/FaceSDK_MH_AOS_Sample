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
import com.alchera.facesdk.device.core.FaceFeature
import com.alchera.facesdk.device.core.FaceFrame
import com.alchera.facesdk.device.core.FaceValidationRules
import com.alchera.facesdk.device.core.PolicyConfig
import com.alchera.facesdk.device.core.SdkConfig
import com.alchera.facesdk.device.core.ValidationProfile
import com.alchera.facesdk.device.core.WarmupMode
import com.alchera.facesdk.device.engine.FaceEngineOwner
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class DeviceSampleViewModel(
    private val owner: FaceEngineOwner,
) : ViewModel() {
    private val _uiState = MutableStateFlow(DeviceSampleUiState())
    val uiState: StateFlow<DeviceSampleUiState> = _uiState.asStateFlow()
    private val inferenceBusy = AtomicBoolean(false)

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

    fun goToStart() = _uiState.update {
        it.copy(
            step = SampleStep.START,
            referenceUri = null,
            croppedReferenceJpeg = null,
            mode = null,
            report = null,
            referenceError = null,
        )
    }

    fun goToReference() = _uiState.update { it.copy(step = SampleStep.REFERENCE, report = null) }

    fun beginReferenceProcessing(uri: String) = _uiState.update {
        it.copy(
            referenceUri = uri,
            croppedReferenceJpeg = null,
            isReferenceProcessing = true,
            referenceError = null,
            error = null,
            report = null,
        )
    }

    fun processReferenceImage(uri: String, jpeg: ByteArray) {
        if (!_uiState.value.isReferenceProcessing) return
        viewModelScope.launch(Dispatchers.IO) {
            when (val result = owner.cropFace(jpeg, resizeWidth = 150, marginRatio = 0.25f)) {
                is EngineResult.Success -> _uiState.update {
                    it.copy(
                        referenceUri = uri,
                        croppedReferenceJpeg = result.value.jpeg.copyOf(),
                        isReferenceProcessing = false,
                        error = null,
                    )
                }
                is EngineResult.Failure -> _uiState.update {
                    it.copy(isReferenceProcessing = false, croppedReferenceJpeg = null, error = result.error)
                }
            }
        }
    }

    fun referenceImageError(error: Throwable) = _uiState.update {
        it.copy(
            isReferenceProcessing = false,
            croppedReferenceJpeg = null,
            referenceError = error.message ?: error.javaClass.simpleName,
        )
    }

    fun continueToMode() {
        if (_uiState.value.croppedReferenceJpeg != null) {
            _uiState.update { it.copy(step = SampleStep.MODE, report = null) }
        }
    }

    fun selectMode(mode: SampleMode) {
        val config = configFor(mode)
        if (_uiState.value.engineState == EngineState.READY && _uiState.value.activeConfig == config) {
            _uiState.update {
                it.copy(
                    mode = mode,
                    step = SampleStep.CAPTURE,
                    report = null,
                    cameraError = null,
                    captureReadyFrames = 0,
                )
            }
        } else {
            initialize(config, SampleStep.CAPTURE, mode)
        }
    }

    fun retryCapture() = _uiState.update {
        it.copy(step = SampleStep.CAPTURE, report = null, cameraError = null, captureReadyFrames = 0)
    }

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

    fun setFeature(feature: FaceFeature, enabled: Boolean) {
        if (feature !in OPTIONAL_CLIENT_FEATURES) return
        updateDraft { current ->
            val features = current.enabledFeatures.toMutableSet().apply {
                if (enabled) add(feature) else remove(feature)
            }
            current.copy(enabledFeatures = features)
        }
    }

    fun setValidationProfile(profile: ValidationProfile) = updateDraft {
        it.copy(policy = it.policy.copy(validationProfile = profile))
    }

    fun setCustomValidationRules(rules: FaceValidationRules) = updateDraft {
        it.copy(policy = it.policy.copy(validationProfile = ValidationProfile.CUSTOM, customValidationRules = rules))
    }

    fun setMaxFaceCount(value: Int) = updateDraft {
        it.copy(detection = it.detection.copy(maxFaceCount = value))
    }

    fun setMinFaceSize(value: Float) = updateDraft {
        it.copy(detection = it.detection.copy(minFaceSizePx = value))
    }

    fun setLivenessThreshold(value: Float) = updateDraft {
        it.copy(policy = it.policy.copy(livenessThreshold = value))
    }

    private fun initialize(
        config: SdkConfig,
        nextStep: SampleStep,
        selectedMode: SampleMode? = null,
    ) {
        if (_uiState.value.isInitializing) return
        _uiState.update {
            it.copy(
                isInitializing = true,
                error = null,
                progress = emptyList(),
                report = null,
                mode = selectedMode ?: it.mode,
                captureReadyFrames = 0,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (owner.state == EngineState.READY) {
                when (val closed = owner.close()) {
                    is EngineResult.Success -> Unit
                    is EngineResult.Failure -> {
                        _uiState.update {
                            it.copy(isInitializing = false, engineState = owner.state, error = closed.error)
                        }
                        return@launch
                    }
                }
            }
            val observer = EngineObserver { progress ->
                _uiState.update { state ->
                    state.copy(engineState = progress.state, progress = (state.progress + progress).takeLast(12))
                }
            }
            when (val result = owner.initialize(config, observer)) {
                is EngineResult.Success -> _uiState.update {
                    it.copy(
                        isInitializing = false,
                        engineState = EngineState.READY,
                        engineInfo = result.value,
                        activeConfig = config,
                        step = nextStep,
                        error = null,
                    )
                }
                is EngineResult.Failure -> _uiState.update {
                    it.copy(
                        isInitializing = false,
                        engineState = owner.state,
                        error = result.error,
                    )
                }
            }
        }
    }

    fun tryAcquireFrame(): Boolean =
        owner.state == EngineState.READY && inferenceBusy.compareAndSet(false, true)

    fun submitFrame(frame: FaceFrame) {
        viewModelScope.launch(Dispatchers.Default) {
            try {
                when (val result = owner.detectFace(frame)) {
                    is EngineResult.Success -> _uiState.update {
                        val readyFrames = if (isReportCaptureReady(result.value, it.activeConfig)) {
                            it.captureReadyFrames + 1
                        } else {
                            0
                        }
                        it.copy(
                            report = result.value,
                            analyzedFrames = it.analyzedFrames + 1,
                            captureReadyFrames = readyFrames,
                            step = if (it.step == SampleStep.CAPTURE && readyFrames >= AUTO_CAPTURE_STABLE_FRAMES) {
                                SampleStep.RESULT
                            } else {
                                it.step
                            },
                            error = null,
                        )
                    }
                    is EngineResult.Failure -> _uiState.update {
                        it.copy(error = result.error, inferenceFailures = it.inferenceFailures + 1)
                    }
                }
            } finally {
                inferenceBusy.set(false)
            }
        }
    }

    fun releaseFrameWithError(message: String) {
        inferenceBusy.set(false)
        _uiState.update { it.copy(cameraError = message) }
    }

    fun cameraError(error: Throwable) {
        _uiState.update { it.copy(cameraError = error.message ?: error.javaClass.simpleName) }
    }

    fun clearCameraError() {
        _uiState.update { it.copy(cameraError = null) }
    }

    private fun updateDraft(transform: (SdkConfig) -> SdkConfig) {
        if (_uiState.value.isInitializing) return
        _uiState.update { it.copy(configDraft = transform(it.configDraft).snapshot()) }
    }

    private fun baseConfig(): SdkConfig = _uiState.value.configDraft.copy(
        enabledFeatures = SdkConfig.REQUIRED_FEATURES,
        warmupMode = WarmupMode.ENABLED_FEATURES,
    ).snapshot()

    private fun configFor(mode: SampleMode): SdkConfig {
        val optional = if (mode == SampleMode.CLIENT) {
            _uiState.value.configDraft.enabledFeatures.intersect(OPTIONAL_CLIENT_FEATURES)
        } else {
            emptySet()
        }
        return _uiState.value.configDraft.copy(
            enabledFeatures = SdkConfig.REQUIRED_FEATURES + optional,
            warmupMode = WarmupMode.ENABLED_FEATURES,
        ).snapshot()
    }

    private companion object {
        val OPTIONAL_CLIENT_FEATURES = setOf(FaceFeature.FEATURE, FaceFeature.LIVENESS)
        const val AUTO_CAPTURE_STABLE_FRAMES = 3
    }
}

data class DeviceSampleUiState(
    val step: SampleStep = SampleStep.START,
    val referenceUri: String? = null,
    val croppedReferenceJpeg: ByteArray? = null,
    val isReferenceProcessing: Boolean = false,
    val referenceError: String? = null,
    val mode: SampleMode? = null,
    val engineState: EngineState = EngineState.NEW,
    val isInitializing: Boolean = false,
    val configDraft: SdkConfig = SdkConfig(
        enabledFeatures = setOf(
            FaceFeature.DETECTION,
            FaceFeature.ATTRIBUTE,
            FaceFeature.FEATURE,
            FaceFeature.LIVENESS,
        ),
        detection = DetectionConfig(maxFaceCount = 1, minFaceSizePx = 24f),
        policy = PolicyConfig(),
        warmupMode = WarmupMode.ENABLED_FEATURES,
    ),
    val activeConfig: SdkConfig? = null,
    val engineInfo: EngineInfo? = null,
    val progress: List<EngineProgress> = emptyList(),
    val report: DetectionReport? = null,
    val error: EngineError? = null,
    val cameraError: String? = null,
    val analyzedFrames: Long = 0,
    val inferenceFailures: Long = 0,
    val captureReadyFrames: Int = 0,
) {
    val isCaptureReady: Boolean
        get() = report?.let { isReportCaptureReady(it, activeConfig) } == true
}

private fun isReportCaptureReady(report: DetectionReport, activeConfig: SdkConfig?): Boolean {
    if (report.faces.isEmpty() || report.validation?.passed == false) return false
    val livenessEnabled = FaceFeature.LIVENESS in activeConfig?.enabledFeatures.orEmpty()
    return !livenessEnabled || report.passesLiveness == true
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
