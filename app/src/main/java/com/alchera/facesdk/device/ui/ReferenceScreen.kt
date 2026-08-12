package com.alchera.facesdk.device.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ReferenceScreen(state: DeviceSampleUiState, viewModel: DeviceSampleViewModel) {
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
