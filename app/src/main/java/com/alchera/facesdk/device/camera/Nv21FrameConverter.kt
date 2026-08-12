package com.alchera.facesdk.device.camera

import android.graphics.ImageFormat
import androidx.camera.core.ImageProxy
import com.alchera.facesdk.device.core.FaceFrame
import com.alchera.facesdk.device.core.FrameOrientation

/**
 * CameraX frame을 SDK 입력용 NV21 [FaceFrame]으로 변환한다.
 *
 * 목적지 buffer를 매 frame 새로 잡으면 1280x720 기준 frame당 1.38MB의 쓰레기가 생긴다.
 * 30fps면 초당 40MB가 넘어 저사양 장비에서는 GC가 추론을 밀어낸다. 그래서 buffer를 재사용한다.
 *
 * 재사용 안전 조건: `DeviceSampleViewModel.tryAcquireFrame()`의 `inferenceBusy`가 동시에 처리 중인
 * frame을 한 장으로 제한하므로, 직전 frame은 다음 변환 시점에 이미 사용이 끝나 있다.
 * 그 전제가 깨지더라도 곧바로 영상이 깨지지 않도록 [BUFFER_COUNT]장을 번갈아 쓴다.
 *
 * 이 class는 thread-safe하지 않다. `CameraSession`의 analyzer executor가 단일 thread이므로
 * 모든 호출이 같은 thread에서 일어난다는 전제 위에 있다.
 */
class Nv21FrameConverter {
    private val buffers = arrayOfNulls<ByteArray>(BUFFER_COUNT)
    private var nextBuffer = 0
    private var rowScratch = EMPTY

    /**
     * @param orientation 기준각까지 이미 반영된 회전 모델.
     *  [FrameOrientation.sdkRotationDegrees]가 `GetInputImageFromNV21Buffer`의 `direction`이 된다.
     *  NV21 buffer 자체는 회전시키지 않는다.
     */
    fun convert(image: ImageProxy, orientation: FrameOrientation): FaceFrame {
        require(image.format == ImageFormat.YUV_420_888) {
            "지원하지 않는 image format입니다: ${image.format}"
        }
        require(image.planes.size == 3) { "YUV_420_888 plane은 3개여야 합니다." }
        val crop = image.cropRect
        require(crop.width() % 2 == 0 && crop.height() % 2 == 0) {
            "NV21 변환에는 짝수 width/height가 필요합니다: ${crop.width()}x${crop.height()}"
        }

        val width = crop.width()
        val height = crop.height()
        val output = acquireBuffer(width * height * 3 / 2)
        ensureRowScratch(image, width)

        copyPlaneToNv21(
            source = image.planes[0].buffer,
            rowStride = image.planes[0].rowStride,
            pixelStride = image.planes[0].pixelStride,
            cropLeft = crop.left,
            cropTop = crop.top,
            width = width,
            height = height,
            destination = output,
            destinationOffset = 0,
            destinationPixelStride = 1,
            rowScratch = rowScratch,
        )

        // NV21은 Y 뒤에 V, U 순으로 번갈아 놓는다. planes[2]가 V, planes[1]이 U다.
        val chromaOffset = width * height
        val chromaWidth = width / 2
        val chromaHeight = height / 2
        for ((planeIndex, byteOffset) in listOf(2 to 0, 1 to 1)) {
            copyPlaneToNv21(
                source = image.planes[planeIndex].buffer,
                rowStride = image.planes[planeIndex].rowStride,
                pixelStride = image.planes[planeIndex].pixelStride,
                cropLeft = crop.left / 2,
                cropTop = crop.top / 2,
                width = chromaWidth,
                height = chromaHeight,
                destination = output,
                destinationOffset = chromaOffset + byteOffset,
                destinationPixelStride = 2,
                rowScratch = rowScratch,
            )
        }

        return FaceFrame(
            nv21 = output,
            width = width,
            height = height,
            rotationDegrees = orientation.sdkRotationDegrees,
            mirrored = orientation.mirrored,
            timestampNanos = image.imageInfo.timestamp,
        )
    }

    private fun acquireBuffer(size: Int): ByteArray {
        val index = nextBuffer
        nextBuffer = (nextBuffer + 1) % BUFFER_COUNT
        val existing = buffers[index]
        if (existing != null && existing.size == size) return existing
        return ByteArray(size).also { buffers[index] = it }
    }

    /** 세 plane 중 가장 긴 행을 담을 수 있어야 한다. */
    private fun ensureRowScratch(image: ImageProxy, width: Int) {
        val required = image.planes.indices.maxOf { index ->
            val planeWidth = if (index == 0) width else width / 2
            requiredScratchSize(planeWidth, image.planes[index].pixelStride)
        }
        if (rowScratch.size < required) rowScratch = ByteArray(required)
    }

    companion object {
        /**
         * 번갈아 쓰는 목적지 buffer 수.
         *
         * 동시에 처리하는 frame은 한 장이므로 1장으로도 충분하지만, 2장이면 직전 frame이
         * 아직 살아 있어도 덮어쓰지 않는다. 1280x720 기준 추가 비용은 1.38MB뿐이다.
         */
        private const val BUFFER_COUNT = 2

        private val EMPTY = ByteArray(0)
    }
}
