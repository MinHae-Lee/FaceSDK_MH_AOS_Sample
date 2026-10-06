package com.alchera.facesdk.device.license

import com.alchera.facesdk.device.core.FaceSdkError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 활성화된 기기(2 있음)의 Initialize 실패 안내를 고정한다.
 * 안내에는 반드시 횟수 차감 경고가 있어야 한다. 빠지면 사용자는 데이터를 지운 뒤에야 횟수가 줄었음을 안다.
 */
class CounterRecoveryTest {
    @Test
    fun `복제 사용(DeviceChanged)은 재활성화를 안내하고 횟수 차감을 경고한다`() {
        val guide = CounterRecovery.afterInitializeFailure(FaceSdkError.DEVICE_CHANGED, hadActivation = true, licenseUpdated = false)!!
        assertEquals(CounterRecovery.MESSAGE_DEVICE_CHANGED, guide.message)
        assertTrue(guide.hint.contains(CounterRecovery.WARNING))
    }

    @Test
    fun `재배포 라이선스 불일치는 재배포 문구로 안내한다`() {
        val guide = CounterRecovery.afterInitializeFailure(FaceSdkError.INVALID_LICENSE, hadActivation = true, licenseUpdated = true)!!
        assertEquals(CounterRecovery.MESSAGE_LICENSE_REDEPLOYED, guide.message)
        assertTrue(guide.hint.contains(CounterRecovery.WARNING))
    }

    @Test
    fun `첫 활성화 실패는 이 안내 대상이 아니다`() {
        assertNull(CounterRecovery.afterInitializeFailure(FaceSdkError.INVALID_LICENSE, hadActivation = false, licenseUpdated = true))
    }

    /** 기간 만료는 재활성화로 풀리지 않는다. 데이터 삭제를 권하면 횟수만 줄어든다. */
    @Test
    fun `기간 만료는 재활성화를 권하지 않는다`() {
        assertNull(CounterRecovery.afterInitializeFailure(FaceSdkError.LICENSE_EXPIRED, hadActivation = true, licenseUpdated = false))
    }
}
