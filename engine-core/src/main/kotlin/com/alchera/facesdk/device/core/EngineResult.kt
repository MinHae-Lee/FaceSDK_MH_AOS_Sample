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
    val nativeCode: String? = null,
    val cause: Throwable? = null,
)

enum class EngineErrorCode {
    INVALID_CONFIG,
    INVALID_STATE,
    MODEL_NOT_FOUND,
    MODEL_INTEGRITY_FAILED,
    NATIVE_LIBRARY_LOAD_FAILED,
    SDK_INITIALIZE_FAILED,
    FEATURE_ENABLE_FAILED,
    WARMUP_FAILED,
    INVALID_INPUT,
    INFERENCE_FAILED,
    SDK_CLOSE_FAILED,
    INTERNAL,
}

inline fun <T, R> EngineResult<T>.map(transform: (T) -> R): EngineResult<R> = when (this) {
    is EngineResult.Success -> EngineResult.Success(transform(value))
    is EngineResult.Failure -> this
}

