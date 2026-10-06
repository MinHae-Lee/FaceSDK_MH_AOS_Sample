package com.alchera.facesdk.device

import android.app.Application
import com.alchera.facesdk.device.engine.AndroidFaceEngine
import com.alchera.facesdk.device.engine.FaceEngineOwner
import com.alchera.facesdk.device.license.CounterDeviceActivator
import com.alchera.facesdk.device.license.PinRequestRelay

class DeviceSampleApp : Application() {
    /** COUNTER 첫 활성화 때 engine이 보안키 PIN을 묻는 창구. 화면은 ViewModel이 연결한다. */
    val pinRequests = PinRequestRelay()

    val engineOwner: FaceEngineOwner by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        FaceEngineOwner(this) {
            AndroidFaceEngine(this, activator = CounterDeviceActivator(this, pinPrompt = pinRequests))
        }
    }
}
