package com.karol.readingsapp.core.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import kotlin.time.Duration.Companion.milliseconds

class AppUpdateManager(private val context: Context) {

    private val tagReleaseUrl = "https://api.github.com/repos/KarolAppStudio/ReadingsApp/releases/tags/ReadingsApp"
    private val latestReleaseUrl = "https://api.github.com/repos/KarolAppStudio/ReadingsApp/releases/latest"

    sealed class UpdateResult {
        data object NoUpdateAvailable : UpdateResult()
        data class NewUpdateAvailable(val version: String, val downloadUrl: String, val publishedAt: String) :
            UpdateResult()
        data class Error(val message: String) : UpdateResult()
    }

    suspend fun checkForUpdates(): UpdateResult = withContext(Dispatchers.IO) {
        try {
            val primaryUrl = URL(tagReleaseUrl)
            var connection = primaryUrl.openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/vnd.github.v3+json")
            connection.setRequestProperty("User-Agent", "ReadingsApp")

            if (connection.responseCode == HttpURLConnection.HTTP_NOT_FOUND) {
                val fallbackUrl = URL(latestReleaseUrl)
                connection = fallbackUrl.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept", "application/vnd.github.v3+json")
                connection.setRequestProperty("User-Agent", "ReadingsApp")
            }

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val jsonString = connection.inputStream.bufferedReader().use { it.readText() }
                val jsonObject = JSONObject(jsonString)
                val tagName = jsonObject.optString("tag_name", "ReadingsApp")
                val publishedAt = jsonObject.optString("published_at", "")
                val assets = jsonObject.optJSONArray("assets")
                var downloadUrl: String? = null

                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val assetName = asset.getString("name")
                        if (assetName.equals("ReadingsApp.apk", ignoreCase = true)) {
                            downloadUrl = asset.getString("browser_download_url")
                            break
                        } else if (assetName.endsWith(".apk") && (downloadUrl == null)) {
                            downloadUrl = asset.getString("browser_download_url")
                        }
                    }
                }

                if (isNewerThanCurrent(tagName, publishedAt) && (downloadUrl != null)) {
                    UpdateResult.NewUpdateAvailable(tagName, downloadUrl, publishedAt)
                } else {
                    UpdateResult.NoUpdateAvailable
                }
            } else {
                UpdateResult.Error("Failed to check for updates: ${connection.responseCode}")
            }
        } catch (e: Exception) {
            android.util.Log.e("AppUpdateManager", "Update check failed", e)
            UpdateResult.Error(e.message ?: "Unknown error")
        }
    }

    private fun isNewerThanCurrent(latestVersion: String, publishedAt: String): Boolean {
        try {
            val pInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            val currentVersion = pInfo.versionName ?: "1.0"

            // 1. Check by Version Name (Standard approach)
            if (isNewerVersion(latestVersion, currentVersion)) return true

            // 2. Check by Date & Time (User's specific requirement)
            val publishedInstant = Instant.parse(publishedAt)
            val lastUpdateTime = pInfo.lastUpdateTime
            val currentInstant = Instant.ofEpochMilli(lastUpdateTime)

            if (publishedInstant.isAfter(currentInstant)) {
                android.util.Log.d("AppUpdateManager", "Newer release found by date: $publishedAt > $currentInstant")
                return true
            }
        } catch (e: Exception) {
            android.util.Log.e("AppUpdateManager", "Failed to check version or date", e)
        }

        return false
    }

    internal fun isNewerVersion(latestVersion: String, currentVersion: String): Boolean {
        val latest = latestVersion.removePrefix("v").trim()
        val current = currentVersion.removePrefix("v").trim()

        if (latest == current) return false

        val latestParts = latest.split(".").mapNotNull { it.toIntOrNull() }
        val currentParts = current.split(".").mapNotNull { it.toIntOrNull() }

        for (i in 0 until minOf(latestParts.size, currentParts.size)) {
            if (latestParts[i] > currentParts[i]) return true
            if (latestParts[i] < currentParts[i]) return false
        }
        return latestParts.size > currentParts.size
    }

    fun downloadAndInstall(downloadUrl: String) {
        val destination = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "readings_app_update.apk")
        if (destination.exists()) destination.delete()

        val request = DownloadManager.Request(downloadUrl.toUri())
            .setTitle("Readings App Update")
            .setDescription("Downloading latest version...")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(destination))

        val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val downloadId = downloadManager.enqueue(request)

        val onComplete = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id == downloadId) {
                    installApk(destination)
                    try {
                        receiverContext.unregisterReceiver(this)
                    } catch (_: Exception) {}
                }
            }
        }

        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        ContextCompat.registerReceiver(
            context,
            onComplete,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )
    }

    suspend fun downloadAndInstallWithProgress(
        downloadUrl: String,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val destination = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "readings_app_update.apk")
        if (destination.exists()) destination.delete()

        val request = DownloadManager.Request(downloadUrl.toUri())
            .setTitle("Readings App Update")
            .setDescription("Downloading latest version...")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(destination))

        val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val downloadId = downloadManager.enqueue(request)

        val query = DownloadManager.Query().setFilterById(downloadId)

        while (true) {
            val cursor = downloadManager.query(query)
            if ((cursor != null) && cursor.moveToFirst()) {
                val bytesDownloadedIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val bytesTotalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)

                val bytesDownloaded = if (bytesDownloadedIdx >= 0) cursor.getInt(bytesDownloadedIdx) else 0
                val bytesTotal = if (bytesTotalIdx >= 0) cursor.getInt(bytesTotalIdx) else 0
                val status = if (statusIdx >= 0) cursor.getInt(statusIdx) else 0

                if (status == DownloadManager.STATUS_SUCCESSFUL) {
                    onProgress(1.0f)
                    cursor.close()
                    installApk(destination)
                    break
                } else if (status == DownloadManager.STATUS_FAILED) {
                    onProgress(-1.0f)
                    cursor.close()
                    break
                }

                if (bytesTotal > 0) {
                    val progress = bytesDownloaded.toFloat() / bytesTotal.toFloat()
                    onProgress(progress)
                }
                cursor.close()
            }
            delay(200.milliseconds)
        }
    }

    private fun installApk(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
