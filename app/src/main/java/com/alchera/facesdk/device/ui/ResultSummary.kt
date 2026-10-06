package com.alchera.facesdk.device.ui

import com.alchera.facesdk.device.core.DetectionReport
import com.alchera.facesdk.device.core.FaceResultCode
import com.alchera.facesdk.device.core.FaceResultEvaluator
import kotlin.math.roundToInt

/*
 * 고객에게 먼저 보여 줄 요약. 원시 수치는 "자세히 보기"에 그대로 남고, 여기서는 판정을 읽기만 한다.
 *
 * Compose 바깥에 두어 문구와 우선순위를 단위 테스트로 고정한다. 판정 기준을 새로 만들지 않고
 * [DeviceSampleUiState.isClientAuthenticated] · [ServerVerification.isAuthenticated]를 그대로 쓴다.
 */

internal enum class Verdict { PASS, FAIL, PENDING }

/** @property passed 통과면 true, 미달이면 false, 판정에 쓰이지 않았으면 null. */
internal data class SummaryTileData(val label: String, val value: String, val passed: Boolean?)

internal data class ResultSummary(
    val verdict: Verdict,
    val title: String,
    /** 실패 이유 한 문장. 통과·판정 중에는 다음에 할 일이나 null. */
    val reason: String?,
    val tiles: List<SummaryTileData>,
) {
    companion object {
        const val TITLE_PASS = "본인 확인 완료"
        const val TITLE_FAIL = "본인 확인 실패"
        const val TITLE_PENDING = "판정 중입니다"

        const val REASON_NOT_LIVE = "실제 얼굴로 확인되지 않았습니다"
        const val REASON_NOT_MATCH = "기준 사진과 다른 사람으로 판단했습니다"
        const val REASON_NOT_ENOUGH = "촬영이 충분하지 않습니다"
        const val REASON_SERVER_FAILED = "서버 판정을 받지 못했습니다"
        const val REASON_PENDING = "수집한 장면으로 결과를 계산하고 있습니다"

        fun from(state: DeviceSampleUiState): ResultSummary {
            val tiles = tilesOf(state)
            val server = state.server
            val pending = state.isFinalizingCapture || (state.mode == SampleMode.SERVER && server.isRunning)
            if (pending) return ResultSummary(Verdict.PENDING, TITLE_PENDING, REASON_PENDING, tiles)

            val passed = if (state.mode == SampleMode.SERVER) server.isAuthenticated else state.isClientAuthenticated
            if (passed) return ResultSummary(Verdict.PASS, TITLE_PASS, null, tiles)
            return ResultSummary(Verdict.FAIL, TITLE_FAIL, failureReason(state), tiles)
        }

        /**
         * 실패 이유는 하나만 고른다. 여러 개를 나열하면 고객은 무엇부터 고칠지 모른다.
         * 위조 의심이 다른 사람보다 앞선다. 사진·화면 재촬영이면 비교 결과도 믿을 수 없기 때문이다.
         */
        private fun failureReason(state: DeviceSampleUiState): String {
            val server = state.server
            if (state.mode == SampleMode.SERVER) {
                return when {
                    server.liveness?.isLive == false -> REASON_NOT_LIVE
                    server.compare?.isMatch == false -> REASON_NOT_MATCH
                    server.compareError != null || server.livenessError != null || server.inputError != null ->
                        REASON_SERVER_FAILED
                    state.capturedFrameCount == 0 -> REASON_NOT_ENOUGH
                    else -> guide(state)
                }
            }
            return when {
                state.lastLiveness?.isValid == false -> REASON_NOT_LIVE
                state.faceMatch?.isMatch == false -> REASON_NOT_MATCH
                state.capturedFrameCount == 0 -> REASON_NOT_ENOUGH
                else -> guide(state)
            }
        }

        private fun guide(state: DeviceSampleUiState): String =
            FaceResultEvaluator.guideMessage(state.resultCode ?: FaceResultCode.ERR_NO_FACE)

        /** 쓰지 않은 검사는 타일을 만들지 않는다. "-" 칸이 늘면 그 자체가 다시 verbose해진다. */
        private fun tilesOf(state: DeviceSampleUiState): List<SummaryTileData> = buildList {
            if (state.mode == SampleMode.SERVER) {
                state.server.compare?.let {
                    add(SummaryTileData(TILE_MATCH, percent(it.similarityConfidence), it.isMatch))
                }
                state.server.liveness?.let { add(SummaryTileData(TILE_LIVE, liveText(it.isLive), it.isLive)) }
            } else {
                // distance는 작을수록 통과라 고객이 거꾸로 읽는다. 같은 사람일 확률로 바꿔 보여 준다.
                state.faceMatch?.let { add(SummaryTileData(TILE_MATCH, percent(it.confidence), it.isMatch)) }
                state.lastLiveness?.let { add(SummaryTileData(TILE_LIVE, liveText(it.isValid), it.isValid)) }
            }
            state.report?.faceQuality?.let {
                add(SummaryTileData(TILE_QUALITY, if (it.isValid) "양호" else "미흡", it.isValid))
            }
        }

        const val TILE_MATCH = "얼굴 일치"
        const val TILE_LIVE = "실제 얼굴"
        const val TILE_QUALITY = "얼굴 품질"

        private fun percent(value: Float): String = "${(value.coerceIn(0f, 1f) * 100).roundToInt()}%"

        private fun liveText(isLive: Boolean): String = if (isLive) "확인됨" else "의심"
    }
}

/**
 * 촬영 중 패널에 띄우는 세 가지 확인 항목. 원시 수치 대신 무엇을 고칠지만 알려 준다.
 * 각 값은 통과 true, 미달 false, 판정할 수 없으면(얼굴 없음·검사 꺼짐) null이다.
 */
internal data class CaptureChecks(val position: Boolean?, val pose: Boolean?, val quality: Boolean?) {
    companion object {
        fun from(report: DetectionReport?): CaptureChecks {
            if (report?.faces.isNullOrEmpty()) return CaptureChecks(null, null, null)
            val info = report?.validation?.info
            val qualities = listOfNotNull(
                report?.faceQuality?.isValid,
                report?.antispoofingFaceQuality?.isValid,
                report?.landmark?.isValid,
                report?.mask?.isMasked?.not(),
            )
            return CaptureChecks(
                position = info?.let { it.isValidSizeMin && it.isValidSizeMax && it.isValidPosition },
                pose = info?.let { it.isValidYaw && it.isValidPitchOver && it.isValidPitchUnder && it.isValidRoll },
                quality = qualities.takeIf { it.isNotEmpty() }?.all { it },
            )
        }
    }
}
