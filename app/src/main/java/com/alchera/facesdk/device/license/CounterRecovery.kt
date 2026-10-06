package com.alchera.facesdk.device.license

import com.alchera.facesdk.device.core.FaceSdkError

/**
 * 이미 활성화된 기기(파일 `2` 있음)에서 `Initialize`가 라이선스 오류로 실패했을 때의 안내.
 *
 * 이 경우는 두 가지뿐이다.
 * 1. 다른 기기의 활성화 정보를 복사해 쓰려다 막힘 → `DeviceChanged`
 * 2. 새로 배포된 license.cer·1이 기존 활성화(`2`)와 맞지 않음 → `InvalidLicense`
 *
 * 어느 쪽이든 앱이 스스로 `2`를 지우지 않는다. 지우면 사용자가 모르는 사이에 보안키 사용 횟수가 줄기 때문이다.
 * 사용자가 앱 데이터를 지워 직접 재활성화하도록 안내하고, 횟수가 1회 차감된다는 경고를 함께 낸다.
 */
internal object CounterRecovery {
    const val HOW_TO = "앱 데이터를 삭제(또는 앱 재설치)한 뒤 실행하면 보안키로 다시 활성화합니다."
    const val WARNING = "경고: 다시 활성화하면 보안키 사용 가능 횟수가 1회 차감되며 되돌릴 수 없습니다."

    const val MESSAGE_DEVICE_CHANGED = "이 기기에서 활성화된 라이선스가 아닙니다."
    const val MESSAGE_LICENSE_REDEPLOYED = "새로 배포된 라이선스가 이 기기의 기존 활성화 정보와 맞지 않습니다."
    const val MESSAGE_LICENSE_MISMATCH = "라이선스 파일이 이 기기의 기존 활성화 정보와 맞지 않습니다."

    data class Guide(val message: String, val hint: String)

    /**
     * @param hadActivation `Initialize` 직전에 `2`가 있었는지. 없었으면 첫 활성화 실패이므로 이 안내 대상이 아니다.
     * @param licenseUpdated 이번 실행에서 license.cer·1이 이전과 달라졌는지.
     * @return 안내 대상이 아니면 null.
     */
    fun afterInitializeFailure(error: FaceSdkError?, hadActivation: Boolean, licenseUpdated: Boolean): Guide? {
        if (!hadActivation) return null
        val message = when (error) {
            FaceSdkError.DEVICE_CHANGED -> MESSAGE_DEVICE_CHANGED
            FaceSdkError.INVALID_LICENSE ->
                if (licenseUpdated) MESSAGE_LICENSE_REDEPLOYED else MESSAGE_LICENSE_MISMATCH
            // 기간 만료 등은 재활성화로 풀리지 않는다. 데이터 삭제를 권하면 횟수만 줄어든다.
            else -> return null
        }
        return Guide(message, "$HOW_TO\n$WARNING")
    }
}
