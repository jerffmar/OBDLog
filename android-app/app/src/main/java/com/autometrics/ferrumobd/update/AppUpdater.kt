package com.autometrics.ferrumobd.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class RemoteApkInfo(
    val versionCode: Int,
    val versionName: String,
    val builtAt: String?,
    val sha: String? = null,
)

class AppUpdater(private val appContext: Context) {

    companion object {
        fun isUpdateAvailable(
            localVersionCode: Int,
            localSha: String?,
            remote: RemoteApkInfo?,
        ): Boolean {
            if (remote == null || remote.versionCode <= 0) return false
            if (remote.versionCode > localVersionCode) return true
            if (remote.versionCode < localVersionCode) return false

            val localClean = localSha?.trim().orEmpty()
            val remoteClean = remote.sha?.trim().orEmpty()
            if (
                localClean.isNotBlank() &&
                remoteClean.isNotBlank() &&
                !localClean.equals("unknown", ignoreCase = true) &&
                !remoteClean.equals("unknown", ignoreCase = true) &&
                !localClean.equals("dev", ignoreCase = true)
            ) {
                return !remoteClean.equals(localClean, ignoreCase = true)
            }
            return false
        }
    }

    private val updatesDir: File by lazy {
        File(appContext.cacheDir, "updates").apply { mkdirs() }
    }

    fun cachedApkFile(): File = File(updatesDir, "obdlog.apk")

    suspend fun fetchRemoteVersion(serverUrl: String): RemoteApkInfo? = withContext(Dispatchers.IO) {
        val base = serverUrl.trim().trimEnd('/')
        if (base.isEmpty()) return@withContext null
        val url = "$base/downloads/version.json?t=${System.currentTimeMillis()}"
        runCatching {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.requestMethod = "GET"
            try {
                if (conn.responseCode != 200) return@runCatching null
                val raw = conn.inputStream.bufferedReader().use { it.readText() }
                if (raw.isBlank()) return@runCatching null
                val json = JSONObject(raw)
                RemoteApkInfo(
                    versionCode = json.optInt("versionCode", 0),
                    versionName = json.optString("versionName", ""),
                    builtAt = json.optString("builtAt", "").takeIf { it.isNotBlank() },
                    sha = json.optString("sha", "").takeIf { it.isNotBlank() },
                )
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    suspend fun downloadLatestApk(
        serverUrl: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val base = serverUrl.trim().trimEnd('/')
        val url = "$base/downloads/obdlog.apk?t=${System.currentTimeMillis()}"
        val tmpFile = File(updatesDir, "obdlog.apk.tmp")
        val targetFile = cachedApkFile()
        if (tmpFile.exists()) tmpFile.delete()

        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 20000
        conn.requestMethod = "GET"
        try {
            val code = conn.responseCode
            if (code != 200) {
                throw IOException("Falha ao baixar APK ($code)")
            }
            val total = conn.contentLengthLong.takeIf { it > 0L }
            val buffer = ByteArray(128 * 1024)
            var downloaded = 0L
            var lastEmitMs = 0L

            conn.inputStream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 150L) {
                            lastEmitMs = now
                            onProgress(downloaded, total)
                        }
                    }
                    output.flush()
                }
            }
            onProgress(downloaded, total ?: downloaded)
        } finally {
            conn.disconnect()
        }

        if (!isValidApkZip(tmpFile)) {
            tmpFile.delete()
            throw IOException("Arquivo baixado não é um pacote APK válido")
        }

        if (targetFile.exists()) targetFile.delete()
        if (!tmpFile.renameTo(targetFile)) {
            tmpFile.copyTo(targetFile, overwrite = true)
            tmpFile.delete()
        }
        targetFile
    }

    fun installApk(activityContext: Context, apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activityContext.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activityContext.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.startActivity(settingsIntent)
            return false
        }

        val apkUri = FileProvider.getUriForFile(
            activityContext,
            "${activityContext.packageName}.fileprovider",
            apkFile,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activityContext.startActivity(installIntent)
        return true
    }

    private fun isValidApkZip(file: File): Boolean {
        if (!file.exists() || file.length() < 1024L) return false
        val magic = ByteArray(4)
        file.inputStream().use { input ->
            if (input.read(magic) < 4) return false
        }
        return magic[0] == 0x50.toByte() &&
            magic[1] == 0x4B.toByte() &&
            magic[2] == 0x03.toByte() &&
            magic[3] == 0x04.toByte()
    }
}
