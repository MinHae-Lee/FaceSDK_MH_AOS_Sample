package com.alchera.facesdk.device.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import com.alchera.facesdk.device.core.EngineErrorCode
import com.alchera.facesdk.device.core.EngineResult
import com.alchera.facesdk.device.core.EngineStage
import com.alchera.facesdk.device.core.FaceBox
import com.alchera.facesdk.device.core.FaceCropSpec
import com.alchera.facesdk.device.core.FaceImage
import com.alcherainc.facesdk.type.InputImage
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/*
 * SDK가 만든 `InputImage`(BGR)를 서버로 보내거나 앨범에 저장할 JPEG으로 바꾸는 함수들.
 * 상태를 갖지 않으므로 [AndroidFaceEngine] 밖에 둔다.
 *
 * 이 변환은 비싸다. 1280x720 한 장에 IntArray 3.5MB와 Bitmap 하나를 새로 잡으므로,
 * 촬영 루프에서 부르지 않고 수집이 끝난 뒤 `finalizeRetainedFrames`에서 한 번에 처리한다.
 */

/**
 * Lite Guide의 모든 서버 전송 예제가 `compress(Bitmap.CompressFormat.JPEG, 100, baos)`를
 * 사용하므로 동일하게 맞춘다.
 */
private const val JPEG_QUALITY = 100

/** `InputImage.bgr_image_buffer`(BGR 3채널)를 ARGB_8888 [Bitmap]으로 변환한다. */
internal fun toBitmap(input: InputImage): Bitmap? {
    val bgr = input.bgr_image_buffer ?: return null
    val pixelCount = input.width.toLong() * input.height.toLong()
    if (input.width <= 0 || input.height <= 0 || pixelCount > Int.MAX_VALUE || bgr.size < pixelCount * 3L) {
        return null
    }
    val argb = IntArray(pixelCount.toInt())
    var sourceIndex = 0
    for (index in argb.indices) {
        val blue = bgr[sourceIndex].toInt() and 0xFF
        val green = bgr[sourceIndex + 1].toInt() and 0xFF
        val red = bgr[sourceIndex + 2].toInt() and 0xFF
        argb[index] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
        sourceIndex += 3
    }
    return Bitmap.createBitmap(argb, input.width, input.height, Bitmap.Config.ARGB_8888)
}

/** 기존 AAR의 `ALCImageUtil.croppedFace(bitmap, face, ratio, resizeWidth)`와 동일한 계산. */
internal fun cropFaceToJpeg(source: Bitmap, box: FaceBox, crop: FaceCropSpec): FaceImage {
    val expandedWidth = (box.width * (1f + crop.marginRatio * 2f))
        .roundToInt().coerceIn(1, source.width)
    val expandedHeight = (box.height * (1f + crop.marginRatio * 2f))
        .roundToInt().coerceIn(1, source.height)
    val startX = (box.x - (expandedWidth - box.width) / 2f)
        .roundToInt().coerceIn(0, source.width - expandedWidth)
    val startY = (box.y - (expandedHeight - box.height) / 2f)
        .roundToInt().coerceIn(0, source.height - expandedHeight)
    val outputHeight = (crop.resizeWidth * expandedHeight.toFloat() / expandedWidth)
        .roundToInt().coerceAtLeast(1)

    var cropped: Bitmap? = null
    var resized: Bitmap? = null
    return try {
        cropped = Bitmap.createBitmap(expandedWidth, expandedHeight, Bitmap.Config.ARGB_8888)
        Canvas(cropped).drawBitmap(
            source,
            Rect(startX, startY, startX + expandedWidth, startY + expandedHeight),
            Rect(0, 0, expandedWidth, expandedHeight),
            null,
        )
        resized = Bitmap.createScaledBitmap(cropped, crop.resizeWidth, outputHeight, true)
        FaceImage(resized.toJpeg(), crop.resizeWidth, outputHeight)
    } finally {
        if (resized != null && resized !== cropped) resized.recycle()
        cropped?.recycle()
    }
}

internal fun Bitmap.toJpeg(): ByteArray = ByteArrayOutputStream().use { stream ->
    check(compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) { "JPEG 압축에 실패했습니다." }
    stream.toByteArray()
}

internal fun validateCropSpec(crop: FaceCropSpec): EngineResult.Failure? {
    val valid = crop.resizeWidth in 1..2048 && crop.marginRatio.isFinite() && crop.marginRatio in 0f..2f
    return if (valid) {
        null
    } else {
        failure(
            EngineErrorCode.INVALID_INPUT,
            EngineStage.INFERENCE,
            "FaceCropSpec의 resizeWidth(1~2048)와 marginRatio(0.0~2.0)를 확인하세요.",
        )
    }
}
