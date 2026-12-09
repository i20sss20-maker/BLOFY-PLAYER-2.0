package tv.blofy.player.ui.settings

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.StreamAppearance

/** Local, bilingual support page. No account data, URLs or logs are exported. */
class InfinityHelpActivity : AppCompatActivity() {
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun t(ar: String, en: String) = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) ar else en

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = resources.configuration.layoutDirection
            setPadding(dp(28),dp(20),dp(28),dp(24))
            background = StreamAppearance.background()
        }
        fun label(value: String, size: Float, heading: Boolean) = TextView(this).apply {
            text = value
            textSize = size
            typeface = BlofyTvDesign.preferredTypeface(this, heading)
            setTextColor(if (heading) BlofyTvDesign.TextPrimary else BlofyTvDesign.TextSecondary)
            gravity = Gravity.START
            setPadding(dp(12),dp(8),dp(12),dp(8))
        }
        fun button(value: String, action: () -> Unit) = Button(this).apply {
            text = value
            isAllCaps = false
            textSize = 18f
            setTextColor(BlofyTvDesign.TextPrimary)
            typeface = BlofyTvDesign.preferredTypeface(this,true)
            BlofyTvDesign.installTvFocus(this,16f,1.02f,false)
            setOnClickListener { action() }
        }
        val back = button(t("العودة إلى الإعدادات","Back to settings")) { finish() }
        page.addView(back,LinearLayout.LayoutParams(-2,dp(52)))
        page.addView(label(t("المساعدة والدعم الفني","Help & support"),28f,true))
        page.addView(label(t("حل مشكلات الاتصال والتشغيل والترجمة","Connection, playback and subtitle troubleshooting"),15f,false))
        val rows = listOf(
            t("لماذا لا تظهر المكتبة؟","Why is my library empty?") to t(
                "تأكد من اختيار اشتراكك الصحيح. إذا كانت القوائم تُحمّل، اترك التحميل يكتمل. لا تحذف اشتراكك لإعادة المحاولة.",
                "Check the selected subscription. If the catalog is loading, let it finish. Do not delete your subscription to retry."),
            t("الاتصال بالخادم","Server connection") to t(
                "تحقق من اتصال الجهاز بالإنترنت. إذا استمرت المشكلة جرّب الشبكة نفسها على جهاز آخر، أو تواصل مع مزود الاشتراك.",
                "Check the device's internet connection. If the problem persists, try the same network on another device or contact your subscription provider."),
            t("الصورة السوداء أو تقطع الصوت","Black screen or audio interruptions") to t(
                "قد لا يدعم جهازك ترميز الفيديو أو الصوت المستخدم. جرّب نسخة 4K أو 1080p متاحة من المحتوى نفسه، وراجع إعدادات الصوت في المشغل.",
                "Your device may not support the media codec. Try an available 4K or 1080p edition of the same title and check the player's audio settings."),
            t("الصوت والترجمة","Audio & subtitles") to t(
                "افتح خيارات الصوت والترجمة داخل المشغل واختر مسارًا متاحًا. لا تظهر مسارات غير موجودة في المصدر.",
                "Open audio and subtitle options in the player and choose an available track. Tracks absent from the source cannot be shown."),
            t("التنزيل والمشاهدة دون اتصال","Downloads & offline viewing") to t(
                "تتوفر التنزيلات للمحتوى والمصادر التي تسمح بها. تحقق من المساحة ومن صلاحية الاشتراك قبل التنزيل.",
                "Downloads are available only for supported sources and titles. Check storage and subscription validity before downloading.")
        )
        for ((title,body) in rows) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8),dp(8),dp(8),dp(8))
                background = BlofyTvDesign.elevatedSurface(dp(18).toFloat())
            }
            val answer = label(body,16f,false).apply { visibility = View.GONE }
            card.addView(button(title) { answer.visibility = if (answer.visibility == View.VISIBLE) View.GONE else View.VISIBLE },
                LinearLayout.LayoutParams(-1,dp(58)))
            card.addView(answer,LinearLayout.LayoutParams(-1,-2))
            page.addView(card,LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(12) })
        }
        page.addView(label("BLOFY INFINITY • " + tv.blofy.player.BuildConfig.VERSION_NAME,13f,false))
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(page) })
        back.requestFocus()
    }
}
