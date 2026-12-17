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
import tv.blofy.player.data.metadata.UniversalMetadataClient
import java.text.NumberFormat
import java.util.Locale

/** Separate, attributed ratings. No guessed values, averaged scores or fabricated votes. */
internal object SourceRatingCards {
    data class Rating(val source: String, val score: Double, val votes: Long?, val accent: Int, val percent: Boolean = false)

    fun ratings(metadata: ProviderMetadata.Metadata?,summary:UniversalMetadataClient.PosterRatings?=null): List<Rating> = buildList {
        (metadata?.imdbRating ?: summary?.imdb)?.takeIf { it.isFinite() && it > 0 && it <= 10 }?.let {
            add(Rating("IMDb",it,metadata?.imdbVotes?.takeIf { n -> n >= 0 },0xFFF5C518.toInt()))
        }
        (metadata?.tmdbRating ?: summary?.tmdb)?.takeIf { it.isFinite() && it > 0 && it <= 10 }?.let {
            add(Rating("TMDB",it,metadata?.tmdbVotes?.takeIf { n -> n >= 0 },0xFF38D5C0.toInt()))
        }
        fun addPercent(label: String, value: Double?, accent: Int) {
            value?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let { add(Rating(label,it,null,accent,true)) }
        }
        addPercent("Trakt",metadata?.traktRatingPercent ?: summary?.trakt,0xFFB52235.toInt())
        addPercent("RT Critics",metadata?.rottenTomatoesCriticsPercent ?: summary?.rtCritics,0xFFC52D24.toInt())
        addPercent("RT Audience",metadata?.rottenTomatoesAudiencePercent ?: summary?.rtAudience,0xFF8C3928.toInt())
    }

    fun build(context: Context, metadata: ProviderMetadata.Metadata?,summary:UniversalMetadataClient.PosterRatings?=null): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            layoutDirection = context.resources.configuration.layoutDirection
            tag = "blofy_source_rating_cards"
            update(this,metadata,summary)
        }

    fun update(host: LinearLayout, metadata: ProviderMetadata.Metadata?,summary:UniversalMetadataClient.PosterRatings?=null) {
        val ratings = ratings(metadata,summary)
        if (host.tag == ratings) return
        host.tag = ratings
        host.removeAllViews()
        host.visibility = if (ratings.isEmpty()) View.GONE else View.VISIBLE
        val context = host.context
        val ar = ConfigurationCompat.getLocales(context.resources.configuration).get(0)?.language == "ar"
        val compact = context.resources.configuration.screenWidthDp < 600
        // A compact source capsule, not a large full-width panel. Same logo height,
        // readable scores, and source-specific vote counts underneath.
        host.orientation = if (ratings.size > 2) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        var row: LinearLayout? = null
        for ((index,rating) in ratings.withIndex()) {
            if (host.orientation == LinearLayout.VERTICAL && index % 2 == 0) {
                row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.START }
                host.addView(row,LinearLayout.LayoutParams(-2,-2).apply { bottomMargin=dp(context,4) })
            }
            val group = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            val capsule = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                setPadding(dp(context,7),dp(context,3),dp(context,7),dp(context,3))
                background = GradientDrawable().apply {
                    cornerRadius = dp(context,20).toFloat()
                    setColor(0xD914141B.toInt())
                    setStroke(dp(context,1),0x66FFFFFF)
                }
            }
            val header = TextView(context).apply {
                text = if(ar && rating.source=="RT Critics") "RT النقاد" else if(ar && rating.source=="RT Audience") "RT الجمهور" else rating.source
                textSize = if(compact) 11f else 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if(rating.source=="IMDb") Color.BLACK else Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL
                textDirection = View.TEXT_DIRECTION_LTR
                if (tv.blofy.player.ui.common.OfficialRatingLogo.attach(this,rating.source,compact=true)) {
                    text = ""
                    contentDescription = rating.source
                } else {
                    setPadding(dp(context,4),0,dp(context,4),0)
                    background = GradientDrawable().apply {
                        cornerRadius=dp(context,5).toFloat()
                        setColor(if(rating.source=="TMDB") 0xFF146D71.toInt() else rating.accent)
                    }
                }
            }
            capsule.addView(header,LinearLayout.LayoutParams(-2,dp(context,22)).apply {rightMargin=dp(context,6)})
            capsule.addView(TextView(context).apply {
                text = if(rating.percent) String.format(Locale.US,"%.0f%%",rating.score) else String.format(Locale.US,"%.1f",rating.score)
                textSize = if(compact) 14f else 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                includeFontPadding = false
                gravity = Gravity.CENTER_VERTICAL
                contentDescription = rating.source+" "+text+(if(rating.percent) "" else "/10")
            },LinearLayout.LayoutParams(-2,dp(context,24)))
            group.addView(capsule,LinearLayout.LayoutParams(-2,-2))
            rating.votes?.let { number ->
                val count = NumberFormat.getIntegerInstance(Locale.US).format(number)
                group.addView(TextView(context).apply {
                    text = if(ar) "$count صوت" else "$count votes"
                    textSize=10.5f
                    setTextColor(0xFFBFC7D2.toInt())
                    gravity=Gravity.CENTER
                    maxLines=1
                },LinearLayout.LayoutParams(-2,-2).apply {topMargin=dp(context,3)})
            }
            (row ?: host).addView(group,LinearLayout.LayoutParams(-2,-2).apply {marginEnd=dp(context,7)})
        }
    }

    private fun dp(context: Context,n: Int) = (n * context.resources.displayMetrics.density).toInt()
}
