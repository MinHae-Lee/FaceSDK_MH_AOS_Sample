package com.alchera.facesdk.device.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.alchera.facesdk.device.engine.FaceEngineOwner

class DeviceSampleViewModelFactory(
    private val owner: FaceEngineOwner,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(DeviceSampleViewModel::class.java)) {
            "지원하지 않는 ViewModel입니다: ${modelClass.name}"
        }
        return DeviceSampleViewModel(owner) as T
    }
}

