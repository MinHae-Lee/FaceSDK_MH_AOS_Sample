package com.alchera.facesdk.device.core

data class FaceValidationResult(
    val profile: ValidationProfile,
    val passed: Boolean,
    val message: String,
)

object FaceValidationEvaluator {
    fun evaluate(
        profile: ValidationProfile,
        rules: FaceValidationRules?,
        face: DetectedFace,
        imageWidth: Int,
        imageHeight: Int,
    ): FaceValidationResult {
        rules ?: return FaceValidationResult(profile, passed = true, message = "Validation disabled")
        if (imageWidth <= 0 || imageHeight <= 0) {
            return FaceValidationResult(profile, passed = false, message = "입력 이미지 크기가 올바르지 않습니다")
        }

        val pose = face.pose
        if (kotlin.math.abs(pose.yaw) >= rules.yawMax) return failed(profile, "정면을 바라봐 주세요")
        if (pose.pitch <= rules.pitchMin) return failed(profile, "얼굴을 조금 내려주세요")
        if (pose.pitch >= rules.pitchMax) return failed(profile, "얼굴을 조금 올려주세요")
        if (kotlin.math.abs(pose.roll) >= rules.rollMax) return failed(profile, "고개를 기울이지 마세요")

        val widthRatio = face.box.width / imageWidth
        val heightRatio = face.box.height / imageHeight
        if (rules.faceWidthMinRate > 0f && widthRatio < rules.faceWidthMinRate) {
            return failed(profile, "카메라에 조금 더 가까이 와주세요")
        }
        if ((rules.faceWidthMaxRate > 0f && widthRatio > rules.faceWidthMaxRate) ||
            (rules.faceHeightMaxRate > 0f && heightRatio > rules.faceHeightMaxRate)
        ) {
            return failed(profile, "카메라에서 조금 멀어져 주세요")
        }

        val faceCenterX = face.box.x + face.box.width / 2f
        val faceCenterY = face.box.y + face.box.height / 2f
        val positionXValid = rules.facePositionWidthRate == 0f ||
            kotlin.math.abs(imageWidth / 2f - faceCenterX) < imageWidth / rules.facePositionWidthRate
        val positionYValid = rules.facePositionHeightRate == 0f ||
            kotlin.math.abs(imageHeight / 2f - faceCenterY) < imageHeight / rules.facePositionHeightRate
        if (!positionXValid || !positionYValid) return failed(profile, "얼굴을 가이드 중앙에 맞춰주세요")

        return FaceValidationResult(profile, passed = true, message = "Validation passed")
    }

    private fun failed(profile: ValidationProfile, message: String) =
        FaceValidationResult(profile, passed = false, message = message)
}
