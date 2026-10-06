package com.alchera.facesdk.device.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun ModeScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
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
            // 최소 크기만 두어 큰 글씨에서도 글자가 원 밖으로 나가지 않는다.
            Box(
                modifier = Modifier
                    .sizeIn(minWidth = 54.dp, minHeight = 54.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    badge,
                    modifier = Modifier.padding(10.dp),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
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
