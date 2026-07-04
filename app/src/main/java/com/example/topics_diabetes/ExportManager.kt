package com.example.topics_diabetes

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.*
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ExportManager {

    suspend fun exportToCsv(context: Context) = withContext(Dispatchers.IO) {
        val timeString = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val tempFile = generateCsvFile(context, File(context.cacheDir, "Diabetes_Report_$timeString.csv"))
        if (tempFile != null) {
            val publicUri = saveFileToPublicDownload(context, tempFile, "text/csv")
            shareFile(context, publicUri ?: return@withContext, "text/csv")
        }
    }

    suspend fun exportToZip(context: Context) = withContext(Dispatchers.IO) {
        val dao = WoundDatabase.getDatabase(context).woundDao()
        val groups = dao.getGroupsWithRecordCount().map { it.group }
        
        if (groups.isEmpty()) {
            withContext(Dispatchers.Main) { Toast.makeText(context, context.getString(R.string.export_no_data), Toast.LENGTH_SHORT).show() }
            return@withContext
        }

        val stagingDir = File(context.cacheDir, "WoundStaging_${System.currentTimeMillis()}")
        stagingDir.mkdirs()

        generateCsvFile(context, File(stagingDir, "Wound_Summary_Total.csv"))

        val rootGroupDir = File(context.getExternalFilesDir(null), "WoundGroups")
        val imageTypes = arrayOf("original", "overlay", "grayscale", "length", "grid")

        for (group in groups) {
            val records = dao.getRecordsByGroupId(group.id)
            val folderName = "${group.barcode.ifEmpty { group.name }} - ${group.location}".replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val targetFolder = File(stagingDir, folderName).apply { mkdirs() }

            val sourceFolder = File(rootGroupDir, group.id)
            if (sourceFolder.exists()) {
                records.forEach { record ->
                    imageTypes.forEach { type ->
                        val fileName = "${record.filePrefix}_$type.jpg"
                        val srcFile = File(sourceFolder, fileName)
                        if (srcFile.exists()) {
                            srcFile.copyTo(File(targetFolder, fileName), true)
                        }
                    }
                }
            }
        }

        val zipFileName = "WoundData_Backup_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())}.zip"
        val tempZip = File(context.cacheDir, zipFileName)
        zipDirectory(stagingDir, tempZip)
        stagingDir.deleteRecursively()

        val publicUri = saveFileToPublicDownload(context, tempZip, "application/zip")
        if (publicUri != null) shareFile(context, publicUri, "application/zip")
    }

    private suspend fun generateCsvFile(context: Context, outputFile: File): File? {
        val dao = WoundDatabase.getDatabase(context).woundDao()
        val groups = dao.getGroupsWithRecordCount().map { it.group }
        if (groups.isEmpty()) return null

        val langPref = context.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE).getInt("REPORT_LANGUAGE", 0)
        val isChinese = langPref == 1 || (langPref == 0 && Locale.getDefault().language == "zh")

        val header = if (isChinese) "日期,病歷號,部位,總面積(cm²),最大長度(cm),肉芽(%),腐肉(%),壞死(%),上皮化(%),肌腱(%),黏合(%)\n"
                     else "Date,ID,Location,Area(cm²),MaxLength(cm),Granulation(%),Slough(%),Necrosis(%),Epithelial(%),Tendon(%),Bond(%)\n"

        FileOutputStream(outputFile).bufferedWriter().use { writer ->
            writer.write("\uFEFF") 
            writer.write(header)
            for (group in groups) {
                val records = dao.getRecordsByGroupId(group.id)
                for (r in records) {
                    val granulation = r.tissuePercentages["granulation"] ?: 0f
                    val slough = r.tissuePercentages["slough"] ?: 0f
                    val necrosis = r.tissuePercentages["necrotic_tissue"] ?: 0f
                    val epithelization = r.tissuePercentages["epithelization"] ?: 0f
                    val tendon = r.tissuePercentages["tendon"] ?: 0f
                    val bond = r.tissuePercentages["bond"] ?: 0f

                    writer.write("${SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date(r.date))},${group.barcode},${group.location},${r.woundArea},${r.maxLength},${granulation},${slough},${necrosis},${epithelization},${tendon},${bond}\n")
                }
            }
        }
        return outputFile
    }

    private fun saveFileToPublicDownload(context: Context, sourceFile: File, mimeType: String): Uri? {
        val fileName = sourceFile.name

        // ★ 核心修復點：Android 版本雙軌分流
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Android 10 以上：使用 MediaStore
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
            
            return try {
                uri?.let {
                    resolver.openOutputStream(it)?.use { out ->
                        sourceFile.inputStream().use { input -> input.copyTo(out) }
                    }
                    it
                }
            } catch (e: Exception) {
                null
            }
        } else {
            // Android 9 以下 (老手機保命路線)：直接存入 Downloads 資料夾
            return try {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!downloadsDir.exists()) downloadsDir.mkdirs()
                
                val destFile = File(downloadsDir, fileName)
                sourceFile.copyTo(destFile, overwrite = true)
                
                // ★ 為了能夠安全地分享出去，必須透過 FileProvider 轉換路徑 (避免 FileUriExposedException)
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", destFile)
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    private fun zipDirectory(sourceDir: File, zipFile: File) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
            sourceDir.walkTopDown().forEach { file ->
                if (file.isFile) {
                    val entryName = file.absolutePath.substring(sourceDir.absolutePath.length + 1)
                    zos.putNextEntry(ZipEntry(entryName))
                    file.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
    }

    private fun shareFile(context: Context, uri: Uri, mimeType: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.export_share_report)))
    }
}