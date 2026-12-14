package com.rfmarcos.sofadrop.companion

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseReadyTest {

    @Test
    fun updaterVersionComparisonHandlesSemverPrefixAndSuffix() {
        assertTrue(Updater.isNewer("0.2.0", "0.1.0"))
        assertTrue(Updater.isNewer("1.0.10", "1.0.9"))
        assertTrue(Updater.isNewer("v1.1.0", "1.0.9"))
        assertTrue(Updater.isNewer("0.2.0-beta1", "0.1.0"))
        assertFalse(Updater.isNewer("0.1.0", "0.1.0"))
        assertFalse(Updater.isNewer("v0.1.0", "0.1.0"))
        assertFalse(Updater.isNewer("0.1.0", "0.2.0"))
    }

    @Test
    fun updaterPicksApkAssetOnly() {
        assertNull(Updater.pickApkAsset(emptyList()))
        assertNull(
            Updater.pickApkAsset(
                listOf(
                    "checksums.sha256" to "https://example.com/checksums.sha256",
                    "notes.txt" to "https://example.com/notes.txt",
                    "broken.apk" to "",
                ),
            ),
        )
        assertEquals(
            "https://example.com/sofadrop-companion.apk",
            Updater.pickApkAsset(
                listOf(
                    "sofadrop-companion.apk.sha256" to "https://example.com/sofadrop-companion.apk.sha256",
                    "sofadrop-companion.apk" to "https://example.com/sofadrop-companion.apk",
                ),
            ),
        )
    }

    @Test
    fun shortcutConflictAndPressPlansAllowSameKeyShortAndLong() {
        val key = KeyEvent.KEYCODE_MENU
        assertTrue(KeyPolicy.hasShortcutConflict(key, Prefs.TRIGGER_SHORT, key, Prefs.TRIGGER_SHORT))
        assertTrue(KeyPolicy.hasShortcutConflict(key, Prefs.TRIGGER_LONG, key, Prefs.TRIGGER_LONG))
        assertFalse(KeyPolicy.hasShortcutConflict(key, Prefs.TRIGGER_SHORT, key, Prefs.TRIGGER_LONG))
        assertFalse(KeyPolicy.hasShortcutConflict(0, Prefs.TRIGGER_SHORT, 0, Prefs.TRIGGER_SHORT))
        assertFalse(KeyPolicy.hasShortcutConflict(key, Prefs.TRIGGER_SHORT, KeyEvent.KEYCODE_INFO, Prefs.TRIGGER_SHORT))

        assertEquals(
            KeyPolicy.PressPlan.NONE,
            KeyPolicy.resolvePressPlan(false, Prefs.TRIGGER_SHORT, false, Prefs.TRIGGER_LONG),
        )
        assertEquals(
            KeyPolicy.PressPlan.FIRE_OPEN_NOW,
            KeyPolicy.resolvePressPlan(true, Prefs.TRIGGER_SHORT, false, Prefs.TRIGGER_SHORT),
        )
        assertEquals(
            KeyPolicy.PressPlan.HOLD_LONG_SS,
            KeyPolicy.resolvePressPlan(false, Prefs.TRIGGER_SHORT, true, Prefs.TRIGGER_LONG),
        )
        assertEquals(
            KeyPolicy.PressPlan.TAP_OPEN_HOLD_SS,
            KeyPolicy.resolvePressPlan(true, Prefs.TRIGGER_SHORT, true, Prefs.TRIGGER_LONG),
        )
        assertEquals(
            KeyPolicy.PressPlan.TAP_SS_HOLD_OPEN,
            KeyPolicy.resolvePressPlan(true, Prefs.TRIGGER_LONG, true, Prefs.TRIGGER_SHORT),
        )
    }

    @Test
    fun diagnosticsReportFormatsRequiredFieldsWithoutIp() {
        val snap = Diagnostics.Snapshot(
            companionVersion = "0.1.0",
            companionCode = 1,
            deviceModel = "Amazon AFTKRT",
            androidRelease = "11",
            sdkInt = 30,
            mode = DeviceMode.FIRE_OS_8,
            writeSecureSettings = true,
            overlay = true,
            writeSettings = true,
            installPackages = false,
            accessibilityEnabled = true,
            accessibilityConnected = true,
            sofadropPackage = "com.rfmarcos.sofadrop",
            sofadropVersion = "1.3.1",
            screensaverComponents = "com.amazon.ftv.screensaver/.app.services.ScreensaverService",
            screensaverDefault = "com.amazon.ftv.screensaver/.app.services.ScreensaverService",
            screensaverEnabled = 1,
            timeoutMs = 300_000L,
            fireOs8ReplaceAmbient = true,
            fireAmbientEnabled = 1,
            installedDreams = listOf("com.rfmarcos.sofadrop/.SofascreenService"),
        )
        val report = Diagnostics.formatReport(snap)
        assertTrue(report.contains("Sofadrop Companion: 0.1.0 (1)"))
        assertTrue(report.contains("Amazon AFTKRT | Android 11 (SDK 30) | FIRE_OS_8"))
        assertTrue(report.contains("SECURE=true, OVERLAY=true, WRITE_SETTINGS=true, INSTALL=false"))
        assertFalse(report.contains("READ_LOGS"))
        assertTrue(report.contains("Fire OS 8 replace Ambient: true (ambient_enabled=1)"))
        assertTrue(report.contains("com.rfmarcos.sofadrop/.SofascreenService"))
        assertFalse(report.contains("192.168."))
    }
}
