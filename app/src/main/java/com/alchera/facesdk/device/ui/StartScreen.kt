package com.alchera.facesdk.device.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
    StartContent(state, onOpenSettings = viewModel::openSettings, onStart = viewModel::startJourney)
}

/**
 * 화면 높이가 내용보다 낮으면(가로 폰·분할 화면·큰 글씨) 스크롤한다. 높이가 넉넉하면 기존처럼
 * 위·가운데·아래로 벌려 놓는다. `heightIn(min = maxHeight)`가 그 두 경우를 잇는다.
 *
 * ViewModel 없이 그릴 수 있게 분리했다. 화면 크기 회귀 테스트(`LayoutStressTest`)가 이 함수를 쓴다.
 */
@Composable
internal fun StartContent(state: DeviceSampleUiState, onOpenSettings: () -> Unit, onStart: () -> Unit) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 28.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                // IconButton은 48dp 고정이라 큰 글씨에서 글자가 잘린다. TextButton은 글자만큼 넓어진다.
                TextButton(onClick = onOpenSettings) {
                    Text("설정")
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    painter = painterResource(R.drawable.alchera_logo),
                    contentDescription = "ALCHERA",
                    modifier = Modifier
                        .widthIn(max = 260.dp)
                        .fillMaxWidth()
                        .aspectRatio(260f / 108f),
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    "FaceSDK Android Test",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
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
                // COUNTER 첫 활성화는 보안키 연결·터치·PIN을 기다린다. 무엇을 기다리는지 보여야 사용자가 움직인다.
                state.activationMessage?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                }
            }

            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(24.dp))
                state.error?.let {
                    CompactError(it)
                    Spacer(Modifier.height(12.dp))
                }
                // preload 중에도 누를 수 있어야 한다. 버튼을 잠그면 준비가 끝날 때까지 아무것도 못 하고,
                // 눌러 두면 끝나는 즉시 넘어간다. 대기 표시는 실제로 기다리는 중일 때만 낸다.
                Button(
                    onClick = onStart,
                    enabled = !state.isAwaitingEngine,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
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
}
