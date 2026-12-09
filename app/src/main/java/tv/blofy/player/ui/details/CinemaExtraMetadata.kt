package tv.blofy.player.ui.details

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import tv.blofy.player.data.metadata.ProviderMetadata
import tv.blofy.player.ui.catalog.ArtworkLoader
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.CinemaStyle
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/** Optional server enrichment only. Missing or unverified facts never appear as invented data. */
internal object CinemaExtraMetadata {
    fun render(host: LinearLayout, metadata: ProviderMetadata.Metadata?) {
        val m = metadata?.takeIf { it.tmdbMatched || !it.awards.isNullOrEmpty() }
        val signature = m?.let { listOf(it.studios,it.networkLogos,it.budgetUsd,it.revenueUsd,it.collectionName,it.awards) }
        if (host.tag == signature) return
        host.tag = signature
        host.removeAllViews()
        host.visibility = View.GONE
        if (m == null) return
        val context = host.context
        val ar = androidx.core.os.ConfigurationCompat.getLocales(context.resources.configuration).get(0)?.language == "ar"
        fun dp(n: Int) = (n*context.resources.displayMetrics.density).toInt()
        fun heading(arabic: String, english: String) {
            host.addView(TextView(context).apply {
                text = if (ar) arabic else english
                textSize = 16f
                typeface = BlofyTvDesign.HeadingTypeface
                setTextColor(Color.WHITE)
                setPadding(dp(4),dp(16),dp(4),dp(8))
            }, LinearLayout.LayoutParams(-1,-2))
        }
        fun surface() = GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(BlofyTvDesign.SurfaceRaised,CinemaStyle.Surface)).apply {
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1),0xFF3A4151.toInt())
        }
        fun companies(items: List<ProviderMetadata.Studio>, arabic: String, english: String) {
            if (items.isEmpty()) return
            heading(arabic,english)
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = context.resources.configuration.layoutDirection
            }
            items.take(16).forEach { studio ->
                val tile = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(10),dp(8),dp(10),dp(8))
                    background = surface()
                }
                val label=TextView(context).apply {
                    text=studio.name;textSize=12f;gravity=Gravity.CENTER;maxLines=2;setTextColor(Color.WHITE)
                }
                if (!studio.logoUrl.isNullOrBlank()) {
                    val image = ImageView(context).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        visibility=View.GONE
                        contentDescription = studio.name
                        background = GradientDrawable().apply {
                            cornerRadius = dp(8).toFloat()
                            setColor(0xFFE3E6EB.toInt())
                        }
                        setPadding(dp(8),dp(6),dp(8),dp(6))
                    }
                    tile.addView(image,LinearLayout.LayoutParams(-1,dp(34)))
                    ArtworkLoader.loadLogo(image,studio.logoUrl,onReady={image.visibility=View.VISIBLE;label.visibility=View.GONE},
                        onExhausted={image.visibility=View.GONE;label.visibility=View.VISIBLE})
                }
                tile.addView(label,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(6) })
                row.addView(tile,LinearLayout.LayoutParams(dp(122),dp(76)).apply { marginEnd=dp(9) })
            }
            host.addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(row)
            },LinearLayout.LayoutParams(-1,-2))
        }
        val currency = NumberFormat.getCurrencyInstance(Locale.US).apply {
            this.currency = Currency.getInstance("USD")
            maximumFractionDigits = 0
        }
        val facts = buildList {
            m.collectionName?.takeIf { it.isNotBlank() }?.let { add((if(ar) "المجموعة السينمائية" else "Collection") to it) }
            m.budgetUsd?.takeIf { it > 0 }?.let { add((if(ar) "الميزانية" else "Budget") to currency.format(it)) }
            m.revenueUsd?.takeIf { it > 0 }?.let { add((if(ar) "الإيرادات" else "Revenue") to currency.format(it)) }
        }
        if (facts.isNotEmpty()) {
            heading("معلومات الإنتاج","Production facts")
            facts.forEach { (label,value) ->
                host.addView(TextView(context).apply {
                    text = "$label  •  $value"
                    textSize = 14f
                    setTextColor(Color.WHITE)
                    background = surface()
                    setPadding(dp(12),dp(10),dp(12),dp(10))
                },LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(6) })
            }
        }
        if (!m.awards.isNullOrEmpty()) {
            heading("الجوائز والترشيحات","Awards & nominations")
            val wins=m.awards.orEmpty().count { it.won }
            val nominations=m.awards.orEmpty().size-wins
            host.addView(TextView(context).apply {
                text=if(ar) "🏆 $wins فوز • $nominations ترشيح (السجلات المتاحة)" else "🏆 $wins wins · $nominations nominations (available records)"
                textSize=14f;setTextColor(0xFFE8C379.toInt());setPadding(dp(8),dp(6),dp(8),dp(10))
            },LinearLayout.LayoutParams(-1,-2))
            m.awards.orEmpty().take(20).forEach { award ->
                host.addView(TextView(context).apply {
                    val status=if(award.won) (if(ar) "فوز" else "Winner") else (if(ar) "ترشيح" else "Nominee")
                    text=listOfNotNull(award.name,award.category,award.year?.toString(),status,award.source).joinToString(" • ")
                    textSize=13f;setTextColor(Color.WHITE);background=surface()
                    setPadding(dp(12),dp(10),dp(12),dp(10))
                },LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(6) })
            }
        }
        companies(m.studios,"شركات الإنتاج","Production companies")
        companies(m.networkLogos,"شبكات العرض","Networks")
        host.visibility = if (host.childCount > 0) View.VISIBLE else View.GONE
    }
}
