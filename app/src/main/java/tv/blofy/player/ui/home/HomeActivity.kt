package tv.blofy.player.ui.home

import tv.blofy.player.ui.common.ContentPresentation
import tv.blofy.player.ui.common.BlofyTvDesign

import android.content.Intent
import android.content.res.ColorStateList
import tv.blofy.player.ui.common.CinemaStyle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.ProgressBar
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import tv.blofy.player.infinity.InfinityHome
import tv.blofy.player.infinity.InfinityHomeAction
import tv.blofy.player.infinity.InfinityHomeShelf
import tv.blofy.player.infinity.InfinityHomeSnapshot
import tv.blofy.player.core.profile.ProfileStore
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.os.ConfigurationCompat
import androidx.core.view.doOnLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.blofy.player.BuildConfig
import tv.blofy.player.R
import tv.blofy.player.core.identity.StreamCodeSession
import tv.blofy.player.core.identity.NativeExternalCatalogSession
import tv.blofy.player.core.identity.ExternalStreamConnectVerifier
import tv.blofy.player.core.identity.StreamCodeClient
import tv.blofy.player.ui.login.CodeOnlyLoginActivity
import tv.blofy.player.core.device.DeviceClass
import tv.blofy.player.core.remote.FocusMemory
import tv.blofy.player.data.CatalogSyncState
import tv.blofy.player.data.CatalogRefreshWorker
import tv.blofy.player.data.StreamCatalogDeltaWorker
import tv.blofy.player.ui.series.RecentEpisodesRefreshWorker
import tv.blofy.player.data.CatalogRefreshCheckpoint
import tv.blofy.player.data.HomeSnapshotStore
import tv.blofy.player.data.preparation.FullLibrarySyncWorker
import tv.blofy.player.ui.login.CatalogLoadingActivity
import tv.blofy.player.ui.login.LoginActivity
import tv.blofy.player.ui.login.StartupEntryState
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.data.metadata.ProviderMetadataCache
import tv.blofy.player.data.local.WatchStateEntity
import tv.blofy.player.data.profile.ProfileLibraryStore
import tv.blofy.player.ui.browser.ContentBrowserActivity
import tv.blofy.player.ui.catalog.ArtworkLoader
import tv.blofy.player.ui.catalog.PosterCatalogActivity
import tv.blofy.player.ui.catalog.SmartCollectionsActivity
import tv.blofy.player.ui.common.DeviceLocalTime
import tv.blofy.player.ui.details.CinemaBackgroundPreview
import tv.blofy.player.ui.details.CinemaPreviewSettings
import tv.blofy.player.ui.details.MovieDetailsActivity
import tv.blofy.player.ui.details.SeriesDetailsActivity
import tv.blofy.player.ui.library.LibraryActivity
import tv.blofy.player.ui.library.DownloadsActivity
import tv.blofy.player.ui.mobile.MobileContentActivity
import tv.blofy.player.ui.search.SearchActivity
import tv.blofy.player.ui.search.AiChatActivity
import tv.blofy.player.ui.settings.SettingsActivity
import androidx.lifecycle.LiveData
import androidx.work.WorkInfo
import androidx.work.WorkManager

class HomeActivity : AppCompatActivity() {
    internal var savedEntryDeadlineMillis = if (BuildConfig.CODE_ONLY_LOGIN) 20_000L else 8_000L
    private lateinit var deviceKind: DeviceClass.Kind
    private val uiDirection get() = resources.configuration.layoutDirection
    private val remote get() = !::deviceKind.isInitialized || deviceKind == DeviceClass.Kind.TV
    private val layoutSpec get() = HomeLayoutSpec(
        resources.configuration.screenWidthDp.coerceAtLeast(320),
        resources.configuration.screenHeightDp.coerceAtLeast(320), remote,
        cinematicIconRail = tv.blofy.player.ui.common.StreamAppearance.cinema)
    private val compactTv get() = resources.configuration.screenHeightDp <= 600
    private val railRowHeight get() = layoutSpec.railRowHeight
    private val posterWidth get() = layoutSpec.posterWidth
    private val posterHeight get() = posterWidth * 3 / 2
    private val posterCardHeight get() = posterHeight + 60
    private val homePosterReaders=linkedMapOf<View,()->Unit>()
    private var visiblePosterJob: Job?=null
    private var firstAction: View? = null
    private val actionViews = linkedMapOf<String, View>()
    private var homeFocusController: HomeFocusController? = null

    private var heroItem: StreamEntity? = null
    private var heroProviderId: String? = null
    private var heroArtwork: ImageView? = null
    private var homePreview: CinemaBackgroundPreview? = null
    private var previewAnchor: View? = null
    private var heroKicker: TextView? = null
    private var heroRatingRow: LinearLayout? = null
    private var heroTitle: TextView? = null
    private var heroMeta: TextView? = null
    private var heroSubtitle: TextView? = null
    private var heroPrimary: Button? = null
    private var heroContent: View? = null
    private var heroDots: LinearLayout? = null
    private var homeFeed: LinearLayout? = null
    private var serverLabel: TextView? = null
    private var refreshButton: Button? = null
    private var refreshSpinner: ProgressBar? = null
    private var refreshHint: TextView? = null
    private var refreshWork: LiveData<List<WorkInfo>>? = null
    private var refreshObservedProvider: String? = null
    private var refreshStartedHere = false
    private var refreshBusy = false
    private var refreshStage: String? = null
    private var refreshPercent = 0
    private var refreshAttempt = 0
    private var refreshSeriesItems = 0
    private var refreshSourceRetries = 0
    private var refreshError: String? = null
    private var refreshRequestInFlight = false

    private val uiHandler = Handler(Looper.getMainLooper())
    private var heroCandidates: List<StreamEntity> = emptyList()
    private var heroIndex = 0

    private var homeResumed = false
    private var infinityHomeActive = false
    private val infinitySnapshot = mutableStateOf<InfinityHomeSnapshot?>(null)
    private val infinityLoading = mutableStateOf(true)
    private val infinityRefresh = mutableStateOf("")
    private var infinityNavigationPending = false
    private var displayedHomeData: HomeData? = null
    // Locale change and Settings return previously queued overlapping DB renders.
    // Keep one in-flight home snapshot so old views cannot flash over new ones.
    private var homeLoadJob: Job? = null
    private var gatewayRankingJob: Job? = null
    private var gatewayRankingAttemptAt = -300_000L
    private var scheduledProviderId: String? = null
    private var lastHomeInputAtMs = SystemClock.elapsedRealtime()
    private var displayedCatalogEpoch = 0L
    private var requestedCatalogEpoch = 0L
    private var streamHomeCacheRetries = 0
    private val historyObserver by lazy {
        HomeHistoryObserver(lifecycleScope, changes = {
            BlofyDatabase.get(applicationContext).invalidationTracker.createFlow("watch_state")
        }, refresh = ::refreshHomeHistory)
    }
    private val refreshScheduler = HomeRefreshScheduler(
        uiHandler, 30_000L, HERO_ROTATION_MS,
        refreshClock = {
            if (SystemClock.elapsedRealtime() - lastHomeInputAtMs >= 20_000L) refreshQuietHomeIfChanged()
        },
        rotateHero = {
            if (remote && heroCandidates.size > 1 && !isFinishing && previewAnchor == null && heroContent?.hasFocus() != true) {
                heroIndex = (heroIndex + 1) % heroCandidates.size
                heroItem = heroCandidates[heroIndex]
                renderHero(heroCandidates[heroIndex])
                renderHeroDots()
            }
        },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.CODE_ONLY_LOGIN && !StreamCodeSession.isClaimed(this) &&
            !NativeExternalCatalogSession.hasStaged(this) &&
            tv.blofy.player.core.identity.LocalM3uSession.hint(this) == null) {
            startActivity(Intent(this, CodeOnlyLoginActivity::class.java))
            finish()
            return
        }
        deviceKind = DeviceClass.detect(this)
        // An already committed STREAM library does not need a second Room read to
        // paint the remote-focusable Home. An in-flight manual refresh may hold a
        // large SQLite transaction: show the sidebar immediately, then load its
        // durable source rows asynchronously. Auth is verified in onResume().
        if (BuildConfig.CODE_ONLY_LOGIN && StreamCodeSession.isClaimed(this) &&
            CatalogSyncState.isReady(applicationContext, StreamCodeSession.providerId)) {
            scheduledProviderId = StreamCodeSession.providerId
            CatalogRefreshWorker.scheduleAutomatic(applicationContext, StreamCodeSession.providerId)
            StreamCatalogDeltaWorker.schedule(applicationContext, StreamCodeSession.providerId)
            showReadyHome()
            tv.blofy.player.data.InitialCatalogContinuation.enqueue(applicationContext,StreamCodeSession.providerId)
            // Paint Home first, then schedule both catalog and recent-episode
            // checks. Neither worker owns a loading overlay or steals TV focus.
            lifecycleScope.launch(Dispatchers.IO) {
                StreamCatalogDeltaWorker.enqueueIfDue(applicationContext, StreamCodeSession.providerId)
                RecentEpisodesRefreshWorker.enqueueIfDue(applicationContext, StreamCodeSession.providerId)
            }
            return
        }
        // A direct intent must not bypass the same readiness check as the login screen.
        setContentView(LinearLayout(this).apply {
            tag = "blofy_home_opening"
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = if(BuildConfig.CODE_ONLY_LOGIN) tv.blofy.player.ui.common.StreamAppearance.background() else AppCompatResources.getDrawable(this@HomeActivity, R.drawable.blofy_home_background)
            addView(ProgressBar(this@HomeActivity))
            addView(TextView(this@HomeActivity).apply {
                text = getString(R.string.home_preparing_library)
                BlofyTvDesign.applyBody(this)
                gravity = Gravity.CENTER
                setPadding(dp(24), dp(24), dp(24), dp(24))
            })
        })
        lifecycleScope.launch {
            val owner = coroutineContext[Job]
            // Separate from the IO job: firmware/SQLite may not respond to cancellation promptly.
            val deadline = lifecycleScope.launch {
                delay(savedEntryDeadlineMillis)
                owner?.cancel()
                returnToLogin()
            }
            try {
                val provider = withContext(Dispatchers.IO) {
                    val dao=BlofyDatabase.get(applicationContext).dao()
                    val id=dao.activeProviderId()
                    dao.providersStored().first().firstOrNull { it.id==id }
                }
                if (provider == null || (BuildConfig.CODE_ONLY_LOGIN &&
                    !StreamCodeSession.isClaimed(this@HomeActivity) &&
                    NativeExternalCatalogSession.activeId(applicationContext) != provider.id &&
                    tv.blofy.player.core.identity.LocalM3uSession.activeId(applicationContext) != provider.id)) {
                    returnToLogin()
                    return@launch
                }
                // For STREAM the durable server rows are the whole entry contract.
                // Derived home/artwork/search caches must never send a saved subscriber
                // back through the network-loading gate on every app start.
                val savedCatalogReady = if (BuildConfig.CODE_ONLY_LOGIN) {
                    CatalogSyncState.isReady(applicationContext, provider.id) &&
                        withContext(Dispatchers.IO) {
                            BlofyDatabase.get(applicationContext).dao().hasCatalog(provider.id)
                        }
                } else CatalogSyncState.isEntryReady(applicationContext, provider.id)
                if (!savedCatalogReady) {
                    startActivity(Intent(this@HomeActivity, CatalogLoadingActivity::class.java).putExtra(CatalogLoadingActivity.EXTRA_PROVIDER_ID, provider.id))
                    finish()
                    return@launch
                }
                provider?.let {
                    scheduledProviderId = it.id
                    tv.blofy.player.data.NativeExternalCatalogRefreshWorker.schedule(applicationContext,it.id)
                    CatalogRefreshWorker.scheduleAutomatic(applicationContext, it.id)
                    if (BuildConfig.CODE_ONLY_LOGIN) StreamCatalogDeltaWorker.schedule(applicationContext, it.id)
                    // No metadata/artwork crawler in STREAM, only quiet source checks.
                    lifecycleScope.launch(Dispatchers.IO) {
                        if (BuildConfig.CODE_ONLY_LOGIN) StreamCatalogDeltaWorker.enqueueIfDue(applicationContext, it.id)
                        else CatalogRefreshWorker.enqueueIfStale(applicationContext, it.id)
                        RecentEpisodesRefreshWorker.enqueueIfDue(applicationContext, it.id)
                    }
                    tv.blofy.player.data.InitialCatalogContinuation.enqueue(applicationContext,it.id)
                    FullLibrarySyncWorker.enqueue(applicationContext, it.id)
                }
                showReadyHome()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { returnToLogin() }
            finally { deadline.cancel() }
        }
    }

    private fun returnToLogin() {
        if (isFinishing || isDestroyed) return
        StartupEntryState.clear(applicationContext)
        startActivity(Intent(this,
            if (BuildConfig.CODE_ONLY_LOGIN) CodeOnlyLoginActivity::class.java
            else LoginActivity::class.java))
        finish()
    }

    private fun showReadyHome() {
        if (BuildConfig.INFINITY_REBUILD && deviceKind == DeviceClass.Kind.TV && !ProfileStore.isKids(this)) {
            infinityHomeActive = true
            val actions = listOf(
                InfinityHomeAction("live", R.drawable.cinema_live, getString(R.string.home_live)),
                InfinityHomeAction("movies", R.drawable.cinema_movies, getString(R.string.home_movies)),
                InfinityHomeAction("series", R.drawable.cinema_series, getString(R.string.home_series)),
                InfinityHomeAction("sports", R.drawable.infinity_sports, if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) "الرياضة" else "Sports"),
                InfinityHomeAction("notifications", R.drawable.infinity_notifications, if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) "الإشعارات" else "Notifications"),
                InfinityHomeAction("collections", R.drawable.cinema_collections, getString(R.string.home_collections)),
                InfinityHomeAction("downloads", R.drawable.cinema_download_arrow, getString(R.string.stream_library_title)),
                InfinityHomeAction("search", R.drawable.cinema_search, getString(R.string.home_search)),
                InfinityHomeAction("ai", R.drawable.stream_ai_chat, getString(R.string.stream_chat_heading)),
                InfinityHomeAction("settings", R.drawable.cinema_settings, getString(R.string.home_settings))
            )
            infinityRefresh.value = getString(R.string.home_catalog_refresh_v74)
            setContentView(ComposeView(this).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    InfinityHome(this@HomeActivity, infinitySnapshot.value, infinityLoading.value,
                        infinityRefresh.value, actions, ::infinityAction, ::infinityOpen)
                }
            })
            scheduledProviderId?.let(::observeManualRefresh)
            loadHomeExperience()
            if (homeResumed) refreshScheduler.start()
            return
        }
        val root = if (layoutSpec.compact) buildCompactHome() else buildTvHome()
        setContentView(root)
        scheduledProviderId?.let(::observeManualRefresh)
        if (!remote) {
            ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            ViewCompat.requestApplyInsets(root)
        }
        if (deviceKind == DeviceClass.Kind.TV) {
            homeFocusController?.dispose()
            homeFocusController = HomeFocusController(
                findViewById(android.R.id.content),
                checkNotNull(actionViews["side_live"]?.parent as? android.view.ViewGroup),
                checkNotNull(homeFeed),
            ) { actionViews }
        }
        restoreFocus()
        if (BuildConfig.CODE_ONLY_LOGIN && deviceKind == DeviceClass.Kind.TV) {
            root.postDelayed({
                if (!isFinishing && root.findFocus() == null) {
                    (actionViews["side_live"] ?: firstAction)?.requestFocus()
                }
            }, 150L)
        }
        if (!BuildConfig.CODE_ONLY_LOGIN) warmCatalogArtwork()
        // A loaded STREAM catalog already has a real home shell. Painting a
        // full skeleton before every locale recreation causes black flashes.
        if (!BuildConfig.CODE_ONLY_LOGIN) renderSkeleton()
        loadHomeExperience()
        if (homeResumed) {
            refreshScheduler.start()
            if (!BuildConfig.CODE_ONLY_LOGIN) historyObserver.start()
        }
    }

    private fun infinityAction(key: String) {
        if (key == "refresh") { requestManualCatalogRefresh(); return }
        if (infinityNavigationPending || isFinishing || isDestroyed) return
        val destination = when (key) {
            "live" -> contentIntent("live")
            "movies" -> contentIntent("movie")
            "series" -> contentIntent("series")
            "collections" -> collectionIntent(SmartCollectionsActivity.MODE_TOP_RATED)
            "downloads" -> Intent(this, DownloadsActivity::class.java)
            "search" -> Intent(this, SearchActivity::class.java)
            "ai" -> Intent(this, AiChatActivity::class.java)
            "sports" -> Intent(this, tv.blofy.player.ui.guide.InfinitySportsActivity::class.java)
            "notifications" -> Intent(this, tv.blofy.player.ui.guide.InfinityNotificationsActivity::class.java)
            "settings" -> Intent(this, SettingsActivity::class.java)
            else -> return
        }
        infinityNavigationPending = true
        startActivity(destination)
    }

    private fun infinityOpen(item: StreamEntity) {
        if (infinityNavigationPending || isFinishing || isDestroyed || item.providerId != displayedHomeData?.providerId) return
        if (item.kind == "live") { infinityAction("live"); return }
        infinityNavigationPending = true
        openDetails(item.providerId, item)
    }

    private fun updateInfinityHome(data: HomeData) {
        fun visible(item: StreamEntity) = item.providerId == data.providerId &&
            "${item.kind}:${item.categoryId}" !in data.hiddenCategoryKeys
        val shelves = if (BuildConfig.CODE_ONLY_LOGIN) {
            listOf(
                InfinityHomeShelf("top_movies", getString(R.string.stream_top_movies), data.topMovies),
                InfinityHomeShelf("top_series", getString(R.string.stream_top_series), data.topSeries),
                InfinityHomeShelf("continue_watching", getString(R.string.home_continue_watching), data.continueWatching)
            )
        } else {
            val managed = listOf(
                InfinityHomeShelf("continue_watching", getString(R.string.home_continue_watching), data.continueWatching),
                InfinityHomeShelf("top_rated", getString(R.string.home_collections), data.topRated),
                InfinityHomeShelf("recent_channels", getString(R.string.home_recently_watched), data.recentlyWatched),
                InfinityHomeShelf("latest", if (uiDirection == View.LAYOUT_DIRECTION_RTL) "أضيف حديثًا" else "Recently added", data.recentlyAdded),
                InfinityHomeShelf("uhd", "4K / HDR", data.ultraHd)
            ).associateBy { it.key }
            val ordered = ProfileLibraryStore.homeRows(this).mapNotNull(managed::get)
            ordered + listOf(
                InfinityHomeShelf("movies", getString(R.string.home_movies), data.sourceMovies),
                InfinityHomeShelf("series", getString(R.string.home_series), data.sourceSeries)
            )
        }
        val visibleShelves = shelves.map { it.copy(items = it.items.filter(::visible).distinctBy { item -> item.key }.take(22)) }
            .filter { it.items.isNotEmpty() }
        infinitySnapshot.value = InfinityHomeSnapshot(data.providerId,
            data.heroItems.firstOrNull { !it.locked && it.kind != "live" && visible(it) }, visibleShelves, data.artwork)
        infinityLoading.value = false
    }

    private var codeSessionCheckMs = 0L
    private var codeSessionChecking = false

    override fun onResume() {
        super.onResume()
        if (BuildConfig.CODE_ONLY_LOGIN && StreamCodeSession.isClaimed(this) && !codeSessionChecking) {
            val now=SystemClock.elapsedRealtime()
            if (codeSessionCheckMs==0L||now-codeSessionCheckMs>=120_000L) {
                codeSessionCheckMs=now
                codeSessionChecking=true
                lifecycleScope.launch {
                    try {
                        val token=withContext(Dispatchers.IO) { StreamCodeSession.token(applicationContext) }
                        if(token==null) {
                            // An unreadable Keystore is not an authoritative subscription denial.
                            // Return to verification without destroying the encrypted claim.
                            returnToLogin()
                            return@launch
                        }
                        val allowed=StreamCodeClient.verifySession(token)
                        if(allowed==false) {
                            val removed=withContext(Dispatchers.IO) {
                                if(StreamCodeSession.token(applicationContext)!=token) false
                                else { StreamCodeSession.clearClaim(applicationContext);true }
                            }
                            if(removed && !isFinishing && !isDestroyed) {
                                startActivity(Intent(this@HomeActivity,CodeOnlyLoginActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                                finish()
                            }
                        }
                    } catch(cancelled:CancellationException) { throw cancelled }
                    catch(_:Exception) { returnToLogin() }
                    finally { codeSessionChecking=false }
                }
            }
        }
        if (BuildConfig.CODE_ONLY_LOGIN && !StreamCodeSession.isClaimed(this) &&
            NativeExternalCatalogSession.hasStaged(this) && !codeSessionChecking) {
            val now = SystemClock.elapsedRealtime()
            if (codeSessionCheckMs == 0L || now - codeSessionCheckMs >= 120_000L) {
                codeSessionCheckMs = now
                codeSessionChecking = true
                lifecycleScope.launch {
                    try {
                        val status = NativeExternalCatalogSession.checkActive(applicationContext)
                        if (status == null || status.status == ExternalStreamConnectVerifier.Status.INACTIVE) {
                            if (status != null) NativeExternalCatalogSession.signOut(applicationContext)
                            returnToLogin()
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { returnToLogin() }
                    finally { codeSessionChecking = false }
                }
            }
        }
        homeResumed = true
        infinityNavigationPending = false
        if (infinityHomeActive && ProfileStore.isKids(this)) { recreate(); return }
        if (infinityHomeActive) displayedHomeData?.let(::updateInfinityHome)
        startVisiblePosterReaders()
        if (homeFeed != null || infinityHomeActive) {
            // Returning from playback must NOT rebuild every hero/poster shelf.
            // That destroyed the focused View and caused a TV focus jump/flicker.
            // Refresh only recently watched / Continue Watching; a committed
            // catalog epoch change is still handled by refreshQuietHomeIfChanged().
            if (BuildConfig.CODE_ONLY_LOGIN && displayedHomeData != null) {
                lifecycleScope.launch { refreshHomeHistory() }
                refreshGatewayRanking()
            }
            refreshScheduler.start()
            if (!BuildConfig.CODE_ONLY_LOGIN) historyObserver.start()
            lifecycleScope.launch {
                val activeId = try {
                    withContext(Dispatchers.IO) {
                        BlofyDatabase.get(applicationContext).dao().activeProviderId()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Never crash an already usable Home because background re-check failed.
                    return@launch
                }
                if (!homeResumed || activeId.isNullOrBlank()) return@launch
                tv.blofy.player.data.InitialCatalogContinuation.enqueue(applicationContext,activeId)
                if (scheduledProviderId != activeId) {
                    scheduledProviderId = activeId
                    tv.blofy.player.data.NativeExternalCatalogRefreshWorker.schedule(applicationContext,activeId)
                    observeManualRefresh(activeId)
                    CatalogRefreshWorker.scheduleAutomatic(applicationContext, activeId)
                    if (BuildConfig.CODE_ONLY_LOGIN) StreamCatalogDeltaWorker.schedule(applicationContext, activeId)
                }
                // Catch up when returning to Home; a running worker is coalesced by unique name.
                if (BuildConfig.CODE_ONLY_LOGIN) StreamCatalogDeltaWorker.enqueueIfDue(applicationContext, activeId)
                else CatalogRefreshWorker.enqueueIfStale(applicationContext, activeId)
                RecentEpisodesRefreshWorker.enqueueIfDue(applicationContext, activeId)
                if (displayedHomeData?.providerId != activeId) {
                    // Only a positively confirmed account change may invalidate the previous
                    // snapshot. A failed background read keeps same-account content visible.
                    if (displayedHomeData != null) resetHomeForConfirmedAccountChange()
                    lastHomeInputAtMs = SystemClock.elapsedRealtime()
                    loadHomeExperience()
                }
            }
        }
    }

    override fun onPause() {
        visiblePosterJob?.cancel();visiblePosterJob=null
        homeResumed = false
        gatewayRankingJob?.cancel(); gatewayRankingJob = null
        refreshScheduler.stop()
        historyObserver.stop()
        homeFocusController?.resetPress()
        super.onPause()
    }

    override fun onDestroy() {
        visiblePosterJob?.cancel();homePosterReaders.clear()
        homeFocusController?.dispose()
        homeFocusController = null
        refreshScheduler.stop()
        historyObserver.stop()
        refreshWork?.removeObservers(this)
        refreshWork = null
        uiHandler.removeCallbacksAndMessages(null)
        homeLoadJob?.cancel()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) lastHomeInputAtMs = SystemClock.elapsedRealtime()
        if (homeFocusController?.handle(event) == true) return true
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastHomeInputAtMs = SystemClock.elapsedRealtime()
        return super.dispatchTouchEvent(ev)
    }

    private fun refreshQuietHomeIfChanged() {
        val shown = displayedHomeData
        if (shown == null) {
            if (homeResumed && (homeFeed != null || infinityHomeActive) && homeLoadJob?.isActive != true) loadHomeExperience()
            return
        }
        val epoch = CatalogSyncState.lastSyncedAt(applicationContext, shown.providerId)
        if (homeResumed && homeLoadJob?.isActive!=true && epoch > displayedCatalogEpoch && epoch > requestedCatalogEpoch) {
            requestedCatalogEpoch = epoch
            loadHomeExperience()
        }
    }

    private fun warmCatalogArtwork() {
        lifecycleScope.launch {
            val urls = withContext(Dispatchers.IO) {
                val dao = BlofyDatabase.get(applicationContext).dao()
                val provider = dao.providersStored().first().firstOrNull() ?: return@withContext emptyList<String?>()
                dao.latestHomeStreams(provider.id, 36).map { it.backdrop ?: it.icon }
            }
            if (urls.isNotEmpty()) ArtworkLoader.warmPrefetch(this@HomeActivity, urls)
        }
    }

    private data class HomeData(
        val providerId: String,
        val providerName: String,
        val heroItems: List<StreamEntity>,
        val continueWatching: List<StreamEntity>,
        val recentlyWatched: List<StreamEntity>,
        val watchStates: Map<String, WatchStateEntity>,
        val latest: List<StreamEntity>,
        val topRated: List<StreamEntity>,
        val topMovies: List<StreamEntity> = emptyList(),
        val topSeries: List<StreamEntity> = emptyList(),
        val topTen: List<StreamEntity>,
        val arabic: List<StreamEntity>,
        val ultraHd: List<StreamEntity>,
        val featured: StreamEntity?,
        val recommended: List<StreamEntity> = emptyList(),
        val genreAction: List<StreamEntity> = emptyList(),
        val genreComedy: List<StreamEntity> = emptyList(),
        val genreDrama: List<StreamEntity> = emptyList(),
        val continueStates: Map<String, WatchStateEntity> = emptyMap(),
        val sourceMovies: List<StreamEntity> = emptyList(),
        val sourceSeries: List<StreamEntity> = emptyList(),
        val artwork: Map<String, List<String>> = emptyMap(),
        val recentlyAdded: List<StreamEntity> = emptyList(),
        val hiddenCategoryKeys: Set<String> = emptySet()
    )

    private fun resetHomeForConfirmedAccountChange() {
        gatewayRankingJob?.cancel(); gatewayRankingJob = null
        gatewayRankingAttemptAt = -300_000L
        homeLoadJob?.cancel()
        homeLoadJob = null
        displayedHomeData = null
        infinitySnapshot.value = null
        infinityLoading.value = true
        displayedCatalogEpoch = 0L
        requestedCatalogEpoch = 0L
        streamHomeCacheRetries = 0
        previewAnchor = null
        homePreview?.focusOn("", null)
        heroItem = null
        heroProviderId = null
        heroCandidates = emptyList()
        heroIndex = 0
        heroArtwork?.let { ArtworkLoader.cancel(it); it.setImageDrawable(null) }
        heroRatingRow?.removeAllViews()
        heroDots?.removeAllViews()
        heroTitle?.text = getString(R.string.home_all_content)
        heroMeta?.text = getString(R.string.home_all_content_meta)
        heroSubtitle?.text = ""
        heroPrimary?.text = getString(R.string.home_watch_now)
        serverLabel?.text = "BLOFY"
        homePosterReaders.clear()
        actionViews.keys.filter { it.startsWith("poster_") || it.startsWith("top10_") ||
            it.endsWith("_story") || it.startsWith("stats_") || it == "featured" }
            .toList().forEach { actionViews.remove(it) }
        renderSkeleton()
    }

    private fun loadHomeExperience() {
        if (isFinishing || isDestroyed || homeLoadJob?.isActive == true) return
        val previousSnapshot = displayedHomeData
        val previousEpoch = displayedCatalogEpoch
        homeLoadJob = lifecycleScope.launch {
            val data = try {
                kotlinx.coroutines.withTimeoutOrNull(12_000L) { withContext(Dispatchers.IO) {
                val dao = BlofyDatabase.get(applicationContext).dao()
                // Home uses identity/name only; displaying local rows must not wait for Keystore.
                val activeId = dao.activeProviderId() ?: return@withContext null
                val provider = dao.providerStored(activeId) ?: return@withContext null
                val sameEpochSnapshot = previousSnapshot?.takeIf { it.providerId == provider.id &&
                    previousEpoch == CatalogSyncState.lastSyncedAt(applicationContext, provider.id) }
                // Preserve the original Xtream order for primary movie/series rows.
                // Smart shelves below are additional, optional recommendations.
                val hiddenCategoryKeys = if (BuildConfig.INFINITY_REBUILD) dao.infinityHiddenCategoryKeys(provider.id).toSet() else emptySet()
                suspend fun sourcePage(kind: String, limit: Int) = if (BuildConfig.INFINITY_REBUILD)
                    dao.infinityVisibleAfter(provider.id,kind,0L,limit) else dao.catalogPageAfterAll(provider.id,kind,0L,limit)
                val sourceMovies = if (BuildConfig.CODE_ONLY_LOGIN) sourcePage("movie",22) else emptyList()
                val sourceSeries = if (BuildConfig.CODE_ONLY_LOGIN) sourcePage("series",22) else emptyList()
                val sourceLive = if (BuildConfig.CODE_ONLY_LOGIN && sourceMovies.isEmpty() && sourceSeries.isEmpty())
                    sourcePage("live",6) else emptyList()
                val latest = if (BuildConfig.CODE_ONLY_LOGIN)
                    sourceMovies.ifEmpty { sourceSeries.ifEmpty { sourceLive } }
                else dao.latestHomeStreams(provider.id, 100)
                if (latest.isEmpty()) return@withContext null
                // Paint the committed source catalog BEFORE optional ranking, history and artwork.
                // A slow optional query must never blank a fresh Home.
                if (BuildConfig.CODE_ONLY_LOGIN && dao.activeProviderId()==provider.id) {
                    val basic = HomeData(
                        providerId=provider.id, providerName=provider.name,
                        heroItems=(sourceMovies+sourceSeries).filter { !it.locked }.take(5).ifEmpty { latest.take(1) },
                        continueWatching=emptyList(), recentlyWatched=emptyList(), watchStates=emptyMap(),
                        latest=latest.take(22), topRated=emptyList(), topTen=emptyList(),
                        arabic=emptyList(), ultraHd=emptyList(), featured=null,
                        sourceMovies=sourceMovies, sourceSeries=sourceSeries, hiddenCategoryKeys=hiddenCategoryKeys
                    )
                    withContext(Dispatchers.Main.immediate) {
                        if (!isFinishing && !isDestroyed && displayedHomeData==null) {
                            displayedHomeData=basic
                            serverLabel?.text=basic.providerName.ifBlank { "BLOFY" }
                            heroProviderId=basic.providerId
                            heroCandidates=basic.heroItems
                            heroIndex=0
                            heroItem=heroCandidates.firstOrNull()
                            heroItem?.let(::renderHero)
                            renderHeroDots()
                            renderHomeFeed(basic)
                            restoreDynamicFocus()
                        }
                    }
                }
                val all = if (BuildConfig.CODE_ONLY_LOGIN) latest else {
                    val snapshot = HomeSnapshotStore.read(applicationContext, provider.id)
                    snapshot?.candidateKeys?.mapNotNull { dao.stream(it) }?.takeIf { it.isNotEmpty() }
                        ?: dao.latestHomeStreams(provider.id, 320)
                }
                val history = kotlinx.coroutines.withTimeoutOrNull(1_800L) { HomeWatchHistory.load(dao, provider.id) }
                    ?: previousSnapshot?.takeIf { it.providerId == provider.id }?.let {
                        HomeWatchHistory.Snapshot(it.continueWatching,it.recentlyWatched,it.watchStates)
                    } ?: HomeWatchHistory.Snapshot(emptyList(),emptyList(),emptyMap())
                val smartCandidates = if (BuildConfig.CODE_ONLY_LOGIN)
                    kotlinx.coroutines.withTimeoutOrNull(1_800L) { dao.latestHomeStreams(provider.id, 240) } ?: (sourceMovies+sourceSeries) else emptyList()
                val recentlyAdded = if (BuildConfig.CODE_ONLY_LOGIN)
                    HomeEditorialPolicy.recentlyAdded(provider.id, smartCandidates) else emptyList()
                val smartGenres = if (BuildConfig.CODE_ONLY_LOGIN) {
                    kotlinx.coroutines.withTimeoutOrNull(1_000L) { dao.categories(provider.id, "movie").first().associate { it.remoteId to it.name } }.orEmpty()
                } else emptyMap()
                val recommended = if (BuildConfig.CODE_ONLY_LOGIN)
                    SmartHomeEngine.recommend(history.recentItems, smartCandidates, history.continueItems)
                else emptyList()
                val actionMovies = if (BuildConfig.CODE_ONLY_LOGIN)
                    SmartHomeEngine.byGenre(smartCandidates, smartGenres, "action") else emptyList()
                val comedyMovies = if (BuildConfig.CODE_ONLY_LOGIN)
                    SmartHomeEngine.byGenre(smartCandidates, smartGenres, "comedy") else emptyList()
                val dramaMovies = if (BuildConfig.CODE_ONLY_LOGIN)
                    SmartHomeEngine.byGenre(smartCandidates, smartGenres, "drama") else emptyList()
                val topMovies = if (BuildConfig.CODE_ONLY_LOGIN) kotlinx.coroutines.withTimeoutOrNull(1_500L) { dao.highestRated(provider.id, "movie", 12) }
                    ?: sameEpochSnapshot?.topMovies.orEmpty() else emptyList()
                val topSeries = if (BuildConfig.CODE_ONLY_LOGIN) kotlinx.coroutines.withTimeoutOrNull(1_500L) { dao.highestRated(provider.id, "series", 12) }
                    ?: sameEpochSnapshot?.topSeries.orEmpty() else emptyList()
                val rated = (if (BuildConfig.CODE_ONLY_LOGIN) topMovies + topSeries else all)
                    .asSequence().filter { ratingValue(it.rating) > 0.0 }
                    .sortedByDescending { ratingValue(it.rating) }.take(24).toList()
                val arabic = if (BuildConfig.CODE_ONLY_LOGIN) emptyList() else all.filter { hasArabic(it.name) || hasArabic(it.genre.orEmpty()) || it.genre.orEmpty().contains("arab", true) }.take(20)
                val ultra = (if (BuildConfig.CODE_ONLY_LOGIN) smartCandidates else all)
                    .asSequence().filter { qualityBadges(it).any { badge -> badge in setOf("4K", "HDR") } }
                    .take(20).toList()
                val heroes = if (BuildConfig.CODE_ONLY_LOGIN) {
                    val candidates = (rated + sourceMovies + sourceSeries).distinctBy { it.key }
                        .filter { !it.locked && it.kind in setOf("movie", "series") }
                    val withBackdrop = candidates.filter { !it.backdrop.isNullOrBlank() }
                    (withBackdrop + candidates).distinctBy { it.key }.take(5).ifEmpty { latest.take(1) }
                }
                    else latest.filter { !it.backdrop.isNullOrBlank() }.take(6).ifEmpty { latest.take(6) }
                // One bounded local query for already fetched detail covers.
                // Home must not leave every shelf blue just because the source
                // list omitted stream_icon but the detail cache has a poster.
                val homeArtwork = if (BuildConfig.CODE_ONLY_LOGIN) {
                    val visible = (heroes + latest.take(22) + rated + recommended +
                        actionMovies + comedyMovies + dramaMovies + recentlyAdded +
                        sourceMovies + sourceSeries + history.continueItems +
                        history.recentItems).map { it.key }.distinct().take(240)
                    // Optional disk metadata must not prevent the local catalog from rendering.
                    try { kotlinx.coroutines.withTimeoutOrNull(1_000L) { ProviderMetadataCache.readArtworkForPage(applicationContext, visible) }
                        ?: sameEpochSnapshot?.artwork.orEmpty().filterKeys { it in visible } }
                    catch (cancelled:CancellationException) { throw cancelled }
                    catch (_: Exception) { sameEpochSnapshot?.artwork.orEmpty().filterKeys { it in visible } }
                } else emptyMap()
                HomeData(
                    providerId = provider.id,
                    providerName = provider.name,
                    heroItems = heroes,
                    continueWatching = history.continueItems,
                    recentlyWatched = history.recentItems,
                    watchStates = history.watchStates,
                    latest = latest.take(22),
                    topRated = rated,
                    topMovies = topMovies,
                    topSeries = topSeries,
                    topTen = rated.take(10).ifEmpty { latest.take(10) },
                    arabic = arabic,
                    ultraHd = ultra,
                    featured = if (BuildConfig.CODE_ONLY_LOGIN) null else rated.firstOrNull { !it.backdrop.isNullOrBlank() }
                        ?: if (BuildConfig.CODE_ONLY_LOGIN) null else latest.firstOrNull { !it.backdrop.isNullOrBlank() },
                    recommended = recommended,
                    genreAction = actionMovies,
                    genreComedy = comedyMovies,
                    genreDrama = dramaMovies,
                    sourceMovies = sourceMovies,
                    sourceSeries = sourceSeries,
                    artwork = homeArtwork,
                    recentlyAdded = recentlyAdded,
                    hiddenCategoryKeys = hiddenCategoryKeys
                )
                } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("BlofyStreamHome", "Saved catalog view unavailable: ${failure.javaClass.simpleName}")
                null
            }

            if (data == null) {
                requestedCatalogEpoch=displayedCatalogEpoch
                android.util.Log.w("BlofyStreamHome", "catalog_snapshot_empty_or_timeout")
                // Never make a previously visible catalog vanish if a manual
                // refresh temporarily monopolizes the DB. Keep existing views
                // and their focus; on a cold launch show usable sidebar buttons.
                if (displayedHomeData == null) renderNoCatalogState()
                restoreFocus()
                if (BuildConfig.CODE_ONLY_LOGIN && streamHomeCacheRetries < 3 &&
                    !isFinishing && !isDestroyed) {
                    streamHomeCacheRetries += 1
                    delay(6_000L)
                    if (homeResumed && !isFinishing) {
                        // Relaunch after this load has completed; otherwise
                        // single-flight protection would suppress the retry.
                        homeLoadJob = null
                        loadHomeExperience()
                    }
                }
                return@launch
            }

            streamHomeCacheRetries = 0
            // Recheck ownership before replacing a shelf after a slow database read.
            val currentOwner = try {
                withContext(Dispatchers.IO) { BlofyDatabase.get(applicationContext).dao().activeProviderId() }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            if (currentOwner != data.providerId) {
                requestedCatalogEpoch=displayedCatalogEpoch
                return@launch
            }
            displayedCatalogEpoch = CatalogSyncState.lastSyncedAt(applicationContext, data.providerId)
            // On returning from Settings or after a periodic sync, the same
            // content must NOT remove/recreate 100+ focused poster views.
            if (isFinishing || isDestroyed ||
                (displayedHomeData != null && !homeResumed)) return@launch
            if (displayedHomeData == data) { refreshGatewayRanking(); return@launch }
            val old = displayedHomeData
            // A history-only change should not destroy the entire home feed.
            if (old != null && old.copy(continueWatching=data.continueWatching,
                    recentlyWatched=data.recentlyWatched,watchStates=data.watchStates,
                    continueStates=data.continueStates)==data) {
                displayedHomeData=data
                renderHistoryShelves(data)
                refreshGatewayRanking()
                return@launch
            }
            displayedHomeData = data
            serverLabel?.text = data.providerName.ifBlank { "BLOFY" }
            heroProviderId = data.providerId
            heroCandidates = data.heroItems
            heroIndex = 0
            heroItem = heroCandidates.firstOrNull()
            heroItem?.let(::renderHero)
            renderHeroDots()
            renderHomeFeed(data)
            refreshScheduler.restartHero()
            restoreDynamicFocus()
            refreshGatewayRanking()
        }
    }

    /** The local catalog renders first. A missing or slow V2 route must not block startup. */
    private fun refreshGatewayRanking() {
        val previous = displayedHomeData ?: return
        if (!BuildConfig.CODE_ONLY_LOGIN || !homeResumed || isFinishing || isDestroyed ||
            previous.providerId != StreamCodeSession.providerId ||
            tv.blofy.player.data.CatalogPlaybackGate.isPlaying || gatewayRankingJob?.isActive == true) return
        val now = SystemClock.elapsedRealtime()
        if (now - gatewayRankingAttemptAt < 300_000L) return
        gatewayRankingAttemptAt = now
        val epoch = displayedCatalogEpoch
        gatewayRankingJob = lifecycleScope.launch {
            val rows = try {
                withContext(Dispatchers.IO) {
                    val context = applicationContext
                    val bearer = StreamCodeSession.token(context) ?: return@withContext null
                    val dao = BlofyDatabase.get(context).dao()
                    if (dao.activeProviderId() != previous.providerId) return@withContext null
                    suspend fun resolve(kind: String): List<Pair<StreamEntity, tv.blofy.player.data.metadata.GatewayRatingsClient.Entry>>? {
                        val page = tv.blofy.player.data.metadata.GatewayRatingsClient.top(context,bearer,kind)
                            ?: return null
                        val result = ArrayList<Pair<StreamEntity, tv.blofy.player.data.metadata.GatewayRatingsClient.Entry>>()
                        for (entry in page.items) {
                            val item = dao.streamByIdentity(previous.providerId,kind,entry.gatewayId) ?: continue
                            if (item.locked || "${item.kind}:${item.categoryId}" in previous.hiddenCategoryKeys ||
                                item.catalogTmdbId?.toString() != entry.tmdbId) continue
                            result.add(item to entry)
                            if (result.size == 12) break
                        }
                        return result
                    }
                    val movies = resolve("movie")
                    if (movies == null || StreamCodeSession.token(context) != bearer ||
                        tv.blofy.player.data.CatalogPlaybackGate.isPlaying) return@withContext null
                    val series = resolve("series")
                    if (dao.activeProviderId() != previous.providerId || StreamCodeSession.token(context) != bearer ||
                        CatalogSyncState.lastSyncedAt(context,previous.providerId) != epoch) return@withContext null
                    movies to series
                }
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (_: Exception) { null } ?: return@launch
            val current = displayedHomeData ?: return@launch
            if (!homeResumed || isFinishing || isDestroyed || current.providerId != previous.providerId ||
                displayedCatalogEpoch != epoch || current.hiddenCategoryKeys != previous.hiddenCategoryKeys ||
                tv.blofy.player.data.CatalogPlaybackGate.isPlaying) return@launch
            fun ranked(source: List<Pair<StreamEntity, tv.blofy.player.data.metadata.GatewayRatingsClient.Entry>>?,
                       fallback: List<StreamEntity>): List<StreamEntity> =
                source?.takeIf { it.isNotEmpty() }?.map { (item, entry) ->
                    tv.blofy.player.data.metadata.UniversalMetadataClient.rememberGatewayRatings(item,entry)
                    item.copy(rating=entry.imdb?.toString() ?: item.rating, ratingOrigin=if (entry.imdb != null) "imdb" else item.ratingOrigin)
                } ?: fallback
            val updated = current.copy(topMovies=ranked(rows.first,current.topMovies),topSeries=ranked(rows.second,current.topSeries))
            if (updated != current) {
                displayedHomeData = updated
                renderHomeFeed(updated)
                restoreDynamicFocus()
            }
        }
    }

    private suspend fun refreshHomeHistory() {
        val previous = displayedHomeData ?: return
        val history = try {
            withContext(Dispatchers.IO) {
                val dao=BlofyDatabase.get(applicationContext).dao()
                if(dao.activeProviderId()!=previous.providerId) return@withContext null
                HomeWatchHistory.load(dao,previous.providerId)
            }
        } catch(cancelled:CancellationException) { throw cancelled }
        catch(_:Exception) { null } ?: return
        if (displayedHomeData !== previous || !homeResumed) return
        if (history.continueItems == previous.continueWatching && history.recentItems == previous.recentlyWatched &&
            history.watchStates == previous.watchStates) return
        val updated = previous.copy(continueWatching = history.continueItems,
            recentlyWatched = history.recentItems, watchStates = history.watchStates)
        displayedHomeData = updated
        renderHistoryShelves(updated)
    }

    /** Refresh only history rows; the hero, latest titles, artwork and other focused rows stay put. */
    private fun renderHistoryShelves(data: HomeData) {
        if (infinityHomeActive) { updateInfinityHome(data); return }
        val feed = homeFeed ?: return
        val focused = feed.findFocus()
        val focusedContent = focused?.tag as? String
        val historyKeys = setOf("continue_watching", "recent_channels")
        for (index in feed.childCount - 1 downTo 0) {
            if (HomeRowOrder.key(feed.getChildAt(index)) in historyKeys) feed.removeViewAt(index)
        }
        actionViews.keys.filter { it.startsWith("poster_continue_") || it.startsWith("poster_recent_") }
            .toList().forEach(actionViews::remove)
        val holder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (data.continueWatching.isNotEmpty()) {
            addShelf(holder, getString(R.string.home_continue_watching), getString(R.string.home_continue_subtitle), "continue", data.providerId,
                data.continueWatching, data.watchStates)
        }
        if (!BuildConfig.CODE_ONLY_LOGIN && data.recentlyWatched.isNotEmpty()) {
            addShelf(holder, getString(R.string.home_recently_watched), getString(R.string.home_recently_watched_subtitle), "recent", data.providerId, data.recentlyWatched)
        }
        var index = if (BuildConfig.CODE_ONLY_LOGIN) {
            (0 until feed.childCount).firstOrNull { HomeRowOrder.key(feed.getChildAt(it)) == HomeRowOrder.QUICK_SHORTCUTS } ?: feed.childCount
        } else minOf(1, feed.childCount)
        while (holder.childCount > 0) {
            val row = holder.getChildAt(0)
            holder.removeViewAt(0)
            feed.addView(row, index++)
        }
        if(!BuildConfig.CODE_ONLY_LOGIN) HomeRowOrder.apply(feed, ProfileLibraryStore.homeRows(this))
        if (focused != null && focused.isShown) focused.requestFocus()
        else if (focusedContent != null) {
            actionViews.values.firstOrNull { it.tag == focusedContent && it.isShown }?.requestFocus()
                ?: firstAction?.requestFocus()
        }
    }

    private fun ratingValue(raw: String?): Double = tv.blofy.player.data.metadata.RatingDisplay.score(raw) ?: 0.0
    private fun hasArabic(value: String): Boolean = value.any { it in '\u0600'..'\u06FF' }

    private fun renderHero(item: StreamEntity) {
        heroKicker?.text = if(tv.blofy.player.ui.common.StreamAppearance.cinema) "BLOFY STREAM • CINEMA MODE" else getString(if (item.kind == "series") R.string.home_new_series else R.string.home_new_movie)
        renderHeroRatings(item)
        heroTitle?.apply {
            text = ContentPresentation.of(item).title
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        val bidi = android.text.BidiFormatter.getInstance(uiDirection == View.LAYOUT_DIRECTION_RTL)
        heroMeta?.apply {
            text = tv.blofy.player.ui.common.RatingBadgeStyle.render(buildList {
                item.year?.takeIf(String::isNotBlank)?.let(::add)
                if(!tv.blofy.player.ui.common.StreamAppearance.cinema) tv.blofy.player.data.metadata.RatingDisplay.badge(item.rating, item.ratingOrigin)?.let(::add)
                item.genre?.substringBefore(',')?.trim()?.takeIf(String::isNotBlank)?.let(::add)
                addAll(qualityBadges(item).filter { it != "NEW" }.take(3))
                add(if (item.kind == "series") getString(R.string.home_series_type) else getString(R.string.home_movie_type))
            }.joinToString("   •   ") { bidi.unicodeWrap(it) })
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }
        heroSubtitle?.apply {
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            text = item.plot?.takeIf(String::isNotBlank)?.take(210)
                ?: getString(if (item.kind == "series") R.string.home_series_fallback else R.string.home_movie_fallback)
        }
        heroPrimary?.text = getString(if (item.kind == "series") R.string.home_view_series else R.string.home_watch_now)
        heroArtwork?.let {
            it.animate().cancel()
            it.alpha = .88f
            ArtworkLoader.loadPriority(it,
                listOf(item.backdrop) +
                    displayedHomeData?.artwork?.get(item.key).orEmpty().asReversed() +
                    listOf(item.icon))
            // Avoid repeatedly fading the entire hero when a user navigates with D-pad.
        }
        heroContent?.apply {
            animate().cancel()
            if(tv.blofy.player.ui.common.TvUiTuning.reducedMotion(this@HomeActivity)) {alpha=1f;translationY=0f;return@apply}
            alpha = .78f
            translationY = dp(10).toFloat()
            animate().alpha(1f).translationY(0f).setDuration(220).start()
        }
    }

    private fun focusHomePreview(anchor: View, item: StreamEntity?, focused: Boolean) {
        val preview = homePreview ?: return
        if (!focused) {
            if (previewAnchor === anchor) {
                previewAnchor = null
                preview.focusOn("", null)
            }
            return
        }
        if (item == null || item.locked || !CinemaPreviewSettings.enabled(this)) return
        previewAnchor = anchor
        val matchedId = tv.blofy.player.data.metadata.UniversalMetadataClient.cachedDetails(item)
            ?.takeIf { it.tmdbMatched }?.tmdbId ?: item.catalogTmdbId
        preview.focusOn(item.kind, matchedId)
    }

    private fun renderHeroRatings(item: StreamEntity) {
        val row=heroRatingRow ?: return
        row.visibility=if(tv.blofy.player.ui.common.StreamAppearance.cinema) View.VISIBLE else View.GONE
        if(row.visibility!=View.VISIBLE) return
        val scores=tv.blofy.player.data.metadata.UniversalMetadataClient.cachedPosterRatings(item.key)
        val raw=tv.blofy.player.data.metadata.RatingDisplay.score(item.rating)
        val imdb=scores?.imdb ?: raw?.takeIf { item.ratingOrigin=="imdb" }
        val tmdb=scores?.tmdb ?: raw?.takeIf { item.ratingOrigin=="tmdb" }
        val values=if(imdb!=null||tmdb!=null) listOfNotNull(imdb?.let { "imdb" to it },tmdb?.let { "tmdb" to it })
            else listOfNotNull(raw?.let { (item.ratingOrigin ?: "") to it })
        val signature=item.key to values
        if(row.tag==signature) {
            row.visibility=if(values.isEmpty())View.GONE else View.VISIBLE
            return
        }
        row.tag=signature
        row.removeAllViews()
        values.forEach { (source,value) ->
            row.addView(TextView(this).apply {
                val number=String.format(java.util.Locale.US,"%.1f / 10",value)
                textSize=12f
                setTextColor(Color.WHITE)
                typeface=BlofyTvDesign.HeadingTypeface
                val attached=tv.blofy.player.ui.common.OfficialRatingLogo.attach(this,source,compact=true)
                text=if(attached) number else tv.blofy.player.data.metadata.RatingDisplay.sourceLabel(source)+" "+number
                gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(8),dp(5),dp(8),dp(5))
                background=roundedColor(0xE2191324.toInt(),8,0xFF6C487E.toInt())
            },LinearLayout.LayoutParams(-2,-2).apply {marginEnd=dp(6)})
        }
        if(values.isEmpty()) row.visibility=View.GONE
    }

    private fun renderHeroDots() {
        val row = heroDots ?: return
        row.removeAllViews()
        heroCandidates.forEachIndexed { index, _ ->
            row.addView(View(this).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(2).toFloat()
                    setColor(if (index == heroIndex) PURPLE_BRIGHT else 0x667B6A89)
                }
            }, LinearLayout.LayoutParams(if (index == heroIndex) dp(14) else dp(4), dp(3)).apply { marginStart = dp(5) })
        }
    }

    private fun renderSkeleton() {
        val feed = homeFeed ?: return
        val hero = feed.getChildAt(0)
        feed.removeViews(1, (feed.childCount - 1).coerceAtLeast(0))
        repeat(3) { shelfIndex ->
            feed.addView(sectionTitle(if (shelfIndex == 0) getString(R.string.home_preparing_library) else "", if (shelfIndex == 0) getString(R.string.home_preparing_subtitle) else ""))
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = uiDirection; setPadding(0, dp(5), 0, dp(12)) }
            repeat(if (remote) 5 else 6) {
                row.addView(View(this).apply { background = skeletonSurface() }, LinearLayout.LayoutParams(dp(posterWidth), dp(posterHeight)).apply { marginStart = dp(10) })
            }
            feed.addView(row, LinearLayout.LayoutParams(-1, dp(posterCardHeight + 22)))
        }
        if (hero != null) feed.requestLayout()
    }

    private fun renderNoCatalogState() {
        if (infinityHomeActive) { infinityLoading.value = false; return }
        val feed = homeFeed ?: return
        while (feed.childCount > 1) feed.removeViewAt(1)
        feed.addView(emptyState(getString(R.string.home_library_ready), getString(R.string.home_library_ready_hint)))
    }

    private fun renderHomeFeed(data: HomeData) {
        if (infinityHomeActive) { updateInfinityHome(data); return }
        val feed = homeFeed ?: return
        actionViews.keys.filter { it.startsWith("poster_") || it.startsWith("top10_") || it.endsWith("_story") || it.startsWith("stats_") || it == "featured" }.toList().forEach { actionViews.remove(it) }
        while (feed.childCount > 1) feed.removeViewAt(1)
        if (BuildConfig.CODE_ONLY_LOGIN) {
            if(tv.blofy.player.data.InitialCatalogContinuation.pending(applicationContext,data.providerId)) {
                feed.addView(emptyState(if(uiDirection==View.LAYOUT_DIRECTION_RTL) "مزامنة المكتبة في الخلفية" else "Library syncing in background",
                    if(uiDirection==View.LAYOUT_DIRECTION_RTL) "المحتوى المتوفر جاهز للمشاهدة؛ بقية الأقسام تظهر عند اكتمالها." else "Available content is ready; remaining sections appear when completed."))
            }
            // Keep only the three requested content rows; the navigation shortcuts below remain.
            if (data.topMovies.isNotEmpty()) addShelf(feed, getString(R.string.stream_top_movies),
                getString(R.string.home_top_rated_subtitle), "top_movies", data.providerId, data.topMovies)
            if (data.topSeries.isNotEmpty()) addShelf(feed, getString(R.string.stream_top_series),
                getString(R.string.home_top_rated_subtitle), "top_series", data.providerId, data.topSeries)
            if (data.continueWatching.isNotEmpty()) addShelf(feed, getString(R.string.stream_home_continue),
                getString(R.string.stream_home_continue_hint), "continue", data.providerId,
                data.continueWatching, data.watchStates)
        } else {
        if (data.continueWatching.isNotEmpty()) {
            addShelf(feed, getString(R.string.home_continue_watching), getString(R.string.home_continue_subtitle), "continue", data.providerId, data.continueWatching, data.watchStates)
        }
        if (data.recentlyWatched.isNotEmpty()) {
            addShelf(feed, getString(R.string.home_recently_watched), getString(R.string.home_recently_watched_subtitle), "recent", data.providerId, data.recentlyWatched)
        }
        addShelf(feed, getString(R.string.home_recently_added), getString(R.string.home_recently_added_subtitle), "latest", data.providerId, data.latest)
        addTopTenShelf(feed, data.providerId, data.topTen)
        if (data.topRated.isNotEmpty()) addShelf(feed, getString(R.string.home_top_rated), getString(R.string.home_top_rated_subtitle), "top", data.providerId, data.topRated)
        data.featured?.let { addFeaturedBanner(feed, data.providerId, it) }
        addPromotionBanner(feed)

        if (data.arabic.isNotEmpty()) addShelf(feed, getString(R.string.home_arabic_picks), getString(R.string.home_arabic_picks_subtitle), "arabic", data.providerId, data.arabic)

        if (data.ultraHd.isNotEmpty()) addShelf(feed, "4K • UHD", getString(R.string.home_4k_subtitle), "4k", data.providerId, data.ultraHd)
        } // No automatic rankings or reordered shelves in STREAM.

        feed.addView(sectionTitle(getString(R.string.home_quick_links), getString(R.string.home_quick_links_subtitle)).also { HomeRowOrder.mark(it, HomeRowOrder.QUICK_SHORTCUTS) })
        val quick = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = uiDirection
            gravity = Gravity.CENTER
            clipChildren = false
            setPadding(0, 0, 0, dp(22))
        }
        addStory(quick, "live_story", getString(R.string.home_live_tv), getString(R.string.home_live_tv_subtitle), contentIntent("live"))
        addStory(quick, "movie_story", getString(R.string.home_movies), getString(R.string.home_movies_subtitle), contentIntent("movie"))
        addStory(quick, "series_story", getString(R.string.home_series), getString(R.string.home_series_subtitle), contentIntent("series"))
        addStory(quick, "favorite_story",
            getString(if (BuildConfig.CODE_ONLY_LOGIN) R.string.stream_library_title else R.string.home_favorites),
            getString(if (BuildConfig.CODE_ONLY_LOGIN) R.string.stream_library_subtitle else R.string.home_favorites_subtitle),
            if (BuildConfig.CODE_ONLY_LOGIN) Intent(this, DownloadsActivity::class.java)
            else Intent(this, LibraryActivity::class.java).putExtra(LibraryActivity.EXTRA_MODE, LibraryActivity.MODE_FAVORITES))
        addStory(quick, "search_story", getString(R.string.home_search),
            getString(R.string.home_search_subtitle), Intent(this, SearchActivity::class.java))
        if (BuildConfig.CODE_ONLY_LOGIN) {
            addStory(quick, "ai_story", getString(R.string.stream_chat_heading),
                getString(R.string.stream_chat_shortcut), Intent(this, AiChatActivity::class.java))
        }
        if (layoutSpec.compact) {
            feed.addView(CinemaStyle.actionStrip(this, quick), LinearLayout.LayoutParams(-1, dp(100)))
        } else feed.addView(quick, LinearLayout.LayoutParams(-1, dp(100)))

        // No full-feed fade or translation during refresh: rows remain readable
        // and focusable even on low-end TV hardware.
        feed.animate().cancel()
        feed.alpha=1f
        feed.translationY=0f
    }

    private fun addShelf(
        parent: LinearLayout,
        title: String,
        subtitle: String,
        prefix: String,
        providerId: String,
        items: List<StreamEntity>,
        states: Map<String, WatchStateEntity> = emptyMap()
    ) {
        val rowKey = HomeRowOrder.shelfKey(prefix)
        parent.addView(sectionTitle(title, subtitle).also { HomeRowOrder.mark(it, rowKey) })
        val scroll = HorizontalScrollView(this).apply {
            HomeRowOrder.mark(this, rowKey)
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = false
            clipToPadding = false
            isFillViewport = true
            // Keep physical scroll coordinates stable when profile ordering reattaches the row.
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = uiDirection
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(5), dp(4), dp(12))
            clipChildren = false
            clipToPadding = false
        }
        val landscape = prefix == "continue"
        val cardWidth = if(landscape) layoutSpec.continueCardWidth else posterWidth
        val cardHeight = if(landscape) layoutSpec.continueCardHeight else posterCardHeight
        items.take(if(BuildConfig.CODE_ONLY_LOGIN) 10 else 18).forEachIndexed { index, item ->
            row.addView(
                posterCard(providerId, item, "poster_${prefix}_${item.kind}_$index", states[item.key], landscape),
                LinearLayout.LayoutParams(dp(cardWidth), dp(cardHeight)).apply { marginStart = dp(9); marginEnd = dp(3) }
            )
        }
        scroll.addView(row, FrameLayout.LayoutParams(-2, -1))
        scroll.doOnLayout { scroll.scrollTo(if (uiDirection == View.LAYOUT_DIRECTION_RTL) (row.width - scroll.width).coerceAtLeast(0) else 0, 0) }
        parent.addView(scroll, LinearLayout.LayoutParams(-1, dp(cardHeight + 22)))
    }

    private fun addTopTenShelf(parent: LinearLayout, providerId: String, items: List<StreamEntity>) {
        if (items.isEmpty()) return
        parent.addView(sectionTitle("TOP 10", getString(R.string.home_top10_subtitle)))
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; layoutDirection = View.LAYOUT_DIRECTION_LTR; clipToPadding = false }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = uiDirection; setPadding(dp(4), dp(6), dp(4), dp(14)); clipChildren = false }
        items.take(10).forEachIndexed { index, item ->
            val wrap = FrameLayout(this)
            val number = TextView(this).apply {
                text = "${index + 1}"
                textSize = if (compactTv) 36f else 42f
                typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
                setTextColor(0xFF606671.toInt())
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                includeFontPadding = false
            }
            wrap.addView(number, FrameLayout.LayoutParams(dp(52), -1, Gravity.START or Gravity.BOTTOM))
            val card = posterCard(providerId, item, "top10_${index}", null)
            wrap.addView(card, FrameLayout.LayoutParams(dp(posterWidth), dp(posterCardHeight), Gravity.END or Gravity.CENTER_VERTICAL))
            row.addView(wrap, LinearLayout.LayoutParams(dp(posterWidth + 52), dp(posterCardHeight + 8)).apply { marginStart = dp(8) })
        }
        scroll.addView(row, FrameLayout.LayoutParams(-2, -1))
        scroll.doOnLayout { scroll.scrollTo(if (uiDirection == View.LAYOUT_DIRECTION_RTL) (row.width - scroll.width).coerceAtLeast(0) else 0, 0) }
        parent.addView(scroll, LinearLayout.LayoutParams(-1, dp(posterCardHeight + 28)))
    }

    private fun startVisiblePosterReaders() {
        if(!BuildConfig.CODE_ONLY_LOGIN || visiblePosterJob?.isActive==true)return
        visiblePosterJob=lifecycleScope.launch {
            while(homeResumed) {
                kotlinx.coroutines.delay(600L)
                if(!homeResumed || !hasWindowFocus())continue
                val rect=android.graphics.Rect()
                homePosterReaders.entries.toList().asSequence().filter { (v,_) ->
                    v.isAttachedToWindow && v.isShown && v.getGlobalVisibleRect(rect) &&
                        rect.width().toLong()*rect.height()*2L>v.width.toLong()*v.height
                }.take(24).forEach { it.value.invoke() }
            }
        }
    }

    private fun sectionTitle(title: String, subtitle: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = uiDirection
        gravity = Gravity.START
        setPadding(0, dp(12), dp(4), dp(6))
        addView(TextView(this@HomeActivity).apply { text = title; textSize = 15f; typeface = BlofyTvDesign.preferredTypeface(this); setTextColor(TEXT_PRIMARY); gravity = Gravity.START })
        contentDescription = listOf(title, subtitle).filter(String::isNotBlank).joinToString(". ")
    }

    private fun posterCard(providerId: String, item: StreamEntity, key: String, state: WatchStateEntity?, landscape: Boolean = false) = FrameLayout(this).apply {
        id = View.generateViewId()
        tag = item.key
        isFocusable = true
        isFocusableInTouchMode = remote
        isClickable = true
        background = posterSurface(false)
        clipChildren = false
        clipToOutline = true

        val posterFrame=FrameLayout(this@HomeActivity).apply {
            background=roundedColor(0xFF17101F.toInt(),10);clipToOutline=true
        }
        addView(posterFrame,FrameLayout.LayoutParams(-1,dp(if(landscape) layoutSpec.continueArtworkHeight else posterHeight),Gravity.TOP))
        val poster = ImageView(this@HomeActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF17101F.toInt()) }
        posterFrame.addView(poster,FrameLayout.LayoutParams(-1,-1))
        val savedArtwork = displayedHomeData?.artwork?.get(item.key).orEmpty()
        val posterUrls = if (landscape)
            listOf(item.backdrop) + savedArtwork.asReversed() + listOf(item.icon)
        else listOf(item.icon) + savedArtwork + listOf(item.backdrop)
        var artworkRequested = false
        var resolvedArtwork = emptyList<String>()
        val requestArtwork = {
            if (!artworkRequested) {
                artworkRequested = true
                if(landscape) ArtworkLoader.loadLandscape(poster, resolvedArtwork.asReversed()+posterUrls)
                else ArtworkLoader.loadPriority(poster, resolvedArtwork + posterUrls)
            }
        }
        if (!BuildConfig.CODE_ONLY_LOGIN) requestArtwork()

        val badges = qualityBadges(item).filterNot { it == "NEW" }
        if (badges.isNotEmpty()) {
            val badgeRow = LinearLayout(this@HomeActivity).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = uiDirection; gravity = Gravity.START }
            badges.take(if (compactTv) 1 else 2).forEach { badge -> badgeRow.addView(badgeChip(badge), LinearLayout.LayoutParams(-2, dp(18)).apply { marginStart = dp(4) }) }
            posterFrame.addView(badgeRow, FrameLayout.LayoutParams(-2, dp(22), Gravity.TOP or Gravity.LEFT).apply { topMargin = dp(8); leftMargin = dp(8) })
        }
        if (tv.blofy.player.ui.catalog.NewContentBadgePolicy.show(item.kind,item.addedAt,System.currentTimeMillis())) {
            posterFrame.addView(badgeChip("NEW").apply {
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(0xFFF45165.toInt(),0xFFAD254D.toInt())).apply {
                    cornerRadius=dp(5).toFloat();setStroke(dp(1),0xFFFFA4AD.toInt())
                }
            },FrameLayout.LayoutParams(-2,dp(21),Gravity.TOP or Gravity.RIGHT).apply {topMargin=dp(8);rightMargin=dp(8)})
        }

        val ratingRow=LinearLayout(this@HomeActivity).apply {
            orientation=LinearLayout.HORIZONTAL;layoutDirection=View.LAYOUT_DIRECTION_LTR
            gravity=Gravity.CENTER_VERTICAL
        }
        posterFrame.addView(ratingRow,FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin=dp(10)
        })
        val labels=LinearLayout(this@HomeActivity).apply {
            orientation=LinearLayout.VERTICAL;layoutDirection=uiDirection
            setPadding(dp(6),dp(4),dp(6),dp(2))
            addView(TextView(this@HomeActivity).apply {
                text=ContentPresentation.of(item).title;textSize=12.2f
                typeface=BlofyTvDesign.preferredTypeface(this,bold=true);maxLines=2
                ellipsize=android.text.TextUtils.TruncateAt.END;includeFontPadding=false
                setTextColor(Color.WHITE);gravity=Gravity.START
            },LinearLayout.LayoutParams(-1,dp(34)))
            addView(TextView(this@HomeActivity).apply {
                text=item.year?.take(4)?.takeIf { it.all(Char::isDigit) } ?: item.releaseDate?.take(4).orEmpty()
                maxLines=1;textSize=10.5f;setTextColor(TEXT_SECONDARY);gravity=Gravity.START
            },LinearLayout.LayoutParams(-1,dp(18)))
        }
        addView(labels,FrameLayout.LayoutParams(-1,dp(60),Gravity.BOTTOM))
        fun bindHomeRatings(scores: tv.blofy.player.data.metadata.UniversalMetadataClient.PosterRatings?) {
            val art = scores?.artwork.orEmpty()
            if (art.isNotEmpty() && art != resolvedArtwork) {
                resolvedArtwork = art
                if (artworkRequested) {
                    if(landscape) ArtworkLoader.loadLandscape(poster,resolvedArtwork.asReversed()+posterUrls)
                    else ArtworkLoader.loadPriority(poster,resolvedArtwork+posterUrls)
                }
            }
            val raw = tv.blofy.player.data.metadata.RatingDisplay.score(item.rating)
            val imdb = scores?.imdb ?: raw?.takeIf { item.ratingOrigin=="imdb" }
            val tmdb = scores?.tmdb ?: raw?.takeIf { item.ratingOrigin=="tmdb" }
            val values = if(imdb!=null||tmdb!=null) listOfNotNull(imdb?.let { "imdb" to it },tmdb?.let { "tmdb" to it })
                else listOfNotNull(raw?.let { (item.ratingOrigin ?: "") to it })
            if(ratingRow.tag==values)return
            ratingRow.tag=values
            ratingRow.removeAllViews()
            values.forEach { (source,value) ->
                ratingRow.addView(TextView(this@HomeActivity).apply {
                    textSize=10f
                    typeface=android.graphics.Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    background=roundedColor(0xE60B1019.toInt(),5)
                    setPadding(dp(4),dp(2),dp(4),dp(2))
                    val number=String.format(java.util.Locale.US,"%.1f",value)
                    val logo=tv.blofy.player.ui.common.OfficialRatingLogo.attach(this,source,compact=true)
                    this.text=if(logo) number else tv.blofy.player.data.metadata.RatingDisplay.sourceLabel(source)+" "+number
                    contentDescription=tv.blofy.player.data.metadata.RatingDisplay.sourceLabel(source)+" "+number+"/10"
                },LinearLayout.LayoutParams(-2,-2).apply {rightMargin=dp(4)})
            }
        }
        bindHomeRatings(tv.blofy.player.data.metadata.UniversalMetadataClient.cachedPosterRatings(item.key))
        var ratingJob: kotlinx.coroutines.Job?=null
        var cacheJob: Job?=null
        var cacheCheckedAt:Long?=null
        val readCached: ()->Unit = read@{
            requestArtwork()
            val now=SystemClock.elapsedRealtime()
            if(cacheJob?.isActive!=true && (cacheCheckedAt==null || now-cacheCheckedAt!!>=60000L)) {
                cacheCheckedAt=now
                val parent=visiblePosterJob ?: return@read
                cacheJob=lifecycleScope.launch(parent) {
                    val meta=tv.blofy.player.data.metadata.UniversalMetadataClient
                    fun visible():Boolean {
                        val rect=android.graphics.Rect()
                        return isAttachedToWindow && homeResumed && isShown && hasWindowFocus() &&
                            getGlobalVisibleRect(rect) && rect.width()>0 && rect.height()>0
                    }
                    val scores=meta.posterCacheOnly(item)
                    if (visible() && scores != null) {
                        bindHomeRatings(scores)
                        if (heroItem?.key == item.key) renderHeroRatings(item)
                    }
                }
            }
        }
        addOnAttachStateChangeListener(object: View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { homePosterReaders[v]=readCached }
            override fun onViewDetachedFromWindow(v: View) {
                homePosterReaders.remove(v)
                if (BuildConfig.CODE_ONLY_LOGIN) {
                    ArtworkLoader.cancel(poster, keepDisplayed = true)
                    artworkRequested = poster.tag != null
                }
                ratingJob?.cancel();ratingJob=null
                cacheJob?.cancel();cacheJob=null
            }
        })

        if (state != null && state.durationMs > 0L) {
            val progress = (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
            val track = FrameLayout(this@HomeActivity).apply { background = roundedColor(0x664E3C5F, 4) }
            val fill = View(this@HomeActivity).apply { background = roundedColor(PURPLE_BRIGHT, 4) }
            track.addView(fill, FrameLayout.LayoutParams(0, dp(3)))
            track.doOnLayout { fill.layoutParams = (fill.layoutParams as FrameLayout.LayoutParams).apply { width = (track.width * progress).toInt() } }
            posterFrame.addView(track, FrameLayout.LayoutParams(-1, dp(4), Gravity.BOTTOM).apply { leftMargin = dp(6); rightMargin = dp(6); bottomMargin = dp(5) })
        }

        setOnFocusChangeListener { view, focused ->
            view.background = posterSurface(focused)
            if (focused) {
                requestArtwork()
                ratingJob?.cancel()
                ratingJob=lifecycleScope.launch {
                    kotlinx.coroutines.delay(400L)
                    val stillFocused = { view.isAttachedToWindow && view.hasFocus() && homeResumed && hasWindowFocus() }
                    if (!stillFocused()) return@launch
                    val scores = tv.blofy.player.data.metadata.UniversalMetadataClient.visiblePosterRatings(item, stillFocused)
                    if (stillFocused() && scores != null) {
                        bindHomeRatings(scores)
                        if (heroItem?.key == item.key) renderHeroRatings(item)
                    }
                }
                FocusMemory.save(this@HomeActivity, SCREEN_KEY, key)
                heroItem = item
                heroProviderId = providerId
                val index = heroCandidates.indexOfFirst { it.key == item.key }
                if (index >= 0) heroIndex = index
                renderHero(item)
                renderHeroDots()
            }
            if(!focused) {ratingJob?.cancel();ratingJob=null}
            focusHomePreview(view, item, focused)
            animateFocus(view, focused, 1.015f, 0f, dp(15).toFloat())
        }
        setOnClickListener { openDetails(providerId, item) }
        registerAction(key, this)
    }

    private fun qualityBadges(item: StreamEntity): List<String> {
        val source = "${item.name} ${item.genre.orEmpty()} ${item.extension.orEmpty()}"
        val result = ContentPresentation.of(item).badges.toMutableList()
        if (Regex("(?i)(4k|uhd|2160p)").containsMatchIn(source)) result += "4K"
        if (Regex("(?i)(hdr|dolby\\s*vision)").containsMatchIn(source)) result += "HDR"
        if (hasArabic(item.name) || hasArabic(item.genre.orEmpty()) || source.contains("arab", true)) result += "AR"
        if (tv.blofy.player.ui.catalog.NewContentBadgePolicy.show(item.kind,item.addedAt,System.currentTimeMillis())) result += "NEW"
        return result.distinct()
    }

    private fun episodeHint(name: String): String? {
        val m = Regex("(?i)(?:S\\d{1,2}E|الحلقة\\s*)(\\d{1,3})").find(name) ?: return null
        return getString(R.string.home_episode_number, m.groupValues[1])
    }

    private fun badgeChip(label: String) = TextView(this).apply {
        text = label
        textSize = 8f
        typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(7), 0, dp(7), 0)
        background = roundedColor(0xDB12161D.toInt(), 3)
    }

    private fun addFeaturedBanner(parent: LinearLayout, providerId: String, item: StreamEntity) {
        parent.addView(sectionTitle(getString(R.string.home_featured_for_you), getString(R.string.home_featured_subtitle)))
        val card = FrameLayout(this).apply {
            id = View.generateViewId(); isFocusable = true; isFocusableInTouchMode = remote; isClickable = true; background = heroSurface(); clipChildren = true
            val art = ImageView(this@HomeActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = .50f }
            addView(art, FrameLayout.LayoutParams(-1, -1))
            ArtworkLoader.loadPriority(art,
                listOf(item.backdrop) + displayedHomeData?.artwork?.get(item.key).orEmpty().asReversed() +
                    listOf(item.icon))
            addView(View(this@HomeActivity).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xF5181021.toInt(), 0xB52A1738.toInt(), 0x4017101F)) }, FrameLayout.LayoutParams(-1, -1))
            val copy = LinearLayout(this@HomeActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL or Gravity.START; layoutDirection = uiDirection; setPadding(dp(28), dp(18), dp(28), dp(18))
                addView(TextView(this@HomeActivity).apply { text = if (BuildConfig.CODE_ONLY_LOGIN) getString(R.string.stream_ui_featured) else "BLOFY FEATURED"; textSize = 11.5f; typeface = BlofyTvDesign.preferredTypeface(this, bold = true); setTextColor(PURPLE_BRIGHT); gravity = Gravity.START })
                addView(TextView(this@HomeActivity).apply { text = ContentPresentation.of(item).title; textSize = 27f; typeface = BlofyTvDesign.preferredTypeface(this, bold = true); setTextColor(Color.WHITE); gravity = Gravity.START; maxLines = 1 })
                addView(TextView(this@HomeActivity).apply { text = buildList { item.year?.let(::add); tv.blofy.player.data.metadata.RatingDisplay.badge(item.rating, item.ratingOrigin)?.let(::add); item.genre?.substringBefore(',')?.let(::add) }.joinToString("   •   "); textSize = 12.5f; setTextColor(TEXT_SECONDARY); gravity = Gravity.START })
                addView(TextView(this@HomeActivity).apply { text = item.plot?.take(150) ?: getString(R.string.home_featured_fallback); textSize = 13f; setTextColor(TEXT_SECONDARY); gravity = Gravity.START; maxLines = 2; setPadding(0, dp(5), 0, 0) })
            }
            addView(copy, FrameLayout.LayoutParams(-1, -1))
            setOnFocusChangeListener { view, focused ->
                view.background = if (focused) featuredSurface(true) else heroSurface()
                if (focused) { FocusMemory.save(this@HomeActivity, SCREEN_KEY, "featured"); heroItem = item; heroProviderId = providerId; renderHero(item) }
                animateFocus(view, focused, 1.018f, 0f, dp(12).toFloat())
            }
            setOnClickListener { openDetails(providerId, item) }
        }
        registerAction("featured", card)
        parent.addView(card, LinearLayout.LayoutParams(-1, dp(188)).apply { topMargin = dp(4); bottomMargin = dp(12) })
    }

    private fun addPromotionBanner(parent: LinearLayout) {
        val prefs = getSharedPreferences("blofy_home_promo", MODE_PRIVATE)
        if (!prefs.contains("headline") && !prefs.contains("image_url")) return
        val headline = prefs.getString("headline", null)?.takeIf { it.isNotBlank() } ?: getString(R.string.home_promo_headline)
        val subtitle = prefs.getString("subtitle", null)?.takeIf { it.isNotBlank() } ?: getString(R.string.home_promo_subtitle)
        val imageUrl = prefs.getString("image_url", null)?.takeIf { it.isNotBlank() }
        val card = FrameLayout(this).apply {
            background = promoSurface()
            clipChildren = true
            if (imageUrl != null) {
                val image = ImageView(this@HomeActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = .30f }
                addView(image, FrameLayout.LayoutParams(-1, -1)); ArtworkLoader.load(image, imageUrl)
            }
            addView(LinearLayout(this@HomeActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL or Gravity.START; layoutDirection = uiDirection; setPadding(dp(26), dp(14), dp(26), dp(14))
                addView(TextView(this@HomeActivity).apply { text = if (BuildConfig.CODE_ONLY_LOGIN) getString(R.string.stream_ui_spotlight) else "BLOFY SPOTLIGHT"; textSize = 10.5f; typeface = BlofyTvDesign.preferredTypeface(this, bold = true); setTextColor(PURPLE_BRIGHT); gravity = Gravity.START })
                addView(TextView(this@HomeActivity).apply { text = headline; textSize = 22f; typeface = BlofyTvDesign.preferredTypeface(this, bold = true); setTextColor(Color.WHITE); gravity = Gravity.START })
                addView(TextView(this@HomeActivity).apply { text = subtitle; textSize = 12.5f; maxLines = 2; setTextColor(TEXT_SECONDARY); gravity = Gravity.START })
            }, FrameLayout.LayoutParams(-1, -1))
        }
        parent.addView(card, LinearLayout.LayoutParams(-1, dp(126)).apply { topMargin = dp(8); bottomMargin = dp(10) })
    }

    private fun compactEmpty(title: String, subtitle: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL or Gravity.START; layoutDirection = uiDirection; setPadding(dp(20), dp(14), dp(20), dp(14)); background = surface(false)
        addView(TextView(this@HomeActivity).apply { text = title; textSize = 15f; typeface = BlofyTvDesign.preferredTypeface(this); setTextColor(TEXT_PRIMARY); gravity = Gravity.START })
        addView(TextView(this@HomeActivity).apply { text = subtitle; textSize = 11.5f; setTextColor(TEXT_MUTED); gravity = Gravity.START })
    }.also { it.layoutParams = LinearLayout.LayoutParams(-1, dp(80)).apply { bottomMargin = dp(10) } }

    private fun emptyState(title: String, subtitle: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; layoutDirection = uiDirection; setPadding(dp(30), dp(30), dp(30), dp(30)); background = surface(false)
        addView(TextView(this@HomeActivity).apply { text = title; textSize = 24f; typeface = BlofyTvDesign.preferredTypeface(this, bold = true); setTextColor(TEXT_PRIMARY); gravity = Gravity.CENTER })
        addView(TextView(this@HomeActivity).apply { text = subtitle; textSize = 13f; setTextColor(TEXT_MUTED); gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
    }.also { it.layoutParams = LinearLayout.LayoutParams(-1, dp(220)).apply { topMargin = dp(14) } }

    private fun openHeroItem() {
        val item = heroItem
        val providerId = heroProviderId
        if (item == null || providerId.isNullOrBlank()) { startActivity(contentIntent("live")); return }
        if (BuildConfig.CODE_ONLY_LOGIN && item.kind == "live") {
            startActivity(contentIntent("live"))
        } else openDetails(providerId, item)
    }

    private fun openDetails(providerId: String, item: StreamEntity) {
        startActivity(Intent(this, if (item.kind == "series") SeriesDetailsActivity::class.java else MovieDetailsActivity::class.java).apply {
            putExtra("provider_id", providerId)
            putExtra("content_key", item.key)
        })
    }

    private fun buildTvHome(): FrameLayout {
        val root = FrameLayout(this).apply {
            background = if(BuildConfig.CODE_ONLY_LOGIN) tv.blofy.player.ui.common.StreamAppearance.background() else AppCompatResources.getDrawable(this@HomeActivity, R.drawable.blofy_home_background)
            layoutDirection = uiDirection
        }
        if (tv.blofy.player.ui.common.StreamAppearance.cinema) {
            val liveBackdrop = FrameLayout(this).apply {
                isClickable = false
                isFocusable = false
                descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
            root.addView(liveBackdrop, FrameLayout.LayoutParams(-1, -1))
            val shade = View(this).apply {
                visibility = View.INVISIBLE
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0x3A08080D, 0x9508080D.toInt(), 0xEA08080D.toInt()))
            }
            root.addView(shade, FrameLayout.LayoutParams(-1, -1))
            homePreview = CinemaBackgroundPreview(this, liveBackdrop, lookupOfficialLink = false) { preview ->
                shade.visibility = if (preview.hasVideoFrame) View.VISIBLE else View.INVISIBLE
                heroArtwork?.visibility = if (preview.hasVideoFrame) View.INVISIBLE else View.VISIBLE
                (heroArtwork?.parent as? FrameLayout)?.let { hero ->
                    hero.background = if (preview.hasVideoFrame) null else heroSurface()
                }
            }
        }
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = uiDirection
            setPadding(dp(layoutSpec.gutter), dp(14), dp(layoutSpec.gutter), dp(14))
        }
        root.addView(shell, FrameLayout.LayoutParams(-1, -1))
        // The rail fits all eight rows at 540dp and keeps a scroll fallback for shorter TVs.
        val rail = ScrollView(this).apply {
            tag = "blofy_home_rail"
            isVerticalScrollBarEnabled = false
            isFocusable = false
            isFocusableInTouchMode = false
            descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
            overScrollMode = View.OVER_SCROLL_NEVER
            background = GradientDrawable().apply {
                setColor(CinemaStyle.Surface); cornerRadius = dp(BlofyTvDesign.PanelRadius).toFloat()
                setStroke(dp(1), 0x66FFFFFF)
            }
            addView(buildSidebar(), FrameLayout.LayoutParams(-1, -2))
        }
        shell.addView(rail, LinearLayout.LayoutParams(dp(layoutSpec.railWidth), -1).apply { marginEnd = dp(12) })
        val main = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = uiDirection
        }
        shell.addView(main, LinearLayout.LayoutParams(0, -1, 1f))
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val welcome = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        welcome.addView(TextView(this).apply {
            text = if(BuildConfig.CODE_ONLY_LOGIN) "BLOFY STREAM" else "BLOFY PLAYER"; textSize = 10f; letterSpacing = .12f
            setTextColor(PURPLE_BRIGHT); includeFontPadding = false
        })
        welcome.addView(TextView(this).apply {
            text = getString(R.string.home_today); textSize = 20f
            typeface = BlofyTvDesign.preferredTypeface(this)
            setTextColor(TEXT_PRIMARY); includeFontPadding = false
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        header.addView(welcome, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(18) })
        serverLabel = TextView(this).apply {
            text = if (BuildConfig.CODE_ONLY_LOGIN) "STREAM" else "BLOFY"; textSize = 11f; setTextColor(TEXT_MUTED)
            isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(serverLabel, LinearLayout.LayoutParams(0, -2, 1f))
        if (BuildConfig.CODE_ONLY_LOGIN) {
            val switchLabel = if (uiDirection == View.LAYOUT_DIRECTION_RTL) "اشتراكاتي" else "My playlists"
            header.addView(actionHeroButton(switchLabel,"home_switch_playlist",false) {
                tv.blofy.player.ui.login.SavedPlaylistPicker.show(this@HomeActivity)
            },LinearLayout.LayoutParams(dp(112),dp(layoutSpec.actionHeight)).apply { marginStart=dp(8) })
        }
        header.addView(buildRefreshControl(compact = false),
            LinearLayout.LayoutParams(dp(180), dp(62)).apply { marginStart = dp(12) })
        main.addView(header, LinearLayout.LayoutParams(-1, dp(if (BuildConfig.CODE_ONLY_LOGIN && remote) 46 else 64)))
        val scroll = ScrollView(this).apply {
            tag = "blofy_home_feed_scroll"
            isVerticalScrollBarEnabled = false
            isFocusable = false
            isFocusableInTouchMode = false
            overScrollMode = View.OVER_SCROLL_NEVER
            descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        val feed = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = uiDirection
            clipChildren = false; clipToPadding = false
            setPadding(dp(5), dp(5), dp(5), dp(24))
        }
        homeFeed = feed
        feed.addView(buildHero(), LinearLayout.LayoutParams(-1, dp(layoutSpec.heroHeight)).apply { bottomMargin = dp(8) })
        scroll.addView(feed, FrameLayout.LayoutParams(-1, -2))
        main.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return root
    }


    /** Refresh status follows the real WorkManager job, not an artificial animation timer. */
    private fun buildRefreshControl(compact: Boolean): LinearLayout {
        // STREAM refresh belongs exclusively to Settings and opens the same
        // catalog loader used after code login. Never show the obsolete 95%
        // button or its stale WorkManager progress on a TV Home screen.
        if (BuildConfig.CODE_ONLY_LOGIN) return LinearLayout(this).apply {
            visibility = View.GONE
            tag = "blofy_stream_retired_home_refresh"
        }
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = uiDirection
            tag = "blofy_home_refresh_control"
        }
        refreshButton = Button(this).apply {
            tag = "blofy_home_refresh_button"
            text = if (compact) "↻" else getString(R.string.home_catalog_refresh_v74)
            contentDescription = getString(R.string.home_catalog_refresh_v74)
            CinemaStyle.styleButton(this, primary = false) { focused ->
                if (focused) FocusMemory.save(this@HomeActivity, SCREEN_KEY, "home_refresh")
            }
            if (compact) {
                textSize = 22f
                setPadding(0, 0, 0, 0)
            } else {
                typeface = BlofyTvDesign.preferredTypeface(this)
            }
            setOnClickListener { requestManualCatalogRefresh() }
        }
        wrapper.addView(refreshButton, LinearLayout.LayoutParams(-1, dp(if (compact) 32 else 38)))
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        refreshSpinner = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
            progress = 0
            visibility = View.GONE
            contentDescription = getString(R.string.home_catalog_refresh_running_v74)
            progressTintList = ColorStateList.valueOf(PURPLE_BRIGHT)
            progressBackgroundTintList = ColorStateList.valueOf(0x6658436B)
        }
        footer.addView(refreshSpinner, LinearLayout.LayoutParams(dp(if (compact) 22 else 62),
            dp(if (compact) 5 else 6)).apply { marginEnd = dp(5) })
        if (!compact) {
            refreshHint = TextView(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                textSize = 10f
                typeface = BlofyTvDesign.preferredTypeface(this)
                setTextColor(TEXT_SECONDARY)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                visibility = View.GONE
                setPadding(dp(5), 0, 0, 0)
            }
            footer.addView(refreshHint, LinearLayout.LayoutParams(-2, dp(20)))
        }
        wrapper.addView(footer, LinearLayout.LayoutParams(-1, dp(if (compact) 14 else 20)))
        registerAction("home_refresh", checkNotNull(refreshButton))
        return wrapper
    }

    private fun observeManualRefresh(providerId: String) {
        if (providerId == refreshObservedProvider) return
        refreshWork?.removeObservers(this)
        refreshObservedProvider = providerId
        refreshStartedHere = false
        refreshPercent = CatalogRefreshCheckpoint(applicationContext, providerId).visiblePercent()
        refreshAttempt = 0
        refreshSeriesItems = 0
        refreshSourceRetries = 0
        refreshError = null
        refreshStage = null
        renderManualRefreshStatus(null)
        refreshWork = WorkManager.getInstance(applicationContext)
            .getWorkInfosForUniqueWorkLiveData(CatalogRefreshWorker.manualWorkName(providerId))
            .also { liveData ->
                liveData.observe(this) { infos ->
                    val current = infos.firstOrNull { !it.state.isFinished }
                        ?: infos.firstOrNull()
                    refreshStage = current?.progress?.getString(CatalogRefreshWorker.KEY_STAGE)
                    refreshAttempt = current?.runAttemptCount ?: 0
                    refreshSourceRetries = current?.progress?.getInt(CatalogRefreshWorker.KEY_RETRY, 0) ?: 0
                    refreshSeriesItems = current?.progress?.getInt(CatalogRefreshWorker.KEY_ITEMS, 0) ?: 0
                    refreshError = current?.outputData?.getString(CatalogRefreshWorker.KEY_ERROR)
                    val observed = current?.progress?.getInt(CatalogRefreshWorker.KEY_PERCENT, 0) ?: 0
                    val saved = CatalogRefreshCheckpoint(applicationContext, providerId).visiblePercent()
                    // A retried Worker may invalidate an incomplete 90% series
                    // response and safely resume from the last verified 66% checkpoint.
                    // Do not retain an old high-water mark from an aborted attempt.
                    refreshPercent = if (current?.state == WorkInfo.State.SUCCEEDED) 100
                        else maxOf(saved, observed).coerceIn(0, 95)
                    renderManualRefreshStatus(current?.state)
                }
            }
    }

    private fun requestManualCatalogRefresh() {
        if (refreshBusy || refreshRequestInFlight) return
        refreshRequestInFlight = true
        lifecycleScope.launch {
            try {
            val providerId = try {
                withContext(Dispatchers.IO) {
                    BlofyDatabase.get(applicationContext).dao().activeProviderId()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (providerId.isNullOrBlank()) {
                refreshHint?.apply {
                    setText(R.string.home_catalog_refresh_no_source_v74)
                    visibility = View.VISIBLE
                }
                return@launch
            }
            if(tv.blofy.player.data.InitialCatalogContinuation.pending(applicationContext,providerId)) {
                tv.blofy.player.data.InitialCatalogContinuation.enqueue(applicationContext,providerId)
                refreshHint?.apply { text=if(uiDirection==View.LAYOUT_DIRECTION_RTL) "المكتبة تُستكمل في الخلفية" else "Library syncing in background";visibility=View.VISIBLE }
                return@launch
            }
            if (!CatalogSyncState.isEntryReady(applicationContext, providerId)) {
                startActivity(Intent(this@HomeActivity, CatalogLoadingActivity::class.java)
                    .putExtra(CatalogLoadingActivity.EXTRA_PROVIDER_ID, providerId))
                return@launch
            }
            observeManualRefresh(providerId)
            refreshStartedHere = true
            // New request, but keep an unfinished checkpoint percentage for resumption.
            refreshPercent = CatalogRefreshCheckpoint(applicationContext, providerId).visiblePercent()
            refreshStage = "START"
            refreshError = null
            refreshAttempt = 0
            refreshSourceRetries = 0
            refreshSeriesItems = 0
            renderManualRefreshStatus(WorkInfo.State.ENQUEUED)
            CatalogRefreshWorker.enqueueNow(applicationContext, providerId, manual = true)
            } finally {
                refreshRequestInFlight = false
            }
        }
    }

    private fun renderManualRefreshStatus(state: WorkInfo.State?) {
        val working = state == WorkInfo.State.RUNNING
        val waiting = state == WorkInfo.State.ENQUEUED || state == WorkInfo.State.BLOCKED
        val active = working || waiting
        // RUNNING work is not restartable. A queued legacy/blocked job can be
        // replaced explicitly by the user without deleting completed sections.
        refreshBusy = working
        if (infinityHomeActive) infinityRefresh.value = if (active) "${getString(R.string.home_catalog_refresh_v74)} ${refreshPercent}%" else getString(R.string.home_catalog_refresh_v74)
        refreshSpinner?.apply {
            visibility = if (active) View.VISIBLE else View.GONE
            isIndeterminate = false
            progress = refreshPercent.coerceIn(0, 95)
        }
        refreshButton?.apply {
            isEnabled = if (BuildConfig.CODE_ONLY_LOGIN) !active else !working
            text = if (waiting) {
                if (deviceKind == DeviceClass.Kind.PHONE) "↻ ${refreshPercent}%"
                else "استئناف التحديث ${refreshPercent}%"
            } else if (active) {
                if (deviceKind == DeviceClass.Kind.PHONE) "↻ ${refreshPercent}%"
                else "${getString(R.string.home_catalog_refresh_v74)} ${refreshPercent}%"
            } else if (deviceKind == DeviceClass.Kind.PHONE) "↻"
                else getString(R.string.home_catalog_refresh_v74)
            contentDescription = if (active) "${getString(R.string.home_catalog_refresh_running_v74)} ${refreshPercent}%"
                else getString(R.string.home_catalog_refresh_v74)
        }
        if (!refreshStartedHere && !active) {
            val last = refreshObservedProvider?.let { CatalogSyncState.lastSyncedAt(applicationContext, it) } ?: 0L
            refreshHint?.apply {
                if (last > 0L) {
                    text = getString(R.string.setting_last_refresh,
                        DeviceLocalTime.format(this@HomeActivity, last, "HH:mm"))
                    visibility = View.VISIBLE
                } else visibility = View.GONE
            }
            return
        }
        refreshHint?.apply {
            val stageLabel = when (refreshStage) {
                "LIVE" -> getString(R.string.home_live)
                "MOVIES" -> getString(R.string.home_movies)
                "SERIES" -> getString(R.string.home_series)
                "SAVE" -> "حفظ المكتبة"
                "PAUSED" -> "بعد انتهاء المشاهدة"
                else -> null
            }
            text = when (state) {
                WorkInfo.State.RUNNING -> when {
                    refreshStage == "SERIES" && refreshSeriesItems > 0 ->
                        "فحص المسلسلات • $refreshSeriesItems عنصر${if (refreshSourceRetries > 0) " • إعادة المحاولة $refreshSourceRetries" else ""}"
                    refreshAttempt > 0 -> "استكمال • ${stageLabel ?: "المكتبة"}"
                    stageLabel != null -> "تحديث • ${stageLabel}"
                    else -> getString(R.string.home_catalog_refresh_running_v74)
                }
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED ->
                    if (refreshAttempt > 0) "استكمال عند توفر الاتصال" else getString(R.string.home_catalog_refresh_waiting_v74)
                WorkInfo.State.SUCCEEDED -> "اكتمل التحديث 100%"
                WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> when (refreshError) {
                    "STORAGE" -> "المساحة غير كافية • تحقق من التخزين"
                    "SERIES_TIMEOUT", "TIMEOUT" -> "المصدر بطيء • انتهت المهلة • مكتبتك محفوظة"
                    "AUTH" -> "انتهت صلاحية الاتصال بالمصدر • تحقق من الكود"
                    "SOURCE_NOT_FOUND" -> "مسار المحتوى غير موجود لدى المصدر"
                    "RATE_LIMIT" -> "المصدر يحدّ الطلبات • أعد المحاولة لاحقاً"
                    "SERVER", "NETWORK", "DNS", "TLS" -> "تعذر الاتصال بالمصدر • مكتبتك محفوظة"
                    "BAD_RESPONSE", "FILTER_UNSUPPORTED" -> "رد المصدر غير متوافق • لم تتغير المكتبة"
                    "INTEGRITY", "EMPTY", "INCOMPLETE" -> "المصدر ناقص • لم يتم استبدال مكتبتك"
                    "COMMIT_TIMEOUT" -> "حفظ المكتبة تأخر • بياناتك السابقة محفوظة"
                    else -> "تعذر التحديث • اضغط لإعادة المحاولة"
                }
                else -> getString(R.string.home_catalog_refresh_waiting_v74)
            }
            visibility = View.VISIBLE
        }
        if (state == WorkInfo.State.SUCCEEDED || state == WorkInfo.State.FAILED || state == WorkInfo.State.CANCELLED) {
            refreshStartedHere = false
            if (state == WorkInfo.State.SUCCEEDED) refreshQuietHomeIfChanged()
        }
    }

    private fun buildSidebar() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        layoutDirection = uiDirection
        setPadding(dp(8), dp(12), dp(8), dp(12))
        clipChildren = false
        addView(ImageView(this@HomeActivity).apply {
            setImageResource(if (BuildConfig.CODE_ONLY_LOGIN) R.drawable.stream_logo else R.drawable.blofy_logo)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = if(BuildConfig.CODE_ONLY_LOGIN) "BLOFY STREAM" else "BLOFY PLAYER"
        }, LinearLayout.LayoutParams(dp(if (layoutSpec.compactIconRail) 52 else 72), dp(44)).apply { bottomMargin = dp(18) })
        addView(sideSelected(R.drawable.cinema_home, getString(R.string.home_home)))
        addView(sideAction("side_live", R.drawable.cinema_live, getString(R.string.home_live), contentIntent("live")))
        addView(sideAction("side_movies", R.drawable.cinema_movies, getString(R.string.home_movies), contentIntent("movie")))
        addView(sideAction("side_series", R.drawable.cinema_series, getString(R.string.home_series), contentIntent("series")))
        addView(sideAction("side_collections", R.drawable.cinema_collections, getString(R.string.home_collections), collectionIntent(SmartCollectionsActivity.MODE_TOP_RATED)))
        if (BuildConfig.CODE_ONLY_LOGIN) {
            addView(sideAction("side_library", R.drawable.cinema_download_arrow,
                getString(R.string.stream_library_title), Intent(this@HomeActivity, DownloadsActivity::class.java)))
        } else addView(sideAction("side_favorites", R.drawable.cinema_favorite,
            getString(R.string.home_favorites), Intent(this@HomeActivity, LibraryActivity::class.java)
                .putExtra(LibraryActivity.EXTRA_MODE, LibraryActivity.MODE_FAVORITES)))
        addView(sideAction("side_search", R.drawable.cinema_search, getString(R.string.home_search),
            Intent(this@HomeActivity, SearchActivity::class.java)))
        if (BuildConfig.CODE_ONLY_LOGIN) {
            addView(sideAction("side_ai", R.drawable.stream_ai_chat,
                getString(R.string.stream_chat_heading),
                Intent(this@HomeActivity, AiChatActivity::class.java)))
        }
        addView(sideAction("side_settings", R.drawable.cinema_settings, getString(R.string.home_settings), Intent(this@HomeActivity, SettingsActivity::class.java)))
    }

    private fun sideBase(icon: Int, label: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = if (layoutSpec.compactIconRail) Gravity.CENTER else Gravity.CENTER_VERTICAL
        layoutDirection = uiDirection; setPadding(dp(if (layoutSpec.compactIconRail) 4 else 10), 0, dp(if (layoutSpec.compactIconRail) 4 else 10), 0)
        contentDescription = label
        addView(ImageView(this@HomeActivity).apply {
            setImageResource(icon); imageTintList = ColorStateList.valueOf(TEXT_MUTED)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(if (layoutSpec.compactIconRail) 24 else 20), dp(if (layoutSpec.compactIconRail) 24 else 20)).apply { marginEnd = dp(if (layoutSpec.compactIconRail) 0 else 9) })
        addView(TextView(this@HomeActivity).apply {
            text = label; textSize = 13f; typeface = BlofyTvDesign.preferredTypeface(this)
            visibility = if (layoutSpec.compactIconRail) View.GONE else View.VISIBLE
            setTextColor(TEXT_PRIMARY); gravity = Gravity.START or Gravity.CENTER_VERTICAL
            isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -1, 1f))
    }.also {
        // STREAM has nine rail rows (including AI), rather than PLAYER's eight.
        // At 540dp the old 44+7dp rows plus logo clipped Settings.
        val compactStreamRail=BuildConfig.CODE_ONLY_LOGIN && remote && layoutSpec.height<=600
        it.layoutParams=LinearLayout.LayoutParams(-1,dp(if(compactStreamRail) 40 else railRowHeight)).apply {
            bottomMargin=dp(if(compactStreamRail) 4 else 7)
        }
    }

    private fun sideSelected(icon: Int, label: String) = sideBase(icon, label).apply {
        id = View.generateViewId(); tag = "side_home"
        isFocusable = true; isFocusableInTouchMode = remote; isClickable = true
        background = CinemaStyle.surface(this@HomeActivity)
        (getChildAt(0) as? ImageView)?.imageTintList = ColorStateList.valueOf(PURPLE_BRIGHT)
        (getChildAt(1) as? TextView)?.setTextColor(PURPLE_BRIGHT)
        setOnFocusChangeListener { view, focused ->
            view.background = CinemaStyle.surface(this@HomeActivity, focused)
            if (focused) FocusMemory.save(this@HomeActivity, SCREEN_KEY, "side_home")
        }
        setOnClickListener {
            this@HomeActivity.findViewById<View>(android.R.id.content)
                .findViewWithTag<ScrollView>("blofy_home_feed_scroll")?.scrollTo(0, 0)
            heroPrimary?.post { heroPrimary?.requestFocus() }
        }
        registerAction("side_home", this)
    }
    private fun sideAction(key: String, icon: Int, label: String, intent: Intent) = sideBase(icon, label).apply {
        id = View.generateViewId(); tag = key
        isFocusable = true; isFocusableInTouchMode = remote; isClickable = true
        background = transparentSurface(false)
        setOnFocusChangeListener { view, focused ->
            view.background = transparentSurface(focused)
            (getChildAt(0) as? ImageView)?.imageTintList = ColorStateList.valueOf(if (focused) PURPLE_BRIGHT else TEXT_MUTED)
            (getChildAt(1) as? TextView)?.setTextColor(if (focused) Color.WHITE else TEXT_MUTED)
            if (focused) FocusMemory.save(this@HomeActivity, SCREEN_KEY, key)
            animateFocus(view, focused, 1f, 0f, 0f)
        }
        setOnClickListener { startActivity(intent) }; registerAction(key, this)
    }

    private fun buildHero() = FrameLayout(this).apply {
        tag = "blofy_home_hero"
        clipToOutline = true; background = heroSurface()
        heroArtwork = ImageView(this@HomeActivity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; alpha = .88f
        }.also { addView(it, FrameLayout.LayoutParams(-1, -1)) }
        addView(View(this@HomeActivity).apply {
            val direction = if (layoutSpec.compact) GradientDrawable.Orientation.TOP_BOTTOM else if (uiDirection == View.LAYOUT_DIRECTION_RTL) GradientDrawable.Orientation.LEFT_RIGHT else GradientDrawable.Orientation.RIGHT_LEFT
            background = GradientDrawable(direction, intArrayOf(0x08090B10, 0xA9090B10.toInt(), 0xFA090B10.toInt()))
        }, FrameLayout.LayoutParams(-1, -1))
        val content = LinearLayout(this@HomeActivity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            layoutDirection = uiDirection
            setPadding(dp(18), dp(16), dp(18), dp(if (layoutSpec.compact) 26 else 16))
        }
        heroContent = content
        heroKicker = TextView(this@HomeActivity).apply {
            text = if(BuildConfig.CODE_ONLY_LOGIN) "BLOFY STREAM" else "BLOFY PLAYER"; textSize = 10f
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true); setTextColor(PURPLE_BRIGHT)
            gravity = Gravity.START; includeFontPadding = false
        }.also { content.addView(it) }
        heroTitle = TextView(this@HomeActivity).apply {
            text = getString(R.string.home_all_content)
            textSize = if (layoutSpec.compact || compactTv) 24f else if(tv.blofy.player.ui.common.StreamAppearance.cinema) 34f else 28f
            typeface = BlofyTvDesign.preferredTypeface(this, bold = true); setTextColor(Color.WHITE)
            gravity = Gravity.START; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false; setPadding(0, dp(5), 0, 0)
        }.also { content.addView(it) }
        heroMeta = TextView(this@HomeActivity).apply {
            text = getString(R.string.home_all_content_meta); textSize = 11f
            setTextColor(0xFFDDD3E9.toInt()); gravity = Gravity.START
            isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(5), 0, 0)
        }.also { content.addView(it) }
        heroRatingRow=LinearLayout(this@HomeActivity).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.START or Gravity.CENTER_VERTICAL
            layoutDirection=View.LAYOUT_DIRECTION_LTR
            visibility=View.GONE
        }.also {content.addView(it,LinearLayout.LayoutParams(-2,-2).apply {topMargin=dp(5)})}
        heroSubtitle = TextView(this@HomeActivity).apply {
            text = getString(R.string.home_all_content_subtitle); textSize = 12f
            setTextColor(TEXT_SECONDARY); gravity = Gravity.START
            maxLines = if(tv.blofy.player.ui.common.StreamAppearance.cinema && !layoutSpec.compact) 2 else 1; ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(6), 0, dp(7))
        }.also { content.addView(it) }
        heroDots = LinearLayout(this@HomeActivity).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = uiDirection
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }.also { addView(it, FrameLayout.LayoutParams(-2, dp(12), Gravity.BOTTOM or Gravity.END).apply { marginEnd = dp(20); bottomMargin = dp(12) }) }
        val row = LinearLayout(this@HomeActivity).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = uiDirection; gravity = Gravity.START
            clipChildren = false
        }
        heroPrimary = actionHeroButton(getString(R.string.home_watch_now), "hero_watch", true) { openHeroItem() }
        row.addView(heroPrimary, LinearLayout.LayoutParams(dp(104), dp(layoutSpec.actionHeight)).apply { marginEnd = dp(10) })
        row.addView(heroButton(getString(R.string.home_explore_movies), "hero_movies", contentIntent("movie"), false), LinearLayout.LayoutParams(dp(122), dp(layoutSpec.actionHeight)))
        content.addView(CinemaStyle.actionStrip(this@HomeActivity, row))
        val available = layoutSpec.width - layoutSpec.gutter * 2 - layoutSpec.railWidth - 22
        val contentWidth = if (layoutSpec.compact) -1 else dp((available * (if (BuildConfig.CODE_ONLY_LOGIN) .64f else .74f)).toInt().coerceAtLeast(280).coerceAtMost(available))
        addView(content, FrameLayout.LayoutParams(contentWidth, if (layoutSpec.compact) -2 else -1,
            Gravity.START or if (layoutSpec.compact) Gravity.BOTTOM else Gravity.TOP))
    }

    private fun actionHeroButton(label: String, key: String, primary: Boolean, action: () -> Unit) = Button(this).apply {
        id = View.generateViewId(); text = label
        CinemaStyle.styleButton(this, primary) { focused ->
            if (focused) FocusMemory.save(this@HomeActivity, SCREEN_KEY, key)
            if (key == "hero_watch") focusHomePreview(this, heroItem, focused)
        }
        setOnClickListener { action() }; registerAction(key, this)
    }
    private fun heroButton(label: String, key: String, intent: Intent, primary: Boolean) = actionHeroButton(label, key, primary) { startActivity(intent) }

    private fun addStory(row: LinearLayout, key: String, title: String, subtitle: String, intent: Intent) {
        val card = LinearLayout(this).apply {
            id = View.generateViewId(); orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM or Gravity.START; layoutDirection = uiDirection; setPadding(dp(16), dp(13), dp(16), dp(13)); background = storySurface(false); isFocusable = true; isFocusableInTouchMode = remote; isClickable = true
            addView(TextView(this@HomeActivity).apply { text = title; textSize = 15f; typeface = BlofyTvDesign.preferredTypeface(this, bold = true); setTextColor(TEXT_PRIMARY); gravity = Gravity.START })
            addView(TextView(this@HomeActivity).apply {
                text = subtitle
                textSize = 11f
                typeface = BlofyTvDesign.preferredTypeface(this)
                setTextColor(TEXT_MUTED)
                gravity = Gravity.START
            })
            setOnFocusChangeListener { view, focused -> view.background = storySurface(focused); childrenTextColor(this, focused); if (focused) FocusMemory.save(this@HomeActivity, SCREEN_KEY, key); animateFocus(view, focused, 1.015f, 0f, dp(10).toFloat()) }
            setOnClickListener { startActivity(intent) }
        }
        registerAction(key, card); row.addView(card, (if (layoutSpec.compact) LinearLayout.LayoutParams(dp(132), dp(76)) else LinearLayout.LayoutParams(0, -1, 1f)).apply { marginStart = dp(6); marginEnd = dp(6) })
    }

    private fun buildCompactHome(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = uiDirection
            setBackgroundColor(CinemaStyle.Background)
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; layoutDirection = uiDirection
            setPadding(dp(16), 0, dp(12), 0)
        }
        header.addView(ImageView(this).apply {
            setImageResource(if (BuildConfig.CODE_ONLY_LOGIN) R.drawable.stream_logo else R.drawable.blofy_logo); scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = if(BuildConfig.CODE_ONLY_LOGIN) "BLOFY STREAM" else "BLOFY PLAYER"
        }, LinearLayout.LayoutParams(dp(48), dp(44)))
        header.addView(TextView(this).apply {
            text = if(BuildConfig.CODE_ONLY_LOGIN) "BLOFY STREAM" else "BLOFY PLAYER"; textSize = 12f; setTextColor(TEXT_PRIMARY)
            typeface = BlofyTvDesign.preferredTypeface(this)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(buildRefreshControl(compact = true), LinearLayout.LayoutParams(dp(44), dp(48)).apply { marginEnd = dp(4) })
        header.addView(touchNav("mobile_search", R.drawable.cinema_search, getString(R.string.home_search),
            Intent(this, SearchActivity::class.java), iconOnly = true),
            LinearLayout.LayoutParams(dp(48), dp(48)))
        if (BuildConfig.CODE_ONLY_LOGIN) {
            header.addView(touchNav("mobile_ai", R.drawable.stream_ai_chat,
                getString(R.string.stream_chat_heading),
                Intent(this, AiChatActivity::class.java), iconOnly = true),
                LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        header.addView(touchNav("mobile_settings", R.drawable.cinema_settings, getString(R.string.home_settings),
            Intent(this, SettingsActivity::class.java), iconOnly = true), LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(header, LinearLayout.LayoutParams(-1, dp(52)))
        val tabs = LinearLayout(this).apply {
            layoutDirection = uiDirection; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
        }
        listOf("live" to R.string.home_live, "movie" to R.string.home_movies, "series" to R.string.home_series).forEach { (kind, label) ->
            tabs.addView(actionHeroButton(getString(label), "tab_" + kind, false) { startActivity(contentIntent(kind)) },
                LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        }
        root.addView(tabs, LinearLayout.LayoutParams(-1, dp(52)))
        val scroll = ScrollView(this).apply {
            tag = "blofy_home_feed_scroll"; isVerticalScrollBarEnabled = false
            isFocusable = false; isFocusableInTouchMode = false; overScrollMode = View.OVER_SCROLL_NEVER
        }
        val feed = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = uiDirection
            setPadding(dp(16), 0, dp(16), dp(16)); clipChildren = false; clipToPadding = false
        }
        homeFeed = feed
        feed.addView(buildHero(), LinearLayout.LayoutParams(-1, dp(layoutSpec.heroHeight)))
        scroll.addView(feed, FrameLayout.LayoutParams(-1, -2))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val bottom = LinearLayout(this).apply {
            tag = "blofy_home_bottom_nav"; layoutDirection = uiDirection
            setBackgroundColor(CinemaStyle.Surface); setPadding(dp(8), 0, dp(8), 0)
        }
        bottom.addView(touchNav("mobile_home", R.drawable.cinema_home, getString(R.string.home_home), null), LinearLayout.LayoutParams(0, -1, 1f))
        bottom.addView(touchNav("mobile_live", R.drawable.cinema_live, getString(R.string.home_live), contentIntent("live")), LinearLayout.LayoutParams(0, -1, 1f))
        bottom.addView(touchNav("mobile_library", R.drawable.cinema_favorite,
            getString(if (BuildConfig.CODE_ONLY_LOGIN) R.string.stream_library_title else R.string.home_favorites),
            if (BuildConfig.CODE_ONLY_LOGIN) Intent(this, DownloadsActivity::class.java)
            else Intent(this, LibraryActivity::class.java).putExtra(LibraryActivity.EXTRA_MODE, LibraryActivity.MODE_FAVORITES)),
            LinearLayout.LayoutParams(0, -1, 1f))
        bottom.addView(touchNav("mobile_collections", R.drawable.cinema_collections, getString(R.string.home_collections),
            collectionIntent(SmartCollectionsActivity.MODE_TOP_RATED)), LinearLayout.LayoutParams(0, -1, 1f))
        root.addView(bottom, LinearLayout.LayoutParams(-1, dp(60)))
        return root
    }

    private fun touchNav(key: String, icon: Int, label: String, intent: Intent?, iconOnly: Boolean = false) = LinearLayout(this).apply {
        tag = key; orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        isFocusable = true; isFocusableInTouchMode = false; isClickable = true
        contentDescription = label; isSelected = key == "mobile_home"
        addView(ImageView(this@HomeActivity).apply {
            setImageResource(icon); imageTintList = ColorStateList.valueOf(if (key == "mobile_home") PURPLE_BRIGHT else TEXT_MUTED)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(20), dp(20)))
        if (!iconOnly) addView(TextView(this@HomeActivity).apply {
            text = label; textSize = 10f; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
            setTextColor(if (key == "mobile_home") PURPLE_BRIGHT else TEXT_MUTED)
            setPadding(0, dp(4), 0, 0); gravity = Gravity.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(-1, -2))
        setOnFocusChangeListener { view, focused -> view.background = transparentSurface(focused) }
        setOnClickListener { if (intent != null) startActivity(intent) else findViewById<View>(android.R.id.content).findViewWithTag<ScrollView>("blofy_home_feed_scroll")?.smoothScrollTo(0, 0) }
        registerAction(key, this)
    }

    private fun contentIntent(kind: String): Intent = if (BuildConfig.CODE_ONLY_LOGIN || deviceKind == DeviceClass.Kind.TV) {
        // STREAM must not use the legacy mobile screen that collects/sorts an
        // entire 100k-item section in memory. Both viewers below implement
        // cursor-based Room paging and already adapt to phone/tablet layouts.
        if (kind == "live") Intent(this, ContentBrowserActivity::class.java).putExtra(ContentBrowserActivity.EXTRA_KIND, kind)
        else if (BuildConfig.INFINITY_REBUILD && kind in setOf("movie", "series")) Intent(this, tv.blofy.player.infinity.InfinityCatalogActivity::class.java).putExtra("kind", kind)
        else Intent(this, PosterCatalogActivity::class.java).putExtra(PosterCatalogActivity.EXTRA_KIND, kind)
    } else Intent(this, MobileContentActivity::class.java).putExtra(MobileContentActivity.EXTRA_KIND, kind)

    private fun collectionIntent(mode: String): Intent = Intent(this, SmartCollectionsActivity::class.java).putExtra(SmartCollectionsActivity.EXTRA_MODE, mode)
    private fun animateFocus(view: View, focused: Boolean, scale: Float, translateX: Float, elevation: Float) {
        val targetScale = if (focused) tv.blofy.player.ui.common.TvUiTuning.focusScale(view.context, scale) else 1f
        val targetX = if (focused && !tv.blofy.player.ui.common.TvUiTuning.reducedMotion(view.context)) translateX else 0f
        val targetZ = if (focused) tv.blofy.player.ui.common.TvUiTuning.focusElevation(view.context, elevation) else 0f
        view.animate().cancel()
        view.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .translationX(targetX)
            .translationZ(targetZ)
            .alpha(if (focused) 1f else .97f)
            .setDuration(tv.blofy.player.ui.common.TvUiTuning.focusDuration(view.context, focused))
            .start()
    }

    private fun registerAction(key: String, view: View) { actionViews[key] = view; if (firstAction == null) firstAction = view }
    private fun restoreFocus() { if (deviceKind != DeviceClass.Kind.TV) return; val saved = FocusMemory.restore(this, SCREEN_KEY); val target = saved?.let { actionViews[it] } ?: firstAction ?: actionViews.values.firstOrNull(); target?.post { target.requestFocus() } }
    private fun restoreDynamicFocus() { if (deviceKind != DeviceClass.Kind.TV) return; val saved = FocusMemory.restore(this, SCREEN_KEY) ?: return; actionViews[saved]?.post { actionViews[saved]?.requestFocus() } }
    private fun childrenTextColor(layout: LinearLayout, focused: Boolean) { for (i in 0 until layout.childCount) (layout.getChildAt(i) as? TextView)?.setTextColor(if (focused) Color.WHITE else if (i == layout.childCount - 1) PURPLE_BRIGHT else TEXT_PRIMARY) }

    private fun roundedColor(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply { cornerRadius = dp(radius).toFloat(); setColor(color); stroke?.let { setStroke(dp(1), it) } }
    private fun surface(focused: Boolean) = CinemaStyle.surface(this, focused, radiusDp = 14)
    private fun selectedSurface() = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
        if (tv.blofy.player.ui.common.StreamAppearance.ocean) intArrayOf(0xFF177F86.toInt(), 0xFF104A59.toInt())
        else intArrayOf(0xFF8D4AE2.toInt(), 0xFF502779.toInt())).apply {
        cornerRadius = dp(15).toFloat()
        setStroke(dp(1), if (tv.blofy.player.ui.common.StreamAppearance.ocean) 0xFF7FF3DE.toInt() else 0xFFC9A1F4.toInt())
    }
    private fun transparentSurface(focused: Boolean) = if (focused) {
        GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            if (tv.blofy.player.ui.common.StreamAppearance.ocean)
                intArrayOf(0xFF1A5C65.toInt(), 0xFF103A49.toInt(), 0xFF09252F.toInt())
            else intArrayOf(0xFF51306F.toInt(), 0xFF2B1A3D.toInt(), 0xFF1B1226.toInt())
        ).apply {
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), BlofyTvDesign.FocusStroke)
        }
    } else roundedColor(Color.TRANSPARENT, 10)
    private fun heroSurface() = CinemaStyle.surface(this, radiusDp = 16)
    private fun promoSurface() = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
        if (tv.blofy.player.ui.common.StreamAppearance.ocean) intArrayOf(0xFF164A54.toInt(), 0xFF0B2935.toInt(), 0xFF071B25.toInt())
        else intArrayOf(0xFF4B276A.toInt(), 0xFF20142E.toInt(), 0xFF121019.toInt())).apply {
        cornerRadius = dp(20).toFloat()
        setStroke(dp(1), if (tv.blofy.player.ui.common.StreamAppearance.ocean) 0xFF287D84.toInt() else 0xFF7F56A0.toInt())
    }
    private fun featuredSurface(focused: Boolean) = CinemaStyle.surface(this, focused, radiusDp = 18)
    private fun posterSurface(focused: Boolean) = CinemaStyle.surface(this,focused,radiusDp=10)
    private fun storySurface(focused: Boolean) = CinemaStyle.surface(this, focused, radiusDp = 14)
    private fun compactTile(focused: Boolean) = CinemaStyle.surface(this, focused, radiusDp = 16)
    private fun skeletonSurface() = GradientDrawable(GradientDrawable.Orientation.TL_BR,
        if (tv.blofy.player.ui.common.StreamAppearance.ocean) intArrayOf(0xFF173744.toInt(), 0xFF0C2530.toInt())
        else intArrayOf(0xFF2B2137.toInt(), 0xFF18131F.toInt())).apply {
        cornerRadius = dp(16).toFloat()
        setStroke(dp(1), if (tv.blofy.player.ui.common.StreamAppearance.ocean) 0xFF2C6270.toInt() else 0xFF43344F.toInt())
    }
    private fun title(value: String, size: Float) = TextView(this).apply { text = value; textSize = size; typeface = BlofyTvDesign.preferredTypeface(this, bold = true); setTextColor(TEXT_PRIMARY); gravity = Gravity.START }
    private fun subtitle(value: String, bottom: Int) = TextView(this).apply { text = value; textSize = 15f; setTextColor(PURPLE_BRIGHT); gravity = Gravity.START; setPadding(0, dp(4), 0, bottom) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val SCREEN_KEY = "home"
        private const val HERO_ROTATION_MS = 8_000L
        private val PURPLE_BRIGHT get() = if (tv.blofy.player.ui.common.StreamAppearance.ocean) 0xFF46E4D0.toInt() else Color.rgb(184, 160, 237)
        private val TEXT_PRIMARY get() = if (tv.blofy.player.ui.common.StreamAppearance.ocean) 0xFFF1FFFB.toInt() else Color.rgb(249, 247, 252)
        private val TEXT_SECONDARY get() = if (tv.blofy.player.ui.common.StreamAppearance.ocean) 0xFFD6F2F1.toInt() else Color.rgb(224, 216, 232)
        private val TEXT_MUTED get() = if (tv.blofy.player.ui.common.StreamAppearance.ocean) 0xFFA6C5CB.toInt() else Color.rgb(154, 162, 177)
    }
}
