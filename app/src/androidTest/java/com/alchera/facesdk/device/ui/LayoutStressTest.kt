package com.alchera.facesdk.device.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 좁은 폭·낮은 높이·큰 글씨에서 글자가 밀리거나 잘리지 않는지 확인한다.
 *
 * 실기마다 화면 크기가 다르므로 [DeviceConfigurationOverride]로 크기와 글자 배율을 강제한다.
 * 주의: `connectedAndroidTest`는 끝난 뒤 앱을 제거한다. COUNTER 활성화 파일 `2`도 함께 지워지므로
 * 활성화된 실기에서는 돌리지 말고 에뮬레이터에서 돌린다.
 */
@RunWith(AndroidJUnit4::class)
class LayoutStressTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun startButtonReachable_landscapePhone_largeFont() {
        render(DpSize(640.dp, 360.dp), fontScale = 2f) {
            StartContent(DeviceSampleUiState(), onOpenSettings = {}, onStart = {})
        }
        compose.onNodeWithText("시작하기").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun startButtonReachable_narrowPhone_largeFont() {
        render(DpSize(320.dp, 640.dp), fontScale = 2f) {
            StartContent(DeviceSampleUiState(), onOpenSettings = {}, onStart = {})
        }
        compose.onNodeWithText("시작하기").performScrollTo().assertIsDisplayed()
    }

    /** 이름표가 길어도 값이 한 글자 폭으로 눌리지 않는다. */
    @Test
    fun metricValueKeepsWidth_narrowPhone_largeFont() {
        render(DpSize(320.dp, 640.dp), fontScale = 2f) {
            Column { MetricRow("antispoofingFaceQualityThreshold", "0.5000") }
        }
        compose.onNodeWithText("0.5000").assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun verdictVisible_narrowPhone_largeFont() {
        val summary = ResultSummary(
            Verdict.FAIL,
            ResultSummary.TITLE_FAIL,
            ResultSummary.REASON_NOT_LIVE,
            listOf(
                SummaryTileData(ResultSummary.TILE_MATCH, "92%", true),
                SummaryTileData(ResultSummary.TILE_LIVE, "의심", false),
                SummaryTileData(ResultSummary.TILE_QUALITY, "양호", true),
            ),
        )
        render(DpSize(320.dp, 640.dp), fontScale = 2f) {
            Column {
                VerdictHeader(summary)
                SummaryTiles(summary.tiles)
            }
        }
        compose.onNodeWithText(ResultSummary.REASON_NOT_LIVE).assertIsDisplayed()
        compose.onNodeWithText("92%").assertWidthIsAtLeast(32.dp)
    }

    private fun render(size: DpSize, fontScale: Float, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(size) then DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                FaceSdkDeviceTheme(content)
            }
        }
    }
}
