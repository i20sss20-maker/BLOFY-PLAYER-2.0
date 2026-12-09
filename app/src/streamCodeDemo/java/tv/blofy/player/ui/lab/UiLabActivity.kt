package tv.blofy.player.ui.lab

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import tv.blofy.player.core.identity.StreamCodeSession
import tv.blofy.player.core.identity.NativeExternalCatalogSession
import tv.blofy.player.core.identity.LocalM3uSession
import tv.blofy.player.ui.home.HomeActivity
import tv.blofy.player.ui.login.SplashActivity
import tv.blofy.player.ui.browser.ContentBrowserActivity
import tv.blofy.player.ui.catalog.PosterCatalogActivity
import tv.blofy.player.ui.catalog.SmartCollectionsActivity
import tv.blofy.player.ui.search.SearchActivity
import tv.blofy.player.ui.search.AiChatActivity
import tv.blofy.player.ui.library.DownloadsActivity
import tv.blofy.player.ui.settings.SettingsActivity

/** QA-only screen launcher. No incoming intent data, demo credentials or auth bypass. */
class UiLabActivity : AppCompatActivity() {
    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
    private val hasLocalSession: Boolean
        get() = StreamCodeSession.isClaimed(this) ||
            NativeExternalCatalogSession.hasStaged(this) || LocalM3uSession.hint(this) != null
    private lateinit var status: TextView
    private var lastSelected = 0
    private val buttons = mutableListOf<Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lastSelected = savedInstanceState?.getInt("selected") ?: 0
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(Color.rgb(15, 13, 24))
            setPadding(dp(24), dp(20), dp(24), dp(20))
        }
        root.addView(TextView(this).apply {
            text = "BLOFY UI LAB • V1"
            textSize = 26f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        })
        status = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.rgb(192, 181, 221))
            setPadding(0, dp(8), 0, dp(12))
        }
        root.addView(status)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(rows)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        fun entry(label: String, requiresSession: Boolean = true, route: () -> Intent) {
            val index = buttons.size
            val b = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 18f
                isFocusable = true
                id = View.generateViewId()
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
                    intArrayOf(Color.rgb(108, 65, 202), Color.rgb(38, 31, 54)))
                setOnFocusChangeListener { _, focused -> if (focused) lastSelected = index }
                setOnClickListener {
                    lastSelected = index
                    startActivity(if (requiresSession && !hasLocalSession)
                        Intent(this@UiLabActivity, SplashActivity::class.java) else route())
                }
            }
            rows.addView(b, LinearLayout.LayoutParams(-1, dp(58)).apply { bottomMargin = dp(8) })
            buttons.add(b)
        }
        entry("الدخول / تشغيل التطبيق", false) { Intent(this, SplashActivity::class.java) }
        entry("الرئيسية") { Intent(this, HomeActivity::class.java) }
        entry("البث المباشر") { Intent(this, ContentBrowserActivity::class.java).putExtra(ContentBrowserActivity.EXTRA_KIND, "live") }
        entry("الأفلام • ثم اختر فيلمًا لاختبار التفاصيل") { Intent(this, PosterCatalogActivity::class.java).putExtra(PosterCatalogActivity.EXTRA_KIND, "movie") }
        entry("المسلسلات • ثم اختر مسلسلًا لاختبار الحلقات") { Intent(this, PosterCatalogActivity::class.java).putExtra(PosterCatalogActivity.EXTRA_KIND, "series") }
        entry("المختارات") { Intent(this, SmartCollectionsActivity::class.java).putExtra(SmartCollectionsActivity.EXTRA_MODE, SmartCollectionsActivity.MODE_TOP_RATED) }
        entry("البحث") { Intent(this, SearchActivity::class.java) }
        entry("المساعد الذكي") { Intent(this, AiChatActivity::class.java) }
        entry("التنزيلات") { Intent(this, DownloadsActivity::class.java) }
        entry("الإعدادات") { Intent(this, SettingsActivity::class.java) }
        buttons.forEachIndexed { i, b ->
            if (i > 0) b.nextFocusUpId = buttons[i - 1].id
            if (i < buttons.lastIndex) b.nextFocusDownId = buttons[i + 1].id
        }
        setContentView(root)
        buttons.getOrNull(lastSelected)?.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        status.text = if (hasLocalSession) "نسخة اختبار مستقلة • الشاشات الحالية والبيانات الحقيقية"
            else "سجّل الدخول عبر المسار المعتاد أولًا • لا يتم تجاوز الاشتراك"
        buttons.getOrNull(lastSelected)?.requestFocus()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("selected", lastSelected)
        super.onSaveInstanceState(outState)
    }
}
