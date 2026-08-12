package com.alchera.facesdk.device.ui

import com.alchera.facesdk.device.core.FaceMatch
import com.alchera.facesdk.device.core.ThresholdCheck
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Client Mode 최종 판정을 고정한다.
 *
 * 얼굴 비교는 다른 검사와 **부등호 방향이 반대**라(거리는 작을수록 통과) 조건을 뒤집어 쓰기 쉽다.
 * 뒤집히면 다른 사람을 통과시키는 쪽으로 틀리므로 양쪽 방향을 모두 확인한다.
 */
class ClientAuthenticationTest {
    @Test
    fun `살아 있고 동일인이면 통과한다`() {
        assertTrue(completed(live = true, distance = 0.20f).isClientAuthenticated)
    }

    @Test
    fun `거리가 threshold를 넘으면 실패한다`() {
        assertFalse(completed(live = true, distance = 0.40f).isClientAuthenticated)
    }

    @Test
    fun `threshold와 같은 거리는 통과한다`() {
        assertTrue(completed(live = true, distance = THRESHOLD).isClientAuthenticated)
    }

    @Test
    fun `동일인이어도 liveness가 실패하면 통과하지 못한다`() {
        assertFalse(completed(live = false, distance = 0.20f).isClientAuthenticated)
    }

    /** 비교하지 않은 것과 비교해서 실패한 것은 다르다. 전자는 판정 조건에서 빠진다. */
    @Test
    fun `비교하지 않았으면 liveness만으로 판정한다`() {
        assertTrue(completed(live = true, distance = null).isClientAuthenticated)
        assertFalse(completed(live = false, distance = null).isClientAuthenticated)
    }

    @Test
    fun `확정 중에는 통과로 보지 않는다`() {
        val finalizing = completed(live = true, distance = 0.20f).copy(isFinalizingCapture = true)
        assertFalse(finalizing.isClientAuthenticated)
    }

    @Test
    fun `수집한 frame이 없으면 통과하지 못한다`() {
        val empty = completed(live = true, distance = 0.20f).copy(capturedFrameCount = 0)
        assertFalse(empty.isClientAuthenticated)
    }

    private fun completed(live: Boolean, distance: Float?) = DeviceSampleUiState(
        mode = SampleMode.CLIENT,
        capturedFrameCount = 4,
        isFinalizingCapture = false,
        lastLiveness = ThresholdCheck.atLeast(if (live) 0.99f else 0.10f, 0.8808f),
        faceMatch = distance?.let { FaceMatch.of(it, THRESHOLD) },
    )

    private companion object {
        const val THRESHOLD = 0.3338f
    }
}
