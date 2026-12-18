package com.karol.readingsapp.core.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import com.karol.readingsapp.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.Instant
import kotlin.time.Duration.Companion.milliseconds

class AppUpdateManager(private val context: Context) {

    private val webTagReleaseUrl = "https://github.com/KarolAppStudio/ReadingsApp/releases/tag/ReadingsApp"
    private val latestReleaseUrl = "https://api.github.com/repos/KarolAppStudio/ReadingsApp/releases/latest"
    private val directReleaseDownloadUrl = "https://github.com/KarolAppStudio/ReadingsApp/releases/download/ReadingsApp/ReadingsApp.apk"
    private val allowedHosts = setOf("github.com", "api.github.com", "raw.githubusercontent.com", "objects.githubusercontent.com")
    private val maxApkSizeBytes = 150 * 1024 * 1024L // 150 MB

    sealed class UpdateResult {
        data object NoUpdateAvailable : UpdateResult()
        data class NewUpdateAvailable(val version: String, val downloadUrl: String, val publishedAt: String) :
            UpdateResult()
        data class Error(val message: String) : UpdateResult()
    }

    private fun getApiUrl(urlStr: String): String {
        return if (urlStr.contains("/releases/tag/")) {
            urlStr.replace("github.com/", "api.github.com/repos/")
                .replace("/releases/tag/", "/releases/tags/")
        } else {
            urlStr
        }
    }

    fun hasCompletedUpdate(): Boolean {
        return try {
            val prefs = context.getSharedPreferences("app_update_prefs", Context.MODE_PRIVATE)
            val lastVersionCode = prefs.getLong("last_installed_version_code", -1L)
            val currentVersionCode = getInstalledPackageInfo().longVersionCode

            if (lastVersionCode == -1L) {
                prefs.edit { putLong("last_installed_version_code", currentVersionCode) }
                return false
            }

            if (currentVersionCode > lastVersionCode) {
                prefs.edit { putLong("last_installed_version_code", currentVersionCode) }
                return true
            }

            false
        } catch (e: Exception) {
            Log.e("AppUpdateManager", "Failed to check completed update", e)
            false
        }
    }

    suspend fun checkForUpdates(customUrl: String? = null): UpdateResult = withContext(Dispatchers.IO) {
        try {
            val targetReleaseUrl = customUrl ?: webTagReleaseUrl
            val apiReleaseUrl = getApiUrl(targetReleaseUrl)

            val primaryUrl = URL(apiReleaseUrl)
            var connection = primaryUrl.openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 15000
            connection.readTimeout = 15000
            connection.setRequestProperty("Accept", "application/vnd.github.v3+json")
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) ReadingsApp")

            var responseCode = connection.responseCode
            if (responseCode == HttpURLConnection.HTTP_NOT_FOUND || responseCode == HttpURLConnection.HTTP_FORBIDDEN) {
                val fallbackUrl = URL(latestReleaseUrl)
                connection = fallbackUrl.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.setRequestProperty("Accept", "application/vnd.github.v3+json")
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) ReadingsApp")
                responseCode = connection.responseCode
            }

            if (responseCode == HttpURLConnection.HTTP_OK) {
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
                        val size = asset.optLong("size", 0L)

                        if (size > maxApkSizeBytes) continue

                        if (assetName.equals("ReadingsApp.apk", ignoreCase = true)) {
                            downloadUrl = asset.getString("browser_download_url")
                            break
                        } else if (assetName.endsWith(".apk") && (downloadUrl == null)) {
                            downloadUrl = asset.getString("browser_download_url")
                        }
                    }
                }

                val targetUrl = downloadUrl ?: directReleaseDownloadUrl
                if (isHostAllowed(targetUrl) && isNewerThanCurrent(tagName, publishedAt)) {
                    UpdateResult.NewUpdateAvailable(tagName, targetUrl, publishedAt)
                } else {
                    UpdateResult.NoUpdateAvailable
                }
            } else if (responseCode == HttpURLConnection.HTTP_FORBIDDEN || responseCode == HttpURLConnection.HTTP_NOT_FOUND) {
                UpdateResult.NoUpdateAvailable
            } else {
                UpdateResult.Error("Failed to check for updates: $responseCode")
            }
        } catch (e: Exception) {
            Log.e("AppUpdateManager", "Update check failed", e)
            UpdateResult.Error(e.message ?: "Unknown error")
        }
    }

    private fun isHostAllowed(urlStr: String): Boolean {
        return try {
            val host = URL(urlStr).host.lowercase()
            allowedHosts.any { (host == it) || host.endsWith(".$it") }
        } catch (_: Exception) {
            false
        }
    }

    private fun isNewerThanCurrent(latestVersion: String, publishedAt: String): Boolean {
        try {
            val pInfo = getInstalledPackageInfo()
            val currentVersion = pInfo.versionName ?: "1.0"

            if (isNewerVersion(latestVersion, currentVersion)) return true

            if (publishedAt.isNotEmpty()) {
                val publishedInstant = Instant.parse(publishedAt)
                val lastUpdateTime = pInfo.lastUpdateTime
                val currentInstant = Instant.ofEpochMilli(lastUpdateTime)
                if (publishedInstant.isAfter(currentInstant)) {
                    return true
                }
            }
        } catch (e: Exception) {
            Log.e("AppUpdateManager", "Failed to check version or date", e)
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

    suspend fun downloadAndInstallWithProgress(
        downloadUrl: String,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        if (!isHostAllowed(downloadUrl)) {
            onProgress(-1.0f)
            return@withContext
        }

        val externalDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        if (externalDir == null) {
            onProgress(-1.0f)
            return@withContext
        }
        if (!externalDir.exists()) externalDir.mkdirs()

        val destination = File(externalDir, "ReadingsApp.apk")
        if (destination.exists()) destination.delete()

        val request = DownloadManager.Request(downloadUrl.toUri())
            .setTitle("Readings App Update")
            .setDescription("Downloading latest version...")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "ReadingsApp.apk")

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
                    verifyAndInstall(destination, onProgress)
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

    private fun verifyAndInstall(file: File, onProgress: (Float) -> Unit) {
        try {
            // 1. Anti-Rollback Protection: Verify version code
            val archiveInfo = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
                ?: throw SecurityException("Invalid APK archive")

            val downloadedVersionCode = archiveInfo.longVersionCode

            val installedInfo = getInstalledPackageInfo()
            val installedVersionCode = installedInfo.longVersionCode

            if (downloadedVersionCode < installedVersionCode) {
                file.delete()
                throw SecurityException("Downgrade attack detected: $downloadedVersionCode < $installedVersionCode")
            }

            // 2. Signing Certificate Verification: Exact-match signatures
            if (!verifySigningCertificate(file)) {
                file.delete()
                throw SecurityException("APK Signing Certificate mismatch! Rejecting untrusted APK.")
            }

            // 3. Launch System Package Installer
            installApk(file)
        } catch (e: Exception) {
            Log.e("AppUpdateManager", "APK verification failed", e)
            if (file.exists()) file.delete()
            onProgress(-1.0f)
        }
    }

    private fun verifySigningCertificate(downloadedApkFile: File): Boolean {
        try {
            val installedSignatures = getPackageSignatures(installedInfo = true, apkFile = null)
            val downloadedSignatures = getPackageSignatures(installedInfo = false, apkFile = downloadedApkFile)

            if (installedSignatures.isEmpty() || downloadedSignatures.isEmpty()) {
                Log.w("AppUpdateManager", "Signatures could not be retrieved. Installed: ${installedSignatures.size}, Downloaded: ${downloadedSignatures.size}")
                return BuildConfig.DEBUG
            }

            val installedHashes = installedSignatures.asSequence().map { sha256(it.toByteArray()) }.toSet()
            val downloadedHashes = downloadedSignatures.asSequence().map { sha256(it.toByteArray()) }.toSet()

            val hasMatch = installedHashes.intersect(downloadedHashes).isNotEmpty()
            if (!hasMatch && BuildConfig.DEBUG) {
                Log.w("AppUpdateManager", "Debug build detected: bypassing certificate mismatch between debug key and release key for update testing.")
                return true
            }
            return hasMatch
        } catch (e: Exception) {
            Log.e("AppUpdateManager", "Certificate check error", e)
            return BuildConfig.DEBUG
        }
    }

    @Suppress("DEPRECATION")
    private fun getPackageSignatures(installedInfo: Boolean, apkFile: File?): Array<Signature> {
        val pm = context.packageManager
        return if (installedInfo) {
            val info = pm.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
            )
            info.signingInfo?.apkContentsSigners
                ?: info.signatures
                ?: emptyArray()
        } else if (apkFile != null) {
            val info = pm.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.GET_SIGNATURES or PackageManager.GET_SIGNING_CERTIFICATES
            )
            info?.signingInfo?.apkContentsSigners
                ?: info?.signatures
                ?: emptyArray()
        } else {
            emptyArray()
        }
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(bytes)
        return hash.joinToString("") { "%02x".format(it) }
    }

    private fun getInstalledPackageInfo(): PackageInfo {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0L),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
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
