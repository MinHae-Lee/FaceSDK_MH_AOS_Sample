package com.alchera.facesdk.device.camera

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 벌크 복사가 픽셀 단위 복사와 완전히 같은 결과를 내는지 확인한다.
 *
 * 이 최적화는 결과가 조금만 어긋나도 영상이 미묘하게 깨져 검출률만 떨어뜨리고 원인을 찾기 어렵다.
 * 그래서 기존 구현을 [reference]로 남겨 두고 byte 단위로 비교한다.
 */
class Nv21PlaneCopyTest {
    @Test
    fun contiguousPlaneMatchesReference() {
        assertMatchesReference(width = 8, height = 4, rowStride = 8, pixelStride = 1, destinationPixelStride = 1)
    }

    /** rowStride에 padding이 붙는 장비가 흔하다. 행마다 건너뛰어야 한다. */
    @Test
    fun paddedRowStrideMatchesReference() {
        assertMatchesReference(width = 6, height = 5, rowStride = 10, pixelStride = 1, destinationPixelStride = 1)
    }

    /** semi-planar chroma. source와 destination이 모두 2칸씩 건너뛴다. */
    @Test
    fun interleavedChromaMatchesReference() {
        assertMatchesReference(width = 4, height = 3, rowStride = 9, pixelStride = 2, destinationPixelStride = 2)
    }

    /** planar chroma. source는 연속이지만 destination은 NV21이라 2칸씩 건너뛴다. */
    @Test
    fun planarChromaMatchesReference() {
        assertMatchesReference(width = 4, height = 3, rowStride = 4, pixelStride = 1, destinationPixelStride = 2)
    }

    @Test
    fun cropOffsetMatchesReference() {
        assertMatchesReference(
            width = 4,
            height = 2,
            rowStride = 12,
            pixelStride = 2,
            destinationPixelStride = 2,
            cropLeft = 2,
            cropTop = 1,
        )
    }

    @Test
    fun scratchSizeCoversTheLastPixelWithoutTrailingPadding() {
        assertEquals(0, requiredScratchSize(width = 0, pixelStride = 2))
        assertEquals(1, requiredScratchSize(width = 1, pixelStride = 4))
        assertEquals(7, requiredScratchSize(width = 4, pixelStride = 2))
    }

    /** buffer의 position을 건드리면 다음 plane 복사가 어긋나므로 원본은 그대로여야 한다. */
    @Test
    fun doesNotDisturbTheSourceBufferPosition() {
        val source = buffer(rowStride = 8, height = 4)
        source.position(3)

        copyPlaneToNv21(
            source = source,
            rowStride = 8,
            pixelStride = 1,
            cropLeft = 0,
            cropTop = 0,
            width = 8,
            height = 4,
            destination = ByteArray(32),
            destinationOffset = 0,
            destinationPixelStride = 1,
            rowScratch = ByteArray(8),
        )

        assertEquals(3, source.position())
    }

    private fun assertMatchesReference(
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
        destinationPixelStride: Int,
        cropLeft: Int = 0,
        cropTop: Int = 0,
    ) {
        val totalRows = cropTop + height
        val source = buffer(rowStride, totalRows)
        val destinationSize = 3 + width * height * destinationPixelStride
        val expected = ByteArray(destinationSize)
        val actual = ByteArray(destinationSize)

        reference(
            source, rowStride, pixelStride, cropLeft, cropTop, width, height,
            expected, destinationOffset = 3, destinationPixelStride,
        )
        copyPlaneToNv21(
            source = source,
            rowStride = rowStride,
            pixelStride = pixelStride,
            cropLeft = cropLeft,
            cropTop = cropTop,
            width = width,
            height = height,
            destination = actual,
            destinationOffset = 3,
            destinationPixelStride = destinationPixelStride,
            rowScratch = ByteArray(requiredScratchSize(width, pixelStride)),
        )

        assertArrayEquals(expected, actual)
    }

    /** 최적화 이전 구현. 픽셀마다 buffer를 읽는다. */
    private fun reference(
        source: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        cropLeft: Int,
        cropTop: Int,
        width: Int,
        height: Int,
        destination: ByteArray,
        destinationOffset: Int,
        destinationPixelStride: Int,
    ) {
        val reader = source.duplicate()
        var destinationIndex = destinationOffset
        for (row in 0 until height) {
            val rowStart = (cropTop + row) * rowStride + cropLeft * pixelStride
            for (column in 0 until width) {
                destination[destinationIndex] = reader.get(rowStart + column * pixelStride)
                destinationIndex += destinationPixelStride
            }
        }
    }

    private fun buffer(rowStride: Int, height: Int): ByteBuffer {
        val bytes = ByteArray(rowStride * height) { (it * 7 + 11).toByte() }
        return ByteBuffer.wrap(bytes)
    }
}
