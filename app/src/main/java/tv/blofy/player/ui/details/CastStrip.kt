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
                background = ContentScreenStyle.softSurface(context, false, 16)
                elevation = dp(2).toFloat()
                setOnFocusChangeListener { view, focused ->
                    view.animate().cancel()
                    view.background = ContentScreenStyle.softSurface(context, focused, 16)
                    val targetScale = if (focused) TvUiTuning.focusScale(view.context, 1.018f) else 1f
                    view.animate()
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .translationZ(if (focused) TvUiTuning.focusElevation(view.context, dp(7).toFloat()) else 0f)
                        .alpha(if (focused) 1f else .96f)
                        .setDuration(TvUiTuning.focusDuration(view.context, focused))
                        .start()
                }
                setOnClickListener {
                    context.startActivity(Intent(context, PersonDetailsActivity::class.java).apply {
                        putExtra(PersonDetailsActivity.EXTRA_NAME, person.name)
                        putExtra(PersonDetailsActivity.EXTRA_PROFILE, person.profileUrl)
                    })
                }
            }
            val image = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageResource(R.drawable.blofy_logo)
                background = GradientDrawable().apply {
                    cornerRadius = dp(13).toFloat()
                    setColor(BlofyTvDesign.Surface)
                    setStroke(dp(1), BlofyTvDesign.Divider)
                }
                clipToOutline = true
            }
            val portrait = FrameLayout(context).apply {
                background = ContentScreenStyle.softSurface(context, false, 13)
                addView(TextView(context).apply {
                    text = person.name.trim().take(1).uppercase()
                    textSize = 21f
                    typeface = BlofyTvDesign.HeadingTypeface
                    setTextColor(BlofyTvDesign.PurpleSoft)
                    gravity = Gravity.CENTER
                }, FrameLayout.LayoutParams(-1, -1))
                if (!person.profileUrl.isNullOrBlank()) addView(image, FrameLayout.LayoutParams(-1, -1))
            }
            card.addView(portrait, LinearLayout.LayoutParams(dp(90), dp(100)))
            person.profileUrl?.let { ArtworkLoader.load(image, it) }
            card.addView(TextView(context).apply {
                text = person.name
                textSize = 11.7f
                typeface = BlofyTvDesign.LabelTypeface
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                includeFontPadding = false
            }, LinearLayout.LayoutParams(dp(108), dp(32)).apply { topMargin = dp(4) })
            card.addView(TextView(context).apply {
                text = person.character.orEmpty()
                textSize = 9.6f
                typeface = BlofyTvDesign.MediumTypeface
                setTextColor(BlofyTvDesign.TextMuted)
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                includeFontPadding = false
                visibility = if (person.character.isNullOrBlank()) View.GONE else View.VISIBLE
            }, LinearLayout.LayoutParams(dp(108), dp(26)))
            row.addView(card, LinearLayout.LayoutParams(dp(118), dp(176)).apply {
                marginStart = dp(8)
                marginEnd = dp(3)
            })
        }
        scroll.addView(row)
        return scroll
    }
}
