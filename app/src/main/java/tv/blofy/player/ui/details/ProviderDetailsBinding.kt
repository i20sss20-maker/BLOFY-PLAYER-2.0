package tv.blofy.player.ui.details

import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.blofy.player.R
import tv.blofy.player.data.local.ProviderEntity
import tv.blofy.player.data.local.StreamEntity
import tv.blofy.player.data.metadata.ProviderDetailsRepository
import tv.blofy.player.data.metadata.ProviderMetadata
import tv.blofy.player.data.metadata.UniversalMetadataClient
import tv.blofy.player.BuildConfig
import tv.blofy.player.ui.common.BlofyTvDesign
import tv.blofy.player.ui.common.CinemaStyle

/** Updates only metadata views, keeping playback controls and their focus in place. */
internal class ProviderDetailsBinding(
    private val activity: AppCompatActivity,
    private val overview: TextView,
    private val crew: TextView,
    private val cast: LinearLayout,
    private val provider: ProviderEntity,
    private val stream: StreamEntity,
    private val onMetadata: (ProviderMetadata.Metadata?) -> Unit = {}
) {
    private var job: Job? = null
    private var awardsJob: Job? = null
    private var awardsIdentity: Pair<String,Int>? = null
    private var availableAwards: List<ProviderMetadata.Award> = emptyList()
    private var cachedMetadata: ProviderMetadata.Metadata? = null
    private var rendered=false
    private var lastRendered:ProviderMetadata.Metadata?=null
    private val feedback = Button(activity).apply {
        tag = "blofy_details_metadata_status"
        CinemaStyle.styleButton(this)
        setSingleLine(false)
        setOnClickListener { refresh(force = true) }
    }

    fun start(cached: ProviderMetadata.Metadata?) {
        cachedMetadata = cached
        val extra=if(BuildConfig.CODE_ONLY_LOGIN) UniversalMetadataClient.cachedDetails(stream,cached) else null
        render(extra?.let { UniversalMetadataClient.overlay(cached,it) } ?: cached)
        refresh()
    }

    private fun refresh(force: Boolean = false) {
        if (job?.isActive == true) return
        if (force && availableAwards.isEmpty()) { awardsJob?.cancel(); awardsIdentity=null }
        feedback.text = "↻"
        feedback.contentDescription = activity.getString(R.string.details_metadata_retry)
        feedback.isEnabled = false
        feedback.visibility = View.GONE
        job = activity.lifecycleScope.launch {
            try {
                kotlinx.coroutines.withTimeoutOrNull(35_000L) {
                    supervisorScope {
                // Display whichever independent source completes first. All view updates
                // occur on the lifecycle main dispatcher; the central result stays transient.
                val cachedAtStart = cachedMetadata
                val initialIdentity = UniversalMetadataClient.lookupIdentity(stream,cachedAtStart)
                var extra: ProviderMetadata.Metadata? = null
                val scores=if(BuildConfig.CODE_ONLY_LOGIN) async {
                    UniversalMetadataClient.posterRatings(stream).also { found ->
                        if(found!=null && !activity.isFinishing && !activity.isDestroyed)
                            onMetadata(extra?.let { UniversalMetadataClient.overlay(cachedMetadata,it) } ?: cachedMetadata)
                    }
                } else null
                val central = if (BuildConfig.CODE_ONLY_LOGIN && initialIdentity != null) async {
                    UniversalMetadataClient.fetch(stream,cachedAtStart,refreshIncomplete=force).also { found ->
                        if (found != null) {
                            extra = found
                            render(UniversalMetadataClient.overlay(cachedMetadata,found))
                        }
                    }
                } else null
                val disk = withContext(Dispatchers.IO) {
                    tv.blofy.player.data.metadata.ProviderMetadataCache.read(activity.applicationContext,stream.key)
                }
                if (disk!=null) {
                    cachedMetadata=disk
                    render(extra?.let { UniversalMetadataClient.overlay(disk,it) } ?: disk)
                }
                val local = if(force) null else withContext(Dispatchers.IO) {
                    ProviderDetailsRepository.freshLocal(activity.applicationContext,stream)
                }
                val connected = if(local==null && provider.providerType.equals("xtream",true)) DetailsConnection.resolve(activity,provider.id) else null
                val result = local ?: if (connected == null) ProviderDetailsRepository.Result(cachedMetadata,failed=provider.providerType.equals("xtream",true))
                else withContext(Dispatchers.IO) {
                    val current = tv.blofy.player.data.local.BlofyDatabase.get(activity.applicationContext).dao().stream(stream.key)
                    if(current == null || current.providerId != connected.id) ProviderDetailsRepository.Result(cachedAtStart,failed=true)
                    else ProviderDetailsRepository.refresh(activity.applicationContext,connected,current,force)
                }
                cachedMetadata = result.metadata ?: cachedMetadata
                val knownExtra = extra
                render(if (knownExtra != null) UniversalMetadataClient.overlay(cachedMetadata,knownExtra) else cachedMetadata)
                central?.await()
                scores?.await()
                val currentIdentity = UniversalMetadataClient.lookupIdentity(stream,cachedMetadata)
                // A newly recovered year may make a previously impossible match possible.
                // Do not repeat an identical failed lookup immediately.
                if (BuildConfig.CODE_ONLY_LOGIN && extra == null &&
                    currentIdentity != null && currentIdentity != initialIdentity) {
                    extra = UniversalMetadataClient.fetch(stream,cachedMetadata,refreshIncomplete=force)
                }
                val resolved = extra
                render(if (resolved != null) UniversalMetadataClient.overlay(cachedMetadata,resolved) else cachedMetadata)
                val retry = result.failed || (BuildConfig.CODE_ONLY_LOGIN &&
                    currentIdentity != null && resolved?.tmdbMatched != true && UniversalMetadataClient.creditsMayBeAvailable())
                val ratingSummary=UniversalMetadataClient.cachedPosterRatings(stream.key)
                val missingScores=BuildConfig.CODE_ONLY_LOGIN && currentIdentity!=null &&
                    ((resolved?.imdbRating ?: ratingSummary?.imdb)==null ||
                     (resolved?.tmdbRating ?: ratingSummary?.tmdb)==null)
                // A partial result still needs a visible, manually retryable control.
                feedback.visibility = if (retry || missingScores) View.VISIBLE else View.GONE
                val visible = resolved?.let { UniversalMetadataClient.overlay(cachedMetadata,it) } ?: cachedMetadata
                val hasDetails = !visible?.overview.isNullOrBlank() || !stream.plot.isNullOrBlank() ||
                    visible?.cast?.isNotEmpty() == true || visible?.imdbRating != null || visible?.tmdbRating != null
                if (hasDetails) {
                    val arabic = androidx.core.os.ConfigurationCompat.getLocales(activity.resources.configuration).get(0)?.language == "ar"
                    feedback.contentDescription = if (arabic) "عرض التفاصيل المتاحة • تحديث البيانات" else "Available details shown · Refresh"
                } else feedback.contentDescription=activity.getString(R.string.details_metadata_retry)
                feedback.isEnabled = retry || missingScores
                    }
                }
            } catch(cancelled:kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch(failure:Exception) {
                android.util.Log.w("BlofyCinemaDetails","refresh_failed:"+failure.javaClass.simpleName)
            } finally {
                // Never leave a disabled loading message on screen, including timeouts.
                if(!activity.isFinishing && !activity.isDestroyed) {
                    val shown=lastRendered
                    val missing=shown?.overview.isNullOrBlank() && stream.plot.isNullOrBlank()
                    val summary=UniversalMetadataClient.cachedPosterRatings(stream.key)
                    val partialScores=BuildConfig.CODE_ONLY_LOGIN && UniversalMetadataClient.lookupIdentity(stream,cachedMetadata)!=null &&
                        ((shown?.imdbRating ?: summary?.imdb)==null || (shown?.tmdbRating ?: summary?.tmdb)==null)
                    if(missing || partialScores) feedback.visibility=View.VISIBLE
                    feedback.isEnabled=true
                }
            }
        }
    }

    private fun render(incoming: ProviderMetadata.Metadata?) {
        if(activity.isFinishing || activity.isDestroyed) return
        val identity = incoming?.takeIf { it.tmdbMatched }?.tmdbId?.let { stream.kind to it }
        if(identity != null && identity != awardsIdentity) {
            awardsJob?.cancel()
            awardsIdentity = identity
            availableAwards = emptyList()
            if(incoming.awards.isNullOrEmpty() && BuildConfig.CODE_ONLY_LOGIN) {
                awardsJob = activity.lifecycleScope.launch {
                    val rows = kotlinx.coroutines.withTimeoutOrNull(15_000L) {
                        UniversalMetadataClient.fetchAwards(identity.first,identity.second)
                    }.orEmpty()
                    if(rows.isNotEmpty() && awardsIdentity==identity && !activity.isFinishing && !activity.isDestroyed) {
                        availableAwards=rows
                        lastRendered?.takeIf { it.tmdbMatched && it.tmdbId==identity.second }?.let { render(it) }
                    }
                }
            }
        }
        val metadata = if(incoming!=null && identity!=null && identity==awardsIdentity &&
            incoming.awards.isNullOrEmpty() && availableAwards.isNotEmpty()) incoming.copy(awards=availableAwards) else incoming
        if(rendered && lastRendered==metadata)return
        rendered=true;lastRendered=metadata
        overview.tag = "blofy_details_overview"
        overview.text = metadata?.overview?.takeIf(String::isNotBlank) ?: stream.plot?.takeIf(String::isNotBlank)
            ?: activity.getString(if (stream.kind == "series") R.string.details_series_no_description else R.string.details_movie_no_description)
        val arabic = androidx.core.os.ConfigurationCompat.getLocales(activity.resources.configuration).get(0)?.language == "ar"
        // Never present provider-supplied ambiguous director strings as verified people.
        // Legacy providers put producers, assistants and company names in the same field.
        crew.visibility = View.GONE
        val verified = metadata?.tmdbMatched == true
        val actors = metadata?.cast.orEmpty().filter { it.name.isNotBlank() }
            .distinctBy { it.name.trim().lowercase(java.util.Locale.ROOT) }
        val credits = if (verified) metadata?.crew.orEmpty().filter {
            it.name.isNotBlank() && it.job.lowercase(java.util.Locale.ROOT) in setOf("director","writer","screenplay","creator")
        } else emptyList()
        fun roleLabel(job: String): String = if (!arabic) job else when(job.lowercase(java.util.Locale.ROOT)) {
            "director" -> "المخرج"
            "writer" -> "الكاتب"
            "screenplay" -> "السيناريو"
            "creator" -> "مبتكر العمل"
            else -> job
        }
        val directors = credits.filter { it.job.equals("Director",true) }
            .distinctBy { it.name.trim().lowercase(java.util.Locale.ROOT) }
        val writers = credits.filterNot { it.job.equals("Director",true) }
            .groupBy { it.name.trim().lowercase(java.util.Locale.ROOT) }
            .map { (_,entries) ->
                entries.first().copy(job=entries.map { roleLabel(it.job) }.distinct().joinToString(" / "),
                    profileUrl=entries.firstNotNullOfOrNull { it.profileUrl?.takeIf(String::isNotBlank) })
            }
        val signature = listOf(verified,arabic,actors,directors,writers)
        if (cast.tag != signature) {
            val focusedTag = cast.findFocus()?.tag
            cast.removeAllViews()
            cast.tag = signature
            fun heading(title: String, subtitle: String? = null) {
                cast.addView(TextView(activity).apply {
                    text = title
                    textSize = 17f
                    typeface = BlofyTvDesign.HeadingTypeface
                    setTextColor(BlofyTvDesign.TextPrimary)
                    gravity = Gravity.START
                    setPadding(dp(6),dp(10),dp(6),dp(4))
                }, LinearLayout.LayoutParams(-1,-2))
                if (subtitle != null) cast.addView(TextView(activity).apply {
                    text = subtitle
                    textSize = 11f
                    setTextColor(0xFF7DCFC9.toInt())
                    gravity = Gravity.START
                    setPadding(dp(6),0,dp(6),dp(5))
                    if(subtitle == "TMDB" && tv.blofy.player.ui.common.OfficialRatingLogo.attach(this,"tmdb",compact=true)) text = ""
                }, LinearLayout.LayoutParams(-1,-2))
            }
            fun row(people: List<ProviderMetadata.Person>, prefix: String) {
                if (people.isNotEmpty()) cast.addView(CastStrip.build(activity,people,prefix), LinearLayout.LayoutParams(-1,dp(if(activity.resources.configuration.screenWidthDp < 600) 158 else 174)))
            }
            if(actors.isNotEmpty()) heading(if (arabic) "طاقم التمثيل · ${actors.size}" else "Cast · ${actors.size}",
                if (verified) "TMDB" else if (actors.isNotEmpty()) {
                    if (arabic) "بيانات مزود الاشتراك • غير مؤكدة" else "Subscription source • unverified"
                } else null)
            if(actors.isNotEmpty()) row(actors,"cast")
            if (directors.isNotEmpty()) {
                heading(if (arabic) "الإخراج" else "Direction","TMDB")
                row(directors.map { ProviderMetadata.Person(it.name.hashCode(),it.name,roleLabel(it.job),it.profileUrl,it.tmdbId) },"director")
            }
            if (writers.isNotEmpty()) {
                heading(if (arabic) "الكتابة وصنّاع العمل" else "Writing & creators","TMDB")
                row(writers.map { ProviderMetadata.Person(it.name.hashCode(),it.name,it.job,it.profileUrl,it.tmdbId) },"writer")
            }
            cast.addView(feedback, LinearLayout.LayoutParams(-2,dp(36)).apply { topMargin=dp(6) })
            if (focusedTag != null) cast.findViewWithTag<View>(focusedTag)?.requestFocus()
        }
        // Apply language selection after the raw provider overview is assigned.
        // Otherwise async refresh would overwrite Arabic with English again.
        onMetadata(metadata)
    }
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}
