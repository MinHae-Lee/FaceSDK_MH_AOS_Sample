package com.alchera.facesdk.device.model

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `ModelStore`는 `assets/bin`을 목록이나 hash 없이 통째로 복사한다. 그래서 파일 교체만으로 동작하지만,
 * 복사할 수 없는 모양이면 기기에서야 드러난다. 그 모양만 빌드 단계에서 막는다.
 */
class ModelAssetsTest {
    @Test
    fun binIsNotEmpty() {
        assertTrue("assets/bin에 model 파일이 없습니다.", shipped().isNotEmpty())
    }

    /** `ModelStore`는 한 단계만 복사한다. 하위 폴더에 넣은 model은 SDK가 볼 수 없다. */
    @Test
    fun binHasNoSubdirectories() {
        val directories = modelBinDirectory.listFiles().orEmpty().filter { it.isDirectory }.map { it.name }
        assertTrue("assets/bin 안에 폴더가 있습니다. 파일을 bin 바로 아래에 두세요: $directories", directories.isEmpty())
    }

    /** 라이선스 파일이 없으면 기기에서 `ModelStore`가 멈춘다. 이름만 고정이고 내용은 발급마다 바뀐다. */
    @Test
    fun licenseFilesAreShipped() {
        LicenseFiles.NAMES.forEach { name ->
            assertTrue("assets/bin/$name 이 없습니다.", File(modelBinDirectory, name).isFile)
        }
    }

    private fun shipped(): List<String> =
        modelBinDirectory.listFiles().orEmpty().filter { it.isFile && !it.name.startsWith(".") }.map { it.name }

    private companion object {
        /** unit test의 작업 directory는 module root(`app/`)다. */
        val modelBinDirectory = File("src/main/assets/bin")
    }
}
