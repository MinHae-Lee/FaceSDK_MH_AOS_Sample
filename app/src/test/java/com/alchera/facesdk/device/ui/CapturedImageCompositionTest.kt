package com.alchera.facesdk.device.ui

import com.alchera.facesdk.device.core.FaceSdkLimits
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 촬영 1회에 남겨야 하는 이미지 구성을 고정한다.
 *
 * 요구 사항은 총 6장이다. liveness 원본 4장과 compare 2장(앨범 기준 사진 1장,
 * 원본 마지막 장의 `croppedFace` 1장). Client/Server 어느 mode에서도 같아야 한다.
 */
class CapturedImageCompositionTest {
    @Test
    fun bothModesCollectFourLivenessFrames() {
        assertEquals(4, FaceSdkLimits.REQUIRED_BGR_LIVENESS_FRAMES)
        assertEquals(4, state(SampleMode.CLIENT).requiredCaptureFrames)
        assertEquals(4, state(SampleMode.SERVER).requiredCaptureFrames)
    }

    @Test
    fun aCompletedCaptureProducesSixImages() {
        for (mode in SampleMode.entries) {
            val completed = state(mode).let { it.copy(capturedFrameCount = it.requiredCaptureFrames) }

            assertEquals("mode=$mode", 6, completed.capturedImageCount)
        }
    }

    /** Server Mode에서 liveness 장수를 늘리면 그만큼만 늘어난다. compare 2장은 그대로다. */
    @Test
    fun raisingTheLivenessFrameCountOnlyAddsOriginals() {
        val state = state(SampleMode.SERVER).copy(serverLivenessFrameCount = 6)

        assertEquals(6, state.requiredCaptureFrames)
        assertEquals(8, state.copy(capturedFrameCount = 6).capturedImageCount)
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
