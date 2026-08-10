package com.alchera.facesdk.device

import android.app.Application
import com.alchera.facesdk.device.engine.FaceEngineOwner

class DeviceSampleApp : Application() {
    val engineOwner: FaceEngineOwner by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        FaceEngineOwner(this)
    }
}

