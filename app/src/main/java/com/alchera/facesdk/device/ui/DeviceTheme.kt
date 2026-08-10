package com.alchera.facesdk.device.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DeviceColorScheme = lightColorScheme(
    primary = Color(0xFF101E73),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE9EDFF),
    onPrimaryContainer = Color(0xFF071557),
    secondary = Color(0xFF2F67E8),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8F0FF),
    onSecondaryContainer = Color(0xFF0B2B72),
    background = Color(0xFFF9FAFE),
    onBackground = Color(0xFF111827),
    surface = Color.White,
    surfaceVariant = Color(0xFFEEF1F8),
    onSurface = Color(0xFF111827),
    onSurfaceVariant = Color(0xFF5D667A),
    outline = Color(0xFFD8DEEA),
    error = Color(0xFFBA1A1A),
)

@Composable
fun FaceSdkDeviceTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DeviceColorScheme,
        content = content,
    )
}
