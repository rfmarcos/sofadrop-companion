package com.rfmarcos.sofadrop.companion

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import java.net.Inet4Address
import java.net.NetworkInterface

object SetupManager {
    const val ACCESSIBILITY_SERVICE_CLASS = "com.rfmarcos.sofadrop.companion.CompanionAccessibilityService"

    fun serviceComponent(context: Context): String =
        "${context.packageName}/$ACCESSIBILITY_SERVICE_CLASS"

    fun hasWriteSecureSettings(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun hasOverlayPermission(context: Context): Boolean =
        Settings.canDrawOverlays(context)

    fun canRequestPackageInstalls(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    fun isAccessibilityEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
        if (!enabled) return false
        val services = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        return AccessibilityServicesCodec.contains(services, serviceComponent(context))
    }

    fun isAdbEnabled(context: Context): Boolean =
        Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1

    fun hasAlwaysOnVpn(context: Context): Boolean = runCatching {
        val app = Settings.Secure.getString(context.contentResolver, "always_on_vpn_app")
        !app.isNullOrBlank() && app != context.packageName
    }.getOrDefault(false)

    fun hasActiveOtherVpn(context: Context): Boolean {
        val ifaceVpn = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().any { ni ->
                val name = ni.name.orEmpty()
                ni.isUp && name.matches(Regex("(tun|ppp|wg|tailscale|ipsec)[0-9]*"))
            }
        }.getOrDefault(false)
        if (ifaceVpn) return true
        return runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
            @Suppress("DEPRECATION")
            cm.allNetworks.any { network ->
                cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }
        }.getOrDefault(false)
    }

    fun localIpAddress(context: Context): String? {
        runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val link = cm?.getLinkProperties(cm.activeNetwork)
            link?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
        }.getOrNull()?.let { return it }

        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull()
    }

    fun setupCommands(pkg: String): List<String> = listOf(
        // Android 11+ (AppOpsService) SIGKILLs the target app immediately when
        // REQUEST_INSTALL_PACKAGES changes, which would kill Companion mid-setup.
        "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS",
        "appops set $pkg SYSTEM_ALERT_WINDOW allow",
        "appops set $pkg WRITE_SETTINGS allow",
        "dumpsys deviceidle whitelist +$pkg",
    )

    fun enableAccessibilityService(context: Context): Boolean {
        val ok = runCatching {
            val resolver = context.contentResolver
            val current = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            val updated = AccessibilityServicesCodec.add(current, serviceComponent(context))
            Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, updated)
            Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            true
        }.getOrDefault(false)
        if (ok) Prefs.setWantAccessibility(context, true)
        return ok
    }

    fun disableAccessibilityService(context: Context): Boolean {
        Prefs.setWantAccessibility(context, false)
        return runCatching {
            val resolver = context.contentResolver
            val current = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            val updated = AccessibilityServicesCodec.remove(current, serviceComponent(context))
            Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, updated)
            true
        }.getOrDefault(false)
    }

    fun manualAdbCommands(context: Context, mode: DeviceMode): String {
        val ip = localIpAddress(context) ?: "TV-IP"
        val pkg = context.packageName
        val header = if (mode.usesDirectSelfAdb()) {
            "adb connect $ip:5555"
        } else {
            "adb pair $ip:PAIRING_PORT\nadb connect $ip:PORT"
        }
        val shellLines = setupCommands(pkg).joinToString("\n") { "adb shell $it" }
        return "$header\n$shellLines"
    }

    fun undoAll(context: Context) {
        disableAccessibilityService(context)
        val origComponents = Prefs.getOriginalScreensaverComponents(context)
        val origDefault = Prefs.getOriginalScreensaverDefault(context)
        if (hasWriteSecureSettings(context)) {
            runCatching {
                val resolver = context.contentResolver
                if (!origComponents.isNullOrBlank()) {
                    Settings.Secure.putString(resolver, "screensaver_components", origComponents)
                }
                if (!origDefault.isNullOrBlank()) {
                    Settings.Secure.putString(resolver, "screensaver_default_component", origDefault)
                }
            }
        }
        Prefs.clearAll(context)
    }
}
