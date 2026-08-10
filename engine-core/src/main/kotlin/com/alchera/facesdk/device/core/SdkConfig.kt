package com.alchera.facesdk.device.core

data class SdkConfig(
    val modelSetId: String = "facesdk-1.17.7-default-20260226",
    val enabledFeatures: Set<FaceFeature> = REQUIRED_FEATURES,
    val detection: DetectionConfig = DetectionConfig(),
    val policy: PolicyConfig = PolicyConfig(),
    val warmupMode: WarmupMode = WarmupMode.DETECTION,
) {
    fun snapshot(): SdkConfig = copy(enabledFeatures = enabledFeatures.toSet())

    companion object {
        val REQUIRED_FEATURES = setOf(FaceFeature.DETECTION, FaceFeature.ATTRIBUTE)
    }
}

enum class FaceFeature {
    DETECTION,
    FEATURE,
    ATTRIBUTE,
    LIVENESS,
}

enum class WarmupMode {
    NONE,
    DETECTION,
    ENABLED_FEATURES,
}

data class DetectionConfig(
    val maxFaceCount: Int = 1,
    val minFaceSizePx: Float = 12f,
    val maxFaceSizePx: Float = -1f,
    val detectingInterval: Int = 1,
)

data class PolicyConfig(
    val validationProfile: ValidationProfile = ValidationProfile.GENERAL,
    val customValidationRules: FaceValidationRules = GENERAL_VALIDATION_RULES,
    val livenessThreshold: Float = 0.8808f,
    val featureQualityThreshold: Float = 63.96f,
    val maskThreshold: Float = 0.5f,
)

enum class ValidationProfile {
    DISABLED,
    GENERAL,
    CUSTOM,
}

data class FaceValidationRules(
    val pitchMin: Float,
    val pitchMax: Float,
    val yawMax: Float,
    val rollMax: Float,
    val faceWidthMinRate: Float,
    val faceWidthMaxRate: Float,
    val faceHeightMaxRate: Float,
    val facePositionWidthRate: Float,
    val facePositionHeightRate: Float,
)

val GENERAL_VALIDATION_RULES = FaceValidationRules(
    pitchMin = -20f,
    pitchMax = 20f,
    yawMax = 20f,
    rollMax = 10f,
    faceWidthMinRate = 0.1f,
    faceWidthMaxRate = 0.6f,
    faceHeightMaxRate = 0.6f,
    facePositionWidthRate = 5f,
    facePositionHeightRate = 5f,
)

fun PolicyConfig.effectiveValidationRules(): FaceValidationRules? = when (validationProfile) {
    ValidationProfile.DISABLED -> null
    ValidationProfile.GENERAL -> GENERAL_VALIDATION_RULES
    ValidationProfile.CUSTOM -> customValidationRules
}

data class ConfigViolation(
    val field: String,
    val message: String,
)

object SdkConfigValidator {
    private val modelSetPattern = Regex("[A-Za-z0-9._-]{1,80}")

    fun validate(config: SdkConfig): List<ConfigViolation> = buildList {
        if (!modelSetPattern.matches(config.modelSetId)) {
            add(ConfigViolation("modelSetId", "영문, 숫자, '.', '_', '-'만 사용해 1~80자로 입력해야 합니다."))
        }
        if (!config.enabledFeatures.containsAll(SdkConfig.REQUIRED_FEATURES)) {
            add(ConfigViolation("enabledFeatures", "DETECTION과 ATTRIBUTE는 필수 기능입니다."))
        }
        if (config.detection.maxFaceCount !in 1..20) {
            add(ConfigViolation("detection.maxFaceCount", "1~20 범위여야 합니다."))
        }
        if (config.detection.minFaceSizePx <= 0f) {
            add(ConfigViolation("detection.minFaceSizePx", "0보다 커야 합니다."))
        }
        val maxSize = config.detection.maxFaceSizePx
        if (maxSize != -1f && maxSize < config.detection.minFaceSizePx) {
            add(ConfigViolation("detection.maxFaceSizePx", "-1 또는 minFaceSizePx 이상이어야 합니다."))
        }
        if (config.detection.detectingInterval !in 1..60) {
            add(ConfigViolation("detection.detectingInterval", "1~60 범위여야 합니다."))
        }
        validateProbability("policy.livenessThreshold", config.policy.livenessThreshold)
        validateProbability("policy.maskThreshold", config.policy.maskThreshold)
        if (!config.policy.featureQualityThreshold.isFinite() || config.policy.featureQualityThreshold < 0f) {
            add(ConfigViolation("policy.featureQualityThreshold", "0 이상의 유한한 값이어야 합니다."))
        }
        if (config.policy.validationProfile == ValidationProfile.CUSTOM) {
            validateCustomRules(config.policy.customValidationRules)
        }
    }

    private fun MutableList<ConfigViolation>.validateProbability(field: String, value: Float) {
        if (!value.isFinite() || value !in 0f..1f) {
            add(ConfigViolation(field, "0.0~1.0 범위여야 합니다."))
        }
    }

    private fun MutableList<ConfigViolation>.validateCustomRules(rules: FaceValidationRules) {
        if (!rules.pitchMin.isFinite() || !rules.pitchMax.isFinite() || rules.pitchMin >= rules.pitchMax) {
            add(ConfigViolation("policy.customValidationRules.pitch", "pitchMin은 pitchMax보다 작은 유한한 값이어야 합니다."))
        }
        if (!rules.yawMax.isFinite() || rules.yawMax !in 0.1f..90f) {
            add(ConfigViolation("policy.customValidationRules.yawMax", "0.1~90 범위여야 합니다."))
        }
        if (!rules.rollMax.isFinite() || rules.rollMax !in 0.1f..90f) {
            add(ConfigViolation("policy.customValidationRules.rollMax", "0.1~90 범위여야 합니다."))
        }
        if (rules.faceWidthMinRate !in 0f..1f || rules.faceWidthMaxRate !in 0f..1f ||
            rules.faceWidthMinRate > rules.faceWidthMaxRate
        ) {
            add(ConfigViolation("policy.customValidationRules.faceWidthRate", "0.0~1.0 범위이며 min은 max 이하여야 합니다."))
        }
        if (!rules.faceHeightMaxRate.isFinite() || rules.faceHeightMaxRate !in 0f..1f) {
            add(ConfigViolation("policy.customValidationRules.faceHeightMaxRate", "0.0~1.0 범위여야 합니다."))
        }
        listOf(rules.facePositionWidthRate, rules.facePositionHeightRate).forEach { rate ->
            if (!rate.isFinite() || (rate != 0f && rate < 1f)) {
                add(ConfigViolation("policy.customValidationRules.facePositionRate", "0(미사용) 또는 1 이상의 값이어야 합니다."))
            }
        }
    }
}
