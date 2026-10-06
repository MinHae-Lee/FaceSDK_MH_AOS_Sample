package com.alchera.facesdk.device

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.alchera.facesdk.device.ui.DeviceSampleScreen
import com.alchera.facesdk.device.ui.DeviceSampleViewModel
import com.alchera.facesdk.device.ui.DeviceSampleViewModelFactory
import com.alchera.facesdk.device.settings.DeviceSettingsStore
import com.alchera.facesdk.device.storage.CapturedImageGallery
import com.alchera.facesdk.device.ui.FaceSdkDeviceTheme

class MainActivity : ComponentActivity() {
    private val viewModel: DeviceSampleViewModel by viewModels {
        val app = application as DeviceSampleApp
        DeviceSampleViewModelFactory(
            app.engineOwner,
            CapturedImageGallery(app),
            DeviceSettingsStore(app),
            app.pinRequests,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        setContent {
            FaceSdkDeviceTheme {
                DeviceSampleScreen(viewModel)
            }
        }
    }
}
