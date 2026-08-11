package com.alchera.facesdk.device.core

/**
 * 화면 preview와 SDK 입력에 같은 방향을 적용하기 위한 단일 회전 모델.
 *
 * 두 경로가 각자 회전을 계산하면 반드시 어긋난다. 회전과 좌우반전은 교환법칙이 성립하지 않는데,
 * 두 경로의 적용 순서가 다르기 때문이다.
 *
 * | 경로 | 순서 |
 * |---|---|
 * | SDK (`GetInputImageFromNV21Buffer`) | 회전 후 반전 (`direction`으로 회전 → `flipHorizontal`) |
 * | 화면 (`PreviewView` + `graphicsLayer`) | 반전 후 회전 (`PreviewView`가 전면 camera를 먼저 반전) |
 *
 * 좌우반전은 회전의 방향을 뒤집으므로(`R(t)∘M == M∘R(-t)`), 두 경로에 같은 값을 넣으면
 * 화면은 `base - t`, SDK는 `base + t`가 되어 `t = 90`에서 정확히 180도 어긋난다.
 * 그래서 [viewRotationDegrees]는 [mirrored]일 때 부호를 뒤집어 두 경로의 최종 방향을 맞춘다.
 *
 * @param baseRotationDegrees CameraX가 계산한 `ImageProxy.imageInfo.rotationDegrees`.
 *  `PreviewView`도 같은 기준각을 자체 변환에 적용하므로, `Preview`와 `ImageAnalysis`의
 *  `targetRotation`이 항상 같아야 이 모델이 성립한다.
 * @param userRotationDegrees 자동 보정 또는 `↻` 버튼이 정한 추가 보정각(시계 방향).
 * @param mirrored 전면 camera 여부. SDK의 `flipHorizontal`이자 `PreviewView`가 자동으로 적용하는 반전이다.
 */
data class FrameOrientation(
    val baseRotationDegrees: Int = 0,
    val userRotationDegrees: Int = 0,
    val mirrored: Boolean = true,
) {
    init {
        require(baseRotationDegrees % QUARTER_TURN == 0) {
            "baseRotationDegrees는 90도 단위여야 합니다: $baseRotationDegrees"
        }
        require(userRotationDegrees % QUARTER_TURN == 0) {
            "userRotationDegrees는 90도 단위여야 합니다: $userRotationDegrees"
        }
    }

    /**
     * SDK에 넘길 회전각. `GetInputImageFromNV21Buffer`의 `direction`은 이 값을 90으로 나눈 것이다.
     * NV21 buffer 자체는 회전시키지 않으므로 추가 복사 비용이 없다.
     */
    val sdkRotationDegrees: Int
        get() = normalize(baseRotationDegrees + userRotationDegrees)

    /**
     * `PreviewView` 위에 추가로 적용할 화면 회전각.
     *
     * `PreviewView`는 [baseRotationDegrees]와 반전을 이미 적용한 영상을 그리므로, 여기서는
     * [userRotationDegrees]만 더한다. 단 그 영상은 이미 반전된 상태라 회전 방향이 반대다.
     */
    val viewRotationDegrees: Int
        get() = normalize(if (mirrored) -userRotationDegrees else userRotationDegrees)

    /** `↻` 버튼 한 번에 해당하는 다음 보정각. */
    fun rotated(): FrameOrientation =
        copy(userRotationDegrees = normalize(userRotationDegrees + QUARTER_TURN))

    fun withBase(degrees: Int): FrameOrientation = copy(baseRotationDegrees = normalize(degrees))

    fun withUser(degrees: Int): FrameOrientation = copy(userRotationDegrees = normalize(degrees))

    /** 진단 log와 화면 표시에 함께 쓰는 한 줄 요약. */
    fun describe(): String =
        "base=$baseRotationDegrees user=$userRotationDegrees view=$viewRotationDegrees" +
            " sdk=$sdkRotationDegrees mirrored=$mirrored"

    companion object {
        const val QUARTER_TURN = 90

        /** 자동 보정이 시도하는 후보. 순서는 log를 읽기 쉽게 하기 위한 것이고 판정에는 영향이 없다. */
        val CANDIDATE_USER_ROTATIONS = listOf(0, 90, 180, 270)

        fun normalize(degrees: Int): Int = ((degrees % 360) + 360) % 360
    }
}
