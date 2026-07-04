package com.example.topics_diabetes

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextPaint
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

object PdfExportUtil {

    data class PdfRecord(
        val date: Date,
        val imageFile: File?,
        val woundArea: Float,
        val maxLength: Float,
        val tissuePercentages: Map<String, Float>
    )

    fun exportToPdf(
        context: Context,
        displayId: String,
        titleStr: String,
        idStr: String,
        locationStr: String,
        dateStr: String,
        countStr: String,
        exportTimeStr: String,
        records: List<PdfRecord>,
        onSuccess: (Uri?, String) -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val pdfDocument = PdfDocument()
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4 尺寸
            val paint = Paint().apply { color = Color.BLACK; textSize = 12f }
            val titlePaint = Paint().apply { color = Color.BLACK; textSize = 18f; isFakeBoldText = true }
            val textPaint = TextPaint().apply { color = Color.DKGRAY; textSize = 11f; isAntiAlias = true }
            
            val langPref = context.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE).getInt("REPORT_LANGUAGE", 0)
            val isChinese = langPref == 1 || (langPref == 0 && Locale.getDefault().language == "zh")

            val lArea = if (isChinese) "總面積: " else "Total Area: "
            val lLength = if (isChinese) "最大長度: " else "Max Length: "
            val lDate = if (isChinese) "時間: " else "Time: "

            fun getTissueName(key: String): String = when (key) {
                "granulation" -> if (isChinese) "肉芽" else "Granulation"
                "slough" -> if (isChinese) "腐肉" else "Slough"
                "necrotic_tissue" -> if (isChinese) "壞死" else "Necrosis"
                "epithelization" -> if (isChinese) "上皮化" else "Epithelial"
                "tendon" -> if (isChinese) "肌腱" else "Tendon"
                "bond" -> if (isChinese) "黏合" else "Adhesive"
                else -> key
            }

            for (i in records.indices) {
                val page = pdfDocument.startPage(pageInfo)
                val canvas = page.canvas
                val record = records[i]

                // 報表標頭
                canvas.drawText(if(isChinese) "傷口詳細分析報告" else "Wound Detail Report", 50f, 50f, titlePaint)
                canvas.drawText("$idStr | $locationStr", 50f, 80f, paint)
                canvas.drawText("$lDate ${SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(record.date)}", 50f, 105f, paint)
                
                canvas.drawLine(50f, 120f, 545f, 120f, paint)

                if (record.imageFile != null && record.imageFile.exists()) {
                    val bitmap = BitmapFactory.decodeFile(record.imageFile.absolutePath)
                    
                    // 智慧縮放，限制圖片寬度與高度，絕對不會超出 A4 紙
                    val maxImageWidth = 260f
                    val maxImageHeight = 350f
                    val widthRatio = maxImageWidth / bitmap.width
                    val heightRatio = maxImageHeight / bitmap.height
                    val scaleRatio = minOf(widthRatio, heightRatio)

                    val targetWidth = (bitmap.width * scaleRatio).toInt()
                    val targetHeight = (bitmap.height * scaleRatio).toInt()
                    
                    val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
                    canvas.drawBitmap(scaled, 50f, 140f, null)
                    scaled.recycle(); bitmap.recycle()

                    // 將數據文字排在圖片的「右側」
                    var textY = 160f
                    val textX = 50f + targetWidth + 25f 

                    canvas.drawText("$lArea ${String.format(Locale.US, "%.2f cm²", record.woundArea)}", textX, textY, titlePaint)
                    textY += 30f
                    if (record.maxLength > 0) {
                        canvas.drawText("$lLength ${String.format(Locale.US, "%.2f cm", record.maxLength)}", textX, textY, paint)
                        textY += 25f
                    }

                    // 讓所有組織固定排排站
                    val validTissues = record.tissuePercentages.toList().sortedByDescending { it.second }
                    for ((key, percent) in validTissues) {
                        val tissueArea = record.woundArea * (percent / 100f)
                        val str = "${getTissueName(key)}: ${String.format(Locale.US, "%.2f cm²", tissueArea)} (${String.format(Locale.US, "%.1f", percent)}%)"
                        canvas.drawText(str, textX, textY, textPaint)
                        textY += 20f
                    }
                }
                pdfDocument.finishPage(page)
            }

            val fileName = "WoundReport_${displayId.replace(Regex("[\\\\/:*?\"<>|]"), "_")}_${SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())}.pdf"
            val tempFile = File(context.cacheDir, fileName)
            pdfDocument.writeTo(FileOutputStream(tempFile))
            pdfDocument.close()

            // ★ 核心修復點：Android 版本雙軌分流
            var finalUri: Uri? = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Android 10 (API 29) 及以上：使用新版 MediaStore
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                uri?.let {
                    context.contentResolver.openOutputStream(it)?.use { out ->
                        tempFile.inputStream().use { input -> input.copyTo(out) }
                    }
                    finalUri = it
                }
            } else {
                // Android 9 (API 28) 及以下：直接存入硬碟的 Downloads 資料夾
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!downloadsDir.exists()) downloadsDir.mkdirs()
                val destFile = File(downloadsDir, fileName)
                tempFile.copyTo(destFile, overwrite = true)
                finalUri = Uri.fromFile(destFile)
            }

            // 存檔成功後，刪除快取的暫存檔
            if (tempFile.exists()) tempFile.delete()

            onSuccess(finalUri, fileName)
        } catch (e: Exception) {
            onError(e.message ?: "Unknown error")
        }
    }
}