package com.alchera.facesdk.device.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alchera.facesdk.device.core.FaceResultCode
import com.alchera.facesdk.device.core.FaceSdkLimits
import com.alchera.facesdk.device.server.ServerError
import java.util.Locale

@Composable
internal fun ResultScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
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
            MetricRow("Face match", faceMatchText(state))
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

/**
 * `ComputeDistance` 결과를 한 줄로 적는다.
 *
 * 다른 수치와 달리 **작을수록 통과**이므로 부등호를 그대로 보여 준다. 거리만으로는 감이 오지 않아
 * 환산한 확률을 함께 적는다. 비교하지 않은 경우에는 그 이유까지 적어야 사용자가 다음 행동을 안다.
 */
private fun faceMatchText(state: DeviceSampleUiState): String {
    val match = state.faceMatch
    return when {
        state.isFinalizingCapture -> "판정 중…"
        match != null -> "%.4f ≤ %.4f · %.2f%% · %s".format(
            Locale.US,
            match.distance,
            match.threshold,
            match.confidence * 100,
            if (match.isMatch) "PASS" else "FAIL",
        )
        state.referenceFaceJpeg == null -> "N/A · 기준 사진이F 없습니다"
        else -> "N/A · FEATURE extension이 꺼져 있습니다"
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
            "${state.capturedFrameCount}/${state.capturedFrameTarget}장",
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
