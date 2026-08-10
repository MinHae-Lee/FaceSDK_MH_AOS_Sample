package com.alchera.facesdk.device.ui

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream

fun loadNormalizedReferenceJpeg(
    resolver: ContentResolver,
    uri: Uri,
    maxDimension: Int = 2048,
): ByteArray {
    require(maxDimension > 0) { "maxDimension은 0보다 커야 합니다." }
    val exif = resolver.openInputStream(uri)?.use(::ExifInterface)
        ?: error("선택 이미지의 EXIF 정보를 읽을 수 없습니다.")
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val boundsRead = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, bounds)
        true
    } ?: false
    check(boundsRead) { "선택 이미지 정보를 읽을 수 없습니다." }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "선택 이미지 크기가 올바르지 않습니다." }

    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
        sampleSize *= 2
    }
    val decoded = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sampleSize })
    } ?: error("선택 이미지를 decode할 수 없습니다.")

    val matrix = Matrix().apply {
        if (exif.isFlipped) postScale(-1f, 1f)
        if (exif.rotationDegrees != 0) postRotate(exif.rotationDegrees.toFloat())
    }
    var normalized: Bitmap? = null
    return try {
        normalized = if (matrix.isIdentity) {
            decoded
        } else {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        }
        val outputBitmap = requireNotNull(normalized)
        ByteArrayOutputStream().use { output ->
            check(outputBitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)) {
                "선택 이미지 JPEG 변환에 실패했습니다."
            }
            output.toByteArray()
        }
    } finally {
        if (normalized != null && normalized !== decoded) normalized.recycle()
        decoded.recycle()
    }
}
