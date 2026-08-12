package com.alchera.facesdk.device.settings

import android.content.Context
import androidx.core.content.edit
import com.alchera.facesdk.device.core.FrameOrientation

/**
 * 장비마다 한 번만 정하면 되는 값을 보관한다.
 *
 * 나머지 설정(threshold, validation, 서버 주소)은 검증 중에 자주 바꾸는 값이라 메모리에만 두지만,
 * 화면 방향 보정은 장비 조립 방향에 따라 고정되는 값이다. 재시작할 때마다 다시 맞추게 하면
 * 무인 장비에서는 사실상 쓸 수 없으므로 이 값만 영속화한다.
 */
class DeviceSettingsStore(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /** 저장된 보정각. 한 번도 보정하지 않았으면 null이며, 이때 자동 보정을 실행한다. */
    fun userRotationDegrees(): Int? {
        if (!preferences.contains(KEY_USER_ROTATION)) return null
        val stored = preferences.getInt(KEY_USER_ROTATION, 0)
        return stored.takeIf { it in FrameOrientation.CANDIDATE_USER_ROTATIONS }
    }

    fun saveUserRotationDegrees(degrees: Int) {
        preferences.edit { putInt(KEY_USER_ROTATION, FrameOrientation.normalize(degrees)) }
    }

    /** 보정 기록을 지운다. 다음 촬영 화면 진입에서 자동 보정이 다시 실행된다. */
    fun clearUserRotationDegrees() {
        preferences.edit { remove(KEY_USER_ROTATION) }
    }

    private companion object {
        const val PREFERENCES_NAME = "facesdk-device-settings"
        const val KEY_USER_ROTATION = "orientation.userRotationDegrees"
    }
}
