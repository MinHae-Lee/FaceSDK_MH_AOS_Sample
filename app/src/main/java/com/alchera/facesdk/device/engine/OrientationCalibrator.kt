package com.alchera.facesdk.device.engine

import com.alchera.facesdk.device.core.DetectedFace
import com.alchera.facesdk.device.core.EngineResult
import com.alchera.facesdk.device.core.FaceFrame
import com.alchera.facesdk.device.core.FrameOrientation
import com.alchera.facesdk.device.diagnostics.logInfo
import com.alchera.facesdk.device.diagnostics.logWarn

/**
 * 검출기가 직접 화면 방향을 고르게 한다.
 *
 * IoT 장비는 sensor 장착 각도와 화면 기본 방향이 제각각이라 `ImageProxy.imageInfo.rotationDegrees`만으로는
 * 올바른 방향을 알 수 없다. 대신 같은 frame을 네 방향으로 돌려 검출을 시도하고, 얼굴이 가장 잘 잡히는
 * 방향을 고른다. 얼굴 검출기는 누운 얼굴에 거의 반응하지 않으므로 이 신호만으로 방향이 갈린다.
 *
 * 한 frame당 [FrameOrientation.CANDIDATE_USER_ROTATIONS] 수만큼 추론하므로 비용이 크지만,
 * 결과를 저장해 두면 장비마다 한 번만 치르는 비용이다.
 */
class OrientationCalibrator(private val owner: FaceEngineOwner) {
    private val scores = mutableMapOf<Int, CandidateScore>()
    private var analyzedFrames = 0

    fun reset() {
        scores.clear()
        analyzedFrames = 0
    }

    /**
     * frame 한 장으로 모든 후보를 시도한다.
     *
     * @param frame `userRotationDegrees`가 적용되지 않은, 기준각만 반영한 frame.
     *  NV21 buffer는 후보끼리 공유하고 `rotationDegrees`만 바꿔 넣는다.
     */
    suspend fun offer(frame: FaceFrame, base: FrameOrientation): CalibrationOutcome {
        analyzedFrames++
        for (candidate in FrameOrientation.CANDIDATE_USER_ROTATIONS) {
            val orientation = base.withUser(candidate)
            val probed = owner.probeFaces(frame.copy(rotationDegrees = orientation.sdkRotationDegrees))
            if (probed is EngineResult.Failure) {
                logWarn("방향 보정 검출 실패 user=$candidate ${probed.error.message}")
                continue
            }
            val faces = (probed as EngineResult.Success).value
            if (faces.isEmpty()) continue
            scores[candidate] = scores.getOrElse(candidate) { CandidateScore() }.plus(faces)
        }

        val best = bestCandidate(scores)
        if (best != null && scores.getValue(best).hits >= REQUIRED_HITS) {
            logInfo("방향 자동 보정 완료 user=$best ${describeScores(scores)}")
            return CalibrationOutcome.Decided(best)
        }
        if (analyzedFrames >= MAX_FRAMES) {
            if (best != null) {
                logInfo("방향 자동 보정 종료(기준 미달) user=$best ${describeScores(scores)}")
                return CalibrationOutcome.Decided(best)
            }
            logWarn("방향 자동 보정 실패. ${analyzedFrames}장에서 어느 방향으로도 얼굴을 찾지 못했습니다.")
            return CalibrationOutcome.Failed
        }
        return CalibrationOutcome.NeedMoreFrames(analyzedFrames, MAX_FRAMES)
    }

    /** 후보별 누적 점수. 검출 횟수가 1순위이고, 같으면 얼굴이 크게 잡힌 쪽을 고른다. */
    data class CandidateScore(val hits: Int = 0, val areaSum: Float = 0f) {
        fun plus(faces: List<DetectedFace>): CandidateScore {
            val largest = faces.maxOf { it.box.width * it.box.height }
            return CandidateScore(hits + 1, areaSum + largest)
        }
    }

    sealed interface CalibrationOutcome {
        data class NeedMoreFrames(val analyzed: Int, val required: Int) : CalibrationOutcome

        data class Decided(val userRotationDegrees: Int) : CalibrationOutcome

        data object Failed : CalibrationOutcome
    }

    companion object {
        /** 이 횟수만큼 검출되면 더 볼 것 없이 확정한다. */
        const val REQUIRED_HITS = 5

        /** 이 장수 안에 결론이 나지 않으면 그때까지의 최선을 쓰거나 수동 보정을 안내한다. */
        const val MAX_FRAMES = 30

        /**
         * 검출 횟수가 많은 후보를 고르고, 동점이면 얼굴 면적 합이 큰 쪽을 고른다.
         * 아무 후보도 검출하지 못했으면 null이다.
         */
        fun bestCandidate(scores: Map<Int, CandidateScore>): Int? = scores.entries
            .filter { it.value.hits > 0 }
            .maxWithOrNull(
                compareBy<Map.Entry<Int, CandidateScore>> { it.value.hits }
                    .thenBy { it.value.areaSum },
            )
            ?.key

        fun describeScores(scores: Map<Int, CandidateScore>): String =
            FrameOrientation.CANDIDATE_USER_ROTATIONS.joinToString(" ") { candidate ->
                "$candidate=${scores[candidate]?.hits ?: 0}"
            }
    }
}
