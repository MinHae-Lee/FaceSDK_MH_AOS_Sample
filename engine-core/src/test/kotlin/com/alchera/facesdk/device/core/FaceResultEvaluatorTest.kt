package com.alchera.facesdk.device.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FaceResultEvaluatorTest {
    private val face = DetectedFace(
        id = 1,
        box = FaceBox(x = 300f, y = 300f, width = 400f, height = 400f),
        pose = FacePose(yawDegree = 0f, pitchDegree = 0f, rollDegree = 0f),
    )

    @Test
    fun emptyFacesMapToNoFace() {
        val report = DetectionReport(faces = emptyList(), inferenceMs = 3)

        assertEquals(FaceResultCode.ERR_NO_FACE, FaceResultEvaluator.evaluate(report))
    }

    /** Lite Guide: "Threshold 보다 낮을 경우 마스크 착용으로 판단". */
    @Test
    fun maskConfidenceBelowThresholdMeansMasked() {
        val masked = MaskCheck.of(confidence = 0.2f, threshold = 0.5f)
        val clear = MaskCheck.of(confidence = 0.9f, threshold = 0.5f)

        assertEquals(true, masked.isMasked)
        assertEquals(false, clear.isMasked)
        assertEquals(FaceResultCode.ERR_ON_MASK, FaceResultEvaluator.evaluate(report(mask = masked)))
        assertEquals(FaceResultCode.OK, FaceResultEvaluator.evaluate(report(mask = clear)))
    }

    /** 마스크는 크기·각도보다 먼저 판정한다(Lite Guide `extractDetectionResult` 순서). */
    @Test
    fun maskTakesPriorityOverPose() {
        val report = report(
            mask = MaskCheck.of(confidence = 0.1f, threshold = 0.5f),
            face = face.copy(pose = face.pose.copy(yawDegree = 40f)),
        )

        assertEquals(FaceResultCode.ERR_ON_MASK, FaceResultEvaluator.evaluate(report))
    }

    @Test
    fun poseFailureMapsToMatchingCode() {
        assertEquals(
            FaceResultCode.ERR_ROLL,
            FaceResultEvaluator.evaluate(report(face = face.copy(pose = face.pose.copy(rollDegree = 40f)))),
        )
        assertEquals(
            FaceResultCode.ERR_PITCH_OVER,
            FaceResultEvaluator.evaluate(report(face = face.copy(pose = face.pose.copy(pitchDegree = 40f)))),
        )
    }

    /**
     * Lite sample `faceDetectionResultToString`의 문구와 방향이 같아야 한다.
     * pitch가 커질수록 고개를 숙인 상태이므로 `errPitchOver`의 안내는 "고개를 들어주세요"다.
     */
    @Test
    fun pitchGuideMessagesFollowTheLiteSample() {
        assertEquals("고개를 들어주세요.", FaceResultEvaluator.guideMessage(FaceResultCode.ERR_PITCH_OVER))
        assertEquals("고개를 숙여주세요.", FaceResultEvaluator.guideMessage(FaceResultCode.ERR_PITCH_UNDER))
    }

    /** 이 sample이 판정하지 않는 `ALCFaceResult` 값은 원본의 `else` 문구로 떨어진다. */
    @Test
    fun unhandledCodesFallBackToDefaultMessage() {
        assertEquals(
            FaceResultEvaluator.DEFAULT_GUIDE_MESSAGE,
            FaceResultEvaluator.guideMessage(FaceResultCode.ERR_MULTIPLE_FACES),
        )
        assertEquals(
            FaceResultEvaluator.DEFAULT_GUIDE_MESSAGE,
            FaceResultEvaluator.guideMessage(FaceResultCode.UNKNOWN),
        )
    }

    /** liveness가 아직 4 frame을 모으지 못하면 판정하지 않는다. */
    @Test
    fun livenessWithoutEnoughFramesDoesNotFail() {
        val pending = LivenessCheck(collectedFrames = 2, check = null)
        val failed = LivenessCheck(
            collectedFrames = FaceSdkLimits.REQUIRED_BGR_LIVENESS_FRAMES,
            check = ThresholdCheck.atLeast(confidence = 0.1f, threshold = 0.9684f),
        )

        assertEquals(FaceResultCode.OK, FaceResultEvaluator.evaluate(report(liveness = pending)))
        assertEquals(FaceResultCode.ERR_AUTH, FaceResultEvaluator.evaluate(report(liveness = failed)))
    }

    @Test
    fun qualityFailuresMapToOwnCodes() {
        assertEquals(
            FaceResultCode.ERR_ANTISPOOFING_QUALITY,
            FaceResultEvaluator.evaluate(
                report(antispoofingFaceQuality = ThresholdCheck.atLeast(0.1f, 0.5648f)),
            ),
        )
        assertEquals(
            FaceResultCode.ERR_QUALITY,
            FaceResultEvaluator.evaluate(report(faceQuality = ThresholdCheck.atLeast(10f, 63.96f))),
        )
        assertEquals(
            FaceResultCode.ERR_LANDMARK,
            FaceResultEvaluator.evaluate(report(landmark = ThresholdCheck.atLeast(0.5f, 0.9f))),
        )
    }

    private fun report(
        face: DetectedFace = this.face,
        faceQuality: ThresholdCheck? = null,
        antispoofingFaceQuality: ThresholdCheck? = null,
        landmark: ThresholdCheck? = null,
        mask: MaskCheck? = null,
        liveness: LivenessCheck? = null,
    ) = DetectionReport(
        faces = listOf(face),
        inferenceMs = 3,
        validation = FaceValidationEvaluator.evaluate(
            profile = ValidationProfile.GENERAL,
            rules = GENERAL_VALIDATION_RULES,
            face = face,
            imageWidth = 1000,
            imageHeight = 1000,
        ),
        faceQuality = faceQuality,
        antispoofingFaceQuality = antispoofingFaceQuality,
        landmark = landmark,
        mask = mask,
        liveness = liveness,
    )
}
