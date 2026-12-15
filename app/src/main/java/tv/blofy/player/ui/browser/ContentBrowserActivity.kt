package tv.blofy.player.ui.browser

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.blofy.player.BuildConfig
import tv.blofy.player.R
import tv.blofy.player.core.device.DeviceClass
import tv.blofy.player.ui.details.DetailsConnection
import tv.blofy.player.core.playback.BlofyPlaybackSession
import tv.blofy.player.core.playback.ContentUrlResolver
import tv.blofy.player.core.provider.LiveFormat
import tv.blofy.player.core.provider.PlayerPreference
import tv.blofy.player.core.provider.ProviderProfile
import tv.blofy.player.core.provider.TransportPreference
import tv.blofy.player.data.CatalogPlaybackGate
import tv.blofy.player.data.PlaylistManager
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.CategoryEntity
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.data.remote.XtreamClient
import tv.blofy.player.ui.catchup.CatchupActivity
import tv.blofy.player.ui.catalog.ArtworkLoader
import tv.blofy.player.ui.catalog.CatalogPageMemory
import tv.blofy.player.ui.common.CinemaStyle
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.CatalogTotals
import tv.blofy.player.ui.common.FocusTextAdapter
import tv.blofy.player.ui.common.TwoPaneFocusGuard
import tv.blofy.player.ui.details.MovieDetailsActivity
import tv.blofy.player.ui.details.SeriesDetailsActivity
import tv.blofy.player.ui.login.CatalogLoadingActivity
import tv.blofy.player.ui.player.PlayerActivity
import tv.blofy.player.ui.settings.RuntimeSettings

@OptIn(markerClass = [UnstableApi::class])
class ContentBrowserActivity : AppCompatActivity() {
    private lateinit var provider: ProviderEntity
    private var browserConnectionJob: Job? = null
    private lateinit var categoryAdapter: FocusTextAdapter<CategoryEntity>
    private lateinit var streamAdapter: LiveChannelAdapter
    private var streamsJob: Job? = null
    private var livePageJob: Job? = null
    private var catalogRefreshJob: Job? = null
    private var previewJob: Job? = null
    private var restorePreviewJob: Job? = null
    private var previewSession: BlofyPlaybackSession? = null
    private var previewView: PlayerView? = null
    private var previewTitle: TextView? = null
    private var currentCategoryId: String? = null
    private var catalogRepairAttempted = false
    private lateinit var categoryList: RecyclerView
    private lateinit var streamList: RecyclerView
    private var catalogStatus: TextView? = null
    private var exactCountBadge: TextView? = null
    private var exactCountJob: Job? = null
    private var countRequest = 0
    private var countKey: Triple<String, String?, Long>? = null
    private var categoryNames: Map<String, String> = emptyMap()
    private var catalogRetry: Button? = null
    private var lastPreviewKey: String? = null
    private var resumedOnce = false
    private var previewForeground = false
    private var browserNavigationPending = false
    private val collapsibleLiveCategories get() = BuildConfig.INFINITY_REBUILD && kind == KIND_LIVE && !phoneMode
    private var categoryToggle: Button? = null
    private val rightLiveRail get() = kind == KIND_LIVE && deviceKind == DeviceClass.Kind.TV &&
        tv.blofy.player.ui.common.StreamAppearance.cinema && resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    private var restoreLiveRowFocusAfterPlayer = false
    private val epgRefreshAt = mutableMapOf<String, Long>()

    private val liveItems = ArrayList<StreamEntity>(256)
    private var liveHasMore = true
    private var liveLastRowId = 0L
    private var liveLoading = false
    private var liveGeneration = 0

    private val catalogItems = ArrayList<StreamEntity>(CATALOG_PAGE_SIZE)
    private var catalogHasMore = true
    private var catalogLastRowId = 0L
    private var catalogLoading = false
    private var catalogGeneration = 0
    private var catalogPageEpoch = 0L

    private fun currentCatalogEpoch(): Long =
        tv.blofy.player.data.CatalogSyncState.lastSyncedAt(applicationContext, provider.id)

    private val kind by lazy { intent.getStringExtra(EXTRA_KIND) ?: KIND_LIVE }
    private val deviceKind by lazy { DeviceClass.detect(this) }
    private val phoneMode get() = deviceKind == DeviceClass.Kind.PHONE
    private val screenWidthDp get() = resources.configuration.screenWidthDp.takeIf { it > 0 } ?: resources.configuration.smallestScreenWidthDp
    private val previewEnabled get() = kind == KIND_LIVE && !phoneMode && (deviceKind == DeviceClass.Kind.TV || screenWidthDp >= 840) && RuntimeSettings.autoplayLive(this)
    private val statePrefs by lazy { getSharedPreferences("blofy_browser_state", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restoreLiveRowFocusAfterPlayer = intent.getBooleanExtra(EXTRA_RESTORE_LIVE_FOCUS, false)
        setContentView(buildBrowserUi())

        streamAdapter = LiveChannelAdapter(
            onClick = ::openStream,
            onFocus = { stream ->
                val index = streamAdapter.indexOfKey(stream.key)
                if (kind == KIND_LIVE) {
                    rememberStream(stream)
                    if (index >= liveItems.size - LIVE_PREFETCH_THRESHOLD) loadNextLivePage()
                } else if (index >= catalogItems.size - CATALOG_PREFETCH_THRESHOLD) {
                    loadNextCatalogPage()
                }
                if (previewEnabled) schedulePreview(stream)
            },
            onLongClick = { if (kind == KIND_LIVE && it.archiveEnabled) openCatchup(it) },
            itemKey = { it.key }
        )
        categoryAdapter = FocusTextAdapter(
            label = { it.name },
            onClick = {
                loadStreams(categoryId(it))
                if (collapsibleLiveCategories) {
                    setCategoryRailVisible(false)
                    streamList.post { focusFirstChannel() }
                }
            },
            onFocus = null,
            itemKey = { it.key }
        )
        categoryList.adapter = categoryAdapter
        streamList.adapter = streamAdapter

        connectBrowser()
    }

    private fun connectBrowser() {
        if (browserConnectionJob?.isActive == true) return
        browserConnectionJob = lifecycleScope.launch {
            val activeId = try {
                kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                    withContext(Dispatchers.IO) { BlofyDatabase.get(applicationContext).dao().activeProviderId() }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { null }
            val connected = activeId?.let { DetailsConnection.resolve(this@ContentBrowserActivity, it) }
            if (connected == null) {
                exactCountBadge?.text = ""
                showCatalogStatus(
                    if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                        "تعذر تجهيز الاتصال. أعد المحاولة." else "Could not prepare connection. Retry.",
                    retry = true, onRetry = ::connectBrowser
                )
                return@launch
            }
            provider = connected
            val dao = BlofyDatabase.get(applicationContext).dao()
            hideCatalogStatus()
            categoryAdapter.submit(listOf(allCategory()))
            if (kind == KIND_LIVE && liveItems.isEmpty() && !liveLoading) loadStreams(null)
            else if (kind != KIND_LIVE && catalogItems.isEmpty() && !catalogLoading) loadStreams(null)
            dao.categories(provider.id, kind).collect { items ->
                // All content kinds expose a stable synthetic All entry. For Live this prevents a
                // stale/empty saved provider category from becoming the only entry path to channels.
                val displayed = listOf(allCategory()) + items
                categoryNames = items.associate { it.remoteId to it.name }
                categoryAdapter.submit(displayed)
                if (kind != KIND_LIVE) {
                    if (currentCategoryId == null && catalogItems.isEmpty() && !catalogLoading) {
                        loadStreams(null)
                    }
                    requestInitialCatalogFocus()
                } else if (currentCategoryId == null && liveItems.isEmpty() && !liveLoading) {
                    val saved = savedCategoryId()?.takeIf { id -> items.any { it.remoteId == id } }
                    // A valid saved category is restored. Otherwise start from All Channels so a
                    // provider category with zero/stale rows can never make Live look globally empty.
                    loadStreams(saved)
                }
            }
        }
    }

    // Build independently of provider/network loading so TV layout regressions are measurable.
    private fun buildBrowserUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(if (phoneMode) 10 else 22), dp(if (phoneMode) 10 else 16), dp(if (phoneMode) 10 else 22), dp(if (phoneMode) 10 else 16))
            background = (if(tv.blofy.player.BuildConfig.CODE_ONLY_LOGIN) tv.blofy.player.ui.common.StreamAppearance.background() else AppCompatResources.getDrawable(this@ContentBrowserActivity, R.drawable.blofy_home_background))
            clipChildren = false
            clipToPadding = false
        }
        root.addView(TextView(this).apply {
            tag = "blofy_browser_heading"
            layoutDirection = resources.configuration.layoutDirection
            val section = when (kind) { KIND_MOVIE -> getString(R.string.home_movies); KIND_SERIES -> getString(R.string.home_series); else -> getString(R.string.home_live) }
            text = getString(R.string.search_brand_section, section)
            textSize = if (phoneMode) 24f else 29f
            typeface = BlofyTvDesign.HeadingTypeface
            setTextColor(BlofyTvDesign.TextPrimary)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            includeFontPadding = false
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            // The global search shortcut occupies the trailing side of this header.
            setPaddingRelative(dp(8), 0, dp(178), dp(if (phoneMode) 8 else 10))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(if (phoneMode) 54 else 62)))

        exactCountBadge = TextView(this).apply {
            tag = "blofy_catalog_exact_count"
            text = getString(R.string.catalog_count_loading)
            textSize = if (phoneMode) 12f else 14f
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
            setTextColor(BlofyTvDesign.Lavender)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            layoutDirection = resources.configuration.layoutDirection
            setPaddingRelative(dp(16), 0, dp(16), 0)
            background = BlofyTvDesign.elevatedSurface(dp(BlofyTvDesign.CardRadius).toFloat())
            isFocusable = false
        }
        root.addView(exactCountBadge, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(if (phoneMode) 31 else 37)
        ).apply { bottomMargin = dp(if (phoneMode) 8 else 12) })

        val body = LinearLayout(this).apply {
            orientation = if (phoneMode) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            layoutDirection = if (rightLiveRail) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            clipChildren = false
            clipToPadding = false
        }
        categoryList = RecyclerView(this).apply {
            tag = "blofy_live_categories"
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            layoutManager = if (phoneMode) LinearLayoutManager(this@ContentBrowserActivity, RecyclerView.HORIZONTAL, false)
            else LinearLayoutManager(this@ContentBrowserActivity)
            background = CinemaStyle.surface(this@ContentBrowserActivity)
            elevation = dp(4).toFloat()
            setPadding(dp(8), dp(10), dp(8), dp(10))
            clipChildren = false
            clipToPadding = false
            itemAnimator = null
            setItemViewCacheSize(if (phoneMode) 10 else 16)
            preserveFocusAfterLayout = true
        }
        streamList = RecyclerView(this).apply {
            tag = "blofy_live_channels"
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            layoutManager = LinearLayoutManager(this@ContentBrowserActivity)
            background = CinemaStyle.surface(this@ContentBrowserActivity)
            elevation = dp(4).toFloat()
            setPadding(dp(8), dp(10), dp(8), dp(10))
            clipChildren = false
            clipToPadding = false
            itemAnimator = null
            setItemViewCacheSize(if (phoneMode) 12 else 22)
            preserveFocusAfterLayout = true
            recycledViewPool.setMaxRecycledViews(0, 28)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    if (dy <= 0) return
                    val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
                    if (kind == KIND_LIVE) {
                        if (!liveLoading && liveHasMore && lm.findLastVisibleItemPosition() >= liveItems.size - LIVE_PREFETCH_THRESHOLD) loadNextLivePage()
                    } else if (!catalogLoading && catalogHasMore && lm.findLastVisibleItemPosition() >= catalogItems.size - CATALOG_PREFETCH_THRESHOLD) {
                        loadNextCatalogPage()
                    }
                }
            })
        }

        if (collapsibleLiveCategories) {
            categoryList.visibility = View.GONE
            val ar = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            categoryToggle = Button(this).apply {
                text = if (ar) "التصنيفات" else "Categories"
                isAllCaps = false
                setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.infinity_lucide_menu,0,0,0)
                BlofyTvDesign.installTvFocus(this,16f,1.025f,false)
                setOnClickListener { setCategoryRailVisible(categoryList.visibility != View.VISIBLE) }
            }
            root.addView(categoryToggle, LinearLayout.LayoutParams(dp(160),dp(48)))
        }
        root.addView(createCatalogStatusRow())

        if (phoneMode) {
            body.addView(categoryList, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(76)).apply { bottomMargin = dp(10) })
            body.addView(streamList, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            val railWidth = when {
                rightLiveRail && previewEnabled -> (screenWidthDp * .16f).toInt().coerceIn(120, 200)
                previewEnabled -> (screenWidthDp * .19f).toInt().coerceIn(128, 228)
                screenWidthDp >= 1600 -> 244
                screenWidthDp >= 1100 -> 228
                else -> 206
            }
            body.addView(categoryList, LinearLayout.LayoutParams(dp(railWidth), LinearLayout.LayoutParams.MATCH_PARENT).apply { marginEnd = dp(16) })
            if (previewEnabled) {
                val channelWidth = (screenWidthDp * .29f).toInt().coerceIn(192, 410)
                body.addView(streamList, LinearLayout.LayoutParams(dp(channelWidth), LinearLayout.LayoutParams.MATCH_PARENT).apply { marginEnd = dp(18) })
                body.addView(createPreviewPanel(), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            } else {
                body.addView(streamList, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            }
        }
        root.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun setCategoryRailVisible(visible: Boolean) {
        if (!collapsibleLiveCategories || !::categoryList.isInitialized) return
        categoryList.visibility = if (visible) View.VISIBLE else View.GONE
        val ar = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        categoryToggle?.text = if (visible) {
            if (ar) "إخفاء التصنيفات" else "Hide categories"
        } else if (ar) "التصنيفات" else "Categories"
        if (visible) categoryList.post { focusCurrentCategory() }
        else categoryToggle?.requestFocus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (collapsibleLiveCategories && ::categoryList.isInitialized &&
            categoryList.visibility == View.VISIBLE && event.action == KeyEvent.ACTION_UP &&
            event.keyCode == KeyEvent.KEYCODE_BACK) {
            setCategoryRailVisible(false)
            return true
        }
        if (!phoneMode && ::categoryList.isInitialized && ::streamList.isInitialized &&
            categoryList.visibility == View.VISIBLE) {
            val handled = if (rightLiveRail)
                TwoPaneFocusGuard.handleRightRail(event, categoryList, streamList,
                    ::focusCurrentCategory, ::focusFirstChannel)
            else TwoPaneFocusGuard.handle(event, categoryList, streamList,
                    ::focusCurrentCategory, ::focusFirstChannel)
            if (handled) return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun focusFirstChannel(): Boolean {
        if (streamAdapter.itemCount == 0) return false
        val savedIndex = streamAdapter.indexOfKey(savedStreamKey()).takeIf { it >= 0 } ?: 0
        return TwoPaneFocusGuard.focusItem(streamList, savedIndex)
    }

    private fun focusCurrentCategory(): Boolean {
        val lm = categoryList.layoutManager as? LinearLayoutManager ?: return false
        val position = categoryAdapter.focusedIndex().takeIf { it in 0 until categoryAdapter.itemCount }
            ?: lm.findFirstVisibleItemPosition().coerceAtLeast(0)
        return TwoPaneFocusGuard.focusItem(categoryList, position)
    }

    private fun createCatalogStatusRow() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = resources.configuration.layoutDirection
        setPadding(dp(12), 0, dp(12), dp(if (phoneMode) 8 else 12))
        background = BlofyTvDesign.elevatedSurface(20f)
        catalogStatus = TextView(this@ContentBrowserActivity).apply {
            text = getString(R.string.browser_checking_catalog, if (kind == KIND_LIVE) getString(R.string.home_live) else catalogLabel())
            textSize = if (phoneMode) 14f else 15f
            typeface = BlofyTvDesign.BodyTypeface
            setTextColor(BlofyTvDesign.PurpleSoft)
        }
        addView(catalogStatus, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        catalogRetry = Button(this@ContentBrowserActivity).apply {
            text = getString(R.string.browser_retry)
            isAllCaps = false
            textSize = 14f
            typeface = BlofyTvDesign.BodyTypeface
            setTextColor(BlofyTvDesign.TextPrimary)
            visibility = View.GONE
            BlofyTvDesign.installTvFocus(this, 16f, 1.025f, false)
            setOnClickListener { refreshMissingCatalog() }
        }
        addView(catalogRetry, LinearLayout.LayoutParams(dp(if (phoneMode) 150 else 190), dp(if (phoneMode) 52 else 58)))
    }

    private fun createPreviewPanel() = LinearLayout(this).apply {
        tag = "blofy_live_preview"
        orientation = LinearLayout.VERTICAL
        layoutDirection = resources.configuration.layoutDirection
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = CinemaStyle.surface(this@ContentBrowserActivity)
        elevation = dp(5).toFloat()
        previewTitle = TextView(this@ContentBrowserActivity).apply {
            text = getString(R.string.browser_choose_channel)
            textSize = 18f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            typeface = BlofyTvDesign.HeadingTypeface
            setTextColor(BlofyTvDesign.TextPrimary)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            includeFontPadding = false
            setPadding(dp(4), 0, dp(4), dp(10))
        }
        addView(previewTitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        addView(TextView(this@ContentBrowserActivity).apply {
            text = getString(R.string.browser_live_preview_auto)
            textSize = 13f
            typeface = BlofyTvDesign.BodyTypeface
            setTextColor(BlofyTvDesign.Mint)
            gravity = Gravity.START
            setPadding(dp(4), 0, dp(4), dp(10))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)))
        previewView = PlayerView(this@ContentBrowserActivity).apply {
            useController = false
            player = null
            isFocusable = false
            setShutterBackgroundColor(Color.BLACK)
            resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        addView(previewView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(TextView(this@ContentBrowserActivity).apply {
            text = getString(R.string.browser_remote_hint)
            textSize = 12.5f
            typeface = BlofyTvDesign.BodyTypeface
            setTextColor(BlofyTvDesign.TextMuted)
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(12), dp(4), 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
    }

    private fun refreshExactCount(categoryId: String?) {
        if (!::provider.isInitialized) return
        val owner = provider.id
        val key = Triple(owner, categoryId, tv.blofy.player.data.CatalogSyncState.lastSyncedAt(applicationContext, owner))
        if (countKey == key) return
        countKey = key
        exactCountJob?.cancel()
        val request = ++countRequest
        val kindSnapshot = kind
        exactCountBadge?.text = getString(R.string.catalog_count_loading)
        exactCountJob = lifecycleScope.launch {
            try {
                if (kindSnapshot == KIND_LIVE) delay(350L)
                val total = kotlinx.coroutines.withTimeoutOrNull(5_000L) {
                    withContext(Dispatchers.IO) {
                        val dao = BlofyDatabase.get(applicationContext).dao()
                        if (categoryId == null) dao.catalogCountAll(owner, kindSnapshot)
                        else dao.catalogCountInCategory(owner, kindSnapshot, categoryId)
                    }
                }
                if (total == null) {
                    if (request == countRequest) {
                        countKey = null
                        exactCountBadge?.text = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) "العدد غير متاح مؤقتًا" else "Count temporarily unavailable"
                    }
                    return@launch
                }
                if (request != countRequest || !::provider.isInitialized ||
                    provider.id != owner || currentCategoryId != categoryId) return@launch
                val title = if (categoryId != null) categoryNames[categoryId].orEmpty()
                    .ifBlank { getString(R.string.home_live) }
                    else when (kindSnapshot) {
                        KIND_MOVIE -> getString(R.string.all_movies)
                        KIND_SERIES -> getString(R.string.all_series)
                        else -> getString(R.string.browser_all_channels)
                    }
                val value = getString(R.string.catalog_exact_count, CatalogTotals.formatted(total))
                exactCountBadge?.text = "$title  •  $value"
                exactCountBadge?.contentDescription = "$title: $value"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (request == countRequest) {
                    countKey = null
                    exactCountBadge?.text = ""
                }
            }
        }
    }

    private fun loadStreams(categoryId: String?) {
        if (!::provider.isInitialized) return
        if (kind == KIND_LIVE) {
            loadLiveStreams(categoryId)
            return
        }
        if (currentCategoryId == categoryId && catalogPageEpoch == currentCatalogEpoch() &&
            (catalogItems.isNotEmpty() || catalogLoading)) return
        saveCatalogMemorySnapshot()
        currentCategoryId = categoryId
        catalogPageEpoch = currentCatalogEpoch()
        refreshExactCount(categoryId)
        catalogGeneration += 1
        streamsJob?.cancel()
        catalogItems.clear()
        catalogHasMore = true
        catalogLastRowId = 0L
        catalogLoading = false

        val cached = CatalogPageMemory.get(catalogMemoryKey())
        if (cached != null && cached.items.isNotEmpty()) {
            catalogItems.addAll(cached.items)
            catalogLastRowId = cached.lastRowId
            catalogHasMore = cached.total == Int.MAX_VALUE
            streamAdapter.replace(cached.items)
            updateCatalogState(cached.items, categoryId)
            return
        }

        streamAdapter.replace(emptyList())
        showCatalogStatus(getString(R.string.browser_checking_catalog, catalogLabel()), retry = false)
        loadNextCatalogPage(reset = true)
    }

    private fun loadNextCatalogPage(reset: Boolean = false) {
        if (!::provider.isInitialized || kind == KIND_LIVE || catalogLoading) return
        if (!reset && !catalogHasMore) return
        val generation = catalogGeneration
        val cursor = if (reset) 0L else catalogLastRowId
        val categoryId = currentCategoryId
        catalogLoading = true
        streamsJob = lifecycleScope.launch {
            val result = try {
                kotlinx.coroutines.withTimeoutOrNull(8_000L) { withContext(Dispatchers.IO) {
                    val dao = BlofyDatabase.get(applicationContext).dao()
                    val page = if (categoryId == null) dao.catalogPageAfterAll(provider.id, kind, cursor, CATALOG_PAGE_SIZE)
                    else dao.catalogPageAfterInCategory(provider.id, kind, categoryId, cursor, CATALOG_PAGE_SIZE)
                    val rowId = page.lastOrNull()?.let { dao.streamRowId(it.key) } ?: cursor
                    page to rowId
                } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("BlofyBrowserPage", failure.javaClass.simpleName)
                null
            }
            if (result == null) {
                if (generation == catalogGeneration) {
                    catalogLoading = false
                    showCatalogStatus(getString(R.string.browser_catalog_read_failed), retry = true,
                        onRetry = { loadNextCatalogPage(reset) })
                }
                return@launch
            }
            if (generation != catalogGeneration) return@launch
            catalogLastRowId = result.second
            catalogHasMore = result.first.size >= CATALOG_PAGE_SIZE
            if (reset) {
                catalogItems.clear()
                catalogItems.addAll(result.first)
                streamAdapter.replace(result.first)
            } else {
                catalogItems.addAll(result.first)
                streamAdapter.append(result.first)
            }
            catalogLoading = false
            saveCatalogMemorySnapshot()
            updateCatalogState(catalogItems, categoryId)
            if (result.first.isNotEmpty()) ArtworkLoader.prefetch(this@ContentBrowserActivity, result.first.take(6).map { it.icon?.takeIf(String::isNotBlank) ?: it.backdrop })
        }
    }

    private fun saveCatalogMemorySnapshot() {
        if (kind == KIND_LIVE || !::provider.isInitialized || catalogItems.isEmpty()) return
        CatalogPageMemory.put(
            catalogMemoryKey(),
            catalogItems,
            if (catalogHasMore) Int.MAX_VALUE else catalogItems.size,
            catalogLastRowId,
            null
        )
    }

    private fun catalogMemoryKey(): String = "${provider.id}:$kind:${currentCategoryId ?: ALL_CATEGORY_ID}:${catalogPageEpoch}"

    private fun loadLiveStreams(categoryId: String?) {
        if (currentCategoryId == categoryId && catalogPageEpoch == currentCatalogEpoch() &&
            (liveItems.isNotEmpty() || liveLoading)) return
        saveLiveMemorySnapshot()
        currentCategoryId = categoryId
        catalogPageEpoch = currentCatalogEpoch()
        refreshExactCount(categoryId)
        rememberCategory(categoryId)
        lastPreviewKey = null
        previewJob?.cancel()
        liveGeneration += 1
        livePageJob?.cancel()
        liveItems.clear()
        liveHasMore = true
        liveLastRowId = 0L
        liveLoading = false

        val cached = CatalogPageMemory.get(liveMemoryKey())
        if (cached != null && cached.items.isNotEmpty()) {
            liveItems.addAll(cached.items)
            liveLastRowId = cached.lastRowId
            liveHasMore = cached.total == Int.MAX_VALUE
            streamAdapter.replace(cached.items)
            hideCatalogStatus()
            restoreFocusedLiveRowIfNeeded()
            if (previewEnabled) startInitialPreview(cached.items)
            return
        }

        streamAdapter.replace(emptyList())
        showCatalogStatus(getString(R.string.browser_checking_catalog, getString(R.string.home_live)), retry = false)
        loadNextLivePage(reset = true)
    }

    private fun loadNextLivePage(reset: Boolean = false) {
        if (!::provider.isInitialized || kind != KIND_LIVE || liveLoading) return
        if (!reset && !liveHasMore) return
        val generation = liveGeneration
        val cursor = if (reset) 0L else liveLastRowId
        val categoryId = currentCategoryId
        liveLoading = true
        livePageJob = lifecycleScope.launch {
            val result = try {
                kotlinx.coroutines.withTimeoutOrNull(8_000L) { withContext(Dispatchers.IO) {
                    val dao = BlofyDatabase.get(applicationContext).dao()
                    val page = if (categoryId == null) dao.catalogPageAfterAll(provider.id, KIND_LIVE, cursor, LIVE_PAGE_SIZE)
                    else dao.catalogPageAfterInCategory(provider.id, KIND_LIVE, categoryId, cursor, LIVE_PAGE_SIZE)
                    val rowId = page.lastOrNull()?.let { dao.streamRowId(it.key) } ?: cursor
                    page to rowId
                } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("BlofyBrowserPage", failure.javaClass.simpleName)
                null
            }
            if (result == null) {
                if (generation == liveGeneration) {
                    liveLoading = false
                    showCatalogStatus(getString(R.string.browser_catalog_read_failed), retry = true,
                        onRetry = { loadNextLivePage(reset) })
                }
                return@launch
            }
            if (generation != liveGeneration) return@launch
            liveLastRowId = result.second
            liveHasMore = result.first.size >= LIVE_PAGE_SIZE
            if (reset) {
                liveItems.clear()
                liveItems.addAll(result.first)
                streamAdapter.replace(result.first)
            } else {
                liveItems.addAll(result.first)
                streamAdapter.append(result.first)
            }
            liveLoading = false
            if (liveItems.isNotEmpty()) hideCatalogStatus()
            else if (categoryId != null) {
                // An empty or not-yet-imported category must not silently
                // switch the selected category or show unrelated channels.
                showCatalogStatus(getString(R.string.browser_empty_category, allCategory().name),
                    retry = true, onRetry = { loadNextLivePage(reset = true) })
            } else showCatalogStatus(getString(R.string.browser_no_saved_catalog, getString(R.string.home_live)), retry = true)
            saveLiveMemorySnapshot()
            restoreFocusedLiveRowIfNeeded()
            if (result.first.isNotEmpty()) {
                ArtworkLoader.prefetch(this@ContentBrowserActivity, result.first.take(6).map { it.icon?.takeIf(String::isNotBlank) ?: it.backdrop })
            }
            if (reset && previewEnabled) startInitialPreview(result.first)
        }
    }

    private fun saveLiveMemorySnapshot() {
        if (kind != KIND_LIVE || !::provider.isInitialized || liveItems.isEmpty()) return
        CatalogPageMemory.put(
            liveMemoryKey(),
            liveItems,
            if (liveHasMore) Int.MAX_VALUE else liveItems.size,
            liveLastRowId,
            savedStreamKey()
        )
    }

    private fun liveMemoryKey(): String = "${provider.id}:live:${currentCategoryId ?: ALL_CATEGORY_ID}:${catalogPageEpoch}"

    private fun startInitialPreview(page: List<StreamEntity>) {
        if (page.isEmpty() || !::provider.isInitialized || !previewForeground ||
            browserNavigationPending || previewJob?.isActive == true) return
        restorePreviewJob?.cancel()
        val owner = provider.id
        val generation = liveGeneration
        val key = savedStreamKey()
        restorePreviewJob = lifecycleScope.launch {
            // Prefer the already loaded page. A slow saved-row read must not
            // delay the first picture or override a newer remote selection.
            val saved = key?.let { id -> page.firstOrNull { it.key == id } }
                ?.takeIf(::canRestorePreview)
            val target = saved ?: page.firstOrNull(::canRestorePreview)
            if (!previewForeground || browserNavigationPending ||
                provider.id != owner || liveGeneration != generation ||
                previewJob?.isActive == true || savedStreamKey() != key) return@launch
            if (target != null) schedulePreview(target, immediate = true)
        }
    }

    private fun updateCatalogState(items: List<StreamEntity>, categoryId: String?) {
        if (items.isNotEmpty()) {
            hideCatalogStatus()
            if (categoryId == null) requestInitialCatalogFocus()
            return
        }
        if (categoryId != null) {
            showCatalogStatus(getString(R.string.browser_empty_category, allCategory().name), retry = false)
            return
        }
        showCatalogStatus(getString(R.string.browser_no_saved_catalog, catalogLabel()), retry = true)
    }

    private fun refreshMissingCatalog() {
        if (!::provider.isInitialized) return
        catalogRepairAttempted = true
        startActivity(Intent(this, CatalogLoadingActivity::class.java).apply {
            putExtra(CatalogLoadingActivity.EXTRA_PROVIDER_ID, provider.id)
            putExtra(CatalogLoadingActivity.EXTRA_FORCE_REFRESH, true)
        })
    }

    private fun showCatalogStatus(message: String, retry: Boolean, onRetry: () -> Unit = ::refreshMissingCatalog) {
        catalogStatus?.apply { text = message; visibility = View.VISIBLE }
        catalogRetry?.apply {
            visibility = if (retry) View.VISIBLE else View.GONE
            if (retry) setOnClickListener { onRetry() }
        }
    }

    private fun hideCatalogStatus() {
        catalogStatus?.visibility = View.GONE
        catalogRetry?.visibility = View.GONE
    }

    private fun requestInitialCatalogFocus() {
        if (phoneMode || kind == KIND_LIVE || categoryList.hasFocus() || streamList.hasFocus()) return
        categoryList.post {
            categoryList.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                ?: categoryList.post { categoryList.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus() }
        }
    }

    private fun categoryId(category: CategoryEntity): String? = category.remoteId.takeUnless { it == ALL_CATEGORY_ID }

    private fun allCategory() = CategoryEntity(
        key = "${if (::provider.isInitialized) provider.id else "catalog"}:$kind:$ALL_CATEGORY_ID",
        providerId = if (::provider.isInitialized) provider.id else "catalog",
        remoteId = ALL_CATEGORY_ID,
        kind = kind,
        name = when (kind) {
            KIND_LIVE -> getString(R.string.browser_all_channels)
            KIND_MOVIE -> getString(R.string.browser_all_movies)
            else -> getString(R.string.browser_all_series)
        },
        orderIndex = -1
    )

    private fun catalogLabel(): String = getString(if (kind == KIND_MOVIE) R.string.browser_movies_label else R.string.browser_series_label)

    private fun schedulePreview(stream: StreamEntity, immediate: Boolean = false) {
        if (browserNavigationPending || !previewForeground || !previewEnabled || !::provider.isInitialized) return
        if (stream.locked) { stopPreview(); return }
        if (!canRestorePreview(stream)) return
        val activePlayer = previewSession?.player
        if (stream.key == lastPreviewKey && activePlayer != null &&
            activePlayer.playerError == null &&
            activePlayer.playbackState in listOf(androidx.media3.common.Player.STATE_BUFFERING,
                androidx.media3.common.Player.STATE_READY)) return
        previewJob?.cancel()
        val generation = liveGeneration
        previewJob = lifecycleScope.launch {
            if (!immediate) delay(220L)
            if (generation == liveGeneration && canRestorePreview(stream)) startPreview(stream)
        }
    }

    private fun startPreview(stream: StreamEntity) {
        if (browserNavigationPending || !previewForeground || !previewEnabled || !::provider.isInitialized || stream.locked || stream.providerId != provider.id) return
        val profile = profile(provider)
        val route = ContentUrlResolver.liveRoute(provider, profile, stream)
        if (previewSession == null) {
            // Even the small TV channel preview uses a real decoder and network stream.
            // Treat it as playback so automatic full-library downloads wait.
            previewSession = BlofyPlaybackSession(this, profile, "live_preview")
            CatalogPlaybackGate.playerStarted()
            previewView?.player = previewSession?.player
        }
        lastPreviewKey = stream.key
        rememberStream(stream)
        previewTitle?.text = stream.name
        previewSession?.play(url = route.primaryUrl, fallbackUrl = route.fallbackUrl, fallbackUrls = route.fallbackUrls)
    }

    private fun refreshShortEpg(stream: StreamEntity) {
        if (!::provider.isInitialized || provider.providerType.equals("m3u", true)) return
        val now = System.currentTimeMillis()
        val last = epgRefreshAt[stream.remoteId] ?: 0L
        if (now - last < 120_000L) return
        epgRefreshAt[stream.remoteId] = now
        lifecycleScope.launch { runCatching { PlaylistManager(XtreamClient.api, BlofyDatabase.get(applicationContext).dao()).syncShortEpg(provider, stream.remoteId) } }
    }

    private fun stopPreview() {
        previewJob?.cancel()
        previewJob = null
        restorePreviewJob?.cancel()
        lastPreviewKey = null
        val active = previewSession ?: return
        previewSession = null
        try {
            active.release { previewView?.player = null }
        } finally {
            CatalogPlaybackGate.playerStopped()
        }
    }

    private fun openStream(stream: StreamEntity) {
        openUnlockedStream(stream)
    }

    private fun openCatchup(stream: StreamEntity) {
        launchCatchup(stream)
    }

    private fun launchCatchup(stream: StreamEntity) {
        if (!stream.archiveEnabled || provider.providerType.equals("m3u", true)) return
        stopPreview()
        startActivity(Intent(this, CatchupActivity::class.java).apply {
            putExtra(CatchupActivity.EXTRA_PROVIDER_ID, provider.id)
            putExtra(CatchupActivity.EXTRA_CONTENT_KEY, stream.key)
        })
    }

    private fun openUnlockedStream(stream: StreamEntity) {
        if (browserNavigationPending || !previewForeground || !::provider.isInitialized || stream.providerId != provider.id || isFinishing || isDestroyed) return
        browserNavigationPending = true
        previewJob?.cancel()
        when (kind) {
            KIND_SERIES -> startActivity(Intent(this, SeriesDetailsActivity::class.java).apply {
                putExtra(SeriesDetailsActivity.EXTRA_PROVIDER_ID, provider.id)
                putExtra(SeriesDetailsActivity.EXTRA_CONTENT_KEY, stream.key)
            })
            KIND_MOVIE -> startActivity(Intent(this, MovieDetailsActivity::class.java).apply {
                putExtra(MovieDetailsActivity.EXTRA_PROVIDER_ID, provider.id)
                putExtra(MovieDetailsActivity.EXTRA_CONTENT_KEY, stream.key)
            })
            else -> {
                rememberStream(stream)
                refreshShortEpg(stream)
                val route = ContentUrlResolver.liveRoute(provider, profile(provider), stream)
                stopPreview()
                launchPlayer(stream, route.primaryUrl, route.fallbackUrl)
            }
        }
    }

    private fun launchPlayer(stream: StreamEntity, url: String, fallbackUrl: String?) {
        // When the player closes, the TV remote should return to this channel,
        // not jump to the header search shortcut or restart browsing at the top.
        restoreLiveRowFocusAfterPlayer = kind == KIND_LIVE && !phoneMode
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_URL, url)
            putExtra(PlayerActivity.EXTRA_CONTENT_KEY, stream.key)
            putExtra(PlayerActivity.EXTRA_PROVIDER_ID, provider.id)
            putExtra(PlayerActivity.EXTRA_KIND, kind)
            putExtra(PlayerActivity.EXTRA_LIVE_FORMAT, provider.liveFormat)
            putExtra(PlayerActivity.EXTRA_PROVIDER_TYPE, provider.providerType)
            putExtra(PlayerActivity.EXTRA_PREFERRED_TRANSPORT, provider.preferredTransport)
            putExtra(PlayerActivity.EXTRA_PREFERRED_ENGINE, provider.preferredEngine)
            putExtra(PlayerActivity.EXTRA_ALLOW_CROSS_PROTOCOL_REDIRECTS, provider.allowCrossProtocolRedirects)
            putExtra(PlayerActivity.EXTRA_FALLBACK_URL, fallbackUrl)
            putStringArrayListExtra(PlayerActivity.EXTRA_FALLBACK_URLS, ArrayList(ContentUrlResolver.recoveryUrls(stream)))
            putExtra(PlayerActivity.EXTRA_RESUME_MS, 0L)
            putExtra(PlayerActivity.EXTRA_STREAM_ID, stream.remoteId)
            putExtra(PlayerActivity.EXTRA_CATEGORY_ID, currentCategoryId)
            putExtra(PlayerActivity.EXTRA_TITLE, stream.name)
        })
    }

    override fun onResume() {
        super.onResume()
        previewForeground = true
        browserNavigationPending = false
        if (::provider.isInitialized) {
            if (catalogPageEpoch != currentCatalogEpoch()) loadStreams(currentCategoryId)
            else refreshExactCount(currentCategoryId)
        }
        restoreFocusedLiveRowIfNeeded()
        if (resumedOnce && previewEnabled && ::provider.isInitialized) {
            lastPreviewKey = null
            restartSavedPreview()
        }
        resumedOnce = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_RESTORE_LIVE_FOCUS, false)) {
            restoreLiveRowFocusAfterPlayer = true
            restoreFocusedLiveRowIfNeeded()
        }
    }

    /** Never let a delayed page load return TV focus to the header search shortcut. */
    private fun restoreFocusedLiveRowIfNeeded() {
        if (!restoreLiveRowFocusAfterPlayer || phoneMode || kind != KIND_LIVE ||
            !::streamList.isInitialized || !::streamAdapter.isInitialized ||
            streamAdapter.itemCount <= 0 || isFinishing || isDestroyed) return
        // The selected channel may be outside the first 48 fetched rows. Keep the
        // remote on a real channel row instead of jumping to Search or a dead header.
        val position = streamAdapter.indexOfKey(savedStreamKey()).takeIf { it >= 0 } ?: 0
        restoreLiveRowFocusAfterPlayer = false
        streamList.post {
            if (isFinishing || isDestroyed) return@post
            (streamList.layoutManager as? LinearLayoutManager)
                ?.scrollToPositionWithOffset(position, dp(10))
            streamList.isFocusableInTouchMode = true
            streamList.requestFocus()
            streamList.postOnAnimation {
                if (!isFinishing && !isDestroyed) {
                    streamList.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
                        ?: streamList.requestFocus()
                }
            }
        }
    }

    override fun onPause() {
        previewForeground = false
        restorePreviewJob?.cancel()
        saveLiveMemorySnapshot()
        saveCatalogMemorySnapshot()
        // Search and other screens can launch playback too. Release the preview before they
        // take over so a single-connection subscription never has two concurrent players.
        stopPreview()
        super.onPause()
    }

    private fun restartSavedPreview() {
        if (!previewEnabled) return
        restorePreviewJob?.cancel()
        val owner = provider.id
        val generation = liveGeneration
        val key = savedStreamKey()
        restorePreviewJob = lifecycleScope.launch {
            val saved = key?.let { id ->
                liveItems.firstOrNull { it.key == id } ?: kotlinx.coroutines.withTimeoutOrNull(3_000L) {
                    withContext(Dispatchers.IO) {
                        BlofyDatabase.get(applicationContext).dao().stream(id)
                    }
                }
            }?.takeIf(::canRestorePreview)
            if (!previewForeground || browserNavigationPending || provider.id != owner || generation != liveGeneration ||
                previewJob?.isActive == true || previewSession != null) return@launch
            val target = saved ?: liveItems.firstOrNull(::canRestorePreview)
            if (target != null) schedulePreview(target, immediate = true)
        }
    }

    private fun canRestorePreview(stream: StreamEntity): Boolean =
        stream.providerId == provider.id && stream.kind == KIND_LIVE && !stream.locked &&
            (currentCategoryId == null || stream.categoryId == currentCategoryId)

    private fun rememberCategory(categoryId: String?) {
        if (::provider.isInitialized && kind == KIND_LIVE) statePrefs.edit().putString(categoryKey(), categoryId).apply()
    }

    private fun rememberStream(stream: StreamEntity) {
        if (::provider.isInitialized && kind == KIND_LIVE) statePrefs.edit().putString(streamKey(), stream.key).apply()
    }

    private fun savedCategoryId(): String? = if (::provider.isInitialized && kind == KIND_LIVE) statePrefs.getString(categoryKey(), null) else null
    private fun savedStreamKey(): String? = if (::provider.isInitialized && kind == KIND_LIVE) statePrefs.getString(streamKey(), null) else null
    private fun categoryKey() = "${provider.id}:live:last_category"
    private fun streamKey() = "${provider.id}:live:last_stream"

    override fun onDestroy() {
        saveLiveMemorySnapshot()
        streamsJob?.cancel()
        livePageJob?.cancel()
        catalogRefreshJob?.cancel()
        liveGeneration += 1
        catalogGeneration += 1
        saveCatalogMemorySnapshot()
        stopPreview()
        super.onDestroy()
    }

    private fun profile(provider: ProviderEntity) = ProviderProfile(
        providerKey = provider.id,
        liveFormat = if (provider.liveFormat.equals("m3u8", true)) LiveFormat.HLS else LiveFormat.TS,
        transport = if (provider.preferredTransport.equals("http", true)) TransportPreference.HTTP_FIRST else TransportPreference.CRONET_FIRST,
        player = if (provider.preferredEngine.equals("vlc", true)) PlayerPreference.VLC else PlayerPreference.MEDIA3,
        allowCrossProtocolRedirects = provider.allowCrossProtocolRedirects,
        providerKind = tv.blofy.player.core.provider.ProviderKind.from(provider.providerType)
    )

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_KIND = "kind"
        const val EXTRA_RESTORE_LIVE_FOCUS = "restore_live_focus_after_player"
        const val KIND_LIVE = "live"
        const val KIND_MOVIE = "movie"
        const val KIND_SERIES = "series"
        private const val ALL_CATEGORY_ID = "__all__"
        // Keep the first render small so lists become interactive quickly; subsequent pages stream in before the user reaches the end.
        private const val LIVE_PAGE_SIZE = 48
        private const val LIVE_PREFETCH_THRESHOLD = 16
        private const val CATALOG_PAGE_SIZE = 64
        private const val CATALOG_PREFETCH_THRESHOLD = 20
    }
}
