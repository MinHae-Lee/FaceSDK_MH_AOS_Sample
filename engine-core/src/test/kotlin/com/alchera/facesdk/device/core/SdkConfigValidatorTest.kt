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
    fun `detection feature is mandatory`() {
        val violations = SdkConfigValidator.validate(SdkConfig(enabledFeatures = emptySet()))

        assertEquals("enabledFeatures", violations.single().field)
    }

    @Test
    fun `max face size must not be smaller than min`() {
        val config = SdkConfig(
            detection = DetectionConfig(minFaceSizePx = 40f, maxFaceSizePx = 20f),
        )

        assertTrue(SdkConfigValidator.validate(config).any { it.field == "detection.maxFaceSizePx" })
    }

    @Test
    fun `threshold probability must be bounded`() {
        val config = SdkConfig(policy = PolicyConfig(livenessThreshold = 1.1f))

        assertTrue(SdkConfigValidator.validate(config).any { it.field == "policy.livenessThreshold" })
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
