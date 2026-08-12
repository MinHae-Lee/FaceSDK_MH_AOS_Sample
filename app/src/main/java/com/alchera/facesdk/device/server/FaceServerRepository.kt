package com.alchera.facesdk.device.server

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Response

sealed interface ServerResult<out T> {
    data class Success<T>(val value: T) : ServerResult<T>

    data class Failure(val error: ServerError) : ServerResult<Nothing>
}

data class ServerError(
    val kind: ServerErrorKind,
    val message: String,
    /** 서버가 내려준 `return_code`. HTTP 단계에서 실패했다면 null. */
    val returnCode: String? = null,
    val httpStatus: Int? = null,
    val cause: Throwable? = null,
)

enum class ServerErrorKind {
    /** [FaceServerConfig]가 비어 있거나 형식이 올바르지 않음. */
    NOT_CONFIGURED,
    INVALID_INPUT,
    /** 연결 실패, timeout 등 전송 단계 오류. */
    NETWORK,
    /** HTTP status가 2xx가 아님. */
    HTTP,
    /** HTTP 200이지만 `return_code`가 `SUCC-0000`이 아님. */
    RETURN_CODE,
    /** 응답 body가 없거나 필수 field가 비어 있음. */
    MALFORMED_RESPONSE,
}

/**
 * `/compare` 결과.
 *
 * @property threshold `threshold_info.auto_approve.min`. Face Server에 설정된 자동승인 기준 임계치.
 */
data class FaceCompareResult(
    val similarityConfidence: Float,
    val matchResult: MatchResult,
    val threshold: Float,
) {
    val isMatch: Boolean get() = matchResult.isMatch
}

/**
 * `/liveness/multiframe/v2` 결과.
 *
 * Lite Guide: "Confidence 수치가 해당 임계값 보다 높을 시 liveness 가 통과되었다고 간주하며,
 * 통과 여부는 서버응답의 is_live 값을 사용한다."
 */
data class LivenessMultiFrameResult(
    val confidence: Float,
    val threshold: Float,
    val isLive: Boolean,
    val frameCount: Int,
)

/**
 * Face Server 호출을 담당한다. multipart 구성과 zip 압축은 모두 [ioDispatcher]에서 수행한다.
 *
 * 암호화 mode(`encrypt_mode`, `encrypted_image_a/b`, `encrypted_images`)는 이 sample의 범위가 아니다.
 * 따라서 평문 이미지 파트만 전송하며, Lite sample의 주석대로 `encrypt_mode` 파트는 아예 보내지 않는다.
 */
class FaceServerRepository(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val apiFactory: (FaceServerConfig) -> FaceServerApi = FaceServerClient::create,
) {
    private val apiLock = Any()

    @Volatile
    private var cachedConfig: FaceServerConfig? = null

    @Volatile
    private var cachedApi: FaceServerApi? = null

    suspend fun compare(
        config: FaceServerConfig,
        referenceFaceJpeg: ByteArray,
        capturedFaceJpeg: ByteArray,
    ): ServerResult<FaceCompareResult> {
        val api = resolveApi(config) ?: return notConfigured(config)
        if (referenceFaceJpeg.isEmpty() || capturedFaceJpeg.isEmpty()) {
            return failure(ServerErrorKind.INVALID_INPUT, "비교할 얼굴 이미지가 비어 있습니다.")
        }

        return withContext(ioDispatcher) {
            call(
                request = {
                    api.compare(
                        imageA = imagePart("image_a", referenceFaceJpeg),
                        imageB = imagePart("image_b", capturedFaceJpeg),
                        imageAValidate = textPart("image_a_validate", FaceServerContract.IMAGE_A_VALIDATE),
                        imageBValidate = textPart("image_b_validate", FaceServerContract.IMAGE_B_VALIDATE),
                    )
                },
                returnMessage = { it.returnMessage },
                fallbackMessage = ServerReturnCode::compareMessage,
                transform = {
                    FaceCompareResult(
                        similarityConfidence = it.similarityConfidence,
                        matchResult = MatchResult.from(it.matchResult),
                        threshold = it.thresholdInfo.autoApprove.min,
                    )
                },
            )
        }
    }

    suspend fun livenessMultiFrame(
        config: FaceServerConfig,
        frameJpegs: List<ByteArray>,
    ): ServerResult<LivenessMultiFrameResult> {
        val api = resolveApi(config) ?: return notConfigured(config)
        if (frameJpegs.isEmpty() || frameJpegs.any { it.isEmpty() }) {
            return failure(ServerErrorKind.INVALID_INPUT, "liveness로 전송할 frame이 비어 있습니다.")
        }

        return withContext(ioDispatcher) {
            val zip = try {
                zipFrames(frameJpegs)
            } catch (error: IOException) {
                return@withContext failure(
                    ServerErrorKind.INVALID_INPUT,
                    error.message ?: "liveness frame 압축에 실패했습니다.",
                    cause = error,
                )
            }
            call(
                request = {
                    api.livenessMultiFrame(
                        images = zipPart("images", zip),
                        frameCounts = textPart("frame_counts", frameJpegs.size.toString()),
                        filenameExtension = textPart("filename_extension", FaceServerContract.FRAME_EXTENSION),
                    )
                },
                returnMessage = { it.returnMessage },
                fallbackMessage = ServerReturnCode::livenessMessage,
                transform = {
                    LivenessMultiFrameResult(
                        confidence = it.confidence,
                        threshold = it.thresholdInfo.autoApprove.min,
                        isLive = it.isLive,
                        frameCount = frameJpegs.size,
                    )
                },
            )
        }
    }

    private fun resolveApi(config: FaceServerConfig): FaceServerApi? {
        if (!config.isConfigured) return null
        cachedApi?.takeIf { cachedConfig == config }?.let { return it }
        return synchronized(apiLock) {
            cachedApi?.takeIf { cachedConfig == config } ?: apiFactory(config).also {
                cachedConfig = config
                cachedApi = it
            }
        }
    }

    /**
     * HTTP 호출과 `return_code` 확인을 한곳에서 처리한다.
     *
     * 서버는 실패도 HTTP 200으로 내려주고 `return_msg.return_code`로 구분하므로
     * HTTP status만으로 성공을 판단하지 않는다.
     */
    private suspend fun <B : Any, T> call(
        request: suspend () -> Response<B>,
        returnMessage: (B) -> ReturnMessage?,
        fallbackMessage: (String?) -> String?,
        transform: (B) -> T,
    ): ServerResult<T> {
        val response = try {
            request()
        } catch (error: IOException) {
            return failure(
                ServerErrorKind.NETWORK,
                error.message ?: "서버에 연결하지 못했습니다.",
                cause = error,
            )
        } catch (error: RuntimeException) {
            return failure(
                ServerErrorKind.MALFORMED_RESPONSE,
                error.message ?: "서버 응답을 해석하지 못했습니다.",
                cause = error,
            )
        }

        val body = response.body()
        if (!response.isSuccessful || body == null) {
            return failure(
                ServerErrorKind.HTTP,
                "서버가 HTTP ${response.code()} 응답을 반환했습니다.",
                httpStatus = response.code(),
            )
        }

        val message = returnMessage(body)
        val returnCode = message?.returnCode
        if (!ServerReturnCode.isSuccess(returnCode)) {
            return failure(
                ServerErrorKind.RETURN_CODE,
                fallbackMessage(returnCode)
                    ?: message?.returnMsg
                    ?: "서버가 실패 코드를 반환했습니다.",
                returnCode = returnCode,
                httpStatus = response.code(),
            )
        }
        return ServerResult.Success(transform(body))
    }

    /** frame들을 `1.jpg`, `2.jpg` … 순번으로 담은 zip을 만든다. Lite sample의 파일명 규칙과 동일하다. */
    private fun zipFrames(frameJpegs: List<ByteArray>): ByteArray =
        ByteArrayOutputStream().use { buffer ->
            ZipOutputStream(buffer).use { zip ->
                frameJpegs.forEachIndexed { index, jpeg ->
                    zip.putNextEntry(ZipEntry("${index + 1}.${FaceServerContract.FRAME_EXTENSION}"))
                    zip.write(jpeg)
                    zip.closeEntry()
                }
            }
            buffer.toByteArray()
        }

    private fun imagePart(name: String, jpeg: ByteArray): MultipartBody.Part =
        MultipartBody.Part.createFormData(name, name, jpeg.toRequestBody(JPEG_MEDIA_TYPE))

    private fun zipPart(name: String, zip: ByteArray): MultipartBody.Part =
        MultipartBody.Part.createFormData(
            name,
            FaceServerContract.LIVENESS_ZIP_FILE_NAME,
            zip.toRequestBody(ZIP_MEDIA_TYPE),
        )

    private fun textPart(name: String, value: String): MultipartBody.Part =
        MultipartBody.Part.createFormData(name, value)

    private fun notConfigured(config: FaceServerConfig): ServerResult.Failure = failure(
        ServerErrorKind.NOT_CONFIGURED,
        config.validate() ?: "Server 설정이 올바르지 않습니다.",
    )

    private fun failure(
        kind: ServerErrorKind,
        message: String,
        returnCode: String? = null,
        httpStatus: Int? = null,
        cause: Throwable? = null,
    ): ServerResult.Failure = ServerResult.Failure(ServerError(kind, message, returnCode, httpStatus, cause))

    private companion object {
        /** Lite sample이 `/compare` 이미지 파트에 사용하는 값. */
        val JPEG_MEDIA_TYPE = "image/jpg".toMediaType()

        /** Lite sample이 liveness zip 파트에 사용하는 값. 서버 구현과 맞추기 위해 그대로 유지한다. */
        val ZIP_MEDIA_TYPE = "multipart/form-data".toMediaType()
    }
}
