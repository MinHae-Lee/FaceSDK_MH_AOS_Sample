package com.alchera.facesdk.device.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 근사식으로 대체한 Φ(z)가 wrapper가 쓰던 commons-math와 같은 답을 내는지 확인한다.
 * 이 값이 틀리면 화면에 그럴듯한 거짓 확률이 표시되므로, 없는 것보다 나쁘다.
 */
class FaceMatchConfidenceTest {
    @Test
    fun `표준정규 누적분포는 알려진 값과 일치한다`() {
        // 교과서 값. 근사식의 공칭 오차 1.5e-7보다 한 자리 여유를 두고 본다.
        val tolerance = 1e-6
        assertEquals(0.5, standardNormalCdf(0.0), tolerance)
        assertEquals(0.8413447461, standardNormalCdf(1.0), tolerance)
        assertEquals(0.1586552539, standardNormalCdf(-1.0), tolerance)
        assertEquals(0.9772498681, standardNormalCdf(2.0), tolerance)
        assertEquals(0.9986501020, standardNormalCdf(3.0), tolerance)
        assertEquals(0.0013498980, standardNormalCdf(-3.0), tolerance)
    }

    @Test
    fun `대칭성이 유지된다`() {
        listOf(0.3, 1.7, 2.5, 4.0).forEach { z ->
            assertEquals(1.0, standardNormalCdf(z) + standardNormalCdf(-z), 1e-6)
        }
    }

    @Test
    fun `거리가 가까울수록 확률이 높다`() {
        val close = FaceMatchConfidence.of(0.10f)
        val borderline = FaceMatchConfidence.of(0.3338f)
        val far = FaceMatchConfidence.of(0.48f)
        assertTrue(close > borderline, "$close > $borderline")
        assertTrue(borderline > far, "$borderline > $far")
    }

    @Test
    fun `기본 threshold 부근에서 확률이 사실상 1이다`() {
        // 기본 threshold(0.3338)는 다른 사람 분포의 평균에서 4 표준편차 이상 떨어져 있다.
        // 통과 판정이 나는 구간에서는 확률이 1에 붙으므로, 확률만으로 통과를 가리려 하면 안 된다.
        assertEquals(1.0f, FaceMatchConfidence.of(0.3338f), 1e-4f)
    }

    @Test
    fun `다른 사람 분포의 평균에서는 확률이 절반이다`() {
        assertEquals(0.5f, FaceMatchConfidence.of(0.482638f), 1e-4f)
    }

    @Test
    fun `확률은 0과 1 사이로 제한된다`() {
        listOf(0f, 1f, 2f, -1f).forEach { distance ->
            val confidence = FaceMatchConfidence.of(distance)
            assertTrue(confidence in 0f..1f, "$distance -> $confidence")
        }
    }
}
