package com.alchera.facesdk.device.ui

import com.alchera.facesdk.device.core.FaceSdkLimits
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 촬영 1회에 남겨야 하는 이미지 구성을 고정한다.
 *
 * 원본 N장과 compare 2장(앨범 기준 사진 1장, 원본 마지막 장의 `croppedFace` 1장)이므로 언제나 N+2장이다.
 * N은 설정에서 1~20으로 바꾸며 Client/Server 어느 mode에서도 같아야 한다.
 */
class CapturedImageCompositionTest {
    @Test
    fun bothModesUseTheSameFrameTarget() {
        assertEquals(4, state(SampleMode.CLIENT).requiredCaptureFrames)
        assertEquals(4, state(SampleMode.SERVER).requiredCaptureFrames)
    }

    @Test
    fun capturedImageCountIsAlwaysOriginalsPlusTwo() {
        val targets = listOf(
            DeviceSampleViewModel.MIN_CAPTURE_FRAMES,
            4,
            DeviceSampleViewModel.MAX_CAPTURE_FRAMES,
        )
        for (mode in SampleMode.entries) {
            for (target in targets) {
                val completed = state(mode)
                    .copy(capturedFrameTarget = target)
                    .let { it.copy(capturedFrameCount = it.requiredCaptureFrames) }

                assertEquals("mode=$mode target=$target", target + 2, completed.capturedImageCount)
            }
        }
    }

    /** 1장으로 줄여도 SDK가 요구하는 liveness 연속 frame 수와는 무관하다. */
    @Test
    fun aSingleFrameTargetIsIndependentOfTheSdkLivenessRequirement() {
        val single = state(SampleMode.CLIENT).copy(capturedFrameTarget = 1)

        assertEquals(1, single.requiredCaptureFrames)
        assertEquals(4, FaceSdkLimits.REQUIRED_BGR_LIVENESS_FRAMES)
        assertEquals(3, single.copy(capturedFrameCount = 1).capturedImageCount)
    }

    @Test
    fun compareImagesAreNotCountedBeforeTheyExist() {
        val nothingCaptured = state(SampleMode.SERVER).copy(capturedFrameCount = 0)
        val noReference = state(SampleMode.SERVER).copy(capturedFrameCount = 4, referenceFaceJpeg = null)

        assertEquals(1, nothingCaptured.capturedImageCount)
        assertEquals(5, noReference.capturedImageCount)
    }

    private fun state(mode: SampleMode) = DeviceSampleUiState(
        mode = mode,
        referenceFaceJpeg = ByteArray(1),
    )
}
