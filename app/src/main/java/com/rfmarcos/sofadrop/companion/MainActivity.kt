package com.rfmarcos.sofadrop.companion

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.rfmarcos.sofadrop.companion.adb.AdbVpnService
import com.rfmarcos.sofadrop.companion.wireless.QrPairingService

class MainActivity : AppCompatActivity() {

    private lateinit var mode: DeviceMode
    private lateinit var rootList: LinearLayout
    private lateinit var sideStatusBox: LinearLayout
    private lateinit var sideScreensaverValue: TextView
    private lateinit var contextTitleView: TextView
    private lateinit var contextDescView: TextView
    private lateinit var contextReqView: TextView
    private lateinit var footerView: TextView

    private var progressDialog: Dialog? = null
    private var captureDialog: Dialog? = null
    private var qrDialog: Dialog? = null
    private var checkedUpdatesOnLaunch = false
    private var qrDoneHandled = false

    private lateinit var rootFrame: FrameLayout
    private lateinit var dashboardView: View
    private var onboardingView: OnboardingView? = null
    private var pendingOnboardingChoices: OnboardingChoices? = null
    private var onboardingQrActive = false
    private var onboardingQrDoneHandled = false

    private val vpnLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val onboardingChoices = pendingOnboardingChoices
        pendingOnboardingChoices = null
        if (result.resultCode == RESULT_OK) {
            if (onboardingChoices != null) runOnboardingVpnAdbSetup(onboardingChoices)
            else runVpnAdbSetup()
        } else if (onboardingChoices != null) {
            showOnboardingCancelled(getString(R.string.onb_cancelled_vpn_denied))
        } else if (SetupManager.hasAlwaysOnVpn(this)) {
            showAlwaysOnVpnDialog()
        }
    }

    private val installConfirmLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Android installer handles confirmation result; onResume refreshes state if updated.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val previewMode = if (BuildConfig.DEBUG) {
            parsePreviewMode(intent.getStringExtra(EXTRA_ONBOARDING_PREVIEW_MODE))
        } else {
            null
        }
        mode = previewMode ?: DeviceMode.detect(this)

        rootFrame = FrameLayout(this).apply { background = UiKit.screenBackground(this@MainActivity) }
        dashboardView = buildDashboard()
        rootFrame.addView(
            dashboardView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        setContentView(rootFrame)

        val forced = BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_ONBOARDING_FORCE, false)
        val previewStep = if (forced && BuildConfig.DEBUG) {
            parsePreviewStep(intent.getStringExtra(EXTRA_ONBOARDING_PREVIEW_STEP))
        } else {
            null
        }
        val shouldShow = forced || OnboardingState.shouldShowOnboarding(
            onboardingDone = Prefs.isOnboardingDone(this),
            mode = mode,
            alreadyConfigured = isAlreadyConfigured(),
        )
        if (shouldShow) {
            showOnboarding(
                initialStep = previewStep ?: OnboardingStep.WELCOME,
                preview = forced,
            )
        }
    }

    private fun buildDashboard(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = UiKit.screenBackground(this@MainActivity)
            clipChildren = false
            clipToPadding = false
        }

        val leftScroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            clipChildren = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.65f)
        }
        rootList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(48f), dp(32f), dp(16f), dp(96f))
        }
        leftScroll.addView(rootList)

        val sidePanel = buildSidePanel()
        sidePanel.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)

        root.addView(leftScroll)
        root.addView(sidePanel)
        return root
    }

    private fun isAlreadyConfigured(): Boolean =
        SetupManager.hasWriteSecureSettings(this) ||
            !Prefs.getSelectedScreensaver(this).isNullOrBlank() ||
            Prefs.getKeyOpenWallpaper(this) > 0 ||
            Prefs.getKeyStartScreensaver(this) > 0 ||
            Prefs.isFireOs8ReplaceAmbient(this) ||
            ScreensaverManager.currentScreensaver(this)?.let { ScreensaverManager.isSofadropComponent(it) } == true

    override fun onStart() {
        super.onStart()
        Updater.installListener = object : Updater.InstallListener {
            override fun confirm(intent: Intent) {
                runOnUiThread {
                    progressDialog?.dismiss()
                    progressDialog = null
                    runCatching { installConfirmLauncher.launch(intent) }
                        .onFailure { e -> toast(getString(R.string.update_failed_msg, e.message ?: "error")) }
                }
            }

            override fun failed(message: String) {
                runOnUiThread {
                    progressDialog?.dismiss()
                    progressDialog = null
                    toast(getString(R.string.update_failed_msg, message))
                }
            }
        }
        Updater.unheardFailure?.let { msg ->
            Updater.unheardFailure = null
            toast(getString(R.string.update_failed_msg, msg))
        }
        if (!BuildConfig.DEBUG && !checkedUpdatesOnLaunch) {
            checkedUpdatesOnLaunch = true
            Thread({
                val res = Updater.check(applicationContext, force = false)
                if (res is Updater.CheckResult.Available) {
                    runOnUiThread { if (!isFinishing && !isDestroyed) render() }
                }
            }, "SofadropUpdaterCheck").apply { isDaemon = true; start() }
        }
    }

    override fun onStop() {
        Updater.installListener = null
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (Prefs.getWantAccessibility(this) &&
            SetupManager.hasWriteSecureSettings(this) &&
            !SetupManager.isAccessibilityEnabled(this)
        ) {
            SetupManager.enableAccessibilityService(this)
        }
        val onboarding = onboardingView
        if (QrPairingService.currentState.done && SetupManager.hasWriteSecureSettings(this)) {
            if (onboarding != null && onboarding.currentStep == OnboardingStep.CONNECT &&
                mode == DeviceMode.GOOGLE_TV && mode.supportsWirelessPairing()
            ) {
                handleOnboardingQrCompleted(QrPairingService.currentState)
            } else if (onboarding == null) {
                qrDialog?.dismiss()
                QrPairingService.stop(this)
            }
        }
        if (onboarding == null) render()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_QR_PAIRED, false)) {
            if (onboardingView != null) {
                handleOnboardingQrCompleted(QrPairingService.currentState)
            } else {
                handleQrCompleted(focusTag = "setup_qr")
            }
        }
    }

    override fun onDestroy() {
        CompanionAccessibilityService.keyCaptureListener = null
        if (onboardingQrActive) {
            onboardingQrActive = false
            QrPairingService.onStateChanged = null
            QrPairingService.stop(this)
        }
        QrPairingService.onStateChanged = null
        progressDialog?.dismiss()
        captureDialog?.dismiss()
        qrDialog?.dismiss()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val onboarding = onboardingView
        if (onboarding != null) {
            if (!onboarding.handleBack()) {
                finishOnboardingToDashboard()
            }
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun buildSidePanel(): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(32f), dp(48f), dp(32f))
        }

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedRect(this@MainActivity, UiKit.BG_CARD, 18f, UiKit.BORDER_SUBTLE, 1f)
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(16f) }
        }
        statusCard.addView(TextView(this).apply {
            text = getString(R.string.panel_status_title).uppercase()
            setTextColor(UiKit.CORAL_START)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = UiKit.nunitoExtraBold(this@MainActivity)
            letterSpacing = 0.1f
            setPadding(0, 0, 0, dp(10f))
        })
        sideStatusBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        statusCard.addView(sideStatusBox)

        statusCard.addView(View(this).apply {
            setBackgroundColor(UiKit.BORDER_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1f),
            ).apply { topMargin = dp(10f); bottomMargin = dp(10f) }
        })
        statusCard.addView(TextView(this).apply {
            text = getString(R.string.panel_screensaver_label)
            setTextColor(UiKit.TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = UiKit.nunitoBold(this@MainActivity)
        })
        sideScreensaverValue = TextView(this).apply {
            setTextColor(UiKit.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = UiKit.nunitoExtraBold(this@MainActivity)
            setPadding(0, dp(2f), 0, 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        statusCard.addView(sideScreensaverValue)

        val contextCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedRect(this@MainActivity, UiKit.BG_CARD, 18f, UiKit.BORDER_SUBTLE, 1f)
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ).apply { bottomMargin = dp(14f) }
        }
        contextTitleView = TextView(this).apply {
            text = getString(R.string.panel_default_context_title)
            setTextColor(UiKit.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = UiKit.nunitoExtraBold(this@MainActivity)
            setPadding(0, 0, 0, dp(8f))
        }
        contextDescView = TextView(this).apply {
            text = getString(R.string.panel_default_context_desc)
            setTextColor(UiKit.TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = UiKit.nunitoBold(this@MainActivity)
            setLineSpacing(dp(3f).toFloat(), 1f)
        }
        contextReqView = TextView(this).apply {
            visibility = View.GONE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = UiKit.nunitoExtraBold(this@MainActivity)
            setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12f) }
        }
        contextCard.addView(contextTitleView)
        contextCard.addView(contextDescView)
        contextCard.addView(contextReqView)

        footerView = TextView(this).apply {
            setTextColor(UiKit.TEXT_FAINT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = UiKit.nunitoBold(this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8f) }
        }
        val footerBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                UiKit.keyHintBar(
                    this@MainActivity,
                    listOf(
                        "OK" to getString(R.string.hint_select),
                        getString(R.string.onb_back_key) to getString(R.string.hint_exit),
                    ),
                ),
            )
            addView(footerView)
        }

        panel.addView(statusCard)
        panel.addView(contextCard)
        panel.addView(footerBox)
        return panel
    }

    private fun render(focusTag: String? = null) {
        val currentFocusTag = focusTag ?: currentFocus?.tag as? String
        rootList.removeAllViews()

        val hasSecure = SetupManager.hasWriteSecureSettings(this)
        val hasOverlay = SetupManager.hasOverlayPermission(this)
        val hasA11y = SetupManager.isAccessibilityEnabled(this)
        val hasSofadrop = ScreensaverManager.findSofadropPackage(this) != null
        val dreams = ScreensaverManager.listDreams(this)
        val currentComponent = ScreensaverManager.currentScreensaver(this)
        val currentDreamLabel = dreams.firstOrNull { ScreensaverManager.isSameComponent(it.component, currentComponent) }?.label
            ?: currentComponent
            ?: getString(R.string.choose_screensaver_subtitle_none)

        updateSidePanel(hasSecure, hasOverlay, hasA11y, hasSofadrop, currentDreamLabel)

        rootList.addView(buildHeader())

        if (Updater.isAvailable(this)) {
            val ver = Prefs.getUpdateVersion(this)
            rootList.addView(
                actionRow(
                    tag = "update_banner",
                    title = getString(R.string.update_available_title, ver),
                    subtitle = getString(R.string.update_available_desc),
                    helpText = getString(R.string.update_available_help),
                    badge = "v$ver",
                    badgeOk = true,
                    highlight = true,
                ) { showUpdateFoundDialog(ver, Prefs.getUpdateNotes(this)) },
            )
        }

        // --- Setup section ---
        val directSelfAdb = mode.usesDirectSelfAdb()
        val setupReqLabel = getString(if (directSelfAdb) R.string.req_item_setup_fire else R.string.req_item_setup_google)
        val primarySetupTag = when {
            directSelfAdb -> "setup_tv"
            else -> "setup_qr"
        }
        rootList.addView(sectionHeader(getString(R.string.section_setup)))
        when {
            directSelfAdb -> {
                val ready = hasSecure && hasOverlay && hasA11y
                if (mode == DeviceMode.ANDROID_TV) {
                    rootList.addView(
                        actionRow(
                            tag = "setup_picker",
                            title = getString(R.string.setup_android_tv_picker_title),
                            subtitle = getString(R.string.setup_android_tv_picker_desc),
                            helpText = getString(R.string.setup_android_tv_picker_help),
                        ) { openAndroidTvPicker() },
                    )
                }
                rootList.addView(
                    actionRow(
                        tag = "setup_tv",
                        title = getString(R.string.setup_on_tv_title),
                        subtitle = getString(if (ready) R.string.setup_on_tv_desc_ready else R.string.setup_on_tv_desc_pending),
                        helpText = getString(R.string.setup_on_tv_help),
                        badge = getString(if (ready) R.string.state_ready else R.string.state_pending),
                        badgeOk = ready,
                        badgeToneOverride = if (ready) UiKit.BadgeTone.GREEN else UiKit.BadgeTone.CORAL,
                    ) { startFireTvSetup() },
                )
                rootList.addView(
                    actionRow(
                        tag = "setup_a11y",
                        title = getString(R.string.setup_accessibility_title),
                        subtitle = getString(if (hasA11y) R.string.setup_accessibility_desc_on else R.string.setup_accessibility_desc_off),
                        helpText = getString(R.string.setup_accessibility_help),
                        badge = getString(if (hasA11y) R.string.state_on else R.string.state_off),
                        badgeOk = hasA11y,
                    ) { toggleOrOpenAccessibility() },
                )
                rootList.addView(
                    actionRow(
                        tag = "setup_manual",
                        title = getString(R.string.setup_manual_adb_title),
                        subtitle = getString(if (mode == DeviceMode.ANDROID_TV) R.string.setup_manual_adb_desc_android else R.string.setup_manual_adb_desc_fire),
                        helpText = getString(R.string.setup_manual_adb_help),
                    ) { showManualCommandsDialog() },
                )
            }
            mode == DeviceMode.GOOGLE_TV && mode.supportsWirelessPairing() -> {
                rootList.addView(
                    actionRow(
                        tag = "setup_qr",
                        title = getString(R.string.setup_qr_title),
                        subtitle = getString(if (hasSecure) R.string.setup_qr_desc_ready else R.string.setup_qr_desc_pending),
                        helpText = getString(R.string.setup_qr_help),
                        badge = getString(if (hasSecure) R.string.state_ready else R.string.state_pending),
                        badgeOk = hasSecure,
                        badgeToneOverride = if (hasSecure) UiKit.BadgeTone.GREEN else UiKit.BadgeTone.CORAL,
                    ) { startPhoneQrSetup() },
                )
                rootList.addView(
                    actionRow(
                        tag = "setup_a11y",
                        title = getString(R.string.setup_accessibility_title),
                        subtitle = getString(if (hasA11y) R.string.setup_accessibility_desc_on else R.string.setup_accessibility_desc_off),
                        helpText = getString(R.string.setup_accessibility_help),
                        badge = getString(if (hasA11y) R.string.state_on else R.string.state_off),
                        badgeOk = hasA11y,
                    ) { toggleOrOpenAccessibility() },
                )
                rootList.addView(
                    actionRow(
                        tag = "setup_manual",
                        title = getString(R.string.setup_manual_adb_title),
                        subtitle = getString(R.string.setup_manual_adb_desc_google),
                        helpText = getString(R.string.setup_manual_adb_help),
                    ) { showManualCommandsDialog() },
                )
            }
            else -> {
                rootList.addView(
                    actionRow(
                        tag = "setup_picker",
                        title = getString(R.string.setup_android_tv_picker_title),
                        subtitle = getString(R.string.setup_android_tv_picker_desc),
                        helpText = getString(R.string.setup_android_tv_picker_help),
                    ) { openAndroidTvPicker() },
                )
                if (!hasSecure && mode.supportsWirelessPairing()) {
                    rootList.addView(
                        actionRow(
                            tag = "setup_qr",
                            title = getString(R.string.setup_qr_title),
                            subtitle = getString(R.string.setup_qr_desc_pending),
                            helpText = getString(R.string.setup_qr_help),
                            badge = getString(R.string.state_pending),
                            badgeToneOverride = UiKit.BadgeTone.CORAL,
                        ) { startPhoneQrSetup() },
                    )
                }
                rootList.addView(
                    actionRow(
                        tag = "setup_a11y",
                        title = getString(R.string.setup_accessibility_title),
                        subtitle = getString(if (hasA11y) R.string.setup_accessibility_desc_on else R.string.setup_accessibility_desc_off),
                        helpText = getString(R.string.setup_accessibility_help),
                        badge = getString(if (hasA11y) R.string.state_on else R.string.state_off),
                        badgeOk = hasA11y,
                    ) { toggleOrOpenAccessibility() },
                )
                rootList.addView(
                    actionRow(
                        tag = "setup_manual",
                        title = getString(R.string.setup_manual_adb_title),
                        subtitle = getString(if (mode.supportsWirelessPairing()) R.string.setup_manual_adb_desc_google else R.string.setup_manual_adb_desc_fire),
                        helpText = getString(R.string.setup_manual_adb_help),
                    ) { showManualCommandsDialog() },
                )
            }
        }

        // --- Screensaver section ---
        rootList.addView(sectionHeader(getString(R.string.section_screensaver)))
        if (mode == DeviceMode.FIRE_OS_8) {
            val replaceOn = Prefs.isFireOs8ReplaceAmbient(this)
            val fire8Title = getString(R.string.fire8_replace_title)
            val fire8Missing = buildList {
                if (!hasSofadrop) add(getString(R.string.req_item_sofadrop))
                if (!hasOverlay) add(getString(R.string.req_item_overlay))
                if (!hasA11y) add(getString(R.string.req_item_a11y))
            }
            val fire8Badge = when {
                !hasSofadrop -> getString(R.string.req_badge_sofadrop)
                !hasOverlay -> getString(R.string.req_badge_setup)
                !hasA11y -> getString(R.string.req_badge_a11y)
                else -> getString(if (replaceOn) R.string.state_on else R.string.state_off)
            }
            val fire8Sub = if (fire8Missing.isNotEmpty()) {
                getString(R.string.req_subtitle_missing_fmt, fire8Missing.joinToString(" + "))
            } else {
                getString(if (replaceOn) R.string.fire8_replace_desc_on else R.string.fire8_replace_desc_off)
            }
            rootList.addView(
                actionRow(
                    tag = "fire8_replace",
                    title = fire8Title,
                    subtitle = fire8Sub,
                    helpText = getString(R.string.fire8_replace_help),
                    badge = fire8Badge,
                    badgeOk = fire8Missing.isEmpty() && replaceOn,
                    missingReqs = fire8Missing,
                ) {
                    if (fire8Missing.isNotEmpty()) {
                        showLockedFeatureDialog(
                            featureTitle = fire8Title,
                            missing = fire8Missing,
                            setupTag = primarySetupTag.takeIf { !hasOverlay },
                            goA11y = !hasA11y && hasOverlay,
                        )
                    } else {
                        toggleFireOs8Ambient()
                    }
                },
            )
        } else {
            val dreamTitle = getString(R.string.choose_screensaver_title)
            val dreamMissing = if (!hasSecure && mode != DeviceMode.ANDROID_TV) listOf(setupReqLabel) else emptyList()
            val dreamSub = if (dreamMissing.isNotEmpty()) {
                getString(R.string.req_subtitle_missing_fmt, dreamMissing.joinToString(" + "))
            } else {
                currentDreamLabel
            }
            rootList.addView(
                actionRow(
                    tag = "dream_picker",
                    title = dreamTitle,
                    subtitle = dreamSub,
                    helpText = getString(R.string.choose_screensaver_help),
                    badge = if (dreamMissing.isNotEmpty()) getString(R.string.req_badge_setup) else null,
                    missingReqs = dreamMissing,
                ) {
                    if (dreamMissing.isNotEmpty()) {
                        showLockedFeatureDialog(dreamTitle, dreamMissing, setupTag = primarySetupTag)
                    } else {
                        showDreamPickerDialog()
                    }
                },
            )
        }

        val timeoutMs = ScreensaverManager.currentTimeoutMs(this, mode)
        val timeoutTitle = getString(R.string.timeout_title)
        val timeoutMissing = if (!hasSecure) listOf(setupReqLabel) else emptyList()
        val timeoutSub = if (timeoutMissing.isNotEmpty()) {
            getString(R.string.req_subtitle_missing_fmt, timeoutMissing.joinToString(" + "))
        } else if (ScreensaverManager.isNeverTimeoutMs(timeoutMs)) {
            getString(R.string.timeout_never)
        } else {
            val mins = (timeoutMs / 60_000L).coerceAtLeast(1L)
            getString(R.string.timeout_minutes_fmt, mins)
        }
        rootList.addView(
            actionRow(
                tag = "timeout",
                title = timeoutTitle,
                subtitle = timeoutSub,
                helpText = getString(R.string.timeout_help),
                badge = if (timeoutMissing.isNotEmpty()) getString(R.string.req_badge_setup) else null,
                missingReqs = timeoutMissing,
            ) {
                if (timeoutMissing.isNotEmpty()) {
                    showLockedFeatureDialog(timeoutTitle, timeoutMissing, setupTag = primarySetupTag)
                } else {
                    showTimeoutDialog()
                }
            },
        )

        if (mode == DeviceMode.FIRE_OS_7 || mode == DeviceMode.GOOGLE_TV) {
            val restoreOn = Prefs.isAutoRestoreScreensaver(this)
            val restoreTitle = getString(R.string.auto_restore_title)
            val restoreMissing = if (!hasSecure) listOf(setupReqLabel) else emptyList()
            val restoreSub = if (restoreMissing.isNotEmpty()) {
                getString(R.string.req_subtitle_missing_fmt, restoreMissing.joinToString(" + "))
            } else {
                getString(R.string.auto_restore_desc)
            }
            rootList.addView(
                actionRow(
                    tag = "auto_restore",
                    title = restoreTitle,
                    subtitle = restoreSub,
                    helpText = getString(R.string.auto_restore_help),
                    badge = if (restoreMissing.isNotEmpty()) getString(R.string.req_badge_setup) else getString(if (restoreOn) R.string.state_on else R.string.state_off),
                    badgeOk = restoreMissing.isEmpty() && restoreOn,
                    missingReqs = restoreMissing,
                ) {
                    if (restoreMissing.isNotEmpty()) {
                        showLockedFeatureDialog(restoreTitle, restoreMissing, setupTag = primarySetupTag)
                    } else {
                        Prefs.setAutoRestoreScreensaver(this, !restoreOn)
                        render("auto_restore")
                    }
                },
            )
        }

        val testTitle = getString(R.string.test_screensaver_title)
        val testMissing = if (!hasSofadrop) listOf(getString(R.string.req_item_sofadrop)) else emptyList()
        val testSub = if (testMissing.isNotEmpty()) {
            getString(R.string.req_subtitle_missing_fmt, testMissing.joinToString(" + "))
        } else {
            getString(R.string.test_screensaver_desc)
        }
        rootList.addView(
            actionRow(
                tag = "test_screensaver",
                title = testTitle,
                subtitle = testSub,
                helpText = getString(R.string.test_screensaver_help),
                badge = if (testMissing.isNotEmpty()) getString(R.string.req_badge_sofadrop) else null,
                missingReqs = testMissing,
            ) {
                if (testMissing.isNotEmpty()) {
                    showLockedFeatureDialog(testTitle, testMissing)
                } else if (!ScreensaverManager.launchSofadropScreensaver(this)) {
                    toast(getString(R.string.need_sofadrop_msg))
                }
            },
        )

        // --- Remote shortcuts section ---
        rootList.addView(sectionHeader(getString(R.string.section_remote)))
        val shortcutMissing = buildList {
            if (!hasA11y) add(getString(R.string.req_item_a11y))
            if (!hasSofadrop) add(getString(R.string.req_item_sofadrop))
        }
        val openTitle = getString(R.string.key_open_wallpaper_title)
        val openKey = Prefs.getKeyOpenWallpaper(this)
        val openLabel = KeyPolicy.keyLabel(openKey)
        val openBadge = when {
            !hasA11y -> getString(R.string.req_badge_a11y)
            !hasSofadrop -> getString(R.string.req_badge_sofadrop)
            openKey > 0 -> openLabel
            else -> getString(R.string.state_off)
        }
        val openSub = if (shortcutMissing.isNotEmpty()) {
            getString(R.string.req_subtitle_missing_fmt, shortcutMissing.joinToString(" + "))
        } else {
            formatKeySummary(
                openKey,
                Prefs.getTriggerOpenWallpaper(this),
                Prefs.getScopeOpenWallpaper(this),
            )
        }
        rootList.addView(
            actionRow(
                tag = "key_open",
                title = openTitle,
                subtitle = openSub,
                helpText = getString(R.string.key_open_wallpaper_help),
                badge = openBadge,
                badgeOk = shortcutMissing.isEmpty() && openKey > 0,
                missingReqs = shortcutMissing,
            ) {
                if (shortcutMissing.isNotEmpty()) {
                    showLockedFeatureDialog(
                        featureTitle = openTitle,
                        missing = shortcutMissing,
                        setupTag = primarySetupTag.takeIf { !hasA11y && !hasSecure && mode.isFireTv },
                        goA11y = !hasA11y && (!mode.isFireTv || hasSecure),
                    )
                } else {
                    showKeyOptionsDialog(isOpenWallpaper = true)
                }
            },
        )

        val ssTitle = getString(R.string.key_start_screensaver_title)
        val ssKey = Prefs.getKeyStartScreensaver(this)
        val ssLabel = KeyPolicy.keyLabel(ssKey)
        val ssBadge = when {
            !hasA11y -> getString(R.string.req_badge_a11y)
            !hasSofadrop -> getString(R.string.req_badge_sofadrop)
            ssKey > 0 -> ssLabel
            else -> getString(R.string.state_off)
        }
        val ssSub = if (shortcutMissing.isNotEmpty()) {
            getString(R.string.req_subtitle_missing_fmt, shortcutMissing.joinToString(" + "))
        } else {
            formatKeySummary(
                ssKey,
                Prefs.getTriggerStartScreensaver(this),
                Prefs.getScopeStartScreensaver(this),
            )
        }
        rootList.addView(
            actionRow(
                tag = "key_ss",
                title = ssTitle,
                subtitle = ssSub,
                helpText = getString(R.string.key_start_screensaver_help),
                badge = ssBadge,
                badgeOk = shortcutMissing.isEmpty() && ssKey > 0,
                missingReqs = shortcutMissing,
            ) {
                if (shortcutMissing.isNotEmpty()) {
                    showLockedFeatureDialog(
                        featureTitle = ssTitle,
                        missing = shortcutMissing,
                        setupTag = primarySetupTag.takeIf { !hasA11y && !hasSecure && mode.isFireTv },
                        goA11y = !hasA11y && (!mode.isFireTv || hasSecure),
                    )
                } else {
                    showKeyOptionsDialog(isOpenWallpaper = false)
                }
            },
        )

        // --- Updates & Info section ---
        rootList.addView(sectionHeader(getString(R.string.section_info)))
        rootList.addView(
            actionRow(
                tag = "check_updates",
                title = getString(R.string.check_updates_title),
                subtitle = getString(R.string.check_updates_desc),
                helpText = getString(R.string.check_updates_help),
            ) { checkUpdatesManually() },
        )
        rootList.addView(
            actionRow(
                tag = "diagnostics",
                title = getString(R.string.diagnostics_title),
                subtitle = getString(R.string.diagnostics_desc),
                helpText = getString(R.string.diagnostics_help),
            ) { showDiagnosticsDialog() },
        )
        rootList.addView(
            actionRow(
                tag = "about",
                title = getString(R.string.about_title),
                subtitle = getString(R.string.about_desc),
                helpText = getString(R.string.about_help),
            ) { showAboutDialog() },
        )
        rootList.addView(
            actionRow(
                tag = "run_wizard",
                title = getString(R.string.run_setup_wizard_title),
                subtitle = getString(R.string.run_setup_wizard_desc),
                helpText = getString(R.string.run_setup_wizard_help),
            ) { openOnboarding() },
        )

        // --- Maintenance section ---
        rootList.addView(sectionHeader(getString(R.string.section_maintenance)))
        rootList.addView(
            actionRow(
                tag = "undo",
                title = getString(R.string.undo_title),
                subtitle = getString(R.string.undo_desc),
                helpText = getString(R.string.undo_help),
            ) { confirmUndo() },
        )

        val target = currentFocusTag?.let { rootList.findViewWithTag<View>(it) }
            ?: rootList.findViewWithTag<View>("update_banner")
            ?: rootList.findViewWithTag<View>("setup_tv")
            ?: rootList.findViewWithTag<View>("setup_qr")
            ?: rootList.findViewWithTag<View>("setup_picker")
        target?.requestFocus()
    }

    private fun updateSidePanel(
        hasSecure: Boolean,
        hasOverlay: Boolean,
        hasA11y: Boolean,
        hasSofadrop: Boolean,
        currentDreamLabel: String,
    ) {
        sideStatusBox.removeAllViews()
        sideStatusBox.addView(statusRow(getString(R.string.label_secure_settings), getString(if (hasSecure) R.string.state_ok else R.string.state_missing), hasSecure))
        sideStatusBox.addView(statusRow(getString(R.string.label_overlay), getString(if (hasOverlay) R.string.state_ok else R.string.state_missing), hasOverlay))
        sideStatusBox.addView(statusRow(getString(R.string.label_accessibility), getString(if (hasA11y) R.string.state_on else R.string.state_off), hasA11y))
        sideStatusBox.addView(statusRow(getString(R.string.label_sofadrop), getString(if (hasSofadrop) R.string.sofadrop_installed else R.string.sofadrop_missing), hasSofadrop))

        sideScreensaverValue.text = if (
            mode == DeviceMode.FIRE_OS_8 &&
            Prefs.isFireOs8ReplaceAmbient(this) &&
            hasA11y &&
            hasOverlay &&
            hasSofadrop
        ) {
            getString(R.string.panel_active_ambient_replace)
        } else {
            currentDreamLabel
        }

        val footerNote = if (Updater.isAvailable(this)) {
            getString(R.string.footer_update_ready, Prefs.getUpdateVersion(this))
        } else {
            getString(R.string.footer_up_to_date)
        }
        footerView.text = getString(R.string.footer_version_fmt, BuildConfig.VERSION_NAME, footerNote)
    }

    private fun statusRow(label: String, state: String, ok: Boolean): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3f), 0, dp(3f))
            addView(UiKit.statusDot(this@MainActivity, ok))
            addView(TextView(this@MainActivity).apply {
                text = label
                setTextColor(UiKit.TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = UiKit.nunitoBold(this@MainActivity)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(this@MainActivity).apply {
                text = state
                setTextColor(if (ok) UiKit.EMERALD else UiKit.AMBER)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = UiKit.nunitoExtraBold(this@MainActivity)
            })
        }

    private fun buildHeader(): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10f))
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.mipmap.ic_launcher)
                layoutParams = LinearLayout.LayoutParams(dp(32f), dp(32f)).apply { marginEnd = dp(10f) }
            })
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.app_name)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = UiKit.nunitoBold(this@MainActivity)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val deviceName = when (mode) {
                DeviceMode.FIRE_OS_8 -> R.string.device_fire_os_8
                DeviceMode.FIRE_OS_7 -> if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) R.string.device_fire_os_6 else R.string.device_fire_os_7
                DeviceMode.GOOGLE_TV -> R.string.device_google_tv
                DeviceMode.ANDROID_TV -> R.string.device_android_tv
            }
            addView(UiKit.pillView(this@MainActivity, getString(deviceName), gradient = true))
        }

    private fun sectionHeader(text: String): View = TextView(this).apply {
        this.text = text.uppercase()
        setTextColor(UiKit.CORAL_START)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        typeface = UiKit.nunitoExtraBold(this@MainActivity)
        letterSpacing = 0.1f
        setPadding(dp(4f), dp(14f), 0, dp(7f))
    }

    private fun updateContextRequirement(missing: List<String>?) {
        if (missing == null) {
            contextReqView.visibility = View.GONE
            return
        }
        contextReqView.visibility = View.VISIBLE
        if (missing.isEmpty()) {
            contextReqView.text = getString(R.string.req_status_ready)
            contextReqView.setTextColor(0xFF6EE7B7.toInt())
            contextReqView.background = UiKit.roundedRect(this, 0x2634D399, 99f, 0x6634D399, 1f)
        } else {
            contextReqView.text = getString(R.string.req_status_missing_fmt, missing.joinToString(" + "))
            contextReqView.setTextColor(0xFFFCD34D.toInt())
            contextReqView.background = UiKit.roundedRect(this, 0x26F59E0B, 99f, 0x66F59E0B, 1f)
        }
    }

    private fun showLockedFeatureDialog(
        featureTitle: String,
        missing: List<String>,
        setupTag: String? = null,
        goA11y: Boolean = false,
    ) {
        val message = getString(R.string.req_locked_msg_fmt, featureTitle, missing.joinToString("\n• "))
        when {
            goA11y -> TvDialogs.confirm(
                context = this,
                eyebrow = getString(R.string.modal_eyebrow_setup),
                title = getString(R.string.req_locked_title),
                message = message,
                positiveLabel = getString(R.string.req_go_a11y_btn),
                negativeLabel = getString(R.string.close_btn),
            ) { toggleOrOpenAccessibility() }
            setupTag != null -> TvDialogs.confirm(
                context = this,
                eyebrow = getString(R.string.modal_eyebrow_setup),
                title = getString(R.string.req_locked_title),
                message = message,
                positiveLabel = getString(R.string.req_go_setup_btn),
                negativeLabel = getString(R.string.close_btn),
            ) { rootList.findViewWithTag<View>(setupTag)?.requestFocus() }
            else -> TvDialogs.confirm(
                context = this,
                eyebrow = getString(R.string.modal_eyebrow_setup),
                title = getString(R.string.req_locked_title),
                message = message,
                positiveLabel = getString(R.string.ok_btn),
                negativeLabel = null,
            ) {}
        }
    }

    private fun actionRow(
        tag: String,
        title: String,
        subtitle: String,
        helpText: String,
        badge: String? = null,
        badgeOk: Boolean = false,
        highlight: Boolean = false,
        missingReqs: List<String>? = null,
        badgeToneOverride: UiKit.BadgeTone? = null,
        onClick: () -> Unit,
    ): View {
        val restingFill = if (highlight) 0x26FB8B2F else UiKit.BG_CARD
        val restingStroke = if (highlight) 0x66FB8B2F else UiKit.BORDER_SUBTLE
        val restingBg = UiKit.roundedRect(this, restingFill, 14f, restingStroke, 1f)
        val focusedBg = UiKit.roundedRect(this, 0xFF222A3B.toInt(), 14f, Color.WHITE, 2f)

        val titleView = TextView(this).apply {
            text = title
            setTextColor(UiKit.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = UiKit.nunitoExtraBold(this@MainActivity)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val subtitleView = TextView(this).apply {
            text = subtitle
            setTextColor(UiKit.TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = UiKit.nunitoBold(this@MainActivity)
            setPadding(0, dp(2f), 0, 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }

        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(titleView)
            addView(subtitleView)
        }

        val badgeTone = badgeToneOverride ?: when {
            !missingReqs.isNullOrEmpty() -> UiKit.BadgeTone.AMBER
            badgeOk || badge.equals(getString(R.string.state_ready), ignoreCase = true) -> UiKit.BadgeTone.GREEN
            highlight -> UiKit.BadgeTone.CORAL
            else -> UiKit.BadgeTone.MUTED
        }
        val badgeView = badge?.let {
            UiKit.makeBadge(this, it, badgeTone).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = dp(12f) }
            }
        }

        val row = LinearLayout(this).apply {
            this.tag = tag
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8f) }
            addView(texts)
            if (badgeView != null) addView(badgeView)
            UiKit.applyTvFocus(this, restingBg, focusedBg, scale = 1.02f) { hasFocus ->
                if (hasFocus) {
                    contextTitleView.text = title
                    contextDescView.text = helpText
                    updateContextRequirement(missingReqs)
                    post {
                        requestRectangleOnScreen(
                            Rect(0, -dp(56f), width, height + dp(84f)),
                            false,
                        )
                    }
                }
            }
            setOnClickListener { onClick() }
        }
        return row
    }

    // --- Setup flows ---

    private fun startFireTvSetup() {
        if (!SetupManager.isAdbEnabled(this)) {
            TvDialogs.confirm(
                context = this,
                eyebrow = getString(R.string.modal_eyebrow_setup),
                title = getString(R.string.adb_off_title),
                message = getString(if (mode == DeviceMode.ANDROID_TV) R.string.adb_off_msg_android else R.string.adb_off_msg),
                positiveLabel = getString(R.string.open_dev_options),
                negativeLabel = getString(R.string.close_btn),
            ) { openDeveloperOptions() }
            return
        }
        if (SetupManager.hasAlwaysOnVpn(this)) {
            showAlwaysOnVpnDialog()
            return
        }
        val hasVpn = SetupManager.hasActiveOtherVpn(this)
        val msg = getString(R.string.setup_explain_msg) +
            if (hasVpn) getString(R.string.setup_explain_vpn_note) else ""
        TvDialogs.confirm(
            context = this,
            eyebrow = getString(R.string.modal_eyebrow_setup),
            title = getString(R.string.setup_explain_title),
            message = msg,
            positiveLabel = getString(R.string.start_btn),
            negativeLabel = getString(R.string.cancel_btn),
        ) { askVpnAndRun() }
    }

    private fun showAlwaysOnVpnDialog() {
        TvDialogs.confirm(
            context = this,
            eyebrow = getString(R.string.modal_eyebrow_setup),
            title = getString(R.string.always_on_vpn_title),
            message = getString(R.string.always_on_vpn_msg),
            positiveLabel = getString(R.string.show_commands),
            negativeLabel = getString(R.string.close_btn),
        ) { showManualCommandsDialog() }
    }

    private fun askVpnAndRun() {
        val prepareIntent = runCatching { VpnService.prepare(this) }.getOrNull()
        if (prepareIntent != null) {
            vpnLauncher.launch(prepareIntent)
        } else {
            runVpnAdbSetup()
        }
    }

    private fun runVpnAdbSetup() {
        progressDialog?.dismiss()
        progressDialog = TvDialogs.progress(this, getString(R.string.setting_up_progress))

        val started = AdbVpnService.run(this, SetupManager.setupCommands(packageName)) { _, error ->
            progressDialog?.dismiss()
            progressDialog = null
            if (error == null) {
                if (!SetupManager.hasWriteSecureSettings(this)) {
                    render("setup_tv")
                    TvDialogs.confirm(
                        context = this,
                        eyebrow = getString(R.string.modal_eyebrow_setup),
                        title = getString(R.string.setup_failed_title),
                        message = getString(R.string.setup_incomplete_msg),
                        positiveLabel = getString(R.string.show_commands),
                        negativeLabel = getString(R.string.close_btn),
                    ) { showManualCommandsDialog() }
                } else {
                    SetupManager.enableAccessibilityService(this)
                    render("setup_tv")
                    TvDialogs.confirm(
                        context = this,
                        eyebrow = getString(R.string.modal_eyebrow_setup),
                        title = getString(R.string.setup_done_title),
                        message = getString(R.string.setup_done_msg_fire),
                        positiveLabel = getString(R.string.ok_btn),
                        negativeLabel = null,
                    ) {}
                }
            } else {
                TvDialogs.confirm(
                    context = this,
                    eyebrow = getString(R.string.modal_eyebrow_setup),
                    title = getString(R.string.setup_failed_title),
                    message = getString(R.string.setup_failed_msg, error),
                    positiveLabel = getString(R.string.show_commands),
                    negativeLabel = getString(R.string.close_btn),
                ) { showManualCommandsDialog() }
            }
        }
        if (!started) {
            progressDialog?.dismiss()
            progressDialog = null
            showManualCommandsDialog()
        }
    }

    private fun startPhoneQrSetup() {
        qrDoneHandled = false
        QrPairingService.start(this)

        lateinit var handle: TvDialogs.QrDialogHandle
        handle = TvDialogs.qrSetup(
            context = this,
            onOpenDeveloperOptions = { openDeveloperOptions() },
            onCancel = { QrPairingService.stop(this) },
        )
        handle.dialog.setOnDismissListener {
            QrPairingService.onStateChanged = null
            if (qrDialog === handle.dialog) qrDialog = null
        }

        QrPairingService.onStateChanged = { st ->
            handle.applyState(st)
            if (st.done) handleQrCompleted("setup_qr")
        }
        qrDialog?.dismiss()
        qrDialog = handle.dialog
        handle.dialog.show()
        val initial = QrPairingService.currentState
        handle.applyState(initial)
        if (initial.done) handleQrCompleted("setup_qr")
    }

    private fun handleQrCompleted(focusTag: String) {
        if (qrDoneHandled) return
        qrDoneHandled = true
        qrDialog?.dismiss()
        qrDialog = null
        toast(getString(R.string.qr_paired_toast))
        render(focusTag)
    }

    private fun showManualCommandsDialog() {
        TvDialogs.codeViewer(
            context = this,
            eyebrow = getString(R.string.modal_eyebrow_adb),
            title = getString(R.string.manual_commands_title),
            content = SetupManager.manualAdbCommands(this, mode),
        )
    }

    private fun openDeveloperOptions() {
        val target = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        if (runCatching { startActivity(target) }.isFailure) {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    private fun openAndroidTvPicker() {
        val dream = Intent(Settings.ACTION_DREAM_SETTINGS)
        if (runCatching { startActivity(dream) }.isFailure) {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    private fun toggleOrOpenAccessibility() {
        if (SetupManager.hasWriteSecureSettings(this)) {
            if (SetupManager.isAccessibilityEnabled(this)) {
                SetupManager.disableAccessibilityService(this)
            } else {
                SetupManager.enableAccessibilityService(this)
            }
            render("setup_a11y")
            return
        }
        if (runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }.isFailure) {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    // --- Screensaver actions ---

    private fun toggleFireOs8Ambient() {
        val next = !Prefs.isFireOs8ReplaceAmbient(this)
        if (next) {
            if (ScreensaverManager.findSofadropPackage(this) == null) {
                toast(getString(R.string.need_sofadrop_msg))
                return
            }
            if (SetupManager.hasWriteSecureSettings(this) && !SetupManager.isAccessibilityEnabled(this)) {
                SetupManager.enableAccessibilityService(this)
            }
            if (!SetupManager.hasOverlayPermission(this) || !SetupManager.isAccessibilityEnabled(this)) {
                toast(getString(R.string.need_setup_first_msg))
                return
            }
            Prefs.setWantAccessibility(this, true)
        }
        Prefs.setFireOs8ReplaceAmbient(this, next)
        render("fire8_replace")
    }

    private fun showDreamPickerDialog() {
        val options = ScreensaverManager.listDreams(this)
        if (options.isEmpty()) {
            toast(getString(R.string.no_dreams_found))
            return
        }
        if (!SetupManager.hasWriteSecureSettings(this) && mode == DeviceMode.ANDROID_TV) {
            openAndroidTvPicker()
            return
        }
        val currentComponent = ScreensaverManager.currentScreensaver(this)
        val items = options.map { opt ->
            val badge = when {
                opt.isSofadrop -> getString(R.string.dream_badge_sofadrop)
                opt.isOriginal -> getString(R.string.dream_badge_original)
                else -> null
            }
            val tone = when {
                opt.isSofadrop -> UiKit.BadgeTone.CORAL
                opt.isOriginal -> UiKit.BadgeTone.AMBER
                else -> UiKit.BadgeTone.MUTED
            }
            TvDialogs.PickerItem(
                title = opt.label,
                subtitle = opt.component.substringBefore('/'),
                badge = badge,
                badgeTone = tone,
                checked = ScreensaverManager.isSameComponent(opt.component, currentComponent),
            )
        }

        TvDialogs.picker(
            context = this,
            eyebrow = getString(R.string.modal_eyebrow_screensaver),
            title = getString(R.string.choose_screensaver_title),
            description = getString(R.string.dream_picker_desc),
            items = items,
        ) { idx ->
            val chosen = options[idx]
            if (ScreensaverManager.applyScreensaver(this, chosen.component, mode)) {
                toast(getString(R.string.screensaver_applied_toast, chosen.label))
                render("dream_picker")
            } else {
                toast(getString(R.string.screensaver_apply_failed))
            }
        }
    }

    private fun showTimeoutDialog() {
        val minutes = intArrayOf(2, 5, 10, 15, 30)
        val timeoutMs = ScreensaverManager.currentTimeoutMs(this, mode)
        val currentMins = if (ScreensaverManager.isNeverTimeoutMs(timeoutMs)) {
            -1L
        } else {
            (timeoutMs / 60_000L).coerceAtLeast(1L)
        }
        val items = minutes.map { m ->
            TvDialogs.PickerItem(
                title = getString(R.string.timeout_minutes_fmt, m),
                checked = (m.toLong() == currentMins),
            )
        }
        TvDialogs.picker(
            context = this,
            eyebrow = getString(R.string.modal_eyebrow_timeout),
            title = getString(R.string.timeout_title),
            description = getString(R.string.timeout_picker_desc),
            items = items,
        ) { idx ->
            val chosenMin = minutes[idx]
            if (ScreensaverManager.applyTimeoutMs(this, mode, chosenMin * 60_000L)) {
                toast(getString(R.string.timeout_applied_toast, chosenMin))
                render("timeout")
            } else {
                toast(getString(R.string.need_setup_first_msg))
            }
        }
    }

    // --- Remote button mapping ---

    private fun triggerLabel(trigger: String): String =
        getString(if (trigger == Prefs.TRIGGER_LONG) R.string.trigger_long else R.string.trigger_short)

    private fun scopeLabel(scope: String): String =
        getString(if (scope == Prefs.SCOPE_ANYWHERE) R.string.scope_anywhere else R.string.scope_launcher)

    private fun formatKeySummary(keyCode: Int, trigger: String, scope: String): String {
        if (keyCode <= 0) return getString(R.string.key_not_assigned)
        return KeyPolicy.describeShortcut(KeyPolicy.keyLabel(keyCode), triggerLabel(trigger), scopeLabel(scope))
    }

    private fun showKeyOptionsDialog(isOpenWallpaper: Boolean) {
        val titleRes = if (isOpenWallpaper) R.string.key_open_wallpaper_title else R.string.key_start_screensaver_title
        val focusTag = if (isOpenWallpaper) "key_open" else "key_ss"

        fun buildState(): Pair<String, List<TvDialogs.PickerItem>> {
            val currentKey = if (isOpenWallpaper) Prefs.getKeyOpenWallpaper(this) else Prefs.getKeyStartScreensaver(this)
            val currentTrigger = if (isOpenWallpaper) Prefs.getTriggerOpenWallpaper(this) else Prefs.getTriggerStartScreensaver(this)
            val currentScope = if (isOpenWallpaper) Prefs.getScopeOpenWallpaper(this) else Prefs.getScopeStartScreensaver(this)
            val keyName = KeyPolicy.keyLabel(currentKey)
            val assignedLabel = keyName.ifEmpty { getString(R.string.key_not_assigned) }
            val hasCustom = currentKey > 0 ||
                currentTrigger != Prefs.TRIGGER_SHORT ||
                currentScope != Prefs.SCOPE_LAUNCHER

            val list = buildList {
                add(
                    TvDialogs.PickerItem(
                        title = getString(R.string.key_action_assign),
                        badge = keyName.takeIf { it.isNotEmpty() },
                        badgeTone = UiKit.BadgeTone.GREEN,
                    ),
                )
                add(
                    TvDialogs.PickerItem(
                        title = getString(R.string.key_options_trigger_title),
                        value = triggerLabel(currentTrigger),
                    ),
                )
                add(
                    TvDialogs.PickerItem(
                        title = getString(R.string.key_options_scope_title),
                        value = scopeLabel(currentScope),
                    ),
                )
                if (hasCustom) {
                    add(
                        TvDialogs.PickerItem(
                            title = getString(R.string.key_action_reset),
                            subtitle = getString(R.string.key_action_reset_desc),
                            destructive = true,
                        ),
                    )
                }
            }
            return getString(R.string.key_options_current_fmt, assignedLabel) to list
        }

        val (initialDesc, initialItems) = buildState()
        TvDialogs.dynamicPicker(
            context = this,
            eyebrow = getString(R.string.modal_eyebrow_remote),
            title = getString(titleRes),
            description = initialDesc,
            items = initialItems,
            initialFocusIndex = 0,
        ) { idx, picker ->
            val currentKey = if (isOpenWallpaper) Prefs.getKeyOpenWallpaper(this) else Prefs.getKeyStartScreensaver(this)
            val currentTrigger = if (isOpenWallpaper) Prefs.getTriggerOpenWallpaper(this) else Prefs.getTriggerStartScreensaver(this)
            val currentScope = if (isOpenWallpaper) Prefs.getScopeOpenWallpaper(this) else Prefs.getScopeStartScreensaver(this)

            when (idx) {
                0 -> startKeyCapture(isOpenWallpaper, focusTag) {
                    val (desc, list) = buildState()
                    picker.refresh(desc, list, 0)
                }
                1 -> {
                    val nextTrigger = if (currentTrigger == Prefs.TRIGGER_LONG) Prefs.TRIGGER_SHORT else Prefs.TRIGGER_LONG
                    if (isOpenWallpaper) Prefs.setTriggerOpenWallpaper(this, nextTrigger)
                    else Prefs.setTriggerStartScreensaver(this, nextTrigger)
                    clearConflictingShortcutIfNeeded(isOpenWallpaper, currentKey, nextTrigger)
                    render(focusTag)
                    val (desc, list) = buildState()
                    picker.refresh(desc, list, 1)
                }
                2 -> {
                    val nextScope = if (currentScope == Prefs.SCOPE_ANYWHERE) Prefs.SCOPE_LAUNCHER else Prefs.SCOPE_ANYWHERE
                    if (isOpenWallpaper) Prefs.setScopeOpenWallpaper(this, nextScope)
                    else Prefs.setScopeStartScreensaver(this, nextScope)
                    render(focusTag)
                    val (desc, list) = buildState()
                    picker.refresh(desc, list, 2)
                }
                3 -> {
                    if (isOpenWallpaper) {
                        Prefs.setKeyOpenWallpaper(this, 0)
                        Prefs.setTriggerOpenWallpaper(this, Prefs.TRIGGER_SHORT)
                        Prefs.setScopeOpenWallpaper(this, Prefs.SCOPE_LAUNCHER)
                    } else {
                        Prefs.setKeyStartScreensaver(this, 0)
                        Prefs.setTriggerStartScreensaver(this, Prefs.TRIGGER_SHORT)
                        Prefs.setScopeStartScreensaver(this, Prefs.SCOPE_LAUNCHER)
                    }
                    toast(getString(R.string.key_reset_toast))
                    render(focusTag)
                    val (desc, list) = buildState()
                    picker.refresh(desc, list, 0)
                }
            }
        }
    }

    private fun clearConflictingShortcutIfNeeded(editedOpenWallpaper: Boolean, keyCode: Int, trigger: String) {
        val otherKey = if (editedOpenWallpaper) Prefs.getKeyStartScreensaver(this) else Prefs.getKeyOpenWallpaper(this)
        val otherTrigger = if (editedOpenWallpaper) Prefs.getTriggerStartScreensaver(this) else Prefs.getTriggerOpenWallpaper(this)
        if (KeyPolicy.hasShortcutConflict(keyCode, trigger, otherKey, otherTrigger)) {
            if (editedOpenWallpaper) Prefs.setKeyStartScreensaver(this, 0)
            else Prefs.setKeyOpenWallpaper(this, 0)
            toast(getString(R.string.key_conflict_cleared_toast))
        }
    }

    private fun startKeyCapture(
        isOpenWallpaper: Boolean,
        focusTag: String,
        onCaptured: () -> Unit = {},
    ) {
        if (!SetupManager.isAccessibilityEnabled(this)) {
            if (SetupManager.hasWriteSecureSettings(this)) {
                SetupManager.enableAccessibilityService(this)
            } else {
                toast(getString(R.string.need_setup_first_msg))
                return
            }
        }

        val dialog = TvDialogs.keyCapture(
            context = this,
            title = getString(R.string.capture_key_title),
            message = getString(if (mode.isFireTv) R.string.capture_key_msg_fire else R.string.capture_key_msg),
        )

        dialog.setOnDismissListener {
            CompanionAccessibilityService.keyCaptureListener = null
            if (captureDialog === dialog) captureDialog = null
        }

        CompanionAccessibilityService.keyCaptureListener = { keyCode ->
            runOnUiThread {
                if (keyCode == KeyEvent.KEYCODE_BACK) {
                    dialog.dismiss()
                } else if (!KeyPolicy.isAllowedForMapping(keyCode)) {
                    toast(getString(R.string.key_reserved_toast))
                } else {
                    val trigger = if (isOpenWallpaper) Prefs.getTriggerOpenWallpaper(this)
                    else Prefs.getTriggerStartScreensaver(this)
                    if (isOpenWallpaper) Prefs.setKeyOpenWallpaper(this, keyCode)
                    else Prefs.setKeyStartScreensaver(this, keyCode)
                    Prefs.setWantAccessibility(this, true)
                    clearConflictingShortcutIfNeeded(isOpenWallpaper, keyCode, trigger)
                    dialog.dismiss()
                    toast(getString(R.string.key_saved_toast, KeyPolicy.keyLabel(keyCode)))
                    render(focusTag)
                    onCaptured()
                }
            }
        }

        captureDialog = dialog
        dialog.show()
    }

    // --- Updates, Diagnostics, About, Undo ---

    private fun checkUpdatesManually() {
        progressDialog?.dismiss()
        progressDialog = TvDialogs.progress(this, getString(R.string.update_checking))

        Thread({
            val res = Updater.check(applicationContext, force = true)
            runOnUiThread {
                progressDialog?.dismiss()
                progressDialog = null
                when (res) {
                    is Updater.CheckResult.Available -> {
                        render("check_updates")
                        showUpdateFoundDialog(res.version, res.notes)
                    }
                    is Updater.CheckResult.UpToDate -> {
                        toast(getString(R.string.update_up_to_date, res.current))
                        render("check_updates")
                    }
                    is Updater.CheckResult.Error ->
                        toast(getString(R.string.update_check_failed, res.message))
                }
            }
        }, "SofadropManualUpdateCheck").apply { isDaemon = true; start() }
    }

    private fun showUpdateFoundDialog(version: String, notes: String) {
        val body = notes.ifBlank { getString(R.string.update_no_notes) }
        TvDialogs.confirm(
            context = this,
            eyebrow = getString(R.string.modal_eyebrow_update),
            title = getString(R.string.update_found_title, version),
            message = body,
            positiveLabel = getString(R.string.update_install_btn),
            negativeLabel = getString(R.string.close_btn),
        ) { startUpdateInstall() }
    }

    private fun startUpdateInstall() {
        if (!SetupManager.canRequestPackageInstalls(this)) {
            TvDialogs.confirm(
                context = this,
                eyebrow = getString(R.string.modal_eyebrow_update),
                title = getString(R.string.install_unknown_title),
                message = getString(R.string.install_unknown_msg),
                positiveLabel = getString(R.string.install_unknown_btn),
                negativeLabel = getString(R.string.cancel_btn),
            ) {
                val opened = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && runCatching {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:$packageName"),
                        ),
                    )
                }.isSuccess
                if (!opened) {
                    runCatching { startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                }
            }
            return
        }
        progressDialog?.dismiss()
        progressDialog = TvDialogs.progress(this, getString(R.string.update_downloading))

        Thread({
            try {
                UpdateInstaller.install(applicationContext)
            } catch (e: Exception) {
                runOnUiThread {
                    progressDialog?.dismiss()
                    progressDialog = null
                    toast(getString(R.string.update_failed_msg, e.message ?: e.javaClass.simpleName))
                }
            }
        }, "SofadropUpdateInstall").apply { isDaemon = true; start() }
    }

    private fun showDiagnosticsDialog() {
        val report = Diagnostics.formatReport(Diagnostics.collect(this, mode))
        TvDialogs.codeViewer(
            context = this,
            eyebrow = getString(R.string.modal_eyebrow_diagnostics),
            title = getString(R.string.diagnostics_dialog_title),
            content = report,
        )
    }

    private fun showAboutDialog() {
        TvDialogs.about(
            context = this,
            title = getString(R.string.about_dialog_title),
            versionBadge = getString(R.string.about_version_badge, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
            bodyText = getString(
                R.string.about_dialog_body,
                Updater.GITHUB_URL,
                Updater.KOFI_URL,
            ),
            kofiUrl = Updater.KOFI_URL,
            kofiHint = getString(R.string.about_kofi_hint),
        )
    }

    private fun confirmUndo() {
        TvDialogs.confirm(
            context = this,
            eyebrow = getString(R.string.modal_eyebrow_maintenance),
            title = getString(R.string.undo_title),
            message = getString(R.string.undo_confirm_msg),
            positiveLabel = getString(R.string.undo_btn),
            negativeLabel = getString(R.string.cancel_btn),
        ) {
            SetupManager.undoAll(this)
            toast(getString(R.string.undo_done_toast))
            render("undo")
        }
    }

    // --- Onboarding wizard ---

    private val onboardingListener = object : OnboardingView.Listener {
        override fun onStepChanged(step: OnboardingStep) {
            handleOnboardingStep(step)
        }

        override fun onDismissToDashboard() {
            finishOnboardingToDashboard()
        }

        override fun onFireTvConnect() {
            startOnboardingFireTvConnect()
        }

        override fun onOpenManualAdb() {
            showManualCommandsDialog()
        }

        override fun onGoogleTvOpenWirelessDebugging() {
            openDeveloperOptions()
        }

        override fun onGoogleTvRetryQr() {
            restartOnboardingQr()
        }

        override fun onAndroidTvOpenSettings() {
            openAndroidTvPicker()
        }

        override fun onAndroidTvAlreadySelected() {
            startOnboardingAndroidTvApply()
        }

        override fun onTestScreensaver() {
            runTestScreensaver()
        }

        override fun onTryAgain() {
        }
    }

    private fun openOnboarding() {
        showOnboarding(initialStep = OnboardingStep.WELCOME, preview = false)
    }

    private fun showOnboarding(
        initialStep: OnboardingStep = OnboardingStep.WELCOME,
        preview: Boolean = false,
    ) {
        stopOnboardingQr()
        onboardingView?.let { rootFrame.removeView(it) }
        val view = OnboardingView(
            context = this,
            mode = mode,
            listener = onboardingListener,
            initialStep = initialStep,
            initialChoices = OnboardingChoices(
                setScreensaver = true,
                autoRestore = Prefs.isAutoRestoreScreensaver(this),
                remoteShortcuts = Prefs.getWantAccessibility(this),
            ),
        )
        onboardingView = view
        dashboardView.visibility = View.GONE
        rootFrame.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        if (preview && (initialStep == OnboardingStep.APPLYING || initialStep == OnboardingStep.DONE)) {
            view.setStepItems(previewItemsFor(initialStep))
        }
        handleOnboardingStep(initialStep)
    }

    private fun finishOnboardingToDashboard() {
        Prefs.setOnboardingDone(this, true)
        dismissOnboarding()
    }

    private fun dismissOnboarding() {
        stopOnboardingQr()
        onboardingView?.let { rootFrame.removeView(it) }
        onboardingView = null
        pendingOnboardingChoices = null
        dashboardView.visibility = View.VISIBLE
        render()
    }

    private fun handleOnboardingStep(step: OnboardingStep) {
        if (mode == DeviceMode.GOOGLE_TV && mode.supportsWirelessPairing()) {
            if (step == OnboardingStep.CONNECT) {
                if (!onboardingQrActive) startOnboardingQr()
            } else if (onboardingQrActive) {
                stopOnboardingQr()
            }
        }
    }

    private fun startOnboardingQr() {
        onboardingQrActive = true
        onboardingQrDoneHandled = false
        QrPairingService.start(this)
        QrPairingService.onStateChanged = { state ->
            val view = onboardingView
            if (view != null) {
                view.setQrState(state)
                if (state.done) handleOnboardingQrCompleted(state)
            }
        }
        val initial = QrPairingService.currentState
        onboardingView?.setQrState(initial)
        if (initial.done) handleOnboardingQrCompleted(initial)
    }

    private fun restartOnboardingQr() {
        stopOnboardingQr()
        onboardingView?.setQrState(QrPairingService.State())
        rootFrame.postDelayed({
            val view = onboardingView ?: return@postDelayed
            if (mode == DeviceMode.GOOGLE_TV && mode.supportsWirelessPairing() &&
                view.currentStep == OnboardingStep.CONNECT &&
                !onboardingQrActive
            ) {
                startOnboardingQr()
            }
        }, 250L)
    }

    private fun stopOnboardingQr() {
        if (!onboardingQrActive) return
        onboardingQrActive = false
        QrPairingService.onStateChanged = null
        QrPairingService.stop(this)
    }

    private fun handleOnboardingQrCompleted(state: QrPairingService.State) {
        if (onboardingQrDoneHandled) return
        val view = onboardingView ?: return
        if (view.currentStep != OnboardingStep.CONNECT && view.currentStep != OnboardingStep.APPLYING) return
        onboardingQrDoneHandled = true
        stopOnboardingQr()
        val choices = view.choices
        view.showStep(OnboardingStep.APPLYING)
        view.setStepItems(googleTvWorkingItems(choices))
        rootFrame.postDelayed({
            if (onboardingView !== view) return@postDelayed
            applyOnboardingChoices(choices)
            view.setStepItems(evaluateStepItems(choices, mode))
            view.showStep(OnboardingStep.DONE)
            Prefs.setOnboardingDone(this, true)
        }, 700L)
    }

    private fun startOnboardingFireTvConnect() {
        val choices = onboardingView?.choices ?: return
        if (!SetupManager.isAdbEnabled(this)) {
            TvDialogs.confirm(
                context = this,
                eyebrow = getString(R.string.modal_eyebrow_setup),
                title = getString(R.string.adb_off_title),
                message = getString(if (mode == DeviceMode.ANDROID_TV) R.string.adb_off_msg_android else R.string.adb_off_msg),
                positiveLabel = getString(R.string.open_dev_options),
                negativeLabel = getString(R.string.close_btn),
            ) { openDeveloperOptions() }
            return
        }
        if (SetupManager.hasAlwaysOnVpn(this)) {
            showAlwaysOnVpnDialog()
            return
        }
        val prepareIntent = runCatching { VpnService.prepare(this) }.getOrNull()
        if (prepareIntent != null) {
            pendingOnboardingChoices = choices
            vpnLauncher.launch(prepareIntent)
        } else {
            runOnboardingVpnAdbSetup(choices)
        }
    }

    private fun runOnboardingVpnAdbSetup(choices: OnboardingChoices) {
        val view = onboardingView ?: return
        view.showStep(OnboardingStep.APPLYING)
        view.setStepItems(fireTvWorkingItems(choices))
        val started = AdbVpnService.run(this, SetupManager.setupCommands(packageName)) { _, error ->
            val current = onboardingView
            if (current === view) {
                if (error != null) {
                    showOnboardingCancelled(getString(R.string.onb_cancelled_error_fmt, error))
                } else {
                    if (SetupManager.hasWriteSecureSettings(this)) {
                        SetupManager.enableAccessibilityService(this)
                    }
                    applyOnboardingChoices(choices)
                    current.setStepItems(evaluateStepItems(choices, mode))
                    current.showStep(OnboardingStep.DONE)
                    Prefs.setOnboardingDone(this, true)
                }
            }
        }
        if (!started) {
            showOnboardingCancelled(
                getString(R.string.onb_cancelled_error_fmt, getString(R.string.onb_error_vpn_busy)),
            )
        }
    }

    private fun startOnboardingAndroidTvApply() {
        val view = onboardingView ?: return
        val choices = view.choices
        view.showStep(OnboardingStep.APPLYING)
        view.setStepItems(androidTvWorkingItems(choices))
        rootFrame.postDelayed({
            if (onboardingView !== view) return@postDelayed
            applyOnboardingChoices(choices)
            view.setStepItems(evaluateStepItems(choices, mode))
            view.showStep(OnboardingStep.DONE)
            Prefs.setOnboardingDone(this, true)
        }, 500L)
    }

    private fun showOnboardingCancelled(message: String? = null) {
        val view = onboardingView ?: return
        stopOnboardingQr()
        view.setCancelMessage(message)
        view.showStep(OnboardingStep.CANCELLED)
    }

    private fun applyOnboardingChoices(choices: OnboardingChoices) {
        val hasSecure = SetupManager.hasWriteSecureSettings(this)
        if (choices.remoteShortcuts) Prefs.setWantAccessibility(this, true)
        if (hasSecure && choices.remoteShortcuts && !SetupManager.isAccessibilityEnabled(this)) {
            SetupManager.enableAccessibilityService(this)
        }
        val autoRestoreApplies = mode == DeviceMode.FIRE_OS_7 || mode == DeviceMode.GOOGLE_TV
        if (autoRestoreApplies) Prefs.setAutoRestoreScreensaver(this, choices.autoRestore)
        if (!choices.setScreensaver) return
        if (ScreensaverManager.findSofadropPackage(this) == null) return
        when (mode) {
            DeviceMode.FIRE_OS_8 -> {
                if (SetupManager.hasOverlayPermission(this) && SetupManager.isAccessibilityEnabled(this)) {
                    Prefs.setFireOs8ReplaceAmbient(this, true)
                    Prefs.setWantAccessibility(this, true)
                }
            }
            DeviceMode.ANDROID_TV -> Unit
            else -> {
                val dream = ScreensaverManager.listDreams(this).firstOrNull { it.isSofadrop }
                if (dream != null) ScreensaverManager.applyScreensaver(this, dream.component, mode)
            }
        }
    }

    private fun evaluateStepItems(choices: OnboardingChoices, deviceMode: DeviceMode): List<StepItem> {
        val items = mutableListOf<StepItem>()
        val hasSecure = SetupManager.hasWriteSecureSettings(this)
        val hasOverlay = SetupManager.hasOverlayPermission(this)
        val hasA11y = SetupManager.isAccessibilityEnabled(this)
        val hasSofadrop = ScreensaverManager.findSofadropPackage(this) != null
        fun status(ok: Boolean): ItemStatus = if (ok) ItemStatus.ALLOWED else ItemStatus.WARNING

        val directAndroidTv = deviceMode == DeviceMode.ANDROID_TV && deviceMode.usesDirectSelfAdb()
        when {
            deviceMode.isFireTv -> {
                items += StepItem("secure", getString(R.string.onb_item_secure_settings), status(hasSecure))
                items += StepItem("overlay", getString(R.string.onb_item_overlay), status(hasOverlay))
                items += StepItem("a11y", getString(R.string.onb_item_accessibility), status(hasA11y))
            }
            deviceMode == DeviceMode.GOOGLE_TV || directAndroidTv -> {
                items += StepItem("secure", getString(R.string.onb_item_secure_settings), status(hasSecure))
                items += StepItem("a11y", getString(R.string.onb_item_accessibility), status(hasA11y))
            }
        }

        if (choices.setScreensaver) {
            val screensaverOk = when {
                !hasSofadrop -> false
                deviceMode == DeviceMode.FIRE_OS_8 ->
                    Prefs.isFireOs8ReplaceAmbient(this) && hasOverlay && hasA11y
                else -> {
                    val current = ScreensaverManager.currentScreensaver(this)
                    val selected = Prefs.getSelectedScreensaver(this)
                    current?.let { ScreensaverManager.isSofadropComponent(it) } == true ||
                        selected?.let { ScreensaverManager.isSofadropComponent(it) } == true
                }
            }
            val label = when {
                deviceMode == DeviceMode.FIRE_OS_8 -> getString(R.string.onb_item_fire8_ambient)
                deviceMode == DeviceMode.ANDROID_TV -> getString(R.string.onb_item_screensaver_selected)
                else -> getString(R.string.onb_item_screensaver)
            }
            items += StepItem("screensaver", label, status(screensaverOk))
        }

        val autoRestoreApplies = deviceMode == DeviceMode.FIRE_OS_7 || deviceMode == DeviceMode.GOOGLE_TV
        if (autoRestoreApplies && choices.autoRestore) {
            val ok = hasSecure && Prefs.isAutoRestoreScreensaver(this)
            items += StepItem("auto_restore", getString(R.string.onb_item_auto_restore), status(ok))
        }

        val hasCoreA11y = deviceMode.isFireTv || deviceMode == DeviceMode.GOOGLE_TV || directAndroidTv
        if (choices.remoteShortcuts && !hasCoreA11y) {
            items += StepItem("shortcuts", getString(R.string.onb_item_shortcuts), status(hasA11y))
        }

        if (items.isEmpty()) {
            items += StepItem("done", getString(R.string.onb_done_card_title), ItemStatus.ALLOWED)
        }
        return items
    }

    private fun fireTvWorkingItems(choices: OnboardingChoices): List<StepItem> = buildList {
        add(StepItem("adb", getString(R.string.onb_item_local_adb), ItemStatus.WORKING))
        add(StepItem("secure", getString(R.string.onb_item_secure_settings), ItemStatus.PENDING))
        if (mode.isFireTv) {
            add(StepItem("overlay", getString(R.string.onb_item_overlay), ItemStatus.PENDING))
        }
        add(StepItem("a11y", getString(R.string.onb_item_accessibility), ItemStatus.PENDING))
        if (choices.setScreensaver) {
            val label = when (mode) {
                DeviceMode.FIRE_OS_8 -> getString(R.string.onb_item_fire8_ambient)
                DeviceMode.ANDROID_TV -> getString(R.string.onb_item_screensaver_selected)
                else -> getString(R.string.onb_item_screensaver)
            }
            add(StepItem("screensaver", label, ItemStatus.PENDING))
        }
        if (choices.autoRestore && mode == DeviceMode.FIRE_OS_7) {
            add(StepItem("auto_restore", getString(R.string.onb_item_auto_restore), ItemStatus.PENDING))
        }
    }

    private fun googleTvWorkingItems(choices: OnboardingChoices): List<StepItem> = buildList {
        val hasSecure = SetupManager.hasWriteSecureSettings(this@MainActivity)
        val hasA11y = SetupManager.isAccessibilityEnabled(this@MainActivity)
        add(StepItem("pair", getString(R.string.onb_item_phone_paired), ItemStatus.ALLOWED))
        add(
            StepItem(
                "secure",
                getString(R.string.onb_item_secure_settings),
                if (hasSecure) ItemStatus.ALLOWED else ItemStatus.WORKING,
            ),
        )
        add(
            StepItem(
                "a11y",
                getString(R.string.onb_item_accessibility),
                if (hasA11y) ItemStatus.ALLOWED else ItemStatus.PENDING,
            ),
        )
        if (choices.setScreensaver) {
            add(StepItem("screensaver", getString(R.string.onb_item_screensaver), ItemStatus.PENDING))
        }
        if (choices.autoRestore) {
            add(StepItem("auto_restore", getString(R.string.onb_item_auto_restore), ItemStatus.PENDING))
        }
    }

    private fun androidTvWorkingItems(choices: OnboardingChoices): List<StepItem> = buildList {
        if (choices.setScreensaver) {
            add(StepItem("screensaver", getString(R.string.onb_item_screensaver_selected), ItemStatus.WORKING))
        }
        if (choices.remoteShortcuts) {
            add(StepItem("shortcuts", getString(R.string.onb_item_shortcuts), ItemStatus.PENDING))
        }
        if (isEmpty()) {
            add(StepItem("dashboard", getString(R.string.onb_done_card_title), ItemStatus.WORKING))
        }
    }

    private fun previewItemsFor(step: OnboardingStep): List<StepItem> = when (step) {
        OnboardingStep.APPLYING -> listOf(
            StepItem("adb", getString(R.string.onb_item_local_adb), ItemStatus.ALLOWED),
            StepItem("secure", getString(R.string.onb_item_secure_settings), ItemStatus.WORKING),
            StepItem("overlay", getString(R.string.onb_item_overlay), ItemStatus.PENDING),
            StepItem("a11y", getString(R.string.onb_item_accessibility), ItemStatus.PENDING),
        )
        OnboardingStep.DONE -> listOf(
            StepItem("secure", getString(R.string.onb_item_secure_settings), ItemStatus.ALLOWED),
            StepItem("overlay", getString(R.string.onb_item_overlay), ItemStatus.ALLOWED),
            StepItem("a11y", getString(R.string.onb_item_accessibility), ItemStatus.ALLOWED),
            StepItem("screensaver", getString(R.string.onb_item_screensaver), ItemStatus.ALLOWED),
        )
        else -> emptyList()
    }

    private fun runTestScreensaver() {
        if (!ScreensaverManager.launchSofadropScreensaver(this)) {
            toast(getString(R.string.need_sofadrop_msg))
        }
    }

    private fun parsePreviewMode(value: String?): DeviceMode? = when (value) {
        "google_tv" -> DeviceMode.GOOGLE_TV
        "fire_os_8" -> DeviceMode.FIRE_OS_8
        "fire_os_7" -> DeviceMode.FIRE_OS_7
        "android_tv" -> DeviceMode.ANDROID_TV
        else -> null
    }

    private fun parsePreviewStep(value: String?): OnboardingStep? = when (value) {
        "welcome" -> OnboardingStep.WELCOME
        "choose" -> OnboardingStep.CHOOSE_FEATURES
        "connect" -> OnboardingStep.CONNECT
        "applying" -> OnboardingStep.APPLYING
        "done" -> OnboardingStep.DONE
        "cancelled" -> OnboardingStep.CANCELLED
        else -> null
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Float): Int = UiKit.dp(this, value)

    companion object {
        const val EXTRA_QR_PAIRED = "extra_qr_paired"
        const val EXTRA_ONBOARDING_FORCE = "onboarding_force"
        const val EXTRA_ONBOARDING_PREVIEW_MODE = "onboarding_preview_mode"
        const val EXTRA_ONBOARDING_PREVIEW_STEP = "onboarding_preview_step"
    }
}
