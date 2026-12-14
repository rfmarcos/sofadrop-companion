package com.rfmarcos.sofadrop.companion

import android.content.Context
import android.content.Intent
import android.util.Log
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object Updater {
    private const val TAG = "SofadropCompanion"
    const val REPO = "rfmarcos/sofadrop-companion"
    const val GITHUB_URL = "https://github.com/rfmarcos/sofadrop-companion"
    const val KOFI_URL = "https://ko-fi.com/rfmarcos"
    private const val CHECK_EVERY_MS = 12 * 60 * 60 * 1000L

    interface InstallListener {
        fun confirm(intent: Intent)
        fun failed(message: String)
    }

    sealed class CheckResult {
        data class UpToDate(val current: String) : CheckResult()
        data class Available(val version: String, val notes: String) : CheckResult()
        data class Error(val message: String) : CheckResult()
    }

    @Volatile
    var installListener: InstallListener? = null

    @Volatile
    var unheardFailure: String? = null

    fun isAvailable(context: Context): Boolean {
        val version = Prefs.getUpdateVersion(context)
        val url = Prefs.getUpdateApkUrl(context)
        return isNewer(version, BuildConfig.VERSION_NAME) && url.isNotBlank()
    }

    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(version: String) =
            version.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val diff = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (diff != 0) return diff > 0
        }
        return false
    }

    fun pickApkAsset(assets: List<Pair<String, String>>): String? =
        assets.firstOrNull { (name, url) ->
            name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()
        }?.second

    fun check(context: Context, force: Boolean = false): CheckResult {
        val now = System.currentTimeMillis()
        if (!force && (now - Prefs.getUpdateCheckedAt(context)) < CHECK_EVERY_MS) {
            return if (isAvailable(context)) {
                CheckResult.Available(Prefs.getUpdateVersion(context), Prefs.getUpdateNotes(context))
            } else {
                CheckResult.UpToDate(BuildConfig.VERSION_NAME)
            }
        }
        return try {
            val conn = (URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "SofadropCompanion/${BuildConfig.VERSION_NAME}")
            }
            try {
                val code = conn.responseCode
                if (code == 404) {
                    Prefs.setUpdateCheckedAt(context, now)
                    return CheckResult.UpToDate(BuildConfig.VERSION_NAME)
                }
                if (code !in 200..299) {
                    throw IOException("HTTP $code")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val version = json.optString("tag_name", "").removePrefix("v").trim()
                val notes = json.optString("body", "").trim()
                val assetsArr = json.optJSONArray("assets")
                val assets = buildList {
                    if (assetsArr != null) {
                        for (i in 0 until assetsArr.length()) {
                            val obj = assetsArr.optJSONObject(i) ?: continue
                            add(obj.optString("name", "") to obj.optString("browser_download_url", ""))
                        }
                    }
                }
                val apkUrl = pickApkAsset(assets).orEmpty()
                Prefs.setUpdateVersion(context, version)
                Prefs.setUpdateApkUrl(context, apkUrl)
                Prefs.setUpdateNotes(context, notes)
                Prefs.setUpdateCheckedAt(context, now)

                if (isNewer(version, BuildConfig.VERSION_NAME) && apkUrl.isNotBlank()) {
                    CheckResult.Available(version, notes)
                } else {
                    CheckResult.UpToDate(BuildConfig.VERSION_NAME)
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Update check failed", e)
            CheckResult.Error(e.message ?: e.javaClass.simpleName)
        }
    }
}
