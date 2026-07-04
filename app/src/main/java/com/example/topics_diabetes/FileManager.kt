package com.example.topics_diabetes

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

object FileManager {

    suspend fun generateFilePrefix(barcode: String): String = withContext(Dispatchers.IO) {
        val timeStamp = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS", Locale.US).format(System.currentTimeMillis())
        val barcodePrefix = if (barcode.isNotEmpty()) "${barcode.replace(Regex("[\\\\/:*?\"<>|]"), "_")}-" else ""
        return@withContext "$barcodePrefix$timeStamp"
    }

    suspend fun saveSingleBitmapToDisk(
        context: Context,
        groupId: String,
        fileName: String,
        bitmap: Bitmap,
        watermarkText: String,
        recycleAfter: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val groupDir = File(context.getExternalFilesDir(null), "WoundGroups/$groupId")
        if (!groupDir.exists()) groupDir.mkdirs()

        val file = File(groupDir, fileName)
        val watermarked = DrawingUtil.addWatermark(bitmap, watermarkText)
        FileOutputStream(file).use { out -> watermarked.compress(Bitmap.CompressFormat.JPEG, 95, out) }
        watermarked.recycle()
        
        if (recycleAfter) {
            bitmap.recycle()
        }
    }

    // ★ 終極神技：直接把硬碟裡的 30MB 暫存原圖，複製到病歷資料夾。記憶體消耗 0MB！
    suspend fun copyFileFromUriToDisk(
        context: Context, 
        groupId: String, 
        fileName: String, 
        sourceUri: Uri
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val groupDir = File(context.getExternalFilesDir(null), "WoundGroups/$groupId")
            if (!groupDir.exists()) groupDir.mkdirs()
            
            val destFile = File(groupDir, fileName)
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }
            return@withContext true
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext false
        }
    }

    suspend fun saveImagesToDisk(
        context: Context,
        groupId: String,
        filePrefix: String,
        originalBitmap: Bitmap,
        overlayBitmap: Bitmap,
        grayscaleBitmap: Bitmap,
        lengthBitmap: Bitmap,
        gridBitmap: Bitmap,
        watermarkText: String
    ) = withContext(Dispatchers.IO) {
        saveSingleBitmapToDisk(context, groupId, "${filePrefix}_original.jpg", originalBitmap, watermarkText, false)
        saveSingleBitmapToDisk(context, groupId, "${filePrefix}_overlay.jpg", overlayBitmap, watermarkText, false)
        saveSingleBitmapToDisk(context, groupId, "${filePrefix}_grayscale.jpg", grayscaleBitmap, watermarkText, false)
        saveSingleBitmapToDisk(context, groupId, "${filePrefix}_length.jpg", lengthBitmap, watermarkText, false)
        saveSingleBitmapToDisk(context, groupId, "${filePrefix}_grid.jpg", gridBitmap, watermarkText, false)
    }

    suspend fun saveCameraPhoto(
        context: Context,
        rotatedBitmap: Bitmap,
        groupId: String?,
        barcode: String?,
        isAutoSaveEnabled: Boolean
    ): File? = withContext(Dispatchers.IO) {
        try {
            val destinationDir = if (groupId != null) {
                val groupDir = File(context.getExternalFilesDir(null), "WoundGroups/$groupId")
                if (!groupDir.exists()) groupDir.mkdirs()
                groupDir
            } else {
                val appDir = File(context.getExternalFilesDir(null), "DiabetesPhotos")
                if (!appDir.exists()) appDir.mkdirs()
                appDir
            }

            val timeStamp = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS", Locale.US).format(System.currentTimeMillis())
            val safeBarcode = barcode?.replace(Regex("[\\\\/:*?\"<>|]"), "_") ?: ""
            val barcodePrefix = if (safeBarcode.isNotEmpty()) "${safeBarcode}-" else ""
            val fileName = "$barcodePrefix$timeStamp.jpg"
            val destFile = File(destinationDir, fileName)
            
            FileOutputStream(destFile).use { out -> rotatedBitmap.compress(Bitmap.CompressFormat.JPEG, 100, out) }

            if (isAutoSaveEnabled) {
                val contentValues = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                    if (android.os.Build.VERSION.SDK_INT > android.os.Build.VERSION_CODES.P) {
                        put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DiabetesPhotos")
                    }
                }

                val uri = context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                uri?.let {
                    context.contentResolver.openOutputStream(it)?.use { os ->
                        destFile.inputStream().copyTo(os)
                    }
                }
            }
            
            if (groupId != null) {
                updateWoundGroupLastUpdated(context, groupId)
            }
            
            return@withContext destFile
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext null
        }
    }

    private fun updateWoundGroupLastUpdated(context: Context, groupId: String) {
        val infoFile = File(context.getExternalFilesDir(null), "WoundGroups/$groupId/info.txt")
        if (infoFile.exists()) {
            try {
                val lines = infoFile.readLines()
                val properties = lines.associate { line ->
                    val parts = line.split("=", limit = 2)
                    parts[0] to parts.getOrElse(1) { "" }
                }.toMutableMap()
                properties["updated"] = System.currentTimeMillis().toString()
                val currentCount = properties["count"]?.toIntOrNull() ?: 0
                properties["count"] = (currentCount + 1).toString()
                infoFile.writeText(properties.entries.joinToString("\n") { "${it.key}=${it.value}" })
            } catch (e: Exception) {}
        }
    }

    fun deleteGroupFolder(context: Context, groupId: String): Boolean {
        val groupDir = File(context.getExternalFilesDir(null), "WoundGroups/$groupId")
        return if (groupDir.exists()) groupDir.deleteRecursively() else false
    }

    fun deleteRecordImages(context: Context, groupId: String, filePrefix: String) {
        val groupDir = File(context.getExternalFilesDir(null), "WoundGroups/$groupId")
        if (groupDir.exists()) {
            File(groupDir, "${filePrefix}_original.jpg").delete()
            File(groupDir, "${filePrefix}_overlay.jpg").delete()
            File(groupDir, "${filePrefix}_grayscale.jpg").delete()
            File(groupDir, "${filePrefix}_length.jpg").delete()
            File(groupDir, "${filePrefix}_grid.jpg").delete()
        }
    }
}