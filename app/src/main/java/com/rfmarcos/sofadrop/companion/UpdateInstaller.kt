package com.rfmarcos.sofadrop.companion

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import android.widget.Toast
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object UpdateInstaller {
    private const val TAG = "SofadropCompanion"

    fun install(context: Context) {
        val url = Prefs.getUpdateApkUrl(context)
        if (url.isBlank()) throw IOException("Missing APK URL")

        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                val conn = openFollowingRedirects(url)
                try {
                    val length = conn.contentLengthLong
                    conn.inputStream.use { input ->
                        session.openWrite("companion.apk", 0, if (length > 0) length else -1L).use { out ->
                            input.copyTo(out)
                            session.fsync(out)
                        }
                    }
                } finally {
                    conn.disconnect()
                }
                val callbackIntent = Intent(context, InstallResultReceiver::class.java)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val callback = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    callbackIntent,
                    flags,
                )
                session.commit(callback.intentSender)
            }
        } catch (e: Exception) {
            installer.abandonSession(sessionId)
            throw e
        }
    }

    private fun openFollowingRedirects(startUrl: String): HttpURLConnection {
        var currentUrl = startUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 60_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "SofadropCompanion/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw IOException("Redirect without Location")
                currentUrl = URL(URL(currentUrl), location).toString()
            } else if (code in 200..299) {
                return conn
            } else {
                conn.disconnect()
                throw IOException("HTTP $code")
            }
        }
        throw IOException("Too many redirects")
    }

    class InstallResultReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    val listener = Updater.installListener
                    when {
                        confirm == null -> fail(context, "No confirmation intent from Android")
                        listener != null -> listener.confirm(confirm)
                        else -> runCatching {
                            context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }.onFailure { e ->
                            fail(context, e.message ?: e.javaClass.simpleName)
                        }
                    }
                }
                PackageInstaller.STATUS_SUCCESS -> Unit
                else -> {
                    val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                        .orEmpty()
                        .ifBlank { "status $status" }
                    fail(context, msg)
                }
            }
        }

        private fun fail(context: Context, message: String) {
            Log.w(TAG, "Update install failed: $message")
            val listener = Updater.installListener
            if (listener != null) {
                listener.failed(message)
                return
            }
            Updater.unheardFailure = message
            Toast.makeText(context, context.getString(R.string.update_failed_msg, message), Toast.LENGTH_LONG).show()
        }
    }
}
