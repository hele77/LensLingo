package com.lenslingo.app.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 截图保存工具
 * 兼容 Android 10+ (MediaStore API) 和 Android 9 及以下 (文件系统直写)
 */
object ScreenshotUtil {
    private const val TAG = "ScreenshotUtil"
    private const val ALBUM_NAME = "LensLingo"

    /**
     * 将 Bitmap 保存到相册
     * @return 保存成功返回文件 Uri，失败返回 null
     */
    fun saveBitmapToGallery(context: Context, bitmap: Bitmap): Uri? {
        val fileName = "LensLingo_${
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        }.jpg"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, bitmap, fileName)
        } else {
            saveViaFileSystem(context, bitmap, fileName)
        }
    }

    private fun saveViaMediaStore(context: Context, bitmap: Bitmap, fileName: String): Uri? {
        val contentValues = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val uri = context.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            contentValues
        ) ?: return null

        return try {
            context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)
            }
            contentValues.clear()
            contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, contentValues, null, null)
            Log.i(TAG, "Screenshot saved via MediaStore: $uri")
            uri
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save screenshot via MediaStore: ${e.message}")
            context.contentResolver.delete(uri, null, null)
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun saveViaFileSystem(context: Context, bitmap: Bitmap, fileName: String): Uri? {
        return try {
            val picturesDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_PICTURES
            )
            val albumDir = File(picturesDir, ALBUM_NAME).also { it.mkdirs() }
            val file = File(albumDir, fileName)

            FileOutputStream(file).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)
            }

            // 通知媒体库刷新
            @Suppress("DEPRECATION")
            android.media.MediaScannerConnection.scanFile(
                context, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null
            )
            Log.i(TAG, "Screenshot saved via FileSystem: ${file.absolutePath}")
            Uri.fromFile(file)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save screenshot via FileSystem: ${e.message}")
            null
        }
    }
}
