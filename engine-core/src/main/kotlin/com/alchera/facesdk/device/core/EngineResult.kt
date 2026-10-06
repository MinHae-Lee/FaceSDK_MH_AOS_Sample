package com.alchera.facesdk.device.core

sealed interface EngineResult<out T> {
    data class Success<T>(val value: T) : EngineResult<T>

    data class Failure(
        val error: EngineError,
    ) : EngineResult<Nothing>
}

data class EngineError(
    val code: EngineErrorCode,
    val stage: EngineStage,
    val message: String,
    val recoveryHint: String? = null,
    /** SDK가 반환한 `last_error`. native 호출이 아닌 실패에서는 null이다. */
    val nativeError: FaceSdkError? = null,
    val cause: Throwable? = null,
)

enum class EngineErrorCode {
    INVALID_CONFIG,
    INVALID_STATE,
    MODEL_NOT_FOUND,
    MODEL_INTEGRITY_FAILED,
    NATIVE_LIBRARY_LOAD_FAILED,
    /** COUNTER 라이선스 활성화(보안키 터치·PIN·횟수 차감·device binding) 실패, 또는 활성화된 기기의 라이선스 불일치. */
    CUSTOMER_AUTH_FAILED,
    SDK_INITIALIZE_FAILED,
    EXTENSION_ENABLE_FAILED,
    WARMUP_FAILED,
    INVALID_INPUT,
    INFERENCE_FAILED,
    SDK_DEINITIALIZE_FAILED,
    INTERNAL,
}

/**
 * FaceSDK Guide 3.1절 Error Code(`com.alcherainc.facesdk.error.Error`)를 그대로 옮긴 enum.
 *
 * Guide: "모든 반환 값은 last_error 속성을 가진다. 이 속성은 함수가 정상적으로 실행되었는지를
 * 나타내므로 모든 함수의 실행 후에는 이 속성을 확인하여야 한다."
 *
 * enum 이름과 순서는 SDK 정의와 동일하게 유지한다. SDK가 새 값을 추가해 매핑되지 않는 경우에는
 * [UNMAPPED]를 사용한다.
 */
enum class FaceSdkError(val description: String) {
    NO_ERROR("정상 실행하였음."),
    NOT_INITIALIZED("초기화가 되지 않았음."),
    CAN_NOT_READ_MODEL("모델 파일을 읽는데 실패하였음."),
    INVALID_LICENSE("잘못된 라이선스를 사용하였음."),
    LICENSE_EXPIRED("라이선스 기간이 만료되었음."),
    UNKNOWN_LICENSE_ERROR("라이선스 인증 과정에서 오류가 발생하였음."),
    CAN_NOT_OPEN_EXTENSION_FILE("확장 파일을 여는데 실패하였음."),
    INVALID_EXTENSION("확장 파일이 올바르지 않음."),
    DISABLED_EXTENSION("확장 기능이 활성화되지 않았음."),
    NOT_PERMITTED_IN_THIS_LICENSE("라이선스에서 허용된 확장 기능이 아님."),
    NOTHING_AT_INPUT("입력에 처리할 내용이 없음."),
    MODEL_IS_NOT_INITIALIZED("모델 초기화를 하지 않아 해당 함수를 사용할 수 없음."),
    CAN_NOT_SET_GPU_ID_AFTER_INITIALIZATION("GPU ID 설정을 초기화 이후에 시도."),
    CAN_NOT_SET_GPU_ID_WITHOUT_GPU("GPU 를 사용할 수 없는 SDK."),
    CAN_NOT_READ_LICENSE("라이센싱 관련 파일을 읽지 못함."),
    SYSTEM_TIME_TAMPERED("사용자의 시스템 시간이 변경됨."),
    LICENSE_NOT_STARTED("SDK 가 사용 가능한 기간보다 빠르게 활성화 됨."),
    SYSTEM_FUNCTION_ERROR("디바이스 정보를 가져오지 못하였거나 인증 파일 생성에 실패."),
    DEVICE_BINDING_NOT_SET("Initialize 전에 SetDeviceBinding을 호출하지 않았음."),
    DEVICE_CHANGED("활성화된 기기(파일 2의 device_id)와 현재 기기가 다름."),
    UNMAPPED("이 sample이 알지 못하는 SDK error 값입니다. SDK 버전을 확인하세요."),
    ;

    companion object {
        /** `com.alcherainc.facesdk.error.Error.name()` 문자열을 enum으로 변환한다. */
        fun fromSdkName(name: String?): FaceSdkError? = when (name) {
            null -> null
            "NoError" -> NO_ERROR
            "NotInitialized" -> NOT_INITIALIZED
            "CanNotReadModel" -> CAN_NOT_READ_MODEL
            "InvalidLicense" -> INVALID_LICENSE
            "LicenseExpired" -> LICENSE_EXPIRED
            "UnknownLicenseError" -> UNKNOWN_LICENSE_ERROR
            "CanNotOpenExtensionFile" -> CAN_NOT_OPEN_EXTENSION_FILE
            "InvalidExtension" -> INVALID_EXTENSION
            "DisabledExtension" -> DISABLED_EXTENSION
            "NotPermittedInThisLicense" -> NOT_PERMITTED_IN_THIS_LICENSE
            "NothingAtInput" -> NOTHING_AT_INPUT
            "ModelIsNotInitialized" -> MODEL_IS_NOT_INITIALIZED
            "CanNotSetGPUIDAfterInitialization" -> CAN_NOT_SET_GPU_ID_AFTER_INITIALIZATION
            "CanNotSetGPUIDWithoutGPU" -> CAN_NOT_SET_GPU_ID_WITHOUT_GPU
            "CanNotReadLicense" -> CAN_NOT_READ_LICENSE
            "SystemTimeTampered" -> SYSTEM_TIME_TAMPERED
            "LicenseNotStarted" -> LICENSE_NOT_STARTED
            "SystemFunctionError" -> SYSTEM_FUNCTION_ERROR
            "DeviceBindingNotSet" -> DEVICE_BINDING_NOT_SET
            "DeviceChanged" -> DEVICE_CHANGED
            else -> UNMAPPED
        }
    }
}
