package com.alchera.facesdk.device.model

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 재배포된 license.cer·1이 기기에 반영되는지, 그리고 활성화 표시 `2`는 건드리지 않는지 고정한다.
 *
 * 반영되지 않으면 재발급한 라이선스가 기기에서 영영 쓰이지 않고,
 * `2`가 지워지면 사용자가 모르는 사이에 보안키 사용 횟수가 1회 줄어든다.
 */
class LicenseFilesTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `처음 설치하면 두 파일을 쓰고 둘 다 바뀐 것으로 본다`() {
        val dir = temp.newFolder()
        val changed = LicenseFiles.sync(dir, read = assets("A"))
        assertEquals(LicenseFiles.NAMES, changed)
        LicenseFiles.NAMES.forEach { assertArrayEquals("A-$it".toByteArray(), File(dir, it).readBytes()) }
    }

    @Test
    fun `내용이 같으면 바뀐 것이 없다`() {
        val dir = temp.newFolder()
        LicenseFiles.sync(dir, read = assets("A"))
        assertEquals(emptyList<String>(), LicenseFiles.sync(dir, read = assets("A")))
    }

    @Test
    fun `재배포로 1만 바뀌면 1만 덮어쓰고 2는 그대로 둔다`() {
        val dir = temp.newFolder()
        LicenseFiles.sync(dir, read = assets("A"))
        File(dir, ModelStore.ACTIVATION_FILE).writeText("activated")

        val changed = LicenseFiles.sync(dir) { name -> if (name == "1") "B-1".toByteArray() else "A-$name".toByteArray() }

        assertEquals(listOf("1"), changed)
        assertArrayEquals("B-1".toByteArray(), File(dir, "1").readBytes())
        assertEquals("activated", File(dir, ModelStore.ACTIVATION_FILE).readText())
    }

    /** model을 새로 설치할 때는 빈 staging에 쓰지만, 바뀌었는지는 교체 전 directory와 비교해야 한다. */
    @Test
    fun `새 directory에 쓸 때는 이전 directory와 비교한다`() {
        val previous = temp.newFolder()
        LicenseFiles.sync(previous, read = assets("A"))
        val staging = temp.newFolder()

        assertEquals(emptyList<String>(), LicenseFiles.sync(staging, previous = previous, read = assets("A")))
        assertTrue(LicenseFiles.NAMES.all { File(staging, it).isFile })
    }

    private fun assets(tag: String): (String) -> ByteArray = { name -> "$tag-$name".toByteArray() }
}
