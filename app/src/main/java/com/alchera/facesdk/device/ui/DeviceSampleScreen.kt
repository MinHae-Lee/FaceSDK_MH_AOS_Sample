package com.alchera.facesdk.device.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageProxy
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alchera.facesdk.device.BuildConfig
import com.alchera.facesdk.device.R
import com.alchera.facesdk.device.camera.Nv21FrameConverter
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineInfo
import com.alchera.facesdk.device.core.EngineProgress
import com.alchera.facesdk.device.core.EngineState
import com.alchera.facesdk.device.core.FaceResultCode
import com.alchera.facesdk.device.core.FaceResultEvaluator
import com.alchera.facesdk.device.core.FaceSdkLimits
import com.alchera.facesdk.device.core.FaceValidationInfo
import com.alchera.facesdk.device.core.FaceValidationRules
import com.alchera.facesdk.device.core.MaskCheck
import com.alchera.facesdk.device.core.SdkConfig
import com.alchera.facesdk.device.core.SdkExtension
import com.alchera.facesdk.device.core.ThresholdCheck
import com.alchera.facesdk.device.core.ValidationProfile
import com.alchera.facesdk.device.core.effectiveValidationRules
import com.alchera.facesdk.device.engine.OrientationCalibrator
import com.alchera.facesdk.device.server.FaceServerContract
import com.alchera.facesdk.device.server.ServerError
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceSampleScreen(viewModel: DeviceSampleViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BackHandler(enabled = state.step != SampleStep.START, onBack = viewModel::navigateBack)

    Scaffold(
        topBar = {
            if (state.step != SampleStep.START) {
                TopAppBar(
                    title = { Text(screenTitle(state.step), fontWeight = FontWeight.SemiBold) },
                    navigationIcon = {
                        IconButton(onClick = viewModel::navigateBack) {
                            Text("←", style = MaterialTheme.typography.headlineSmall)
                        }
                    },
                    actions = {
                        if (state.step != SampleStep.SETTINGS && state.step != SampleStep.CAPTURE) {
                            IconButton(onClick = viewModel::openSettings) {
                                Text("설정")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (state.step) {
                SampleStep.START -> StartScreen(state, viewModel)
                SampleStep.REFERENCE -> ReferenceScreen(state, viewModel)
                SampleStep.MODE -> ModeScreen(state, viewModel)
                SampleStep.CAPTURE -> CaptureScreen(state, viewModel)
                SampleStep.RESULT -> ResultScreen(state, viewModel)
                SampleStep.SETTINGS -> SettingsScreen(state, viewModel)
            }
        }
    }
}

@Composable
private fun StartScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            IconButton(onClick = viewModel::openSettings) {
                Text("설정")
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(R.drawable.alchera_logo),
                contentDescription = "ALCHERA",
                modifier = Modifier
                    .width(260.dp)
                    .height(108.dp),
                contentScale = ContentScale.Crop,
            )
            Spacer(Modifier.height(24.dp))
            Text("FaceSDK Android Test", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(
                "기준 사진을 선택하고 촬영하여\n안면 검출과 Liveness 결과를 확인합니다.",
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            AssistChip(
                onClick = {},
                label = { Text("SDK ${state.engineInfo?.sdkVersion ?: "1.17.7"} · ${state.engineState.name}") },
            )
        }

        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            state.error?.let {
                CompactError(it)
                Spacer(Modifier.height(12.dp))
            }
            Button(
                onClick = viewModel::startJourney,
                enabled = !state.isInitializing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                if (state.isInitializing) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("SDK 준비 중…")
                } else {
                    Text("시작하기")
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "AAR-free · ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ReferenceScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { selected ->
            viewModel.beginReferenceProcessing(selected.toString())
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        loadNormalizedReferenceJpeg(context.contentResolver, selected)
                    }
                }.onSuccess { jpeg ->
                    viewModel.processReferenceImage(selected.toString(), jpeg)
                }.onFailure(viewModel::referenceImageError)
            }
        }
    }
    StepPage(
        step = 1,
        title = "기준 사진을 선택하세요",
        description = "DetectFaceInSingleImage로 얼굴을 찾아 width 150 · margin 0.25로 crop합니다.",
    ) {
        state.referenceFaceJpeg?.let { CroppedReferencePreview(it) }
        if (state.isReferenceProcessing) {
            CircularProgressIndicator()
            Text("DetectFaceInSingleImage 실행 중…", color = MaterialTheme.colorScheme.primary)
        }
        state.referenceError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        state.error?.let { CompactError(it) }
        Button(
            onClick = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            enabled = !state.isReferenceProcessing,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
        ) {
            Text(if (state.referenceFaceJpeg == null) "앨범에서 사진 선택" else "다른 사진 선택")
        }
        if (state.referenceFaceJpeg != null) {
            OutlinedButton(onClick = viewModel::continueToMode, modifier = Modifier.fillMaxWidth()) {
                Text("이 얼굴로 계속")
            }
        }
    }
}

@Composable
private fun ModeScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
    StepPage(step = 2, title = "실행 모드를 선택하세요", description = "처리 위치에 따라 integration 경계를 확인할 수 있습니다.") {
        state.referenceFaceJpeg?.let { CroppedReferencePreview(it, compact = true) }
        if (state.isInitializing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                "${modeLabel(state.mode)}에 필요한 SDK extension과 model을 준비하고 있습니다.",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        ModeCard(
            badge = "C",
            title = "Client Mode",
            description = "AttributeExtension에 FeatureExtension·AntispoofingExtension을 추가로 Enable해 단말에서 판정합니다.",
            enabled = !state.isInitializing,
            onClick = { viewModel.selectMode(SampleMode.CLIENT) },
        )
        val serverError = state.serverConfig.validate()
        ModeCard(
            badge = "S",
            title = "Server Mode",
            description = serverError?.let { "설정에서 Server URL을 먼저 입력하세요. ($it)" }
                ?: "AttributeExtension만 Enable하고 compare·liveness 판정은 Face Server에 요청합니다.",
            enabled = !state.isInitializing && serverError == null,
            onClick = { viewModel.selectMode(SampleMode.SERVER) },
        )
    }
}

@Composable
private fun CaptureScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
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
                    "수집 ${state.capturedFrameCount}/${state.requiredCaptureFrames}"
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
                    state.capturedFrameCount.toFloat() / state.requiredCaptureFrames.coerceAtLeast(1)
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

@Composable
private fun ResultScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
    val report = state.report
    val passed = if (state.mode == SampleMode.SERVER) {
        state.server.isAuthenticated
    } else {
        state.isClientAuthenticated
    }
    StepPage(step = 4, title = "촬영 결과", description = "SDK가 반환한 최신 frame 분석 결과입니다.") {
        if (state.isFinalizingCapture) {
            SectionCard("촬영 확정", "수집한 frame으로 liveness 판정과 인코딩을 진행합니다") {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    "이 두 작업은 촬영 중에 하지 않습니다. frame마다 얹으면 수집 구간이 그만큼 길어집니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(if (passed) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (passed) "✓" else "!",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = if (passed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
            )
        }
        Text(
            if (passed) "인증에 성공했습니다" else "분석 결과를 확인하세요",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        SectionCard("On-device 검출", modeLabel(state.mode)) {
            MetricRow("Result code", state.resultCode?.name ?: FaceResultCode.ERR_NO_FACE.name)
            MetricRow("Faces", report?.faces?.size?.toString() ?: "0")
            MetricRow("Inference", report?.let { "${it.inferenceMs} ms" } ?: "-")
            report?.validation?.let { MetricRow("Validation", "${it.profile.name} · ${passLabel(it.passed)}") }
            report?.faceQuality?.let { MetricRow("Face quality", thresholdText(it, "%.2f")) }
            report?.antispoofingFaceQuality?.let { MetricRow("Antispoofing quality", thresholdText(it)) }
            report?.landmark?.let { MetricRow("Landmark", thresholdText(it)) }
            report?.mask?.let { MetricRow("Mask", maskText(it)) }
            // liveness는 촬영 루프가 아니라 수집이 끝난 뒤 한 번 판정하므로 report에 남지 않는다.
            MetricRow(
                "Liveness",
                when {
                    state.isFinalizingCapture -> "판정 중…"
                    state.lastLiveness != null -> thresholdText(state.lastLiveness)
                    else -> "N/A · 수집 frame ${state.capturedFrameCount}장, " +
                        "판정에는 ${FaceSdkLimits.REQUIRED_BGR_LIVENESS_FRAMES}장이 필요합니다"
                },
            )
        }
        if (state.mode == SampleMode.SERVER) ServerResultSection(state, viewModel)
        SaveCapturedFramesSection(state, viewModel)
        Button(onClick = viewModel::retryCapture, modifier = Modifier.fillMaxWidth()) {
            Text("다시 촬영")
        }
        OutlinedButton(onClick = viewModel::goToStart, modifier = Modifier.fillMaxWidth()) {
            Text("처음으로")
        }
    }
}

@Composable
private fun ServerResultSection(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
    val server = state.server
    SectionCard("Face Server", state.serverConfig.resolvedBaseUrl) {
        when {
            server.isRunning -> {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("compare / liveness 응답을 기다리는 중…", style = MaterialTheme.typography.bodySmall)
            }
            server.inputError != null -> Text(server.inputError, color = MaterialTheme.colorScheme.error)
            !server.hasResponse -> Text("아직 서버에 요청하지 않았습니다.", style = MaterialTheme.typography.bodySmall)
        }

        server.compare?.let { compare ->
            MetricRow("match_result", "${compare.matchResult.name}(${compare.matchResult.code})")
            MetricRow(
                "similarity",
                "%.6f / %.6f".format(Locale.US, compare.similarityConfidence, compare.threshold),
            )
        }
        server.compareError?.let { ServerErrorRow("compare", it) }

        server.liveness?.let { liveness ->
            MetricRow("is_live", if (liveness.isLive) "TRUE" else "FALSE")
            MetricRow(
                "confidence",
                "%.6f / %.6f".format(Locale.US, liveness.confidence, liveness.threshold),
            )
            MetricRow("frames", liveness.frameCount.toString())
        }
        server.livenessError?.let { ServerErrorRow("liveness", it) }

        if (!server.isRunning && (server.hasResponse || server.inputError != null)) {
            OutlinedButton(onClick = viewModel::retryServerVerification, modifier = Modifier.fillMaxWidth()) {
                Text("서버 재요청")
            }
        }
    }
}

/** 촬영 callback으로 모은 frame과 비교 이미지를 기기 앨범에 저장한다. */
@Composable
private fun SaveCapturedFramesSection(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
    val save = state.capturedSave
    val permission = viewModel.galleryPermission
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.saveCapturedFrames() else viewModel.capturedSaveDenied()
    }
    val imageCount = state.capturedImageCount

    SectionCard("촬영 frame 저장", "수집한 frame과 비교 이미지를 기기 앨범에 남깁니다") {
        MetricRow(
            "Liveness 원본",
            "${state.capturedFrameCount}/${state.requiredCaptureFrames}장",
        )
        MetricRow(
            "Compare image_b",
            if (state.capturedFrameCount > 0) {
                "1장 (원본 ${state.capturedFrameCount}번째의 croppedFace)"
            } else {
                "없음"
            },
        )
        MetricRow(
            "Compare image_a",
            if (state.referenceFaceJpeg != null) "1장 (앨범 기준 사진의 croppedFace)" else "없음",
        )
        MetricRow("합계", "${imageCount}장")
        OutlinedButton(
            onClick = {
                if (permission != null && !viewModel.hasGalleryPermission()) {
                    permissionLauncher.launch(permission)
                } else {
                    viewModel.saveCapturedFrames()
                }
            },
            enabled = !save.isSaving && state.capturedFrameCount > 0,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (save.isSaving) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("앨범에 저장 중…")
            } else {
                Text("앨범에 저장 (${imageCount}장)")
            }
        }
        save.savedCount?.let {
            Text(
                "앨범 ${save.location}에 ${it}장을 저장했습니다.",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        save.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "liveness{n}은 전송한 원본 전체 화면, compare_image_b는 마지막 원본의 얼굴 crop, " +
                "compare_image_a는 앨범 기준 사진의 얼굴 crop입니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ServerErrorRow(api: String, error: ServerError) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "$api 실패 · ${error.kind.name}${error.returnCode?.let { " ($it)" }.orEmpty()}",
            color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(error.message, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SettingsScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
    val editable = !state.isInitializing
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SectionCard("기본 SDK 구성", "앱이 자동으로 초기화하고 warm-up합니다") {
                Text(
                    "전체 bin 폴더를 SDK model path로 전달하며 Detect와 Attribute는 항상 활성화됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SdkConfig.REQUIRED_EXTENSIONS.forEach { extension ->
                        AssistChip(onClick = {}, label = { Text("${extension.name} · 항상 Enable") })
                    }
                }
                MetricRow("Initialize", "자동")
                MetricRow("Warm-up", "활성 기능 자동")
            }
        }
        item {
            SectionCard("Validation preset", "ALCFaceValidationConfig와 동일한 preset입니다") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        ValidationProfile.DISABLED,
                        ValidationProfile.GENERAL,
                        ValidationProfile.FINANCE,
                        ValidationProfile.ENTRANCE,
                    ).forEach { profile ->
                        FilterChip(
                            selected = state.configDraft.policy.validationProfile == profile,
                            onClick = { viewModel.setValidationProfile(profile) },
                            enabled = editable,
                            label = { Text(profile.name) },
                        )
                    }
                }
                if (state.configDraft.policy.validationProfile == ValidationProfile.CUSTOM) {
                    FilterChip(
                        selected = true,
                        onClick = {},
                        label = { Text("CUSTOM · 값 직접 입력") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CustomValidationFields(
                        rules = state.configDraft.policy.customValidationRules,
                        enabled = editable,
                        onRulesChange = viewModel::setCustomValidationRules,
                    )
                    Text(
                        "모든 값은 0이면 해당 검사를 하지 않습니다. `ALCFaceSDK.checkValidYaw` 등과 같은 규칙입니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    ValidationProfileDetails(
                        state.configDraft.policy.validationProfile,
                        state.configDraft.policy.effectiveValidationRules(),
                    )
                    OutlinedButton(
                        onClick = viewModel::editValidationRulesFromCurrentProfile,
                        enabled = editable,
                    ) {
                        Text("이 값으로 CUSTOM 편집")
                    }
                }
            }
        }
        item {
            SectionCard("판정 threshold", "confidence를 통과/실패로 나누는 기준값") {
                ConfigSlider(
                    "faceQualityThreshold",
                    "%.2f".format(Locale.US, state.configDraft.policy.faceQualityThreshold),
                    state.configDraft.policy.faceQualityThreshold,
                    0f..100f,
                    99,
                    editable && SdkExtension.FEATURE in state.configDraft.enabledExtensions,
                    viewModel::setFaceQualityThreshold,
                )
                ConfigSlider(
                    "antispoofingFaceQualityThreshold",
                    "%.4f".format(Locale.US, state.configDraft.policy.antispoofingFaceQualityThreshold),
                    state.configDraft.policy.antispoofingFaceQualityThreshold,
                    0f..1f,
                    99,
                    editable && SdkExtension.ANTISPOOFING in state.configDraft.enabledExtensions,
                    viewModel::setAntispoofingFaceQualityThreshold,
                )
                ConfigSlider(
                    "livenessThreshold (Client 전용)",
                    "%.4f".format(Locale.US, state.configDraft.policy.livenessThreshold),
                    state.configDraft.policy.livenessThreshold,
                    0f..1f,
                    99,
                    editable && SdkExtension.ANTISPOOFING in state.configDraft.enabledExtensions,
                    viewModel::setLivenessThreshold,
                )
                Text(
                    "Server Mode는 다른 모델로 판정하므로 이 값을 쓰지 않고, " +
                        "서버 응답의 threshold와 is_live를 그대로 따릅니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ConfigSlider(
                    "faceMaskThreshold",
                    "%.4f".format(Locale.US, state.configDraft.policy.faceMaskThreshold),
                    state.configDraft.policy.faceMaskThreshold,
                    0f..1f,
                    99,
                    editable,
                    viewModel::setFaceMaskThreshold,
                )
                ConfigSlider(
                    "landmarkThreshold",
                    "%.4f".format(Locale.US, state.configDraft.policy.landmarkThreshold),
                    state.configDraft.policy.landmarkThreshold,
                    0f..1f,
                    99,
                    editable,
                    viewModel::setLandmarkThreshold,
                )
                Text(
                    "threshold는 모델 버전에 종속적입니다. 촬영 화면 하단에 실측값과 이 기준값이 함께 표시되므로, " +
                        "특정 항목만 계속 FAIL이면 그 값을 보고 조정하세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = viewModel::resetPolicyToDefault, enabled = editable) {
                    Text("SDK 기본값으로 되돌리기")
                }
            }
        }
        item {
            SectionCard("Client Mode extension", "Client Mode 진입 시 Enable할 확장") {
                listOf(
                    SdkExtension.FEATURE to "FeatureExtension · EstimateFaceQuality",
                    SdkExtension.ANTISPOOFING to "AntispoofingExtension · CheckLivenessFromBGRImage",
                ).forEach { (extension, label) ->
                    FilterChip(
                        selected = extension in state.configDraft.enabledExtensions,
                        onClick = {
                            viewModel.setExtension(extension, extension !in state.configDraft.enabledExtensions)
                        },
                        enabled = editable,
                        label = { Text(label) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    "선택한 extension의 model이 없거나 license가 지원하지 않으면 Enable 단계에서 원인과 native error를 표시합니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            SectionCard("화면 방향", "촬영 화면과 SDK 입력에 함께 적용되는 회전 보정") {
                MetricRow("현재 보정각", "${state.orientation.userRotationDegrees}°")
                MetricRow(
                    "보정 상태",
                    when (state.calibration.status) {
                        OrientationCalibration.Status.RUNNING -> "자동 보정 중"
                        OrientationCalibration.Status.DONE -> "적용됨"
                        OrientationCalibration.Status.FAILED -> "자동 보정 실패"
                        OrientationCalibration.Status.IDLE -> "촬영 화면 진입 시 결정"
                    },
                )
                Text(
                    "보정각은 기기에 저장되어 재시작해도 유지됩니다. 초기화하면 다음 촬영에서 " +
                        "얼굴이 가장 잘 검출되는 방향을 SDK가 다시 찾습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = viewModel::recalibrateOrientation, enabled = editable) {
                    Text("보정 초기화 후 자동 보정")
                }
            }
        }
        item {
            SectionCard("고급 Detection", "다음 Mode 선택 시 자동 적용") {
                ConfigSlider(
                    "SetMaxDetectableCount",
                    state.configDraft.detection.maxDetectableCount.toString(),
                    state.configDraft.detection.maxDetectableCount.toFloat(),
                    1f..5f,
                    3,
                    editable,
                ) { viewModel.setMaxDetectableCount(it.roundToInt()) }
                ConfigSlider(
                    "SetDetectableSize (min)",
                    "${state.configDraft.detection.minDetectableSize.roundToInt()} px",
                    state.configDraft.detection.minDetectableSize,
                    12f..160f,
                    36,
                    editable,
                    viewModel::setMinDetectableSize,
                )
                Text(
                    "별도 Initialize 버튼은 없습니다. 변경값은 Mode 선택 시 안전하게 reinitialize 후 적용됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            SectionCard("촬영", "Client / Server Mode에 함께 적용") {
                ConfigSlider(
                    "수집할 원본 frame 수",
                    "${state.capturedFrameTarget}장",
                    state.capturedFrameTarget.toFloat(),
                    DeviceSampleViewModel.MIN_CAPTURE_FRAMES.toFloat()..
                        DeviceSampleViewModel.MAX_CAPTURE_FRAMES.toFloat(),
                    DeviceSampleViewModel.MAX_CAPTURE_FRAMES - DeviceSampleViewModel.MIN_CAPTURE_FRAMES - 1,
                    editable,
                ) { viewModel.setCapturedFrameTarget(it.roundToInt()) }
                Text(
                    "조건을 만족한 frame을 이 장수만큼 연속으로 모으면 결과 화면으로 넘어갑니다. " +
                        "앨범에는 여기에 compare용 2장을 더해 ${state.capturedFrameTarget + 2}장이 저장됩니다. " +
                        "장수를 늘리면 촬영 시간과 상주 메모리가 함께 늘고, " +
                        "${FaceSdkLimits.REQUIRED_BGR_LIVENESS_FRAMES}장보다 적게 두면 " +
                        "liveness 판정에 필요한 연속 frame이 모이지 않아 판정이 나오지 않습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            SectionCard("Face Server", "Server Mode에서 compare / liveness 요청을 보낼 주소") {
                OutlinedTextField(
                    value = state.serverConfig.baseUrl,
                    onValueChange = viewModel::setServerBaseUrl,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = editable,
                    singleLine = true,
                    isError = !state.serverConfig.isConfigured,
                    label = { Text("Base URL") },
                    placeholder = { Text(FaceServerContract.DEFAULT_BASE_URL) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Text(
                    state.serverConfig.validate()
                        ?: "비워두면 기본 주소 ${FaceServerContract.DEFAULT_BASE_URL}를 사용합니다.",
                    color = if (state.serverConfig.isConfigured) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "암호화(encrypt_mode)는 이 sample의 범위가 아니므로 평문 multipart로만 전송합니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        state.error?.let { item { ErrorCard(it) } }
        state.engineInfo?.let { item { EngineInfoCard(it) } }
        if (state.progress.isNotEmpty()) item { ProgressCard(state.progress) }
    }
}

@Composable
private fun StepPage(
    step: Int,
    title: String,
    description: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item { StepIndicator(step) }
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
        item { Column(verticalArrangement = Arrangement.spacedBy(14.dp), content = content) }
    }
}

@Composable
private fun StepIndicator(current: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        (1..4).forEach { step ->
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(if (step <= current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(step.toString(), color = if (step <= current) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (step < 4) {
                Box(
                    modifier = Modifier
                        .width(34.dp)
                        .height(2.dp)
                        .background(if (step < current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                )
            }
        }
    }
}

@Composable
private fun ModeCard(
    badge: String,
    title: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(modifier = Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(badge, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CroppedReferencePreview(jpeg: ByteArray, compact: Boolean = false) {
    val bitmap = remember(jpeg) { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) }
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        if (bitmap == null) {
            Box(modifier = Modifier.fillMaxWidth().height(if (compact) 120.dp else 240.dp), contentAlignment = Alignment.Center) {
                Text("croppedFace preview를 decode할 수 없습니다.", color = MaterialTheme.colorScheme.error)
            }
        } else {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "croppedFace width 150 ratio 0.25",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 120.dp else 240.dp),
                contentScale = ContentScale.Fit,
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

@Composable
private fun ValidationProfileDetails(profile: ValidationProfile, rules: FaceValidationRules?) {
    if (rules == null) {
        Text("얼굴 위치·크기·각도 validation을 적용하지 않습니다.", style = MaterialTheme.typography.bodySmall)
        return
    }
    MetricRow("Pitch", "${rules.pitchMin.toInt()}° ~ ${rules.pitchMax.toInt()}°")
    MetricRow("Yaw / Roll", "±${rules.yawMax.toInt()}° / ±${rules.rollMax.toInt()}°")
    MetricRow(
        "Face width",
        "${(rules.faceWidthMinRate * 100).toInt()}% ~ ${(rules.faceWidthMaxRate * 100).toInt()}%",
    )
    MetricRow("Face height max", "${(rules.faceHeightMaxRate * 100).toInt()}%")
    MetricRow(
        "Position rate",
        "W ${rules.facePositionWidthRate.toInt()} / H ${rules.facePositionHeightRate.toInt()}",
    )
}

@Composable
private fun CustomValidationFields(
    rules: FaceValidationRules,
    enabled: Boolean,
    onRulesChange: (FaceValidationRules) -> Unit,
) {
    Text("각도 (degree)", style = MaterialTheme.typography.labelLarge)
    NumericField("Pitch min", rules.pitchMin, enabled) { onRulesChange(rules.copy(pitchMin = it)) }
    NumericField("Pitch max", rules.pitchMax, enabled) { onRulesChange(rules.copy(pitchMax = it)) }
    NumericField("Yaw max", rules.yawMax, enabled) { onRulesChange(rules.copy(yawMax = it)) }
    NumericField("Roll max", rules.rollMax, enabled) { onRulesChange(rules.copy(rollMax = it)) }
    Text("얼굴 크기 비율 (0.0~1.0)", style = MaterialTheme.typography.labelLarge)
    NumericField("Face width min", rules.faceWidthMinRate, enabled) {
        onRulesChange(rules.copy(faceWidthMinRate = it))
    }
    NumericField("Face width max", rules.faceWidthMaxRate, enabled) {
        onRulesChange(rules.copy(faceWidthMaxRate = it))
    }
    NumericField("Face height max", rules.faceHeightMaxRate, enabled) {
        onRulesChange(rules.copy(faceHeightMaxRate = it))
    }
    Text("중앙 허용률 (0=미사용, 그 외 1 이상)", style = MaterialTheme.typography.labelLarge)
    NumericField("Position width rate", rules.facePositionWidthRate, enabled) {
        onRulesChange(rules.copy(facePositionWidthRate = it))
    }
    NumericField("Position height rate", rules.facePositionHeightRate, enabled) {
        onRulesChange(rules.copy(facePositionHeightRate = it))
    }
}

@Composable
private fun NumericField(
    label: String,
    value: Float,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
) {
    var text by remember(label) { mutableStateOf(formatNumber(value)) }
    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            if (input.matches(Regex("-?[0-9]*([.][0-9]*)?"))) {
                text = input
                input.toFloatOrNull()?.let(onValueChange)
            }
        },
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

private fun formatNumber(value: Float): String =
    if (value % 1f == 0f) value.toInt().toString() else value.toString()

@Composable
private fun ConfigSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(valueText, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
    }
    Slider(value, onValueChange, valueRange = range, steps = steps, enabled = enabled)
}

@Composable
private fun SectionCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            content()
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun EngineInfoCard(info: EngineInfo) {
    SectionCard("Runtime diagnostics", "SDK/model 및 초기화 시간") {
        MetricRow("GetSDKVersion", info.sdkVersion)
        MetricRow("GetLicenseExpireDate", info.licenseExpireDate ?: "-")
        MetricRow("Model", info.modelSetId)
        MetricRow(
            "Enabled extension",
            info.enabledExtensions.takeIf { it.isNotEmpty() }?.joinToString { it.name } ?: "-",
        )
        info.timings.forEach { MetricRow(it.stage.name, "${it.elapsedMs} ms") }
    }
}

@Composable
private fun ProgressCard(progress: List<EngineProgress>) {
    SectionCard("Initialization trace", "최근 lifecycle event") {
        progress.forEach { MetricRow(it.stage.name, it.elapsedMs?.let { ms -> "${ms} ms" } ?: it.message) }
    }
}

@Composable
private fun ErrorCard(error: EngineError) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${error.code} · ${error.stage}", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            Text(error.message)
            error.nativeError?.let { Text("last_error: ${it.name} · ${it.description}", style = MaterialTheme.typography.bodySmall) }
            error.recoveryHint?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun CompactError(error: EngineError) {
    Text(
        "${error.code}: ${error.message}",
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.error, RoundedCornerShape(12.dp))
            .padding(12.dp),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
    )
}

private fun screenTitle(step: SampleStep): String = when (step) {
    SampleStep.START -> "FaceSDK Android Test"
    SampleStep.REFERENCE -> "기준 사진"
    SampleStep.MODE -> "모드 선택"
    SampleStep.CAPTURE -> "얼굴 촬영"
    SampleStep.RESULT -> "결과"
    SampleStep.SETTINGS -> "SDK 설정"
}

private fun modeLabel(mode: SampleMode?): String = when (mode) {
    SampleMode.CLIENT -> "Client Mode"
    SampleMode.SERVER -> "Server Mode"
    null -> "Mode 미선택"
}

/** Lite sample `VerifyFaceFragment.faceDetectionResultToString`과 동일한 문구를 사용한다. */
private fun guideMessage(state: DeviceSampleUiState): String {
    val code = state.resultCode ?: return FaceResultEvaluator.DEFAULT_GUIDE_MESSAGE
    return FaceResultEvaluator.guideMessage(code)
}

private fun thresholdText(check: ThresholdCheck, format: String = "%.4f"): String =
    "$format / $format · %s".format(Locale.US, check.confidence, check.threshold, passLabel(check.isValid))

private fun maskText(check: MaskCheck): String =
    "%.4f / %.4f · %s".format(
        Locale.US,
        check.confidence,
        check.threshold,
        if (check.isMasked) "MASK" else "CLEAR",
    )

private fun passLabel(value: Boolean?): String = when (value) {
    true -> "PASS"
    false -> "FAIL"
    null -> "N/A"
}
