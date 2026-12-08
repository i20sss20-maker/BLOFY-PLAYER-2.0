package tv.blofy.player.ui.details

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.view.Gravity
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.ContentScreenStyle

/** A compact RTL-aware wrapping row: country and other long labels never disappear offscreen. */
internal object DetailsMetadataChips {
    class Flow(context: Context) : ViewGroup(context) {
        internal var lastValues:List<String>?=null
        private val gap = (6 * resources.displayMetrics.density).toInt()
        override fun onMeasure(w: Int, h: Int) {
            val width = MeasureSpec.getSize(w)
            var lineWidth = 0
            var lineHeight = 0
            var height = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                if (lineWidth > 0 && lineWidth + gap + child.measuredWidth > width) {
                    height += lineHeight + gap
                    lineWidth = 0
                    lineHeight = 0
                }
                lineWidth += (if (lineWidth > 0) gap else 0) + child.measuredWidth
                lineHeight = maxOf(lineHeight, child.measuredHeight)
            }
            setMeasuredDimension(resolveSize(width,w),resolveSize(height+lineHeight,h))
        }
        override fun onLayout(changed: Boolean,l: Int,t: Int,r: Int,b: Int) {
            val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
            var used = 0
            var y = 0
            var rowHeight = 0
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                if (used > 0 && used + gap + c.measuredWidth > width) {
                    y += rowHeight + gap
                    used = 0
                    rowHeight = 0
                }
                if (used > 0) used += gap
                val x = if (rtl) width-used-c.measuredWidth else used
                c.layout(x,y,x+c.measuredWidth,y+c.measuredHeight)
                used += c.measuredWidth
                rowHeight = maxOf(rowHeight,c.measuredHeight)
            }
        }
    }
    fun build(context: Context, values: List<String>): Flow = Flow(context).apply {
        tag = "blofy_details_stats"
        layoutDirection = context.resources.configuration.layoutDirection
        update(this,values)
    }
    fun update(host: Flow, values: List<String>) {
        val compact=values.map(String::trim).filter(String::isNotBlank).distinct().take(10)
        if(host.lastValues==compact)return
        host.lastValues=compact
        host.removeAllViews()
        compact.forEach { value ->
            host.addView(TextView(host.context).apply {
                text = "• " + tv.blofy.player.ui.common.RatingBadgeStyle.render(value)
                textSize = 10.5f
                typeface = BlofyTvDesign.preferredTypeface(this)
                setTextColor(0xFFDDD3EA.toInt())
                gravity = Gravity.CENTER
                textDirection = View.TEXT_DIRECTION_LOCALE
                includeFontPadding = false
                maxLines = 2
                // Flat inline facts separated by small bullets; no oversized capsules.
                background = null
                val d = resources.displayMetrics.density
                setPadding((3*d).toInt(),(3*d).toInt(),(3*d).toInt(),(3*d).toInt())
            }, ViewGroup.LayoutParams(-2,-2))
        }
        host.requestLayout()
    }
}
