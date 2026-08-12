package com.alchera.facesdk.device.ui

import androidx.camera.core.ImageProxy
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.alchera.facesdk.device.camera.CameraSession

/**
 * CameraX preview.
 *
 * @param rotationDegrees 화면에 추가로 적용할 시계 방향 회전.
 *  반드시 [com.alchera.facesdk.device.core.FrameOrientation.viewRotationDegrees]를 넘겨야 한다.
 *  `PreviewView`는 전면 camera를 먼저 좌우반전하므로, 사용자 보정각을 그대로 넣으면
 *  SDK 입력과 반대 방향으로 돈다.
 */
@Composable
fun CameraPreview(
    onFrame: (ImageProxy) -> Unit,
    onError: (Throwable) -> Unit,
    modifier: Modifier = Modifier,
    rotationDegrees: Int = 0,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnFrame = rememberUpdatedState(onFrame)
    val currentOnError = rememberUpdatedState(onError)
    val session = remember(context, lifecycleOwner) {
        CameraSession(
            context = context,
            lifecycleOwner = lifecycleOwner,
            onFrame = { currentOnFrame.value(it) },
            onError = { currentOnError.value(it) },
        )
    }

    DisposableEffect(session) {
        onDispose(session::close)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize().clipToBounds()) {
        // graphicsLayer의 회전은 layout 이후에 적용되므로, 90/270도에서는 폭과 높이를 미리 바꿔 두어야
        // 회전한 결과가 다시 이 영역을 가득 채운다.
        val quarterTurned = (rotationDegrees / 90) % 2 != 0
        val width = if (quarterTurned) maxHeight else maxWidth
        val height = if (quarterTurned) maxWidth else maxHeight

        Box(
            modifier = Modifier
                .size(width, height)
                .align(Alignment.Center)
                .graphicsLayer { rotationZ = rotationDegrees.toFloat() },
        ) {
            AndroidView(
                factory = { viewContext ->
                    PreviewView(viewContext).apply {
                        implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                        // 장비마다 화면 비율이 달라도 여백이 생기지 않도록 중앙 기준으로 잘라 채운다.
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        session.bind(this)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
