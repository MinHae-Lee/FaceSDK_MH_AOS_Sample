package com.alchera.facesdk.device.storage

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 촬영 frame을 기기 앨범(`Pictures/[ALBUM_NAME]`)에 JPEG로 저장한다.
 *
 * Android 10(API 29)부터는 scoped storage의 MediaStore만 사용하고, 그 이전 버전은
 * `WRITE_EXTERNAL_STORAGE` 권한으로 파일을 직접 쓴 뒤 media scanner에 알린다.
 */
class CapturedImageGallery(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext

    /** API 28 이하에서는 앨범 저장 전에 이 권한을 먼저 받아야 한다. */
    val requiredPermission: String?
        get() = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        } else {
            null
        }

    fun hasPermission(): Boolean {
        val permission = requiredPermission ?: return true
        return ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun save(images: List<CapturedImage>): GallerySaveResult = withContext(ioDispatcher) {
        if (images.isEmpty()) return@withContext GallerySaveResult.Failure("저장할 이미지가 없습니다.")
        if (!hasPermission()) {
            return@withContext GallerySaveResult.Failure("앨범 저장 권한이 필요합니다.")
        }
        try {
            images.forEach { image ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    saveWithMediaStore(image)
                } else {
                    saveWithFile(image)
                }
            }
            GallerySaveResult.Success(images.size, "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME")
        } catch (error: IOException) {
            GallerySaveResult.Failure(error.message ?: "앨범 저장에 실패했습니다.")
        } catch (error: SecurityException) {
            GallerySaveResult.Failure(error.message ?: "앨범 저장 권한이 거부되었습니다.")
        }
    }

    private fun saveWithMediaStore(image: CapturedImage) {
        val resolver = appContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, image.fileName)
            put(MediaStore.Images.Media.MIME_TYPE, MIME_TYPE)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME")
            put(MediaStore.Images.Media.IS_PENDING, 1)
            image.description?.let { put(MediaStore.Images.Media.DESCRIPTION, it) }
        }
        val uri: Uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("앨범에 ${image.fileName} 항목을 만들지 못했습니다.")
        try {
            resolver.openOutputStream(uri)?.use { it.write(image.jpeg) }
                ?: throw IOException("${image.fileName} 파일을 열지 못했습니다.")
        } catch (error: Throwable) {
            // 내용이 없는 pending 항목이 앨범에 남지 않도록 되돌린다.
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        resolver.update(
            uri,
            ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
            null,
            null,
        )
    }

    private fun saveWithFile(image: CapturedImage) {
        @Suppress("DEPRECATION")
        val albumDirectory = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            ALBUM_NAME,
        )
        if (!albumDirectory.exists() && !albumDirectory.mkdirs()) {
            throw IOException("앨범 폴더(${albumDirectory.absolutePath})를 만들지 못했습니다.")
        }
        val file = File(albumDirectory, image.fileName)
        file.outputStream().use { it.write(image.jpeg) }
        MediaScannerConnection.scanFile(appContext, arrayOf(file.absolutePath), arrayOf(MIME_TYPE), null)
    }

    private companion object {
        const val ALBUM_NAME = "FaceSDK Android Test"
        const val MIME_TYPE = "image/jpeg"
    }
}

data class CapturedImage(
    val fileName: String,
    val jpeg: ByteArray,
    /** 앨범 항목의 설명. 촬영 판정 요약을 남겨 어떤 조건에서 찍힌 frame인지 구분한다. */
    val description: String? = null,
)

sealed interface GallerySaveResult {
    data class Success(val savedCount: Int, val location: String) : GallerySaveResult

    data class Failure(val message: String) : GallerySaveResult
}
