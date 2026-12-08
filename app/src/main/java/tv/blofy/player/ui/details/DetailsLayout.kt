package tv.blofy.player.ui.details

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
import tv.blofy.player.core.device.DeviceClass
import tv.blofy.player.ui.common.CinemaStyle
import tv.blofy.player.ui.common.ContentScreenStyle

/** Touch screens keep the primary action outside the scrolling synopsis. */
internal class DetailsLayout(private val activity: AppCompatActivity) {
    val isTv = DeviceClass.isTv(activity)
    private val compactCinemaTv = activity.resources.configuration.screenWidthDp < 800
    private val cinemaTv = isTv && BuildConfig.CODE_ONLY_LOGIN && activity.resources.configuration.screenWidthDp >= 600
    private val rtl = activity.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    private var previewColumn:LinearLayout?=null
    private var heroArtworkReady=false
    private var foregroundPreviewVisible=false
    val backgroundPreview:FrameLayout? = if(cinemaTv) FrameLayout(activity).apply {
        isFocusable=false;isClickable=false
        descendantFocusability=android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
    } else null
    private val lowerSections = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = activity.resources.configuration.layoutDirection
        setPadding(dp(26),dp(0),dp(26),dp(24))
        setBackgroundColor(tv.blofy.player.ui.common.StreamAppearance.detailBase)
    }
    private val shortTv = isTv && activity.resources.configuration.screenHeightDp <= 600
    private val stacked = !isTv && activity.resources.configuration.screenWidthDp < 600
    val root = FrameLayout(activity).apply { setBackgroundColor(CinemaStyle.Background) }
    val backdrop = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        alpha = .88f
        // Full-screen RenderEffect is expensive on many TV SoCs. Phones/tablets keep the
        // subtle blur; TV uses the cinematic tint/edge gradients below with zero extra GPU blur.
        if (!isTv && !tv.blofy.player.ui.common.StreamAppearance.lite && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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

    /** Full-screen details, without global navigation. Mirror the artwork and text
     * for Arabic and keep all cast/related sections at full width. */
    private fun buildCinemaTv() {
        root.setBackgroundColor(tv.blofy.player.ui.common.StreamAppearance.detailBase)
        val page = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val hero = FrameLayout(activity).apply {
            minimumHeight = dp((activity.resources.configuration.screenHeightDp * .48f).toInt().coerceIn(250,380))
            setBackgroundColor(tv.blofy.player.ui.common.StreamAppearance.detailBase)
        }
        // Full-bleed viewport backdrop, independent of the height of the scrolling hero.
        // CENTER_CROP eliminates the vertical bars from FIT_CENTER and does not stretch artwork.
        val base=tv.blofy.player.ui.common.StreamAppearance.detailBase
        hero.setBackgroundColor(Color.TRANSPARENT)
        lowerSections.setBackgroundColor((base and 0x00FFFFFF) or 0xDC000000.toInt())
        backdrop.scaleType=ImageView.ScaleType.CENTER_CROP
        backdrop.alpha=1f
        backgroundPreview?.let { root.addView(it,FrameLayout.LayoutParams(-1,-1)) }
        root.addView(backdrop,FrameLayout.LayoutParams(-1,-1))
        root.addView(View(activity).apply {
            background=GradientDrawable(
                if(rtl) GradientDrawable.Orientation.RIGHT_LEFT else GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xE9090810.toInt(),0xBB090810.toInt(),0x49090810,0x08090810))
        },FrameLayout.LayoutParams(-1,-1))
        root.addView(View(activity).apply {
            background=GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(base,0x85090810.toInt(),0x05090810))
        },FrameLayout.LayoutParams(-1,-1))
        val posterHeight=(activity.resources.configuration.screenHeightDp*.39f).toInt().coerceIn(150,260)
        poster.scaleType=ImageView.ScaleType.CENTER_CROP
        poster.background=GradientDrawable().apply {cornerRadius=dp(10).toFloat();setColor(0xFF17121F.toInt())}
        poster.clipToOutline=true
        poster.visibility=View.INVISIBLE
        hero.addView(poster,FrameLayout.LayoutParams(dp(posterHeight*2/3),dp(posterHeight),
            (if(rtl) Gravity.LEFT else Gravity.RIGHT) or Gravity.TOP).apply {
            topMargin=dp(24)
            if(rtl) leftMargin=dp(30) else rightMargin=dp(30)
        })
        val foreground = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.TOP
        }
        info.background = null
        info.setPaddingRelative(dp(if (compactCinemaTv) 18 else 24),dp(12),dp(16),dp(6))
        val infoWeight = if (compactCinemaTv) 68f else 55f
        foreground.addView(info,LinearLayout.LayoutParams(0,-2,infoWeight))
        if(tv.blofy.player.ui.common.StreamAppearance.cinema) {
            previewColumn=LinearLayout(activity).apply {
                orientation=LinearLayout.VERTICAL
                setPadding(dp(12),dp(24),dp(24),dp(8))
                visibility=View.VISIBLE
            }
            foreground.addView(previewColumn,LinearLayout.LayoutParams(0,-2,100f-infoWeight))
        } else foreground.addView(View(activity),LinearLayout.LayoutParams(0,1,100f-infoWeight))
        hero.addView(foreground,FrameLayout.LayoutParams(-1,-2))
        page.addView(hero,LinearLayout.LayoutParams(-1,-2))
        page.addView(lowerSections,LinearLayout.LayoutParams(-1,-2))
        root.addView(scrollView().apply { addView(page,FrameLayout.LayoutParams(-1,-2)) },FrameLayout.LayoutParams(-1,-1))
    }

    fun addLowerSection(view: View, params: LinearLayout.LayoutParams) {
        (if(cinemaTv) lowerSections else info).addView(view,params)
    }

    fun addPreviewSection(host:LinearLayout):Boolean {
        val column=previewColumn
        if(column==null) {addLowerSection(host,LinearLayout.LayoutParams(-1,-2));return false}
        column.addView(host,LinearLayout.LayoutParams(-1,-2))
        return true
    }

    fun loadHeroArtwork(official:String?,backdrops:List<String?>,posters:List<String?>) {
        if (!cinemaTv) {
            tv.blofy.player.ui.catalog.ArtworkLoader.loadVerifiedBackdrop(backdrop,official,backdrops)
            tv.blofy.player.ui.catalog.ArtworkLoader.loadPriority(poster,posters)
            return
        }
        // Keep a real portrait visible if a landscape image has not arrived.
        // A missing or failed backdrop must not leave half of the TV black.
        tv.blofy.player.ui.catalog.ArtworkLoader.load(poster,posters) {
            if (!heroArtworkReady) poster.visibility=View.INVISIBLE
        }
        if (!heroArtworkReady) poster.visibility=if(foregroundPreviewVisible) View.INVISIBLE else View.VISIBLE
        tv.blofy.player.ui.catalog.ArtworkLoader.loadVerifiedBackdrop(backdrop,official,backdrops,
            onReady={heroArtworkReady=true;poster.visibility=View.INVISIBLE},
            onExhausted={
                heroArtworkReady=backdrop.drawable is android.graphics.drawable.BitmapDrawable
                poster.visibility=if(heroArtworkReady || foregroundPreviewVisible) View.INVISIBLE else View.VISIBLE
            })
    }

    fun previewAvailable(visible:Boolean) {
        foregroundPreviewVisible=visible
        if(cinemaTv) poster.visibility=if(visible || heroArtworkReady) View.INVISIBLE else View.VISIBLE
        else if(previewColumn!=null)poster.visibility=if(visible) View.INVISIBLE else View.VISIBLE
    }

    fun attachActions(row: LinearLayout) {
        if (isTv) {
            (profileActions.parent as? android.view.ViewGroup)?.removeView(profileActions)
            row.addView(profileActions, LinearLayout.LayoutParams(-2, dp(CinemaStyle.ActionHeight)).apply {
                marginStart = dp(8)
            })
            val strip=CinemaStyle.actionStrip(activity,row)
            val story=info.findViewWithTag<View>("blofy_story_heading")
            val index=if(story?.parent==info) info.indexOfChild(story) else info.childCount
            info.addView(strip,index,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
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
        dock.addView(primary, LinearLayout.LayoutParams(dp(if(tv.blofy.player.BuildConfig.CODE_ONLY_LOGIN) 54 else 148), dp(48)).apply { marginEnd = dp(8) })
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
        dp(if (shortTv) 48 else if (isTv) 62 else 52)
    ).apply {
        gravity = Gravity.START
        topMargin = dp(3)
    }

    private fun scrollView() = ScrollView(activity).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        clipToPadding = false
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}
