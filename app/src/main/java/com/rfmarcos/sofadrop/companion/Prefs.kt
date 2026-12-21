package com.rfmarcos.sofadrop.companion

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private const val FILE = "companion_prefs"

    const val SCOPE_LAUNCHER = "launcher"
    const val SCOPE_ANYWHERE = "anywhere"
    const val TRIGGER_SHORT = "short"
    const val TRIGGER_LONG = "long"

    private const val KEY_ORIG_COMPONENTS = "orig_screensaver_components"
    private const val KEY_ORIG_DEFAULT = "orig_screensaver_default"
    private const val KEY_SELECTED_SCREENSAVER = "selected_screensaver"
    private const val KEY_AUTO_RESTORE = "auto_restore_screensaver"
    private const val KEY_FIRE_OS8_AMBIENT = "fire_os8_replace_ambient"
    private const val KEY_WANT_ACCESSIBILITY = "want_accessibility"
    private const val KEY_OPEN_WALLPAPER = "key_open_wallpaper"
    private const val KEY_OPEN_WALLPAPER_SCOPE = "scope_open_wallpaper"
    private const val KEY_OPEN_WALLPAPER_TRIGGER = "trigger_open_wallpaper"
    private const val KEY_START_SCREENSAVER = "key_start_screensaver"
    private const val KEY_START_SCREENSAVER_SCOPE = "scope_start_screensaver"
    private const val KEY_START_SCREENSAVER_TRIGGER = "trigger_start_screensaver"
    private const val KEY_UPDATE_VERSION = "update_version"
    private const val KEY_UPDATE_APK_URL = "update_apk_url"
    private const val KEY_UPDATE_NOTES = "update_notes"
    private const val KEY_UPDATE_CHECKED_AT = "update_checked_at"
    private const val KEY_LAST_WIRELESS_CONNECT_PORT = "last_wireless_connect_port"
    private const val KEY_ONBOARDING_DONE = "onboarding_done"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun getOriginalScreensaverComponents(context: Context): String? =
        prefs(context).getString(KEY_ORIG_COMPONENTS, null)

    fun getOriginalScreensaverDefault(context: Context): String? =
        prefs(context).getString(KEY_ORIG_DEFAULT, null)

    fun saveOriginalScreensaverIfEmpty(context: Context, components: String?, defaultComponent: String?) {
        val p = prefs(context)
        if (p.contains(KEY_ORIG_COMPONENTS)) return
        p.edit().apply {
            if (!components.isNullOrBlank()) putString(KEY_ORIG_COMPONENTS, components)
            if (!defaultComponent.isNullOrBlank()) putString(KEY_ORIG_DEFAULT, defaultComponent)
        }.apply()
    }

    fun getSelectedScreensaver(context: Context): String? =
        prefs(context).getString(KEY_SELECTED_SCREENSAVER, null)

    fun setSelectedScreensaver(context: Context, component: String?) {
        prefs(context).edit().apply {
            if (component.isNullOrBlank()) remove(KEY_SELECTED_SCREENSAVER)
            else putString(KEY_SELECTED_SCREENSAVER, component)
        }.apply()
    }

    fun isAutoRestoreScreensaver(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_RESTORE, true)

    fun setAutoRestoreScreensaver(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_RESTORE, enabled).apply()
    }

    fun isFireOs8ReplaceAmbient(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FIRE_OS8_AMBIENT, false)

    fun setFireOs8ReplaceAmbient(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FIRE_OS8_AMBIENT, enabled).apply()
    }

    fun getWantAccessibility(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WANT_ACCESSIBILITY, false)

    fun setWantAccessibility(context: Context, want: Boolean) {
        prefs(context).edit().putBoolean(KEY_WANT_ACCESSIBILITY, want).apply()
    }

    fun getKeyOpenWallpaper(context: Context): Int =
        prefs(context).getInt(KEY_OPEN_WALLPAPER, 0)

    fun setKeyOpenWallpaper(context: Context, keyCode: Int) {
        prefs(context).edit().putInt(KEY_OPEN_WALLPAPER, keyCode).apply()
    }

    fun getScopeOpenWallpaper(context: Context): String =
        prefs(context).getString(KEY_OPEN_WALLPAPER_SCOPE, SCOPE_LAUNCHER) ?: SCOPE_LAUNCHER

    fun setScopeOpenWallpaper(context: Context, scope: String) {
        prefs(context).edit().putString(KEY_OPEN_WALLPAPER_SCOPE, scope).apply()
    }

    fun getKeyStartScreensaver(context: Context): Int =
        prefs(context).getInt(KEY_START_SCREENSAVER, 0)

    fun setKeyStartScreensaver(context: Context, keyCode: Int) {
        prefs(context).edit().putInt(KEY_START_SCREENSAVER, keyCode).apply()
    }

    fun getScopeStartScreensaver(context: Context): String =
        prefs(context).getString(KEY_START_SCREENSAVER_SCOPE, SCOPE_LAUNCHER) ?: SCOPE_LAUNCHER

    fun setScopeStartScreensaver(context: Context, scope: String) {
        prefs(context).edit().putString(KEY_START_SCREENSAVER_SCOPE, scope).apply()
    }

    fun getTriggerOpenWallpaper(context: Context): String =
        prefs(context).getString(KEY_OPEN_WALLPAPER_TRIGGER, TRIGGER_SHORT) ?: TRIGGER_SHORT

    fun setTriggerOpenWallpaper(context: Context, trigger: String) {
        prefs(context).edit().putString(KEY_OPEN_WALLPAPER_TRIGGER, trigger).apply()
    }

    fun getTriggerStartScreensaver(context: Context): String =
        prefs(context).getString(KEY_START_SCREENSAVER_TRIGGER, TRIGGER_SHORT) ?: TRIGGER_SHORT

    fun setTriggerStartScreensaver(context: Context, trigger: String) {
        prefs(context).edit().putString(KEY_START_SCREENSAVER_TRIGGER, trigger).apply()
    }

    fun getUpdateVersion(context: Context): String =
        prefs(context).getString(KEY_UPDATE_VERSION, "").orEmpty()

    fun setUpdateVersion(context: Context, version: String) {
        prefs(context).edit().putString(KEY_UPDATE_VERSION, version).apply()
    }

    fun getUpdateApkUrl(context: Context): String =
        prefs(context).getString(KEY_UPDATE_APK_URL, "").orEmpty()

    fun setUpdateApkUrl(context: Context, url: String) {
        prefs(context).edit().putString(KEY_UPDATE_APK_URL, url).apply()
    }

    fun getUpdateNotes(context: Context): String =
        prefs(context).getString(KEY_UPDATE_NOTES, "").orEmpty()

    fun setUpdateNotes(context: Context, notes: String) {
        prefs(context).edit().putString(KEY_UPDATE_NOTES, notes).apply()
    }

    fun getUpdateCheckedAt(context: Context): Long =
        prefs(context).getLong(KEY_UPDATE_CHECKED_AT, 0L)

    fun setUpdateCheckedAt(context: Context, at: Long) {
        prefs(context).edit().putLong(KEY_UPDATE_CHECKED_AT, at).apply()
    }

    fun lastWirelessConnectPort(context: Context): Int? =
        prefs(context).getInt(KEY_LAST_WIRELESS_CONNECT_PORT, -1).takeIf { it in 1024..65535 }

    fun setLastWirelessConnectPort(context: Context, port: Int) {
        if (port in 1024..65535) {
            prefs(context).edit().putInt(KEY_LAST_WIRELESS_CONNECT_PORT, port).apply()
        }
    }

    fun isOnboardingDone(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ONBOARDING_DONE, false)

    fun setOnboardingDone(context: Context, done: Boolean) {
        prefs(context).edit().putBoolean(KEY_ONBOARDING_DONE, done).apply()
    }

    fun clearAll(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
