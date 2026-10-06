package com.alchera.facesdk.device.ui

import com.alchera.facesdk.device.core.FaceMatch
import com.alchera.facesdk.device.core.ThresholdCheck
import com.alchera.facesdk.device.server.FaceCompareResult
import com.alchera.facesdk.device.server.LivenessMultiFrameResult
import com.alchera.facesdk.device.server.MatchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 결과 화면 요약의 판정·이유·타일을 고정한다.
 *
 * 요약은 원시 수치를 숨기므로, 여기서 이유가 틀리면 고객은 확인할 길이 없다.
 * 특히 위조 의심과 다른 사람이 함께 걸렸을 때 위조 의심이 먼저 나와야 한다.
 */
class ResultSummaryTest {
    @Test
    fun `살아 있고 동일인이면 통과하고 이유는 없다`() {
        val summary = ResultSummary.from(client(live = true, distance = 0.20f))
        assertEquals(Verdict.PASS, summary.verdict)
        assertEquals(ResultSummary.TITLE_PASS, summary.title)
        assertNull(summary.reason)
    }

    @Test
    fun `liveness와 match가 모두 실패하면 위조 의심을 이유로 든다`() {
        val summary = ResultSummary.from(client(live = false, distance = 0.40f))
        assertEquals(Verdict.FAIL, summary.verdict)
        assertEquals(ResultSummary.REASON_NOT_LIVE, summary.reason)
    }

    @Test
    fun `match만 실패하면 다른 사람을 이유로 든다`() {
        val summary = ResultSummary.from(client(live = true, distance = 0.40f))
        assertEquals(Verdict.FAIL, summary.verdict)
        assertEquals(ResultSummary.REASON_NOT_MATCH, summary.reason)
    }

    @Test
    fun `확정 중에는 실패가 아니라 판정 중이다`() {
        val summary = ResultSummary.from(client(live = true, distance = 0.20f).copy(isFinalizingCapture = true))
        assertEquals(Verdict.PENDING, summary.verdict)
    }

    @Test
    fun `Server Mode에서 compare가 미일치면 다른 사람을 이유로 든다`() {
        val state = DeviceSampleUiState(
            mode = SampleMode.SERVER,
            capturedFrameCount = 4,
            server = ServerVerification(
                compare = FaceCompareResult(0.42f, MatchResult.entries.first { !it.isMatch }, 0.75f),
                liveness = LivenessMultiFrameResult(0.99f, 0.5f, isLive = true, frameCount = 4),
            ),
        )
        val summary = ResultSummary.from(state)
        assertEquals(Verdict.FAIL, summary.verdict)
        assertEquals(ResultSummary.REASON_NOT_MATCH, summary.reason)
        assertEquals(SummaryTileData(ResultSummary.TILE_MATCH, "42%", passed = false), summary.tiles.first())
    }

    /** distance가 아니라 같은 사람일 확률을 정수 %로 보여야 한다. 소수점이 나오면 요약이 다시 verbose해진다. */
    @Test
    fun `얼굴 일치 타일은 소수점 없는 퍼센트다`() {
        val state = client(live = true, distance = 0.20f)
        val tile = ResultSummary.from(state).tiles.first { it.label == ResultSummary.TILE_MATCH }
        assertEquals(Regex("""\d{1,3}%""").matches(tile.value), true)
        assertEquals(true, tile.passed)
    }

    @Test
    fun `쓰지 않은 검사는 타일을 만들지 않는다`() {
        val summary = ResultSummary.from(client(live = true, distance = null))
        assertEquals(listOf(ResultSummary.TILE_LIVE), summary.tiles.map { it.label })
    }

    @Test
    fun `얼굴이 없으면 촬영 확인 항목은 모두 판정 불가다`() {
        assertEquals(CaptureChecks(null, null, null), CaptureChecks.from(null))
    }

    private fun client(live: Boolean, distance: Float?) = DeviceSampleUiState(
        mode = SampleMode.CLIENT,
        capturedFrameCount = 4,
        isFinalizingCapture = false,
        lastLiveness = ThresholdCheck.atLeast(if (live) 0.99f else 0.10f, 0.8808f),
        faceMatch = distance?.let { FaceMatch.of(it, THRESHOLD) },
    )

    private companion object {
        const val THRESHOLD = 0.3338f
    }
}
