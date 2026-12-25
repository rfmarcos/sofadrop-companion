package com.rfmarcos.sofadrop.companion

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionLogicTest {

    @Test
    fun deviceModeDetectsFireTvGoogleTvAndAndroidTv() {
        assertEquals(DeviceMode.FIRE_OS_8, DeviceMode.detect(isFireTv = true, isGoogleTv = false, sdkInt = 30, hasDreamPicker = false))
        assertEquals(DeviceMode.FIRE_OS_7, DeviceMode.detect(isFireTv = true, isGoogleTv = false, sdkInt = 28, hasDreamPicker = false))
        assertEquals(DeviceMode.FIRE_OS_7, DeviceMode.detect(isFireTv = true, isGoogleTv = false, sdkInt = 25, hasDreamPicker = false))
        assertTrue(DeviceMode.FIRE_OS_7.usesDirectSelfAdb(sdkInt = 25))
        assertFalse(DeviceMode.FIRE_OS_7.supportsWirelessPairing(sdkInt = 25))
        assertTrue(DeviceMode.FIRE_OS_7.usesDreamService)
        assertEquals(DeviceMode.GOOGLE_TV, DeviceMode.detect(isFireTv = false, isGoogleTv = true, sdkInt = 34, hasDreamPicker = false))
        assertEquals(DeviceMode.ANDROID_TV, DeviceMode.detect(isFireTv = false, isGoogleTv = false, sdkInt = 30, hasDreamPicker = true))
        assertEquals(DeviceMode.GOOGLE_TV, DeviceMode.detect(isFireTv = false, isGoogleTv = false, sdkInt = 33, hasDreamPicker = false))
    }

    @Test
    fun accessibilityServicesCodecPreservesOtherServices() {
        val existing = "com.spocky.projengmenu/.services.ProjectivyAccessibilityService:com.klevico.monet/com.klevico.monet.LauncherAccessibilityService:app.homeredirect.tv/app.homeredirect.tv.RedirectService"
        val ours = "com.rfmarcos.sofadrop.companion/com.rfmarcos.sofadrop.companion.CompanionAccessibilityService"

        assertFalse(AccessibilityServicesCodec.contains(existing, ours))

        val added = AccessibilityServicesCodec.add(existing, ours)
        assertTrue(AccessibilityServicesCodec.contains(added, ours))
        assertEquals("$existing:$ours", added)

        // Adding again does not duplicate
        assertEquals(added, AccessibilityServicesCodec.add(added, ours))

        // Removing removes only ours and preserves the exact existing string
        assertEquals(existing, AccessibilityServicesCodec.remove(added, ours))

        // Null/blank handling
        assertEquals(ours, AccessibilityServicesCodec.add(null, ours))
        assertEquals(ours, AccessibilityServicesCodec.add("  : : ", ours))
        assertEquals("", AccessibilityServicesCodec.remove("", ours))
        assertEquals("", AccessibilityServicesCodec.remove(ours, ours))
    }

    @Test
    fun keyPolicyChecksReservedKeysScopeAndAmbientCooldown() {
        assertFalse(KeyPolicy.isAllowedForMapping(0))
        assertFalse(KeyPolicy.isAllowedForMapping(KeyEvent.KEYCODE_BACK))
        assertFalse(KeyPolicy.isAllowedForMapping(KeyEvent.KEYCODE_HOME))
        assertFalse(KeyPolicy.isAllowedForMapping(KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(KeyPolicy.isAllowedForMapping(KeyEvent.KEYCODE_VOLUME_UP))
        assertTrue(KeyPolicy.isAllowedForMapping(KeyEvent.KEYCODE_INFO))
        assertTrue(KeyPolicy.isAllowedForMapping(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertTrue(KeyPolicy.isAllowedForMapping(KeyEvent.KEYCODE_PROG_RED))

        // Scope filtering
        assertTrue(KeyPolicy.shouldTrigger(KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_INFO, Prefs.SCOPE_LAUNCHER, isInLauncher = true))
        assertFalse(KeyPolicy.shouldTrigger(KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_INFO, Prefs.SCOPE_LAUNCHER, isInLauncher = false))
        assertTrue(KeyPolicy.shouldTrigger(KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_INFO, Prefs.SCOPE_ANYWHERE, isInLauncher = false))
        assertFalse(KeyPolicy.shouldTrigger(0, KeyEvent.KEYCODE_INFO, Prefs.SCOPE_ANYWHERE, isInLauncher = true))

        // Ambient replacement cooldown
        assertFalse(KeyPolicy.shouldReplaceAmbient(enabled = false, pkg = KeyPolicy.AMBIENT_PACKAGE, nowMs = 5000L, lastLaunchMs = -1L))
        assertFalse(KeyPolicy.shouldReplaceAmbient(enabled = true, pkg = "com.klevico.monet", nowMs = 5000L, lastLaunchMs = -1L))
        assertTrue(KeyPolicy.shouldReplaceAmbient(enabled = true, pkg = KeyPolicy.AMBIENT_PACKAGE, nowMs = 1000L, lastLaunchMs = -1L))
        assertFalse(KeyPolicy.shouldReplaceAmbient(enabled = true, pkg = KeyPolicy.AMBIENT_PACKAGE, nowMs = 2000L, lastLaunchMs = 1000L, cooldownMs = 2500L))
        assertTrue(KeyPolicy.shouldReplaceAmbient(enabled = true, pkg = KeyPolicy.AMBIENT_PACKAGE, nowMs = 3500L, lastLaunchMs = 1000L, cooldownMs = 2500L))

        // Settings/OOBE filtering and Fire OS ftv.screensaver fallback coverage
        assertTrue(
            KeyPolicy.shouldReplaceAmbient(
                enabled = true,
                pkg = KeyPolicy.AMBIENT_PACKAGE,
                nowMs = 5000L,
                lastLaunchMs = -1L,
                className = "com.amazon.tv.ftvambient.MainActivity",
            ),
        )
        assertFalse(
            KeyPolicy.shouldReplaceAmbient(
                enabled = true,
                pkg = KeyPolicy.AMBIENT_PACKAGE,
                nowMs = 5000L,
                lastLaunchMs = -1L,
                className = "com.amazon.tv.ftvambient.preferences.PreferencesActivity",
            ),
        )
        assertFalse(
            KeyPolicy.shouldReplaceAmbient(
                enabled = true,
                pkg = KeyPolicy.AMBIENT_PACKAGE,
                nowMs = 5000L,
                lastLaunchMs = -1L,
                className = "com.amazon.tv.ftvambient.firsttime.MotionDetectionIntroActivity",
            ),
        )
        assertTrue(
            KeyPolicy.shouldReplaceAmbient(
                enabled = true,
                pkg = KeyPolicy.FIRE_SCREENSAVER_PACKAGE,
                nowMs = 5000L,
                lastLaunchMs = -1L,
                className = "android.widget.FrameLayout",
            ),
        )
        assertFalse(
            KeyPolicy.shouldReplaceAmbient(
                enabled = true,
                pkg = KeyPolicy.FIRE_SCREENSAVER_PACKAGE,
                nowMs = 5000L,
                lastLaunchMs = -1L,
                className = "com.amazon.ftv.screensaver.app.settings.ScreensaverActivity",
            ),
        )
    }

    @Test
    fun timeoutNeverThresholdDetectsIntMaxAndZero() {
        assertTrue(ScreensaverManager.isNeverTimeoutMs(Int.MAX_VALUE.toLong()))
        assertTrue(ScreensaverManager.isNeverTimeoutMs(0L))
        assertFalse(ScreensaverManager.isNeverTimeoutMs(300_000L))
        assertFalse(ScreensaverManager.isNeverTimeoutMs(1_800_000L))
    }

    @Test
    fun sortDreamsPrioritizesSofadropThenOriginalThenAlphabetical() {
        val dreams = listOf(
            DreamOption("com.android.dreams.basic/.Colors", "Colors", isSofadrop = false, isOriginal = false),
            DreamOption("com.example.aerial/.AerialService", "Aerial Views", isSofadrop = false, isOriginal = false),
            DreamOption("com.google.android.apps.tv.dreamx/.service.Backdrop", "Ambient Mode", isSofadrop = false, isOriginal = true),
            DreamOption("com.rfmarcos.sofadrop/.SofascreenService", "Sofascreen", isSofadrop = true, isOriginal = false),
        )

        val sorted = ScreensaverManager.sortDreams(dreams)
        assertEquals(
            listOf(
                "com.rfmarcos.sofadrop/.SofascreenService",
                "com.google.android.apps.tv.dreamx/.service.Backdrop",
                "com.example.aerial/.AerialService",
                "com.android.dreams.basic/.Colors",
            ),
            sorted.map { it.component },
        )
    }

    @Test
    fun setupCommandsExcludesRequestInstallPackagesToPreventSelfKill() {
        val defaultCmds = SetupManager.setupCommands("com.rfmarcos.sofadrop.companion")
        assertTrue(defaultCmds.any { it.contains("WRITE_SECURE_SETTINGS") })
        assertTrue(defaultCmds.any { it.contains("SYSTEM_ALERT_WINDOW") })
        assertTrue(defaultCmds.any { it.contains("WRITE_SETTINGS") })
        assertTrue(defaultCmds.any { it.contains("deviceidle whitelist") })
        assertFalse(defaultCmds.any { it.contains("READ_LOGS") })
        assertFalse(defaultCmds.any { it.contains("REQUEST_INSTALL_PACKAGES") })
    }
}
