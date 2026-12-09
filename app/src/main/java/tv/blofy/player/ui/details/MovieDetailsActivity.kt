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
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.data.metadata.XtreamMetadataFallback
import tv.blofy.player.ui.catalog.ArtworkLoader
import tv.blofy.player.ui.catalog.MovieGenres
import tv.blofy.player.ui.catalog.SimilarMoviePolicy
import tv.blofy.player.data.metadata.ProviderMetadataCache
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.ContentScreenStyle
import tv.blofy.player.ui.player.PlayerActivity
import tv.blofy.player.ui.library.OfflineDownloadUi

class MovieDetailsActivity : ContentAccessActivity() {
    private var mediaConnectionJob: Job? = null
    private var playNavigationPending = false
    private var downloadConnectionJob: Job? = null
    private var detailsPreview: CinemaBackgroundPreview? = null
    private lateinit var favoriteButton: Button
    private var arabicPresenter: ArabicDetailsPresenter? = null
    private var similarMoviesJob: Job? = null
    private var collectionJob: Job? = null
    private var renderedCollectionId: Int? = null
    private var lastSimilarKeys: List<String> = emptyList()
    private var lastSimilarGenres: List<String>? = null
    private var lastRecommendedIds: List<Int> = emptyList()

    override fun onContentReady(savedInstanceState: Bundle?) {
        val providerId = intent.getStringExtra(EXTRA_PROVIDER_ID).orEmpty()
        val contentKey = intent.getStringExtra(EXTRA_CONTENT_KEY).orEmpty()
        if (providerId.isBlank() || contentKey.isBlank()) {
            finish()
            return
        }

        val uiDirection = resources.configuration.layoutDirection
        val contentGravity = Gravity.START
        val layout = DetailsLayout(this)
        val backdrop = layout.backdrop
        val poster = layout.poster
        val initialLoading = TextView(this).apply {
            text = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) "فتح التفاصيل…" else "Opening details…"
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(16),dp(24),dp(16),dp(24))
            background = ContentScreenStyle.detailsPanel(this@MovieDetailsActivity)
        }
        layout.info.addView(initialLoading, LinearLayout.LayoutParams(-1,-2))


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
            val watchRead = kotlinx.coroutines.withTimeoutOrNull(1_200L) { Pair(true, dao.watchState(contentKey)) }
            val watch = watchRead?.second
            layout.loadHeroArtwork(null,listOf(stream.backdrop,stream.icon),listOf(stream.icon,stream.backdrop))
            // First paint uses the local catalog and already verified in-memory details.
            // Disk and provider enrichment run after the controls are available.
            val metadata = tv.blofy.player.data.metadata.UniversalMetadataClient.cachedDetails(stream)

            layout.info.removeView(initialLoading)
            layout.loadHeroArtwork(null,listOf(metadata?.backdropUrl,stream.backdrop,metadata?.posterUrl,stream.icon),
                listOf(metadata?.posterUrl,stream.icon,stream.backdrop))
            val info = layout.info

            info.addView(TextView(this@MovieDetailsActivity).apply {
                text = getString(R.string.brand_cinema)
                textSize = 11.5f
                letterSpacing = .12f
                typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
                setTextColor(BlofyTvDesign.PurpleBright)
                gravity = contentGravity
                setPadding(0, dp(2), 0, dp(4))
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })

            val initialArabic = if (android.os.Build.VERSION.SDK_INT >= 24)
                resources.configuration.locales[0].language == "ar"
            else resources.configuration.locale.language == "ar"
            val title = ContentPresentation.title(
                ArabicDetailsPolicy.preferredTitle(stream.name, metadata?.title, initialArabic),
                stream.kind
            )
            val logo = ImageView(this@MovieDetailsActivity).apply {
                scaleType = ImageView.ScaleType.FIT_END
                adjustViewBounds = true
                contentDescription = title
                visibility = View.GONE
            }
            info.addView(logo, layout.logoParams())
            val titleView = TextView(this@MovieDetailsActivity).apply {
                text = title
                textSize = 27f
                typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
                setTextColor(Color.WHITE)
                gravity = contentGravity
                maxLines = 2
                includeFontPadding = false
                alpha = 1f
            }
            info.addView(titleView, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
            val originalTitleView = TextView(this@MovieDetailsActivity).apply {
                textSize = 12.5f
                typeface = BlofyTvDesign.preferredTypeface(this)
                setTextColor(BlofyTvDesign.TextMuted)
                gravity = Gravity.START
                maxLines = 2
                visibility = View.GONE
            }
            info.addView(originalTitleView, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(6)
            })

            fun metadataStats(metadata: tv.blofy.player.data.metadata.ProviderMetadata.Metadata?) = buildList {
                    add(getString(R.string.details_movie_type))
                    addAll(ContentPresentation.of(stream).badges.filter { it in setOf("8K","4K","FHD","HD","SD","HDR","HDR10","DV") }.take(2))
                    (metadata?.releaseDate?.take(4) ?: stream.year)?.takeIf(String::isNotBlank)?.let(::add)
                    metadata?.runtimeMinutes?.takeIf { it > 0 }?.let { add(getString(R.string.details_minutes, it)) }
                        ?: stream.duration?.takeIf(String::isNotBlank)?.let(::add)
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
            val statsView = DetailsMetadataChips.build(this@MovieDetailsActivity, metadataStats(metadata))
            info.addView(statsView, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            val ratingCards = SourceRatingCards.build(this@MovieDetailsActivity,metadata,tv.blofy.player.data.metadata.UniversalMetadataClient.cachedPosterRatings(stream.key))
            info.addView(ratingCards, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(6) })

            info.addView(TextView(this@MovieDetailsActivity).apply {
                tag="blofy_story_heading"
                text = getString(R.string.details_story)
                textSize = 13f
                typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
                setTextColor(BlofyTvDesign.PurpleSoft)
                gravity = contentGravity
                setPadding(0, 0, 0, dp(3))
            })
            val overviewView = TextView(this@MovieDetailsActivity).apply {
                tag = "blofy_details_overview"
                text = metadata?.overview?.takeIf(String::isNotBlank)
                    ?: stream.plot?.takeIf(String::isNotBlank)
                    ?: getString(R.string.details_movie_no_description)
                textSize = 13.5f
                typeface = BlofyTvDesign.preferredTypeface(this)
                maxLines = 6
                ellipsize=android.text.TextUtils.TruncateAt.END
                isFocusable=true
                isClickable=true
                setOnClickListener { maxLines=if(maxLines==6) Int.MAX_VALUE else 6 }
                setTextColor(BlofyTvDesign.TextSecondary)
                gravity = contentGravity
                setLineSpacing(0f, 1.10f)
                setPadding(0, dp(3), 0, dp(5))
            }
            info.addView(overviewView, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            val presenter = ArabicDetailsPresenter(
                this@MovieDetailsActivity, stream, titleView, overviewView, originalTitleView
            )
            arabicPresenter = presenter

            val crewView = TextView(this@MovieDetailsActivity).apply {
                textSize = 11.5f
                typeface = BlofyTvDesign.preferredTypeface(this)
                setTextColor(BlofyTvDesign.TextMuted)
                gravity = contentGravity
                setPadding(0, 0, 0, dp(8))
            }
            info.addView(crewView)


            val resumeMs = watch?.positionMs ?: 0L
            val durationMs = watch?.durationMs ?: 0L
            if (resumeMs > 30_000L && durationMs > 0L) {
                val progress = ((resumeMs * 100L) / durationMs).coerceIn(1, 99).toInt()
                info.addView(TextView(this@MovieDetailsActivity).apply {
                    text = getString(R.string.details_continue_watching, progress)
                    textSize = 12.5f
                    typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
                    setTextColor(BlofyTvDesign.Mint)
                    gravity = contentGravity
                    background = ContentScreenStyle.chip(this@MovieDetailsActivity)
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(7) })
                info.addView(ProgressBar(this@MovieDetailsActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    this.progress = progress
                    progressTintList = android.content.res.ColorStateList.valueOf(BlofyTvDesign.PurpleBright)
                    progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0xFF3B2B4B.toInt())
                }, LinearLayout.LayoutParams(-1, dp(6)).apply { bottomMargin = dp(12) })
            }

            val actions = LinearLayout(this@MovieDetailsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = uiDirection
                gravity = contentGravity
            }
            val play = actionButton(getString(if (resumeMs > 30_000L) R.string.details_resume else R.string.details_watch_now), true, icon="play") {
                openPlayer(provider, stream, if(watchRead == null) null else resumeMs)
            }
            actions.addView(play, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(CinemaStyle.ActionHeight)).apply { marginEnd = dp(8) })
            if (resumeMs > 30_000L) {
                actions.addView(actionButton(getString(R.string.details_start_over), icon="↻") { openPlayer(provider, stream, 0L) },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(CinemaStyle.ActionHeight)).apply { marginEnd = dp(8) })
            }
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
                val libraryActions = LinearLayout(this@MovieDetailsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutDirection = uiDirection
                    gravity = contentGravity
                }
                libraryActions.addView(actionButton(getString(R.string.stream_download_movie), icon="↓") {
                    if (downloadConnectionJob?.isActive != true) {
                        Toast.makeText(this@MovieDetailsActivity,R.string.stream_downloads_preparing,Toast.LENGTH_SHORT).show()
                        downloadConnectionJob=lifecycleScope.launch {
                            try {
                                val connected = DetailsConnection.resolve(this@MovieDetailsActivity,provider.id,true) ?: return@launch
                                val current = kotlinx.coroutines.withTimeoutOrNull(5_000L) {
                                    dao.stream(contentKey)?.takeIf { it.providerId == connected.id }
                                }
                                if(current==null) {
                                    Toast.makeText(this@MovieDetailsActivity,R.string.stream_downloads_unavailable,Toast.LENGTH_LONG).show()
                                    return@launch
                                }
                                OfflineDownloadUi.show(this@MovieDetailsActivity, listOf(
                                    OfflineDownloadUi.plan(connected.id,current.key,"movie",current.name,ContentUrlResolver.movie(connected,current),current.extension)
                                ))
                            } catch(cancelled:CancellationException) { throw cancelled }
                            catch(failure:Exception) {
                                android.util.Log.w("BlofyDownload","prepare_failed:"+failure.javaClass.simpleName)
                                Toast.makeText(this@MovieDetailsActivity,R.string.stream_downloads_unavailable,Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }, LinearLayout.LayoutParams(-2, dp(CinemaStyle.ActionHeight)).apply {marginEnd=dp(9)})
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
            val trailerPreview = CinemaBackgroundPreview(this@MovieDetailsActivity, layout.backgroundPreview) { preview ->
                val label = when {
                    preview.isPlaying -> if (initialArabic) "إيقاف المعاينة" else "Stop preview"
                    preview.hasClip -> if (initialArabic) "تشغيل المعاينة" else "Play preview"
                    preview.officialUrl != null -> if (initialArabic) "الإعلان الرسمي في YouTube" else "Official trailer on YouTube"
                    else -> if (initialArabic) "البحث عن الإعلان في YouTube" else "Search for trailer on YouTube"
                }
                compactAction(officialTrailer, if (preview.isPlaying) "stop" else "▷", label)
            }.also { detailsPreview = it }
            val collectionContainer = LinearLayout(this@MovieDetailsActivity).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            layout.addLowerSection(collectionContainer,LinearLayout.LayoutParams(-1,-2))
            val similarContainer = LinearLayout(this@MovieDetailsActivity).apply {
                orientation = LinearLayout.VERTICAL
                tag = "blofy_similar_movies"
            }
            layout.addLowerSection(similarContainer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            val castContainer = LinearLayout(this@MovieDetailsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, dp(22))
            }
            layout.addLowerSection(castContainer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            val productionContainer = LinearLayout(this@MovieDetailsActivity).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            layout.addLowerSection(productionContainer, LinearLayout.LayoutParams(-1,-2))
            showSimilarMovies(dao, provider.id, stream, metadata?.genres.orEmpty(), similarContainer,metadata?.recommendedTmdbIds.orEmpty())
            showCollection(dao,stream,metadata?.takeIf { it.tmdbMatched }?.collectionId,collectionContainer)
            ProviderDetailsBinding(this@MovieDetailsActivity, overviewView, crewView,
                castContainer, provider, stream) { updated ->
                    showSimilarMovies(dao, provider.id, stream, updated?.genres.orEmpty(), similarContainer,updated?.recommendedTmdbIds.orEmpty())
                    DetailsMetadataChips.update(statsView, metadataStats(updated))
                    SourceRatingCards.update(ratingCards,updated,tv.blofy.player.data.metadata.UniversalMetadataClient.cachedPosterRatings(stream.key))
                    trailerPreview.render(updated)
                    CinemaExtraMetadata.render(productionContainer,updated)
                    showCollection(dao,stream,updated?.takeIf { it.tmdbMatched }?.collectionId,collectionContainer)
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

            if (layout.isTv) play.requestFocus()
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

    /**
     * Fetch at most two local, bounded genre pages. Nothing is downloaded from
     * the provider to populate the recommendations, and missing genre metadata
     * never delays Details or playback. Never show fabricated similar titles.
     */
    private fun showCollection(dao: tv.blofy.player.data.local.BlofyDao,film: StreamEntity,id: Int?,host: LinearLayout) {
        if(!BuildConfig.CODE_ONLY_LOGIN || id == null || id<=0) return
        if(renderedCollectionId == id || collectionJob?.isActive == true) return
        collectionJob=lifecycleScope.launch {
            val collection=tv.blofy.player.data.metadata.UniversalMetadataClient.fetchCollection(id) ?: return@launch
            val rows=withContext(Dispatchers.IO) {
                val parts=collection.parts.take(60)
                val ids=parts.map { it.id }.distinct()
                val byId=if(ids.isEmpty()) emptyMap() else dao.catalogByTmdbIds(film.providerId,"movie",ids,180).groupBy { it.catalogTmdbId }
                val hidden=dao.categorySnapshot(film.providerId,"movie").filter { it.hidden }.map { it.remoteId }.toSet()
                parts.map { part ->
                    val aliases=listOfNotNull(part.originalTitle,part.title).distinct()
                    val direct=byId[part.id].orEmpty()
                    val candidates=direct.ifEmpty { aliases.flatMap { dao.searchCatalog(film.providerId,"movie",it,40) }.distinctBy { it.key } }
                    val match=candidates.firstOrNull { !it.locked && it.categoryId !in hidden && it.catalogTmdbId==part.id }
                        ?: candidates.firstOrNull { candidate ->
                        if (candidate.locked || candidate.categoryId in hidden) return@firstOrNull false
                        val identity=tv.blofy.player.data.metadata.UniversalMetadataIdentity.forContent("movie",candidate.name,candidate.year,candidate.releaseDate,null)
                        identity?.year==part.year && aliases.any { it.equals(identity?.title,true) }
                    }
                    part to match
                }.distinctBy { it.first.id }
            }
            if(isFinishing || isDestroyed || rows.size<2) return@launch
            renderedCollectionId=id
            host.removeAllViews()
            host.addView(TextView(this@MovieDetailsActivity).apply {
                text=if(resources.configuration.layoutDirection==View.LAYOUT_DIRECTION_RTL) "أجزاء السلسلة" else "Film collection"
                textSize=19f
                setTextColor(Color.WHITE)
                typeface=BlofyTvDesign.HeadingTypeface
                setPadding(dp(4),dp(16),dp(4),dp(8))
            })
            val row=LinearLayout(this@MovieDetailsActivity).apply {
                orientation=LinearLayout.HORIZONTAL
                setPadding(dp(3),0,dp(3),dp(9))
            }
            rows.forEach { (part,item) ->
                val card=LinearLayout(this@MovieDetailsActivity).apply {
                    orientation=LinearLayout.VERTICAL
                    isFocusable=true;isClickable=item!=null
                    contentDescription=item?.name ?: part.title
                    setOnClickListener {
                        if(item!=null && item.key!=film.key) startActivity(Intent(this@MovieDetailsActivity,MovieDetailsActivity::class.java).apply {
                            putExtra(EXTRA_PROVIDER_ID,item.providerId)
                            putExtra(EXTRA_CONTENT_KEY,item.key)
                        })
                    }
                }
                BlofyTvDesign.installTvFocus(card)
                val cover=ImageView(this@MovieDetailsActivity).apply {
                    scaleType=ImageView.ScaleType.CENTER_CROP
                    contentDescription=item?.name ?: part.title
                    clipToOutline=true
                }
                card.addView(cover,LinearLayout.LayoutParams(-1,dp(155)))
                ArtworkLoader.load(cover,listOf(part.posterUrl,item?.icon,item?.backdrop))
                card.addView(TextView(this@MovieDetailsActivity).apply {
                    text=if(item==null) part.title+" • "+(if(resources.configuration.layoutDirection==View.LAYOUT_DIRECTION_RTL) "غير متاح" else "Unavailable") else item.name;maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END
                    textSize=12f;setTextColor(BlofyTvDesign.TextSecondary)
                    setPadding(dp(3),dp(6),dp(3),0)
                },LinearLayout.LayoutParams(-1,dp(42)))
                row.addView(card,LinearLayout.LayoutParams(dp(118),dp(202)).apply {marginEnd=dp(12)})
            }
            host.addView(HorizontalScrollView(this@MovieDetailsActivity).apply {
                isHorizontalScrollBarEnabled=false;clipToPadding=false;addView(row)
            },LinearLayout.LayoutParams(-1,dp(218)))
            host.visibility=View.VISIBLE
        }
    }

    private fun showSimilarMovies(
        dao: tv.blofy.player.data.local.BlofyDao,
        providerId: String,
        film: StreamEntity,
        detailGenres: List<String>,
        container: LinearLayout,
        recommendedIds: List<Int> = emptyList()
    ) {
        if (lastSimilarGenres == detailGenres && lastRecommendedIds == recommendedIds && (similarMoviesJob?.isActive == true || lastSimilarKeys.isNotEmpty())) return
        lastSimilarGenres = detailGenres.toList()
        lastRecommendedIds = recommendedIds.toList()
        similarMoviesJob?.cancel()
        similarMoviesJob = lifecycleScope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    val verifiedIds = recommendedIds.filter { it > 0 }.distinct().take(40)
                    val verifiedRows = if (verifiedIds.isEmpty()) emptyList() else
                        dao.catalogByTmdbIds(providerId,"movie",verifiedIds,80)
                            .filter { it.key != film.key && it.catalogTmdbId != film.catalogTmdbId }
                            .sortedBy { verifiedIds.indexOf(it.catalogTmdbId ?: 0) }
                            .distinctBy { it.catalogTmdbId }.take(10)
                    if (verifiedRows.size >= 10) return@withContext verifiedRows
                    val categoryNames = dao.categories(providerId, "movie").first()
                        .associate { it.remoteId to it.name }
                    val genres = SimilarMoviePolicy.genreKeys(film, detailGenres, categoryNames[film.categoryId])
                    if (genres.isEmpty()) return@withContext verifiedRows
                    val explicitGenreMatches = genres.take(2).flatMap { key ->
                        dao.catalogPageForMovieGenre(
                            MovieGenres.catalogQuery(providerId, null, key, limit = 64)
                        )
                    }
                    // Many Xtream list endpoints omit genre even when detail
                    // metadata was previously cached. Check one small source
                    // page locally as fallback, never the full 24k+ catalog.
                    val fallbackPage = if (explicitGenreMatches.size < 10)
                        dao.catalogPageAfterAll(providerId, "movie", 0L, 96)
                    else emptyList()
                    val categoryPage = if (explicitGenreMatches.size < 10 && !film.categoryId.isNullOrBlank())
                        dao.catalogPageAfterInCategory(providerId,"movie",film.categoryId.orEmpty(),0L,96)
                    else emptyList()
                    val related = (explicitGenreMatches + categoryPage + fallbackPage).distinctBy { it.key }
                    val detailCache = ProviderMetadataCache.readGenresForPage(
                        applicationContext, related.map { it.key })
                    (verifiedRows + SimilarMoviePolicy.rank(
                        film, detailGenres, related, categoryNames, 10, cachedGenres = detailCache
                    )).distinctBy { it.key }.take(10)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            if (isFinishing || isDestroyed || result.isEmpty() || result.map { it.key } == lastSimilarKeys) return@launch
            lastSimilarKeys = result.map { it.key }
            container.removeAllViews()
            if (result.isEmpty()) return@launch
            container.addView(TextView(this@MovieDetailsActivity).apply {
                text = getString(R.string.stream_details_similar)
                textSize = 18f
                typeface = BlofyTvDesign.preferredTypeface(this, bold = true)
                setTextColor(Color.WHITE)
                gravity = Gravity.START
                setPadding(0, dp(12), 0, dp(10))
            })
            val row = LinearLayout(this@MovieDetailsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(3), 0, dp(3), dp(9))
            }
            result.forEach { similar ->
                val card = LinearLayout(this@MovieDetailsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    isFocusable = true
                    isClickable = true
                    contentDescription = similar.name
                    setOnClickListener {
                        startActivity(Intent(this@MovieDetailsActivity, MovieDetailsActivity::class.java).apply {
                            putExtra(EXTRA_PROVIDER_ID, providerId)
                            putExtra(EXTRA_CONTENT_KEY, similar.key)
                        })
                    }
                }
                BlofyTvDesign.installTvFocus(card)
                val cover = ImageView(this@MovieDetailsActivity).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    contentDescription = similar.name
                    clipToOutline = true
                }
                card.addView(cover, LinearLayout.LayoutParams(-1, dp(155)))
                ArtworkLoader.load(cover, listOf(similar.icon, similar.backdrop))
                card.addView(TextView(this@MovieDetailsActivity).apply {
                    text = similar.name
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    textSize = 12f
                    setTextColor(BlofyTvDesign.TextSecondary)
                    setPadding(dp(3), dp(6), dp(3), 0)
                }, LinearLayout.LayoutParams(-1, dp(42)))
                row.addView(card, LinearLayout.LayoutParams(dp(118), dp(202)).apply {
                    marginEnd = dp(12)
                })
            }
            container.addView(HorizontalScrollView(this@MovieDetailsActivity).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
                addView(row)
            }, LinearLayout.LayoutParams(-1, dp(218)))
        }
    }

    override fun onResume() {
        super.onResume()
        if (mediaConnectionJob?.isActive != true) playNavigationPending = false
    }

    override fun onPause() {
        mediaConnectionJob?.cancel()
        super.onPause()
    }

    private fun openPlayer(provider: ProviderEntity, stream: StreamEntity, resume: Long?) {
        if (playNavigationPending || mediaConnectionJob?.isActive == true) return
        playNavigationPending = true
        mediaConnectionJob = lifecycleScope.launch {
            var launched = false
            try {
                // Release preview exactly once before requesting the main decoder.
                detailsPreview?.stopForPlayback()
                val connected = DetailsConnection.resolve(this@MovieDetailsActivity, provider.id, true) ?: return@launch
                val resolved = kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                    withContext(Dispatchers.IO) {
                        val dao = BlofyDatabase.get(applicationContext).dao()
                        val current = dao.stream(stream.key)?.takeIf { it.providerId == connected.id }
                            ?: return@withContext null
                        if (dao.activeProviderId() != connected.id) return@withContext null
                        val position = resume ?: dao.watchState(stream.key)?.positionMs ?: 0L
                        Triple(current, ContentUrlResolver.movie(connected, current), position)
                    }
                } ?: throw java.io.IOException("playback_lookup_timeout")
                if (isFinishing || isDestroyed ||
                    !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return@launch
                launchConnectedPlayer(connected, resolved.first, resolved.second, resolved.third)
                launched = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!isFinishing && !isDestroyed) Toast.makeText(this@MovieDetailsActivity,
                    if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                        "تعذر تجهيز التشغيل. حاول مرة أخرى." else "Could not prepare playback. Retry.",
                    Toast.LENGTH_SHORT).show()
            } finally {
                if (!launched) {
                    playNavigationPending = false
                    detailsPreview?.restoreAfterFailedNavigation()
                }
            }
        }
    }

    private fun launchConnectedPlayer(provider: ProviderEntity, stream: StreamEntity, url: String, resume: Long) {
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_URL, url)
            putExtra(PlayerActivity.EXTRA_CONTENT_KEY, stream.key)
            putExtra(PlayerActivity.EXTRA_PROVIDER_ID, provider.id)
            putExtra(PlayerActivity.EXTRA_KIND, "movie")
            putExtra(PlayerActivity.EXTRA_PROVIDER_TYPE, provider.providerType)
            putExtra(PlayerActivity.EXTRA_PREFERRED_TRANSPORT, provider.preferredTransport)
            putExtra(PlayerActivity.EXTRA_PREFERRED_ENGINE, provider.preferredEngine)
            putExtra(PlayerActivity.EXTRA_ALLOW_CROSS_PROTOCOL_REDIRECTS, provider.allowCrossProtocolRedirects)
            putExtra(PlayerActivity.EXTRA_FALLBACK_URL, ContentUrlResolver.directFallback(provider, stream))
            putStringArrayListExtra(PlayerActivity.EXTRA_FALLBACK_URLS, ArrayList(ContentUrlResolver.recoveryUrls(stream)))
            putExtra(PlayerActivity.EXTRA_TITLE, stream.name)
            putExtra(PlayerActivity.EXTRA_RESUME_MS, resume)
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
        minimumWidth = dp(if (primary) 126 else 108)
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
        similarMoviesJob?.cancel()
        collectionJob?.cancel()
        arabicPresenter?.close()
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_PROVIDER_ID = "provider_id"
        const val EXTRA_CONTENT_KEY = "content_key"
    }
}
