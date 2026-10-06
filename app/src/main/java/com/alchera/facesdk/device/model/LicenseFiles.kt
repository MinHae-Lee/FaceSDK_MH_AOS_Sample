package com.alchera.facesdk.device.model

import java.io.File
import java.io.FileOutputStream

/**
 * 재발급·재배포 때마다 내용이 바뀌는 라이선스 파일. [ModelStore]가 이 둘만 이전 directory와 비교해 재배포 여부를 알아낸다.
 *
 * - `license.cer`: 기간과 unique_number.
 * - `1`: 이 라이선스로 쓸 수 있는 보안키 사용 횟수 목록(credId).
 *
 * 내용이 맞는지는 SDK가 `Initialize`에서 본다. `1`은 복호화 후 unique_number를 license.cer와 비교하고,
 * 활성화 표시 `2`가 있으면 `2`의 unique_number·device_id를 비교한다(COUNTER 가이드 README §재실행).
 * 여기서는 APK에 실린 파일을 기기 model directory에 반영하는 일만 한다.
 */
internal object LicenseFiles {
    val NAMES: List<String> = listOf("license.cer", "1")

    /**
     * [read]가 주는 내용을 [into]에 쓴다. [previous]의 같은 이름 파일과 내용이 같으면 그 파일은 바뀐 것으로 보지 않는다.
     *
     * `2` 유무와 관계없이 APK에 실린 파일로 맞춘다. `2`가 있는 기기에서 내용이 달라졌다면
     * 새 파일로 `Initialize`를 시도하고, 통과하지 못하면 엔진이 재활성화 안내를 낸다.
     *
     * @param previous 비교 기준 directory. model을 새로 설치할 때는 교체 전 directory를 넘긴다.
     * @return 이전과 내용이 달라진(또는 처음 쓴) 파일 이름.
     */
    fun sync(into: File, previous: File = into, read: (String) -> ByteArray): List<String> {
        val changed = mutableListOf<String>()
        NAMES.forEach { name ->
            val content = read(name)
            val before = File(previous, name)
            if (!(before.isFile && before.readBytes().contentEquals(content))) changed += name
            val target = File(into, name)
            if (target.isFile && target.readBytes().contentEquals(content)) return@forEach
            // 쓰는 도중 앱이 죽어도 반쪽 파일이 남지 않게 임시 파일을 쓴 뒤 이름을 바꾼다.
            val temp = File(into, ".$name.tmp")
            FileOutputStream(temp).use { output ->
                output.write(content)
                output.fd.sync()
            }
            check(temp.renameTo(target)) { "$name 을 model directory에 쓰지 못했습니다: $target" }
        }
        return changed
    }
}
