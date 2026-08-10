package com.alchera.facesdk.device.model

import android.content.Context
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineErrorCode
import com.alchera.facesdk.device.core.EngineResult
import com.alchera.facesdk.device.core.EngineStage
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

class ModelStore(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val modelRoot = File(appContext.filesDir, "facesdk/models")

    fun prepare(modelSetId: String): EngineResult<PreparedModel> {
        return try {
            val manifest = appContext.assets.open(MANIFEST_ASSET).use(ModelManifest::parse)
            if (manifest.id != modelSetId) {
                return EngineResult.Failure(
                    EngineError(
                        code = EngineErrorCode.MODEL_NOT_FOUND,
                        stage = EngineStage.MODEL_PREPARE,
                        message = "요청한 modelSetId($modelSetId)와 package manifest(${manifest.id})가 다릅니다.",
                        recoveryHint = "SdkConfig.modelSetId를 package manifest와 맞추거나 model package를 교체하세요.",
                    ),
                )
            }

            check(modelRoot.exists() || modelRoot.mkdirs()) { "model root를 생성할 수 없습니다: $modelRoot" }
            val target = safeChild(modelRoot, manifest.id)
            val receipt = File(target, RECEIPT_FILE)
            if (receipt.readTextOrNull() == manifest.id && manifest.files.keys.all { File(target, it).isFile }) {
                return EngineResult.Success(PreparedModel(target, manifest, reused = true))
            }

            val staging = safeChild(modelRoot, ".${manifest.id}.${UUID.randomUUID()}.staging")
            check(staging.mkdirs()) { "staging directory를 생성할 수 없습니다: $staging" }
            try {
                manifest.files.forEach { (name, expectedSha256) ->
                    val destination = safeChild(staging, name)
                    copyAndVerify(name, destination, expectedSha256)
                }
                File(staging, RECEIPT_FILE).writeText(manifest.id)

                if (target.exists() && !target.deleteRecursively()) {
                    error("기존 model directory를 교체할 수 없습니다: $target")
                }
                check(staging.renameTo(target)) { "model directory atomic switch에 실패했습니다." }
            } finally {
                if (staging.exists()) staging.deleteRecursively()
            }
            EngineResult.Success(PreparedModel(target, manifest, reused = false))
        } catch (error: SecurityException) {
            failure(EngineErrorCode.MODEL_INTEGRITY_FAILED, error)
        } catch (error: Exception) {
            failure(EngineErrorCode.MODEL_NOT_FOUND, error)
        }
    }

    private fun copyAndVerify(name: String, destination: File, expectedSha256: String) {
        val digest = MessageDigest.getInstance("SHA-256")
        appContext.assets.open("$MODEL_ASSET_ROOT/$name").use { input ->
            FileOutputStream(destination).use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
                output.fd.sync()
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (actual != expectedSha256) {
            destination.delete()
            throw SecurityException("$name SHA-256 불일치: expected=$expectedSha256, actual=$actual")
        }
    }

    private fun safeChild(parent: File, name: String): File {
        val child = File(parent, name)
        require(child.canonicalPath.startsWith(parent.canonicalPath + File.separator)) {
            "허용되지 않은 path입니다: $name"
        }
        return child
    }

    private fun failure(code: EngineErrorCode, error: Exception): EngineResult.Failure =
        EngineResult.Failure(
            EngineError(
                code = code,
                stage = EngineStage.MODEL_PREPARE,
                message = error.message ?: "model 준비 중 알 수 없는 오류가 발생했습니다.",
                recoveryHint = "model/license 파일, 저장 공간, manifest hash를 확인하세요.",
                cause = error,
            ),
        )

    private fun File.readTextOrNull(): String? = runCatching { readText() }.getOrNull()

    companion object {
        private const val MODEL_ASSET_ROOT = "bin"
        private const val MANIFEST_ASSET = "facesdk-model-manifest.properties"
        private const val RECEIPT_FILE = ".manifest-id"
    }
}

data class PreparedModel(
    val directory: File,
    val manifest: ModelManifest,
    val reused: Boolean,
)
