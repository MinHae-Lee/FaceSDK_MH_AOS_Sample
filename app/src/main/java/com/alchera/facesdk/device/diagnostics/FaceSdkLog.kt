package com.alchera.facesdk.device.diagnostics

import android.util.Log

/**
 * 이 sample이 남기는 모든 진단 log의 tag.
 *
 * ```bash
 * adb logcat -s FaceSdkSample                          # 요약 log만 본다
 * adb shell setprop log.tag.FaceSdkSample VERBOSE      # frame 단위 상세 log까지 켠다
 * ```
 *
 * 요약 log는 1초에 한 줄로 제한되므로 항상 켜 두어도 부담이 없다.
 * frame 단위 log는 30fps에서 logcat을 가득 채우므로 기본으로 꺼 둔다.
 */
const val FACE_SDK_LOG_TAG = "FaceSdkSample"

/** `setprop log.tag.FaceSdkSample VERBOSE`로 켠 경우에만 true. */
val isFrameLogEnabled: Boolean
    get() = Log.isLoggable(FACE_SDK_LOG_TAG, Log.VERBOSE)

fun logInfo(message: String) {
    Log.i(FACE_SDK_LOG_TAG, message)
}

fun logDebug(message: String) {
    Log.d(FACE_SDK_LOG_TAG, message)
}

fun logWarn(message: String, error: Throwable? = null) {
    if (error == null) Log.w(FACE_SDK_LOG_TAG, message) else Log.w(FACE_SDK_LOG_TAG, message, error)
}

/** [isFrameLogEnabled]일 때만 [message]를 평가한다. 호출부에서 문자열을 미리 만들지 않도록 lambda로 받는다. */
inline fun logFrame(message: () -> String) {
    if (isFrameLogEnabled) Log.v(FACE_SDK_LOG_TAG, message())
}
