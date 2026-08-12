package com.alchera.facesdk.device.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign

/**
 * `ComputeDistance`가 돌려준 거리를 "같은 사람일 확률"로 바꾼다.
 *
 * 거리 0.33은 고객에게 아무 의미가 없지만 확률은 읽을 수 있다. 화면에는 둘 다 보여주되
 * 판정 자체는 거리와 [PolicyConfig.faceMatchThreshold]로만 한다. 이 확률은 표시용이다.
 *
 * 환산식과 상수는 wrapper의 `ALCFaceAuth.extractConfidence`를 그대로 옮겼다.
 * 서로 다른 사람들의 거리 분포를 정규분포로 보고, 주어진 거리가 그 분포에서 나왔을 가능성이
 * 얼마나 낮은지를 확률로 쓴다. 거리가 [NEGATIVE_PAIR_MEAN]보다 충분히 작으면 1에 가까워진다.
 *
 * wrapper는 이 계산에 Apache commons-math의 `NormalDistribution`을 쓴다. 그 library 하나가
 * app 전체 code보다 크므로 여기서는 [standardNormalCdf]를 직접 둔다.
 */
internal object FaceMatchConfidence {
    /** 서로 다른 사람 쌍의 거리 분포. `ALCFaceAuth`의 `negative_pair_mean`. */
    private const val NEGATIVE_PAIR_MEAN = 0.482638
    private const val NEGATIVE_PAIR_STD = 0.0354395

    fun of(distance: Float): Float {
        val z = (distance - NEGATIVE_PAIR_MEAN) / NEGATIVE_PAIR_STD
        return (1.0 - standardNormalCdf(z)).toFloat().coerceIn(0f, 1f)
    }
}

/**
 * 표준정규분포의 누적분포함수 Φ(z).
 *
 * `erf`는 JDK에 없다. Abramowitz & Stegun 7.1.26 근사를 쓰며 최대 오차는 1.5e-7로,
 * 소수점 몇 자리를 보여주는 용도에는 충분하다.
 */
internal fun standardNormalCdf(z: Double): Double = 0.5 * (1.0 + erf(z / SQRT_2))

private const val SQRT_2 = 1.4142135623730951

private fun erf(x: Double): Double {
    // 근사식은 x >= 0에서만 성립한다. erf는 기함수이므로 부호를 따로 붙인다.
    val absX = abs(x)
    val t = 1.0 / (1.0 + 0.3275911 * absX)
    val poly = t * (
        0.254829592 + t * (
            -0.284496736 + t * (
                1.421413741 + t * (-1.453152027 + t * 1.061405429)
            )
        )
        )
    return sign(x) * (1.0 - poly * exp(-absX * absX))
}
