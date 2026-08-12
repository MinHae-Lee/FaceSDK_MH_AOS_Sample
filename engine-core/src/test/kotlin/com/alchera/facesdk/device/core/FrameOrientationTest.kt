package com.alchera.facesdk.device.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class FrameOrientationTest {
    /**
     * 회전과 좌우반전의 합성.
     *
     * `T(θ, m)`은 "반전(m일 때) 후 θ만큼 시계 방향 회전"이다. `M∘R(θ) == R(-θ)∘M`이므로
     * 바깥 변환의 반전 여부에 따라 안쪽 회전의 부호가 뒤집힌다.
     */
    private data class Transform(val rotation: Int, val mirrored: Boolean) {
        /** [inner]를 먼저 적용한 뒤 이 변환을 적용한 결과. */
        fun after(inner: Transform) = Transform(
            rotation = FrameOrientation.normalize(
                rotation + if (mirrored) -inner.rotation else inner.rotation,
            ),
            mirrored = mirrored != inner.mirrored,
        )

        companion object {
            fun rotate(degrees: Int) = Transform(FrameOrientation.normalize(degrees), mirrored = false)
            val MIRROR = Transform(0, mirrored = true)
        }
    }

    /** `GetInputImageFromNV21Buffer`: `direction`으로 회전한 뒤 `flipHorizontal`을 적용한다. */
    private fun sdkTransform(orientation: FrameOrientation): Transform {
        val rotated = Transform.rotate(orientation.sdkRotationDegrees)
        return if (orientation.mirrored) Transform.MIRROR.after(rotated) else rotated
    }

    /** `PreviewView`가 기준각으로 회전하고 전면 camera를 반전한 뒤, `graphicsLayer`가 그 위를 회전한다. */
    private fun screenTransform(orientation: FrameOrientation): Transform {
        val base = Transform.rotate(orientation.baseRotationDegrees)
        val previewView = if (orientation.mirrored) Transform.MIRROR.after(base) else base
        return Transform.rotate(orientation.viewRotationDegrees).after(previewView)
    }

    /** 화면과 SDK가 같은 방향을 보는 것이 이 타입의 존재 이유다. */
    @Test
    fun screenAndSdkEndUpWithTheSameOrientation() {
        for (mirrored in listOf(true, false)) {
            for (base in FrameOrientation.CANDIDATE_USER_ROTATIONS) {
                for (user in FrameOrientation.CANDIDATE_USER_ROTATIONS) {
                    val orientation = FrameOrientation(base, user, mirrored)

                    assertEquals(
                        sdkTransform(orientation),
                        screenTransform(orientation),
                        "어긋난 조합: ${orientation.describe()}",
                    )
                }
            }
        }
    }

    /** 부호를 뒤집지 않으면 90도에서 정확히 180도 어긋난다. 실제로 보고된 증상이다. */
    @Test
    fun usingTheSameSignOnBothPathsBreaksAtNinetyDegrees() {
        val orientation = FrameOrientation(baseRotationDegrees = 270, userRotationDegrees = 90, mirrored = true)
        val naiveScreen = Transform.rotate(orientation.userRotationDegrees)
            .after(Transform.MIRROR.after(Transform.rotate(orientation.baseRotationDegrees)))

        assertNotEquals(sdkTransform(orientation), naiveScreen)
        assertEquals(
            FrameOrientation.normalize(sdkTransform(orientation).rotation + 180),
            naiveScreen.rotation,
        )
    }

    @Test
    fun mirroredPathInvertsOnlyTheUserRotation() {
        val orientation = FrameOrientation(baseRotationDegrees = 270, userRotationDegrees = 90, mirrored = true)

        assertEquals(0, orientation.sdkRotationDegrees)
        assertEquals(270, orientation.viewRotationDegrees)
    }

    @Test
    fun rearCameraKeepsTheUserRotationAsIs() {
        val orientation = FrameOrientation(baseRotationDegrees = 90, userRotationDegrees = 90, mirrored = false)

        assertEquals(180, orientation.sdkRotationDegrees)
        assertEquals(90, orientation.viewRotationDegrees)
    }

    @Test
    fun rotatingFourTimesReturnsToTheStart() {
        val start = FrameOrientation(baseRotationDegrees = 90, userRotationDegrees = 0)

        val turned = generateSequence(start) { it.rotated() }.elementAt(4)

        assertEquals(start, turned)
    }

    @Test
    fun rejectsAnglesThatAreNotQuarterTurns() {
        val error = runCatching { FrameOrientation(userRotationDegrees = 45) }.exceptionOrNull()

        assertEquals(IllegalArgumentException::class.java, error?.javaClass)
    }
}
