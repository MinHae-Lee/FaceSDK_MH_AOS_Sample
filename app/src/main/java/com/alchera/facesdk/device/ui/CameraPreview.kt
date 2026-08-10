package com.alchera.facesdk.device.ui

import androidx.camera.core.ImageProxy
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.alchera.facesdk.device.camera.CameraSession

@Composable
fun CameraPreview(
    onFrame: (ImageProxy) -> Unit,
    onError: (Throwable) -> Unit,
    modifier: Modifier = Modifier,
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

    AndroidView(
        factory = { viewContext ->
            PreviewView(viewContext).apply {
                implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                scaleType = PreviewView.ScaleType.FILL_CENTER
                session.bind(this)
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(3f / 4f),
    )
}

