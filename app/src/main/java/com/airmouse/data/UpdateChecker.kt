package com.airmouse.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val RELEASES_LATEST_URL =
    "https://api.github.com/repos/JohnssNoww001/Airmouse/releases/latest"

@Serializable
private data class GitHubRelease(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val assets: List<GitHubAsset> = emptyList()
)

@Serializable
private data class GitHubAsset(
    val name: String = "",
    @SerialName("browser_download_url") val downloadUrl: String = "",
    val size: Long = 0L
)

data class AvailableUpdate(
    val versionTag: String,
    val title: String,
    val notes: String,
    val apkUrl: String?,
    val releasePageUrl: String
)

sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data object UpToDate : UpdateStatus
    data object NoReleasesYet : UpdateStatus
    data class UpdateAvailable(val update: AvailableUpdate) : UpdateStatus
    data class Downloading(val progress: Float) : UpdateStatus
    data class Error(val message: String) : UpdateStatus
}

object UpdateChecker {
    private val json = Json { ignoreUnknownKeys = true }

    fun getCurrentVersionName(context: Context): String = runCatching {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        info.versionName ?: "1.0.0"
    }.getOrDefault("1.0.0")

    suspend fun checkForUpdate(currentVersion: String): UpdateStatus = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(RELEASES_LATEST_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 7000
                readTimeout = 7000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "AirMouse-Android/$currentVersion")
            }

            when (conn.responseCode) {
                404 -> return@withContext UpdateStatus.NoReleasesYet
                in 200..299 -> {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val release = json.decodeFromString<GitHubRelease>(body)
                    val remoteTag = release.tagName.ifBlank { return@withContext UpdateStatus.UpToDate }
                    if (isNewerVersion(remoteTag, currentVersion)) {
                        val apkAsset = release.assets.firstOrNull {
                            it.name.endsWith(".apk", ignoreCase = true)
                        }
                        return@withContext UpdateStatus.UpdateAvailable(
                            AvailableUpdate(
                                versionTag = remoteTag,
                                title = release.name.ifBlank { "AirMouse $remoteTag" },
                                notes = release.body.trim().take(280),
                                apkUrl = apkAsset?.downloadUrl,
                                releasePageUrl = release.htmlUrl
                            )
                        )
                    }
                    UpdateStatus.UpToDate
                }
                else -> UpdateStatus.Error("Server returned HTTP ${conn.responseCode}")
            }
        } catch (e: Exception) {
            UpdateStatus.Error("Couldn't check for updates. Check your internet connection.")
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun downloadAndInstall(
        context: Context,
        update: AvailableUpdate,
        onProgress: (Float) -> Unit
    ): UpdateStatus = withContext(Dispatchers.IO) {
        val apkUrl = update.apkUrl
        if (apkUrl.isNullOrBlank()) {
            withContext(Dispatchers.Main) {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(update.releasePageUrl))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
            return@withContext UpdateStatus.UpdateAvailable(update)
        }

        // Ask Android to allow installing unknown apps from AirMouse if needed
        if (!context.packageManager.canRequestPackageInstalls()) {
            withContext(Dispatchers.Main) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(permIntent) }
            }
            return@withContext UpdateStatus.Error("Allow 'Install unknown apps' for AirMouse, then tap Update again.")
        }

        var conn: HttpURLConnection? = null
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { runCatching { it.delete() } }
            val safeTag = update.versionTag.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val target = File(updatesDir, "AirMouse-$safeTag.apk")

            conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10000
                readTimeout = 20000
                setRequestProperty("User-Agent", "AirMouse-Android")
            }
            if (conn.responseCode !in 200..299) {
                return@withContext UpdateStatus.Error("Download failed (HTTP ${conn.responseCode})")
            }

            val total = conn.contentLengthLong.coerceAtLeast(1L)
            var downloaded = 0L
            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
            withContext(Dispatchers.Main) {
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(installIntent)
            }
            UpdateStatus.UpdateAvailable(update)
        } catch (e: Exception) {
            UpdateStatus.Error("Update download failed: ${e.message ?: "unknown error"}")
        } finally {
            conn?.disconnect()
        }
    }

    /** Compares dotted numeric versions like "v1.2.0" vs "1.0.3". */
    fun isNewerVersion(remote: String, local: String): Boolean {
        val r = parseParts(remote)
        val l = parseParts(local)
        val maxLen = maxOf(r.size, l.size)
        for (i in 0 until maxLen) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }

    private fun parseParts(tag: String): List<Int> =
        tag.trim().removePrefix("v").removePrefix("V")
            .substringBefore("-")
            .split(".")
            .map { it.toIntOrNull() ?: 0 }
}
