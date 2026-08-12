package com.alchera.facesdk.device.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle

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

private fun screenTitle(step: SampleStep): String = when (step) {
    SampleStep.START -> "FaceSDK Android Test"
    SampleStep.REFERENCE -> "기준 사진"
    SampleStep.MODE -> "모드 선택"
    SampleStep.CAPTURE -> "얼굴 촬영"
    SampleStep.RESULT -> "결과"
    SampleStep.SETTINGS -> "SDK 설정"
}
