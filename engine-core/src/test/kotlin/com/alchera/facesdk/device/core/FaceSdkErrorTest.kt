package com.alchera.facesdk.device.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FaceSdkErrorTest {
    /** COUNTER 빌드가 추가한 값. UNMAPPED로 떨어지면 활성화 실패 원인이 화면에서 사라진다. */
    @Test
    fun mapsCounterLicenseErrors() {
        assertEquals(FaceSdkError.DEVICE_BINDING_NOT_SET, FaceSdkError.fromSdkName("DeviceBindingNotSet"))
        assertEquals(FaceSdkError.DEVICE_CHANGED, FaceSdkError.fromSdkName("DeviceChanged"))
    }

    @Test
    fun unknownNameIsUnmapped() {
        assertEquals(FaceSdkError.UNMAPPED, FaceSdkError.fromSdkName("SomethingNew"))
    }
}
