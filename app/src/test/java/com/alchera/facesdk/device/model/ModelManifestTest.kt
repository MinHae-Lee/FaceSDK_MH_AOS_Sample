package com.alchera.facesdk.device.model

import com.alchera.facesdk.device.core.SdkConfig
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelManifestTest {
    /**
     * model directory에는 manifest에 등재된 파일만 복사되므로, `assets/bin`에 있는데 manifest에는 없는
     * 파일은 APK 용량만 차지하고 SDK는 볼 수 없다. 그 상태에서 초기화는 통과하고 추론에서만
     * `CanNotReadModel`이 나므로 원인을 찾기 어렵다. model package를 교체할 때 이 test가 먼저 잡아 준다.
     */
    @Test
    fun manifestCoversEveryShippedModelFile() {
        val shipped = modelBinDirectory.listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") }
            ?.map { it.name }
            ?.toSortedSet()
            .orEmpty()
        assertTrue("assets/bin에서 model 파일을 찾지 못했습니다.", shipped.isNotEmpty())

        assertEquals(
            "assets/bin과 manifest 등재 목록이 다릅니다. manifest를 다시 생성하세요.",
            shipped,
            manifest.files.keys.toSortedSet(),
        )
    }

    @Test
    fun manifestHashesMatchShippedFiles() {
        manifest.files.forEach { (name, expectedSha256) ->
            val file = File(modelBinDirectory, name)
            assertTrue("manifest에 등재된 $name 이 assets/bin에 없습니다.", file.isFile)
            assertEquals("$name 의 SHA-256이 manifest와 다릅니다.", expectedSha256, file.sha256())
        }
    }

    /** `ModelStore.prepare`는 두 값이 다르면 `MODEL_NOT_FOUND`로 실패한다. */
    @Test
    fun defaultModelSetIdMatchesManifestId() {
        assertEquals(manifest.id, SdkConfig.DEFAULT_MODEL_SET_ID)
    }

    @Test
    fun parsesManifest() {
        val source = """
            manifest.id=test-model
            sdk.version=1.17.7
            file.model.bin=ABCDEF
        """.trimIndent()

        val manifest = ModelManifest.parse(source.byteInputStream())

        assertEquals("test-model", manifest.id)
        assertEquals("abcdef", manifest.files.getValue("model.bin"))
    }

    private companion object {
        /** unit test의 작업 directory는 module root(`app/`)다. */
        val assetsDirectory = File("src/main/assets")
        val modelBinDirectory = File(assetsDirectory, "bin")

        val manifest: ModelManifest =
            File(assetsDirectory, "facesdk-model-manifest.properties").inputStream().use(ModelManifest::parse)

        fun File.sha256(): String {
            val digest = MessageDigest.getInstance("SHA-256")
            inputStream().use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
