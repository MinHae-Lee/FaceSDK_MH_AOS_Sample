package com.alchera.facesdk.device.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FaceServerRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var config: FaceServerConfig
    private lateinit var repository: FaceServerRepository

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        config = FaceServerConfig(baseUrl = server.url("/").toString())
        repository = FaceServerRepository(ioDispatcher = Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `compare sends plain multipart parts without encrypt mode`() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "similarity_confidence": 0.98,
                  "match_result": 1,
                  "return_msg": { "return_code": "SUCC-0000", "return_msg": "success" },
                  "threshold_info": { "auto_approve": { "min": 0.75 } }
                }
                """.trimIndent(),
            ),
        )

        val result = repository.compare(config, byteArrayOf(1, 2, 3), byteArrayOf(4, 5, 6))

        val request = server.takeRequest()
        assertEquals("/${FaceServerContract.COMPARE_PATH}", request.path)
        val body = request.body.readUtf8()
        assertTrue(body.contains("""name="image_a""""))
        assertTrue(body.contains("""name="image_b""""))
        assertTrue(body.contains("""name="image_a_validate""""))
        assertTrue(body.contains("""name="image_b_validate""""))
        assertFalse(body.contains("encrypt_mode"))
        assertFalse(body.contains("encrypted_image"))

        val success = result as ServerResult.Success
        assertEquals(MatchResult.AUTO_APPROVE, success.value.matchResult)
        assertTrue(success.value.isMatch)
        assertEquals(0.75f, success.value.threshold)
    }

    /** 서버는 실패도 HTTP 200으로 내려주므로 `return_code`로 판정해야 한다. */
    @Test
    fun `compare maps failure return code to guide message`() = runTest {
        server.enqueue(
            jsonResponse(
                """{ "return_msg": { "return_code": "FAIL-B004", "return_msg": "mask" } }""",
            ),
        )

        val result = repository.compare(config, byteArrayOf(1), byteArrayOf(2))

        val failure = result as ServerResult.Failure
        assertEquals(ServerErrorKind.RETURN_CODE, failure.error.kind)
        assertEquals("FAIL-B004", failure.error.returnCode)
        assertEquals("마스크를 벗어 주세요.", failure.error.message)
    }

    @Test
    fun `liveness uploads zip with one entry per frame`() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "confidence": 0.99,
                  "is_live": true,
                  "return_msg": { "return_code": "SUCC-0000" },
                  "threshold_info": { "auto_approve": { "min": 0.9 } }
                }
                """.trimIndent(),
            ),
        )

        val frames = List(4) { byteArrayOf(it.toByte()) }
        val result = repository.livenessMultiFrame(config, frames)

        val request = server.takeRequest()
        assertEquals("/${FaceServerContract.LIVENESS_MULTIFRAME_PATH}", request.path)
        val body = request.body.readUtf8()
        assertTrue(body.contains("""name="images""""))
        assertTrue(body.contains("""filename="${FaceServerContract.LIVENESS_ZIP_FILE_NAME}""""))
        assertTrue(body.contains("""name="frame_counts""""))
        assertTrue(body.contains("4"))
        assertTrue(body.contains(FaceServerContract.FRAME_EXTENSION))
        assertFalse(body.contains("encrypt_mode"))

        val success = result as ServerResult.Success
        assertTrue(success.value.isLive)
        assertEquals(4, success.value.frameCount)
    }

    @Test
    fun `http error is reported with status`() = runTest {
        server.enqueue(MockResponse().setResponseCode(502))

        val failure = repository.compare(config, byteArrayOf(1), byteArrayOf(2)) as ServerResult.Failure

        assertEquals(ServerErrorKind.HTTP, failure.error.kind)
        assertEquals(502, failure.error.httpStatus)
    }

    @Test
    fun `malformed base url fails before any request`() = runTest {
        val failure = repository.compare(
            FaceServerConfig(baseUrl = "stg-face.useb.co.kr"),
            byteArrayOf(1),
            byteArrayOf(2),
        ) as ServerResult.Failure

        assertEquals(ServerErrorKind.NOT_CONFIGURED, failure.error.kind)
        assertEquals(0, server.requestCount)
    }

    /** URL을 비워두면 기본 주소를 사용한다. */
    @Test
    fun `blank base url falls back to the default`() {
        val blank = FaceServerConfig(baseUrl = "")

        assertTrue(blank.isConfigured)
        assertEquals(FaceServerContract.DEFAULT_BASE_URL, blank.resolvedBaseUrl)
        assertEquals(FaceServerContract.DEFAULT_BASE_URL, FaceServerConfig().resolvedBaseUrl)
    }

    @Test
    fun `empty frames are rejected locally`() = runTest {
        val failure = repository.livenessMultiFrame(config, emptyList()) as ServerResult.Failure

        assertEquals(ServerErrorKind.INVALID_INPUT, failure.error.kind)
        assertEquals(0, server.requestCount)
    }

    private fun jsonResponse(body: String) = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(body)
}
