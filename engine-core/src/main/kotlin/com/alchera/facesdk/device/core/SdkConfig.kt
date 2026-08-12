package com.alchera.facesdk.device.core

/**
 * `FaceSDK.Initialize()` 시점에 고정되는 초기화 snapshot.
 *
 * 각 필드는 Alchera FaceSDK Developer Guide v1.16.4의 함수/타입 이름을 그대로 따른다.
 * 자세한 매핑은 [SdkExtension], [DetectionConfig], [PolicyConfig]의 주석을 참고한다.
 */
data class SdkConfig(
    val modelSetId: String = DEFAULT_MODEL_SET_ID,
    val enabledExtensions: Set<SdkExtension> = REQUIRED_EXTENSIONS,
    /**
     * `Enable(boolean do_initializing_model)`에 전달할 값.
     *
     * Guide: "AlignFaceImage, ComputeDistance 함수만 필요한 경우, 속도 향상을 위해서
     * 모델을 초기화하지 않을 수 있다." 이 sample은 EstimateFaceQuality / CheckMask /
     * CheckLivenessFromBGRImage를 사용하므로 기본값은 true다.
     */
    val initializeExtensionModels: Boolean = true,
    val detection: DetectionConfig = DetectionConfig(),
    val policy: PolicyConfig = PolicyConfig(),
    val warmupMode: WarmupMode = WarmupMode.DETECTION,
) {
    fun snapshot(): SdkConfig = copy(enabledExtensions = enabledExtensions.toSet())

    companion object {
        /**
         * `assets/facesdk-model-manifest.properties`의 `manifest.id`와 반드시 같아야 한다.
         * 값이 다르면 `ModelStore.prepare`가 `MODEL_NOT_FOUND`로 실패한다.
         */
        const val DEFAULT_MODEL_SET_ID = "facesdk-1.17.7-full-20260811"

        /**
         * 얼굴 검출(`DetectFaceInSingleImage`)은 확장이 아닌
         * 기본 기능이므로 [SdkExtension]에 포함하지 않고 항상 사용한다.
         * 마스크 착용 검사(`AttributeExtension.CheckMask`)는 촬영 가이드에 필요하므로 필수로 둔다.
         */
        val REQUIRED_EXTENSIONS = setOf(SdkExtension.ATTRIBUTE)
    }
}

/**
 * FaceSDK가 제공하는 확장 모듈. Guide 3.3~3.5절의 확장 이름과 1:1로 대응한다.
 *
 * | [SdkExtension] | FaceSDK Java API |
 * |---|---|
 * | [FEATURE] | `FaceSDK.GetFeatureExtension()` → `FeatureExtension` |
 * | [ATTRIBUTE] | `FaceSDK.GetAttributeExtension()` → `AttributeExtension` |
 * | [ANTISPOOFING] | `FaceSDK.GetAntispoofingExtension()` → `AntispoofingExtension` |
 *
 * Guide: "각 확장 인터페이스는 별도로 허용된 라이선스 하에서만 정상적으로 동작한다.
 * 확장 인터페이스를 사용하려면 해당 확장 모듈을 활성화 (Enable) 한 후 사용하여야 한다."
 */
enum class SdkExtension {
    FEATURE,
    ATTRIBUTE,
    ANTISPOOFING,
}

enum class WarmupMode {
    NONE,
    DETECTION,
    ENABLED_EXTENSIONS,
}

/**
 * `SetMaxDetectableCount` / `SetDetectableSize` / `SetDetectingInterval`에 전달할 값.
 *
 * | 필드 | FaceSDK Java API | `ALCFaceSDK` 대응 필드 |
 * |---|---|---|
 * | [maxDetectableCount] | `SetMaxDetectableCount(int count)` | `detectableCount`(2) |
 * | [minDetectableSize] | `SetDetectableSize(float min_size, float max_size)`의 `min_size` | `detectableSizeMin`(12.0) |
 * | [maxDetectableSize] | 같은 함수의 `max_size`. `-1.0`이면 제한 없음 | `detectableSizeMax`(-1.0) |
 * | [detectingInterval] | `SetDetectingInterval(int interval)` | (설정하지 않음) |
 *
 * [maxDetectableCount]만 `ALCFaceSDK`와 다르다. `ALCFaceSDK`는 얼굴이 2명 이상일 때
 * `ALCFaceResult.errMultipleFaces`를 낼 수 있도록 2로 두지만, 그 판정은 active liveness 경로에서만
 * 사용하고 Lite sample의 `extractDetectionResult`는 항상 첫 번째 얼굴만 본다.
 * 이 sample도 첫 번째 얼굴만 사용하므로 불필요한 추론을 줄이기 위해 1을 기본값으로 둔다.
 */
data class DetectionConfig(
    val maxDetectableCount: Int = 1,
    val minDetectableSize: Float = DEFAULT_MIN_DETECTABLE_SIZE,
    val maxDetectableSize: Float = UNLIMITED_DETECTABLE_SIZE,
    val detectingInterval: Int = 1,
) {
    companion object {
        /** Guide: "지정하지 않을 경우, 최소 크기는 12 픽셀". */
        const val DEFAULT_MIN_DETECTABLE_SIZE = 12f

        /** Guide: "-1.0을 지정하면 제한 없이 검출된다." */
        const val UNLIMITED_DETECTABLE_SIZE = -1f
    }
}

/**
 * SDK가 반환한 confidence를 통과/실패로 해석하는 기준값.
 *
 * 이름과 기본값은 `ALCFaceSDK`의 public threshold 필드를 그대로 옮긴 것이다.
 * Lite Guide: "각 Threshold 는 특이사항이 없는 한 SDK 내에 설정된 기본값을 사용하는것을 권장한다."
 *
 * | 필드 | `ALCFaceSDK` 필드 | Range | Default |
 * |---|---|---|---|
 * | [livenessThreshold] | `livenessThreshold` | 0.0~1.0 | 0.8808 |
 * | [faceQualityThreshold] | `imageQualityThreshold` | 0.0~100.0 | 63.96 |
 * | [antispoofingFaceQualityThreshold] | `antispoofingFaceQualityThreshold` | 0.0~1.0 | 0.5648 |
 * | [faceMaskThreshold] | `maskThreshold` | 0.0~1.0 | 0.5 |
 * | [landmarkThreshold] | `landmarkThreshold` | 0.0~1.0 | 0.9 |
 * | [faceMatchThreshold] | `ALCFaceAuth.FACE_MATCHING_THRESHOLD` | 0.0~1.0 | 0.3338 |
 *
 * threshold는 모델 버전에 종속적이다. `ALCFaceSDK`는 `startSDK(assetBaseUrl, hasLiveness)`로
 * 모델을 원격에서 받을 때 asset 서버의 응답(`bestShot.aq/q/l/m`, `liveness.n`)으로 위 값을 덮어쓴다.
 * 이 sample은 모델을 asset에 동봉하므로 덮어쓸 경로가 없고, 모델을 교체하면 값을 직접 갱신해야 한다.
 */
data class PolicyConfig(
    val validationProfile: ValidationProfile = ValidationProfile.GENERAL,
    val customValidationRules: FaceValidationRules = GENERAL_VALIDATION_RULES,
    /**
     * on-device liveness(Client Mode) 전용 기준값. `ALCFaceSDK.livenessThreshold`와 같은 `0.8808f`다.
     *
     * Server Mode에는 쓰이지 않는다. Face Server는 다른 모델로 판정하므로 기준값도 다르고,
     * 응답의 `threshold_info.auto_approve.min`과 `is_live`를 그대로 사용한다.
     * 앱이 임의의 값으로 서버 판정을 다시 매기면 서버와 결론이 갈릴 수 있다.
     */
    val livenessThreshold: Float = 0.8808f,
    val faceQualityThreshold: Float = 63.96f,
    val antispoofingFaceQualityThreshold: Float = 0.5648f,
    val faceMaskThreshold: Float = 0.5f,
    val landmarkThreshold: Float = 0.9f,
    /**
     * 같은 사람으로 볼 최대 특징 거리. `FeatureExtension.ComputeDistance`의 결과와 비교한다.
     *
     * 다른 threshold와 **부등호 방향이 반대**다. 나머지는 값이 클수록 통과지만
     * 이 값은 거리이므로 작을수록 통과다. 값을 올리면 다른 사람도 통과하기 쉬워진다.
     *
     * 기본값은 wrapper의 얼굴 대 얼굴 1:1 인증 기준(`ALCFaceAuth.FACE_MATCHING_THRESHOLD`)이다.
     * 신분증 사진처럼 화질이 다른 입력을 비교한다면 wrapper는 더 엄격한 값을 쓴다
     * (`ALCIDAuth.FACE_MATCHING_DISTANCE` = 0.26).
     */
    val faceMatchThreshold: Float = 0.3338f,
)

/**
 * `ALCFaceValidationConfig`의 config type에 대응하는 검사 preset.
 *
 * | [ValidationProfile] | `ALCFaceValidationConfig` |
 * |---|---|
 * | [DISABLED] | `DISABLE`(0) |
 * | [GENERAL] | `GENERAL`(1) |
 * | [FINANCE] | `FINANCE`(2) |
 * | [ENTRANCE] | `ENTERANCE`(3) |
 * | [CUSTOM] | `new ALCFaceValidationConfig()` 후 필드 직접 대입 |
 *
 * AAR의 상수 이름은 `ENTERANCE`로 오타가 있으나, Lite Guide 본문과 이 sample은 `entrance` 철자를 쓴다.
 */
enum class ValidationProfile {
    DISABLED,
    GENERAL,
    FINANCE,
    ENTRANCE,
    CUSTOM,
}

/**
 * `Pose`(yaw/pitch/roll)와 `Box`(x/y/width/height)로 계산하는 검사 기준.
 * 각 필드는 `ALCFaceValidationConfig`의 필드와 1:1로 대응한다.
 *
 * | 필드 | `ALCFaceValidationConfig` |
 * |---|---|
 * | [pitchMin] | `VALID_PITCH_NEGATIVE_DEGREE` |
 * | [pitchMax] | `VALID_PITCH_POSITIVE_DEGREE` |
 * | [yawMax] | `VALID_YAW_DEGREE` |
 * | [rollMax] | `VALID_ROLL_DEGREE` |
 * | [faceWidthMinRate] | `VALID_FACE_SIZE_MIN_RATE` |
 * | [faceWidthMaxRate] | `VALID_FACE_SIZE_MAX_RATE` |
 * | [faceHeightMaxRate] | `VALID_FACE_SIZE_HEIGHT_MAX_RATE` |
 * | [facePositionWidthRate] | `VALID_FACE_POSITION_WIDTH_RATE` |
 * | [facePositionHeightRate] | `VALID_FACE_POSITION_HEIGHT_RATE` |
 *
 * 모든 필드는 `0`이면 해당 검사를 하지 않는다. `ALCFaceSDK.checkValidYaw` 등이
 * `degree == 0 || ...` 형태로 구현되어 있는 것과 같은 규칙이다.
 *
 * [facePositionWidthRate], [facePositionHeightRate]의 허용 오차는 `이미지 크기 / rate`로 계산하므로
 * 값이 클수록 중앙 정렬 기준이 엄격해진다.
 */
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

/** `ALCFaceValidationConfig.setByType(GENERAL)`. */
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

/** `ALCFaceValidationConfig.setByType(FINANCE)`. Lite sample이 촬영 화면에서 사용하는 preset이다. */
val FINANCE_VALIDATION_RULES = FaceValidationRules(
    pitchMin = -10f,
    pitchMax = 20f,
    yawMax = 10f,
    rollMax = 10f,
    faceWidthMinRate = 0.4f,
    faceWidthMaxRate = 0.6f,
    faceHeightMaxRate = 0.44f,
    facePositionWidthRate = 15f,
    facePositionHeightRate = 25f,
)

/** `ALCFaceValidationConfig.setByType(ENTERANCE)`. 크기 하한과 중앙 정렬을 모두 검사하지 않는다. */
val ENTRANCE_VALIDATION_RULES = FaceValidationRules(
    pitchMin = -10f,
    pitchMax = 20f,
    yawMax = 20f,
    rollMax = 20f,
    faceWidthMinRate = 0f,
    faceWidthMaxRate = 0.6f,
    faceHeightMaxRate = 0f,
    facePositionWidthRate = 0f,
    facePositionHeightRate = 0f,
)

fun PolicyConfig.effectiveValidationRules(): FaceValidationRules? = when (validationProfile) {
    ValidationProfile.DISABLED -> null
    ValidationProfile.GENERAL -> GENERAL_VALIDATION_RULES
    ValidationProfile.FINANCE -> FINANCE_VALIDATION_RULES
    ValidationProfile.ENTRANCE -> ENTRANCE_VALIDATION_RULES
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
        if (!config.enabledExtensions.containsAll(SdkConfig.REQUIRED_EXTENSIONS)) {
            add(ConfigViolation("enabledExtensions", "ATTRIBUTE extension은 필수입니다."))
        }
        if (config.detection.maxDetectableCount !in 1..20) {
            add(ConfigViolation("detection.maxDetectableCount", "1~20 범위여야 합니다."))
        }
        if (config.detection.minDetectableSize <= 0f) {
            add(ConfigViolation("detection.minDetectableSize", "0보다 커야 합니다."))
        }
        val maxSize = config.detection.maxDetectableSize
        if (maxSize != DetectionConfig.UNLIMITED_DETECTABLE_SIZE && maxSize < config.detection.minDetectableSize) {
            add(
                ConfigViolation(
                    "detection.maxDetectableSize",
                    "-1(제한 없음) 또는 minDetectableSize 이상이어야 합니다.",
                ),
            )
        }
        if (config.detection.detectingInterval !in 1..60) {
            add(ConfigViolation("detection.detectingInterval", "1~60 범위여야 합니다."))
        }
        validateProbability("policy.livenessThreshold", config.policy.livenessThreshold)
        validateProbability("policy.antispoofingFaceQualityThreshold", config.policy.antispoofingFaceQualityThreshold)
        validateProbability("policy.faceMaskThreshold", config.policy.faceMaskThreshold)
        validateProbability("policy.landmarkThreshold", config.policy.landmarkThreshold)
        validateProbability("policy.faceMatchThreshold", config.policy.faceMatchThreshold)
        val faceQuality = config.policy.faceQualityThreshold
        if (!faceQuality.isFinite() || faceQuality !in 0f..100f) {
            add(ConfigViolation("policy.faceQualityThreshold", "0.0~100.0 범위여야 합니다."))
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

    /** 각 값의 `0`은 "검사하지 않음"을 뜻하므로 범위 검사에서 제외한다. */
    private fun MutableList<ConfigViolation>.validateCustomRules(rules: FaceValidationRules) {
        if (!rules.pitchMin.isFinite() || rules.pitchMin > 0f) {
            add(ConfigViolation("policy.customValidationRules.pitchMin", "0(미사용) 이하의 유한한 값이어야 합니다."))
        }
        if (!rules.pitchMax.isFinite() || rules.pitchMax < 0f) {
            add(ConfigViolation("policy.customValidationRules.pitchMax", "0(미사용) 이상의 유한한 값이어야 합니다."))
        }
        if (!rules.yawMax.isFinite() || (rules.yawMax != 0f && rules.yawMax !in 0.1f..90f)) {
            add(ConfigViolation("policy.customValidationRules.yawMax", "0(미사용) 또는 0.1~90 범위여야 합니다."))
        }
        if (!rules.rollMax.isFinite() || (rules.rollMax != 0f && rules.rollMax !in 0.1f..90f)) {
            add(ConfigViolation("policy.customValidationRules.rollMax", "0(미사용) 또는 0.1~90 범위여야 합니다."))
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
