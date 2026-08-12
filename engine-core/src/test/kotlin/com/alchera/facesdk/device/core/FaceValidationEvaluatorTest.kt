package com.alchera.facesdk.device.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FaceValidationEvaluatorTest {
    private val centeredFace = DetectedFace(
        id = 1,
        box = FaceBox(x = 300f, y = 300f, width = 400f, height = 400f),
        pose = FacePose(yawDegree = 0f, pitchDegree = 0f, rollDegree = 0f),
    )

    @Test
    fun customProfile_acceptsCenteredFrontalFace() {
        val result = evaluate(ValidationProfile.CUSTOM, GENERAL_VALIDATION_RULES, centeredFace)

        assertTrue(result.passed)
    }

    @Test
    fun general_rejectsYawAtBoundary() {
        val result = evaluate(
            ValidationProfile.GENERAL,
            GENERAL_VALIDATION_RULES,
            centeredFace.copy(pose = centeredFace.pose.copy(yawDegree = 20f)),
        )

        assertFalse(result.info.isValidYaw)
        assertFalse(result.passed)
    }

    @Test
    fun disabledProfileAlwaysPasses() {
        val result = FaceValidationEvaluator.evaluate(
            profile = ValidationProfile.DISABLED,
            rules = null,
            face = centeredFace.copy(box = FaceBox(0f, 0f, 1f, 1f)),
            imageWidth = 0,
            imageHeight = 0,
        )

        assertTrue(result.passed)
    }

    /**
     * `ALCFaceSDK.checkValidPitchOver`는 `pitch < VALID_PITCH_POSITIVE_DEGREE`,
     * `checkValidPitchUnder`는 `pitch > VALID_PITCH_NEGATIVE_DEGREE`다.
     * `ALCFaceResult` 주석대로 pitch가 커질수록 고개를 숙인 상태다.
     */
    @Test
    fun pitchOverAndUnderAreDistinguished() {
        val lookingDown = evaluate(
            ValidationProfile.GENERAL,
            GENERAL_VALIDATION_RULES,
            centeredFace.copy(pose = centeredFace.pose.copy(pitchDegree = 25f)),
        )
        assertFalse(lookingDown.info.isValidPitchOver)
        assertTrue(lookingDown.info.isValidPitchUnder)

        val lookingUp = evaluate(
            ValidationProfile.GENERAL,
            GENERAL_VALIDATION_RULES,
            centeredFace.copy(pose = centeredFace.pose.copy(pitchDegree = -25f)),
        )
        assertTrue(lookingUp.info.isValidPitchOver)
        assertFalse(lookingUp.info.isValidPitchUnder)
    }

    /** `ALCFaceValidationConfig`의 GENERAL은 roll만 10도이고 yaw/pitch는 20도다. */
    @Test
    fun generalUsesTighterRollThanYaw() {
        val tilted = centeredFace.copy(pose = centeredFace.pose.copy(rollDegree = 15f))
        val turned = centeredFace.copy(pose = centeredFace.pose.copy(yawDegree = 15f))

        assertFalse(evaluate(ValidationProfile.GENERAL, GENERAL_VALIDATION_RULES, tilted).info.isValidRoll)
        assertTrue(evaluate(ValidationProfile.GENERAL, GENERAL_VALIDATION_RULES, turned).info.isValidYaw)
    }

    /** 기준값 `0`은 "검사하지 않음"이다(`ALCFaceSDK.checkValidYaw`의 `degree == 0 || ...`). */
    @Test
    fun zeroDegreeDisablesAngleCheck() {
        val rules = GENERAL_VALIDATION_RULES.copy(yawMax = 0f, rollMax = 0f, pitchMin = 0f, pitchMax = 0f)
        val skewed = centeredFace.copy(pose = FacePose(yawDegree = 80f, pitchDegree = 80f, rollDegree = 80f))

        val result = evaluate(ValidationProfile.CUSTOM, rules, skewed)

        assertTrue(result.info.isValidPose)
    }

    /**
     * `ALCFaceValidation.extractFaceStatus`는 최대 크기 판정을 높이 검사 `||` 폭 검사로 묶는다.
     * 따라서 높이만 초과한 얼굴은 통과하고, 둘 다 초과해야 실패한다.
     */
    @Test
    fun sizeMaxFollowsAarOrSemantics() {
        val tallOnly = centeredFace.copy(box = FaceBox(x = 250f, y = 200f, width = 500f, height = 600f))
        val tallAndWide = centeredFace.copy(box = FaceBox(x = 100f, y = 200f, width = 700f, height = 600f))

        assertTrue(evaluate(ValidationProfile.FINANCE, FINANCE_VALIDATION_RULES, tallOnly).info.isValidSizeMax)
        assertFalse(evaluate(ValidationProfile.FINANCE, FINANCE_VALIDATION_RULES, tallAndWide).info.isValidSizeMax)
    }

    /** FINANCE는 GENERAL(0.1)보다 큰 최소 얼굴 비율(0.4)을 요구한다. */
    @Test
    fun financeRequiresLargerFaceThanGeneral() {
        val smallFace = centeredFace.copy(box = FaceBox(x = 400f, y = 400f, width = 200f, height = 200f))

        assertTrue(evaluate(ValidationProfile.GENERAL, GENERAL_VALIDATION_RULES, smallFace).info.isValidSizeMin)
        assertFalse(evaluate(ValidationProfile.FINANCE, FINANCE_VALIDATION_RULES, smallFace).info.isValidSizeMin)
    }

    /** ENTRANCE는 중앙 정렬을 검사하지 않는다(`facePositionWidthRate == 0`). */
    @Test
    fun entranceSkipsPositionCheck() {
        val offCenter = centeredFace.copy(box = FaceBox(x = 20f, y = 20f, width = 400f, height = 400f))

        assertFalse(evaluate(ValidationProfile.GENERAL, GENERAL_VALIDATION_RULES, offCenter).info.isValidPosition)
        assertTrue(evaluate(ValidationProfile.ENTRANCE, ENTRANCE_VALIDATION_RULES, offCenter).info.isValidPosition)
    }

    /** 촬영 화면이 "기준값에 얼마나 모자란지"를 표시하려면 판정에 쓴 실측값이 그대로 나와야 한다. */
    @Test
    fun measurementReportsValuesUsedForTheDecision() {
        val offCenter = centeredFace.copy(box = FaceBox(x = 200f, y = 300f, width = 400f, height = 500f))

        val measured = evaluate(ValidationProfile.GENERAL, GENERAL_VALIDATION_RULES, offCenter).measurement

        requireNotNull(measured)
        assertEquals(0.4f, measured.faceWidthRate)
        assertEquals(0.5f, measured.faceHeightRate)
        // 얼굴 중심 (400, 550)과 화면 중심 (500, 500)의 거리.
        assertEquals(100f, measured.centerOffsetXPx)
        assertEquals(50f, measured.centerOffsetYPx)
        // GENERAL의 position rate는 5이므로 허용 오차는 1000/5 = 200px다.
        assertEquals(200f, measured.allowedOffsetXPx)
        assertEquals(200f, measured.allowedOffsetYPx)
    }

    /** 중앙 정렬을 검사하지 않는 축은 허용 오차가 없다는 뜻으로 null이다. */
    @Test
    fun measurementOmitsToleranceForDisabledPositionCheck() {
        val measured = evaluate(ValidationProfile.ENTRANCE, ENTRANCE_VALIDATION_RULES, centeredFace).measurement

        requireNotNull(measured)
        assertEquals(null, measured.allowedOffsetXPx)
        assertEquals(null, measured.allowedOffsetYPx)
    }

    @Test
    fun effectiveRulesFollowProfile() {
        assertEquals(null, PolicyConfig(validationProfile = ValidationProfile.DISABLED).effectiveValidationRules())
        assertEquals(
            FINANCE_VALIDATION_RULES,
            PolicyConfig(validationProfile = ValidationProfile.FINANCE).effectiveValidationRules(),
        )
    }

    private fun evaluate(
        profile: ValidationProfile,
        rules: FaceValidationRules,
        face: DetectedFace,
    ) = FaceValidationEvaluator.evaluate(profile, rules, face, imageWidth = 1000, imageHeight = 1000)
}
