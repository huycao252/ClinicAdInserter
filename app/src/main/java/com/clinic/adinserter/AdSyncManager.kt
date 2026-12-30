package com.clinic.adinserter

import android.content.Context
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object AdSyncManager {

    private const val PREF_NAME = "clinic_ad_prefs"
    private const val KEY_SYNC_URL = "sync_json_url"
    private const val KEY_LAST_SYNC_STATUS = "last_sync_status"

    const val DEFAULT_SYNC_URL = "https://nhakhoathsbscaoquanghuy.com/tv-ads/ads.json"

    private val executor = Executors.newSingleThreadExecutor()

    fun getAdDirectory(context: Context): File {
        val dir = File(context.getExternalFilesDir(null), "ClinicAds")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getSyncUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_SYNC_URL, DEFAULT_SYNC_URL) ?: DEFAULT_SYNC_URL
    }

    fun setSyncUrl(context: Context, url: String) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_SYNC_URL, url.trim()).apply()
    }

    fun getLastSyncStatus(context: Context): String {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LAST_SYNC_STATUS, "Chưa đồng bộ lần nào") ?: ""
    }

    private fun saveSyncStatus(context: Context, status: String) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LAST_SYNC_STATUS, status).apply()
    }

    fun syncAsync(context: Context, onComplete: ((String) -> Unit)? = null) {
        val appContext = context.applicationContext
        executor.execute {
            val result = syncNow(appContext)
            saveSyncStatus(appContext, result)
            onComplete?.invoke(result)
        }
    }

    private fun syncNow(context: Context): String {
        val syncUrl = getSyncUrl(context)
        if (syncUrl.isBlank()) return "Chưa nhập link ads.json"

        return try {
            val jsonText = fetchText(syncUrl)
            val jsonArray = JSONArray(jsonText)
            if (jsonArray.length() == 0) {
                return "Danh sách ads.json trống"
            }

            val adDir = getAdDirectory(context)
            val validFileNames = mutableSetOf<String>()
            var downloadedCount = 0

            for (i in 0 until jsonArray.length()) {
                val item = jsonArray.getJSONObject(i)
                val rawName = item.optString("name", "").trim()
                val fileUrl = item.optString("url", "").trim()
                if (rawName.isEmpty() || fileUrl.isEmpty()) continue

                val safeName = if (rawName.endsWith(".mp4", ignoreCase = true)) rawName else "$rawName.mp4"
                validFileNames.add(safeName)

                val targetFile = File(adDir, safeName)
                if (!targetFile.exists() || targetFile.length() == 0L) {
                    val tempFile = File(adDir, "$safeName.tmp")
                    if (downloadFile(fileUrl, tempFile)) {
                        if (targetFile.exists()) targetFile.delete()
                        tempFile.renameTo(targetFile)
                        downloadedCount++
                    } else {
                        tempFile.delete()
                    }
                }
            }

            var deletedCount = 0
            adDir.listFiles { f -> f.isFile && f.extension.equals("mp4", ignoreCase = true) }?.forEach { localFile ->
                if (!validFileNames.contains(localFile.name)) {
                    if (localFile.delete()) deletedCount++
                }
            }

            "Đồng bộ OK: +$downloadedCount mới, -$deletedCount cũ (Tổng ${validFileNames.size} clip)"
        } catch (e: Exception) {
            "Lỗi đồng bộ: ${e.message ?: "Không kết nối được"}"
        }
    }

    private fun fetchText(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 15000
            instanceFollowRedirects = true
        }
        return try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw RuntimeException("HTTP ${conn.responseCode}")
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadFile(urlString: String, destFile: File): Boolean {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = true
        }
        return try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return false
            conn.inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(8192)
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        output.write(buffer, 0, bytesRead)
                    }
                    output.flush()
                }
            }
            destFile.length() > 0L
        } catch (e: Exception) {
            false
        } finally {
            conn.disconnect()
        }
    }
}
