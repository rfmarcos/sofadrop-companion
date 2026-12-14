package com.rfmarcos.sofadrop.companion

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

class CompanionAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var launcherPackages: Set<String> = KNOWN_LAUNCHERS
    private var lastAmbientLaunchMs: Long = -1L
    private var consumedKeyDown: Int = 0
    private var pendingKey: Int = 0
    private var pendingPlan: KeyPolicy.PressPlan = KeyPolicy.PressPlan.NONE
    private var longPressFired: Boolean = false
    private var longPressRunnable: Runnable? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        isConnected = true
        refreshLauncherPackages()
    }

    override fun onDestroy() {
        cancelPendingLongPress()
        isConnected = false
        super.onDestroy()
    }

    override fun onInterrupt() {
        cancelPendingLongPress()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        currentForegroundPackage = pkg

        val now = SystemClock.elapsedRealtime()
        val className = event.className?.toString()
        if (KeyPolicy.shouldReplaceAmbient(
                Prefs.isFireOs8ReplaceAmbient(this),
                pkg,
                now,
                lastAmbientLaunchMs,
                className = className,
            )
        ) {
            if (ScreensaverManager.launchSofadropScreensaver(this)) {
                lastAmbientLaunchMs = now
            }
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val capture = keyCaptureListener
        if (capture != null) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                consumedKeyDown = code
                capture(code)
                return true
            }
            if (code == consumedKeyDown) {
                if (event.action == KeyEvent.ACTION_UP) consumedKeyDown = 0
                return true
            }
            return true
        }

        val inLauncher = currentForegroundPackage in launcherPackages
        val matchOpen = KeyPolicy.shouldTrigger(
            Prefs.getKeyOpenWallpaper(this),
            code,
            Prefs.getScopeOpenWallpaper(this),
            inLauncher,
        )
        val matchSs = KeyPolicy.shouldTrigger(
            Prefs.getKeyStartScreensaver(this),
            code,
            Prefs.getScopeStartScreensaver(this),
            inLauncher,
        )
        val plan = KeyPolicy.resolvePressPlan(
            matchOpen,
            Prefs.getTriggerOpenWallpaper(this),
            matchSs,
            Prefs.getTriggerStartScreensaver(this),
        )
        if (plan == KeyPolicy.PressPlan.NONE && consumedKeyDown != code && pendingKey != code) {
            return super.onKeyEvent(event)
        }

        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0 && plan != KeyPolicy.PressPlan.NONE) {
                    handleInitialDown(code, plan)
                }
                true
            }
            KeyEvent.ACTION_UP -> {
                if (code == pendingKey) {
                    val fired = longPressFired
                    val currentPlan = pendingPlan
                    cancelPendingLongPress()
                    consumedKeyDown = 0
                    if (!fired) {
                        when (currentPlan) {
                            KeyPolicy.PressPlan.TAP_OPEN_HOLD_SS -> triggerOpenCurrentWallpaper()
                            KeyPolicy.PressPlan.TAP_SS_HOLD_OPEN -> ScreensaverManager.launchSofadropScreensaver(this)
                            else -> Unit
                        }
                    }
                    true
                } else if (consumedKeyDown == code) {
                    consumedKeyDown = 0
                    true
                } else {
                    super.onKeyEvent(event)
                }
            }
            else -> true
        }
    }

    private fun triggerOpenCurrentWallpaper() {
        if (!ScreensaverManager.launchOpenCurrentWallpaper(this)) {
            handler.post {
                Toast.makeText(
                    applicationContext,
                    getString(R.string.wallpaper_action_update_sofadrop),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    private fun handleInitialDown(code: Int, plan: KeyPolicy.PressPlan) {
        cancelPendingLongPress()
        consumedKeyDown = code
        when (plan) {
            KeyPolicy.PressPlan.FIRE_OPEN_NOW -> triggerOpenCurrentWallpaper()
            KeyPolicy.PressPlan.FIRE_SS_NOW -> ScreensaverManager.launchSofadropScreensaver(this)
            KeyPolicy.PressPlan.HOLD_LONG_OPEN,
            KeyPolicy.PressPlan.HOLD_LONG_SS,
            KeyPolicy.PressPlan.TAP_OPEN_HOLD_SS,
            KeyPolicy.PressPlan.TAP_SS_HOLD_OPEN,
            -> {
                pendingKey = code
                pendingPlan = plan
                longPressFired = false
                val r = Runnable {
                    if (pendingKey != code) return@Runnable
                    longPressFired = true
                    when (plan) {
                        KeyPolicy.PressPlan.HOLD_LONG_OPEN, KeyPolicy.PressPlan.TAP_SS_HOLD_OPEN ->
                            triggerOpenCurrentWallpaper()
                        KeyPolicy.PressPlan.HOLD_LONG_SS, KeyPolicy.PressPlan.TAP_OPEN_HOLD_SS ->
                            ScreensaverManager.launchSofadropScreensaver(this)
                        else -> Unit
                    }
                }
                longPressRunnable = r
                handler.postDelayed(r, KeyPolicy.LONG_PRESS_MS)
            }
            KeyPolicy.PressPlan.NONE -> Unit
        }
    }

    private fun cancelPendingLongPress() {
        longPressRunnable?.let { handler.removeCallbacks(it) }
        longPressRunnable = null
        pendingKey = 0
        pendingPlan = KeyPolicy.PressPlan.NONE
        longPressFired = false
    }

    private fun refreshLauncherPackages() {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = runCatching {
            packageManager.queryIntentActivities(homeIntent, PackageManager.MATCH_ALL)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        }.getOrDefault(emptySet())
        launcherPackages = KNOWN_LAUNCHERS + resolved
    }

    companion object {
        private val KNOWN_LAUNCHERS = setOf(
            "com.klevico.monet",
            "com.spocky.projengmenu",
            "com.google.android.tvlauncher",
            "com.google.android.apps.tv.launcherx",
            "com.amazon.tv.launcher",
        )

        @Volatile
        var isConnected: Boolean = false
            private set

        @Volatile
        var currentForegroundPackage: String? = null
            private set

        @Volatile
        var keyCaptureListener: ((Int) -> Unit)? = null
    }
}
