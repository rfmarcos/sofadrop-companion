package com.rfmarcos.sofadrop.companion

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

data class DreamOption(
    val component: String,
    val label: String,
    val isSofadrop: Boolean,
    val isOriginal: Boolean,
)

object ScreensaverManager {
    private const val ACTION_DREAM_SERVICE = "android.service.dreams.DreamService"
    private const val KEY_SCREENSAVER_COMPONENTS = "screensaver_components"
    private const val KEY_SCREENSAVER_DEFAULT = "screensaver_default_component"
    private const val KEY_SCREENSAVER_ENABLED = "screensaver_enabled"
    private const val KEY_CONTEXTUAL_TIMEOUT = "contextual_screen_off_timeout"
    private const val ACTION_OPEN_WALLPAPER = "com.rfmarcos.sofadrop.ACTION_OPEN_CURRENT_WALLPAPER"
    private const val SOFASCREEN_ACTIVITY = "com.rfmarcos.sofadrop.SofascreenActivity"
    const val NEVER_TIMEOUT_THRESHOLD_MS = 24L * 60L * 60L * 1000L

    val SOFADROP_PACKAGES = listOf("com.rfmarcos.sofadrop", "com.rfmarcos.sofadrop.dev")

    fun isNeverTimeoutMs(millis: Long): Boolean = millis <= 0L || millis >= NEVER_TIMEOUT_THRESHOLD_MS

    fun findSofadropPackage(context: Context): String? =
        SOFADROP_PACKAGES.firstOrNull { pkg ->
            runCatching {
                context.packageManager.getPackageInfo(pkg, 0)
                true
            }.getOrDefault(false)
        }

    fun isSofadropComponent(component: String): Boolean {
        val pkg = ComponentName.unflattenFromString(component.trim())?.packageName ?: return false
        return pkg in SOFADROP_PACKAGES
    }

    fun isSameComponent(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        val ca = ComponentName.unflattenFromString(a.trim()) ?: return a.trim() == b.trim()
        val cb = ComponentName.unflattenFromString(b.trim()) ?: return a.trim() == b.trim()
        return ca == cb
    }

    fun currentScreensaver(context: Context): String? = runCatching {
        Settings.Secure.getString(context.contentResolver, KEY_SCREENSAVER_COMPONENTS)
            ?.split(',')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun currentDefaultScreensaver(context: Context): String? = runCatching {
        Settings.Secure.getString(context.contentResolver, KEY_SCREENSAVER_DEFAULT)
            ?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun ensureOriginalSaved(context: Context) {
        Prefs.saveOriginalScreensaverIfEmpty(
            context,
            currentScreensaver(context),
            currentDefaultScreensaver(context),
        )
    }

    fun listDreams(context: Context): List<DreamOption> {
        val pm = context.packageManager
        val original = Prefs.getOriginalScreensaverComponents(context) ?: currentScreensaver(context)
        val seen = linkedMapOf<String, DreamOption>()
        val resolves = pm.queryIntentServices(Intent(ACTION_DREAM_SERVICE), PackageManager.MATCH_ALL)
        for (info in resolves) {
            val svc = info.serviceInfo ?: continue
            val cn = ComponentName(svc.packageName, svc.name)
            val flat = cn.flattenToString()
            if (flat in seen) continue
            val appLabel = runCatching { svc.applicationInfo.loadLabel(pm).toString() }.getOrNull().orEmpty()
            val svcLabel = runCatching { info.loadLabel(pm).toString() }.getOrNull().orEmpty()
            val label = when {
                svcLabel.isNotBlank() && appLabel.isNotBlank() && !svcLabel.equals(appLabel, ignoreCase = true) ->
                    "$appLabel ($svcLabel)"
                svcLabel.isNotBlank() -> svcLabel
                appLabel.isNotBlank() -> appLabel
                else -> svc.packageName
            }
            seen[flat] = DreamOption(
                component = flat,
                label = label,
                isSofadrop = svc.packageName in SOFADROP_PACKAGES,
                isOriginal = isSameComponent(flat, original),
            )
        }
        return sortDreams(seen.values.toList())
    }

    internal fun sortDreams(options: List<DreamOption>): List<DreamOption> =
        options.sortedWith(
            compareByDescending<DreamOption> { it.isSofadrop }
                .thenByDescending { it.isOriginal }
                .thenBy { it.label.lowercase() }
                .thenBy { it.component },
        )

    fun applyScreensaver(context: Context, component: String, mode: DeviceMode): Boolean {
        ensureOriginalSaved(context)
        val ok = runCatching {
            val resolver = context.contentResolver
            Settings.Secure.putString(resolver, KEY_SCREENSAVER_COMPONENTS, component)
            Settings.Secure.putInt(resolver, KEY_SCREENSAVER_ENABLED, 1)
            if (mode.isFireTv) {
                Settings.Secure.putString(resolver, KEY_SCREENSAVER_DEFAULT, component)
            }
            true
        }.getOrDefault(false)
        if (ok) Prefs.setSelectedScreensaver(context, component)
        return ok
    }

    fun currentTimeoutMs(context: Context, mode: DeviceMode): Long {
        if (mode.isFireTv) {
            val contextual = runCatching {
                Settings.Secure.getLong(context.contentResolver, KEY_CONTEXTUAL_TIMEOUT)
            }.getOrNull()
            if (contextual != null && contextual > 0L) return contextual
        }
        return runCatching {
            Settings.System.getLong(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT)
        }.getOrDefault(300_000L)
    }

    fun applyTimeoutMs(context: Context, mode: DeviceMode, millis: Long): Boolean {
        val sysOk = runCatching {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, millis.toInt())
        }.getOrDefault(false)
        if (!mode.isFireTv) {
            return sysOk
        }
        val secOk = runCatching {
            Settings.Secure.putLong(context.contentResolver, KEY_CONTEXTUAL_TIMEOUT, millis)
        }.getOrDefault(false)
        return secOk || sysOk
    }

    fun launchSofadropScreensaver(context: Context): Boolean {
        val pkg = findSofadropPackage(context) ?: return false
        return runCatching {
            val intent = Intent()
                .setComponent(ComponentName(pkg, SOFASCREEN_ACTIVITY))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun launchOpenCurrentWallpaper(context: Context): Boolean {
        val pm = context.packageManager
        val intent = SOFADROP_PACKAGES.firstNotNullOfOrNull { pkg ->
            Intent(ACTION_OPEN_WALLPAPER)
                .setPackage(pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .takeIf { it.resolveActivity(pm) != null }
        } ?: return false
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
