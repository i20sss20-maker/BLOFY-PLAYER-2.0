package tv.blofy.player.ui.guide

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import tv.blofy.player.BuildConfig
import tv.blofy.player.R
import tv.blofy.player.core.identity.PortalPlaylistClient
import tv.blofy.player.core.playback.ContentUrlResolver
import tv.blofy.player.core.provider.LiveFormat
import tv.blofy.player.core.provider.PlayerPreference
import tv.blofy.player.core.provider.ProviderKind
import tv.blofy.player.core.provider.ProviderProfile
import tv.blofy.player.core.provider.TransportPreference
import tv.blofy.player.data.PlaylistManager
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.CategoryEntity
import tv.blofy.player.data.local.EpgEntity
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.ui.catalog.ArtworkLoader
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.CinemaStyle
import tv.blofy.player.ui.common.DeviceLocalTime
import tv.blofy.player.ui.common.FocusTextAdapter
import tv.blofy.player.ui.player.PlayerActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Fast local TV guide. Channel/category navigation reads the cached Room catalog only;
 * a short EPG refresh is requested only for the focused channel when needed.
 */
class LiveGuideActivity : AppCompatActivity() {
    private lateinit var provider: ProviderEntity
    private lateinit var categoryList: RecyclerView
    private lateinit var channelList: RecyclerView
    private lateinit var categoryAdapter: FocusTextAdapter<CategoryEntity>
    private lateinit var channelAdapter: GuideChannelAdapter
    private lateinit var guideTitle: TextView
    private lateinit var guideMeta: TextView
    private lateinit var nowTitle: TextView
    private lateinit var nowTime: TextView
    private lateinit var nowDescription: TextView
    private lateinit var nextTitle: TextView
    private lateinit var reminderButton: Button
    private lateinit var progress: ProgressBar
    private lateinit var countView: TextView
    private var fullSchedule: LinearLayout? = null

    private var selectedCategoryId: String? = null
    private var categoryRows: List<CategoryEntity> = emptyList()
    private var channelRows: List<StreamEntity> = emptyList()
    private var categoryJob: Job? = null
    private var guideJob: Job? = null
    private var epgRefreshJob: Job? = null
    private var selectedStream: StreamEntity? = null
    private var nextProgram: EpgEntity? = null
    private var pendingReminder: Pair<StreamEntity, EpgEntity>? = null
    private val dao by lazy { BlofyDatabase.get(applicationContext).dao() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        bindAdapters()
        loadInitialData()
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = resources.configuration.layoutDirection
            setPadding(dp(28), dp(20), dp(28), dp(24))
            background = AppCompatResources.getDrawable(this@LiveGuideActivity, R.drawable.blofy_home_background)
            clipChildren = false
            clipToPadding = false
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = resources.configuration.layoutDirection
            gravity = Gravity.CENTER_VERTICAL
        }
        val headerCopy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            addView(TextView(this@LiveGuideActivity).apply {
                text = getString(R.string.brand_live_guide)
                textSize = 11.5f
                letterSpacing = .13f
                typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
                setTextColor(BlofyTvDesign.PurpleBright)
                gravity = Gravity.START
            })
            addView(TextView(this@LiveGuideActivity).apply {
                text = getString(R.string.guide_title)
                textSize = 29f
                typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
                setTextColor(Color.WHITE)
                gravity = Gravity.START
                includeFontPadding = false
            })
        }
        header.addView(headerCopy, LinearLayout.LayoutParams(0, dp(66), 1f))
        countView = TextView(this).apply {
            text = getString(R.string.guide_loading)
            textSize = 12.5f
            typeface = BlofyTvDesign.preferredTypeface(this)
            setTextColor(BlofyTvDesign.PurpleSoft)
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            background = badgeBackground()
        }
        header.addView(countView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)))
        root.addView(header)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            clipChildren = false
            clipToPadding = false
        }

        categoryList = RecyclerView(this).apply {
            layoutDirection = resources.configuration.layoutDirection
            layoutManager = LinearLayoutManager(this@LiveGuideActivity)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = panelBackground()
            itemAnimator = null
            setHasFixedSize(true)
            setItemViewCacheSize(18)
            clipChildren = false
            clipToPadding = false
        }
        body.addView(categoryList, LinearLayout.LayoutParams(dp(245), ViewGroup.LayoutParams.MATCH_PARENT).apply { marginEnd = dp(18) })

        channelList = RecyclerView(this).apply {
            layoutDirection = resources.configuration.layoutDirection
            layoutManager = LinearLayoutManager(this@LiveGuideActivity)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = panelBackground()
            itemAnimator = null
            setHasFixedSize(true)
            setItemViewCacheSize(24)
            recycledViewPool.setMaxRecycledViews(0, 30)
            clipChildren = false
            clipToPadding = false
        }
        body.addView(channelList, LinearLayout.LayoutParams(dp(430), ViewGroup.LayoutParams.MATCH_PARENT).apply { marginEnd = dp(20) })

        val detail = buildGuidePanel()
        val guidePane = if (BuildConfig.INFINITY_REBUILD) android.widget.ScrollView(this).apply {
            isFillViewport = true
            isFocusable = false
            addView(detail)
        } else detail
        body.addView(guidePane, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(10) })
        return root
    }

    private fun buildGuidePanel(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = resources.configuration.layoutDirection
        gravity = Gravity.TOP or Gravity.START
        setPadding(dp(24), dp(22), dp(24), dp(22))
        background = panelBackground()

        guideTitle = TextView(this@LiveGuideActivity).apply {
            text = getString(R.string.guide_select_channel)
            textSize = 27f
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
            setTextColor(Color.WHITE)
            gravity = Gravity.START
            maxLines = 2
        }
        addView(guideTitle)

        guideMeta = TextView(this@LiveGuideActivity).apply {
            text = getString(R.string.guide_now_next)
            textSize = 12.5f
            typeface = BlofyTvDesign.preferredTypeface(this)
            setTextColor(BlofyTvDesign.PurpleSoft)
            gravity = Gravity.START
            setPadding(0, dp(4), 0, dp(18))
        }
        addView(guideMeta)

        addView(sectionLabel(getString(R.string.guide_now)))
        nowTitle = TextView(this@LiveGuideActivity).apply {
            text = getString(R.string.guide_program_unavailable)
            textSize = 21f
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
            setTextColor(Color.WHITE)
            gravity = Gravity.START
            maxLines = 2
        }
        addView(nowTitle)

        nowTime = TextView(this@LiveGuideActivity).apply {
            textSize = 13f
            typeface = BlofyTvDesign.preferredTypeface(this)
            setTextColor(BlofyTvDesign.Mint)
            gravity = Gravity.START
            setPadding(0, dp(6), 0, dp(8))
        }
        addView(nowTime)

        progress = ProgressBar(this@LiveGuideActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(BlofyTvDesign.PurpleBright)
        }
        addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(7)).apply { bottomMargin = dp(14) })

        nowDescription = TextView(this@LiveGuideActivity).apply {
            textSize = 14f
            typeface = BlofyTvDesign.preferredTypeface(this)
            setTextColor(BlofyTvDesign.TextSecondary)
            gravity = Gravity.START
            maxLines = 5
            setLineSpacing(0f, 1.14f)
        }
        addView(nowDescription)

        addView(sectionLabel(getString(R.string.guide_next)).apply { setPadding(0, dp(24), 0, dp(8)) })
        nextTitle = TextView(this@LiveGuideActivity).apply {
            text = getString(R.string.guide_next_unavailable)
            textSize = 17f
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
            setTextColor(BlofyTvDesign.TextSecondary)
            gravity = Gravity.START
            maxLines = 2
        }
        addView(nextTitle)

        reminderButton = Button(this@LiveGuideActivity).apply {
            text = getString(R.string.guide_no_reminder)
            isAllCaps = false
            isEnabled = false
            CinemaStyle.styleButton(this)
            setOnClickListener { requestProgramReminder() }
        }
        addView(reminderButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(12) })

        if (BuildConfig.INFINITY_REBUILD) {
            val arabic = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            addView(sectionLabel(if (arabic) "جدول البرامج المتاح" else "Available programme schedule").apply {
                setPadding(0,dp(20),0,dp(8))
            })
            fullSchedule = LinearLayout(this@LiveGuideActivity).apply { orientation = LinearLayout.VERTICAL }
            addView(fullSchedule,LinearLayout.LayoutParams(-1,-2))
        }

        addView(TextView(this@LiveGuideActivity).apply {
            text = getString(R.string.guide_remote_hint)
            textSize = 11.8f
            typeface = BlofyTvDesign.preferredTypeface(this)
            setTextColor(BlofyTvDesign.TextMuted)
            gravity = Gravity.CENTER
        }, if (BuildConfig.INFINITY_REBUILD) LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(16) }
            else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { gravity = Gravity.BOTTOM })
    }

    private fun sectionLabel(value: String) = TextView(this).apply {
        text = value
        textSize = 11.5f
        letterSpacing = .08f
        typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
        setTextColor(BlofyTvDesign.PurpleBright)
        gravity = Gravity.START
        setPadding(0, 0, 0, dp(8))
    }

    private fun bindAdapters() {
        categoryAdapter = FocusTextAdapter(
            label = { it.name },
            onClick = { loadChannels(categoryId(it), immediate = true) },
            onFocus = { loadChannels(categoryId(it), immediate = false) },
            itemKey = { it.key }
        )
        channelAdapter = GuideChannelAdapter(
            onClick = ::guardedPlay,
            onFocus = ::showGuide
        )
        categoryList.adapter = categoryAdapter
        channelList.adapter = channelAdapter

        categoryList.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN || keyCode != KeyEvent.KEYCODE_DPAD_RIGHT) return@setOnKeyListener false
            requestChannelFocus()
        }
        channelList.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN || keyCode != KeyEvent.KEYCODE_DPAD_LEFT) return@setOnKeyListener false
            requestCategoryFocus()
        }
    }

    private fun loadInitialData() {
        lifecycleScope.launch {
            val rawProvider = dao.providers().first().firstOrNull() ?: run {
                Toast.makeText(this@LiveGuideActivity, getString(R.string.login_add_playlist_first), Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            provider = try {
                PortalPlaylistClient.ensureSubscriberConnection(
                    applicationContext, BuildConfig.ACTIVATION_BASE_URL, dao, rawProvider.id
                )
            } catch (_: Throwable) {
                Toast.makeText(this@LiveGuideActivity, R.string.subscriber_service_unavailable, Toast.LENGTH_LONG).show()
                finish()
                return@launch
            } ?: run {
                finish()
                return@launch
            }
            val categories = dao.categories(provider.id, KIND_LIVE).first()
            categoryRows = listOf(allCategory()) + categories
            categoryAdapter.submit(categoryRows)
            val requestedCategory = intent.getStringExtra(EXTRA_CATEGORY_ID)
                ?.takeIf { value -> categories.any { it.remoteId == value } }
            loadChannels(requestedCategory, immediate = true)
            categoryList.post { requestCategoryFocus() }
        }
    }

    private fun loadChannels(categoryId: String?, immediate: Boolean) {
        if (!::provider.isInitialized || selectedCategoryId == categoryId && channelRows.isNotEmpty()) return
        categoryJob?.cancel()
        categoryJob = lifecycleScope.launch {
            if (!immediate) delay(85L)
            selectedCategoryId = categoryId
            countView.text = "..."
            val items = dao.streams(provider.id, KIND_LIVE, categoryId).first()
            channelRows = items
            channelAdapter.submit(items)
            countView.text = resources.getQuantityString(R.plurals.guide_channel_count, items.size, items.size)
            selectedStream = null
            clearGuide()
            if (immediate) channelList.post { requestChannelFocus() }
        }
    }

    private fun showGuide(stream: StreamEntity) {
        guideJob?.cancel()
        epgRefreshJob?.cancel()
        if (BuildConfig.INFINITY_REBUILD && stream.locked) {
            selectedStream = null
            clearGuide()
            return
        }
        if (BuildConfig.INFINITY_REBUILD) clearGuide()
        selectedStream = stream
        guideTitle.text = stream.name
        guideMeta.text = buildString {
            append(getString(if (stream.archiveEnabled) R.string.guide_archive_supported else R.string.guide_live_broadcast))
            stream.streamType?.takeIf(String::isNotBlank)?.let { append("  •  ").append(it.uppercase()) }
        }
        guideJob?.cancel()
        guideJob = lifecycleScope.launch {
            val now = System.currentTimeMillis()
            val owner = provider.id
            val limit = if (BuildConfig.INFINITY_REBUILD) 48 else 20
            val epg = try {
                kotlinx.coroutines.withTimeoutOrNull(9_000L) {
                    var cached = dao.epg(owner, stream.remoteId, now, limit).first()
                    if (cached.isEmpty() && !provider.providerType.equals("m3u", true)) {
                        if (BuildConfig.INFINITY_REBUILD) delay(350L)
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            PlaylistManager.forProvider(applicationContext, provider, dao).syncShortEpg(provider, stream.remoteId)
                        }
                        cached = dao.epg(owner, stream.remoteId, now, limit).first()
                    }
                    cached
                }.orEmpty()
            } catch (c: kotlinx.coroutines.CancellationException) { throw c }
            catch (_: Exception) { emptyList() }
            if (selectedStream?.key != stream.key || provider.id != owner || isFinishing || isDestroyed) return@launch
            renderEpg(epg, System.currentTimeMillis())
        }
    }

    private fun renderEpg(items: List<EpgEntity>, now: Long) {
        val current = items.firstOrNull { now in it.startMs until it.endMs }
        val next = items.firstOrNull { it.startMs >= (current?.endMs ?: now) && it.startMs > now }
        nextProgram = next
        if (current == null) {
            nowTitle.text = getString(R.string.guide_program_unavailable)
            nowTime.text = ""
            nowDescription.text = ""
            progress.progress = 0
        } else {
            nowTitle.text = current.title
            nowTime.text = getString(R.string.guide_time_range, time(current.startMs), time(current.endMs))
            nowDescription.text = current.description.orEmpty()
            val duration = (current.endMs - current.startMs).coerceAtLeast(1L)
            progress.progress = (((now - current.startMs).coerceIn(0L, duration) * 1000L) / duration).toInt()
        }
        nextTitle.text = if (next == null) {
            getString(R.string.guide_next_unavailable)
        } else {
            "${time(next.startMs)}   ${next.title}"
        }
        reminderButton.isEnabled = next != null && next.startMs > now
        reminderButton.text = if (reminderButton.isEnabled) getString(R.string.guide_remind_before, time(checkNotNull(next).startMs)) else getString(R.string.guide_no_reminder)
        fullSchedule?.let { schedule ->
            schedule.removeAllViews()
            val arabic = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val stream = selectedStream
            val visible = items.filter { it.endMs > now && it.endMs > it.startMs }.take(48)
            if (visible.isEmpty()) schedule.addView(sectionLabel(if (arabic) "لا توجد برامج متاحة" else "No programmes available"))
            else visible.forEach { programme ->
                val active = now in programme.startMs until programme.endMs
                val row = Button(this).apply {
                    text = listOf(if (active) (if (arabic) "الآن" else "NOW") else "",time(programme.startMs) + " – " + time(programme.endMs),programme.title).filter { it.isNotBlank() }.joinToString("  •  ")
                    isAllCaps = false
                    maxLines = 3
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    textSize = 14f
                    CinemaStyle.styleButton(this)
                    setOnClickListener {
                        if (stream != null && stream.key == selectedStream?.key && !stream.locked) {
                            val dialog = androidx.appcompat.app.AlertDialog.Builder(this@LiveGuideActivity)
                                .setTitle(programme.title)
                                .setMessage(getString(R.string.guide_time_range,time(programme.startMs),time(programme.endMs)) + "\n\n" + programme.description.orEmpty())
                                .setNegativeButton(android.R.string.cancel,null)
                            if (programme.startMs > System.currentTimeMillis()) {
                                dialog.setPositiveButton(if (arabic) "ذكّرني" else "Remind me") { _,_ -> requestProgramReminder(programme) }
                            }
                            dialog.show()
                        }
                    }
                }
                schedule.addView(row,LinearLayout.LayoutParams(-1,dp(68)).apply { topMargin = dp(6) })
            }
        }
    }

    private fun requestProgramReminder(programme: EpgEntity? = nextProgram) {
        val stream = selectedStream ?: return
        val program = programme ?: return
        if (stream.locked || program.startMs <= System.currentTimeMillis()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingReminder = stream to program
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_NOTIFICATION_PERMISSION
            )
            return
        }
        scheduleReminder(stream, program)
    }

    private fun scheduleReminder(stream: StreamEntity, program: EpgEntity) {
        val scheduled = EpgReminderScheduler.schedule(
            context = this,
            providerId = provider.id,
            streamId = stream.remoteId,
            categoryId = selectedCategoryId,
            channelName = stream.name,
            program = program
        )
        if (scheduled) {
            reminderButton.text = getString(R.string.guide_reminder_set, time(program.startMs))
            Toast.makeText(this, getString(R.string.guide_reminder_notice), Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, getString(R.string.guide_reminder_failed), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_NOTIFICATION_PERMISSION) return
        val pending = pendingReminder
        pendingReminder = null
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && pending != null) {
            scheduleReminder(pending.first, pending.second)
        } else {
            Toast.makeText(this, getString(R.string.guide_notifications_required), Toast.LENGTH_SHORT).show()
        }
    }

    private fun clearGuide() {
        nextProgram = null
        pendingReminder = null
        fullSchedule?.removeAllViews()
        guideTitle.setText(R.string.guide_select_channel)
        guideMeta.setText(R.string.guide_now_next)
        nowTitle.text = getString(R.string.guide_program_unavailable)
        nowTime.text = ""
        nowDescription.text = ""
        nextTitle.setText(R.string.guide_next_unavailable)
        reminderButton.setText(R.string.guide_no_reminder)
        reminderButton.isEnabled = false
        progress.progress = 0
    }

    private fun guardedPlay(stream: StreamEntity) {
        if (BuildConfig.INFINITY_REBUILD && (stream.locked || !::provider.isInitialized || stream.providerId != provider.id || isFinishing || isDestroyed)) return
        play(stream)
    }

    private fun play(stream: StreamEntity) {
        val profile = profile(provider)
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_URL, ContentUrlResolver.live(provider, profile, stream))
            putExtra(PlayerActivity.EXTRA_CONTENT_KEY, stream.key)
            putExtra(PlayerActivity.EXTRA_PROVIDER_ID, provider.id)
            putExtra(PlayerActivity.EXTRA_KIND, KIND_LIVE)
            putExtra(PlayerActivity.EXTRA_LIVE_FORMAT, provider.liveFormat)
            putExtra(PlayerActivity.EXTRA_PROVIDER_TYPE, provider.providerType)
            putExtra(PlayerActivity.EXTRA_PREFERRED_TRANSPORT, provider.preferredTransport)
            putExtra(PlayerActivity.EXTRA_PREFERRED_ENGINE, provider.preferredEngine)
            putExtra(PlayerActivity.EXTRA_ALLOW_CROSS_PROTOCOL_REDIRECTS, provider.allowCrossProtocolRedirects)
            putExtra(PlayerActivity.EXTRA_FALLBACK_URL, ContentUrlResolver.directFallback(stream)); putStringArrayListExtra(PlayerActivity.EXTRA_FALLBACK_URLS, ArrayList(ContentUrlResolver.recoveryUrls(stream)))
            putExtra(PlayerActivity.EXTRA_STREAM_ID, stream.remoteId)
            putExtra(PlayerActivity.EXTRA_CATEGORY_ID, selectedCategoryId)
            putExtra(PlayerActivity.EXTRA_TITLE, stream.name)
        })
    }

    private fun profile(value: ProviderEntity) = ProviderProfile(
        providerKey = value.id,
        liveFormat = if (value.liveFormat.equals("m3u8", true)) LiveFormat.HLS else LiveFormat.TS,
        transport = if (value.preferredTransport.equals("http", true)) TransportPreference.HTTP_FIRST else TransportPreference.CRONET_FIRST,
        player = if (value.preferredEngine.equals("vlc", true)) PlayerPreference.VLC else PlayerPreference.MEDIA3,
        allowCrossProtocolRedirects = value.allowCrossProtocolRedirects,
        providerKind = ProviderKind.from(value.providerType)
    )

    private fun requestChannelFocus(): Boolean {
        if (channelAdapter.itemCount == 0) return false
        val requestedStreamId = intent.getStringExtra(EXTRA_STREAM_ID)
        val position = requestedStreamId?.let(channelAdapter::indexOfRemoteId)?.takeIf { it >= 0 } ?: 0
        channelList.scrollToPosition(position)
        channelList.post { channelList.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus() }
        return true
    }

    private fun requestCategoryFocus(): Boolean {
        if (categoryAdapter.itemCount == 0) return false
        val position = categoryRows.indexOfFirst { categoryId(it) == selectedCategoryId }.takeIf { it >= 0 } ?: 0
        categoryList.scrollToPosition(position)
        categoryList.post { categoryList.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus() }
        return true
    }

    private fun allCategory() = CategoryEntity(
        key = "${if (::provider.isInitialized) provider.id else "guide"}:live:$ALL_CATEGORY_ID",
        providerId = if (::provider.isInitialized) provider.id else "guide",
        remoteId = ALL_CATEGORY_ID,
        kind = KIND_LIVE,
        name = getString(R.string.guide_all_channels),
        orderIndex = -1
    )

    private fun categoryId(category: CategoryEntity): String? = category.remoteId.takeUnless { it == ALL_CATEGORY_ID }
    private fun time(ms: Long) = DeviceLocalTime.format(this, ms, "HH:mm")
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun panelBackground() = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(0xED21162D.toInt(), 0xF0130E1B.toInt())
    ).apply {
        cornerRadius = dp(20).toFloat()
        setStroke(dp(1), 0xFF4A355F.toInt())
    }

    private fun badgeBackground() = GradientDrawable().apply {
        cornerRadius = dp(12).toFloat()
        setColor(0x663A2350)
        setStroke(dp(1), 0xFF68488A.toInt())
    }

    override fun onDestroy() {
        categoryJob?.cancel()
        guideJob?.cancel()
        epgRefreshJob?.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_CATEGORY_ID = "category_id"
        const val EXTRA_STREAM_ID = "stream_id"
        private const val REQUEST_NOTIFICATION_PERMISSION = 22051
        private const val KIND_LIVE = "live"
        private const val ALL_CATEGORY_ID = "__all__"
    }
}

private class GuideChannelAdapter(
    private val onClick: (StreamEntity) -> Unit,
    private val onFocus: (StreamEntity) -> Unit
) : RecyclerView.Adapter<GuideChannelAdapter.Holder>() {
    private val items = ArrayList<StreamEntity>()

    init { setHasStableIds(true) }

    fun submit(values: List<StreamEntity>) {
        items.clear()
        items.addAll(values)
        notifyDataSetChanged()
    }

    fun indexOfRemoteId(remoteId: String): Int = items.indexOfFirst { it.remoteId == remoteId }
    override fun getItemId(position: Int): Long = items[position].key.hashCode().toLong()
    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        fun dp(v: Int) = (v * parent.resources.displayMetrics.density).toInt()
        val root = LinearLayout(parent.context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = parent.resources.configuration.layoutDirection
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(12), dp(7))
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            background = rowBackground(false, dp(14))
        }
        val logo = ImageView(parent.context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setImageResource(R.drawable.blofy_logo)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(0xFF181020.toInt())
            }
        }
        root.addView(logo, LinearLayout.LayoutParams(dp(58), dp(58)).apply { marginStart = dp(12) })

        val copy = LinearLayout(parent.context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
        }
        val title = TextView(parent.context).apply {
            textSize = 14f
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
            setTextColor(Color.WHITE)
            gravity = Gravity.START
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val meta = TextView(parent.context).apply {
            textSize = 10.8f
            typeface = BlofyTvDesign.preferredTypeface(this)
            setTextColor(BlofyTvDesign.TextMuted)
            gravity = Gravity.START
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        copy.addView(title)
        copy.addView(meta)
        root.addView(copy, LinearLayout.LayoutParams(0, dp(60), 1f))

        val number = TextView(parent.context).apply {
            textSize = 11.5f
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
            setTextColor(BlofyTvDesign.PurpleSoft)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(0x553B2452)
            }
        }
        root.addView(number, LinearLayout.LayoutParams(dp(52), dp(34)))
        return Holder(root, logo, title, meta, number)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.title.text = if (item.locked) holder.itemView.context.getString(R.string.guide_locked_channel, item.name) else item.name
        holder.meta.text = buildString {
            append(holder.itemView.context.getString(if (item.archiveEnabled) R.string.guide_archive_badge else R.string.guide_live_badge))
            item.streamType?.takeIf(String::isNotBlank)?.let { append("  •  ").append(it.uppercase()) }
        }
        holder.number.text = holder.itemView.context.getString(R.string.guide_channel_number, position + 1)
        ArtworkLoader.load(holder.logo, item.icon)
        holder.itemView.background = rowBackground(holder.itemView.hasFocus(), holder.dp(14))
        holder.itemView.setOnClickListener { onClick(item) }
        holder.itemView.setOnFocusChangeListener { view, focused ->
            view.background = rowBackground(focused, holder.dp(14))
            view.animate().cancel()
            view.animate()
                .scaleX(if (focused) tv.blofy.player.ui.common.TvUiTuning.focusScale(view.context, 1.012f) else 1f)
                .scaleY(if (focused) tv.blofy.player.ui.common.TvUiTuning.focusScale(view.context, 1.012f) else 1f)
                .translationZ(if (focused) tv.blofy.player.ui.common.TvUiTuning.focusElevation(view.context, holder.dp(8).toFloat()) else 0f)
                .setDuration(tv.blofy.player.ui.common.TvUiTuning.focusDuration(view.context, focused))
                .start()
            if (focused) onFocus(item)
        }
    }

    override fun onViewRecycled(holder: Holder) {
        ArtworkLoader.cancel(holder.logo)
        holder.logo.setImageResource(R.drawable.blofy_logo)
        super.onViewRecycled(holder)
    }

    class Holder(
        itemView: View,
        val logo: ImageView,
        val title: TextView,
        val meta: TextView,
        val number: TextView
    ) : RecyclerView.ViewHolder(itemView) {
        fun dp(v: Int) = (v * itemView.resources.displayMetrics.density).toInt()
    }

    companion object {
        private fun rowBackground(focused: Boolean, radius: Int) = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            if (focused) intArrayOf(0xFF6A3CA0.toInt(), 0xFF352047.toInt())
            else intArrayOf(0xD923182F.toInt(), 0xE616101E.toInt())
        ).apply {
            cornerRadius = radius.toFloat()
            setStroke(if (focused) 2 else 1, if (focused) BlofyTvDesign.FocusStroke else 0xFF49365D.toInt())
        }
    }
}
