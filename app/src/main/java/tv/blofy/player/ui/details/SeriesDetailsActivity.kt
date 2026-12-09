package tv.blofy.player.ui.details

import tv.blofy.player.ui.common.ContentPresentation

import android.content.Intent
import android.graphics.Color
import tv.blofy.player.ui.common.CinemaStyle
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import tv.blofy.player.core.security.ContentAccessActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.blofy.player.BuildConfig
import tv.blofy.player.R
import tv.blofy.player.core.playback.ContentUrlResolver
import tv.blofy.player.data.local.BlofyDatabase
import tv.blofy.player.data.local.EpisodeEntity
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.data.metadata.ProviderMetadataCache
import tv.blofy.player.ui.catalog.RelatedSeriesPolicy
import tv.blofy.player.data.metadata.XtreamMetadataFallback
import tv.blofy.player.ui.catalog.ArtworkLoader
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.ContentScreenStyle
import tv.blofy.player.ui.player.PlayerActivity
import tv.blofy.player.ui.series.EpisodesActivity

class SeriesDetailsActivity : ContentAccessActivity() {
    private var mediaConnectionJob: Job? = null
    private var mediaNavigationPending = false
    private var detailsPreview: CinemaBackgroundPreview? = null
    private lateinit var favoriteButton: Button
    private var arabicPresenter: ArabicDetailsPresenter? = null
    private var relatedSeriesJob: Job? = null
    private var lastRelatedKeys: List<String> = emptyList()
    private var lastRelatedGenres: List<String>? = null
    private var lastRecommendedIds: List<Int> = emptyList()

    override fun onContentReady(savedInstanceState: Bundle?) {
        val providerId = intent.getStringExtra(EXTRA_PROVIDER_ID).orEmpty()
        val contentKey = intent.getStringExtra(EXTRA_CONTENT_KEY).orEmpty()
        if (providerId.isBlank() || contentKey.isBlank()) {
            finish()
            return
        }

        val layout = DetailsLayout(this)
        val backdrop = layout.backdrop
        val poster = layout.poster
        val initialLoading = TextView(this).apply {
            text = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) "فتح التفاصيل…" else "Opening details…"
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(16),dp(24),dp(16),dp(24))
            background = ContentScreenStyle.detailsPanel(this@SeriesDetailsActivity)
        }
        layout.info.addView(initialLoading, LinearLayout.LayoutParams(-1,-2))

        val panel = layout.info

        val startupJob = lifecycleScope.launch {
            // Keep the authorized catalog read off the UI thread, with a bounded wait.
            val local = try {
                kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                    withContext(Dispatchers.IO) {
                        val dao = BlofyDatabase.get(applicationContext).dao()
                        Triple(dao, dao.provider(providerId), dao.stream(contentKey))
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (failure: Exception) {
                  android.util.Log.w("BlofyDetailsStartup", "local_read_failed:" + failure.javaClass.simpleName)
                  null
              }
            if (local == null) {
                android.util.Log.w("BlofyDetailsStartup", "local_read_unavailable")
                initialLoading.text = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                    "تعذر فتح التفاصيل • اضغط لإعادة المحاولة" else "Unable to open details · Retry"
                initialLoading.isFocusable = true
                initialLoading.setOnClickListener { if (!isFinishing && !isDestroyed && contentReady) onContentReady(savedInstanceState) }
                initialLoading.requestFocus()
                return@launch
            }
            val (dao, storedProvider, storedStream) = local
            val provider = storedProvider ?: run {
                initialLoading.text = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                    "الاشتراك غير موجود في القائمة الحالية" else "Subscription is not available in the current catalog"
                return@launch
            }
            val stream = storedStream?.takeIf { it.providerId == providerId } ?: run {
                initialLoading.text = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                    "هذا العمل غير متاح في القائمة الحالية" else "This title is no longer available in the current catalog"
                return@launch
            }
            initialLoading.text=ContentPresentation.title(stream.name,stream.kind)
            layout.loadHeroArtwork(null,listOf(stream.backdrop,stream.icon),listOf(stream.icon,stream.backdrop))
            // First paint uses the local catalog and already verified in-memory details.
            // Disk and provider enrichment run after the controls are available.
            val metadata = tv.blofy.player.data.metadata.UniversalMetadataClient.cachedDetails(stream)

            var verifiedSeriesMetadata: tv.blofy.player.data.metadata.ProviderMetadata.Metadata? = null
            layout.loadHeroArtwork(null,listOf(metadata?.backdropUrl,stream.backdrop,metadata?.posterUrl,stream.icon),
                listOf(metadata?.posterUrl,stream.icon,stream.backdrop))

            val localEpisodes = kotlinx.coroutines.withTimeoutOrNull(1_500L) {
                withContext(Dispatchers.IO) {
                    dao.episodeSnapshot(providerId, stream.remoteId) to
                        dao.watchStatesForSeries(providerId, stream.remoteId).associateBy { it.contentKey }
                }
            }
            val allEpisodes = localEpisodes?.first.orEmpty()
            val resumeItems = mutableListOf<Resume>()
            val statesByKey = localEpisodes?.second.orEmpty()
            layout.info.removeView(initialLoading)
            allEpisodes.forEach { episode ->
                val state = statesByKey[episode.key] ?: return@forEach
                if (!state.completed && state.positionMs > 15_000L) {
                    resumeItems += Resume(episode, state.positionMs, state.durationMs, state.updatedAt)
                }
            }
            val resume = resumeItems.maxByOrNull { it.updatedAt }
            val seasons = allEpisodes.map { it.season }.distinct().size

            panel.addView(TextView(this@SeriesDetailsActivity).apply {
                text = getString(R.string.brand_series)
                textSize = 11.5f
                letterSpacing = .12f
                typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
                setTextColor(BlofyTvDesign.PurpleBright)
                gravity = Gravity.START
                setPadding(0, dp(2), 0, dp(4))
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })

            val initialArabic = if (android.os.Build.VERSION.SDK_INT >= 24)
                resources.configuration.locales[0].language == "ar"
            else resources.configuration.locale.language == "ar"
            val title = ContentPresentation.title(
                ArabicDetailsPolicy.preferredTitle(stream.name, metadata?.title, initialArabic),
                stream.kind
            )
            val logo = ImageView(this@SeriesDetailsActivity).apply {
                scaleType = ImageView.ScaleType.FIT_END
                adjustViewBounds = true
                contentDescription = title
                visibility = View.GONE
            }
            panel.addView(logo, layout.logoParams())
            val titleView = TextView(this@SeriesDetailsActivity).apply {
                text = title
                textSize = 27f
                typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
                setTextColor(Color.WHITE)
                gravity = Gravity.START
                maxLines = 2
                includeFontPadding = false
                alpha = 1f
            }
            panel.addView(titleView, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
            val originalTitleView = TextView(this@SeriesDetailsActivity).apply {
                textSize = 12.5f
                typeface = BlofyTvDesign.preferredTypeface(this)
                setTextColor(BlofyTvDesign.TextMuted)
                gravity = Gravity.START
                maxLines = 2
                visibility = View.GONE
            }
            panel.addView(originalTitleView, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(6)
            })

            fun metadataStats(metadata: tv.blofy.player.data.metadata.ProviderMetadata.Metadata?) = buildList {
                    add(getString(R.string.details_series_type))
                    addAll(ContentPresentation.of(stream).badges.filter { it in setOf("8K","4K","FHD","HD","SD","HDR","HDR10","DV") }.take(2))
                    (metadata?.releaseDate?.take(4) ?: stream.year)?.takeIf(String::isNotBlank)?.let(::add)
                    if (seasons > 0) add(resources.getQuantityString(R.plurals.details_seasons_count_plural, seasons, seasons))
                    if (allEpisodes.isNotEmpty()) add(resources.getQuantityString(R.plurals.details_episodes_count_plural, allEpisodes.size, allEpisodes.size))
                    metadata?.runtimeMinutes?.takeIf { it > 0 }?.let { add(getString(R.string.details_minutes, it)) }
                    if (metadata?.imdbRating == null && metadata?.tmdbRating == null) {
                        (tv.blofy.player.data.metadata.RatingDisplay.badge(stream.rating, stream.ratingOrigin)
                        ?: tv.blofy.player.data.metadata.RatingDisplay.badge(metadata?.rating))?.let(::add)
                    }
                    val genres = metadata?.genres?.filter(String::isNotBlank).orEmpty().map {
                        tv.blofy.player.ui.catalog.MovieGenres.label(it, initialArabic)
                    }
                    if (genres.isNotEmpty()) add(genres.take(2).joinToString(" / "))
                    else stream.genre?.takeIf(String::isNotBlank)?.let {
                        add(it.split(Regex("[,/|]")).joinToString(" / ") { part ->
                            tv.blofy.player.ui.catalog.MovieGenres.label(part.trim(), initialArabic)
                        })
                    }
                    metadata?.countries?.takeIf { it.isNotEmpty() && (!tv.blofy.player.BuildConfig.CODE_ONLY_LOGIN || metadata.tmdbMatched) }?.let { add(getString(R.string.details_country, it.take(2).joinToString(" / "))) }
                }
            val statsView = DetailsMetadataChips.build(this@SeriesDetailsActivity, metadataStats(metadata))
            panel.addView(statsView, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            val ratingCards = SourceRatingCards.build(this@SeriesDetailsActivity,metadata,tv.blofy.player.data.metadata.UniversalMetadataClient.cachedPosterRatings(stream.key))
            panel.addView(ratingCards, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(6) })

            panel.addView(TextView(this@SeriesDetailsActivity).apply {
                tag="blofy_story_heading"
                text = getString(R.string.details_story)
                textSize = 13f
                typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
                setTextColor(BlofyTvDesign.PurpleSoft)
                gravity = Gravity.START
                setPadding(0, 0, 0, dp(3))
            })
            val overviewView = TextView(this@SeriesDetailsActivity).apply {
                tag = "blofy_details_overview"
                textSize = 13.5f
                typeface = BlofyTvDesign.preferredTypeface(this)
                maxLines = 6
                ellipsize=android.text.TextUtils.TruncateAt.END
                isFocusable=true
                isClickable=true
                setOnClickListener { maxLines=if(maxLines==6) Int.MAX_VALUE else 6 }
                setTextColor(BlofyTvDesign.TextSecondary)
                gravity = Gravity.START
                setLineSpacing(0f, 1.10f)
                setPadding(0, dp(3), 0, dp(5))
            }
            panel.addView(overviewView, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            val presenter = ArabicDetailsPresenter(
                this@SeriesDetailsActivity, stream, titleView, overviewView, originalTitleView
            )
            arabicPresenter = presenter
            val crewView = TextView(this@SeriesDetailsActivity).apply {
                textSize = 11.5f
                typeface = BlofyTvDesign.preferredTypeface(this)
                setTextColor(BlofyTvDesign.TextMuted)
                gravity = Gravity.START
                setPadding(0, 0, 0, dp(7))
            }
            panel.addView(crewView)

            resume?.let { currentResume ->
                val progress = if (currentResume.durationMs > 0) {
                    ((currentResume.positionMs * 100) / currentResume.durationMs).toInt().coerceIn(1, 99)
                } else 0
                panel.addView(TextView(this@SeriesDetailsActivity).apply {
                    text = if (progress > 0) {
                        getString(R.string.details_continue_episode_progress, currentResume.episode.season, currentResume.episode.episode, progress)
                    } else {
                        getString(R.string.details_continue_episode, currentResume.episode.season, currentResume.episode.episode)
                    }
                    textSize = 12.5f
                    typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
                    setTextColor(BlofyTvDesign.Mint)
                    gravity = Gravity.START
                    background = ContentScreenStyle.chip(this@SeriesDetailsActivity)
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(7) })
                if (currentResume.durationMs > 0) {
                    panel.addView(ProgressBar(this@SeriesDetailsActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                        max = 100
                        this.progress = progress
                        progressTintList = android.content.res.ColorStateList.valueOf(BlofyTvDesign.PurpleBright)
                        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0xFF3B2B4B.toInt())
                    }, LinearLayout.LayoutParams(-1, dp(6)).apply {
                        bottomMargin = dp(12)
                    })
                }
            }

            val actions = LinearLayout(this@SeriesDetailsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = resources.configuration.layoutDirection
                gravity = Gravity.START
            }
            var primary: Button? = null
            resume?.let { currentResume ->
                val resumeButton = actionButton(getString(R.string.details_resume_episode), true, icon="play") {
                    launchEpisode(provider, currentResume.episode, currentResume.positionMs)
                }
                primary = resumeButton
                actions.addView(resumeButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(CinemaStyle.ActionHeight)).apply { marginStart = dp(8) })
                actions.addView(actionButton(getString(R.string.details_start_over), icon="↻") { launchEpisode(provider, currentResume.episode, 0L) },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(CinemaStyle.ActionHeight)).apply { marginStart = dp(8) })
            }

            var inlineEpisodes: InlineEpisodeShelf? = null
            val episodes = actionButton(getString(R.string.details_seasons_episodes), primary == null, icon="episodes") {
                inlineEpisodes?.focusFirst() ?: openEpisodes(providerId,stream,verifiedSeriesMetadata,metadata?.backdropUrl)
            }
            if (primary == null) primary = episodes
            actions.addView(episodes, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(CinemaStyle.ActionHeight)).apply { marginStart = dp(8) })


            favoriteButton = actionButton(getString(if (stream.favorite) R.string.details_favorite_on else R.string.details_favorite_off)) {
                lifecycleScope.launch {
                    val current = dao.stream(contentKey) ?: return@launch
                    dao.setFavorite(contentKey, !current.favorite)
                    compactAction(favoriteButton,if(!current.favorite) "★" else "☆",getString(if (!current.favorite) R.string.details_favorite_on else R.string.details_favorite_off))
                }
            }
            compactAction(favoriteButton,if(stream.favorite) "★" else "☆",getString(if(stream.favorite) R.string.details_favorite_on else R.string.details_favorite_off))
            actions.addView(favoriteButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(CinemaStyle.ActionHeight)))
            if (BuildConfig.CODE_ONLY_LOGIN) {
                val libraryActions = LinearLayout(this@SeriesDetailsActivity).apply {
                    orientation=LinearLayout.HORIZONTAL
                    layoutDirection=resources.configuration.layoutDirection
                    gravity=Gravity.START
                }
                libraryActions.addView(actionButton(getString(R.string.stream_download_episode), icon="↓") {
                    openEpisodes(providerId,stream,verifiedSeriesMetadata,metadata?.backdropUrl)
                }, LinearLayout.LayoutParams(-2,dp(CinemaStyle.ActionHeight)).apply { marginEnd=dp(9) })
                val download=libraryActions.getChildAt(0)
                libraryActions.removeView(download)
                actions.addView(download,LinearLayout.LayoutParams(-2,dp(CinemaStyle.ActionHeight)).apply { marginStart=dp(6) })
            }

            val officialTrailer = actionButton(if (initialArabic) "الإعلان الرسمي" else "Official trailer", icon = "▷") {
                val preview = detailsPreview
                if (preview?.toggle() != true) {
                    val link = preview?.officialUrl ?: Uri.Builder().scheme("https").authority("www.youtube.com")
                        .appendPath("results").appendQueryParameter("search_query",
                            ContentPresentation.title(stream.name, stream.kind) + " official trailer").build().toString()
                    preview?.stopForPlayback()
                    openExternal(link)
                    preview?.restoreAfterFailedNavigation()
                }
            }
            actions.addView(officialTrailer, LinearLayout.LayoutParams(-2, dp(CinemaStyle.ActionHeight)).apply { marginStart = dp(6) })
            actions.addView(presenter.button, LinearLayout.LayoutParams(-2, dp(CinemaStyle.ActionHeight)).apply { marginStart = dp(6) })
            layout.attachActions(actions)
            val trailerPreview = CinemaBackgroundPreview(this@SeriesDetailsActivity, layout.backgroundPreview) { preview ->
                val label = when {
                    preview.isPlaying -> if (initialArabic) "إيقاف المعاينة" else "Stop preview"
                    preview.hasClip -> if (initialArabic) "تشغيل المعاينة" else "Play preview"
                    preview.officialUrl != null -> if (initialArabic) "الإعلان الرسمي في YouTube" else "Official trailer on YouTube"
                    else -> if (initialArabic) "البحث عن الإعلان في YouTube" else "Search for trailer on YouTube"
                }
                compactAction(officialTrailer, if (preview.isPlaying) "stop" else "▷", label)
            }.also { detailsPreview = it }
            if (BuildConfig.CODE_ONLY_LOGIN) {
                val episodeHost = LinearLayout(this@SeriesDetailsActivity)
                layout.addLowerSection(episodeHost,LinearLayout.LayoutParams(-1,-2))
                inlineEpisodes=InlineEpisodeShelf(this@SeriesDetailsActivity,episodeHost,stream,
                    onPlay={ episode,position ->
                        if(position>0L && tv.blofy.player.ui.settings.RuntimeSettings.askBeforeResume(this@SeriesDetailsActivity)) {
                            androidx.appcompat.app.AlertDialog.Builder(this@SeriesDetailsActivity)
                                .setTitle(episode.title)
                                .setMessage(getString(R.string.episodes_resume_message))
                                .setPositiveButton(getString(R.string.episodes_resume)) { _,_ -> launchEpisode(provider,episode,position) }
                                .setNegativeButton(getString(R.string.episodes_start_over)) { _,_ -> launchEpisode(provider,episode,0L) }
                                .show()
                        } else launchEpisode(provider,episode,position)
                    }, onOpenAll={ openEpisodes(providerId,stream,verifiedSeriesMetadata,metadata?.backdropUrl) })
                inlineEpisodes?.start(allEpisodes,statesByKey)
                inlineEpisodes?.updateArtwork(metadata?.backdropUrl,metadata?.posterUrl)
                inlineEpisodes?.updateIdentity(tv.blofy.player.data.metadata.UniversalMetadataClient.cachedDetails(stream,metadata)?.takeIf { it.tmdbMatched }?.tmdbId)
            }
            val relatedContainer = LinearLayout(this@SeriesDetailsActivity).apply {
                orientation=LinearLayout.VERTICAL
                tag="blofy_related_series"
            }
            layout.addLowerSection(relatedContainer,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(12)})
            val castContainer = LinearLayout(this@SeriesDetailsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, dp(22))
            }
            layout.addLowerSection(castContainer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            val productionContainer = LinearLayout(this@SeriesDetailsActivity).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            layout.addLowerSection(productionContainer, LinearLayout.LayoutParams(-1,-2))
            // Keep the separately licensed source in its own attributed section. Never
            // replace the provider's episodes, rating or primary metadata with TVmaze.
            val tvmazeId = stream.catalogImdbId?.takeIf { it.matches(Regex("tt[0-9]{7,12}")) }
            if (BuildConfig.INFINITY_REBUILD && tvmazeId != null) {
                val sourcePanel = LinearLayout(this@SeriesDetailsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    visibility = View.GONE
                }
                layout.addLowerSection(sourcePanel, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(10) })
                lifecycleScope.launch {
                    val extra = kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                        tv.blofy.player.data.metadata.UniversalMetadataClient.fetchTvmazeSeries(tvmazeId)
                    } ?: return@launch
                    if (isFinishing || isDestroyed || !sourcePanel.isAttachedToWindow) return@launch
                    val ar = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
                    val lines = listOfNotNull(
                        extra.status?.let { if(ar) "حالة المسلسل: $it" else "Status: $it" },
                        extra.premiered?.let { if(ar) "بداية العرض: $it" else "Premiered: $it" },
                        extra.ended?.let { if(ar) "نهاية العرض: $it" else "Ended: $it" },
                        extra.runtimeMinutes?.let { if(ar) "مدة الحلقة: $it دقيقة" else "Episode runtime: $it min" }
                    )
                    if(lines.isEmpty()) return@launch
                    sourcePanel.addView(TextView(this@SeriesDetailsActivity).apply {
                        text = lines.joinToString("\n")
                        textSize = 13f
                        setTextColor(BlofyTvDesign.TextSecondary)
                        setPadding(0, dp(4), 0, dp(4))
                    })
                    sourcePanel.addView(Button(this@SeriesDetailsActivity).apply {
                        text = "TVmaze · CC BY-SA 4.0"
                        isFocusable = true
                        setOnClickListener {
                            detailsPreview?.stopForPlayback()
                            try {
                                startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(extra.sourceUrl)))
                            } catch (_: android.content.ActivityNotFoundException) {
                                detailsPreview?.restoreAfterFailedNavigation()
                            }
                        }
                    }, LinearLayout.LayoutParams(-2,-2))
                    sourcePanel.visibility = View.VISIBLE
                }
            }
            showRelatedSeries(dao,provider.id,stream,metadata?.genres.orEmpty(),relatedContainer,metadata?.recommendedTmdbIds.orEmpty())
            ProviderDetailsBinding(this@SeriesDetailsActivity, overviewView, crewView,
                castContainer, provider, stream) { updated ->
                    showRelatedSeries(dao,provider.id,stream,updated?.genres.orEmpty(),relatedContainer,updated?.recommendedTmdbIds.orEmpty())
                    DetailsMetadataChips.update(statsView, metadataStats(updated))
                    verifiedSeriesMetadata = updated?.takeIf { it.tmdbMatched }
                    inlineEpisodes?.updateArtwork(updated?.backdropUrl,updated?.posterUrl)
                    inlineEpisodes?.updateIdentity(verifiedSeriesMetadata?.tmdbId)
                    SourceRatingCards.update(ratingCards,updated,tv.blofy.player.data.metadata.UniversalMetadataClient.cachedPosterRatings(stream.key))
                    trailerPreview.render(updated)
                    CinemaExtraMetadata.render(productionContainer,updated)
                    presenter.render(updated)
                    layout.loadHeroArtwork(updated?.takeIf { it.tmdbMatched }?.backdropUrl,
                        listOf(updated?.backdropUrl,metadata?.backdropUrl,stream.backdrop,updated?.posterUrl,stream.icon),
                        listOf(updated?.posterUrl,metadata?.posterUrl,stream.icon,stream.backdrop))
                    val logoUrl = updated?.logoUrl
                    if(logoUrl.isNullOrBlank()) {
                        ArtworkLoader.cancel(logo)
                        logo.visibility=View.GONE
                        titleView.visibility=View.VISIBLE
                        titleView.textSize=27f
                    } else {
                        ArtworkLoader.loadLogo(logo,logoUrl,onReady={
                            logo.visibility=View.VISIBLE
                            titleView.visibility=View.GONE
                            titleView.textSize=17f
                        },onExhausted={
                            logo.visibility=View.GONE
                            titleView.visibility=View.VISIBLE
                            titleView.textSize=29f
                        })
                    }
                }.start(metadata)

            if (layout.isTv) primary?.requestFocus()
        }
        // Independent UI watchdog: SQLite IO can outlive coroutine cancellation.
        lifecycleScope.launch {
            kotlinx.coroutines.delay(4_000L)
            if (startupJob.isActive && initialLoading.parent != null && !isFinishing && !isDestroyed) {
                android.util.Log.w("BlofyDetailsStartup", "local_read_slow")
                initialLoading.text = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                    "فتح التفاصيل يستغرق وقتًا • اضغط للمحاولة مجددًا" else "Details are taking longer · Retry"
                initialLoading.isFocusable = true
                initialLoading.setOnClickListener {
                    startupJob.cancel()
                    if (!isFinishing && !isDestroyed && contentReady) onContentReady(savedInstanceState)
                }
            }
        }
    }

    /** Related series are verified local provider titles only; no LLM guesses. */
    private fun showRelatedSeries(
        dao: tv.blofy.player.data.local.BlofyDao,
        providerId: String,
        current: StreamEntity,
        genres: List<String>,
        container: LinearLayout,
        recommendedIds: List<Int> = emptyList()
    ) {
        if (lastRelatedGenres == genres && lastRecommendedIds == recommendedIds && (relatedSeriesJob?.isActive == true || lastRelatedKeys.isNotEmpty())) return
        lastRelatedGenres = genres.toList()
        lastRecommendedIds = recommendedIds.toList()
        relatedSeriesJob?.cancel()
        relatedSeriesJob=lifecycleScope.launch {
            val related=try {
                withContext(Dispatchers.IO) {
                    val verifiedIds = recommendedIds.filter { it > 0 }.distinct().take(40)
                    val verifiedRows = if (verifiedIds.isEmpty()) emptyList() else
                        dao.catalogByTmdbIds(providerId,"series",verifiedIds,80)
                            .filter { it.key != current.key && it.catalogTmdbId != current.catalogTmdbId }
                            .sortedBy { verifiedIds.indexOf(it.catalogTmdbId ?: 0) }
                            .distinctBy { it.catalogTmdbId }.take(10)
                    if (verifiedRows.size >= 10) return@withContext verifiedRows
                    val categories=dao.categories(providerId,"series").first()
                        .associate { it.remoteId to it.name }
                    val genreKeys = tv.blofy.player.ui.catalog.MovieGenres.identify(
                        listOfNotNull(current.genre,genres.joinToString(",")).joinToString(","),categories[current.categoryId])
                    val genreMatches = genreKeys.take(2).flatMap { genre ->
                        dao.catalogPageForMovieGenre(tv.blofy.player.ui.catalog.MovieGenres.catalogQuery(
                            providerId,null,genre,limit=64,kind="series"))
                    }
                    val sample=(genreMatches + dao.catalogPageAfterInCategory(
                        providerId,"series",current.categoryId.orEmpty(),0L,140
                    ) + dao.catalogPageAfterAll(providerId,"series",0L,110))
                        .distinctBy { it.key }
                    val cached=ProviderMetadataCache.readGenresForPage(
                        applicationContext,sample.map {it.key})
                    (verifiedRows + RelatedSeriesPolicy.rank(current,genres,sample,categories,cached,10)).distinctBy { it.key }.take(10)
                }
            } catch(cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {emptyList()}
            if(isFinishing||isDestroyed||related.isEmpty()||related.map{it.key}==lastRelatedKeys)return@launch
            lastRelatedKeys=related.map {it.key}
            container.removeAllViews()
            if(related.isEmpty())return@launch
            container.addView(TextView(this@SeriesDetailsActivity).apply {
                text=getString(R.string.stream_details_similar)
                textSize=18f
                setTextColor(Color.WHITE)
                typeface=BlofyTvDesign.preferredTypeface(this,bold=true)
                gravity=Gravity.START
                setPadding(0,dp(12),0,dp(10))
            })
            val row=LinearLayout(this@SeriesDetailsActivity).apply {
                orientation=LinearLayout.HORIZONTAL
            }
            related.forEach { item ->
                val card=LinearLayout(this@SeriesDetailsActivity).apply {
                    orientation=LinearLayout.VERTICAL
                    isFocusable=true
                    isClickable=true
                    contentDescription=item.name
                    setOnClickListener {
                        startActivity(Intent(this@SeriesDetailsActivity,SeriesDetailsActivity::class.java)
                            .putExtra(EXTRA_PROVIDER_ID,providerId)
                            .putExtra(EXTRA_CONTENT_KEY,item.key))
                    }
                }
                BlofyTvDesign.installTvFocus(card)
                val image=ImageView(this@SeriesDetailsActivity).apply {
                    scaleType=ImageView.ScaleType.CENTER_CROP
                    clipToOutline=true
                    contentDescription=item.name
                }
                card.addView(image,LinearLayout.LayoutParams(-1,dp(155)))
                ArtworkLoader.load(image,listOf(item.icon,item.backdrop))
                card.addView(TextView(this@SeriesDetailsActivity).apply {
                    text=ContentPresentation.title(item.name,"series")
                    maxLines=2
                    ellipsize=android.text.TextUtils.TruncateAt.END
                    textSize=12f
                    setTextColor(BlofyTvDesign.TextSecondary)
                    setPadding(dp(3),dp(6),dp(3),0)
                },LinearLayout.LayoutParams(-1,dp(42)))
                row.addView(card,LinearLayout.LayoutParams(dp(118),dp(202)).apply {
                    marginEnd=dp(12)
                })
            }
            container.addView(HorizontalScrollView(this@SeriesDetailsActivity).apply {
                isHorizontalScrollBarEnabled=false
                clipToPadding=false
                addView(row)
            },LinearLayout.LayoutParams(-1,dp(218)))
        }
    }

    override fun onResume() {
        super.onResume()
        if (mediaConnectionJob?.isActive != true) mediaNavigationPending = false
    }

    override fun onPause() {
        mediaConnectionJob?.cancel()
        super.onPause()
    }

    private fun navigateMedia(providerId: String, action: (ProviderEntity) -> Unit) {
        if (mediaNavigationPending || mediaConnectionJob?.isActive == true) return
        mediaNavigationPending = true
        mediaConnectionJob = lifecycleScope.launch {
            var launched = false
            try {
                detailsPreview?.stopForPlayback()
                val connected = DetailsConnection.resolve(this@SeriesDetailsActivity, providerId, true) ?: return@launch
                if (isFinishing || isDestroyed ||
                    !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return@launch
                action(connected)
                launched = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!isFinishing && !isDestroyed) Toast.makeText(this@SeriesDetailsActivity,
                    if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                        "تعذر تجهيز التشغيل. حاول مرة أخرى." else "Could not prepare playback. Retry.",
                    Toast.LENGTH_SHORT).show()
            } finally {
                if (!launched) {
                    mediaNavigationPending = false
                    detailsPreview?.restoreAfterFailedNavigation()
                }
            }
        }
    }

    private fun openEpisodes(providerId: String,stream: StreamEntity,verified: tv.blofy.player.data.metadata.ProviderMetadata.Metadata?,backdrop: String?) {
        navigateMedia(providerId) {
            startActivity(Intent(this@SeriesDetailsActivity,EpisodesActivity::class.java).apply {
                putExtra(EpisodesActivity.EXTRA_PROVIDER_ID,providerId)
                putExtra(EpisodesActivity.EXTRA_SERIES_ID,stream.remoteId)
                verified?.tmdbId?.let { putExtra(EpisodesActivity.EXTRA_TMDB_ID,it) }
                putExtra(EpisodesActivity.EXTRA_COUNTRIES,verified?.countries.orEmpty().take(2).joinToString(" / "))
                putExtra(EpisodesActivity.EXTRA_SERIES_NAME,stream.name)
                putExtra(EpisodesActivity.EXTRA_SERIES_ART,verified?.backdropUrl ?: backdrop ?: stream.backdrop ?: stream.icon)
            })
        }
    }

    private fun launchEpisode(provider: ProviderEntity, episode: EpisodeEntity, resume: Long) {
        navigateMedia(provider.id) { connected ->
            check(connected.id == episode.providerId)
            launchConnectedEpisode(connected, episode, resume)
        }
    }

    private fun launchConnectedEpisode(provider: ProviderEntity, episode: EpisodeEntity, resume: Long) {
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_URL, ContentUrlResolver.episode(provider, episode))
            putExtra(PlayerActivity.EXTRA_CONTENT_KEY, episode.key)
            putExtra(PlayerActivity.EXTRA_PROVIDER_ID, provider.id)
            putExtra(PlayerActivity.EXTRA_KIND, "episode")
            putExtra(PlayerActivity.EXTRA_PROVIDER_TYPE, provider.providerType)
            putExtra(PlayerActivity.EXTRA_PREFERRED_TRANSPORT, provider.preferredTransport)
            putExtra(PlayerActivity.EXTRA_PREFERRED_ENGINE, provider.preferredEngine)
            putExtra(PlayerActivity.EXTRA_ALLOW_CROSS_PROTOCOL_REDIRECTS, provider.allowCrossProtocolRedirects)
            putExtra(PlayerActivity.EXTRA_FALLBACK_URL, ContentUrlResolver.directFallback(provider, episode))
            putStringArrayListExtra(PlayerActivity.EXTRA_FALLBACK_URLS, ArrayList(ContentUrlResolver.recoveryUrls(provider, episode)))
            putExtra(PlayerActivity.EXTRA_RESUME_MS, resume)
            putExtra(PlayerActivity.EXTRA_TITLE, episode.title)
            putExtra(PlayerActivity.EXTRA_SERIES_ID, episode.seriesId)
            putExtra(PlayerActivity.EXTRA_SEASON, episode.season)
            putExtra(PlayerActivity.EXTRA_EPISODE, episode.episode)
        })
    }

    private fun openExternal(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { addCategory(Intent.CATEGORY_BROWSABLE) })
        }.onFailure {
            Toast.makeText(this, getString(R.string.details_trailer_open_failed), Toast.LENGTH_SHORT).show()
        }
    }

    private fun actionButton(label: String, primary: Boolean = false, icon:String?=null, action: () -> Unit) = Button(this).apply {
        text = label
        ContentScreenStyle.styleAction(this, primary)
        minimumWidth = dp(if (primary) 132 else 108)
        if(icon!=null)compactAction(this,icon,label)
        setOnClickListener { action() }
    }

    private fun compactAction(button:Button,icon:String,label:String) {
        if(!BuildConfig.CODE_ONLY_LOGIN) { button.text=label;return }
        val kind=when(icon) {
            "★"->"favorite_on";"☆"->"favorite";"↻"->"restart";"↓"->"download";"▷"->"trailer"
            else->icon
        }
        tv.blofy.player.ui.common.CinemaActionIcon.bind(button,kind,label)
    }

    override fun onDestroy() {
        relatedSeriesJob?.cancel()
        arabicPresenter?.close()
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private data class Resume(
        val episode: EpisodeEntity,
        val positionMs: Long,
        val durationMs: Long,
        val updatedAt: Long
    )

    companion object {
        const val EXTRA_PROVIDER_ID = "provider_id"
        const val EXTRA_CONTENT_KEY = "content_key"
    }
}
