package com.alchera.facesdk.device.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageProxy
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.alchera.facesdk.device.BuildConfig
import com.alchera.facesdk.device.camera.Nv21FrameConverter
import com.alchera.facesdk.device.core.FaceResultCode
import com.alchera.facesdk.device.core.FaceResultEvaluator
import com.alchera.facesdk.device.core.FaceValidationInfo
import com.alchera.facesdk.device.engine.OrientationCalibrator
import java.util.Locale

@Composable
internal fun CaptureScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        if (!granted) viewModel.cameraError(SecurityException("카메라 권한이 거부되었습니다."))
    }
    // NV21 목적지 buffer를 들고 있으므로 촬영 화면이 살아 있는 동안 하나만 유지한다.
    val converter = remember { Nv21FrameConverter() }

    Column(modifier = Modifier.fillMaxSize()) {
        StepIndicator(3)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
                .background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            if (hasPermission) {
                CameraPreview(
                    onFrame = { handleFrame(it, viewModel, converter) },
                    onError = viewModel::cameraError,
                    modifier = Modifier.fillMaxSize(),
                    rotationDegrees = state.orientation.viewRotationDegrees,
                )
                FaceGuideOverlay(state)
                GuideBanner(
                    state = state,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 84.dp, top = 12.dp),
                )
                RotationButton(
                    rotationDegrees = state.orientation.userRotationDegrees,
                    onRotate = viewModel::rotatePreview,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                )
            } else {
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("카메라 권한 허용")
                }
            }
        }
        CaptureMetricsPanel(state)
    }
}

/**
 * preview 위쪽에 겹쳐 놓는 안내 문구.
 *
 * `FaceResultCode`(= `ALCFaceResult`)와 그에 대응하는 안내 문구를 얼굴 가이드 원 바로 위에 두어,
 * 촬영 중 시선을 화면 아래로 옮기지 않고도 어떤 판정에서 막혔는지 바로 볼 수 있게 한다.
 * 수치 값은 아래 [CaptureMetricsPanel]이 담당한다.
 */
@Composable
private fun GuideBanner(state: DeviceSampleUiState, modifier: Modifier = Modifier) {
    val banner = bannerContent(state)
    val container = if (banner.isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val onContainer = if (banner.isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = container.copy(alpha = 0.94f),
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                banner.message,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = onContainer,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                banner.code,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = onContainer.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

private data class BannerContent(val message: String, val code: String, val isError: Boolean)

/**
 * 배너에 무엇을 띄울지 정한다.
 *
 * 자동 보정 중에는 판정 결과가 아직 의미 없으므로 보정 진행 상황이 우선한다.
 * camera 자체가 실패했으면 그 어떤 판정보다 먼저 알려야 한다.
 */
private fun bannerContent(state: DeviceSampleUiState): BannerContent {
    state.cameraError?.let { return BannerContent(it, "CameraX", isError = true) }
    when (state.calibration.status) {
        OrientationCalibration.Status.RUNNING -> return BannerContent(
            "화면 방향을 맞추는 중입니다. 얼굴을 원 안에 보여주세요.",
            "CALIBRATING ${state.calibration.analyzedFrames}/${OrientationCalibrator.MAX_FRAMES}",
            isError = false,
        )

        OrientationCalibration.Status.FAILED -> return BannerContent(
            "화면 방향을 자동으로 찾지 못했습니다. 오른쪽 위 ↻ 버튼으로 맞춰주세요.",
            "CALIBRATION_FAILED",
            isError = true,
        )

        else -> Unit
    }
    val code = state.resultCode
    return BannerContent(
        message = guideMessage(state),
        code = code?.name ?: FaceResultCode.ERR_NO_FACE.name,
        isError = code != FaceResultCode.OK,
    )
}

/**
 * 촬영 화면 하단의 수치 표시.
 *
 * threshold 판정에 쓰인 값(confidence / threshold)과 validation 계산에 쓰인 값(pose, 크기 비율)을
 * 그대로 보여준다. 설정에서 threshold를 조정할 때 어떤 값이 얼마만큼 모자란지 보려면
 * 판정 결과(`PASS`/`FAIL`)만으로는 부족하기 때문이다.
 */
@Composable
private fun CaptureMetricsPanel(state: DeviceSampleUiState) {
    val report = state.report
    val face = report?.faces?.firstOrNull()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(modeLabel(state.mode), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text(
                if (state.capturedFrameCount > 0) {
                    "수집 ${state.capturedFrameCount}/${state.capturedFrameTarget}"
                } else {
                    "자동 촬영 대기"
                },
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        if (state.capturedFrameCount > 0) {
            LinearProgressIndicator(
                progress = {
                    state.capturedFrameCount.toFloat() / state.capturedFrameTarget.coerceAtLeast(1)
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        // 표시 항목이 활성 extension 수에 따라 늘어나므로, 상한을 두어 preview 영역을 잠식하지 않게 한다.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 150.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (face == null) {
                CompactMetricRow("Face", "검출 없음")
            } else {
                CompactMetricRow(
                    "Pose",
                    "yaw %.1f · pitch %.1f · roll %.1f".format(
                        Locale.US,
                        face.pose.yawDegree,
                        face.pose.pitchDegree,
                        face.pose.rollDegree,
                    ),
                )
                CompactMetricRow(
                    "Box",
                    "%.0f,%.0f %.0fx%.0f".format(Locale.US, face.box.x, face.box.y, face.box.width, face.box.height),
                )
                report.validation?.measurement?.let { measured ->
                    CompactMetricRow(
                        "Size rate",
                        "W %.3f · H %.3f".format(Locale.US, measured.faceWidthRate, measured.faceHeightRate),
                    )
                    CompactMetricRow(
                        "Center offset",
                        "X %.0f/%s · Y %.0f/%s".format(
                            Locale.US,
                            measured.centerOffsetXPx,
                            measured.allowedOffsetXPx.toleranceText(),
                            measured.centerOffsetYPx,
                            measured.allowedOffsetYPx.toleranceText(),
                        ),
                    )
                }
            }
            report?.faceQuality?.let { CompactMetricRow("Face quality", thresholdText(it, "%.2f")) }
            report?.antispoofingFaceQuality?.let { CompactMetricRow("FAS quality", thresholdText(it)) }
            // landmark와 mask는 정상 범위를 벗어나는 일이 드물어, 늘 띄우면 화면만 차지한다.
            report?.landmark?.takeIf { !it.isValid }?.let { CompactMetricRow("Landmark", thresholdText(it)) }
            report?.mask?.takeIf { it.isMasked }?.let { CompactMetricRow("Mask", maskText(it)) }
            // liveness는 통과한 frame에서만 계산하므로 현재 frame에 값이 없으면 마지막 값을 보여준다.
            state.lastLiveness?.let {
                CompactMetricRow(
                    if (report?.liveness?.check != null) "Liveness" else "Liveness (직전)",
                    thresholdText(it),
                )
            }
            report?.validation?.info?.let { info ->
                CompactMetricRow("Validation", failedValidationChecks(info).joinToString(", ").ifEmpty { "PASS" })
            }
            if (BuildConfig.DEBUG) {
                CompactMetricRow("Orientation", state.orientation.describe())
                CompactMetricRow(
                    "Pipeline",
                    "${state.engineState} analyzed=${state.analyzedFrames}" +
                        " fail=${state.inferenceFailures} infer=${report?.inferenceMs ?: 0}ms",
                )
                report?.stages?.let { stages ->
                    CompactMetricRow("Inference 단계", stages.describe())
                    stages.slowest?.let { CompactMetricRow("가장 느린 단계", "${it.first} ${it.second}ms") }
                }
            }
        }
    }
}

/** 허용 오차가 null이면 해당 축의 중앙 정렬 검사를 하지 않는다는 뜻이다. */
private fun Float?.toleranceText(): String = this?.let { "%.0f".format(Locale.US, it) } ?: "off"

@Composable
private fun CompactMetricRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
        )
    }
}

/** 실패한 검사만 나열한다. 모두 통과하면 빈 목록이다. */
private fun failedValidationChecks(info: FaceValidationInfo): List<String> = buildList {
    if (!info.isValidYaw) add("yaw")
    if (!info.isValidPitchOver) add("pitchOver")
    if (!info.isValidPitchUnder) add("pitchUnder")
    if (!info.isValidRoll) add("roll")
    if (!info.isValidSizeMin) add("sizeMin")
    if (!info.isValidSizeMax) add("sizeMax")
    if (!info.isValidPosition) add("position")
}

/**
 * 원형 촬영 가이드. preview 영역 전체를 덮고 가운데만 뚫으므로 화면 비율과 무관하게 여백이 생기지 않는다.
 *
 * 원의 크기는 화면의 짧은 변을 기준으로 계산한다. 실제 통과 여부는 이 원이 아니라
 * ImageAnalysis frame 좌표로 판정하므로, 원은 사용자를 중앙으로 유도하는 시각적 가이드다.
 */
@Composable
private fun FaceGuideOverlay(state: DeviceSampleUiState) {
    val guideColor = if (state.isCaptureReady) Color(0xFF7EA6FF) else Color(0xFFB8CDFF)
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val radius = size.minDimension * 0.34f
        drawRect(Color.White)
        drawCircle(
            color = Color.Transparent,
            radius = radius,
            center = center,
            blendMode = BlendMode.Clear,
        )
        drawCircle(
            color = guideColor,
            radius = radius,
            center = center,
            style = Stroke(width = 6.dp.toPx()),
        )
    }
}

/**
 * preview 방향 보정 버튼.
 *
 * IoT 장비는 camera sensor 장착 각도와 화면 방향이 어긋나는 경우가 있어 CameraX가 계산한
 * `rotationDegrees`만으로는 영상이 눕거나 뒤집혀 보일 수 있다. 누를 때마다 화면과 SDK 입력을
 * 함께 시계 방향으로 90도 돌린다.
 */
@Composable
private fun RotationButton(
    rotationDegrees: Int,
    onRotate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clickable(onClickLabel = "화면 방향 90도 회전", onClick = onRotate),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        contentColor = MaterialTheme.colorScheme.primary,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("↻", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(6.dp))
            Text(
                "$rotationDegrees°",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

private fun handleFrame(
    image: ImageProxy,
    viewModel: DeviceSampleViewModel,
    converter: Nv21FrameConverter,
) {
    if (!viewModel.tryAcquireFrame()) {
        image.close()
        return
    }
    try {
        // 기준각은 frame마다 CameraX가 알려주는 값을 쓰고, 보정각은 화면과 공유하는 하나의 모델에서 가져온다.
        val orientation = viewModel.uiState.value.orientation.withBase(image.imageInfo.rotationDegrees)
        viewModel.submitFrame(converter.convert(image, orientation), orientation)
    } catch (error: Throwable) {
        viewModel.releaseFrameWithError(error.message ?: error.javaClass.simpleName)
    } finally {
        image.close()
    }
}

/** Lite sample `VerifyFaceFragment.faceDetectionResultToString`과 동일한 문구를 사용한다. */
private fun guideMessage(state: DeviceSampleUiState): String {
    val code = state.resultCode ?: return FaceResultEvaluator.DEFAULT_GUIDE_MESSAGE
    return FaceResultEvaluator.guideMessage(code)
}
