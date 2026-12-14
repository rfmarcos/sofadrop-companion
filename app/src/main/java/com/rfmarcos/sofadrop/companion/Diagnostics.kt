package com.rfmarcos.sofadrop.companion

import android.content.Context
import android.os.Build
import android.provider.Settings

object Diagnostics {

    data class Snapshot(
        val companionVersion: String,
        val companionCode: Int,
        val deviceModel: String,
        val androidRelease: String,
        val sdkInt: Int,
        val mode: DeviceMode,
        val writeSecureSettings: Boolean,
        val overlay: Boolean,
        val writeSettings: Boolean,
        val installPackages: Boolean,
        val accessibilityEnabled: Boolean,
        val accessibilityConnected: Boolean,
        val sofadropPackage: String?,
        val sofadropVersion: String?,
        val screensaverComponents: String?,
        val screensaverDefault: String?,
        val screensaverEnabled: Int?,
        val timeoutMs: Long,
        val fireOs8ReplaceAmbient: Boolean,
        val fireAmbientEnabled: Int? = null,
        val installedDreams: List<String>,
    )

    fun collect(context: Context, mode: DeviceMode = DeviceMode.detect(context)): Snapshot {
        val sofadropPkg = ScreensaverManager.findSofadropPackage(context)
        val sofadropVer = sofadropPkg?.let { pkg ->
            runCatching {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(pkg, 0).versionName
            }.getOrNull()
        }
        val writeSettings = runCatching { Settings.System.canWrite(context) }.getOrDefault(false)
        val ssEnabled = runCatching {
            Settings.Secure.getInt(context.contentResolver, "screensaver_enabled")
        }.getOrNull()

        return Snapshot(
            companionVersion = BuildConfig.VERSION_NAME,
            companionCode = BuildConfig.VERSION_CODE,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            mode = mode,
            writeSecureSettings = SetupManager.hasWriteSecureSettings(context),
            overlay = SetupManager.hasOverlayPermission(context),
            writeSettings = writeSettings,
            installPackages = SetupManager.canRequestPackageInstalls(context),
            accessibilityEnabled = SetupManager.isAccessibilityEnabled(context),
            accessibilityConnected = CompanionAccessibilityService.isConnected,
            sofadropPackage = sofadropPkg,
            sofadropVersion = sofadropVer,
            screensaverComponents = ScreensaverManager.currentScreensaver(context),
            screensaverDefault = ScreensaverManager.currentDefaultScreensaver(context),
            screensaverEnabled = ssEnabled,
            timeoutMs = ScreensaverManager.currentTimeoutMs(context, mode),
            fireOs8ReplaceAmbient = Prefs.isFireOs8ReplaceAmbient(context),
            fireAmbientEnabled = if (mode == DeviceMode.FIRE_OS_8) {
                runCatching {
                    Settings.Secure.getInt(context.contentResolver, "ambient_experience_enabled")
                }.getOrNull()
            } else {
                null
            },
            installedDreams = ScreensaverManager.listDreams(context).map { it.component },
        )
    }

    fun formatReport(s: Snapshot): String = buildString {
        appendLine("Sofadrop Companion: ${s.companionVersion} (${s.companionCode})")
        appendLine("Device: ${s.deviceModel} | Android ${s.androidRelease} (SDK ${s.sdkInt}) | ${s.mode}")
        appendLine(
            "Permissions: SECURE=${s.writeSecureSettings}, OVERLAY=${s.overlay}, " +
                "WRITE_SETTINGS=${s.writeSettings}, INSTALL=${s.installPackages}",
        )
        appendLine("Accessibility: enabled=${s.accessibilityEnabled}, connected=${s.accessibilityConnected}")
        appendLine("Sofadrop: ${s.sofadropPackage ?: "none"} (${s.sofadropVersion ?: "-"})")
        appendLine(
            "Screensaver: components=${s.screensaverComponents ?: "null"}, " +
                "default=${s.screensaverDefault ?: "null"}, enabled=${s.screensaverEnabled ?: "null"}, " +
                "timeoutMs=${s.timeoutMs}",
        )
        if (s.mode == DeviceMode.FIRE_OS_8) {
            appendLine("Fire OS 8 replace Ambient: ${s.fireOs8ReplaceAmbient} (ambient_enabled=${s.fireAmbientEnabled ?: "null"})")
        }
        appendLine("Dreams (${s.installedDreams.size}):")
        if (s.installedDreams.isEmpty()) {
            appendLine("  (none)")
        } else {
            s.installedDreams.forEach { appendLine("  - $it") }
        }
    }.trimEnd()
}
