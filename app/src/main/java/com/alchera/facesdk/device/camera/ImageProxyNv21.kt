package com.alchera.facesdk.device.camera

import androidx.camera.core.ImageProxy
import com.alchera.facesdk.device.core.FaceFrame

fun ImageProxy.copyToFaceFrame(mirrored: Boolean): FaceFrame {
    require(format == android.graphics.ImageFormat.YUV_420_888) {
        "지원하지 않는 image format입니다: $format"
    }
    val crop = cropRect
    require(crop.width() % 2 == 0 && crop.height() % 2 == 0) {
        "NV21 변환에는 짝수 width/height가 필요합니다: ${crop.width()}x${crop.height()}"
    }
    require(planes.size == 3) { "YUV_420_888 plane은 3개여야 합니다." }

    val output = ByteArray(crop.width() * crop.height() * 3 / 2)
    copyPlane(
        plane = planes[0],
        cropLeft = crop.left,
        cropTop = crop.top,
        width = crop.width(),
        height = crop.height(),
        destination = output,
        destinationOffset = 0,
        destinationPixelStride = 1,
    )
    val chromaOffset = crop.width() * crop.height()
    val chromaWidth = crop.width() / 2
    val chromaHeight = crop.height() / 2
    copyPlane(
        plane = planes[2],
        cropLeft = crop.left / 2,
        cropTop = crop.top / 2,
        width = chromaWidth,
        height = chromaHeight,
        destination = output,
        destinationOffset = chromaOffset,
        destinationPixelStride = 2,
    )
    copyPlane(
        plane = planes[1],
        cropLeft = crop.left / 2,
        cropTop = crop.top / 2,
        width = chromaWidth,
        height = chromaHeight,
        destination = output,
        destinationOffset = chromaOffset + 1,
        destinationPixelStride = 2,
    )

    return FaceFrame(
        nv21 = output,
        width = crop.width(),
        height = crop.height(),
        rotationDegrees = imageInfo.rotationDegrees,
        mirrored = mirrored,
        timestampNanos = imageInfo.timestamp,
    )
}

private fun copyPlane(
    plane: ImageProxy.PlaneProxy,
    cropLeft: Int,
    cropTop: Int,
    width: Int,
    height: Int,
    destination: ByteArray,
    destinationOffset: Int,
    destinationPixelStride: Int,
) {
    val buffer = plane.buffer.duplicate()
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    var destinationIndex = destinationOffset
    for (row in 0 until height) {
        val rowStart = (cropTop + row) * rowStride + cropLeft * pixelStride
        for (column in 0 until width) {
            destination[destinationIndex] = buffer.get(rowStart + column * pixelStride)
            destinationIndex += destinationPixelStride
        }
    }
}

