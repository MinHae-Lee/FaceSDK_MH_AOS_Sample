package com.alchera.facesdk.device.model

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.alchera.facesdk.device.core.EngineError
import com.alchera.facesdk.device.core.EngineErrorCode
import com.alchera.facesdk.device.core.EngineResult
import com.alchera.facesdk.device.core.EngineStage
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/**
 * APK의 `assets/bin` 전체를 SDK가 읽을 수 있는 app-private directory로 옮긴다.
 *
 * **파일만 교체하면 동작한다.** model·license 파일 목록이나 hash를 코드 어디에도 적지 않는다.
 * 다시 복사할지는 APK가 새로 설치됐는지로 정한다. 기기에 남긴 영수증([RECEIPT_FILE])의
 * versionCode·설치 시각이 지금 APK와 다르면 `assets/bin` 전체를 다시 복사한다.
 * bin을 바꿔 다시 빌드·설치하면(덮어쓰기 설치 포함) 설치 시각이 바뀌므로 따로 할 일이 없다.
 *
 * 내용이 올바른지는 SDK가 본다. model이 맞지 않으면 `Initialize`·`Enable`이, 라이선스가 맞지 않으면
 * `Initialize`가 실패한다. 여기서는 복사 도중 끊겨 반쪽 directory가 남지 않게만 한다(staging 후 rename).
 */
class ModelStore(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val modelRoot = File(appContext.filesDir, "facesdk/models")

    /** @param modelSetId 기기의 설치 directory 이름. 파일 교체와 무관한 고정값이다([com.alchera.facesdk.device.core.SdkConfig.DEFAULT_MODEL_SET_ID]). */
    fun prepare(modelSetId: String): EngineResult<PreparedModel> {
        return try {
            val names = appContext.assets.list(MODEL_ASSET_ROOT).orEmpty().filterNot { it.startsWith(".") }
            if (names.isEmpty()) {
                return failure(EngineErrorCode.MODEL_NOT_FOUND, IllegalStateException("assets/$MODEL_ASSET_ROOT 이 비어 있습니다."))
            }

            check(modelRoot.exists() || modelRoot.mkdirs()) { "model root를 생성할 수 없습니다: $modelRoot" }
            val target = safeChild(modelRoot, modelSetId)
            val stamp = packageStamp()
            if (File(target, RECEIPT_FILE).readTextOrNull() == stamp && names.all { File(target, it).isFile }) {
                return EngineResult.Success(PreparedModel(target, stamp, reused = true))
            }

            val staging = safeChild(modelRoot, ".$modelSetId.${UUID.randomUUID()}.staging")
            check(staging.mkdirs()) { "staging directory를 생성할 수 없습니다: $staging" }
            try {
                names.filterNot { it in LicenseFiles.NAMES }.forEach { name -> copyAsset(name, safeChild(staging, name)) }
                // 라이선스 파일은 이전 directory와 비교해 재배포 여부를 함께 알아낸다(재활성화 안내 문구에 쓴다).
                val licenseUpdated = LicenseFiles.sync(staging, previous = target, read = ::readAsset)
                File(staging, RECEIPT_FILE).writeText(stamp)
                carryOverActivation(target, staging)

                if (target.exists() && !target.deleteRecursively()) {
                    error("기존 model directory를 교체할 수 없습니다: $target")
                }
                check(staging.renameTo(target)) { "model directory atomic switch에 실패했습니다." }
                removeStaleDirectories(keep = target)
                EngineResult.Success(PreparedModel(target, stamp, reused = false, licenseUpdated))
            } finally {
                if (staging.exists()) staging.deleteRecursively()
            }
        } catch (error: Exception) {
            failure(EngineErrorCode.MODEL_NOT_FOUND, error)
        }
    }

    /**
     * 지금 설치된 APK를 가리키는 값. 같은 APK면 같고, 다시 빌드해 설치하면(같은 versionCode라도) 달라진다.
     */
    private fun packageStamp(): String {
        val packageManager = appContext.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(appContext.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(appContext.packageName, 0)
        }
        return "${PackageInfoCompat.getLongVersionCode(info)}-${info.lastUpdateTime}"
    }

    /**
     * COUNTER 활성화 결과(파일 `2`)를 새 model directory로 옮긴다.
     *
     * SDK는 `Initialize(model_directory)` 폴더에 `2`를 만들고 다음 실행부터 그 파일로 활성화를 확인한다.
     * APK를 갱신할 때마다 directory를 새로 만들므로, 옮기지 않으면 갱신할 때마다 보안키 사용 횟수가 1회씩 준다.
     * 같은 이름의 기존 폴더를 먼저 보고, 없으면 다른 폴더(이전 버전이 쓰던 이름) 중 가장 최근 `2`를 가져온다.
     * `2`에는 이 기기의 device_id가 들어 있으므로 다른 기기 것이 섞일 일은 없다.
     */
    private fun carryOverActivation(target: File, staging: File) {
        val source = File(target, ACTIVATION_FILE).takeIf { it.isFile }
            ?: modelRoot.listFiles()
                .orEmpty()
                .filter { it.isDirectory && !it.name.startsWith(".") && it != target }
                .map { File(it, ACTIVATION_FILE) }
                .filter { it.isFile }
                .maxByOrNull { it.lastModified() }
            ?: return
        source.copyTo(File(staging, ACTIVATION_FILE), overwrite = true)
    }

    /** 이전 버전이 다른 이름으로 만든 directory를 지운다. `2`는 이미 [carryOverActivation]으로 옮긴 뒤다. */
    private fun removeStaleDirectories(keep: File) {
        modelRoot.listFiles().orEmpty()
            .filter { it.isDirectory && it != keep }
            .forEach { it.deleteRecursively() }
    }

    private fun copyAsset(name: String, destination: File) {
        appContext.assets.open("$MODEL_ASSET_ROOT/$name").use { input ->
            FileOutputStream(destination).use { output ->
                input.copyTo(output)
                output.fd.sync()
            }
        }
    }

    /** 라이선스 파일이 APK에 없으면 SDK가 열 수 없으므로 여기서 멈춘다. */
    private fun readAsset(name: String): ByteArray = try {
        appContext.assets.open("$MODEL_ASSET_ROOT/$name").use { it.readBytes() }
    } catch (error: IOException) {
        throw IllegalStateException("assets/$MODEL_ASSET_ROOT/$name 이 없습니다. 발급받은 라이선스 파일을 넣고 다시 빌드하세요.", error)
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
                recoveryHint = "assets/bin의 model·license 파일과 저장 공간을 확인하세요.",
                cause = error,
            ),
        )

    private fun File.readTextOrNull(): String? = runCatching { readText() }.getOrNull()

    companion object {
        private const val MODEL_ASSET_ROOT = "bin"

        /** 이 directory를 만든 APK의 [packageStamp]. */
        private const val RECEIPT_FILE = ".installed-apk"

        /** COUNTER 활성화 완료 표시. SDK가 `Initialize` 성공 시 model directory에 만든다. */
        const val ACTIVATION_FILE = "2"
    }
}

/**
 * @property packageStamp 이 directory를 만든 APK(versionCode-설치 시각).
 * @property reused 이번 실행에서 다시 복사하지 않았으면 true.
 * @property licenseUpdated 이번에 이전 내용과 달라진 라이선스 파일([LicenseFiles.NAMES]). 재배포를 감지하는 데 쓴다.
 */
data class PreparedModel(
    val directory: File,
    val packageStamp: String,
    val reused: Boolean,
    val licenseUpdated: List<String> = emptyList(),
)
