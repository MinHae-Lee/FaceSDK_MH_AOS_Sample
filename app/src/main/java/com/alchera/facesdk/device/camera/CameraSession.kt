package com.alchera.facesdk.device.camera

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.Size
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.alchera.facesdk.device.diagnostics.logInfo
import com.alchera.facesdk.device.diagnostics.logWarn
import java.io.Closeable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class CameraSession(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val onFrame: (ImageProxy) -> Unit,
    private val onError: (Throwable) -> Unit,
) : Closeable {
    private val appContext = context.applicationContext
    private val analyzerExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "facesdk-frame-source")
    }
    private val firstFrameLogged = AtomicBoolean(false)
    private val displayManager = ContextCompat.getSystemService(appContext, DisplayManager::class.java)
    private var provider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var boundPreviewView: PreviewView? = null

    /**
     * display 회전이 바뀌면 두 use case의 `targetRotation`을 함께 갱신한다.
     *
     * `FrameOrientation`은 `PreviewView`가 쓰는 기준각과 `ImageProxy.imageInfo.rotationDegrees`가
     * 같다는 전제 위에서 성립한다. 한쪽만 바뀌면 화면과 SDK 입력이 조용히 어긋나므로,
     * 이 둘을 항상 같은 값으로 유지하는 것이 이 listener의 유일한 목적이다.
     */
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit

        override fun onDisplayRemoved(displayId: Int) = Unit

        override fun onDisplayChanged(displayId: Int) {
            val view = boundPreviewView ?: return
            if (view.display?.displayId != displayId) return
            val rotation = view.display?.rotation ?: return
            if (preview?.targetRotation == rotation && analysis?.targetRotation == rotation) return
            preview?.targetRotation = rotation
            analysis?.targetRotation = rotation
            logInfo("display 회전 변경 targetRotation=$rotation")
        }
    }

    fun bind(previewView: PreviewView) {
        val providerFuture = ProcessCameraProvider.getInstance(appContext)
        providerFuture.addListener(
            {
                runCatching {
                    val cameraProvider = providerFuture.get()
                    val targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0
                    val previewUseCase = Preview.Builder()
                        .setResolutionSelector(RESOLUTION_SELECTOR)
                        .setTargetRotation(targetRotation)
                        .build()
                        .also { it.surfaceProvider = previewView.surfaceProvider }
                    val analysisUseCase = ImageAnalysis.Builder()
                        .setResolutionSelector(RESOLUTION_SELECTOR)
                        .setTargetRotation(targetRotation)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        .build()
                        .also { useCase ->
                            useCase.setAnalyzer(analyzerExecutor) { image ->
                                logFirstFrame(image)
                                onFrame(image)
                            }
                        }

                    cameraProvider.unbindAll()
                    val camera = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        previewUseCase,
                        analysisUseCase,
                    )
                    provider = cameraProvider
                    preview = previewUseCase
                    analysis = analysisUseCase
                    boundPreviewView = previewView
                    displayManager?.registerDisplayListener(displayListener, null)
                    logBinding(camera, analysisUseCase, previewView)
                }.onFailure { error ->
                    logWarn("camera bind 실패", error)
                    onError(error)
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    /**
     * bind 직후의 camera 구성. 화면 방향과 검출 결과가 어긋날 때 가장 먼저 확인해야 하는 값들이다.
     *
     * `sensorRotation`은 장비에 물리적으로 장착된 sensor의 각도, `analysisRotation`은 CameraX가
     * `ImageProxy.imageInfo.rotationDegrees`로 내려 줄 각도다. IoT 장비처럼 sensor 장착 방향과
     * 화면 기본 방향이 다르면 이 둘의 조합이 예상과 달라진다.
     */
    private fun logBinding(camera: Camera, analysis: ImageAnalysis, previewView: PreviewView) {
        val resolution = analysis.resolutionInfo
        logInfo(
            "camera bound lens=front" +
                " sensorRotation=${camera.cameraInfo.sensorRotationDegrees}" +
                " displayRotation=${previewView.display?.rotation ?: -1}" +
                " targetRotation=${analysis.targetRotation}" +
                " analysisResolution=${resolution?.resolution}" +
                " analysisCrop=${resolution?.cropRect}" +
                " analysisRotation=${resolution?.rotationDegrees}",
        )
    }

    /** analyzer가 실제로 동작하는지, 그리고 첫 frame의 형식이 NV21 변환 조건을 만족하는지 확인한다. */
    private fun logFirstFrame(image: ImageProxy) {
        if (!firstFrameLogged.compareAndSet(false, true)) return
        logInfo(
            "첫 analyzer frame ${image.width}x${image.height}" +
                " format=${image.format}" +
                " crop=${image.cropRect}" +
                " rotation=${image.imageInfo.rotationDegrees}" +
                " planes=${image.planes.size}",
        )
    }

    override fun close() {
        runCatching { displayManager?.unregisterDisplayListener(displayListener) }
        analysis?.clearAnalyzer()
        val useCases = listOfNotNull(preview, analysis).toTypedArray()
        if (useCases.isNotEmpty()) provider?.unbind(*useCases)
        boundPreviewView = null
        preview = null
        analysis = null
        provider = null
        analyzerExecutor.shutdown()
    }

    private companion object {
        /**
         * SDK에 넣을 frame의 목표 해상도.
         *
         * [ResolutionSelector]의 크기는 camera sensor 좌표(대부분의 장비에서 가로 방향) 기준이고,
         * `StreamConfigurationMap.getOutputSizes()`가 돌려주는 값과 같은 축이다.
         * 따라서 여기서는 1280x720으로 적고, 세로로 세운 장비에서는 `ImageProxy`가 1280x720 buffer와
         * `rotationDegrees=270`을 함께 내려 준다. 그 값이 `GetInputImageFromNV21Buffer`의 `direction`이 되어
         * SDK 안에서 720x1280 `InputImage`로 회전된다.
         */
        val TARGET_RESOLUTION = Size(1280, 720)

        /**
         * `ImageAnalysis`의 기본값은 640x480(4:3)이라 얼굴이 작게 잡히고 preview와 비율도 어긋난다.
         * preview와 분석 frame이 같은 화각을 쓰도록 두 use case에 같은 selector를 적용한다.
         *
         * 장비가 [TARGET_RESOLUTION]을 지원하지 않으면 16:9 중 가장 가까운 크기로 내려간다.
         * 실제로 선택된 값은 bind 직후 `analysisResolution` log로 확인할 수 있다.
         */
        val RESOLUTION_SELECTOR: ResolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(
                ResolutionStrategy(
                    TARGET_RESOLUTION,
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                ),
            )
            .build()
    }
}

