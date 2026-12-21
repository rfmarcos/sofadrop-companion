package com.rfmarcos.sofadrop.companion

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.rfmarcos.sofadrop.companion.wireless.QrPairingService

object TvDialogs {

    data class PickerItem(
        val title: String,
        val subtitle: String? = null,
        val badge: String? = null,
        val badgeTone: UiKit.BadgeTone = UiKit.BadgeTone.MUTED,
        val value: String? = null,
        val checked: Boolean = false,
        val destructive: Boolean = false,
    )

    class QrDialogHandle(
        val dialog: Dialog,
        val applyState: (QrPairingService.State) -> Unit,
    )

    class PickerHandle(
        val dialog: Dialog,
        val refresh: (description: String?, items: List<PickerItem>, focusIndex: Int?) -> Unit,
    )

    fun qrSetup(
        context: Context,
        onOpenDeveloperOptions: () -> Unit,
        onCancel: () -> Unit,
    ): QrDialogHandle {
        val (dialog, card) = createModalDialog(context, cardWidthDp = 720f, horizontal = true)
        card.gravity = Gravity.CENTER_VERTICAL
        val dp = { v: Float -> UiKit.dp(context, v) }
        card.setPadding(dp(28f), dp(26f), dp(26f), dp(26f))

        val left = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(26f)
            }
        }
        left.addView(eyebrowView(context, context.getString(R.string.modal_eyebrow_qr)))
        left.addView(titleView(context, context.getString(R.string.qr_dialog_title), bottomDp = 10f))
        left.addView(TextView(context).apply {
            text = context.getString(R.string.qr_dialog_steps)
            setTextColor(UiKit.TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = UiKit.nunitoBold(context)
            setLineSpacing(dp(3f).toFloat(), 1.05f)
        })

        val statusCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedRect(context, UiKit.BG_ROOT, 12f, UiKit.BORDER_SUBTLE, 1f)
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(14f) }
        }
        val statusTopRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val statusDotDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(UiKit.CORAL_START)
        }
        val statusDot = View(context).apply {
            background = statusDotDrawable
            layoutParams = LinearLayout.LayoutParams(dp(8f), dp(8f)).apply { marginEnd = dp(8f) }
        }
        val statusProgress = ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply {
            indeterminateTintList = ColorStateList.valueOf(UiKit.CORAL_START)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(16f), dp(16f)).apply { marginEnd = dp(8f) }
        }
        val liveStatus = TextView(context).apply {
            setTextColor(UiKit.CORAL_START)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = UiKit.nunitoExtraBold(context)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        statusTopRow.addView(statusDot)
        statusTopRow.addView(statusProgress)
        statusTopRow.addView(liveStatus)
        statusCard.addView(statusTopRow)

        val portRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8f) }
        }
        val connectChip = portChip(context, marginEndDp = 8f)
        val pairingChip = portChip(context, marginEndDp = 0f)
        portRow.addView(connectChip)
        portRow.addView(pairingChip)
        statusCard.addView(portRow)
        left.addView(statusCard)

        val urlText = TextView(context).apply {
            setTextColor(UiKit.TEXT_FAINT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.MONOSPACE
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.MIDDLE
            setPadding(dp(2f), dp(8f), 0, 0)
        }
        left.addView(urlText)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(16f) }
        }
        val devBtn = UiKit.makePillButton(
            context,
            context.getString(R.string.qr_open_dev_btn),
            primary = true,
        ) { onOpenDeveloperOptions() }.apply { id = View.generateViewId() }
        val cancelBtn = UiKit.makePillButton(
            context,
            context.getString(R.string.cancel_btn),
            primary = false,
        ) {
            onCancel()
            dialog.dismiss()
        }.apply {
            id = View.generateViewId()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(10f) }
        }
        devBtn.nextFocusRightId = cancelBtn.id
        cancelBtn.nextFocusLeftId = devBtn.id
        btnRow.addView(devBtn)
        btnRow.addView(cancelBtn)
        left.addView(btnRow)

        val qrSize = dp(212f)
        val qrFrame = FrameLayout(context).apply {
            background = UiKit.roundedRect(context, Color.WHITE, 16f)
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            layoutParams = LinearLayout.LayoutParams(qrSize, qrSize)
        }
        val qrImage = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        val qrProgress = ProgressBar(context).apply {
            indeterminateTintList = ColorStateList.valueOf(UiKit.CORAL_START)
            layoutParams = FrameLayout.LayoutParams(dp(36f), dp(36f), Gravity.CENTER)
        }
        qrFrame.addView(qrImage)
        qrFrame.addView(qrProgress)

        card.addView(left)
        card.addView(qrFrame)

        dialog.setOnCancelListener { onCancel() }
        dialog.setOnShowListener {
            expandWindow(dialog)
            devBtn.requestFocus()
        }

        var renderedUrl: String? = null
        val apply: (QrPairingService.State) -> Unit = { st ->
            if (st.url != null && st.url != renderedUrl) {
                renderedUrl = st.url
                qrImage.setImageDrawable(Qr.drawable(context.resources, st.url))
                qrProgress.visibility = View.GONE
                urlText.text = st.url
            } else if (st.url == null && renderedUrl == null) {
                qrProgress.visibility = View.VISIBLE
            }

            updatePortChip(
                context,
                connectChip,
                label = context.getString(R.string.qr_port_connect_label),
                port = st.connectPort,
            )
            updatePortChip(
                context,
                pairingChip,
                label = context.getString(R.string.qr_port_pairing_label),
                port = st.pairingPort,
            )

            val (statusMsg, statusColor) = when {
                st.done -> context.getString(R.string.qr_status_done) to UiKit.EMERALD
                st.busy -> context.getString(R.string.qr_status_busy) to UiKit.CORAL_START
                !st.error.isNullOrBlank() -> st.error to UiKit.RED_SOFT
                st.paired -> context.getString(R.string.qr_status_paired_connect) to UiKit.EMERALD
                st.hasSavedKey && st.connectPort != null ->
                    context.getString(R.string.qr_status_key_ready, st.connectPort) to UiKit.EMERALD
                st.pairingPort != null && st.connectPort != null ->
                    (context.getString(R.string.qr_status_detected_connect, st.connectPort) +
                        "  ·  " + context.getString(R.string.qr_status_detected_pairing, st.pairingPort)) to UiKit.EMERALD
                st.connectPort != null ->
                    context.getString(R.string.qr_status_detected_connect, st.connectPort) to UiKit.EMERALD
                st.pairingPort != null ->
                    context.getString(R.string.qr_status_detected_pairing, st.pairingPort) to UiKit.EMERALD
                st.running -> context.getString(R.string.qr_status_ready) to UiKit.CORAL_START
                else -> context.getString(R.string.qr_status_starting) to UiKit.AMBER
            }
            statusProgress.visibility = if (st.busy) View.VISIBLE else View.GONE
            statusDot.visibility = if (st.busy) View.GONE else View.VISIBLE
            statusDotDrawable.setColor(statusColor)
            liveStatus.text = statusMsg
            liveStatus.setTextColor(statusColor)
        }

        return QrDialogHandle(dialog, apply)
    }

    fun picker(
        context: Context,
        eyebrow: String,
        title: String,
        description: String? = null,
        items: List<PickerItem>,
        initialFocusIndex: Int = items.indexOfFirst { it.checked }.coerceAtLeast(0),
        onPick: (Int) -> Unit,
    ): Dialog = dynamicPicker(
        context = context,
        eyebrow = eyebrow,
        title = title,
        description = description,
        items = items,
        initialFocusIndex = initialFocusIndex,
    ) { idx, handle ->
        handle.dialog.dismiss()
        onPick(idx)
    }.dialog

    fun dynamicPicker(
        context: Context,
        eyebrow: String,
        title: String,
        description: String? = null,
        items: List<PickerItem>,
        initialFocusIndex: Int = items.indexOfFirst { it.checked }.coerceAtLeast(0),
        onPick: (Int, PickerHandle) -> Unit,
    ): PickerHandle {
        val (dialog, card) = createModalDialog(context, cardWidthDp = 560f, horizontal = false)
        val dp = { v: Float -> UiKit.dp(context, v) }
        card.setPadding(dp(26f), dp(22f), dp(26f), dp(18f))

        card.addView(eyebrowView(context, eyebrow))
        val titleTv = titleView(context, title, bottomDp = if (description.isNullOrBlank()) 12f else 6f)
        card.addView(titleTv)
        val descView = TextView(context).apply {
            text = description.orEmpty()
            visibility = if (description.isNullOrBlank()) View.GONE else View.VISIBLE
            setTextColor(UiKit.TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = UiKit.nunitoBold(context)
            setLineSpacing(dp(2f).toFloat(), 1f)
            setPadding(0, 0, 0, dp(12f))
        }
        card.addView(descView)

        val maxScrollH = (context.resources.displayMetrics.heightPixels * 0.48f).toInt().coerceAtLeast(dp(200f))
        card.clipChildren = true
        card.clipToPadding = true
        val scroll = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val capped = MeasureSpec.makeMeasureSpec(maxScrollH, MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, capped)
            }
        }.apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = true
            clipChildren = true
            outlineProvider = android.view.ViewOutlineProvider.BOUNDS
            clipToOutline = true
        }
        val listBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(10f), dp(6f), dp(10f), dp(10f))
        }
        scroll.addView(listBox, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
        ))
        card.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        val hintBar = UiKit.keyHintBar(
            context,
            listOf(
                "▲▼" to context.getString(R.string.key_hint_choose),
                "OK" to context.getString(R.string.key_hint_accept),
                "↩" to context.getString(R.string.key_hint_close),
            ),
        ).apply {
            setPadding(dp(2f), dp(10f), dp(2f), 0)
        }
        card.addView(hintBar)

        val rowViews = mutableListOf<View>()
        lateinit var handle: PickerHandle

        fun applyLayoutAndFocus(focusIndex: Int) {
            scroll.post {
                val measured = listBox.height
                val targetH = if (measured > maxScrollH) maxScrollH else LinearLayout.LayoutParams.WRAP_CONTENT
                if (scroll.layoutParams.height != targetH) {
                    scroll.layoutParams = scroll.layoutParams.apply { height = targetH }
                    scroll.requestLayout()
                }
                val targetIdx = focusIndex.coerceIn(0, (rowViews.size - 1).coerceAtLeast(0))
                rowViews.getOrNull(targetIdx)?.let { target ->
                    target.requestFocus()
                    val desiredY = (target.top - dp(40f)).coerceAtLeast(0)
                    if (desiredY > 0) scroll.scrollTo(0, desiredY)
                }
            }
        }

        fun rebuild(currentItems: List<PickerItem>) {
            populatePickerRows(context, listBox, currentItems, rowViews) { idx ->
                onPick(idx, handle)
            }
        }

        handle = PickerHandle(dialog) { newDescription, newItems, focusIndex ->
            titleTv.setPadding(0, 0, 0, dp(if (newDescription.isNullOrBlank()) 12f else 6f))
            descView.text = newDescription.orEmpty()
            descView.visibility = if (newDescription.isNullOrBlank()) View.GONE else View.VISIBLE
            listBox.removeAllViews()
            rowViews.clear()
            rebuild(newItems)
            val fallbackIdx = newItems.indexOfFirst { it.checked }.coerceAtLeast(0)
            val targetIdx = (focusIndex ?: fallbackIdx).coerceIn(0, (rowViews.size - 1).coerceAtLeast(0))
            rowViews.getOrNull(targetIdx)?.requestFocus()
            applyLayoutAndFocus(targetIdx)
        }

        rebuild(items)
        dialog.setOnShowListener {
            expandWindow(dialog)
            applyLayoutAndFocus(initialFocusIndex)
        }
        dialog.show()
        return handle
    }

    private fun populatePickerRows(
        context: Context,
        listBox: LinearLayout,
        items: List<PickerItem>,
        rowViews: MutableList<View>,
        onSelect: (Int) -> Unit,
    ) {
        val dp = { v: Float -> UiKit.dp(context, v) }
        items.forEachIndexed { idx, item ->
            val restingFill = if (item.checked) 0x24FB8B2F else UiKit.BG_ROW
            val restingStroke = if (item.checked) 0x77FB8B2F else UiKit.BORDER_SUBTLE
            val restingBg = UiKit.roundedRect(context, restingFill, 11f, restingStroke, 1f)
            val focusedBg = UiKit.roundedRect(context, UiKit.BG_CARD_FOCUS, 11f)

            val restingTitleColor = if (item.destructive) UiKit.RED_SOFT else UiKit.TEXT_PRIMARY
            val titleTv = TextView(context).apply {
                text = item.title
                setTextColor(restingTitleColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = UiKit.nunitoExtraBold(context)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            var subtitleTv: TextView? = null
            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(10f)
                }
                addView(titleTv)
                if (!item.subtitle.isNullOrBlank()) {
                    subtitleTv = TextView(context).apply {
                        text = item.subtitle
                        setTextColor(UiKit.TEXT_MUTED)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                        typeface = UiKit.nunitoBold(context)
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, dp(2f), 0, 0)
                    }
                    addView(subtitleTv)
                }
            }

            var badgeTv: TextView? = null
            var valueTv: TextView? = null
            var checkTv: TextView? = null

            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(7f) }
                addView(textCol)
                if (!item.badge.isNullOrBlank()) {
                    badgeTv = UiKit.makeBadge(context, item.badge, item.badgeTone).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { marginEnd = if (item.checked || !item.value.isNullOrBlank()) dp(8f) else 0 }
                    }
                    addView(badgeTv)
                }
                if (!item.value.isNullOrBlank()) {
                    valueTv = TextView(context).apply {
                        text = item.value
                        setTextColor(UiKit.AMBER)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                        typeface = UiKit.nunitoExtraBold(context)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { marginEnd = if (item.checked) dp(8f) else 0 }
                    }
                    addView(valueTv)
                }
                if (item.checked) {
                    checkTv = TextView(context).apply {
                        text = "✓"
                        setTextColor(UiKit.CORAL_START)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                        typeface = UiKit.nunitoExtraBold(context)
                    }
                    addView(checkTv)
                }
                UiKit.applyTvFocus(this, restingBg, focusedBg, scale = 1.02f) { focused ->
                    titleTv.setTextColor(if (focused) UiKit.INK else restingTitleColor)
                    subtitleTv?.setTextColor(if (focused) UiKit.INK_MUTED else UiKit.TEXT_MUTED)
                    valueTv?.setTextColor(if (focused) UiKit.INK else UiKit.AMBER)
                    checkTv?.setTextColor(if (focused) UiKit.INK else UiKit.CORAL_START)
                    badgeTv?.let { b ->
                        if (focused) {
                            b.setTextColor(UiKit.INK)
                            b.background = UiKit.roundedRect(context, 0x1A0B0D12, 99f, 0x330B0D12, 1f)
                        } else {
                            val restored = UiKit.makeBadge(context, item.badge.orEmpty(), item.badgeTone)
                            b.setTextColor(restored.currentTextColor)
                            b.background = restored.background
                        }
                    }
                }
                setOnClickListener { onSelect(idx) }
            }
            rowViews += row
            listBox.addView(row)
        }
    }

    fun confirm(
        context: Context,
        eyebrow: String,
        title: String,
        message: String,
        positiveLabel: String,
        negativeLabel: String? = null,
        cancelable: Boolean = true,
        onPositive: () -> Unit,
    ): Dialog {
        val (dialog, card) = createModalDialog(context, cardWidthDp = 530f, horizontal = false, cancelable = cancelable)
        val dp = { v: Float -> UiKit.dp(context, v) }
        card.setPadding(dp(26f), dp(24f), dp(26f), dp(22f))

        card.addView(eyebrowView(context, eyebrow))
        card.addView(titleView(context, title, bottomDp = 10f))
        card.addView(TextView(context).apply {
            text = message
            setTextColor(UiKit.TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = UiKit.nunitoBold(context)
            setLineSpacing(dp(3f).toFloat(), 1.05f)
        })

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(20f) }
        }
        var cancelBtn: TextView? = null
        if (!negativeLabel.isNullOrBlank()) {
            cancelBtn = UiKit.makePillButton(context, negativeLabel, primary = false) {
                dialog.dismiss()
            }.apply {
                id = View.generateViewId()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(10f) }
            }
            btnRow.addView(cancelBtn)
        }
        val okBtn = UiKit.makePillButton(context, positiveLabel, primary = true) {
            dialog.dismiss()
            onPositive()
        }.apply { id = View.generateViewId() }
        cancelBtn?.let { c ->
            c.nextFocusRightId = okBtn.id
            okBtn.nextFocusLeftId = c.id
        }
        btnRow.addView(okBtn)
        card.addView(btnRow)

        dialog.setOnShowListener {
            expandWindow(dialog)
            okBtn.requestFocus()
        }
        dialog.show()
        return dialog
    }

    fun keyCapture(
        context: Context,
        title: String,
        message: String,
    ): Dialog {
        val (dialog, card) = createModalDialog(context, cardWidthDp = 540f, horizontal = false)
        val dp = { v: Float -> UiKit.dp(context, v) }
        card.setPadding(dp(28f), dp(24f), dp(28f), dp(22f))

        val badge = UiKit.pillView(
            context,
            context.getString(R.string.key_capture_badge),
            gradient = true,
        ).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(10f) }
        }
        card.addView(badge)
        card.addView(titleView(context, title, bottomDp = 10f))

        card.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedRect(context, UiKit.BG_ROOT, 12f, UiKit.BORDER_SUBTLE, 1f)
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            addView(TextView(context).apply {
                text = message
                setTextColor(UiKit.TEXT_MUTED)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = UiKit.nunitoBold(context)
                setLineSpacing(dp(3f).toFloat(), 1.05f)
            })
        })

        val cancelBtn = UiKit.makePillButton(
            context,
            context.getString(R.string.cancel_btn),
            primary = false,
        ) { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.END
                topMargin = dp(18f)
            }
        }
        card.addView(cancelBtn)

        dialog.setOnShowListener {
            expandWindow(dialog)
            cancelBtn.requestFocus()
        }
        return dialog
    }

    fun progress(context: Context, message: String): Dialog {
        val (dialog, card) = createModalDialog(context, cardWidthDp = 420f, horizontal = true, cancelable = false)
        val dp = { v: Float -> UiKit.dp(context, v) }
        card.gravity = Gravity.CENTER_VERTICAL
        card.setPadding(dp(24f), dp(22f), dp(24f), dp(22f))

        card.addView(ProgressBar(context).apply {
            indeterminateTintList = ColorStateList.valueOf(UiKit.CORAL_START)
            layoutParams = LinearLayout.LayoutParams(dp(30f), dp(30f)).apply { marginEnd = dp(16f) }
        })
        card.addView(TextView(context).apply {
            text = message
            setTextColor(UiKit.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = UiKit.nunitoExtraBold(context)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        dialog.setOnShowListener { expandWindow(dialog) }
        dialog.show()
        return dialog
    }

    fun codeViewer(
        context: Context,
        eyebrow: String,
        title: String,
        content: String,
    ): Dialog {
        val (dialog, card) = createModalDialog(context, cardWidthDp = 700f, horizontal = false)
        val dp = { v: Float -> UiKit.dp(context, v) }
        card.setPadding(dp(26f), dp(22f), dp(26f), dp(20f))

        card.addView(eyebrowView(context, eyebrow))
        card.addView(titleView(context, title, bottomDp = 12f))

        val maxScrollH = (context.resources.displayMetrics.heightPixels * 0.54f).toInt().coerceAtLeast(dp(220f))
        val scroll = ScrollView(context).apply {
            background = UiKit.roundedRect(context, UiKit.BG_ROOT, 12f, UiKit.BORDER_SUBTLE, 1f)
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(TextView(context).apply {
                text = content
                typeface = Typeface.MONOSPACE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(0xFFE2E8F0.toInt())
                setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
                setTextIsSelectable(true)
            })
        }
        card.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        val closeBtn = UiKit.makePillButton(
            context,
            context.getString(R.string.close_btn),
            primary = false,
        ) { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.END
                topMargin = dp(16f)
            }
        }
        card.addView(closeBtn)

        dialog.setOnShowListener {
            expandWindow(dialog)
            scroll.post {
                if (scroll.height > maxScrollH) {
                    scroll.layoutParams = scroll.layoutParams.apply { height = maxScrollH }
                }
            }
            closeBtn.requestFocus()
        }
        dialog.show()
        return dialog
    }

    fun about(
        context: Context,
        title: String,
        versionBadge: String,
        bodyText: String,
        kofiUrl: String,
        kofiHint: String,
    ): Dialog {
        val (dialog, card) = createModalDialog(context, cardWidthDp = 680f, horizontal = true)
        card.gravity = Gravity.CENTER_VERTICAL
        val dp = { v: Float -> UiKit.dp(context, v) }
        card.setPadding(dp(28f), dp(24f), dp(26f), dp(24f))

        val left = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(24f)
            }
        }
        left.addView(eyebrowView(context, context.getString(R.string.modal_eyebrow_about)))
        val headRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10f))
            addView(TextView(context).apply {
                text = title
                setTextColor(UiKit.TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                typeface = UiKit.nunitoExtraBold(context)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(10f) }
            })
            addView(UiKit.makeBadge(context, versionBadge, UiKit.BadgeTone.CORAL))
        }
        left.addView(headRow)
        left.addView(TextView(context).apply {
            text = bodyText
            setTextColor(UiKit.TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = UiKit.nunitoBold(context)
            setLineSpacing(dp(2.5f).toFloat(), 1f)
        })
        val closeBtn = UiKit.makePillButton(
            context,
            context.getString(R.string.close_btn),
            primary = false,
        ) { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(18f) }
        }
        left.addView(closeBtn)

        val right = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val qrSize = dp(164f)
        right.addView(FrameLayout(context).apply {
            background = UiKit.roundedRect(context, Color.WHITE, 14f)
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(qrSize, qrSize)
            addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(Qr.drawable(context.resources, kofiUrl))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
            })
        })
        right.addView(TextView(context).apply {
            text = kofiHint
            setTextColor(UiKit.TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = UiKit.nunitoBold(context)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(8f), 0, 0)
        })

        card.addView(left)
        card.addView(right)

        dialog.setOnShowListener {
            expandWindow(dialog)
            closeBtn.requestFocus()
        }
        dialog.show()
        return dialog
    }

    private fun createModalDialog(
        context: Context,
        cardWidthDp: Float,
        horizontal: Boolean,
        cancelable: Boolean = true,
    ): Pair<Dialog, LinearLayout> {
        val dialog = Dialog(context, R.style.Theme_SofadropCompanion_Modal)
        dialog.setCancelable(cancelable)
        dialog.setCanceledOnTouchOutside(false)

        val dp = { v: Float -> UiKit.dp(context, v) }
        val maxCardW = (context.resources.displayMetrics.widthPixels - dp(72f)).coerceAtLeast(dp(320f))
        val targetW = minOf(dp(cardWidthDp), maxCardW)

        val scrim = FrameLayout(context).apply {
            setBackgroundColor(UiKit.SCRIM)
            clipChildren = false
            clipToPadding = false
        }
        val card = LinearLayout(context).apply {
            orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            background = UiKit.roundedRect(context, UiKit.BG_CARD, 18f, UiKit.BORDER_SUBTLE, 1f)
            elevation = dp(18f).toFloat()
            clipChildren = false
            clipToPadding = false
            isClickable = true
        }
        scrim.addView(card, FrameLayout.LayoutParams(
            targetW,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        ))
        dialog.setContentView(
            scrim,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        return dialog to card
    }

    private fun expandWindow(dialog: Dialog) {
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    private fun eyebrowView(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text.uppercase()
        setTextColor(UiKit.CORAL_START)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        typeface = UiKit.nunitoExtraBold(context)
        letterSpacing = 0.12f
        setPadding(0, 0, 0, UiKit.dp(context, 4f))
    }

    private fun titleView(context: Context, text: String, bottomDp: Float): TextView = TextView(context).apply {
        this.text = text
        setTextColor(UiKit.TEXT_PRIMARY)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        typeface = UiKit.nunitoExtraBold(context)
        setPadding(0, 0, 0, UiKit.dp(context, bottomDp))
    }

    private fun portChip(context: Context, marginEndDp: Float): TextView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        typeface = UiKit.nunitoExtraBold(context)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(UiKit.dp(context, 10f), UiKit.dp(context, 5f), UiKit.dp(context, 10f), UiKit.dp(context, 5f))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = UiKit.dp(context, marginEndDp)
        }
    }

    private fun updatePortChip(context: Context, chip: TextView, label: String, port: Int?) {
        if (port != null) {
            chip.text = "$label: $port"
            chip.setTextColor(0xFF6EE7B7.toInt())
            chip.background = UiKit.roundedRect(context, 0x2634D399, 8f, 0x6634D399, 1f)
        } else {
            chip.text = "$label: ${context.getString(R.string.qr_port_searching)}"
            chip.setTextColor(UiKit.TEXT_MUTED)
            chip.background = UiKit.roundedRect(context, UiKit.BG_ROW, 8f, UiKit.BORDER_SUBTLE, 1f)
        }
    }
}
