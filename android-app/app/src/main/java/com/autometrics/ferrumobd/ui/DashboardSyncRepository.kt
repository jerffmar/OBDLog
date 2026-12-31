package com.autometrics.ferrumobd.ui

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Offline-first repository for Ferrum Studio dashboard pages synced from `collector-rs`.
 */
class DashboardSyncRepository(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadCachedPages(): List<DashboardLayoutSpec> {
        val raw = prefs.getString(KEY_CACHE_JSON, null) ?: return emptyList()
        return DashboardStudioCodec.decodeSyncResponse(raw).filter { it.deletedAt.isNullOrBlank() }
    }

    suspend fun sync(serverUrl: String, email: String, deviceId: String): List<DashboardLayoutSpec> =
        withContext(Dispatchers.IO) {
            if (serverUrl.isBlank() || email.isBlank()) return@withContext loadCachedPages()
            var conn: HttpURLConnection? = null
            runCatching {
                val base = serverUrl.trimEnd('/')
                val encEmail = URLEncoder.encode(email, "UTF-8")
                val encDev = URLEncoder.encode(deviceId, "UTF-8")
                val url = URL("$base/api/dashboards?email=$encEmail&device_id=$encDev&include_deleted=false")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6_000
                    readTimeout = 6_000
                    setRequestProperty("Accept", "application/json")
                }
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return@runCatching loadCachedPages()
                val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                val parsed = DashboardStudioCodec.decodeSyncResponse(body).filter { it.deletedAt.isNullOrBlank() }
                prefs.edit().putString(KEY_CACHE_JSON, body).apply()
                parsed
            }.getOrElse {
                loadCachedPages()
            }.also {
                conn?.disconnect()
            }
        }

    companion object {
        private const val PREFS_NAME = "obdlog_studio_dashboards"
        private const val KEY_CACHE_JSON = "pages_cache_json"
    }
}
