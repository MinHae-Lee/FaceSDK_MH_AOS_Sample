package com.alchera.facesdk.device.camera

import java.nio.Buffer
import java.nio.ByteBuffer

/**
 * `YUV_420_888` plane 하나를 NV21 배치에 맞춰 복사한다.
 *
 * 픽셀마다 [ByteBuffer.get]을 부르면 1280x720 frame 한 장에 약 138만 번의 buffer 접근이 생긴다.
 * IoT 장비의 CPU에서는 이것만으로 camera fps를 따라가지 못하므로, 행 단위로 한 번에 읽어
 * [ByteArray] 위에서 흩뿌린다. 같은 결과를 내면서 buffer 접근 횟수는 행 수만큼으로 줄어든다.
 *
 * @param rowScratch 행 하나를 담을 재사용 buffer. [requiredScratchSize] 이상이어야 한다.
 *  행 안에서 픽셀이 연속인 경우에는 쓰이지 않는다.
 */
internal fun copyPlaneToNv21(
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
    rowScratch: ByteArray,
) {
    if (width <= 0 || height <= 0) return
    val reader = source.duplicate()

    if (pixelStride == 1 && destinationPixelStride == 1) {
        if (rowStride == width && cropLeft == 0) {
            reader.seek(cropTop * rowStride)
            reader.get(destination, destinationOffset, width * height)
            return
        }
        var destinationIndex = destinationOffset
        for (row in 0 until height) {
            reader.seek((cropTop + row) * rowStride + cropLeft)
            reader.get(destination, destinationIndex, width)
            destinationIndex += width
        }
        return
    }

    val rowBytes = requiredScratchSize(width, pixelStride)
    require(rowScratch.size >= rowBytes) {
        "rowScratch가 ${rowBytes}byte보다 작습니다: ${rowScratch.size}"
    }
    var destinationIndex = destinationOffset
    for (row in 0 until height) {
        reader.seek((cropTop + row) * rowStride + cropLeft * pixelStride)
        reader.get(rowScratch, 0, rowBytes)
        var sourceIndex = 0
        var writeIndex = destinationIndex
        for (column in 0 until width) {
            destination[writeIndex] = rowScratch[sourceIndex]
            sourceIndex += pixelStride
            writeIndex += destinationPixelStride
        }
        destinationIndex += width * destinationPixelStride
    }
}

/**
 * `Buffer.position(int)`로 올려서 호출한다.
 *
 * Java 9가 `ByteBuffer.position(int)` covariant override를 추가했는데 Android 8 이하의 runtime에는
 * 그 override가 없다. 최신 JDK로 compile하면 그쪽에 binding되어 오래된 장비에서 `NoSuchMethodError`가 난다.
 */
private fun ByteBuffer.seek(index: Int) {
    (this as Buffer).position(index)
}

/** 한 행을 통째로 읽는 데 필요한 byte 수. 마지막 픽셀 뒤의 padding은 읽지 않는다. */
internal fun requiredScratchSize(width: Int, pixelStride: Int): Int =
    if (width <= 0) 0 else (width - 1) * pixelStride + 1
