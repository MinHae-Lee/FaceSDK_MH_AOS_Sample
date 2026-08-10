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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import com.alchera.facesdk.device.camera.copyToFaceFrame
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineInfo
import com.alchera.facesdk.device.core.EngineProgress
import com.alchera.facesdk.device.core.EngineState
import com.alchera.facesdk.device.core.FaceFeature
import com.alchera.facesdk.device.core.FaceValidationRules
import com.alchera.facesdk.device.core.SdkConfig
import com.alchera.facesdk.device.core.ValidationProfile
import com.alchera.facesdk.device.core.effectiveValidationRules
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
    StepPage(step = 1, title = "기준 사진을 선택하세요", description = "검출 얼굴을 width 150 · ratio 0.25로 crop하여 표시합니다.") {
        state.croppedReferenceJpeg?.let { CroppedReferencePreview(it) }
        if (state.isReferenceProcessing) {
            CircularProgressIndicator()
            Text("얼굴 검출 및 croppedFace 생성 중…", color = MaterialTheme.colorScheme.primary)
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
            Text(if (state.croppedReferenceJpeg == null) "앨범에서 사진 선택" else "다른 사진 선택")
        }
        if (state.croppedReferenceJpeg != null) {
            OutlinedButton(onClick = viewModel::continueToMode, modifier = Modifier.fillMaxWidth()) {
                Text("croppedFace로 계속")
            }
        }
    }
}

@Composable
private fun ModeScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
    StepPage(step = 2, title = "실행 모드를 선택하세요", description = "처리 위치에 따라 integration 경계를 확인할 수 있습니다.") {
        state.croppedReferenceJpeg?.let { CroppedReferencePreview(it, compact = true) }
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
            description = "기본 Detect/Attribute에 Feature Matching과 Liveness를 추가로 로드합니다.",
            enabled = !state.isInitializing,
            onClick = { viewModel.selectMode(SampleMode.CLIENT) },
        )
        ModeCard(
            badge = "S",
            title = "Server Mode",
            description = "기본 Detect/Attribute만 사용하고 고객사 Server API 연결 지점을 표시합니다.",
            enabled = !state.isInitializing,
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

    Column(modifier = Modifier.fillMaxSize()) {
        StepIndicator(3)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            if (hasPermission) {
                CameraPreview(
                    onFrame = { handleFrame(it, viewModel) },
                    onError = viewModel::cameraError,
                    modifier = Modifier.fillMaxWidth(),
                )
                FaceGuideOverlay(state)
            } else {
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("카메라 권한 허용")
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(guideMessage(state), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "${modeLabel(state.mode)} · 얼굴을 원 안에 맞춰주세요",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            if (FaceFeature.LIVENESS in state.activeConfig?.enabledFeatures.orEmpty() && !state.isCaptureReady) {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            state.cameraError?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                if (state.isCaptureReady) "자동 촬영 확인 중 ${state.captureReadyFrames}/3" else "자동 촬영 활성화 · 수동 조작 불필요",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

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

@Composable
private fun ResultScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
    val report = state.report
    StepPage(step = 4, title = "촬영 결과", description = "SDK가 반환한 최신 frame 분석 결과입니다.") {
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(if (state.isCaptureReady) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "✓",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = if (state.isCaptureReady) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
            )
        }
        Text(
            if (state.isCaptureReady) "촬영 분석 완료" else "분석 결과를 확인하세요",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        SectionCard("Result", modeLabel(state.mode)) {
            MetricRow("Faces", report?.faces?.size?.toString() ?: "0")
            MetricRow("Inference", report?.let { "${it.inferenceMs} ms" } ?: "-")
            report?.validation?.let { MetricRow("Validation", "${it.profile.name} · ${passLabel(it.passed)}") }
            report?.featureQuality?.let {
                MetricRow("Feature quality", "%.4f · %s".format(Locale.US, it, passLabel(report.passesFeatureQuality)))
            }
            report?.maskConfidence?.let {
                MetricRow("Mask", "%.4f · %s".format(Locale.US, it, if (report.isMasked == true) "MASK" else "CLEAR"))
            }
            report?.livenessConfidence?.let {
                MetricRow("Liveness", "%.4f · %s".format(Locale.US, it, passLabel(report.passesLiveness)))
            }
        }
        if (state.mode == SampleMode.SERVER) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Text(
                    "Server API는 SDK core와 분리된 integration 지점입니다. 현재 Sample은 촬영 결과를 만들며, 고객 endpoint 연결 전에는 network 요청을 전송하지 않습니다.",
                    modifier = Modifier.padding(14.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Button(onClick = viewModel::retryCapture, modifier = Modifier.fillMaxWidth()) {
            Text("다시 촬영")
        }
        OutlinedButton(onClick = viewModel::goToStart, modifier = Modifier.fillMaxWidth()) {
            Text("처음으로")
        }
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
                    SdkConfig.REQUIRED_FEATURES.forEach { feature ->
                        AssistChip(onClick = {}, label = { Text("${feature.name} · 항상 사용") })
                    }
                }
                MetricRow("Initialize", "자동")
                MetricRow("Warm-up", "활성 기능 자동")
            }
        }
        item {
            SectionCard("Validation preset", "GENERAL을 유지하거나 고객 기준을 직접 추가합니다") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(ValidationProfile.DISABLED, ValidationProfile.GENERAL).forEach { profile ->
                        FilterChip(
                            selected = state.configDraft.policy.validationProfile == profile,
                            onClick = { viewModel.setValidationProfile(profile) },
                            enabled = editable,
                            label = { Text(profile.name) },
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.setValidationProfile(ValidationProfile.CUSTOM) },
                        enabled = editable,
                    ) {
                        Text("+ Custom")
                    }
                }
                if (state.configDraft.policy.validationProfile == ValidationProfile.CUSTOM) {
                    FilterChip(
                        selected = true,
                        onClick = {},
                        label = { Text("CUSTOM") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CustomValidationFields(
                        rules = state.configDraft.policy.customValidationRules,
                        enabled = editable,
                        onRulesChange = viewModel::setCustomValidationRules,
                    )
                } else {
                    ValidationProfileDetails(
                        state.configDraft.policy.validationProfile,
                        state.configDraft.policy.effectiveValidationRules(),
                    )
                }
            }
        }
        item {
            SectionCard("Client Mode 옵션", "해당 model이 있을 때 Client Mode 진입 시 로드") {
                listOf(
                    FaceFeature.FEATURE to "Feature Matching / 품질 분석",
                    FaceFeature.LIVENESS to "BGR multi-frame Liveness",
                ).forEach { (feature, label) ->
                    FilterChip(
                        selected = feature in state.configDraft.enabledFeatures,
                        onClick = { viewModel.setFeature(feature, feature !in state.configDraft.enabledFeatures) },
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
            SectionCard("고급 Detection / Policy", "다음 Mode 선택 시 자동 적용") {
                ConfigSlider(
                    "Max face count",
                    state.configDraft.detection.maxFaceCount.toString(),
                    state.configDraft.detection.maxFaceCount.toFloat(),
                    1f..5f,
                    3,
                    editable,
                ) { viewModel.setMaxFaceCount(it.roundToInt()) }
                ConfigSlider(
                    "Minimum face size",
                    "${state.configDraft.detection.minFaceSizePx.roundToInt()} px",
                    state.configDraft.detection.minFaceSizePx,
                    12f..160f,
                    36,
                    editable,
                    viewModel::setMinFaceSize,
                )
                ConfigSlider(
                    "Liveness threshold",
                    "%.4f".format(Locale.US, state.configDraft.policy.livenessThreshold),
                    state.configDraft.policy.livenessThreshold,
                    0f..1f,
                    99,
                    editable && FaceFeature.LIVENESS in state.configDraft.enabledFeatures,
                    viewModel::setLivenessThreshold,
                )
                Text(
                    "별도 Initialize 버튼은 없습니다. 변경값은 Mode 선택 시 안전하게 reinitialize 후 적용됩니다.",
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

private fun handleFrame(image: ImageProxy, viewModel: DeviceSampleViewModel) {
    if (!viewModel.tryAcquireFrame()) {
        image.close()
        return
    }
    try {
        viewModel.submitFrame(image.copyToFaceFrame(mirrored = true))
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
        MetricRow("SDK", info.sdkVersion)
        MetricRow("Model", info.modelSetId)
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

private fun guideMessage(state: DeviceSampleUiState): String {
    val report = state.report ?: return "원 안에 얼굴을 위치하세요"
    report.faces.firstOrNull() ?: return "얼굴이 감지되지 않았습니다"
    report.validation?.takeIf { !it.passed }?.let { return it.message }
    if (report.isMasked == true) return "마스크를 벗어주세요"
    if (!state.isCaptureReady) return "움직이지 말아주세요"
    return "촬영 준비가 완료되었습니다"
}

private fun passLabel(value: Boolean?): String = when (value) {
    true -> "PASS"
    false -> "FAIL"
    null -> "N/A"
}
