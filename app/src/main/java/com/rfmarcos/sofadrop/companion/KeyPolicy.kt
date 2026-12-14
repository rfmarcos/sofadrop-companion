package com.rfmarcos.sofadrop.companion

import android.view.KeyEvent
import java.util.Locale

object KeyPolicy {
    const val AMBIENT_PACKAGE = "com.amazon.tv.ftvambient"
    const val FIRE_SCREENSAVER_PACKAGE = "com.amazon.ftv.screensaver"
    val FIRE_OS8_SCREENSAVER_PACKAGES: Set<String> = setOf(AMBIENT_PACKAGE, FIRE_SCREENSAVER_PACKAGE)
    const val DEFAULT_AMBIENT_COOLDOWN_MS = 2500L
    const val LONG_PRESS_MS = 500L
    private val FIRE_SETTINGS_CLASS_HINTS = listOf(
        "preferences",
        "settings",
        "intro",
        "oobe",
        "fontdemo",
        "picker",
        "deeplink",
    )

    enum class PressPlan {
        NONE,
        FIRE_OPEN_NOW,
        FIRE_SS_NOW,
        HOLD_LONG_OPEN,
        HOLD_LONG_SS,
        TAP_OPEN_HOLD_SS,
        TAP_SS_HOLD_OPEN,
    }

    val RESERVED_KEYS: Set<Int> = setOf(
        KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_HOME,
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_VOLUME_UP,
        KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_VOLUME_MUTE,
        KeyEvent.KEYCODE_POWER,
        KeyEvent.KEYCODE_SLEEP,
        KeyEvent.KEYCODE_WAKEUP,
    )

    fun isAllowedForMapping(keyCode: Int): Boolean =
        keyCode > 0 && keyCode !in RESERVED_KEYS

    fun shouldTrigger(mappedKey: Int, eventKey: Int, scope: String, isInLauncher: Boolean): Boolean {
        if (mappedKey <= 0 || mappedKey != eventKey) return false
        return when (scope) {
            Prefs.SCOPE_ANYWHERE -> true
            else -> isInLauncher
        }
    }

    fun hasShortcutConflict(keyA: Int, triggerA: String, keyB: Int, triggerB: String): Boolean =
        keyA > 0 && keyA == keyB && triggerA == triggerB

    fun resolvePressPlan(
        openMatched: Boolean,
        openTrigger: String,
        ssMatched: Boolean,
        ssTrigger: String,
    ): PressPlan {
        if (!openMatched && !ssMatched) return PressPlan.NONE
        val openLong = openTrigger == Prefs.TRIGGER_LONG
        val ssLong = ssTrigger == Prefs.TRIGGER_LONG
        if (openMatched && ssMatched && openLong != ssLong) {
            return if (openLong) PressPlan.TAP_SS_HOLD_OPEN else PressPlan.TAP_OPEN_HOLD_SS
        }
        return if (openMatched) {
            if (openLong) PressPlan.HOLD_LONG_OPEN else PressPlan.FIRE_OPEN_NOW
        } else {
            if (ssLong) PressPlan.HOLD_LONG_SS else PressPlan.FIRE_SS_NOW
        }
    }

    fun shouldReplaceAmbient(
        enabled: Boolean,
        pkg: String?,
        nowMs: Long,
        lastLaunchMs: Long,
        cooldownMs: Long = DEFAULT_AMBIENT_COOLDOWN_MS,
        className: String? = null,
    ): Boolean {
        if (!enabled || pkg !in FIRE_OS8_SCREENSAVER_PACKAGES) return false
        if (!className.isNullOrBlank()) {
            val lowerClass = className.lowercase(Locale.ROOT)
            if (FIRE_SETTINGS_CLASS_HINTS.any { it in lowerClass }) return false
        }
        return lastLaunchMs < 0L || (nowMs - lastLaunchMs) >= cooldownMs
    }

    fun describeShortcut(keyLabel: String, triggerLabel: String, scopeLabel: String): String =
        "$keyLabel · $triggerLabel · $scopeLabel"

    fun keyLabel(keyCode: Int): String = when (keyCode) {
        0 -> ""
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "Play / Pause"
        KeyEvent.KEYCODE_MEDIA_PLAY -> "Play"
        KeyEvent.KEYCODE_MEDIA_PAUSE -> "Pause"
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "Fast Forward"
        KeyEvent.KEYCODE_MEDIA_REWIND -> "Rewind"
        KeyEvent.KEYCODE_MEDIA_NEXT -> "Next"
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "Previous"
        KeyEvent.KEYCODE_MENU -> "Menu"
        KeyEvent.KEYCODE_INFO -> "Info"
        KeyEvent.KEYCODE_GUIDE -> "Guide"
        KeyEvent.KEYCODE_SETTINGS -> "Settings"
        KeyEvent.KEYCODE_BOOKMARK -> "Bookmark"
        KeyEvent.KEYCODE_PROG_RED -> "Red"
        KeyEvent.KEYCODE_PROG_GREEN -> "Green"
        KeyEvent.KEYCODE_PROG_YELLOW -> "Yellow"
        KeyEvent.KEYCODE_PROG_BLUE -> "Blue"
        else -> runCatching {
            KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_").replace('_', ' ')
        }.getOrDefault("Key #$keyCode")
    }
}
