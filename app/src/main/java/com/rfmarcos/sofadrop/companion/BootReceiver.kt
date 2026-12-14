package com.rfmarcos.sofadrop.companion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!SetupManager.hasWriteSecureSettings(context)) return

        if (Prefs.getWantAccessibility(context) && !SetupManager.isAccessibilityEnabled(context)) {
            SetupManager.enableAccessibilityService(context)
        }

        val mode = DeviceMode.detect(context)
        if (mode.usesDreamService && Prefs.isAutoRestoreScreensaver(context)) {
            val selected = Prefs.getSelectedScreensaver(context)
            if (!selected.isNullOrBlank()) {
                val current = ScreensaverManager.currentScreensaver(context)
                if (!ScreensaverManager.isSameComponent(current, selected)) {
                    ScreensaverManager.applyScreensaver(context, selected, mode)
                }
            }
        }
    }
}
