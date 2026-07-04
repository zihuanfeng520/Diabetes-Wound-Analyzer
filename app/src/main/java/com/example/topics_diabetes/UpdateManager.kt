package com.example.topics_diabetes

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object UpdateManager {

    data class UpdateInfo(
        val latestVersion: String,
        val downloadUrl: String,
        val releaseNotes: String,
        val apkSizeMb: Double
    )

    suspend fun checkForUpdate(owner: String, repo: String, currentVersion: String): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val url = URL("https://api.github.com/repos/$owner/$repo/releases/latest")
            val connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/vnd.github.v3+json")
            connection.connectTimeout = 10000
            connection.readTimeout = 10000

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(response)
                val tagName = json.getString("tag_name").replace("v", "")
                
                if (isNewerVersion(tagName, currentVersion)) {
                    val assets = json.getJSONArray("assets")
                    if (assets.length() > 0) {
                        val asset = assets.getJSONObject(0)
                        val downloadUrl = asset.getString("browser_download_url")
                        val sizeBytes = asset.getLong("size")
                        val apkSizeMb = sizeBytes / (1024.0 * 1024.0)
                        val releaseNotes = json.optString("body", "無更新說明")
                        return@withContext UpdateInfo(tagName, downloadUrl, releaseNotes, apkSizeMb)
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return@withContext null
    }

    private fun isNewerVersion(latest: String, current: String): Boolean {
        val latestClean = latest.replace("v", "")
        val currentClean = current.replace("v", "")
        val lParts = latestClean.split(".").map { it.toIntOrNull() ?: 0 }
        val cParts = currentClean.split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(lParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val l = lParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    fun clearOldApks(context: Context) {
        // ★ 優化 1：使用 applicationContext，防止記憶體洩漏
        val appContext = context.applicationContext 
        try {
            val prefs = appContext.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE)
            val lastId = prefs.getLong("LAST_APK_DOWNLOAD_ID", -1L)
            val manager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            
            if (lastId != -1L) {
                manager.remove(lastId)
            }
            // ★ 清理時把記錄的路徑一併清掉
            prefs.edit().remove("LAST_APK_DOWNLOAD_ID").remove("LAST_APK_FILE_PATH").apply()

            val appDownloadDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            if (appDownloadDir != null && appDownloadDir.exists()) {
                appDownloadDir.listFiles()?.forEach { file ->
                    if (file.isFile && file.name.endsWith(".apk")) {
                        file.delete()
                    }
                }
            }
            
            val publicDownloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            publicDownloadDir?.listFiles()?.forEach { file ->
                if (file.name.startsWith("iHealing_update_") && file.name.endsWith(".apk")) {
                    file.delete()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun checkAndGetReadyApk(context: Context, onReady: (Uri) -> Unit) {
        // ★ 優化 1：使用 applicationContext，防止記憶體洩漏
        val appContext = context.applicationContext 
        
        try {
            val prefs = appContext.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE)
            val downloadId = prefs.getLong("LAST_APK_DOWNLOAD_ID", -1L)
            val filePath = prefs.getString("LAST_APK_FILE_PATH", "") ?: ""

            // ★ 核心修復：直接拿我們自己記下來的絕對路徑去找，絕對不會迷路！
            if (downloadId != -1L && filePath.isNotEmpty()) {
                val downloadManager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                val query = DownloadManager.Query().setFilterById(downloadId)
                val cursor = downloadManager.query(query)
                
                var isValid = false
                if (cursor != null && cursor.moveToFirst()) {
                    val statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                    
                    if (statusIndex != -1) {
                        val status = cursor.getInt(statusIndex)
                        if (status == DownloadManager.STATUS_SUCCESSFUL) {
                            val apkFile = File(filePath)
                            
                            if (apkFile.exists()) {
                                // 透視 APK，確認是不是假貨或舊版
                                val archiveInfo = appContext.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
                                val downloadedVersion = archiveInfo?.versionName ?: ""
                                val downloadedPackageName = archiveInfo?.packageName ?: ""
                                
                                val pInfo = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
                                val currentVersion = pInfo.versionName ?: ""
                                
                                if (downloadedPackageName == appContext.packageName &&
                                    downloadedVersion.isNotEmpty() && 
                                    isNewerVersion(downloadedVersion, currentVersion)) {
                                    
                                    // ★ 跟系統拿官方發行的 URI，完全避開 FileProvider 的權限問題
                                    val apkUri = downloadManager.getUriForDownloadedFile(downloadId)
                                    if (apkUri != null) {
                                        isValid = true
                                        onReady(apkUri) // 丟回給設定畫面跳彈窗
                                    }
                                }
                            }
                        }
                    }
                }
                cursor?.close()
                
                // 如果檔案不見了、版本太舊、或是假貨，就呼叫清道夫打掃乾淨
                if (!isValid) {
                    clearOldApks(appContext)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private suspend fun getFinalDirectUrl(urlString: String): String = withContext(Dispatchers.IO) {
        var currentUrl = urlString
        try {
            var redirects = 0
            while (redirects < 5) {
                val connection = URL(currentUrl).openConnection() as HttpURLConnection
                connection.instanceFollowRedirects = false 
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.connect()

                val responseCode = connection.responseCode
                if (responseCode in 300..399) {
                    val location = connection.getHeaderField("Location")
                    connection.disconnect()
                    if (location != null) {
                        currentUrl = location
                        redirects++
                        continue
                    }
                }
                connection.disconnect()
                break
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return@withContext currentUrl
    }

    suspend fun downloadAndInstallApk(
        context: Context, 
        downloadUrl: String, 
        versionName: String, 
        onProgress: ((Int, Double, Double) -> Unit)? = null 
    ) = withContext(Dispatchers.IO) {
        // ★ 優化 1：嚴格綁定 applicationContext，就算 User 關掉畫面，背景下載也不會卡住記憶體
        val appContext = context.applicationContext
        
        try {
            // ★ 優化 2：把所有可能因為斷網、硬碟滿了而當機的邏輯全部包進 try 裡面
            clearOldApks(appContext)

            val directUrl = getFinalDirectUrl(downloadUrl)
            val targetFile = File(appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "iHealing_update_v$versionName.apk")

            val request = DownloadManager.Request(Uri.parse(directUrl)).apply {
                setTitle(appContext.getString(R.string.update_notification_title, appContext.getString(R.string.app_name)))
                setDescription(appContext.getString(R.string.update_notification_desc, versionName))
                setMimeType("application/vnd.android.package-archive")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationUri(Uri.fromFile(targetFile))
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
            }

            val downloadManager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val downloadId = downloadManager.enqueue(request)

            // ★ 核心修復：把目標絕對路徑死死記在設定檔裡！
            appContext.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE).edit()
                .putLong("LAST_APK_DOWNLOAD_ID", downloadId)
                .putString("LAST_APK_FILE_PATH", targetFile.absolutePath)
                .apply()

            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    if (DownloadManager.ACTION_DOWNLOAD_COMPLETE == intent.action) {
                        val receivedId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
                        if (receivedId == downloadId) {
                            // 下載完成，呼叫安裝 (改傳 downloadId)
                            installApkFromDownloadId(appContext, downloadId)
                            try { appContext.unregisterReceiver(this) } catch (e: Exception) {}
                        }
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), Context.RECEIVER_EXPORTED)
            } else {
                appContext.registerReceiver(receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
            }

            var isDownloading = true
            while (isDownloading) {
                val query = DownloadManager.Query().setFilterById(downloadId)
                val cursor = downloadManager.query(query)
                if (cursor != null && cursor.moveToFirst()) {
                    val statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                    val downloadedIndex = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    val totalIndex = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)

                    if (statusIndex != -1 && downloadedIndex != -1 && totalIndex != -1) {
                        val status = cursor.getInt(statusIndex)
                        val downloadedBytes = cursor.getLong(downloadedIndex)
                        val totalBytes = cursor.getLong(totalIndex)

                        if (totalBytes > 0) {
                            val progress = ((downloadedBytes * 100) / totalBytes).toInt()
                            val downloadedMb = downloadedBytes / (1024.0 * 1024.0)
                            val totalMb = totalBytes / (1024.0 * 1024.0)
                            
                            withContext(Dispatchers.Main) {
                                onProgress?.invoke(progress, downloadedMb, totalMb)
                            }
                        }

                        if (status == DownloadManager.STATUS_SUCCESSFUL || status == DownloadManager.STATUS_FAILED) {
                            isDownloading = false
                        }
                    }
                } else {
                    isDownloading = false 
                }
                cursor?.close()
                
                if (isDownloading) delay(1000) 
            }
        } catch (e: Exception) {
            // ★ 優化 2：攔截異常 (斷網、容量不足、引擎故障)，印出錯誤日誌並通知使用者
            e.printStackTrace()
            withContext(Dispatchers.Main) {
                Toast.makeText(appContext, "下載發生異常，請檢查網路連線或儲存空間", Toast.LENGTH_LONG).show()
            }
        }
    }

    // ★ 核心修復：直接跟 DownloadManager 拿最安全的系統級 URI，徹底拋棄 FileProvider！
    private fun installApkFromDownloadId(context: Context, downloadId: Long) {
        // ★ 優化 1：使用 applicationContext
        val appContext = context.applicationContext
        
        try {
            val downloadManager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val apkUri = downloadManager.getUriForDownloadedFile(downloadId)
            
            if (apkUri != null) {
                val intent = Intent(Intent.ACTION_VIEW)
                intent.setDataAndType(apkUri, "application/vnd.android.package-archive")
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) 
                
                appContext.startActivity(intent)
            } else {
                Toast.makeText(appContext, appContext.getString(R.string.update_auto_install_failed), Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(appContext, appContext.getString(R.string.update_auto_install_failed), Toast.LENGTH_LONG).show()
        }
    }
}