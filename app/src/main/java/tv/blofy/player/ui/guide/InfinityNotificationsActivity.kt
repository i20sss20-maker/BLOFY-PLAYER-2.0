package tv.blofy.player.ui.guide

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.blofy.player.core.profile.ProfileStore
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.StreamAppearance
import java.text.DateFormat
import java.util.Date

/** Actual local notifications, not Stitch's sample notification feed. */
class InfinityNotificationsActivity : AppCompatActivity() {
    private lateinit var rows: LinearLayout
    private lateinit var markAll: Button
    private var refresh: Job? = null
    private var navigation: Job? = null
    private var unreadOnly = false
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun t(ar: String,en: String) = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) ar else en
    private fun textLabel(value: String,size: Float,bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size
        typeface = BlofyTvDesign.preferredTypeface(this,bold)
        setTextColor(if (bold) BlofyTvDesign.TextPrimary else BlofyTvDesign.TextSecondary)
        gravity = Gravity.START
        setPadding(dp(12),dp(8),dp(12),dp(8))
    }
    private fun action(value: String,callback: () -> Unit) = Button(this).apply {
        text = value; isAllCaps = false; textSize = 16f
        setTextColor(BlofyTvDesign.TextPrimary)
        BlofyTvDesign.installTvFocus(this,16f,1.02f,false)
        setOnClickListener { callback() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = resources.configuration.layoutDirection
            setPadding(dp(28),dp(20),dp(28),dp(20))
            background = StreamAppearance.background()
        }
        page.addView(action(t("رجوع","Back")) { finish() },LinearLayout.LayoutParams(-2,dp(52)))
        page.addView(textLabel(t("مركز الإشعارات","Notification center"),28f,true))
        page.addView(textLabel(t("تذكيرات دليل البرامج لهذا الاشتراك والملف الشخصي فقط","Programme reminders for this subscription and profile only"),15f))
        val toolbar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        toolbar.addView(action(t("الكل","All")) { unreadOnly=false; load() },LinearLayout.LayoutParams(0,dp(52),1f))
        toolbar.addView(action(t("غير مقروء","Unread")) { unreadOnly=true; load() },LinearLayout.LayoutParams(0,dp(52),1f))
        markAll = action(t("تحديد الكل كمقروء","Mark all read")) {}
        markAll.isEnabled = false
        toolbar.addView(markAll,LinearLayout.LayoutParams(0,dp(52),1f))
        page.addView(toolbar)
        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(ScrollView(this).apply { addView(rows); isFillViewport = true },
            LinearLayout.LayoutParams(-1,0,1f))
        setContentView(page)
    }

    override fun onResume() { super.onResume(); load() }
    override fun onPause() { refresh?.cancel(); navigation?.cancel(); super.onPause() }

    private fun load() {
        refresh?.cancel()
        rows.removeAllViews()
        markAll.isEnabled = false
        rows.addView(textLabel(t("جاري التحميل…","Loading…"),16f))
        refresh = lifecycleScope.launch {
            val result = try {
                withTimeoutOrNull(5_000L) { withContext(Dispatchers.IO) {
                    val context = applicationContext
                    val dao = BlofyDatabase.get(context).dao()
                    val owner = dao.activeProviderId() ?: return@withContext null
                    val profile = ProfileStore.active(context)
                    if (profile.kids) return@withContext null
                    val hidden = dao.categorySnapshot(owner,"live").filter { it.hidden }.map { it.remoteId }.toSet()
                    val visible = InfinityReminderInbox.list(context,owner,profile.id).mapNotNull { entry ->
                        val channel = dao.streamByIdentity(owner,"live",entry.stream)
                        if (channel == null || channel.locked || channel.categoryId in hidden) null
                        else entry to channel.categoryId
                    }
                    Triple(owner,profile.id,visible)
                } }
            } catch (c: CancellationException) { throw c } catch (_: Exception) { null }
            rows.removeAllViews()
            if (result == null) {
                rows.addView(textLabel(t("الإشعارات غير متاحة حاليًا","Notifications unavailable"),16f))
                return@launch
            }
            val (owner,profile,items) = result
            markAll.isEnabled = items.any { !it.first.read }
            markAll.setOnClickListener {
                InfinityReminderInbox.markRead(applicationContext,owner,profile,items.map { it.first.id }.toSet())
                load()
            }
            val display = items.filter { !unreadOnly || !it.first.read }
            if (display.isEmpty()) rows.addView(textLabel(t("لا توجد إشعارات هنا حتى الآن","No notifications here yet"),17f))
            display.forEach { (entry,category) ->
                val title = (if (entry.read) "" else "● ") + entry.title
                val whenText = DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(Date(entry.at))
                val card = LinearLayout(this@InfinityNotificationsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(6),dp(6),dp(6),dp(6))
                    background = BlofyTvDesign.elevatedSurface(dp(18).toFloat())
                }
                card.addView(action(title) {
                    if (navigation?.isActive == true) return@action
                    navigation = lifecycleScope.launch {
                        val allowed = try {
                            withTimeoutOrNull(3_000L) { withContext(Dispatchers.IO) {
                                val dao = BlofyDatabase.get(applicationContext).dao()
                                val active = ProfileStore.active(applicationContext)
                                val stream = dao.streamByIdentity(owner,"live",entry.stream)
                                dao.activeProviderId()==owner && active.id==profile && !active.kids && stream!=null && !stream.locked &&
                                    dao.categorySnapshot(owner,"live").none { it.hidden && it.remoteId == stream.categoryId }
                            } } == true
                        } catch (c: CancellationException) { throw c } catch (_: Exception) { false }
                        if (allowed && !isFinishing && !isDestroyed) {
                            InfinityReminderInbox.markRead(applicationContext,owner,profile,setOf(entry.id))
                            startActivity(Intent(this@InfinityNotificationsActivity,LiveGuideActivity::class.java).apply {
                                putExtra(LiveGuideActivity.EXTRA_STREAM_ID,entry.stream)
                                category?.let { putExtra(LiveGuideActivity.EXTRA_CATEGORY_ID,it) }
                            })
                        } else load()
                    }
                },LinearLayout.LayoutParams(-1,dp(64)))
                card.addView(textLabel(entry.channel + " • " + whenText,14f))
                rows.addView(card,LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(10) })
            }
        }
    }
}
