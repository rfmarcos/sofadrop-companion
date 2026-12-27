package com.rfmarcos.sofadrop.companion

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.text.HtmlCompat
import com.rfmarcos.sofadrop.companion.wireless.QrPairingService

class OnboardingView(
    context: Context,
    private val mode: DeviceMode,
    private val listener: Listener,
    initialStep: OnboardingStep = OnboardingStep.WELCOME,
    initialChoices: OnboardingChoices = OnboardingChoices(),
) : FrameLayout(context) {

    interface Listener {
        fun onStepChanged(step: OnboardingStep) {}
        fun onDismissToDashboard()
        fun onFireTvConnect()
        fun onOpenManualAdb()
        fun onGoogleTvOpenWirelessDebugging()
        fun onGoogleTvRetryQr()
        fun onAndroidTvOpenSettings()
        fun onAndroidTvAlreadySelected()
        fun onTestScreensaver()
        fun onTryAgain()
    }

    private data class FeatureDef(
        val id: String,
        val labelRes: Int,
        val subtitleRes: Int?,
        val cardDescRes: Int,
    )

    var currentStep: OnboardingStep = initialStep
        private set

    var choices: OnboardingChoices = initialChoices
        private set

    private var stepItems: List<StepItem> = emptyList()
    private var cancelMessage: String? = null
    private var qrState: QrPairingService.State = QrPairingService.currentState

    private val dp: (Float) -> Int = { value -> UiKit.dp(context, value) }

    private lateinit var contentHost: LinearLayout
    private lateinit var bodyHost: FrameLayout
    private lateinit var stepperRow: LinearLayout
    private lateinit var footerRow: LinearLayout
    private lateinit var footerLabel: TextView

    private var pendingFocus: View? = null

    private var featureCardTitle: TextView? = null
    private var featureCardDesc: TextView? = null

    private var qrImage: ImageView? = null
    private var qrProgress: ProgressBar? = null
    private var qrUrl: TextView? = null
    private var qrStatusText: TextView? = null
    private var qrStatusDot: View? = null
    private var qrStatusProgress: ProgressBar? = null
    private var qrRenderedUrl: String? = null

    init {
        background = UiKit.screenBackground(context)
        clipChildren = false
        clipToPadding = false

        contentHost = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(44f), dp(36f), dp(44f), dp(36f))
            clipChildren = false
            clipToPadding = false
        }
        addView(
            contentHost,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        buildShell()
        renderStep()
    }

    fun showStep(step: OnboardingStep, notify: Boolean = true) {
        if (step != OnboardingStep.CANCELLED) cancelMessage = null
        currentStep = step
        renderStep()
        if (notify) listener.onStepChanged(step)
    }

    fun setStepItems(items: List<StepItem>) {
        stepItems = items
        if (currentStep == OnboardingStep.APPLYING || currentStep == OnboardingStep.DONE) {
            renderStep()
        }
    }

    fun setCancelMessage(message: String?) {
        cancelMessage = message
        if (currentStep == OnboardingStep.CANCELLED) renderStep()
    }

    fun setQrState(state: QrPairingService.State) {
        qrState = state
        val image = qrImage
        val progress = qrProgress
        val urlView = qrUrl
        if (image != null && progress != null && urlView != null) {
            val url = state.url
            if (!url.isNullOrBlank()) {
                if (url != qrRenderedUrl) {
                    qrRenderedUrl = url
                    image.setImageDrawable(Qr.drawable(context.resources, url))
                }
                image.visibility = View.VISIBLE
                progress.visibility = View.GONE
                urlView.text = url
            } else {
                image.visibility = View.GONE
                progress.visibility = View.VISIBLE
                urlView.text = state.error?.takeIf { it.isNotBlank() }
                    ?: context.getString(R.string.onb_google_qr_hint)
            }
        }
        val statusText = qrStatusText
        val statusDot = qrStatusDot
        if (statusText != null && statusDot != null) {
            val (message, color) = qrStatus(state)
            statusText.text = message
            statusText.setTextColor(color)
            (statusDot.background as? GradientDrawable)?.setColor(color)
            val busy = state.busy
            statusDot.visibility = if (busy) View.GONE else View.VISIBLE
            qrStatusProgress?.visibility = if (busy) View.VISIBLE else View.GONE
        }
    }

    fun handleBack(): Boolean {
        when (currentStep) {
            OnboardingStep.WELCOME -> return false
            OnboardingStep.APPLYING -> return true
            OnboardingStep.DONE, OnboardingStep.CANCELLED -> {
                listener.onDismissToDashboard()
                return true
            }
            else -> {
                val prev = OnboardingState.previousStep(currentStep) ?: return false
                showStep(prev)
                return true
            }
        }
    }

    // --- Shell ---

    private fun buildShell() {
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), 0, dp(12f), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        header.addView(ImageView(context).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(32f), dp(32f)).apply { marginEnd = dp(10f) }
        })
        header.addView(textView(context.getString(R.string.app_name), 16f, Color.WHITE, UiKit.nunitoBold(context)))
        header.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        stepperRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(stepperRow)
        contentHost.addView(header)

        bodyHost = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ).apply {
                topMargin = dp(12f)
                bottomMargin = dp(8f)
            }
            clipChildren = true
            clipToPadding = true
        }
        contentHost.addView(bodyHost)

        footerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), 0, dp(12f), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(14f) }
            clipChildren = false
            clipToPadding = false
        }
        footerRow.addView(TextView(context).apply {
            text = context.getString(R.string.onb_back_key)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = UiKit.nunitoExtraBold(context)
            gravity = Gravity.CENTER
            setPadding(dp(9f), dp(4f), dp(9f), dp(4f))
            background = UiKit.roundedRect(context, UiKit.BG_ROW, 6f, UiKit.BORDER_SUBTLE, 1f)
        })
        footerLabel = TextView(context).apply {
            setTextColor(UiKit.TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = UiKit.nunitoBold(context)
            setPadding(dp(8f), 0, 0, 0)
        }
        footerRow.addView(footerLabel)
        footerRow.setOnClickListener {
            if (currentStep == OnboardingStep.WELCOME) {
                listener.onDismissToDashboard()
            } else {
                handleBack()
            }
        }
        contentHost.addView(footerRow)
    }

    private fun renderStep() {
        renderStepper()
        renderFooter()
        bodyHost.removeAllViews()
        clearQrRefs()
        featureCardTitle = null
        featureCardDesc = null
        pendingFocus = null
        val body = buildBody()
        bodyHost.addView(
            body,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        focusLater()
    }

    private fun renderStepper() {
        stepperRow.removeAllViews()
        val active = OnboardingState.stepperIndex(currentStep)
        stepperRow.alpha = if (currentStep == OnboardingStep.WELCOME) 0.35f else 1f
        val labels = listOf(
            context.getString(R.string.onb_step_1),
            context.getString(R.string.onb_step_2),
            context.getString(R.string.onb_step_3),
        )
        labels.forEachIndexed { index, label ->
            if (index > 0) {
                stepperRow.addView(View(context).apply {
                    background = UiKit.roundedRect(context, 0x33FFFFFF, 2f)
                    layoutParams = LinearLayout.LayoutParams(dp(24f), dp(1.5f)).apply {
                        marginStart = dp(8f)
                        marginEnd = dp(8f)
                    }
                })
            }
            val completed = active >= 0 && index < active
            val isActive = index == active
            val circleSize = dp(26f)
            stepperRow.addView(TextView(context).apply {
                text = if (completed) "✓" else "${index + 1}"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (completed) 12f else 12.5f)
                typeface = UiKit.nunitoExtraBold(context)
                layoutParams = LinearLayout.LayoutParams(circleSize, circleSize).apply {
                    marginEnd = dp(8f)
                }
                when {
                    isActive -> {
                        setTextColor(Color.WHITE)
                        background = GradientDrawable(
                            GradientDrawable.Orientation.TL_BR,
                            intArrayOf(UiKit.CORAL_START, UiKit.CORAL_END),
                        ).apply { shape = GradientDrawable.OVAL }
                    }
                    completed -> {
                        setTextColor(UiKit.TEXT_MUTED)
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.TRANSPARENT)
                            setStroke(dp(1.5f).coerceAtLeast(1), 0x80FFFFFF.toInt())
                        }
                    }
                    else -> {
                        setTextColor(UiKit.TEXT_FAINT)
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.TRANSPARENT)
                            setStroke(dp(1.2f).coerceAtLeast(1), 0x33FFFFFF)
                        }
                    }
                }
            })
            stepperRow.addView(TextView(context).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = if (isActive) UiKit.nunitoExtraBold(context) else UiKit.nunitoBold(context)
                setTextColor(
                    when {
                        isActive -> Color.WHITE
                        completed -> UiKit.TEXT_MUTED
                        else -> UiKit.TEXT_FAINT
                    },
                )
            })
        }
    }

    private fun renderFooter() {
        val visible = currentStep == OnboardingStep.WELCOME ||
            currentStep == OnboardingStep.CHOOSE_FEATURES ||
            currentStep == OnboardingStep.CONNECT
        footerRow.visibility = if (visible) View.VISIBLE else View.GONE
        footerLabel.text = if (currentStep == OnboardingStep.WELCOME) {
            context.getString(R.string.onb_skip)
        } else {
            context.getString(R.string.onb_prev_step)
        }
    }

    private fun clearQrRefs() {
        qrImage = null
        qrProgress = null
        qrUrl = null
        qrStatusText = null
        qrStatusDot = null
        qrStatusProgress = null
        qrRenderedUrl = null
    }

    // --- Body ---

    private fun buildBody(): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        val leftScroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = true
            clipToPadding = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 50f)
        }
        val left = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(10f), dp(12f), dp(20f))
            clipChildren = false
            clipToPadding = false
        }
        leftScroll.addView(
            left,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        val spacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40f), 1)
        }
        val rightCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedRect(context, UiKit.BG_CARD, 20f, UiKit.BORDER_SUBTLE, 1f)
            setPadding(dp(26f), dp(24f), dp(26f), dp(24f))
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 44f)
        }
        row.addView(leftScroll)
        row.addView(spacer)
        row.addView(rightCard)

        when (currentStep) {
            OnboardingStep.WELCOME -> {
                buildWelcomeLeft(left)
                buildWelcomeRight(rightCard)
            }
            OnboardingStep.CHOOSE_FEATURES -> buildChoose(left, rightCard)
            OnboardingStep.CONNECT -> buildConnect(left, rightCard)
            OnboardingStep.APPLYING -> {
                buildApplyingLeft(left)
                buildApplyingRight(rightCard)
            }
            OnboardingStep.DONE -> {
                buildDoneLeft(left)
                buildDoneRight(rightCard)
            }
            OnboardingStep.CANCELLED -> {
                buildCancelledLeft(left)
                buildCancelledRight(rightCard)
            }
        }
        return row
    }

    // --- Welcome ---

    private fun buildWelcomeLeft(left: LinearLayout) {
        left.addView(textView(context.getString(R.string.onb_welcome_title), 38f, UiKit.TEXT_PRIMARY, UiKit.nunitoBold(context)).apply {
            setLineSpacing(dp(2f).toFloat(), 0.98f)
            setPadding(0, 0, 0, dp(12f))
        })
        left.addView(textView(welcomeSubtitle(), 15.5f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context)).apply {
            setLineSpacing(dp(4f).toFloat(), 1.05f)
            setPadding(0, 0, 0, dp(22f))
        })
        val row = buttonRow()
        val primary = addButton(row, context.getString(R.string.onb_get_started), primary = true) {
            showStep(OnboardingStep.CHOOSE_FEATURES)
        }
        addButton(row, context.getString(R.string.onb_skip_for_now), primary = false) {
            listener.onDismissToDashboard()
        }
        left.addView(row)
        pendingFocus = primary
    }

    private fun welcomeSubtitle(): String = context.getString(
        when (mode) {
            DeviceMode.FIRE_OS_8 -> R.string.onb_welcome_subtitle_fire_os_8
            DeviceMode.FIRE_OS_7 -> R.string.onb_welcome_subtitle_fire_os_7
            DeviceMode.GOOGLE_TV -> R.string.onb_welcome_subtitle_google_tv
            DeviceMode.ANDROID_TV -> R.string.onb_welcome_subtitle_android_tv
        },
    )

    private fun welcomePoints(): List<String> = when (mode) {
        DeviceMode.FIRE_OS_8 -> listOf(
            R.string.onb_welcome_point_fire8_1,
            R.string.onb_welcome_point_fire8_2,
            R.string.onb_welcome_point_fire8_3,
        )
        DeviceMode.FIRE_OS_7 -> listOf(
            R.string.onb_welcome_point_fire7_1,
            R.string.onb_welcome_point_fire7_2,
            R.string.onb_welcome_point_fire7_3,
        )
        DeviceMode.GOOGLE_TV -> listOf(
            R.string.onb_welcome_point_google_1,
            R.string.onb_welcome_point_google_2,
            R.string.onb_welcome_point_google_3,
        )
        DeviceMode.ANDROID_TV -> listOf(
            R.string.onb_welcome_point_android_1,
            R.string.onb_welcome_point_android_2,
            R.string.onb_welcome_point_android_3,
        )
    }.map { context.getString(it) }

    private fun buildWelcomeRight(card: LinearLayout) {
        card.addView(cardEyebrow(context.getString(R.string.onb_welcome_card_eyebrow)))
        val iconFrame = FrameLayout(context).apply {
            background = UiKit.gradientRect(context, 0x33FB8B2F, 0x33F23C4C, 22f, 0x66FB8B2F, 1f)
            layoutParams = LinearLayout.LayoutParams(dp(84f), dp(84f)).apply { bottomMargin = dp(18f) }
        }
        iconFrame.addView(ImageView(context).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = FrameLayout.LayoutParams(dp(52f), dp(52f), Gravity.CENTER)
        })
        card.addView(iconFrame)
        card.addView(devicePill())
        card.addView(textView(context.getString(R.string.app_name), 22f, Color.WHITE, UiKit.nunitoExtraBold(context)).apply {
            setPadding(0, dp(12f), 0, dp(10f))
        })
        welcomePoints().forEach { point ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6f), 0, dp(6f))
            }
            row.addView(View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(UiKit.CORAL_START)
                }
                layoutParams = LinearLayout.LayoutParams(dp(7f), dp(7f)).apply {
                    topMargin = dp(6f)
                    marginEnd = dp(10f)
                }
            })
            row.addView(textView(point, 13.5f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context)).apply {
                setLineSpacing(dp(3f).toFloat(), 1.03f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            card.addView(row)
        }
    }

    private fun devicePill(): TextView {
        val deviceName = when (mode) {
            DeviceMode.FIRE_OS_8 -> R.string.device_fire_os_8
            DeviceMode.FIRE_OS_7 -> if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) R.string.device_fire_os_6 else R.string.device_fire_os_7
            DeviceMode.GOOGLE_TV -> R.string.device_google_tv
            DeviceMode.ANDROID_TV -> R.string.device_android_tv
        }
        return UiKit.pillView(context, context.getString(deviceName), gradient = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
    }

    // --- Choose features ---

    private fun featureDefinitions(): List<FeatureDef> = buildList {
        add(
            FeatureDef(
                id = "screensaver",
                labelRes = R.string.onb_feature_screensaver,
                subtitleRes = null,
                cardDescRes = R.string.onb_feature_screensaver_card_desc,
            ),
        )
        if (mode == DeviceMode.FIRE_OS_7 || mode == DeviceMode.GOOGLE_TV) {
            add(
                FeatureDef(
                    id = "auto_restore",
                    labelRes = R.string.onb_feature_auto_restore,
                    subtitleRes = R.string.onb_feature_auto_restore_sub,
                    cardDescRes = R.string.onb_feature_auto_restore_card_desc,
                ),
            )
        }
        add(
            FeatureDef(
                id = "remote_shortcuts",
                labelRes = R.string.onb_feature_shortcuts,
                subtitleRes = R.string.onb_feature_shortcuts_sub,
                cardDescRes = R.string.onb_feature_shortcuts_card_desc,
            ),
        )
    }

    private fun isFeatureChecked(id: String): Boolean = when (id) {
        "screensaver" -> choices.setScreensaver
        "auto_restore" -> choices.autoRestore
        "remote_shortcuts" -> choices.remoteShortcuts
        else -> false
    }

    private fun toggleFeature(id: String) {
        choices = when (id) {
            "screensaver" -> choices.copy(setScreensaver = !choices.setScreensaver)
            "auto_restore" -> choices.copy(autoRestore = !choices.autoRestore)
            "remote_shortcuts" -> choices.copy(remoteShortcuts = !choices.remoteShortcuts)
            else -> choices
        }
    }

    private fun updateFeatureCard(def: FeatureDef) {
        featureCardTitle?.text = context.getString(def.labelRes)
        featureCardDesc?.text = context.getString(def.cardDescRes)
    }

    private fun buildChoose(left: LinearLayout, card: LinearLayout) {
        val defs = featureDefinitions()

        card.addView(cardEyebrow(context.getString(R.string.onb_choose_card_eyebrow)))
        val cardTitle = textView("", 20f, Color.WHITE, UiKit.nunitoExtraBold(context)).apply {
            setPadding(0, 0, 0, dp(10f))
        }
        val cardDesc = textView("", 13.5f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context)).apply {
            setLineSpacing(dp(3.5f).toFloat(), 1.06f)
        }
        card.addView(cardTitle)
        card.addView(cardDesc)
        featureCardTitle = cardTitle
        featureCardDesc = cardDesc
        defs.firstOrNull()?.let { updateFeatureCard(it) }

        left.addView(textView(context.getString(R.string.onb_choose_title), 32f, UiKit.TEXT_PRIMARY, UiKit.nunitoBold(context)).apply {
            setPadding(0, 0, 0, dp(6f))
        })
        left.addView(textView(context.getString(R.string.onb_choose_subtitle), 14.5f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context)).apply {
            setLineSpacing(dp(2.5f).toFloat(), 1.03f)
            setPadding(0, 0, 0, dp(10f))
        })

        val listBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        var firstRow: View? = null
        defs.forEach { def ->
            val checkbox = TextView(context).apply {
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = UiKit.nunitoExtraBold(context)
                layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f)).apply { marginEnd = dp(12f) }
            }
            fun renderCheck() {
                if (isFeatureChecked(def.id)) {
                    checkbox.text = "✓"
                    checkbox.setTextColor(Color.WHITE)
                    checkbox.background = UiKit.gradientRect(context, UiKit.CORAL_START, UiKit.CORAL_END, 6f)
                } else {
                    checkbox.text = ""
                    checkbox.background = UiKit.roundedRect(context, Color.TRANSPARENT, 6f, 0x66FFFFFF, 1.5f)
                }
            }
            renderCheck()

            val texts = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(textView(context.getString(def.labelRes), 15f, UiKit.TEXT_PRIMARY, UiKit.nunitoExtraBold(context)))
                val subRes = def.subtitleRes
                if (subRes != null) {
                    addView(textView(context.getString(subRes), 12f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context)).apply {
                        setLineSpacing(dp(2.5f).toFloat(), 1.03f)
                        setPadding(0, dp(2f), 0, 0)
                    })
                }
            }

            val restingBg = UiKit.roundedRect(context, UiKit.BG_ROW, 12f, UiKit.BORDER_SUBTLE, 1f)
            val focusedBg = UiKit.roundedRect(context, 0xFF263044.toInt(), 12f, Color.WHITE, 2f)
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(6f) }
                addView(checkbox)
                addView(texts)
                setOnClickListener {
                    toggleFeature(def.id)
                    renderCheck()
                    updateFeatureCard(def)
                }
            }
            UiKit.applyTvFocus(row, restingBg, focusedBg, scale = 1.02f) { focused ->
                if (focused) updateFeatureCard(def)
            }
            if (firstRow == null) firstRow = row
            listBox.addView(row)
        }
        left.addView(listBox)

        val btnRow = buttonRow()
        val continueBtn = addButton(btnRow, context.getString(R.string.onb_continue), primary = true) {
            showStep(OnboardingStep.CONNECT)
        }
        left.addView(
            btnRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10f) },
        )
        pendingFocus = firstRow ?: continueBtn
    }

    // --- Connect ---

    private fun buildConnect(left: LinearLayout, card: LinearLayout) {
        when {
            mode.usesDirectSelfAdb() -> buildDirectConnect(left, card, androidTv = mode == DeviceMode.ANDROID_TV)
            mode == DeviceMode.GOOGLE_TV -> buildGoogleConnect(left, card)
            else -> buildAndroidTvConnect(left, card)
        }
    }

    private fun buildDirectConnect(left: LinearLayout, card: LinearLayout, androidTv: Boolean) {
        left.addView(textView(context.getString(R.string.onb_fire_connect_title), 32f, UiKit.TEXT_PRIMARY, UiKit.nunitoBold(context)).apply {
            setPadding(0, 0, 0, dp(10f))
        })
        val body = HtmlCompat.fromHtml(
            context.getString(R.string.onb_fire_connect_body),
            HtmlCompat.FROM_HTML_MODE_LEGACY,
        )
        left.addView(textView(body, 15f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context)).apply {
            setLineSpacing(dp(4f).toFloat(), 1.06f)
            setPadding(0, 0, 0, dp(14f))
        })
        left.addView(textView(context.getString(R.string.onb_fire_connect_note), 13f, 0xFFD1FAE5.toInt(), UiKit.nunitoBold(context)).apply {
            background = UiKit.roundedRect(context, 0x1A34D399, 10f, 0x5534D399, 1f)
            setPadding(dp(13f), dp(11f), dp(13f), dp(11f))
            setLineSpacing(dp(3f).toFloat(), 1.04f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(20f) }
        })

        val btnRow = buttonRow()
        val primary = addButton(btnRow, context.getString(R.string.onb_continue), primary = true) {
            listener.onFireTvConnect()
        }
        addButton(btnRow, context.getString(R.string.onb_phone_or_computer), primary = false) {
            listener.onOpenManualAdb()
        }
        left.addView(btnRow)
        if (androidTv) {
            val row2 = buttonRow()
            addButton(row2, context.getString(R.string.onb_open_screensaver_settings), primary = false) {
                listener.onAndroidTvOpenSettings()
            }
            left.addView(
                row2,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(10f) },
            )
        }
        pendingFocus = primary

        card.addView(cardEyebrow(context.getString(R.string.onb_fire_card_eyebrow)))
        val dialog = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedRect(context, UiKit.BG_ROW, 14f, 0x33FFFFFF, 1f)
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        dialog.addView(textBar(widthDp = 150f, heightDp = 9f, color = 0xCCFFFFFF.toInt(), bottomDp = 14f))
        dialog.addView(textBar(widthDp = 190f, heightDp = 6f, color = 0x66FFFFFF))
        dialog.addView(textBar(widthDp = 160f, heightDp = 6f, color = 0x66FFFFFF))
        dialog.addView(textBar(widthDp = 110f, heightDp = 6f, color = 0x66FFFFFF, bottomDp = 14f))

        val checkRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(16f))
        }
        checkRow.addView(TextView(context).apply {
            text = "✓"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = UiKit.nunitoExtraBold(context)
            gravity = Gravity.CENTER
            background = UiKit.gradientRect(context, UiKit.CORAL_START, UiKit.CORAL_END, 4f)
            layoutParams = LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { marginEnd = dp(10f) }
        })
        checkRow.addView(View(context).apply {
            background = UiKit.roundedRect(context, 0x66FFFFFF, 3f)
            layoutParams = LinearLayout.LayoutParams(dp(126f), dp(6f))
        })
        dialog.addView(checkRow)

        val dialogButtons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            clipChildren = false
            clipToPadding = false
        }
        dialogButtons.addView(View(context).apply {
            background = UiKit.roundedRect(context, Color.TRANSPARENT, 9f, 0x33FFFFFF, 1f)
            layoutParams = LinearLayout.LayoutParams(dp(58f), dp(28f)).apply { marginEnd = dp(9f) }
        })
        dialogButtons.addView(TextView(context).apply {
            text = "✓"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = UiKit.nunitoExtraBold(context)
            gravity = Gravity.CENTER
            background = UiKit.gradientRect(context, UiKit.CORAL_START, UiKit.CORAL_END, 9f)
            layoutParams = LinearLayout.LayoutParams(dp(74f), dp(28f))
        })
        dialog.addView(dialogButtons)
        card.addView(dialog)

        card.addView(textView(context.getString(R.string.onb_fire_illustration_caption), 12f, UiKit.TEXT_FAINT, UiKit.nunitoBold(context), gravity = Gravity.CENTER_HORIZONTAL).apply {
            setLineSpacing(dp(2.5f).toFloat(), 1.03f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12f) }
        })
    }

    private fun buildGoogleConnect(left: LinearLayout, card: LinearLayout) {
        card.addView(cardEyebrow(context.getString(R.string.onb_google_card_eyebrow)))
        val qrSize = dp(228f)
        val qrFrame = FrameLayout(context).apply {
            background = UiKit.roundedRect(context, Color.WHITE, 20f)
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            layoutParams = LinearLayout.LayoutParams(qrSize, qrSize).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(12f)
            }
        }
        val image = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        val progress = ProgressBar(context).apply {
            indeterminateTintList = ColorStateList.valueOf(UiKit.CORAL_START)
            layoutParams = FrameLayout.LayoutParams(dp(36f), dp(36f), Gravity.CENTER)
        }
        qrFrame.addView(image)
        qrFrame.addView(progress)
        card.addView(qrFrame)
        qrImage = image
        qrProgress = progress

        val urlView = TextView(context).apply {
            text = context.getString(R.string.onb_google_qr_hint)
            setTextColor(UiKit.TEXT_FAINT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER_HORIZONTAL
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        card.addView(urlView)
        qrUrl = urlView

        left.addView(textView(context.getString(R.string.onb_google_connect_title), 32f, UiKit.TEXT_PRIMARY, UiKit.nunitoBold(context)).apply {
            setPadding(0, 0, 0, dp(10f))
        })
        left.addView(textView(context.getString(R.string.onb_google_connect_steps), 14.5f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context)).apply {
            setLineSpacing(dp(4f).toFloat(), 1.06f)
            setPadding(0, 0, 0, dp(14f))
        })

        val statusDot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(UiKit.AMBER)
            }
            layoutParams = LinearLayout.LayoutParams(dp(8f), dp(8f)).apply { marginEnd = dp(8f) }
        }
        val statusProgress = ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply {
            indeterminateTintList = ColorStateList.valueOf(UiKit.CORAL_START)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(15f), dp(15f)).apply { marginEnd = dp(8f) }
        }
        val statusText = TextView(context).apply {
            setTextColor(UiKit.AMBER)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = UiKit.nunitoExtraBold(context)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val statusChip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.roundedRect(context, UiKit.BG_ROW, 99f, UiKit.BORDER_SUBTLE, 1f)
            setPadding(dp(12f), dp(8f), dp(14f), dp(8f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(18f) }
            addView(statusDot)
            addView(statusProgress)
            addView(statusText)
        }
        qrStatusDot = statusDot
        qrStatusProgress = statusProgress
        qrStatusText = statusText
        left.addView(statusChip)

        val row1 = buttonRow()
        val primary = addButton(row1, context.getString(R.string.onb_open_wireless_debugging), primary = true) {
            listener.onGoogleTvOpenWirelessDebugging()
        }
        addButton(row1, context.getString(R.string.onb_retry_qr), primary = false) {
            listener.onGoogleTvRetryQr()
        }
        left.addView(row1)

        val row2 = buttonRow()
        addButton(row2, context.getString(R.string.onb_phone_or_computer), primary = false) {
            listener.onOpenManualAdb()
        }
        left.addView(
            row2,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10f) },
        )
        pendingFocus = primary
        setQrState(qrState)
    }

    private fun buildAndroidTvConnect(left: LinearLayout, card: LinearLayout) {
        left.addView(textView(context.getString(R.string.onb_android_connect_title), 32f, UiKit.TEXT_PRIMARY, UiKit.nunitoBold(context)).apply {
            setPadding(0, 0, 0, dp(10f))
        })
        left.addView(textView(context.getString(R.string.onb_android_connect_body), 14.5f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context)).apply {
            setLineSpacing(dp(4f).toFloat(), 1.06f)
            setPadding(0, 0, 0, dp(20f))
        })
        val btnRow = buttonRow()
        val primary = addButton(btnRow, context.getString(R.string.onb_open_screensaver_settings), primary = true) {
            listener.onAndroidTvOpenSettings()
        }
        addButton(btnRow, context.getString(R.string.onb_already_selected), primary = false) {
            listener.onAndroidTvAlreadySelected()
        }
        left.addView(btnRow)
        pendingFocus = primary

        card.addView(cardEyebrow(context.getString(R.string.onb_android_card_eyebrow)))
        val routeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        routeRow.addView(routePill(context.getString(R.string.onb_android_route_settings), gradient = false))
        routeRow.addView(routeArrow())
        routeRow.addView(routePill(context.getString(R.string.onb_android_route_screensaver), gradient = false))
        routeRow.addView(routeArrow())
        routeRow.addView(routePill(context.getString(R.string.onb_android_route_sofadrop), gradient = true))
        card.addView(routeRow)

        card.addView(textView(context.getString(R.string.onb_android_caption), 12f, UiKit.TEXT_FAINT, UiKit.nunitoBold(context), gravity = Gravity.CENTER_HORIZONTAL).apply {
            setLineSpacing(dp(2.5f).toFloat(), 1.03f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(14f) }
        })
    }

    private fun routePill(label: String, gradient: Boolean): TextView =
        UiKit.pillView(context, label, gradient = gradient).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(11f), dp(6f), dp(11f), dp(6f))
        }

    private fun routeArrow(): TextView = TextView(context).apply {
        text = "→"
        setTextColor(UiKit.TEXT_FAINT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = UiKit.nunitoExtraBold(context)
        setPadding(dp(6f), 0, dp(6f), 0)
    }

    // --- Applying ---

    private fun buildApplyingLeft(left: LinearLayout) {
        left.addView(textView(context.getString(R.string.onb_applying_title), 32f, UiKit.TEXT_PRIMARY, UiKit.nunitoBold(context)).apply {
            setPadding(0, 0, 0, dp(8f))
        })
        left.addView(textView(context.getString(R.string.onb_applying_subtitle), 14.5f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context)).apply {
            setLineSpacing(dp(3f).toFloat(), 1.05f)
            setPadding(0, 0, 0, dp(18f))
        })
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        stepItems.forEach { list.addView(buildStepItemRow(it)) }
        left.addView(list)
    }

    private fun buildApplyingRight(card: LinearLayout) {
        card.addView(cardEyebrow(context.getString(R.string.onb_finish_card_eyebrow)))
        card.addView(ProgressBar(context).apply {
            indeterminateTintList = ColorStateList.valueOf(UiKit.CORAL_START)
            layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(16f)
            }
        })
        card.addView(textView(context.getString(R.string.onb_applying_card_title), 20f, Color.WHITE, UiKit.nunitoExtraBold(context), gravity = Gravity.CENTER_HORIZONTAL).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8f) }
        })
        card.addView(textView(context.getString(R.string.onb_applying_card_desc), 13.5f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context), gravity = Gravity.CENTER_HORIZONTAL).apply {
            setLineSpacing(dp(3f).toFloat(), 1.05f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        })
    }

    // --- Done ---

    private fun buildDoneLeft(left: LinearLayout) {
        val hasIssues = stepItems.any { it.status == ItemStatus.WARNING || it.status == ItemStatus.FAILED }
        left.addView(textView(context.getString(R.string.onb_done_title), 32f, UiKit.TEXT_PRIMARY, UiKit.nunitoBold(context)).apply {
            setPadding(0, 0, 0, dp(8f))
        })
        left.addView(textView(context.getString(if (hasIssues) R.string.onb_done_subtitle_warn else R.string.onb_done_subtitle), 14.5f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context)).apply {
            setLineSpacing(dp(3f).toFloat(), 1.05f)
            setPadding(0, 0, 0, dp(16f))
        })
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        stepItems.forEach { list.addView(buildStepItemRow(it)) }
        left.addView(list)
        if (hasIssues) {
            left.addView(textView(context.getString(R.string.onb_done_recovery_note), 12.5f, UiKit.AMBER, UiKit.nunitoBold(context)).apply {
                background = UiKit.roundedRect(context, 0x24FDBA74, 12f, 0x66FDBA74, 1f)
                setPadding(dp(13f), dp(11f), dp(13f), dp(11f))
                setLineSpacing(dp(3f).toFloat(), 1.04f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(4f) }
            })
        }
        val btnRow = buttonRow()
        val primary = addButton(btnRow, context.getString(R.string.onb_open_dashboard), primary = true) {
            listener.onDismissToDashboard()
        }
        addButton(btnRow, context.getString(R.string.onb_test_screensaver), primary = false) {
            listener.onTestScreensaver()
        }
        left.addView(
            btnRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(16f) },
        )
        pendingFocus = primary
    }

    private fun buildDoneRight(card: LinearLayout) {
        val hasIssues = stepItems.any { it.status == ItemStatus.WARNING || it.status == ItemStatus.FAILED }
        card.addView(cardEyebrow(context.getString(R.string.onb_finish_card_eyebrow)))
        val tone = if (hasIssues) UiKit.AMBER else UiKit.EMERALD
        card.addView(bigBadge(
            glyph = if (hasIssues) "!" else "✓",
            tone = tone,
            fill = if (hasIssues) 0x33FDBA74 else 0x3334D399,
            stroke = if (hasIssues) 0x88FDBA74.toInt() else 0x8834D399.toInt(),
        ))
        card.addView(textView(context.getString(if (hasIssues) R.string.onb_done_card_title_warn else R.string.onb_done_card_title), 20f, Color.WHITE, UiKit.nunitoExtraBold(context), gravity = Gravity.CENTER_HORIZONTAL).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8f) }
        })
        card.addView(textView(context.getString(if (hasIssues) R.string.onb_done_card_desc_warn else R.string.onb_done_card_desc), 13.5f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context), gravity = Gravity.CENTER_HORIZONTAL).apply {
            setLineSpacing(dp(3f).toFloat(), 1.05f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        })
    }

    // --- Cancelled ---

    private fun buildCancelledLeft(left: LinearLayout) {
        left.addView(textView(context.getString(R.string.onb_cancelled_title), 32f, UiKit.TEXT_PRIMARY, UiKit.nunitoBold(context)).apply {
            setPadding(0, 0, 0, dp(10f))
        })
        left.addView(textView(cancelMessage ?: context.getString(R.string.onb_cancelled_body), 14.5f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context)).apply {
            setLineSpacing(dp(4f).toFloat(), 1.06f)
            setPadding(0, 0, 0, dp(20f))
        })
        val row1 = buttonRow()
        val primary = addButton(row1, context.getString(R.string.onb_try_again), primary = true) {
            listener.onTryAgain()
            showStep(OnboardingState.nextStep(OnboardingStep.CANCELLED, mode))
        }
        addButton(row1, context.getString(R.string.onb_phone_or_computer), primary = false) {
            listener.onOpenManualAdb()
        }
        left.addView(row1)
        val row2 = buttonRow()
        addButton(row2, context.getString(R.string.onb_not_now), primary = false) {
            listener.onDismissToDashboard()
        }
        left.addView(
            row2,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10f) },
        )
        pendingFocus = primary
    }

    private fun buildCancelledRight(card: LinearLayout) {
        card.addView(cardEyebrow(context.getString(R.string.onb_cancelled_card_eyebrow)))
        card.addView(bigBadge(
            glyph = "↺",
            tone = UiKit.AMBER,
            fill = 0x1AFDBA74,
            stroke = 0x55FDBA74,
        ))
        card.addView(textView(context.getString(R.string.onb_cancelled_card_title), 20f, Color.WHITE, UiKit.nunitoExtraBold(context), gravity = Gravity.CENTER_HORIZONTAL).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8f) }
        })
        card.addView(textView(context.getString(R.string.onb_cancelled_card_desc), 13.5f, UiKit.TEXT_MUTED, UiKit.nunitoBold(context), gravity = Gravity.CENTER_HORIZONTAL).apply {
            setLineSpacing(dp(3f).toFloat(), 1.05f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        })
    }

    // --- Shared pieces ---

    private fun bigBadge(glyph: String, tone: Int, fill: Int, stroke: Int): FrameLayout =
        FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(fill)
                setStroke(dp(2f).coerceAtLeast(1), stroke)
            }
            layoutParams = LinearLayout.LayoutParams(dp(96f), dp(96f)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(16f)
            }
            addView(TextView(context).apply {
                text = glyph
                setTextColor(tone)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 42f)
                typeface = UiKit.nunitoExtraBold(context)
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER,
                )
            })
        }

    private fun buildStepItemRow(item: StepItem): View {
        val iconSize = dp(22f)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.roundedRect(context, UiKit.BG_ROW, 12f, UiKit.BORDER_SUBTLE, 1f)
            setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8f) }
        }
        val iconFrame = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply { marginEnd = dp(12f) }
        }
        when (item.status) {
            ItemStatus.WORKING -> iconFrame.addView(
                ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply {
                    indeterminateTintList = ColorStateList.valueOf(UiKit.CORAL_START)
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        Gravity.CENTER,
                    )
                },
            )
            ItemStatus.ALLOWED -> iconFrame.addView(statusGlyph("✓", UiKit.EMERALD))
            ItemStatus.WARNING -> iconFrame.addView(statusGlyph("!", UiKit.AMBER))
            ItemStatus.FAILED -> iconFrame.addView(statusGlyph("✕", UiKit.RED_SOFT))
            ItemStatus.PENDING -> iconFrame.addView(View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(1.5f).coerceAtLeast(1), 0x44FFFFFF)
                }
                layoutParams = FrameLayout.LayoutParams(dp(14f), dp(14f), Gravity.CENTER)
            })
        }
        row.addView(iconFrame)
        row.addView(textView(item.label, 14.5f, if (item.status == ItemStatus.FAILED) UiKit.RED_SOFT else UiKit.TEXT_PRIMARY, UiKit.nunitoBold(context)).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        when (item.status) {
            ItemStatus.WARNING -> row.addView(
                UiKit.makeBadge(context, context.getString(R.string.onb_item_warning_badge), UiKit.BadgeTone.AMBER),
            )
            ItemStatus.FAILED -> row.addView(
                UiKit.makeBadge(context, context.getString(R.string.onb_item_failed_badge), UiKit.BadgeTone.CORAL),
            )
            else -> Unit
        }
        return row
    }

    private fun statusGlyph(glyph: String, color: Int): TextView = TextView(context).apply {
        text = glyph
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = UiKit.nunitoExtraBold(context)
        gravity = Gravity.CENTER
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
            Gravity.CENTER,
        )
    }

    private fun textBar(widthDp: Float, heightDp: Float, color: Int, bottomDp: Float = 9f): View =
        View(context).apply {
            background = UiKit.roundedRect(context, color, heightDp / 2f)
            layoutParams = LinearLayout.LayoutParams(dp(widthDp), dp(heightDp)).apply {
                bottomMargin = dp(bottomDp)
            }
        }

    private fun cardEyebrow(label: String): TextView = TextView(context).apply {
        text = label.uppercase()
        setTextColor(UiKit.CORAL_START)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        typeface = UiKit.nunitoExtraBold(context)
        letterSpacing = 0.12f
        setPadding(0, 0, 0, dp(8f))
    }

    private fun textView(
        text: CharSequence,
        sizeSp: Float,
        color: Int,
        tf: Typeface,
        gravity: Int = Gravity.START,
    ): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = tf
        this.gravity = gravity
    }

    private fun buttonRow(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
    }

    private fun addButton(row: LinearLayout, label: String, primary: Boolean, onClick: () -> Unit): TextView {
        val button = makeButton(label, primary, onClick)
        button.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { if (row.childCount > 0) marginStart = dp(12f) }
        row.addView(button)
        return button
    }

    private fun makeButton(label: String, primary: Boolean, onClick: () -> Unit): TextView {
        val restingBg = if (primary) {
            UiKit.gradientRect(context, UiKit.CORAL_START, UiKit.CORAL_END, 12f)
        } else {
            UiKit.roundedRect(context, UiKit.BG_ROW, 12f, 0x33FFFFFF, 1f)
        }
        val focusedBg = if (primary) {
            UiKit.gradientRect(context, UiKit.CORAL_START, UiKit.CORAL_END, 12f, Color.WHITE, 2.5f)
        } else {
            UiKit.roundedRect(context, 0xFF263044.toInt(), 12f, Color.WHITE, 2f)
        }
        return TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = UiKit.nunitoExtraBold(context)
            gravity = Gravity.CENTER
            minHeight = dp(46f)
            minWidth = dp(120f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(22f), dp(12f), dp(22f), dp(12f))
            UiKit.applyTvFocus(this, restingBg, focusedBg, scale = if (primary) 1.03f else 1.02f)
            setOnClickListener { onClick() }
        }
    }

    private fun focusLater() {
        val target = pendingFocus
        pendingFocus = null
        if (target != null) {
            post {
                if (target.isAttachedToWindow) target.requestFocus()
            }
        }
    }

    private fun qrStatus(state: QrPairingService.State): Pair<String, Int> {
        val connectPort = state.connectPort
        val pairingPort = state.pairingPort
        return when {
            state.done -> context.getString(R.string.qr_status_done) to UiKit.EMERALD
            state.busy -> context.getString(R.string.qr_status_busy) to UiKit.CORAL_START
            !state.error.isNullOrBlank() -> state.error to UiKit.RED_SOFT
            state.paired -> context.getString(R.string.qr_status_paired_connect) to UiKit.EMERALD
            state.hasSavedKey && connectPort != null ->
                context.getString(R.string.qr_status_key_ready, connectPort) to UiKit.EMERALD
            pairingPort != null && connectPort != null ->
                (context.getString(R.string.qr_status_detected_connect, connectPort) +
                    "  ·  " + context.getString(R.string.qr_status_detected_pairing, pairingPort)) to UiKit.EMERALD
            connectPort != null -> context.getString(R.string.qr_status_detected_connect, connectPort) to UiKit.EMERALD
            pairingPort != null -> context.getString(R.string.qr_status_detected_pairing, pairingPort) to UiKit.EMERALD
            state.running -> context.getString(R.string.qr_status_ready) to UiKit.CORAL_START
            else -> context.getString(R.string.qr_status_starting) to UiKit.AMBER
        }
    }
}
