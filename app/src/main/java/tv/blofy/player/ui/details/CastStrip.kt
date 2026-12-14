package tv.blofy.player.ui.details

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import tv.blofy.player.R
import tv.blofy.player.data.metadata.ProviderMetadata
import tv.blofy.player.ui.catalog.ArtworkLoader
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.ContentScreenStyle
import tv.blofy.player.ui.common.TvUiTuning

internal object CastStrip {
    fun build(context: Context, people: List<ProviderMetadata.Person>, section: String = "cast"): View {
        fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()
        val compact = context.resources.configuration.screenWidthDp < 600
        val portraitWidth = if (compact) 72 else 86
        val portraitHeight = portraitWidth
        val cardWidth = portraitWidth + 24
        val cardHeight = portraitHeight + 68
        fun surface(focused: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            colors = if (focused) intArrayOf(0xFF29203D.toInt(),0xFF181323.toInt())
                else intArrayOf(0xFF161C29.toInt(),0xFF10131D.toInt())
            setStroke(dp(if (focused) 2 else 1),if (focused) 0xFFBF9AFF.toInt() else 0xFF303747.toInt())
        }
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            layoutDirection = context.resources.configuration.layoutDirection
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = context.resources.configuration.layoutDirection
            setPadding(0, dp(5), 0, dp(7))
            clipChildren = false
            clipToPadding = false
        }
        val pending=LinkedHashMap<View,Pair<ImageView,String>>()
        val portraits=LinkedHashMap<View,Pair<ImageView,String>>()
        people.take(24).forEach { person ->
            val card = LinearLayout(context).apply {
                tag = "blofy_${section}_${person.name}"
                contentDescription = listOfNotNull(person.name, person.character).joinToString(". ")
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                setPadding(dp(5), dp(5), dp(5), dp(6))
                background = surface(false)
                elevation = dp(2).toFloat()
                setOnFocusChangeListener { view, focused ->
                    view.animate().cancel()
                    view.background = surface(focused)
                    val targetScale = if (focused) TvUiTuning.focusScale(view.context, 1.018f) else 1f
                    view.animate()
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .translationZ(if (focused) TvUiTuning.focusElevation(view.context, dp(7).toFloat()) else 0f)
                         .alpha(1f)
                        .setDuration(TvUiTuning.focusDuration(view.context, focused))
                        .start()
                }
                setOnClickListener {
                    context.startActivity(Intent(context, PersonDetailsActivity::class.java).apply {
                        putExtra(PersonDetailsActivity.EXTRA_NAME, person.name)
                        putExtra(PersonDetailsActivity.EXTRA_PROFILE, person.profileUrl)
                        person.tmdbId?.let { putExtra(PersonDetailsActivity.EXTRA_TMDB_ID,it) }
                    })
                }
            }
            val image = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                visibility=View.INVISIBLE
            }
            val portrait = FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(BlofyTvDesign.Surface)
                    setStroke(dp(1), BlofyTvDesign.Divider)
                }
                clipToOutline = true
                addView(TextView(context).apply {
                    text = person.name.trim().take(1).uppercase()
                    textSize = 21f
                    typeface = BlofyTvDesign.HeadingTypeface
                    setTextColor(BlofyTvDesign.PurpleSoft)
                    gravity = Gravity.CENTER
                }, FrameLayout.LayoutParams(-1, -1))
                if (!person.profileUrl.isNullOrBlank()) addView(image, FrameLayout.LayoutParams(-1, -1))
            }
            card.addView(portrait, LinearLayout.LayoutParams(dp(portraitWidth), dp(portraitHeight)))
            person.profileUrl?.takeIf { it.isNotBlank() }?.let { url ->
                pending[card]=image to url
                portraits[card]=image to url
            }
            card.addView(TextView(context).apply {
                text = person.name
                textSize = if (compact) 12f else 13f
                typeface = BlofyTvDesign.LabelTypeface
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                includeFontPadding = false
            }, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(5) })
            card.addView(TextView(context).apply {
                text = person.character.orEmpty()
                textSize = if (compact) 10.5f else 11.5f
                typeface = BlofyTvDesign.MediumTypeface
                setTextColor(if (section == "cast") 0xFFB7C3D4.toInt() else 0xFFCCB0FF.toInt())
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                includeFontPadding = false
                visibility = if (person.character.isNullOrBlank()) View.GONE else View.VISIBLE
            }, LinearLayout.LayoutParams(-1, dp(26)))
            row.addView(card, LinearLayout.LayoutParams(dp(cardWidth), dp(cardHeight)).apply {
                marginStart = dp(8)
                marginEnd = dp(3)
            })
        }
        scroll.addView(row)
        val visible=android.graphics.Rect()
        val loadVisible=Runnable {
            if(scroll.isShown && scroll.getGlobalVisibleRect(visible)) {
                val cardBounds=android.graphics.Rect()
                val ready=pending.entries.filter { (card,_) ->
                    card.getGlobalVisibleRect(cardBounds) && android.graphics.Rect.intersects(visible,cardBounds)
                }.map { it.key }
                ready.forEach { card ->
                    val (image,url)=pending.remove(card) ?: return@forEach
                    ArtworkLoader.loadLogo(image,url,onReady={ image.visibility=View.VISIBLE },onExhausted={ image.visibility=View.INVISIBLE })
                }
            }
        }
        val listener=android.view.ViewTreeObserver.OnScrollChangedListener {
            scroll.removeCallbacks(loadVisible);scroll.postDelayed(loadVisible,120L)
        }
        val layoutListener=android.view.ViewTreeObserver.OnGlobalLayoutListener {
            scroll.removeCallbacks(loadVisible);scroll.postDelayed(loadVisible,120L)
        }
        scroll.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v:View) {
                v.viewTreeObserver.addOnScrollChangedListener(listener)
                v.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
                v.post(loadVisible)
            }
            override fun onViewDetachedFromWindow(v:View) {
                if(v.viewTreeObserver.isAlive) {
                    v.viewTreeObserver.removeOnScrollChangedListener(listener)
                    v.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
                }
                v.removeCallbacks(loadVisible)
                portraits.forEach { (card,pair) ->
                    val image=pair.first
                    ArtworkLoader.cancel(image,keepDisplayed=true)
                    // A cancelled in-flight image must be eligible again on reattach.
                    if(image.visibility!=View.VISIBLE || image.drawable==null) pending[card]=pair
                }
            }
        })
        return scroll
    }
}
