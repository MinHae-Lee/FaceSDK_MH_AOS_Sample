package com.alchera.facesdk.device.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.alchera.facesdk.device.engine.FaceEngineOwner
import com.alchera.facesdk.device.license.PinRequestRelay
import com.alchera.facesdk.device.server.FaceServerRepository
import com.alchera.facesdk.device.settings.DeviceSettingsStore
import com.alchera.facesdk.device.storage.CapturedImageGallery

class DeviceSampleViewModelFactory(
    private val owner: FaceEngineOwner,
    private val gallery: CapturedImageGallery,
    private val settings: DeviceSettingsStore,
    private val pinRequests: PinRequestRelay,
    private val serverRepository: FaceServerRepository = FaceServerRepository(),
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(DeviceSampleViewModel::class.java)) {
            "지원하지 않는 ViewModel입니다: ${modelClass.name}"
        }
        return DeviceSampleViewModel(owner, serverRepository, gallery, settings, pinRequests) as T
    }
}

