package tv.blofy.player.ui.settings

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import tv.blofy.player.R
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.device.DeviceClass
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.CinemaStyle
import tv.blofy.player.ui.common.TvUiTuning

/** One focus target with separate, wrapping title/value/description areas. */
internal class SettingCard(context: Context) : LinearLayout(context) {
    private val titleView = label(16f, true)
    private val valueView = label(13f, true).apply { setTextColor(CinemaStyle.Accent) }
    private val hintView = label(12f, false).apply { setTextColor(CinemaStyle.Muted) }
    private val indicator = label(16f, true).apply { setTextColor(BlofyTvDesign.PurpleSoft) }
    private val busyIndicator = ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply {
        isIndeterminate = true
        indeterminateTintList = ColorStateList.valueOf(CinemaStyle.Accent)
        visibility = GONE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    init {
        orientation = VERTICAL
        layoutDirection = resources.configuration.layoutDirection
        gravity = Gravity.TOP
        val tv = DeviceClass.isTv(context)
        setPadding(dp(16), dp(if (tv) 10 else 14), dp(16), dp(if (tv) 10 else 14))
        minimumHeight = dp(if (tv) 98 else 116)
        isFocusable = true
        isFocusableInTouchMode = DeviceClass.isTv(context)
        isClickable = true
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        val heading = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(titleView, LayoutParams(0, -2, 1f))
        heading.addView(indicator, LayoutParams(dp(24), -2).apply { marginStart = dp(8) })
        heading.addView(busyIndicator, LayoutParams(dp(24), dp(24)).apply { marginStart = dp(8) })
        addView(heading, LayoutParams(-1, -2))
        valueView.setPadding(dp(10), dp(5), dp(10), dp(5))
        valueView.background = valueBackground(false)
        addView(valueView, LayoutParams(-2, -2).apply { topMargin = dp(if (tv) 6 else 9) })
        addView(hintView, LayoutParams(-1, -2).apply { topMargin = dp(if (tv) 3 else 5) })
        background = CinemaStyle.surface(context, radiusDp = 18)
        stateListAnimator = null
        setOnFocusChangeListener { view, focused ->
            background = CinemaStyle.surface(context, focused, radiusDp = 18)
            valueView.background = valueBackground(focused)
            valueView.setTextColor(if (focused) CinemaStyle.White else CinemaStyle.Accent)
            titleView.setTextColor(CinemaStyle.White)
            hintView.setTextColor(if (focused) BlofyTvDesign.Lavender else CinemaStyle.Muted)
            indicator.setTextColor(if (focused) CinemaStyle.White else BlofyTvDesign.PurpleSoft)
            view.animate().cancel()
            val targetScale = if (focused) TvUiTuning.focusScale(context, 1.012f) else 1f
            view.animate()
                .scaleX(targetScale)
                .scaleY(targetScale)
                .translationZ(if (focused) TvUiTuning.focusElevation(context, dp(8).toFloat()) else 0f)
                .setDuration(TvUiTuning.focusDuration(context, focused))
                .start()
        }
    }

    fun bind(rawTitle: String, value: String, hint: String = "", cycle: Boolean = false) {
        val title = rawTitle.replace(Regex("^[^\\p{L}\\p{N}]+"), "")
        titleView.text = title
        valueView.text = value
        hintView.text = hint
        hintView.visibility = if (hint.isBlank()) GONE else VISIBLE
        indicator.text = if (cycle) "↔" else if (layoutDirection == LAYOUT_DIRECTION_RTL) "‹" else "›"
        contentDescription = listOf(title, value, hint, if (cycle) context.getString(R.string.setting_cycle_hint) else "")
            .filter(String::isNotBlank).joinToString(". ")
    }

    /** Show the refresh spinner in the same TV-focusable settings card, without navigating away. */
    fun setBusy(busy: Boolean) {
        indicator.visibility = if (busy) GONE else VISIBLE
        busyIndicator.visibility = if (busy) VISIBLE else GONE
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
    }

    private fun valueBackground(focused: Boolean) = android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
        when {
            tv.blofy.player.ui.common.StreamAppearance.cinema && focused -> intArrayOf(0xFF16464A.toInt(), 0xFF14272B.toInt())
            tv.blofy.player.ui.common.StreamAppearance.cinema -> intArrayOf(0xFF1D292E.toInt(), 0xFF10171B.toInt())
            BuildConfig.CODE_ONLY_LOGIN && focused -> intArrayOf(0xFF1C6872.toInt(), 0xFF0F4854.toInt())
            BuildConfig.CODE_ONLY_LOGIN -> intArrayOf(0xFF123641.toInt(), 0xFF0A2833.toInt())
            focused -> intArrayOf(0xFF5A377D.toInt(), 0xFF3A2452.toInt())
            else -> intArrayOf(0xFF261936.toInt(), 0xFF1C1228.toInt())
        }
    ).apply {
        cornerRadius = dp(8).toFloat()
        setStroke(dp(1), if (focused) BlofyTvDesign.FocusStroke
            else if (BuildConfig.CODE_ONLY_LOGIN) 0xFF31636D.toInt() else 0xFF4C365F.toInt())
    }

    private fun label(size: Float, bold: Boolean) = TextView(context).apply {
        textSize = size
        typeface = BlofyTvDesign.preferredTypeface(this, bold)
        setTextColor(CinemaStyle.White)
        gravity = Gravity.START
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
