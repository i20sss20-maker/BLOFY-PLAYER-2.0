package tv.blofy.player.ui.common

import android.graphics.Color
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan

/** Compact text wordmarks, not official logo artwork. Only explicit source labels are styled. */
object RatingBadgeStyle {
    fun render(value: String): CharSequence {
        val result = SpannableString(value)
        val matches = Regex("(?<![A-Za-z0-9])(IMDb|TMDB) [0-9]+\\.[0-9]/10").findAll(value)
        matches.forEach { match ->
            val start = match.range.first
            val end = start + match.groupValues[1].length
            val imdb = match.groupValues[1] == "IMDb"
            result.setSpan(BackgroundColorSpan(if (imdb) 0xFFF5C518.toInt() else 0xFF032541.toInt()), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            result.setSpan(ForegroundColorSpan(if (imdb) Color.BLACK else 0xFF90CEA1.toInt()), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            result.setSpan(StyleSpan(Typeface.BOLD), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return result
    }
}
