package com.alchera.facesdk.device.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineInfo
import com.alchera.facesdk.device.core.EngineProgress
import com.alchera.facesdk.device.core.FaceSdkLimits
import com.alchera.facesdk.device.core.FaceValidationRules
import com.alchera.facesdk.device.core.SdkConfig
import com.alchera.facesdk.device.core.SdkExtension
import com.alchera.facesdk.device.core.ValidationProfile
import com.alchera.facesdk.device.core.effectiveValidationRules
import com.alchera.facesdk.device.server.FaceServerContract
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun SettingsScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
    val editable = !state.isInitializing
    LazyColumn(
        // Base URL·CUSTOM 값을 입력할 때 키보드가 입력란을 덮지 않게 한다(edge-to-edge라 자동으로 밀리지 않는다).
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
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
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                // 칩 4개는 약 390dp라 폰 폭에서 한 줄에 다 들어가지 않는다. 넘치면 다음 줄로 내린다.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                ConfigSlider(
                    "faceMatchThreshold (거리)",
                    "%.4f".format(Locale.US, state.configDraft.policy.faceMatchThreshold),
                    state.configDraft.policy.faceMatchThreshold,
                    0f..1f,
                    99,
                    editable && SdkExtension.FEATURE in state.configDraft.enabledExtensions,
                    viewModel::setFaceMatchThreshold,
                )
                Text(
                    "faceMatchThreshold만 부등호 방향이 반대입니다. 특징 거리는 작을수록 같은 사람이므로, " +
                        "값을 올리면 다른 사람도 통과하기 쉬워집니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        state.engineInfo?.let { item { EngineSummaryCard(it) } }
        // 초기화 단계별 시간과 trace는 개발자용이다. 기본은 접어 둔다.
        if (state.engineInfo != null || state.progress.isNotEmpty()) {
            item {
                DetailsSection("진단 정보") {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        state.engineInfo?.let { EngineInfoCard(it) }
                        if (state.progress.isNotEmpty()) ProgressCard(state.progress)
                    }
                }
            }
        }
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
    LabelValueRow(
        label,
        valueText,
        labelColor = MaterialTheme.colorScheme.onSurface,
        valueColor = MaterialTheme.colorScheme.primary,
    )
    Slider(value, onValueChange, valueRange = range, steps = steps, enabled = enabled)
}

/** 고객이 확인할 SDK 상태 세 줄. 단계별 시간 등은 아래 "진단 정보"에 있다. */
@Composable
private fun EngineSummaryCard(info: EngineInfo) {
    SectionCard("SDK 상태", "라이선스와 활성화") {
        MetricRow("SDK", info.sdkVersion)
        MetricRow("라이선스 만료", info.licenseExpireDate ?: "-")
        info.activation?.let { activation ->
            MetricRow(
                "COUNTER",
                when {
                    activation.alreadyActivated -> "활성화됨"
                    // 재실행은 키를 읽지 않으므로 남은 수는 첫 활성화 직후에만 안다.
                    else -> "방금 활성화 · 남은 횟수 ${activation.remainingSlots ?: "-"}"
                },
            )
        }
    }
}

@Composable
private fun EngineInfoCard(info: EngineInfo) {
    SectionCard("Runtime diagnostics", "SDK/model 및 초기화 시간") {
        MetricRow("GetSDKVersion", info.sdkVersion)
        MetricRow("GetLicenseExpireDate", info.licenseExpireDate ?: "-")
        MetricRow("Model", info.modelSetId)
        info.activation?.let { activation ->
            MetricRow(
                "COUNTER 활성화",
                if (activation.alreadyActivated) "기존 활성화(2) 사용" else "이번 실행에서 횟수 1회 차감",
            )
            // 재실행은 키를 읽지 않으므로 남은 수를 알 수 없다.
            MetricRow("남은 횟수", activation.remainingSlots?.toString() ?: "-")
        }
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
