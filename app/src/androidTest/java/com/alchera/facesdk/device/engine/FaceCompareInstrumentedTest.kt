package com.alchera.facesdk.device.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.alchera.facesdk.device.core.EngineObserver
import com.alchera.facesdk.device.core.EngineResult
import com.alchera.facesdk.device.core.PolicyConfig
import com.alchera.facesdk.device.core.SdkConfig
import com.alchera.facesdk.device.core.SdkExtension
import com.alchera.facesdk.device.core.SingleImageReport
import com.alchera.facesdk.device.core.WarmupMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * `ExtractFeature` + `ComputeDistance`를 실제 장비에서 확인한다.
 *
 * 얼굴 비교는 촬영을 끝까지 해야 화면에 나오므로, 카메라 앞에 사람이 없으면 수동으로 확인할 수 없다.
 * 여기서는 app에 이미 들어 있는 warm-up 얼굴 image를 써서 native 호출 경로만 따로 검증한다.
 * 같은 얼굴끼리 비교하면 거리가 0에 수렴해야 하므로, 기대값을 장비나 model에 의존하지 않고 정할 수 있다.
 *
 * 실행: `./gradlew :app:connectedDebugAndroidTest`
 */
@RunWith(AndroidJUnit4::class)
class FaceCompareInstrumentedTest {
    private lateinit var engine: AndroidFaceEngine

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        engine = AndroidFaceEngine(context)
        val config = SdkConfig(
            enabledExtensions = SdkConfig.REQUIRED_EXTENSIONS + SdkExtension.FEATURE,
            policy = PolicyConfig(),
            warmupMode = WarmupMode.NONE,
        )
        val result = engine.initialize(config, EngineObserver.None)
        assertTrue("SDK 초기화 실패: $result", result is EngineResult.Success)
    }

    @After
    fun tearDown() = runBlocking {
        engine.deinitialize()
        Unit
    }

    @Test
    fun 같은_얼굴을_비교하면_거리가_0에_수렴하고_동일인으로_판정한다() = runBlocking {
        val feature = referenceReport().feature
        assertNotNull("FEATURE를 켰는데 feature vector가 없습니다.", feature)

        val match = when (val result = engine.compareFeatures(feature!!, feature)) {
            is EngineResult.Success -> result.value
            is EngineResult.Failure -> throw AssertionError("비교 실패: ${result.error}")
        }

        // 같은 vector끼리의 거리이므로 model과 무관하게 0이어야 한다.
        assertEquals(0f, match.distance, 1e-4f)
        assertTrue("동일인으로 판정하지 못했습니다: $match", match.isMatch)
        assertEquals(1f, match.confidence, 1e-4f)
    }

    /** 추출이 결정적인지 본다. 같은 입력에서 매번 다른 vector가 나오면 비교 결과를 믿을 수 없다. */
    @Test
    fun 같은_이미지에서_두_번_추출한_특징은_동일하다() = runBlocking {
        val first = referenceReport().feature
        val second = referenceReport().feature
        assertNotNull(first)
        assertNotNull(second)

        val match = when (val result = engine.compareFeatures(first!!, second!!)) {
            is EngineResult.Success -> result.value
            is EngineResult.Failure -> throw AssertionError("비교 실패: ${result.error}")
        }
        assertEquals(0f, match.distance, 1e-4f)
    }

    @Test
    fun FEATURE를_끄면_비교하지_않고_설정_오류를_돌려준다() = runBlocking {
        val feature = referenceReport().feature
        assertNotNull(feature)

        // Enable된 extension은 SDK에 Disable이 없어 되돌릴 수 없으므로, config에서 빼는 것으로 확인한다.
        val withoutFeature = SdkConfig(
            enabledExtensions = SdkConfig.REQUIRED_EXTENSIONS,
            policy = PolicyConfig(),
            warmupMode = WarmupMode.NONE,
        )
        assertTrue(engine.reconfigure(withoutFeature) is EngineResult.Success)

        val result = engine.compareFeatures(feature!!, feature)
        assertTrue("FEATURE가 꺼졌는데 비교가 성공했습니다: $result", result is EngineResult.Failure)
    }

    private suspend fun referenceReport(): SingleImageReport {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val jpeg = context.assets.open(WARMUP_ASSET).use { it.readBytes() }
        return when (val result = engine.detectFaceInSingleImage(jpeg)) {
            is EngineResult.Success -> result.value
            is EngineResult.Failure -> throw AssertionError("기준 이미지 검출 실패: ${result.error}")
        }
    }

    private companion object {
        const val WARMUP_ASSET = "warmup/min_face.jpg"
    }
}
