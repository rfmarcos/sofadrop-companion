package com.rfmarcos.sofadrop.companion

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import kotlin.math.roundToInt

object UiKit {
    const val BG_ROOT = 0xFF0B0D12.toInt()
    const val BG_PANEL = 0xFF10141E.toInt()
    const val BG_CARD = 0xFF151A24.toInt()
    const val BG_ROW = 0xFF1C2230.toInt()
    const val BG_CARD_FOCUS = 0xFFFFFFFF.toInt()
    const val BG_CARD_PRESS = 0xFFE5E7EB.toInt()
    const val SCRIM = 0xD905060A.toInt()

    const val CORAL_START = 0xFFFB8B2F.toInt()
    const val CORAL_END = 0xFFF23C4C.toInt()
    const val EMERALD = 0xFF34D399.toInt()
    const val AMBER = 0xFFFDBA74.toInt()
    const val RED_SOFT = 0xFFFB7185.toInt()
    const val TEXT_PRIMARY = 0xFFFFFFFF.toInt()
    const val TEXT_MUTED = 0xA8FFFFFF.toInt()
    const val TEXT_FAINT = 0x66FFFFFF.toInt()
    const val INK = 0xFF0B0D12.toInt()
    const val INK_MUTED = 0xA60B0D12.toInt()
    const val BORDER_SUBTLE = 0x1AFFFFFF

    enum class BadgeTone { GREEN, AMBER, CORAL, MUTED }

    fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density).roundToInt()

    fun screenBackground(context: Context): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(0xFF141925.toInt(), BG_ROOT),
    )

    fun dpF(context: Context, value: Float): Float =
        value * context.resources.displayMetrics.density

    fun nunitoBold(context: Context): Typeface =
        runCatching { ResourcesCompat.getFont(context, R.font.nunito_bold) }.getOrNull() ?: Typeface.DEFAULT_BOLD

    fun nunitoExtraBold(context: Context): Typeface =
        runCatching { ResourcesCompat.getFont(context, R.font.nunito_extrabold) }.getOrNull() ?: Typeface.DEFAULT_BOLD

    fun roundedRect(
        context: Context,
        fillColor: Int,
        cornerDp: Float,
        strokeColor: Int = 0,
        strokeDp: Float = 0f,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpF(context, cornerDp)
        setColor(fillColor)
        if (strokeColor != 0 && strokeDp > 0f) {
            setStroke(dp(context, strokeDp).coerceAtLeast(1), strokeColor)
        }
    }

    fun gradientRect(
        context: Context,
        startColor: Int,
        endColor: Int,
        cornerDp: Float,
        strokeColor: Int = 0,
        strokeDp: Float = 0f,
    ): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(startColor, endColor),
    ).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpF(context, cornerDp)
        if (strokeColor != 0 && strokeDp > 0f) {
            setStroke(dp(context, strokeDp).coerceAtLeast(1), strokeColor)
        }
    }

    fun applyTvFocus(
        view: View,
        restingBg: Drawable,
        focusedBg: Drawable,
        scale: Float = 1.025f,
        enabled: Boolean = true,
        onFocus: ((Boolean) -> Unit)? = null,
    ) {
        view.isEnabled = enabled
        view.isFocusable = enabled
        view.isClickable = enabled
        view.alpha = if (enabled) 1f else 0.45f
        view.background = restingBg
        if (!enabled) return
        view.setOnFocusChangeListener { v, hasFocus ->
            if (hasFocus) unclipParents(v)
            v.background = if (hasFocus) focusedBg else restingBg
            v.animate().cancel()
            v.animate().scaleX(if (hasFocus) scale else 1f).scaleY(if (hasFocus) scale else 1f)
                .setDuration(110L).start()
            v.elevation = if (hasFocus) dpF(v.context, 8f) else 0f
            onFocus?.invoke(hasFocus)
        }
    }

    private fun unclipParents(view: View) {
        var parent = view.parent
        while (parent is ViewGroup) {
            if (parent is ScrollView || parent is HorizontalScrollView) {
                if (!parent.clipToOutline) parent.clipToPadding = false
                break
            }
            parent.clipChildren = false
            parent.clipToPadding = false
            parent = parent.parent
        }
    }

    fun makeBadge(context: Context, text: String, tone: BadgeTone): TextView {
        val (bg, stroke, fg) = when (tone) {
            BadgeTone.GREEN -> Triple(0x3334D399, 0x6634D399, 0xFF6EE7B7.toInt())
            BadgeTone.AMBER -> Triple(0x38FB8B2F, 0x77FB8B2F, AMBER)
            BadgeTone.CORAL -> Triple(0x40F23C4C, 0x88FB8B2F.toInt(), Color.WHITE)
            BadgeTone.MUTED -> Triple(0x1EFFFFFF, 0x26FFFFFF, 0xCCFFFFFF.toInt())
        }
        return TextView(context).apply {
            this.text = text.uppercase()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = nunitoExtraBold(context)
            letterSpacing = 0.06f
            setTextColor(fg)
            background = roundedRect(context, bg, 99f, stroke, 1f)
            setPadding(dp(context, 9f), dp(context, 3f), dp(context, 9f), dp(context, 3f))
            maxLines = 1
        }
    }

    fun makePillButton(
        context: Context,
        label: String,
        primary: Boolean = false,
        tag: String? = null,
        onClick: () -> Unit,
    ): TextView {
        val restingBg = if (primary) {
            gradientRect(context, CORAL_START, CORAL_END, 12f)
        } else {
            roundedRect(context, BG_ROW, 12f, 0x33FFFFFF, 1f)
        }
        val focusedBg = if (primary) {
            gradientRect(context, CORAL_START, CORAL_END, 12f, Color.WHITE, 2.5f)
        } else {
            roundedRect(context, 0xFF263044.toInt(), 12f, Color.WHITE, 2f)
        }
        return TextView(context).apply {
            this.tag = tag
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = nunitoExtraBold(context)
            gravity = Gravity.CENTER
            minHeight = dp(context, 42f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(context, 18f), dp(context, 10f), dp(context, 18f), dp(context, 10f))
            applyTvFocus(this, restingBg, focusedBg, scale = 1.04f)
            setOnClickListener { onClick() }
        }
    }

    fun keyHintBar(context: Context, hints: List<Pair<String, String>>): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            hints.forEachIndexed { idx, (key, label) ->
                addView(TextView(context).apply {
                    text = key
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    typeface = nunitoExtraBold(context)
                    gravity = Gravity.CENTER
                    minWidth = dp(context, 28f)
                    setPadding(dp(context, 8f), dp(context, 3f), dp(context, 8f), dp(context, 3f))
                    background = roundedRect(context, BG_ROW, 6f, BORDER_SUBTLE, 1f)
                })
                addView(TextView(context).apply {
                    text = label
                    setTextColor(TEXT_MUTED)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    typeface = nunitoBold(context)
                    setPadding(dp(context, 7f), 0, if (idx < hints.lastIndex) dp(context, 18f) else 0, 0)
                })
            }
        }

    fun pillView(
        context: Context,
        label: String,
        gradient: Boolean = false,
        fillColor: Int = BG_ROW,
        textColor: Int = Color.WHITE,
    ): TextView = TextView(context).apply {
        text = label
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        typeface = nunitoExtraBold(context)
        gravity = Gravity.CENTER
        setPadding(dp(context, 12f), dp(context, 5f), dp(context, 12f), dp(context, 5f))
        background = if (gradient) {
            gradientRect(context, CORAL_START, CORAL_END, 99f)
        } else {
            roundedRect(context, fillColor, 99f, BORDER_SUBTLE, 1f)
        }
    }

    fun statusDot(context: Context, ok: Boolean): View = View(context).apply {
        val size = dp(context, 8f)
        layoutParams = LinearLayout.LayoutParams(size, size).apply {
            marginEnd = dp(context, 10f)
        }
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (ok) EMERALD else AMBER)
        }
    }
}
