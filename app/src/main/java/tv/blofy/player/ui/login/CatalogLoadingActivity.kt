package tv.blofy.player.ui.login

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.widget.ScrollView
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import tv.blofy.player.data.StreamCatalogDeltaWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import tv.blofy.player.data.preparation.CatalogLoadAttempt
import tv.blofy.player.data.preparation.CatalogLoadPersistence
import tv.blofy.player.R
import tv.blofy.player.BuildConfig
import tv.blofy.player.core.device.DeviceClass
import tv.blofy.player.core.identity.PortalPlaylistClient
import tv.blofy.player.data.CatalogSyncState
import tv.blofy.player.data.LocalStorageManager
import tv.blofy.player.data.PlaylistManager
import tv.blofy.player.data.PlaylistSyncPolicy
import tv.blofy.player.data.PlaylistSyncProgress
import tv.blofy.player.data.PlaylistSyncStage
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.data.preparation.FullCatalogPreparer
import tv.blofy.player.data.preparation.FullLibrarySyncWorker
import tv.blofy.player.data.remote.XtreamClient
import tv.blofy.player.ui.catalog.ArtworkLoader
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.TvUiTuning
import tv.blofy.player.ui.home.HomeActivity
import java.util.UUID
import java.util.Locale

class CatalogLoadingActivity : AppCompatActivity() {
    private lateinit var retryButton: Button
    private lateinit var cachedButton: Button
    private var loadJob: Job? = null
    private var forceRefreshOnRetry = false
    private var displayedPercent = 0
    private var lastContentStage: PlaylistSyncStage? = null
    private var progressPulseJob: Job? = null
    private var lastCatalogActivityAtMs = 0L
    private var catalogRowsRead = 0
    private lateinit var percent: TextView
    private lateinit var stage: TextView
    private lateinit var progressMeta: TextView
    private lateinit var progress: ProgressBar
    private lateinit var serverStep: TextView
    private lateinit var contentStep: TextView
    private lateinit var prepareStep: TextView
    private lateinit var readyStep: TextView
    private lateinit var deviceKind: DeviceClass.Kind

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        deviceKind = DeviceClass.detect(this)
        TvUiTuning.enter(this)
        buildUi()
        val providerId = intent.getStringExtra(EXTRA_PROVIDER_ID).orEmpty()
        if (providerId.isBlank()) {
            fail(getString(R.string.catalog_provider_missing))
            return
        }
        val forceRefresh = intent.getBooleanExtra(EXTRA_FORCE_REFRESH, false)
        retryButton.setOnClickListener { startLoading(providerId, forceRefreshOnRetry) }
        cachedButton.setOnClickListener { openCommittedCatalogInstead(providerId) }
        startLoading(providerId, forceRefresh)
    }

    /** Cancel a stuck refresh and wait for rollback before reading the previously saved catalog. */
    private fun openCommittedCatalogInstead(providerId: String) {
        if (cachedButton.visibility != View.VISIBLE || !cachedButton.isEnabled) return
        cachedButton.isEnabled = false
        lifecycleScope.launch {
            try {
                loadJob?.cancelAndJoin()
                val hasCommitted = withContext(Dispatchers.IO) {
                    CatalogLoadPersistence.hasCommittedCatalog(applicationContext,
                        BlofyDatabase.get(applicationContext).dao(), providerId)
                }
                if (hasCommitted) openHome(providerId)
                else fail(getString(R.string.catalog_prepare_failed))
            } finally {
                cachedButton.isEnabled = true
            }
        }
    }

    private fun startLoading(providerId: String, forceRefresh: Boolean) {
        if (loadJob?.isActive == true) return
        forceRefreshOnRetry = forceRefresh
        retryButton.visibility = View.GONE
        cachedButton.visibility = View.GONE
        stage.setTextColor(BlofyTvDesign.TextPrimary)
        if (BuildConfig.CODE_ONLY_LOGIN) stage.background = null
        displayedPercent = 0 // A retry is a new attempt; monotonicity holds within each attempt.
        lastContentStage = null
        lastCatalogActivityAtMs = SystemClock.elapsedRealtime()
        catalogRowsRead = 0
        progressPulseJob?.cancel()
        if (tv.blofy.player.BuildConfig.CODE_ONLY_LOGIN) {
            progressPulseJob = lifecycleScope.launch {
                while (true) {
                    delay(10_000L)
                    val idleSeconds = (SystemClock.elapsedRealtime() - lastCatalogActivityAtMs) / 1000L
                    if (idleSeconds < 30L) continue
                    if (progress.isIndeterminate || displayedPercent in 90..99) {
                        // This is elapsed time, NOT a fabricated download percentage.
                        progressMeta.text = getString(R.string.catalog_final_waiting, idleSeconds)
                        progressMeta.visibility = View.VISIBLE
                        continue
                    }
                    val currentStage = lastContentStage ?: continue
                    if (displayedPercent !in 1..29) continue
                    // The percentage represents completed work. Don't fake percentage advances:
                    // tell viewers a large response is still pending and preserve all saved sections.
                    val sectionLabel = when (currentStage) {
                        PlaylistSyncStage.MOVIES -> getString(R.string.catalog_stage_movies)
                        PlaylistSyncStage.LIVE -> getString(R.string.catalog_stage_live)
                        PlaylistSyncStage.SERIES -> getString(R.string.catalog_stage_series)
                        else -> getString(R.string.catalog_preflight)
                    }
                    progressMeta.text = getString(R.string.stream_ui_items_waiting, sectionLabel,
                        String.format(Locale.US, "%,d", catalogRowsRead), idleSeconds)
                    progressMeta.visibility = View.VISIBLE
                }
            }
        }
        render(1, getString(R.string.catalog_preflight))
        loadJob = lifecycleScope.launch {
            var preflight = true
            CatalogLoadAttempt.run(
                onTimeout = { fail(getString(if (preflight) R.string.catalog_preflight_timeout else R.string.catalog_prepare_failed)) },
                onFailure = { fail(preparationMessage(it)) }
            ) {
                CatalogLoadPersistence.withProviderLock(providerId) {
                    if (!tv.blofy.player.BuildConfig.CODE_ONLY_LOGIN) {
                        PortalPlaylistClient.ensureSubscriberConnection(applicationContext,
                            tv.blofy.player.BuildConfig.ACTIVATION_BASE_URL,
                            BlofyDatabase.get(applicationContext).dao(), providerId)
                    }
                    val hasCachedCatalog = withTimeout(20_000L) {
                        withContext(Dispatchers.IO) {
                            CatalogLoadPersistence.hasCommittedCatalog(applicationContext, BlofyDatabase.get(applicationContext).dao(), providerId)
                        }
                    }
                    preflight = false
                    cachedButton.visibility = if (hasCachedCatalog && forceRefresh) View.VISIBLE else View.GONE
                    val catalogReady = CatalogSyncState.isReady(applicationContext, providerId)
                    if (!forceRefresh && hasCachedCatalog &&
                        (BuildConfig.CODE_ONLY_LOGIN || CatalogSyncState.isEntryReady(applicationContext, providerId))) {
                        openHome(providerId)
                    } else if (!forceRefresh && catalogReady && hasCachedCatalog) {
                        // Non-STREAM apps may need the optional prepared Home cache;
                        // STREAM always enters from the saved server catalogue immediately.
                        if (!BuildConfig.CODE_ONLY_LOGIN) awaitEntryReadyCache(providerId)
                        openHome(providerId)
                    } else if (BuildConfig.CODE_ONLY_LOGIN && providerId == tv.blofy.player.core.identity.StreamCodeSession.providerId && forceRefresh && hasCachedCatalog) {
                        // STREAM 56 refresh from Settings uses the same login
                        // loader UI, but NOT the obsolete 95% full-catalog Room
                        // replacement. Server-side delta pages commit quietly.
                        syncStreamDelta(providerId)
                    } else {
                        if (!hasCachedCatalog) CatalogSyncState.markPending(applicationContext, providerId)
                        sync(providerId, forceRefresh)
                    }
                }
            }
        }
    }

    private fun preparationMessage(error: Throwable): String = when (error) {
        is FullCatalogPreparer.Incomplete -> error.message.orEmpty()
        is ArtworkLoader.StorageFull -> error.message.orEmpty()
        else -> getString(R.string.catalog_prepare_failed)
    }

    private fun buildUi() {
        fun u(v: Int) = TvUiTuning.dp(this, v)
        fun s(v: Float) = TvUiTuning.sp(this, v)
        val compact = deviceKind == DeviceClass.Kind.PHONE
        val tablet = deviceKind == DeviceClass.Kind.TABLET
        val shortTv = deviceKind == DeviceClass.Kind.TV && resources.configuration.screenHeightDp in 1..620
        val screenWidthDp = resources.configuration.screenWidthDp.takeIf { it > 0 } ?: resources.configuration.smallestScreenWidthDp

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(
                u(if (compact) 14 else if (tablet) 28 else if (shortTv) 38 else 72),
                u(if (compact) 16 else if (shortTv) 18 else 40),
                u(if (compact) 14 else if (tablet) 28 else if (shortTv) 38 else 72),
                u(if (compact) 16 else if (shortTv) 18 else 40)
            )
            background = AppCompatResources.getDrawable(this@CatalogLoadingActivity, R.drawable.blofy_home_background)
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(
                u(if (compact) 20 else if (tablet) 34 else if (shortTv) 34 else 52),
                u(if (compact) 22 else if (shortTv) 22 else 34),
                u(if (compact) 20 else if (tablet) 34 else if (shortTv) 34 else 52),
                u(if (compact) 22 else if (shortTv) 22 else 34)
            )
            background = if (BuildConfig.CODE_ONLY_LOGIN) streamSurface(26, 0xFF102E3B.toInt(), 0xFF081D28.toInt(), 0xFF315863.toInt())
                else BlofyTvDesign.glassSurface(u(BlofyTvDesign.PanelRadius).toFloat())
            elevation = u(6).toFloat()
        }
        panel.addView(ImageView(this).apply {
            setImageResource(if (BuildConfig.CODE_ONLY_LOGIN) R.drawable.stream_logo else R.drawable.blofy_logo)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            adjustViewBounds = true
        }, LinearLayout.LayoutParams(u(if (compact) 128 else if (shortTv) 154 else 196), u(if (compact) 70 else if (shortTv) 82 else 108)))
        panel.addView(TextView(this).apply {
            text = getString(R.string.catalog_title)
            BlofyTvDesign.applyTitle(this)
            textSize = s(if (compact) 23f else if (tablet) 27f else if (shortTv) 27f else 30f)
            gravity = Gravity.CENTER
            setPadding(0, u(4), 0, u(4))
        })
        panel.addView(TextView(this).apply {
            text = getString(R.string.catalog_subtitle)
            BlofyTvDesign.applyBody(this)
            textSize = s(if (compact) 12f else 14f)
            setTextColor(BlofyTvDesign.TextMuted)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, u(if (compact) 12 else if (shortTv) 12 else 20))
        })

        val progressRow = LinearLayout(this).apply {
            orientation = if (compact) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(u(if (compact) 14 else 20), u(if (compact) 12 else if (shortTv) 11 else 16), u(if (compact) 14 else 20), u(if (compact) 12 else if (shortTv) 11 else 16))
            background = progressCardBackground()
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            if (BuildConfig.CODE_ONLY_LOGIN) {
                progressDrawable = streamProgressDrawable()
                indeterminateTintList = ColorStateList.valueOf(BlofyTvDesign.PurpleBright)
            } else {
                progressTintList = ColorStateList.valueOf(BlofyTvDesign.PurpleBright)
                progressBackgroundTintList = ColorStateList.valueOf(BlofyTvDesign.Divider)
            }
        }
        if (compact) {
            progressRow.addView(progress, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, u(12)).apply {
                bottomMargin = u(8)
            })
        } else {
            progressRow.addView(progress, LinearLayout.LayoutParams(0, u(16), 1f).apply { marginEnd = u(20) })
        }
        percent = TextView(this).apply {
            text = "0%"
            textSize = s(if (compact) 30f else if (shortTv) 33f else 36f)
            typeface = BlofyTvDesign.DisplayTypeface
            setTextColor(BlofyTvDesign.TextPrimary)
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            textDirection = View.TEXT_DIRECTION_LTR
            includeFontPadding = false
            background = percentBadgeBackground()
        }
        progressRow.addView(percent, if (compact) {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, u(48))
        } else {
            LinearLayout.LayoutParams(u(if (shortTv) 102 else 112), u(if (shortTv) 52 else 58))
        })
        panel.addView(progressRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, u(if (compact) 86 else if (shortTv) 76 else 88)).apply {
            bottomMargin = u(if (compact) 6 else if (shortTv) 6 else 10)
        })

        stage = TextView(this).apply {
            text = getString(R.string.catalog_connecting)
            BlofyTvDesign.applyHeading(this)
            textSize = s(if (compact) 16f else if (shortTv) 19f else 21f)
            gravity = Gravity.CENTER
            setPadding(u(12), u(8), u(12), u(8))
        }
        panel.addView(stage, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = u(5) })
        progressMeta = TextView(this).apply {
            visibility = View.GONE
            textSize = s(if (compact) 11f else 12.5f)
            typeface = BlofyTvDesign.MediumTypeface
            setTextColor(BlofyTvDesign.PurpleSoft)
            gravity = Gravity.CENTER
            layoutDirection = resources.configuration.layoutDirection
            textDirection = View.TEXT_DIRECTION_LOCALE
            includeFontPadding = false
        }
        panel.addView(progressMeta, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = u(5) })
        panel.addView(TextView(this).apply {
            text = getString(R.string.catalog_note)
            BlofyTvDesign.applyCaption(this)
            textSize = s(if (compact) 11f else 12.5f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, u(if (compact) 14 else if (shortTv) 10 else 22))
        })

        val steps = LinearLayout(this).apply {
            orientation = if (compact) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = resources.configuration.layoutDirection
        }
        serverStep = step(getString(R.string.catalog_step_server))
        contentStep = step(getString(R.string.catalog_step_content))
        prepareStep = step(getString(R.string.catalog_step_prepare))
        readyStep = step(getString(R.string.catalog_step_ready))
        steps.addView(serverStep, stepParams(compact))
        steps.addView(contentStep, stepParams(compact))
        steps.addView(prepareStep, stepParams(compact))
        steps.addView(readyStep, stepParams(compact))

        retryButton = Button(this).apply {
            text = getString(R.string.catalog_retry)
            isAllCaps = false
            visibility = View.GONE
            isFocusable = true
            isFocusableInTouchMode = deviceKind == DeviceClass.Kind.TV
            if (BuildConfig.CODE_ONLY_LOGIN) styleStreamButton(this, true)
            else if (deviceKind == DeviceClass.Kind.TV) {
                BlofyTvDesign.installTvFocus(this, u(16).toFloat(), 1.02f, true) {}
            }
        }
        panel.addView(retryButton, LinearLayout.LayoutParams(
            if (compact) LinearLayout.LayoutParams.MATCH_PARENT else u(320),
            u(if (compact) 50 else 54)
        ).apply { bottomMargin = u(if (compact) 8 else 10) })
        cachedButton = Button(this).apply {
            text = getString(R.string.catalog_open_saved)
            isAllCaps = false
            visibility = View.GONE
            isFocusable = true
            isFocusableInTouchMode = deviceKind == DeviceClass.Kind.TV
            if (BuildConfig.CODE_ONLY_LOGIN) styleStreamButton(this, false)
            else if (deviceKind == DeviceClass.Kind.TV) {
                BlofyTvDesign.installTvFocus(this, u(16).toFloat(), 1.02f, true) {}
            }
        }
        panel.addView(cachedButton, LinearLayout.LayoutParams(
            if (compact) LinearLayout.LayoutParams.MATCH_PARENT else u(320),
            u(if (compact) 50 else 54)
        ).apply { bottomMargin = u(if (compact) 8 else 10) })
        panel.addView(steps, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            if (compact) LinearLayout.LayoutParams.WRAP_CONTENT else u(if (shortTv) 50 else 60)
        ))

        val panelWidth = when {
            compact -> LinearLayout.LayoutParams.MATCH_PARENT
            tablet -> u(minOf(760, (screenWidthDp - 56).coerceAtLeast(520)))
            else -> u(minOf(980, (screenWidthDp - 120).coerceAtLeast(680)))
        }
        root.addView(panel, LinearLayout.LayoutParams(panelWidth, LinearLayout.LayoutParams.WRAP_CONTENT))
        if (BuildConfig.CODE_ONLY_LOGIN && compact) {
            setContentView(ScrollView(this).apply {
                isFillViewport = true
                isVerticalScrollBarEnabled = false
                addView(root, android.widget.FrameLayout.LayoutParams(-1, -2))
            })
        } else setContentView(root)
    }

    private fun streamSurface(radius: Int, start: Int, end: Int, border: Int) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(start, end)
    ).apply {
        cornerRadius = TvUiTuning.dp(this@CatalogLoadingActivity, radius).toFloat()
        setStroke(TvUiTuning.dp(this@CatalogLoadingActivity, 1), border)
    }

    private fun streamProgressDrawable(): LayerDrawable {
        val radius = TvUiTuning.dp(this, 10).toFloat()
        val track = GradientDrawable().apply { setColor(0xFF254450.toInt()); cornerRadius = radius }
        val fill = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xFF199DB1.toInt(), 0xFF46E5D1.toInt())).apply { cornerRadius = radius }
        return LayerDrawable(arrayOf(track, ClipDrawable(fill, Gravity.LEFT, ClipDrawable.HORIZONTAL))).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
    }

    private fun styleStreamButton(button: Button, primary: Boolean) = button.apply {
        typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
        textSize = TvUiTuning.sp(this@CatalogLoadingActivity, 16f)
        stateListAnimator = null
        backgroundTintList = null
        setTextColor(if (primary) 0xFF071F28.toInt() else BlofyTvDesign.TextPrimary)
        val normal = if (primary) streamSurface(16, 0xFF5CE5D4.toInt(), 0xFF2AB8BD.toInt(), 0xFF66DDCF.toInt())
            else streamSurface(16, 0xFF193B47.toInt(), 0xFF102B36.toInt(), 0xFF48727D.toInt())
        val focused = if (primary) streamSurface(16, 0xFFB1FFF1.toInt(), 0xFF60E4D7.toInt(), 0xFFFFFFFF.toInt())
            else streamSurface(16, 0xFF285C68.toInt(), 0xFF19424F.toInt(), 0xFFB1FFF1.toInt())
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_pressed), focused)
            addState(intArrayOf(), normal)
        }
    }

    private fun step(label: String) = TextView(this).apply {
        text = getString(R.string.catalog_step_state, "○", label)
        textSize = TvUiTuning.sp(this@CatalogLoadingActivity, if (deviceKind == DeviceClass.Kind.PHONE) 11.5f else 12.5f)
        typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
        setTextColor(BlofyTvDesign.TextMuted)
        gravity = Gravity.CENTER
        background = stepBackground(false, false)
        setPadding(TvUiTuning.dp(this@CatalogLoadingActivity, 8), 0, TvUiTuning.dp(this@CatalogLoadingActivity, 8), 0)
    }

    private fun stepParams(compact: Boolean) = if (compact) {
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, TvUiTuning.dp(this, 32)).apply {
            topMargin = TvUiTuning.dp(this@CatalogLoadingActivity, 2)
        }
    } else {
        LinearLayout.LayoutParams(0, TvUiTuning.dp(this, if (resources.configuration.screenHeightDp in 1..620) 44 else 50), 1f).apply {
            marginStart = TvUiTuning.dp(this@CatalogLoadingActivity, 5)
            marginEnd = TvUiTuning.dp(this@CatalogLoadingActivity, 5)
        }
    }

    /** No network progress percentage is invented: delta pages are real work. */
    private suspend fun syncStreamDelta(providerId: String) {
        render(5, getString(R.string.catalog_start_refresh))
        progress.isIndeterminate = true
        percent.text = "…"
        progressMeta.visibility = View.VISIBLE
        progressMeta.text = if (streamArabic()) "يمكنك متابعة المشاهدة أثناء تحديث المكتبة"
            else "Your saved library stays available while updating"
        StreamCatalogDeltaWorker.enqueue(applicationContext, providerId, automatic = false)
        val work = WorkManager.getInstance(applicationContext)
        val startedAt = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - startedAt < 4 * 60_000L) {
            currentCoroutineContext().ensureActive()
            val works = withContext(Dispatchers.IO) {
                work.getWorkInfosForUniqueWork(StreamCatalogDeltaWorker.workName(providerId)).get()
            }
            val state = works.firstOrNull { !it.state.isFinished } ?: works.firstOrNull()
            when (state?.state) {
                WorkInfo.State.SUCCEEDED -> {
                    render(100, getString(R.string.catalog_complete))
                    delay(160L)
                    openHome(providerId)
                    return
                }
                WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                    render(30, getString(R.string.catalog_refresh_kept))
                    openHome(providerId)
                    return
                }
                else -> {
                    val kind = state?.progress?.getString(StreamCatalogDeltaWorker.KEY_KIND)
                    val count = state?.progress?.getInt(StreamCatalogDeltaWorker.KEY_APPLIED,0) ?: 0
                    val type = when(kind) {
                        "live" -> getString(R.string.catalog_stage_live)
                        "movie" -> getString(R.string.catalog_stage_movies)
                        "series" -> getString(R.string.catalog_stage_series)
                        else -> getString(R.string.catalog_preflight)
                    }
                    stage.text = type
                    progressMeta.text = if (count > 0)
                        (if (streamArabic()) "تمت معالجة $count عنصر • مكتبتك محفوظة"
                         else "$count titles checked • saved library is safe")
                    else (if (streamArabic()) "جارٍ فحص المحتوى الجديد • مكتبتك محفوظة"
                          else "Checking new titles • saved library is safe")
                }
            }
            delay(1300L)
        }
        // A large first incremental sweep can continue off-screen. Never
        // trap a TV viewer waiting for thousands of small delta pages.
        render(30, getString(R.string.catalog_refresh_kept))
        openHome(providerId)
    }

    private fun streamArabic(): Boolean =
        androidx.core.os.ConfigurationCompat.getLocales(resources.configuration)[0]?.language == "ar"

    private suspend fun sync(providerId: String, forceRefresh: Boolean) {
        val dao = BlofyDatabase.get(applicationContext).dao()
        val target = withTimeout(20_000L) {
            withContext(Dispatchers.IO) { dao.provider(providerId) }
        } ?: return fail(getString(R.string.catalog_provider_not_found))
        val firstLoad = withTimeout(20_000L) {
            withContext(Dispatchers.IO) {
                !CatalogSyncState.isReady(applicationContext, providerId) || !dao.hasStreamsForProvider(providerId)
            }
        }
        val pendingSource = if (firstLoad || BuildConfig.CODE_ONLY_LOGIN) null else withContext(Dispatchers.IO) {
            PortalPlaylistClient.pendingSource(applicationContext, dao, providerId)
        }
        val source = pendingSource ?: target
        val explicitSourceReplacement = CatalogLoadPersistence.isApprovedSourceReplacement(
            forceRefresh, pendingSource, intent.getStringExtra(EXTRA_APPROVED_SOURCE_FINGERPRINT)
        )

        // A staged refresh temporarily duplicates catalog rows. Clean disposable cache first and
        // refuse the refresh if there is not enough disk headroom; the existing catalog stays safe.
        if (!firstLoad) {
            val storageReady = withContext(Dispatchers.IO) {
                LocalStorageManager.prepareForCatalogRefresh(applicationContext)
            }
            if (!storageReady) {
                render(30, getString(R.string.catalog_refresh_kept))
                stage.setTextColor(BlofyTvDesign.Mint)
                Toast.makeText(this, getString(R.string.storage_cleanup_message), Toast.LENGTH_LONG).show()
                openHome(providerId)
                return
            }
        }

        val syncProvider: ProviderEntity = if (firstLoad) {
            source.copy(enabled = true, updatedAt = System.currentTimeMillis())
        } else {
            source.copy(id = UUID.randomUUID().toString(), enabled = false)
        }
        val persistence = CatalogLoadPersistence(applicationContext, dao, target, syncProvider.id, firstLoad)
        try {
            render(5, getString(if (firstLoad) R.string.catalog_start_full else R.string.catalog_start_refresh))
            persistence.prepareFirstImport()
            val result = PlaylistSyncPolicy.run {
                withContext(Dispatchers.IO) {
                    PlaylistManager(XtreamClient.api, dao).syncAll(syncProvider,
                        completedSections = persistence.completedSections,
                        onSectionComplete = persistence::sectionCompleted) { p ->
                        withContext(Dispatchers.Main.immediate) { renderProgress(p) }
                    }
                }
            }
            check(result.freshItemCount > 0) { getString(R.string.catalog_invalid_content) }
            if (result.failedSectionCount != 0) {
                android.util.Log.w("BlofyCatalog", "Catalog incomplete sections=${result.failedSectionCount} reason=${result.failureCode ?: "UNKNOWN"} mode=${if (providerId == tv.blofy.player.core.identity.StreamCodeSession.providerId) "CODE" else "EXTERNAL"}")
            }
            check(result.failedSectionCount == 0) { getString(R.string.catalog_section_failed) }
            val savingLabel = getString(if (firstLoad) R.string.catalog_finishing else R.string.catalog_saving_refresh)
            render(30, savingLabel)
            // SQLite commit has no measurable percentage. Keep the completed download checkpoint internally,
            // but replace the frozen number with an explicit indeterminate state until measurable preparation resumes.
            progress.isIndeterminate = true
            percent.text = "…"
            val commit: suspend () -> Unit = {
                persistence.commit {
                    if (firstLoad) {
                        dao.activateImportedProvider(target)
                    } else if (explicitSourceReplacement) {
                        dao.promoteExplicitSourceReplacement(
                            syncProvider.id, source.copy(enabled = true, updatedAt = System.currentTimeMillis()), target
                        )
                    } else {
                        dao.promoteStagedRefresh(
                            syncProvider.id, source.copy(enabled = true, updatedAt = System.currentTimeMillis()),
                            expectedSource = target
                        )
                    }
                }
            }
            try {
                if (pendingSource != null) PortalPlaylistClient.commitPendingSource(applicationContext, dao, pendingSource, commit)
                else commit()
            } finally {
                progress.isIndeterminate = false
            }
            // Base catalog is already durable. A damaged or slow secondary Home/search
            // cache must not trap Android TV viewers after a successful DB commit.
            try {
                if (!BuildConfig.CODE_ONLY_LOGIN) withTimeout(45_000L) { awaitEntryReadyCache(providerId) }
            } catch (secondary: Exception) {
                currentCoroutineContext().ensureActive()
                val baseReady = withContext(Dispatchers.IO) {
                    CatalogSyncState.isEntryReady(applicationContext, providerId) &&
                        dao.hasCatalog(providerId)
                }
                if (!persistence.catalogCommitted || !baseReady) throw secondary
                // The committed rows remain readable, with direct bounded Home fallback.
                FullLibrarySyncWorker.enqueue(applicationContext, providerId)
            }
            render(100, getString(R.string.catalog_complete))
            delay(120L)
            openHome(providerId)
        } catch (timedOut: TimeoutCancellationException) {
            // Timeouts are recoverable failures, not user cancellation. Preserve the
            // previous committed library and let the user enter instead of staying stuck.
            currentCoroutineContext().ensureActive()
            persistence.discardIfUncommitted()
            val preserved = withContext(Dispatchers.IO) {
                CatalogLoadPersistence.hasCommittedCatalog(applicationContext, dao, providerId)
            }
            if (preserved) {
                render(30, getString(R.string.catalog_refresh_kept))
                stage.setTextColor(BlofyTvDesign.Mint)
                openHome(providerId)
            } else {
                fail(getString(R.string.catalog_prepare_failed))
            }
        } catch (cancelled: CancellationException) {
            persistence.discardIfUncommitted()
            throw cancelled
        } catch (error: Throwable) {
            if (persistence.catalogCommitted) {
                fail(preparationMessage(error))
                return
            }
            persistence.discardIfUncommitted()
            if (!firstLoad) {
                render(30, getString(R.string.catalog_refresh_kept))
                stage.setTextColor(BlofyTvDesign.Mint)
                Toast.makeText(this, getString(R.string.catalog_kept_opening), Toast.LENGTH_SHORT).show()
                if (!CatalogSyncState.isEntryReady(applicationContext, providerId)) awaitEntryReadyCache(providerId)
                openHome(providerId)
            } else {
                // Never show the IPTV request URL: Xtream URLs contain username/password.
                // In particular OkHttp's "unexpected end of stream on <URL>" is sensitive.
                // At 0-29% the app is still downloading Xtream sections, not
                // preparing local search/home indexes. Show the actual failed
                // phase without exposing upstream URLs or account credentials.
                val contentPhase = lastContentStage
                val safeReason = when {
                    contentPhase != null && error is IllegalStateException &&
                        error.message == getString(R.string.catalog_section_failed) ->
                        getString(R.string.catalog_section_failed)
                    contentPhase != null && tv.blofy.player.data.CatalogSectionRetry.isTruncatedBody(error) ->
                        getString(R.string.catalog_source_interrupted)
                    contentPhase != null -> getString(R.string.catalog_section_failed)
                    else -> getString(R.string.catalog_prepare_failed)
                }
                android.util.Log.w("BlofyCatalog", "First import failed phase=${contentPhase?.name ?: "LOCAL"} type=${error.javaClass.simpleName}")
                fail(getString(R.string.catalog_first_failed, safeReason))
            }
        } finally {
            if (persistence.catalogCommitted) forceRefreshOnRetry = false
        }
    }

    private suspend fun awaitEntryReadyCache(providerId: String) {
        FullCatalogPreparer.prepare(applicationContext, providerId) { update ->
            val label = when (update.percent) {
                in 0..31 -> getString(R.string.catalog_preflight)
                in 32..54 -> getString(R.string.catalog_finishing)
                in 55..81 -> getString(R.string.catalog_subtitle)
                in 82..89 -> getString(R.string.catalog_finishing)
                in 90..95 -> getString(R.string.catalog_preflight)
                in 96..99 -> getString(R.string.catalog_preflight)
                else -> getString(R.string.catalog_complete)
            }
            withContext(Dispatchers.Main.immediate) { render(update.percent, label) }
        }
    }

    private fun renderProgress(p: PlaylistSyncProgress) {
        if (p.stage != lastContentStage) {
            catalogRowsRead = 0
            lastCatalogActivityAtMs = SystemClock.elapsedRealtime()
        }
        lastContentStage = p.stage
        if (p.processedItems != null && p.processedItems != catalogRowsRead) {
            catalogRowsRead = p.processedItems
            lastCatalogActivityAtMs = SystemClock.elapsedRealtime()
        }
        if (p.processedItems == null && p.percent > 0 && p.percent * 30 / 95 > displayedPercent) {
            lastCatalogActivityAtMs = SystemClock.elapsedRealtime()
        }
        val label = when (p.stage) {
            PlaylistSyncStage.M3U -> getString(R.string.catalog_stage_m3u)
            PlaylistSyncStage.LIVE -> getString(R.string.catalog_stage_live)
            PlaylistSyncStage.MOVIES -> getString(R.string.catalog_stage_movies)
            PlaylistSyncStage.SERIES -> getString(R.string.catalog_stage_series)
        }
        val status = if (p.retryAttempt > 0) "$label • ${getString(R.string.catalog_retry)} (${p.retryAttempt}/3)" else label
        render((p.percent.coerceIn(0, 95) * 30 / 95), status)
        val stepInfo = getString(R.string.catalog_progress_steps, p.step.coerceAtLeast(1), p.totalSteps.coerceAtLeast(1))
        progressMeta.text = if (tv.blofy.player.BuildConfig.CODE_ONLY_LOGIN && catalogRowsRead > 0)
            getString(R.string.stream_ui_items_count, stepInfo,
                String.format(Locale.US, "%,d", catalogRowsRead))
        else stepInfo
        progressMeta.visibility = View.VISIBLE
    }

    private fun render(value: Int, label: String) {
        val safe = maxOf(displayedPercent, value.coerceIn(0, 100))
        if (safe > displayedPercent) lastCatalogActivityAtMs = SystemClock.elapsedRealtime()
        displayedPercent = safe
        progressMeta.visibility = View.GONE
        progress.isIndeterminate = false
        progress.progress = safe
        percent.text = getString(R.string.catalog_percent, safe)
        stage.text = label
        val serverDone = safe >= 10
        val contentDone = safe >= 30
        val prepareDone = safe >= 100
        val readyDone = safe >= 100
        serverStep.setTextColor(if (serverDone) BlofyTvDesign.Mint else if (safe in 1..9) BlofyTvDesign.PurpleSoft else BlofyTvDesign.TextMuted)
        contentStep.setTextColor(if (contentDone) BlofyTvDesign.Mint else if (safe in 10..29) BlofyTvDesign.PurpleSoft else BlofyTvDesign.TextMuted)
        prepareStep.setTextColor(if (prepareDone) BlofyTvDesign.Mint else if (safe in 30..99) BlofyTvDesign.PurpleSoft else BlofyTvDesign.TextMuted)
        readyStep.setTextColor(if (readyDone) BlofyTvDesign.Mint else BlofyTvDesign.TextMuted)
        serverStep.background = stepBackground(serverDone, safe in 1..9)
        contentStep.background = stepBackground(contentDone, safe in 10..29)
        prepareStep.background = stepBackground(prepareDone, safe in 30..99)
        readyStep.background = stepBackground(readyDone, safe >= 100)
        serverStep.text = getString(R.string.catalog_step_state, if (serverDone) "✓" else if (safe in 1..9) "●" else "○", getString(R.string.catalog_step_server))
        contentStep.text = getString(R.string.catalog_step_state, if (contentDone) "✓" else if (safe in 10..29) "●" else "○", getString(R.string.catalog_step_content))
        prepareStep.text = getString(R.string.catalog_step_state, if (prepareDone) "✓" else if (safe in 30..99) "●" else "○", getString(R.string.catalog_step_prepare))
        readyStep.text = getString(R.string.catalog_step_state, if (readyDone) "✓" else "○", getString(R.string.catalog_step_ready))
    }

    private suspend fun openHome(providerId: String) {
        progressPulseJob?.cancel()
        withContext(Dispatchers.IO) {
            BlofyDatabase.get(applicationContext).dao().activateExistingProvider(providerId)
            if (BuildConfig.CODE_ONLY_LOGIN) tv.blofy.player.core.identity.StreamSourceSelection.rememberCommitted(applicationContext, providerId)
        }
        // The durable worker owns deep metadata/episode/artwork enrichment. It survives process
        // death and resumes from a disk checkpoint without blocking entry into Home.
        FullLibrarySyncWorker.enqueue(applicationContext, providerId)
        startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }

    private fun progressCardBackground() = GradientDrawable(
        GradientDrawable.Orientation.LEFT_RIGHT,
        if (BuildConfig.CODE_ONLY_LOGIN)
            intArrayOf(0xE5184855.toInt(), 0xE30D2A3A.toInt(), 0xE5061D29.toInt())
        else intArrayOf(0xE5251735.toInt(), 0xE3181025.toInt(), 0xE50D0A12.toInt())
    ).apply {
        cornerRadius = TvUiTuning.dp(this@CatalogLoadingActivity, 18).toFloat()
        setStroke(TvUiTuning.dp(this@CatalogLoadingActivity, 1),
            if (BuildConfig.CODE_ONLY_LOGIN) 0xFF327C85.toInt() else 0xFF674A84.toInt())
    }

    private fun percentBadgeBackground() = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if (BuildConfig.CODE_ONLY_LOGIN)
            intArrayOf(0xFF177D84.toInt(), 0xFF104858.toInt())
        else intArrayOf(0xFF7F4AC6.toInt(), 0xFF4C2A73.toInt())
    ).apply {
        cornerRadius = TvUiTuning.dp(this@CatalogLoadingActivity, 16).toFloat()
        setStroke(TvUiTuning.dp(this@CatalogLoadingActivity, 1), BlofyTvDesign.FocusStroke)
    }

    private fun stepBackground(done: Boolean, active: Boolean) = GradientDrawable(
        GradientDrawable.Orientation.LEFT_RIGHT,
        when {
            done -> intArrayOf(0x5538CFA4, 0x33217E67)
            active && BuildConfig.CODE_ONLY_LOGIN -> intArrayOf(0x6634BFB0, 0x33144C58)
            active -> intArrayOf(0x665F3890, 0x33351F50)
            BuildConfig.CODE_ONLY_LOGIN -> intArrayOf(0x331A414B, 0x220B2530)
            else -> intArrayOf(0x331B1424, 0x22110D17)
        }
    ).apply {
        cornerRadius = TvUiTuning.dp(this@CatalogLoadingActivity, 12).toFloat()
        setStroke(
            TvUiTuning.dp(this@CatalogLoadingActivity, 1),
            when {
                done -> 0x995BDEBB.toInt()
                active && BuildConfig.CODE_ONLY_LOGIN -> 0x9946E4D0.toInt()
                active -> 0x998C65B6.toInt()
                BuildConfig.CODE_ONLY_LOGIN -> 0x333E7880
                else -> 0x334E3A60
            }
        )
    }

    private fun fail(message: String) {
        progressPulseJob?.cancel()
        progress.isIndeterminate = false
        progressMeta.visibility = View.GONE
        stage.text = message
        stage.setTextColor(BlofyTvDesign.Error)
        if (BuildConfig.CODE_ONLY_LOGIN) stage.background = streamSurface(14, 0xFF34232E.toInt(), 0xFF231C28.toInt(), 0xFF864858.toInt())
        retryButton.visibility = View.VISIBLE
        retryButton.post { if (!isFinishing && deviceKind == DeviceClass.Kind.TV) retryButton.requestFocus() }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        const val EXTRA_PROVIDER_ID = "provider_id"
        const val EXTRA_FORCE_REFRESH = "force_refresh"
        const val EXTRA_APPROVED_SOURCE_FINGERPRINT = "approved_source_fingerprint"
    }
}
