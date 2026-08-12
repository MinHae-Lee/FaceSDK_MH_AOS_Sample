package com.alchera.facesdk.device.engine

import com.alchera.facesdk.device.core.DetectedFace
import com.alchera.facesdk.device.core.FaceBox
import com.alchera.facesdk.device.core.FacePose
import com.alchera.facesdk.device.engine.OrientationCalibrator.CandidateScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrientationCalibratorTest {
    @Test
    fun picksTheCandidateWithTheMostDetections() {
        val scores = mapOf(
            0 to CandidateScore(hits = 1, areaSum = 9_000f),
            90 to CandidateScore(hits = 4, areaSum = 1_000f),
            180 to CandidateScore(hits = 0, areaSum = 0f),
        )

        assertEquals(90, OrientationCalibrator.bestCandidate(scores))
    }

    /** 검출 횟수가 같으면 얼굴이 크게 잡힌 방향이 실제 정방향일 가능성이 높다. */
    @Test
    fun breaksTiesWithTheLargerFaceArea() {
        val scores = mapOf(
            90 to CandidateScore(hits = 3, areaSum = 1_000f),
            270 to CandidateScore(hits = 3, areaSum = 4_000f),
        )

        assertEquals(270, OrientationCalibrator.bestCandidate(scores))
    }

    @Test
    fun returnsNullWhenNoCandidateEverDetectedAFace() {
        assertNull(OrientationCalibrator.bestCandidate(mapOf(0 to CandidateScore(hits = 0, areaSum = 0f))))
        assertNull(OrientationCalibrator.bestCandidate(emptyMap()))
    }

    @Test
    fun scoreAccumulatesTheLargestFacePerFrame() {
        val score = CandidateScore()
            .plus(listOf(face(width = 10f, height = 10f), face(width = 20f, height = 20f)))
            .plus(listOf(face(width = 30f, height = 10f)))

        assertEquals(2, score.hits)
        assertEquals(700f, score.areaSum, 0f)
    }

    @Test
    fun describeScoresListsEveryCandidateIncludingUntried() {
        val described = OrientationCalibrator.describeScores(mapOf(90 to CandidateScore(hits = 2)))

        assertEquals("0=0 90=2 180=0 270=0", described)
    }

    private fun face(width: Float, height: Float) = DetectedFace(
        id = -1,
        box = FaceBox(0f, 0f, width, height),
        pose = FacePose(0f, 0f, 0f),
    )
}
