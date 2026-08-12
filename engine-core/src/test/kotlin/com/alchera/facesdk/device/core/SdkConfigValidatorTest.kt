package com.alchera.facesdk.device.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SdkConfigValidatorTest {
    @Test
    fun `default config is valid`() {
        assertTrue(SdkConfigValidator.validate(SdkConfig()).isEmpty())
    }

    @Test
    fun `attribute extension is mandatory`() {
        val violations = SdkConfigValidator.validate(SdkConfig(enabledExtensions = emptySet()))

        assertEquals("enabledExtensions", violations.single().field)
    }

    @Test
    fun `max detectable size must not be smaller than min`() {
        val config = SdkConfig(
            detection = DetectionConfig(minDetectableSize = 40f, maxDetectableSize = 20f),
        )

        assertTrue(SdkConfigValidator.validate(config).any { it.field == "detection.maxDetectableSize" })
    }

    /** Guide: "-1.0을 지정하면 제한 없이 검출된다." */
    @Test
    fun `unlimited max detectable size is allowed`() {
        val config = SdkConfig(
            detection = DetectionConfig(
                minDetectableSize = 40f,
                maxDetectableSize = DetectionConfig.UNLIMITED_DETECTABLE_SIZE,
            ),
        )

        assertTrue(SdkConfigValidator.validate(config).isEmpty())
    }

    /** `faceQualityThreshold`만 0~100 범위다(`EstimateFaceQuality`가 0~100을 반환). */
    @Test
    fun `face quality threshold uses 0 to 100 range`() {
        assertTrue(SdkConfigValidator.validate(SdkConfig(policy = PolicyConfig(faceQualityThreshold = 80f))).isEmpty())
        assertTrue(
            SdkConfigValidator.validate(SdkConfig(policy = PolicyConfig(faceQualityThreshold = 120f)))
                .any { it.field == "policy.faceQualityThreshold" },
        )
    }

    @Test
    fun `threshold probability must be bounded`() {
        val config = SdkConfig(policy = PolicyConfig(livenessThreshold = 1.1f))

        assertTrue(SdkConfigValidator.validate(config).any { it.field == "policy.livenessThreshold" })
    }

    /** `ALCFaceValidationConfig`의 ENTERANCE preset처럼 검사 항목을 0으로 꺼도 유효한 설정이다. */
    @Test
    fun `zero rule disables the check instead of failing validation`() {
        val config = SdkConfig(
            policy = PolicyConfig(
                validationProfile = ValidationProfile.CUSTOM,
                customValidationRules = ENTRANCE_VALIDATION_RULES,
            ),
        )

        assertTrue(SdkConfigValidator.validate(config).isEmpty())
    }

    @Test
    fun `custom face width range must be ordered`() {
        val config = SdkConfig(
            policy = PolicyConfig(
                validationProfile = ValidationProfile.CUSTOM,
                customValidationRules = GENERAL_VALIDATION_RULES.copy(
                    faceWidthMinRate = 0.8f,
                    faceWidthMaxRate = 0.4f,
                ),
            ),
        )

        assertTrue(SdkConfigValidator.validate(config).any { it.field.endsWith("faceWidthRate") })
    }
}
