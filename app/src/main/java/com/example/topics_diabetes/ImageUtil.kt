package com.example.topics_diabetes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File

object ImageUtil {

    /**
     * 核心轉向邏輯：根據給定的角度旋轉 Bitmap，並安全回收舊的 Bitmap 釋放記憶體
     */
    fun rotateBitmapByDegrees(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
        if (rotationDegrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        val rotatedBitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotatedBitmap != bitmap) {
            bitmap.recycle() // 確保舊的圖被回收，防止 OOM
        }
        return rotatedBitmap
    }

    /**
     * 解析 ExifInterface 並轉換成旋轉角度
     */
    private fun rotateBitmapByExif(bitmap: Bitmap, exif: ExifInterface): Bitmap {
        val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        val rotationDegrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
        return rotateBitmapByDegrees(bitmap, rotationDegrees)
    }

    /**
     * 供 AnalysisActivity 使用：從 Uri 讀取 Exif 並旋轉
     */
    fun handleImageRotation(context: Context, uri: Uri, originalBitmap: Bitmap): Bitmap {
        return try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                val exif = ExifInterface(inputStream)
                rotateBitmapByExif(originalBitmap, exif)
            } ?: originalBitmap
        } catch (e: Exception) {
            e.printStackTrace()
            originalBitmap
        }
    }

    /**
     * 供 CameraActivity 使用：從 File 讀取 Exif 並旋轉
     */
    fun handleImageRotation(file: File, originalBitmap: Bitmap): Bitmap {
        return try {
            file.inputStream().use { inputStream ->
                val exif = ExifInterface(inputStream)
                rotateBitmapByExif(originalBitmap, exif)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            originalBitmap
        }
    }
}