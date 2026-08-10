package com.alchera.facesdk.device.core

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FaceValidationEvaluatorTest {
    private val centeredFace = DetectedFace(
        trackingId = 1,
        box = FaceBox(x = 300f, y = 300f, width = 400f, height = 400f),
        pose = FacePose(yaw = 0f, pitch = 0f, roll = 0f),
    )

    @Test
    fun customProfile_acceptsCenteredFrontalFace() {
        val result = FaceValidationEvaluator.evaluate(
            ValidationProfile.CUSTOM,
            GENERAL_VALIDATION_RULES,
            centeredFace,
            1000,
            1000,
        )

        assertTrue(result.passed)
    }

    @Test
    fun general_rejectsYawAtBoundary() {
        val result = FaceValidationEvaluator.evaluate(
            ValidationProfile.GENERAL,
            GENERAL_VALIDATION_RULES,
            centeredFace.copy(pose = centeredFace.pose.copy(yaw = 20f)),
            1000,
            1000,
        )

        assertFalse(result.passed)
    }

    @Test
    fun disabledProfileAlwaysPasses() {
        val result = FaceValidationEvaluator.evaluate(
            ValidationProfile.DISABLED,
            null,
            centeredFace.copy(box = FaceBox(0f, 0f, 1f, 1f)),
            0,
            0,
        )

        assertTrue(result.passed)
    }
}
