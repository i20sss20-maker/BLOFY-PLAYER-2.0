package tv.blofy.player.ui.details

import android.content.Intent
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import tv.blofy.player.BuildConfig
import tv.blofy.player.R
import tv.blofy.player.core.device.DeviceClass
import tv.blofy.player.ui.browser.ContentBrowserActivity
import tv.blofy.player.ui.catalog.PosterCatalogActivity
import tv.blofy.player.ui.library.DownloadsActivity
import tv.blofy.player.ui.library.LibraryActivity
import tv.blofy.player.ui.search.SearchActivity
import tv.blofy.player.ui.settings.SettingsActivity
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.CinemaStyle
import tv.blofy.player.ui.common.ContentScreenStyle

/** Touch screens keep the primary action outside the scrolling synopsis. */
internal class DetailsLayout(private val activity: AppCompatActivity) {
    val isTv = DeviceClass.isTv(activity)
    private val compactCinemaTv = activity.resources.configuration.screenWidthDp < 800
    private val cinemaTv = isTv && BuildConfig.CODE_ONLY_LOGIN && activity.resources.configuration.screenWidthDp >= 600
    private val railWidth = if (compactCinemaTv) 72 else 126
    private val arabicRail = activity.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    private val lowerSections = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = activity.resources.configuration.layoutDirection
        setPadding(dp(26),dp(8),dp(26),dp(28))
        setBackgroundColor(0xFF080A10.toInt())
    }
    private val shortTv = isTv && activity.resources.configuration.screenHeightDp <= 600
    private val stacked = !isTv && activity.resources.configuration.screenWidthDp < 600
    val root = FrameLayout(activity).apply { setBackgroundColor(CinemaStyle.Background) }
    val backdrop = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        alpha = .88f
        // Full-screen RenderEffect is expensive on many TV SoCs. Phones/tablets keep the
        // subtle blur; TV uses the cinematic tint/edge gradients below with zero extra GPU blur.
        if (!isTv && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val blur = dp(3).toFloat()
            setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP))
        }
    }
    val poster = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(CinemaStyle.Surface)
        }
        clipToOutline = true
    }
    val info = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.TOP or Gravity.END
        layoutDirection = activity.resources.configuration.layoutDirection
        setPadding(
            dp(if (shortTv) 14 else if (isTv) 22 else 14),
            dp(if (shortTv) 12 else if (isTv) 24 else 14),
            dp(if (shortTv) 14 else if (isTv) 22 else 14),
            dp(if (shortTv) 22 else if (isTv) 34 else 18)
        )
        background = ContentScreenStyle.detailsPanel(activity)
    }
    private val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val profileActions = LinearLayout(activity).apply {
        tag = "blofy_details_profile_actions"
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    init {
        if (cinemaTv) {
            buildCinemaTv()
        } else {
        root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
        // BLOFY tint: keep the artwork visible while tying every provider backdrop to the app identity.
        root.addView(View(activity).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0x592C1742.toInt(), 0x28160D22.toInt(), 0x4807050B.toInt())
            )
        }, FrameLayout.LayoutParams(-1, -1))
        val darkEdge = if (activity.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
            GradientDrawable.Orientation.RIGHT_LEFT
        } else {
            GradientDrawable.Orientation.LEFT_RIGHT
        }
        root.addView(View(activity).apply {
            background = GradientDrawable(
                if (stacked) GradientDrawable.Orientation.TOP_BOTTOM else darkEdge,
                intArrayOf(0xE907050B.toInt(), 0xC10B0712.toInt(), 0x64130A1C.toInt(), 0x1207050B)
            )
        }, FrameLayout.LayoutParams(-1, -1))
        root.addView(View(activity).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(0xF707050B.toInt(), 0xB307050B.toInt(), 0x3307050B.toInt(), 0x0007050B)
            )
        }, FrameLayout.LayoutParams(-1, -1))
        val body = LinearLayout(activity).apply {
            orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            layoutDirection = activity.resources.configuration.layoutDirection
            gravity = if (isTv) Gravity.CENTER_VERTICAL else Gravity.TOP
            setPadding(
                dp(if (shortTv) 28 else if (isTv) 48 else 20),
                dp(if (shortTv) 14 else if (isTv) 24 else 16),
                dp(if (shortTv) 28 else if (isTv) 48 else 20),
                dp(if (shortTv) 14 else if (isTv) 24 else 16)
            )
        }
        val posterHeight = when {
            shortTv -> (activity.resources.configuration.screenHeightDp * .66f).toInt().coerceIn(230, 360)
            isTv -> (activity.resources.configuration.screenHeightDp * .72f).toInt().coerceIn(260, 500)
            stacked -> 188
            else -> 210
        }
        val posterWidth = if (isTv) posterHeight * 2 / 3 else if (stacked) 128 else 142
        val card = FrameLayout(activity).apply {
            setPadding(dp(2), dp(2), dp(2), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(0x35110B18)
                setStroke(dp(1), 0x52FFFFFF)
            }
            elevation = dp(3).toFloat()
            addView(poster, FrameLayout.LayoutParams(-1, -1))
        }
        body.addView(card, LinearLayout.LayoutParams(dp(posterWidth), dp(posterHeight)).apply {
            gravity = if (stacked) Gravity.CENTER_HORIZONTAL else if (isTv) Gravity.CENTER_VERTICAL else Gravity.TOP
            marginEnd = if (stacked) 0 else dp(if (isTv) 34 else 18)
            bottomMargin = if (stacked) dp(12) else 0
        })
        if (isTv) {
            val scroll = scrollView().apply {
                addView(info, FrameLayout.LayoutParams(-1, -2))
                doOnLayout { info.minimumHeight = height }
            }
            body.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
            root.addView(body, FrameLayout.LayoutParams(-1, -1))
        } else {
            body.addView(info, if (stacked) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0, -2, 1f))
            val scroll = scrollView().apply { addView(body, FrameLayout.LayoutParams(-1, -2)) }
            content.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(content, FrameLayout.LayoutParams(-1, -1))
            WindowCompat.setDecorFitsSystemWindows(activity.window, false)
            ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
                val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
        }
        activity.setContentView(root)
        // Keep the profile-action host discoverable from the first lifecycle resume. Details data
        // can arrive asynchronously; attachActions later moves this same host into the action row.
        root.addView(profileActions, FrameLayout.LayoutParams(0, 0))
        ViewCompat.requestApplyInsets(content)
    }

    /** The wide TV hero follows the approved mockup: artwork on the right,
     * readable details on the left, and full-width scrollable sections below. */
    private fun buildCinemaTv() {
        root.setBackgroundColor(0xFF080A10.toInt())
        val shell = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        if (!arabicRail) shell.addView(cinemaRail(),LinearLayout.LayoutParams(dp(railWidth),-1))
        val page = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val hero = FrameLayout(activity).apply {
            minimumHeight = dp((activity.resources.configuration.screenHeightDp * .61f).toInt().coerceIn(340,560))
            setBackgroundColor(0xFF080A10.toInt())
        }
        // Poster is a fallback under the landscape art, not a second floating panel.
        val fallbackWidth = ((activity.resources.configuration.screenWidthDp-railWidth)*.39f).toInt()
        hero.addView(poster,FrameLayout.LayoutParams(dp(fallbackWidth),-1,Gravity.RIGHT or Gravity.TOP))
        backdrop.alpha = 1f
        hero.addView(backdrop,FrameLayout.LayoutParams(-1,-1))
        hero.addView(View(activity).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF080A10.toInt(),0xF0080A10.toInt(),0xA0080A10.toInt(),0x18080A10,0x00080A10))
        },FrameLayout.LayoutParams(-1,-1))
        hero.addView(View(activity).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(0xFF080A10.toInt(),0xE8080A10.toInt(),0x50080A10,0x00080A10))
        },FrameLayout.LayoutParams(-1,-1))
        val foreground = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.TOP
        }
        info.background = null
        info.setPadding(dp(if (compactCinemaTv) 14 else 26),dp(20),dp(10),dp(14))
        val infoWeight = if (compactCinemaTv) 72f else 57f
        foreground.addView(info,LinearLayout.LayoutParams(0,-2,infoWeight))
        foreground.addView(View(activity),LinearLayout.LayoutParams(0,1,100f-infoWeight))
        hero.addView(foreground,FrameLayout.LayoutParams(-1,-2))
        page.addView(hero,LinearLayout.LayoutParams(-1,-2))
        page.addView(lowerSections,LinearLayout.LayoutParams(-1,-2))
        shell.addView(scrollView().apply { addView(page,FrameLayout.LayoutParams(-1,-2)) },LinearLayout.LayoutParams(0,-1,1f))
        if (arabicRail) shell.addView(cinemaRail(),LinearLayout.LayoutParams(dp(railWidth),-1))
        root.addView(shell,FrameLayout.LayoutParams(-1,-1))
    }

    private fun cinemaRail(): View {
        val rail = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setPadding(dp(8),dp(16),dp(8),dp(12))
            setBackgroundColor(0xFF0C1018.toInt())
        }
        rail.addView(ImageView(activity).apply {
            setImageResource(R.drawable.stream_logo)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = "BLOFY"
        },LinearLayout.LayoutParams(-1,dp(42)).apply { bottomMargin=dp(10) })
        fun link(icon: Int,label: Int,intent: Intent,selected: Boolean=false) {
            val button=LinearLayout(activity).apply {
                orientation=if(compactCinemaTv) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                layoutDirection=activity.resources.configuration.layoutDirection
                gravity=if(compactCinemaTv) Gravity.CENTER else Gravity.CENTER_VERTICAL or Gravity.START
                isFocusable=true
                isClickable=true
                contentDescription=activity.getString(label)
                setPadding(dp(8),dp(5),dp(8),dp(5))
                fun style(focused: Boolean) {
                    background=GradientDrawable().apply {
                        cornerRadius=dp(12).toFloat()
                        setColor(if (focused) 0xFF23394A.toInt() else if(selected) 0xFF14282E.toInt() else Color.TRANSPARENT)
                        if(focused) setStroke(dp(2),0xFF65E3D3.toInt())
                        else if(selected) setStroke(dp(1),0xFF287D79.toInt())
                    }
                }
                style(false)
                setOnFocusChangeListener { _,focused -> style(focused) }
                setOnClickListener { activity.startActivity(intent) }
                addView(ImageView(activity).apply {
                    setImageResource(icon)
                    imageTintList=android.content.res.ColorStateList.valueOf(if(selected) 0xFF65E3D3.toInt() else 0xFFE0E6EF.toInt())
                    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },LinearLayout.LayoutParams(dp(22),dp(22)).apply { if(!compactCinemaTv) marginEnd=dp(7) })
                addView(TextView(activity).apply {
                    text=activity.getString(label)
                    textSize=if(compactCinemaTv) 10f else 11.5f
                    setTextColor(if(selected) 0xFF65E3D3.toInt() else 0xFFE0E6EF.toInt())
                    gravity=if(compactCinemaTv) Gravity.CENTER else Gravity.START
                    maxLines=2
                },if(compactCinemaTv) LinearLayout.LayoutParams(-1,-2) else LinearLayout.LayoutParams(0,-2,1f))
            }
            rail.addView(button,LinearLayout.LayoutParams(-1,dp(if(compactCinemaTv) 51 else 45)).apply {bottomMargin=dp(5)})
        }
        link(R.drawable.cinema_search,R.string.home_search,Intent(activity,SearchActivity::class.java))
        link(R.drawable.cinema_movies,R.string.home_movies,Intent(activity,PosterCatalogActivity::class.java)
            .putExtra(PosterCatalogActivity.EXTRA_KIND,"movie"),activity is MovieDetailsActivity)
        link(R.drawable.cinema_series,R.string.home_series,Intent(activity,PosterCatalogActivity::class.java)
            .putExtra(PosterCatalogActivity.EXTRA_KIND,"series"),activity is SeriesDetailsActivity)
        link(R.drawable.cinema_live,R.string.home_live,Intent(activity,ContentBrowserActivity::class.java)
            .putExtra(ContentBrowserActivity.EXTRA_KIND,"live"))
        link(R.drawable.cinema_download_arrow,R.string.stream_library_title,Intent(activity,DownloadsActivity::class.java))
        link(R.drawable.cinema_favorite,R.string.home_favorites,Intent(activity,LibraryActivity::class.java)
            .putExtra(LibraryActivity.EXTRA_MODE,LibraryActivity.MODE_FAVORITES))
        link(R.drawable.cinema_settings,R.string.home_settings,Intent(activity,SettingsActivity::class.java))
        return ScrollView(activity).apply {
            isVerticalScrollBarEnabled=false
            isFillViewport=true
            addView(rail,FrameLayout.LayoutParams(-1,-2))
        }
    }

    fun addLowerSection(view: View, params: LinearLayout.LayoutParams) {
        (if(cinemaTv) lowerSections else info).addView(view,params)
    }

    fun attachActions(row: LinearLayout) {
        if (isTv) {
            (profileActions.parent as? android.view.ViewGroup)?.removeView(profileActions)
            row.addView(profileActions, LinearLayout.LayoutParams(-2, dp(CinemaStyle.ActionHeight)).apply {
                marginStart = dp(8)
            })
            info.addView(CinemaStyle.actionStrip(activity, row))
            return
        }
        val primary = row.getChildAt(0)
        row.removeView(primary)
        root.removeView(profileActions)
        row.addView(profileActions, LinearLayout.LayoutParams(-2, dp(48)))
        val dock = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = activity.resources.configuration.layoutDirection
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setBackgroundColor(CinemaStyle.Background)
        }
        dock.addView(primary, LinearLayout.LayoutParams(dp(148), dp(48)).apply { marginEnd = dp(8) })
        for (index in 0 until row.childCount) {
            row.getChildAt(index).layoutParams = (row.getChildAt(index).layoutParams as LinearLayout.LayoutParams).apply { height = dp(48) }
        }
        dock.addView(CinemaStyle.actionStrip(activity, row).apply {
            isHorizontalScrollBarEnabled = true
        }, LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(dock, LinearLayout.LayoutParams(-1, -2))
    }

    fun logoParams() = LinearLayout.LayoutParams(
        if (isTv) dp(if (shortTv) 320 else 390) else -1,
        dp(if (shortTv) 64 else if (isTv) 86 else 64)
    ).apply {
        gravity = Gravity.END
        topMargin = dp(4)
    }

    private fun scrollView() = ScrollView(activity).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        clipToPadding = false
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}
