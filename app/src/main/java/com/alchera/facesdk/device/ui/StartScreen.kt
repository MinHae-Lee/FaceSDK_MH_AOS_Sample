package com.alchera.facesdk.device.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alchera.facesdk.device.BuildConfig
import com.alchera.facesdk.device.R

@Composable
internal fun StartScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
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
                // version은 `GetSDKVersion()`이 알려주기 전까지 알 수 없다. 특정 version을 적어 두면
                // SDK를 교체했을 때 init 전까지 틀린 값을 보여준다.
                label = { Text("SDK ${state.engineInfo?.sdkVersion ?: "-"} · ${state.engineState.name}") },
            )
        }

        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            state.error?.let {
                CompactError(it)
                Spacer(Modifier.height(12.dp))
            }
            // preload 중에도 누를 수 있어야 한다. 버튼을 잠그면 준비가 끝날 때까지 아무것도 못 하고,
            // 눌러 두면 끝나는 즉시 넘어간다. 대기 표시는 실제로 기다리는 중일 때만 낸다.
            Button(
                onClick = viewModel::startJourney,
                enabled = !state.isAwaitingEngine,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                if (state.isAwaitingEngine) {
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
