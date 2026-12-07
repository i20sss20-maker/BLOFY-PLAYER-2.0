package tv.blofy.player.ui.details

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.os.ConfigurationCompat
import tv.blofy.player.data.metadata.ProviderMetadata
import java.text.NumberFormat
import java.util.Locale

/** Separate, attributed ratings. No guessed values, averaged scores or fabricated votes. */
internal object SourceRatingCards {
    data class Rating(val source: String, val score: Double, val votes: Long?, val accent: Int)

    fun ratings(metadata: ProviderMetadata.Metadata?): List<Rating> = buildList {
        metadata?.imdbRating?.takeIf { it.isFinite() && it > 0 && it <= 10 }?.let {
            add(Rating("IMDb",it,metadata.imdbVotes?.takeIf { n -> n >= 0 },0xFFF5C518.toInt()))
        }
        metadata?.tmdbRating?.takeIf { it.isFinite() && it > 0 && it <= 10 }?.let {
            add(Rating("TMDB",it,metadata.tmdbVotes?.takeIf { n -> n >= 0 },0xFF38D5C0.toInt()))
        }
    }

    fun build(context: Context, metadata: ProviderMetadata.Metadata?): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            layoutDirection = context.resources.configuration.layoutDirection
            tag = "blofy_source_rating_cards"
            update(this,metadata)
        }

    fun update(host: LinearLayout, metadata: ProviderMetadata.Metadata?) {
        val ratings = ratings(metadata)
        if (host.tag == ratings) return
        host.tag = ratings
        host.removeAllViews()
        host.visibility = if (ratings.isEmpty()) View.GONE else View.VISIBLE
        val context = host.context
        val ar = ConfigurationCompat.getLocales(context.resources.configuration).get(0)?.language == "ar"
        val compact = context.resources.configuration.screenWidthDp < 600
        for (rating in ratings) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.START
                minimumHeight = dp(context,68)
                setPadding(dp(context,if(compact) 8 else 12),dp(context,10),dp(context,if(compact) 8 else 12),dp(context,10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(context,14).toFloat()
                    colors = intArrayOf(0xE50D1017.toInt(), if (rating.source == "IMDb") 0xE525210E.toInt() else 0xE50C2928.toInt())
                    orientation = GradientDrawable.Orientation.TL_BR
                    setStroke(dp(context,1),0xFF35404D.toInt())
                }
                isFocusable = false
            }
            val header = TextView(context).apply {
                text = rating.source
                textSize = 13f
                setTypeface(Typeface.DEFAULT,Typeface.BOLD)
                setTextColor(if(rating.source=="IMDb") Color.BLACK else rating.accent)
                setPadding(dp(context,6),dp(context,4),dp(context,6),dp(context,4))
                background=GradientDrawable().apply {
                    cornerRadius=dp(context,5).toFloat()
                    setColor(if(rating.source=="IMDb") rating.accent else 0xFF102F30.toInt())
                }
                textDirection = View.TEXT_DIRECTION_LTR
                gravity = Gravity.START
            }
            if (tv.blofy.player.ui.common.OfficialRatingLogo.attach(header,rating.source,true)) {
                header.text = ""
                header.contentDescription = rating.source
                header.background = null
                header.setPadding(0,0,0,0)
                header.gravity = Gravity.CENTER_VERTICAL
                header.minHeight = dp(context,24)
            }
            val score = TextView(context).apply {
                text = String.format(Locale.US,"%.1f / 10",rating.score)
                maxLines = 1
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    setAutoSizeTextTypeUniformWithConfiguration(12,if(compact) 19 else 24,1,android.util.TypedValue.COMPLEX_UNIT_SP)
                }
                textSize = if(compact) 19f else 24f
                setTypeface(Typeface.DEFAULT,Typeface.BOLD)
                setTextColor(Color.WHITE)
                textDirection = View.TEXT_DIRECTION_LTR
                gravity = Gravity.START
                includeFontPadding = false
            }
            val votes = TextView(context).apply {
                val count = rating.votes?.let { NumberFormat.getIntegerInstance(Locale.US).format(it) }
                text = if (count == null) {
                    if (ar) "عدد الأصوات غير متوفر" else "Vote count unavailable"
                } else if (ar) "$count صوت" else "$count votes"
                textSize = 11.5f
                setTextColor(0xFFBFC7D2.toInt())
                gravity = Gravity.START
                textDirection = View.TEXT_DIRECTION_LOCALE
                maxLines = 2
            }
            card.addView(LinearLayout(context).apply {
                orientation=LinearLayout.HORIZONTAL
                layoutDirection=View.LAYOUT_DIRECTION_LTR
                gravity=Gravity.CENTER_VERTICAL
                addView(header,LinearLayout.LayoutParams(-2,dp(context,26)).apply {marginEnd=dp(context,8)})
                addView(score,LinearLayout.LayoutParams(0,-2,1f))
            },LinearLayout.LayoutParams(-1,-2))
            card.addView(votes,LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(context,4) })
            host.addView(card,LinearLayout.LayoutParams(0,dp(context,76),1f).apply { marginEnd = dp(context,8) })
        }
    }

    private fun dp(context: Context,n: Int) = (n * context.resources.displayMetrics.density).toInt()
}
